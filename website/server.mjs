import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = Number(process.env.PORT || 8080);
const HOST = "0.0.0.0";

// Cost-protection & anti-abuse limits (overridable via Cloud Run env vars)
const GENERAL_LIMIT_PER_MIN = Number(process.env.RATE_LIMIT_PER_MIN || 120);
const APK_LIMIT_PER_10_MIN = Number(process.env.APK_LIMIT_PER_10_MIN || 3);
const APK_LIMIT_PER_HOUR = Number(process.env.APK_LIMIT_PER_HOUR || 6);
const MAX_CONCURRENT_APK = Number(process.env.MAX_CONCURRENT_APK || 6);
const DAILY_APK_DOWNLOAD_CAP = Number(process.env.DAILY_APK_DOWNLOAD_CAP || 200);
const MAX_TRACKED_IPS = 10_000;
const TRUST_PROXY_HOPS = Math.max(1, Number(process.env.TRUST_PROXY_HOPS || 1));
const APK_REDIRECT_URL = (process.env.APK_REDIRECT_URL || "").trim();

const MIME_TYPES = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".txt": "text/plain; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
  ".svg": "image/svg+xml",
  ".ico": "image/x-icon",
  ".mp4": "video/mp4",
  ".webm": "video/webm",
  ".apk": "application/vnd.android.package-archive",
};

const EXACT_ALLOWED_FILES = new Set([
  "/index.html",
  "/privacy.html",
  "/support.html",
  "/styles.css",
  "/app.js",
  "/robots.txt",
]);

const CLEAN_HTML_ALIASES = new Map([
  ["/", "/index.html"],
  ["/privacy", "/privacy.html"],
  ["/support", "/support.html"],
]);

const ALLOWED_PREFIXES = ["/assets/", "/downloads/"];

const BLOCKED_BOT_UA_RE =
  /(curl|wget|scrapy|masscan|zgrab|sqlmap|nikto|gobuster|dirbuster|nmap|nuclei|python-requests|go-http-client|httrack|ahrefsbot|semrushbot|mj12bot|dotbot|bytespider|petalbot)/i;

const SECURITY_HEADERS = {
  "Content-Security-Policy":
    "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; media-src 'self'; font-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; object-src 'none'",
  "X-Frame-Options": "DENY",
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "strict-origin-when-cross-origin",
  "Permissions-Policy": "camera=(), microphone=(), geolocation=(), payment=(), usb=()",
  "Strict-Transport-Security": "max-age=31536000; includeSubDomains",
  "Cross-Origin-Opener-Policy": "same-origin",
  "Cross-Origin-Resource-Policy": "same-origin",
};

// Bounded in-memory sliding-window stores (prevents OOM from spoofed-IP floods)
const generalHits = new Map();
const apkHits = new Map();
let activeApkStreams = 0;
let dailyApkDayKey = currentUtcDayKey();
let dailyApkCount = 0;

function currentUtcDayKey() {
  return new Date().toISOString().slice(0, 10);
}

function getClientIp(req) {
  const xff = req.headers["x-forwarded-for"];
  if (typeof xff === "string" && xff.length > 0) {
    // Cloud Run appends the verified client IP at the right end of X-Forwarded-For;
    // never trust the leftmost client-supplied value for rate limiting.
    const parts = xff
      .split(",")
      .map((s) => s.trim())
      .filter(Boolean);
    if (parts.length > 0) {
      const idx = Math.max(0, parts.length - TRUST_PROXY_HOPS);
      const ip = parts[idx];
      if (ip && ip.length <= 64) return ip;
    }
  }
  return req.socket.remoteAddress || "unknown";
}

function pruneMapIfOversized(map, now, windowMs) {
  if (map.size < MAX_TRACKED_IPS) return;
  for (const [key, timestamps] of map) {
    const fresh = timestamps.filter((t) => now - t < windowMs);
    if (fresh.length === 0) {
      map.delete(key);
    } else {
      map.set(key, fresh);
    }
    if (map.size < MAX_TRACKED_IPS * 0.7) break;
  }
  if (map.size >= MAX_TRACKED_IPS) {
    const firstKey = map.keys().next().value;
    if (firstKey !== undefined) map.delete(firstKey);
  }
}

function checkRateLimit(map, ip, now, windowMs, limit) {
  pruneMapIfOversized(map, now, windowMs);
  const existing = map.get(ip) || [];
  const fresh = existing.filter((t) => now - t < windowMs);
  if (fresh.length >= limit) {
    map.set(ip, fresh);
    const oldest = fresh[0];
    const retryAfterSec = Math.max(1, Math.ceil((windowMs - (now - oldest)) / 1000));
    return { allowed: false, retryAfterSec };
  }
  fresh.push(now);
  map.set(ip, fresh);
  return { allowed: true, retryAfterSec: 0 };
}

function checkApkLimits(ip, now) {
  const dayKey = currentUtcDayKey();
  if (dayKey !== dailyApkDayKey) {
    dailyApkDayKey = dayKey;
    dailyApkCount = 0;
  }

  if (DAILY_APK_DOWNLOAD_CAP > 0 && dailyApkCount >= DAILY_APK_DOWNLOAD_CAP) {
    return {
      allowed: false,
      status: 503,
      retryAfterSec: 3600,
      message: "今日 APK 免费下载配额已达上限，请明日再试或前往 GitHub 仓库下载。",
    };
  }

  if (activeApkStreams >= MAX_CONCURRENT_APK) {
    return {
      allowed: false,
      status: 503,
      retryAfterSec: 20,
      message: "当前下载人数较多，请稍候 20 秒重试。",
    };
  }

  pruneMapIfOversized(apkHits, now, 3_600_000);
  const existing = (apkHits.get(ip) || []).filter((t) => now - t < 3_600_000);
  const recent10m = existing.filter((t) => now - t < 600_000);

  if (recent10m.length >= APK_LIMIT_PER_10_MIN) {
    apkHits.set(ip, existing);
    const retryAfterSec = Math.max(1, Math.ceil((600_000 - (now - recent10m[0])) / 1000));
    return {
      allowed: false,
      status: 429,
      retryAfterSec,
      message: "下载过于频繁，请稍后再试。",
    };
  }

  if (existing.length >= APK_LIMIT_PER_HOUR) {
    apkHits.set(ip, existing);
    const retryAfterSec = Math.max(1, Math.ceil((3_600_000 - (now - existing[0])) / 1000));
    return {
      allowed: false,
      status: 429,
      retryAfterSec,
      message: "已达到单 IP 每小时下载上限，请稍后再试。",
    };
  }

  existing.push(now);
  apkHits.set(ip, existing);
  return { allowed: true };
}

function resolveAllowedPath(rawUrl) {
  if (!rawUrl || rawUrl.length > 256) return null;
  let pathname;
  try {
    pathname = decodeURIComponent(rawUrl.split("?")[0]);
  } catch {
    return null;
  }

  const aliased = CLEAN_HTML_ALIASES.get(pathname);
  if (aliased) pathname = aliased;
  if (pathname.includes("\0") || pathname.includes("\\") || pathname.includes("..")) {
    return null;
  }
  if (pathname.split("/").some((segment) => segment.startsWith("."))) {
    return null;
  }

  const isExact = EXACT_ALLOWED_FILES.has(pathname);
  const isAllowedPrefix = ALLOWED_PREFIXES.some((prefix) => pathname.startsWith(prefix));
  if (!isExact && !isAllowedPrefix) return null;

  const fullPath = path.resolve(__dirname, "." + pathname);
  if (!fullPath.startsWith(__dirname + path.sep)) return null;

  return { pathname, fullPath };
}

function sendText(res, status, message, extraHeaders = {}) {
  res.writeHead(status, {
    ...SECURITY_HEADERS,
    "Content-Type": "text/plain; charset=utf-8",
    "Cache-Control": "no-store",
    ...extraHeaders,
  });
  res.end(message);
}

const server = http.createServer({ maxHeaderSize: 8192 }, (req, res) => {
  const method = req.method || "GET";
  if (method !== "GET" && method !== "HEAD") {
    sendText(res, 405, "Method Not Allowed", { Allow: "GET, HEAD" });
    return;
  }

  const reqUrl = req.url || "/";
  const route = reqUrl.split("?")[0];
  if (route === "/health" || route === "/healthz") {
    res.writeHead(200, {
      ...SECURITY_HEADERS,
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    });
    res.end(JSON.stringify({ status: "ok", app: "nornir-website" }));
    return;
  }

  const now = Date.now();
  const ip = getClientIp(req);

  // Per-IP general request rate limit
  const generalCheck = checkRateLimit(generalHits, ip, now, 60_000, GENERAL_LIMIT_PER_MIN);
  if (!generalCheck.allowed) {
    sendText(res, 429, "Too Many Requests", {
      "Retry-After": String(generalCheck.retryAfterSec),
    });
    return;
  }

  const resolved = resolveAllowedPath(reqUrl);
  if (!resolved) {
    sendText(res, 404, "Not Found");
    return;
  }

  const { pathname, fullPath } = resolved;
  const ext = path.extname(fullPath).toLowerCase();
  const isApk = ext === ".apk";

  if (isApk) {
    const ua = String(req.headers["user-agent"] || "");
    if (!ua || BLOCKED_BOT_UA_RE.test(ua)) {
      sendText(res, 403, "Automated APK scraping is not allowed.");
      return;
    }

    // Optional zero-egress offload to GitHub Releases or external CDN
    if (APK_REDIRECT_URL && /^https:\/\//.test(APK_REDIRECT_URL)) {
      res.writeHead(302, {
        ...SECURITY_HEADERS,
        Location: APK_REDIRECT_URL,
        "Cache-Control": "no-store",
      });
      res.end();
      return;
    }

    // Enforce strict APK download limits (only charge quota on GET or initial range)
    const isInitialChunk =
      method === "GET" &&
      (!req.headers.range || /^bytes=0-/.test(String(req.headers.range)));

    if (isInitialChunk) {
      const apkCheck = checkApkLimits(ip, now);
      if (!apkCheck.allowed) {
        sendText(res, apkCheck.status, apkCheck.message, {
          "Retry-After": String(apkCheck.retryAfterSec),
        });
        return;
      }
      dailyApkCount += 1;
    }
  }

  fs.stat(fullPath, (err, stats) => {
    if (err || !stats.isFile()) {
      sendText(res, 404, "Not Found");
      return;
    }

    const contentType = MIME_TYPES[ext] || "application/octet-stream";
    const isHtml = ext === ".html";

    const headers = {
      ...SECURITY_HEADERS,
      "Content-Type": contentType,
      "Accept-Ranges": "bytes",
      "Cache-Control": isHtml
        ? "public, max-age=300"
        : isApk
          ? "public, max-age=3600"
          : "public, max-age=86400",
    };

    if (isApk) {
      headers["Content-Disposition"] = `attachment; filename="${path.basename(fullPath)}"`;
    }

    const streamFile = (options) => {
      if (isApk) activeApkStreams += 1;
      let released = false;
      const release = () => {
        if (isApk && !released) {
          released = true;
          activeApkStreams = Math.max(0, activeApkStreams - 1);
        }
      };

      const rs = fs.createReadStream(fullPath, options);
      rs.on("close", release);
      rs.on("error", () => {
        release();
        if (!res.headersSent) sendText(res, 500, "Internal Server Error");
        else res.destroy();
      });
      res.on("close", () => {
        rs.destroy();
        release();
      });
      rs.pipe(res);
    };

    const range = req.headers.range;
    let byteRange;
    if (typeof range === "string" && range.length > 0) {
      // Allow only a single clean byte range (blocks multi-range DoS attacks)
      const match = /^bytes=(\d*)-(\d*)$/.exec(range.trim());
      if (!match || (match[1] === "" && match[2] === "")) {
        sendText(res, 416, "Range Not Satisfiable", { "Content-Range": `bytes */${stats.size}` });
        return;
      }
      const start = match[1] ? Number(match[1]) : 0;
      const end = match[2] ? Math.min(Number(match[2]), stats.size - 1) : stats.size - 1;
      if (!Number.isFinite(start) || !Number.isFinite(end) || start > end || start >= stats.size) {
        sendText(res, 416, "Range Not Satisfiable", { "Content-Range": `bytes */${stats.size}` });
        return;
      }

      headers["Content-Range"] = `bytes ${start}-${end}/${stats.size}`;
      byteRange = { start, end };
    }

    const length = byteRange ? byteRange.end - byteRange.start + 1 : stats.size;
    // Let Node stream large APK responses with chunked encoding on Cloud Run.
    if (method === "HEAD" || !isApk || length <= 32 * 1024 * 1024) {
      headers["Content-Length"] = String(length);
    }
    res.writeHead(byteRange ? 206 : 200, headers);
    if (method === "HEAD") {
      res.end();
      return;
    }
    streamFile(byteRange);
  });
});

// Slowloris & idle-connection protections
server.headersTimeout = 10_000;
server.keepAliveTimeout = 5_000;
server.requestTimeout = 90_000;
server.maxRequestsPerSocket = 100;

server.listen(PORT, HOST, () => {
  console.log(`Nornir website listening on http://${HOST}:${PORT}`);
});

function shutdown(signal) {
  console.log(`Received ${signal}, shutting down gracefully...`);
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(0), 5_000).unref();
}

process.on("SIGTERM", () => shutdown("SIGTERM"));
process.on("SIGINT", () => shutdown("SIGINT"));
