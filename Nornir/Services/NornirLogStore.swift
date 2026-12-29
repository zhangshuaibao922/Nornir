import Foundation
import OSLog
import UIKit

enum NornirLogLevel: String, CaseIterable, Codable, Sendable {
    case debug = "DEBUG"
    case info = "INFO"
    case warning = "WARN"
    case error = "ERROR"

    var priority: Int {
        switch self {
        case .debug: return 0
        case .info: return 1
        case .warning: return 2
        case .error: return 3
        }
    }
}

enum NornirLogCategory: String, CaseIterable, Identifiable, Codable, Sendable {
    case app = "APP"
    case ai = "AI"
    case speech = "SPEECH"
    case train = "TRAIN"
    case meals = "MEALS"
    case spend = "SPEND"
    case shortcut = "SHORTCUT"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .app: return "系统"
        case .ai: return "AI"
        case .speech: return "语音"
        case .train: return "训练"
        case .meals: return "饮食"
        case .spend: return "账单"
        case .shortcut: return "快捷指令"
        }
    }
}

struct NornirLogEntry: Identifiable, Hashable, Sendable {
    let id: UUID
    let timestamp: Date
    let level: NornirLogLevel
    let category: NornirLogCategory
    let message: String

    var formattedLine: String {
        "\(NornirLogStore.formatTimestamp(timestamp)) [\(level.rawValue)] [\(category.rawValue)] \(message)"
    }
}

struct NornirLogStorageStats: Sendable {
    let memoryEntryCount: Int
    let memoryEntryLimit: Int
    let diskBytesUsed: Int64
    let diskBytesLimit: Int64
    let fileCount: Int

    var diskUsedKB: Int {
        Int((Double(diskBytesUsed) / 1024.0).rounded(.up))
    }

    var diskLimitKB: Int {
        Int(diskBytesLimit / 1024)
    }
}

/// Thread-safe, strictly bounded diagnostic logger for Nornir.
/// Memory budget: fixed ring buffer of 300 entries (<= ~160 KB RAM, zero SwiftUI redraw pressure).
/// Disk budget: 2 rotating files in Caches/NornirLogs (256 KB × 2 = 512 KB hard cap), excluded from iCloud Backup, 7-day TTL.
final class NornirLogStore: @unchecked Sendable {
    static let shared = NornirLogStore()

    // Strict hard resource caps
    static let maxMemoryEntries: Int = 300
    static let maxMessageLength: Int = 512
    static let maxSingleFileBytes: Int64 = 256 * 1024
    static let maxTotalDiskBytes: Int64 = 512 * 1024
    static let maxFileAgeSeconds: TimeInterval = 7 * 24 * 3600

    private static let currentFileName = "nornir.current.log"
    private static let previousFileName = "nornir.previous.log"
    private static let activeSessionFlagKey = "nornir.diag.sessionActive"

    private let lock = NSLock()
    private var ringBuffer: [NornirLogEntry] = []
    private var pendingDiskLines: [String] = []
    private var flushScheduled: Bool = false

    private let ioQueue = DispatchQueue(label: "com.nornir.log.io", qos: .utility)
    private let logsDirectory: URL
    private let exportDirectory: URL
    private let osLogger = Logger(subsystem: "com.nornir.app", category: "Nornir")

    init(baseCachesDirectory: URL? = nil, baseTempDirectory: URL? = nil) {
        let caches = baseCachesDirectory
            ?? FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSTemporaryDirectory(), isDirectory: true)
        let temp = baseTempDirectory ?? URL(fileURLWithPath: NSTemporaryDirectory(), isDirectory: true)

        self.logsDirectory = caches.appendingPathComponent("NornirLogs", isDirectory: true)
        self.exportDirectory = temp.appendingPathComponent("NornirLogExport", isDirectory: true)

        ensureDirectoriesExcludedFromBackup()
        ioQueue.async { [weak self] in
            self?.pruneExpiredFilesOnIOQueue()
            self?.cleanupStaleExportsOnIOQueue()
        }
    }

    // MARK: - Public Logging API

    func log(
        _ level: NornirLogLevel,
        category: NornirLogCategory,
        _ message: String
    ) {
        let clean = Self.sanitizeAndTruncate(message)
        let entry = NornirLogEntry(
            id: UUID(),
            timestamp: Date(),
            level: level,
            category: category,
            message: clean
        )
        let formatted = entry.formattedLine

        // Mirror to Apple Unified Logging (Xcode Console / Console.app)
        switch level {
        case .debug: osLogger.debug("\(formatted, privacy: .public)")
        case .info: osLogger.info("\(formatted, privacy: .public)")
        case .warning: osLogger.warning("\(formatted, privacy: .public)")
        case .error: osLogger.error("\(formatted, privacy: .public)")
        }

        var shouldFlushImmediately = false
        var shouldScheduleFlush = false

        lock.lock()
        ringBuffer.append(entry)
        if ringBuffer.count > Self.maxMemoryEntries {
            ringBuffer.removeFirst(ringBuffer.count - Self.maxMemoryEntries)
        }
        pendingDiskLines.append(formatted)
        if level == .error || pendingDiskLines.count >= 25 {
            shouldFlushImmediately = true
            flushScheduled = false
        } else if !flushScheduled {
            flushScheduled = true
            shouldScheduleFlush = true
        }
        lock.unlock()

        if shouldFlushImmediately {
            ioQueue.async { [weak self] in self?.flushPendingToDiskOnIOQueue() }
        } else if shouldScheduleFlush {
            ioQueue.asyncAfter(deadline: .now() + 1.5) { [weak self] in
                guard let self else { return }
                self.lock.lock()
                self.flushScheduled = false
                self.lock.unlock()
                self.flushPendingToDiskOnIOQueue()
            }
        }
    }

    func info(_ category: NornirLogCategory, _ message: String) {
        log(.info, category: category, message)
    }

    func warn(_ category: NornirLogCategory, _ message: String) {
        log(.warning, category: category, message)
    }

    func error(_ category: NornirLogCategory, _ message: String) {
        log(.error, category: category, message)
    }

    // MARK: - Lifecycle Breadcrumb

    @MainActor
    func recordAppLaunch() {
        let defaults = UserDefaults.standard
        let wasActive = defaults.bool(forKey: Self.activeSessionFlagKey)
        defaults.set(true, forKey: Self.activeSessionFlagKey)

        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0"
        let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "1"
        let osVersion = ProcessInfo.processInfo.operatingSystemVersionString
        let model = UIDevice.current.model
        info(.app, "App 启动 v\(version)(\(build)) · \(model) · iOS \(osVersion)")
        if wasActive {
            warn(.app, "检测到上次会话未正常退出（可能发生异常崩溃或被系统强杀）")
        }
    }

    @MainActor
    func recordAppDidEnterBackground() {
        UserDefaults.standard.set(false, forKey: Self.activeSessionFlagKey)
        info(.app, "App 进入后台，刷新日志缓冲")
        flushSynchronously()
    }

    @MainActor
    func recordAppWillEnterForeground() {
        UserDefaults.standard.set(true, forKey: Self.activeSessionFlagKey)
    }

    // MARK: - Read, Stats, Export & Clear

    func recentEntries() -> [NornirLogEntry] {
        lock.lock()
        let copy = ringBuffer
        lock.unlock()
        return copy
    }

    func flushSynchronously() {
        ioQueue.sync {
            flushPendingToDiskOnIOQueue()
        }
    }

    func storageStats() -> NornirLogStorageStats {
        flushSynchronously()
        lock.lock()
        let memCount = ringBuffer.count
        lock.unlock()

        return ioQueue.sync {
            let fm = FileManager.default
            var totalBytes: Int64 = 0
            var filesCount = 0
            for name in [Self.previousFileName, Self.currentFileName] {
                let url = logsDirectory.appendingPathComponent(name)
                if let attrs = try? fm.attributesOfItem(atPath: url.path),
                   let size = attrs[.size] as? NSNumber {
                    totalBytes += size.int64Value
                    filesCount += 1
                }
            }
            return NornirLogStorageStats(
                memoryEntryCount: memCount,
                memoryEntryLimit: Self.maxMemoryEntries,
                diskBytesUsed: totalBytes,
                diskBytesLimit: Self.maxTotalDiskBytes,
                fileCount: filesCount
            )
        }
    }

    func clearAllLogs() {
        lock.lock()
        ringBuffer.removeAll(keepingCapacity: false)
        pendingDiskLines.removeAll(keepingCapacity: false)
        flushScheduled = false
        lock.unlock()

        ioQueue.sync {
            let fm = FileManager.default
            for dir in [logsDirectory, exportDirectory] {
                if let files = try? fm.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil) {
                    for f in files { try? fm.removeItem(at: f) }
                }
            }
        }
    }

    /// Exports a single sanitized diagnostic bundle file for ShareLink / AirDrop / WeChat sharing.
    /// Automatically deletes stale temporary exports so tmp never accumulates clutter.
    func createShareableLogFile() -> URL? {
        flushSynchronously()
        return ioQueue.sync {
            cleanupStaleExportsOnIOQueue()
            let fm = FileManager.default
            try? fm.createDirectory(at: exportDirectory, withIntermediateDirectories: true)

            let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0"
            let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "1"
            let osVer = ProcessInfo.processInfo.operatingSystemVersionString
            let nowStr = Self.formatTimestamp(Date())

            var sections: [String] = []
            sections.append("""
            === Nornir 诊断日志报告 ===
            导出时间: \(nowStr)
            应用版本: \(version) (\(build))
            系统版本: \(osVer)
            配额上限: 磁盘 \(Self.maxTotalDiskBytes / 1024) KB (双文件轮转) / 内存 \(Self.maxMemoryEntries) 条
            隐私说明: 已自动脱敏 API Key 与图片 Base64 数据
            ========================================
            """)

            let prevURL = logsDirectory.appendingPathComponent(Self.previousFileName)
            let currURL = logsDirectory.appendingPathComponent(Self.currentFileName)

            if let prev = try? String(contentsOf: prevURL, encoding: .utf8), !prev.isEmpty {
                sections.append("--- 历史轮转日志 (previous) ---\n\(prev)")
            }
            if let curr = try? String(contentsOf: currURL, encoding: .utf8), !curr.isEmpty {
                sections.append("--- 当前日志 (current) ---\n\(curr)")
            }
            if sections.count == 1 {
                lock.lock()
                let memLines = ringBuffer.map(\.formattedLine).joined(separator: "\n")
                lock.unlock()
                sections.append(memLines.isEmpty ? "（当前暂无日志记录）" : memLines)
            }

            let fileStamp = Self.formatFileStamp(Date())
            let outURL = exportDirectory.appendingPathComponent("Nornir-Logs-\(fileStamp).txt")
            let content = sections.joined(separator: "\n\n")
            do {
                try content.write(to: outURL, atomically: true, encoding: .utf8)
                return outURL
            } catch {
                return nil
            }
        }
    }

    // MARK: - Privacy Sanitization & Bounded Formatting

    static func sanitizeAndTruncate(_ raw: String) -> String {
        var text = raw.replacingOccurrences(of: "\r\n", with: " ")
            .replacingOccurrences(of: "\n", with: " ")

        // Redact Bearer tokens
        text = text.replacingOccurrences(
            of: #"(?i)Bearer\s+[A-Za-z0-9._\-]{8,}"#,
            with: "Bearer [REDACTED]",
            options: .regularExpression
        )
        // Redact common API keys (sk-..., rk-..., ark-...)
        text = text.replacingOccurrences(
            of: #"\b(sk|rk|pk)-[A-Za-z0-9_\-]{12,}\b"#,
            with: "[REDACTED_KEY]",
            options: .regularExpression
        )
        // Redact inline base64 data URLs
        text = text.replacingOccurrences(
            of: #"data:image/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=]{24,}"#,
            with: "[IMAGE_BASE64_OMITTED]",
            options: .regularExpression
        )

        if text.count > maxMessageLength {
            let idx = text.index(text.startIndex, offsetBy: maxMessageLength)
            text = String(text[..<idx]) + "…"
        }
        return text
    }

    static func formatTimestamp(_ date: Date) -> String {
        let cal = Calendar.current
        let c = cal.dateComponents([.year, .month, .day, .hour, .minute, .second, .nanosecond], from: date)
        let ms = (c.nanosecond ?? 0) / 1_000_000
        return String(
            format: "%04d-%02d-%02d %02d:%02d:%02d.%03d",
            c.year ?? 2026, c.month ?? 1, c.day ?? 1,
            c.hour ?? 0, c.minute ?? 0, c.second ?? 0, ms
        )
    }

    private static func formatFileStamp(_ date: Date) -> String {
        let cal = Calendar.current
        let c = cal.dateComponents([.year, .month, .day, .hour, .minute, .second], from: date)
        return String(
            format: "%04d%02d%02d-%02d%02d%02d",
            c.year ?? 2026, c.month ?? 1, c.day ?? 1,
            c.hour ?? 0, c.minute ?? 0, c.second ?? 0
        )
    }

    // MARK: - Private Rotating Disk Engine (512 KB Hard Cap)

    private func ensureDirectoriesExcludedFromBackup() {
        let fm = FileManager.default
        try? fm.createDirectory(at: logsDirectory, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        var mutableDir = logsDirectory
        try? mutableDir.setResourceValues(values)
    }

    private func flushPendingToDiskOnIOQueue() {
        lock.lock()
        guard !pendingDiskLines.isEmpty else {
            lock.unlock()
            return
        }
        let batch = pendingDiskLines
        pendingDiskLines.removeAll(keepingCapacity: true)
        lock.unlock()

        ensureDirectoriesExcludedFromBackup()

        let chunk = (batch.joined(separator: "\n") + "\n")
        guard let data = chunk.data(using: .utf8), !data.isEmpty else { return }

        let currentURL = logsDirectory.appendingPathComponent(Self.currentFileName)
        let previousURL = logsDirectory.appendingPathComponent(Self.previousFileName)
        let fm = FileManager.default

        let currentSize = ((try? fm.attributesOfItem(atPath: currentURL.path)[.size]) as? NSNumber)?.int64Value ?? 0
        if currentSize + Int64(data.count) > Self.maxSingleFileBytes {
            // Rotate current -> previous (strictly overwriting previous so total <= 2 * 256 KB = 512 KB)
            try? fm.removeItem(at: previousURL)
            if fm.fileExists(atPath: currentURL.path) {
                try? fm.moveItem(at: currentURL, to: previousURL)
            }
        }

        // Guard against an unexpectedly huge single batch exceeding single-file cap
        let writeData: Data = data.count > Int(Self.maxSingleFileBytes)
            ? data.suffix(Int(Self.maxSingleFileBytes))
            : data

        if fm.fileExists(atPath: currentURL.path),
           let handle = try? FileHandle(forWritingTo: currentURL) {
            defer { try? handle.close() }
            _ = try? handle.seekToEnd()
            try? handle.write(contentsOf: writeData)
        } else {
            try? writeData.write(to: currentURL, options: .atomic)
        }
    }

    private func pruneExpiredFilesOnIOQueue() {
        let fm = FileManager.default
        guard let files = try? fm.contentsOfDirectory(
            at: logsDirectory,
            includingPropertiesForKeys: [.contentModificationDateKey, .fileSizeKey]
        ) else { return }

        let cutoff = Date().addingTimeInterval(-Self.maxFileAgeSeconds)
        for file in files {
            let name = file.lastPathComponent
            // Delete any unexpected stray files or files older than 7 days
            if name != Self.currentFileName && name != Self.previousFileName {
                try? fm.removeItem(at: file)
                continue
            }
            if let vals = try? file.resourceValues(forKeys: [.contentModificationDateKey]),
               let modDate = vals.contentModificationDate,
               modDate < cutoff {
                try? fm.removeItem(at: file)
            }
        }
    }

    private func cleanupStaleExportsOnIOQueue() {
        let fm = FileManager.default
        guard let files = try? fm.contentsOfDirectory(
            at: exportDirectory,
            includingPropertiesForKeys: [.contentModificationDateKey]
        ) else { return }
        let cutoff = Date().addingTimeInterval(-3600)
        for file in files {
            if let vals = try? file.resourceValues(forKeys: [.contentModificationDateKey]),
               let modDate = vals.contentModificationDate,
               modDate < cutoff {
                try? fm.removeItem(at: file)
            }
        }
    }
}
