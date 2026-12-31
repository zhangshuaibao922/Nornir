# Nornir（诺伦）官方 Web 站点与安全上云指南

本目录包含 Nornir（诺伦）采用 Apple 设计语言构建的官方介绍与下载站点（已绑定自定义域名 `https://nornir-app.cloud.run`，对应 Cloud Run 服务 `nornir-web` / 项目 `proud-alpha-43zd3` / 区域 `us-east1`），内置：
- **26 秒官方宣传片**。`assets/nornir-promo.mp4` 为 1080p、60 帧/秒，配套封面为 `assets/nornir-promo-poster.jpg`。视频使用 `preload="metadata"` 和 HTTP `206` 分段播放。六个章节从 0、2、8、14、20、23 秒开始，依次为开场、训练、饮食、账单、三屏合展和片尾。
- **三组 iPhone 界面截图**。`assets/screen-*.png` 包含训练、饮食、账单的浅色和深色版本，随官网主题切换。
- **中英双语隐私政策与技术支持页**（`privacy.html` / `/privacy` 与 `support.html` / `/support`，供 App Store Connect 与 Google Play 直接引用）；
- **Android 直装包** `downloads/Nornir-Android-v1.0.0.apk`（v1.0.0，versionCode 2，34.9 MB）。iOS 保留 TestFlight 公开测试链接（`https://testflight.apple.com/join/u5xUnBT6`）与 App Store 进度弹窗。

更新同名资源时，在 `index.html` 同步修改引用地址的版本参数，避免旧缓存与新页面混用。本次视频、封面、截图和 `app.js` 使用 `?v=3`，APK 使用 `?v=2`。

## 一、如何一键部署到 Google Cloud（Antigravity 远程 Agent 免绑卡方案）

仓库根目录与本目录均提供非 root 的 `Dockerfile`。网站默认监听 `0.0.0.0:8080`，可用 `PORT` 修改端口。公网健康检查使用 `/health`，服务同时保留 `/healthz` 兼容现有探针。

1. 在 **Google Antigravity 远程 Agent**（`antigravity.google.com` 或桌面/移动端开启 Remote Agent 会话）中关联本仓库 `zhangshuaibao922/Nornir`。
2. 直接发送指令：
   > 将本仓库根目录的 Dockerfile（`website/` 官网）部署到 Google Cloud Run，设置 `min-instances=0`、`max-instances=2`、`memory=256Mi`，并开启公开访问。
3. 符合条件的个人 Google AI Pro / Ultra 账号可自动使用 **Starter Tier（免绑信用卡、免费额度封顶，不会产生意外扣费）**，获得 `https://<service>.cloud.run` 全球 HTTPS 域名。

> 如使用标准 `gcloud` 结算项目，请参考同目录下的 [cloudrun-service.yaml](cloudrun-service.yaml) 中的硬上限参数（`--min-instances=0 --max-instances=2 --cpu=1 --memory=256Mi`）部署，并在 Google Cloud Billing 中设置月度预算告警。

## 二、内置安全与防超额账单防护清单

| 防护维度 | 已落地的保护机制 |
|---|---|
| **防刷流量 / 防账单爆炸** | 1) 单 IP 滑窗限流（页面/静态资源 `120次/分钟`，APK 下载 `3次/10分钟` 且 `6次/小时`）；<br>2) **防 `X-Forwarded-For` 伪造**：取 Cloud Run 边缘追加的最右侧真实客户端 IP（可通过 `TRUST_PROXY_HOPS` 调整）；<br>3) **全局并发下载上限**（默认最多 6 路并发 APK 流，超出返 `503`）；<br>4) **全站每日 APK 下载总量熔断**（默认 `DAILY_APK_DOWNLOAD_CAP=200`，防分布式肉鸡刷爆出站带宽）；<br>5) **内存封顶**：IP 追踪表硬限制最多 `10,000` 条，防伪造 IP 洪水耗尽容器内存。 |
| **防爬虫与脚本盗刷 APK** | `robots.txt` 显式禁止抓取 `/downloads/`；服务端对 `/downloads/*.apk` 拦截空 UA 及常见爬虫/脚本工具（`curl`、`wget`、`scrapy`、`python-requests`、`masscan`、`sqlmap`、`bytespider` 等）直接返回 `403`。 |
| **零出站流量可选开关** | 支持设置环境变量 `APK_REDIRECT_URL`（如指向 GitHub Releases 直链），开启后 `/downloads/*.apk` 将直接返 `302` 跳转至外部免费 CDN，Cloud Run 出口流量成本降至近乎为 `0`。 |
| **Web 安全响应头与最小权限** | 全站启用严格 `Content-Security-Policy`（`script-src 'self'` 禁止内联脚本）、`X-Frame-Options: DENY`、`X-Content-Type-Options: nosniff`、`Strict-Transport-Security`、`Referrer-Policy`、`Permissions-Policy`；严格路径白名单阻断目录穿越与源码泄露；禁止 multi-range DoS 与 Slowloris 慢连接攻击；Docker 容器强制以非 root 用户 `USER node` 运行。 |
| **零后端攻击面** | 站点无数据库、无用户上传、无服务端 AI 代理接口，不存在 SQL 注入、SSRF 或服务器密钥被盗刷风险。 |

## 三、本地预览

```bash
node website/server.mjs
# 浏览器打开 http://127.0.0.1:8080
```

## 四、部署验证

- 访问 `/health`，确认返回 HTTP 200 和 `{"status":"ok","app":"nornir-website"}`。另核对首页、`/privacy.html` 和 `/support.html`。
- 用浏览器从首页完整下载 APK，比对文件大小和 SHA-256。仅检查 `HEAD` 或小分片无法验证整包下载。
- 源站对超过 32 MiB 的 APK 整包或分段 `GET` 省略 `Content-Length`，由 Node 以 HTTP/1.1 分块传输。`HEAD` 和小分片保留准确长度。抽查大、小范围请求均返回 `206`，核对 `Content-Range` 与实际字节。
- 播放宣传片并跳转章节，核对 MP4 的整包长度与 `206` 分片响应。
