package com.nornir.app.system

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import com.nornir.app.BuildConfig
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

enum class NornirLogLevel(val tag: String, val priority: Int) {
    DEBUG("DEBUG", 0),
    INFO("INFO", 1),
    WARNING("WARN", 2),
    ERROR("ERROR", 3)
}

enum class NornirLogCategory(val tag: String, val title: String) {
    APP("APP", "系统"),
    AI("AI", "AI"),
    SPEECH("SPEECH", "语音"),
    TRAIN("TRAIN", "训练"),
    MEALS("MEALS", "饮食"),
    SPEND("SPEND", "账单"),
    SHORTCUT("SHORTCUT", "快捷方式")
}

data class NornirLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val level: NornirLogLevel,
    val category: NornirLogCategory,
    val message: String
) {
    val formattedLine: String
        get() = "${NornirLogStore.formatTimestamp(timestampMs)} [${level.tag}] [${category.tag}] $message"
}

data class NornirLogStorageStats(
    val memoryEntryCount: Int,
    val memoryEntryLimit: Int,
    val diskBytesUsed: Long,
    val diskBytesLimit: Long,
    val fileCount: Int
) {
    val diskUsedKb: Int get() = ceil(diskBytesUsed / 1024.0).toInt()
    val diskLimitKb: Int get() = (diskBytesLimit / 1024L).toInt()
}

/**
 * Strictly bounded diagnostic logger (1:1 parity with iOS NornirLogStore.swift).
 * - Memory cap: fixed 300-entry ring buffer, each line truncated <= 512 chars (~160 KB max RAM).
 * - Disk cap: 2 rotating files in cacheDir/nornir_logs (256 KB × 2 = 512 KB hard ceiling), 7-day TTL.
 * - Privacy: automatically redacts Bearer tokens, API keys, and inline base64 image strings.
 */
object NornirLogStore {
    const val MAX_MEMORY_ENTRIES = 300
    const val MAX_MESSAGE_LENGTH = 512
    const val MAX_SINGLE_FILE_BYTES = 256L * 1024L
    const val MAX_TOTAL_DISK_BYTES = 512L * 1024L
    const val MAX_FILE_AGE_MS = 7L * 24L * 3600L * 1000L

    private const val CURRENT_FILE = "nornir.current.log"
    private const val PREVIOUS_FILE = "nornir.previous.log"

    private val lock = Any()
    private val ringBuffer = ArrayDeque<NornirLogEntry>(MAX_MEMORY_ENTRIES + 1)
    private val pendingLines = mutableListOf<String>()
    private var scheduledFlush: ScheduledFuture<*>? = null

    private val ioExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "nornir-log-io").apply { isDaemon = true }
    }

    @Volatile
    private var logsDir: File? = null

    @Volatile
    private var exportDir: File? = null

    private val timestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val fileStampFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)

    private val bearerRegex = Regex("""(?i)Bearer\s+[A-Za-z0-9._\-]{8,}""")
    private val apiKeyRegex = Regex("""\b(sk|rk|pk)-[A-Za-z0-9_\-]{12,}\b""")
    private val base64ImgRegex = Regex("""data:image/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=]{24,}""")

    fun init(context: Context) {
        initWithDirectories(
            File(context.applicationContext.cacheDir, "nornir_logs"),
            File(context.applicationContext.cacheDir, "nornir_log_export")
        )
        info(
            NornirLogCategory.APP,
            "App 启动 v${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE}) · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}"
        )
    }

    internal fun initWithDirectories(logsDirectory: File, exportDirectory: File) {
        logsDir = logsDirectory.apply { mkdirs() }
        exportDir = exportDirectory.apply { mkdirs() }
        ioExecutor.execute {
            pruneExpiredFiles()
            cleanupStaleExports()
        }
    }

    fun log(level: NornirLogLevel, category: NornirLogCategory, message: String) {
        val clean = sanitizeAndTruncate(message)
        val entry = NornirLogEntry(level = level, category = category, message = clean)
        val formatted = entry.formattedLine

        runCatching {
            when (level) {
                NornirLogLevel.DEBUG -> Log.d("Nornir/${category.tag}", clean)
                NornirLogLevel.INFO -> Log.i("Nornir/${category.tag}", clean)
                NornirLogLevel.WARNING -> Log.w("Nornir/${category.tag}", clean)
                NornirLogLevel.ERROR -> Log.e("Nornir/${category.tag}", clean)
            }
        }

        var flushNow = false
        var scheduleDelayed = false
        synchronized(lock) {
            ringBuffer.addLast(entry)
            while (ringBuffer.size > MAX_MEMORY_ENTRIES) {
                ringBuffer.removeFirst()
            }
            if (logsDir != null) {
                pendingLines.add(formatted)
                if (level == NornirLogLevel.ERROR || pendingLines.size >= 25) {
                    flushNow = true
                    scheduledFlush?.cancel(false)
                    scheduledFlush = null
                } else if (scheduledFlush == null || scheduledFlush?.isDone == true) {
                    scheduleDelayed = true
                }
            }
        }

        if (flushNow) {
            ioExecutor.execute { flushPendingToDisk() }
        } else if (scheduleDelayed) {
            synchronized(lock) {
                scheduledFlush = ioExecutor.schedule({ flushPendingToDisk() }, 1500L, TimeUnit.MILLISECONDS)
            }
        }
    }

    fun info(category: NornirLogCategory, message: String) = log(NornirLogLevel.INFO, category, message)
    fun warn(category: NornirLogCategory, message: String) = log(NornirLogLevel.WARNING, category, message)
    fun error(category: NornirLogCategory, message: String) = log(NornirLogLevel.ERROR, category, message)

    fun recentEntries(): List<NornirLogEntry> = synchronized(lock) { ringBuffer.toList() }

    fun flushSynchronously() {
        runCatching { ioExecutor.submit { flushPendingToDisk() }.get(3, TimeUnit.SECONDS) }
    }

    fun storageStats(): NornirLogStorageStats {
        flushSynchronously()
        val memCount = synchronized(lock) { ringBuffer.size }
        val dir = logsDir
        var totalBytes = 0L
        var files = 0
        if (dir != null) {
            for (name in listOf(PREVIOUS_FILE, CURRENT_FILE)) {
                val f = File(dir, name)
                if (f.exists()) {
                    totalBytes += f.length()
                    files += 1
                }
            }
        }
        return NornirLogStorageStats(
            memoryEntryCount = memCount,
            memoryEntryLimit = MAX_MEMORY_ENTRIES,
            diskBytesUsed = totalBytes,
            diskBytesLimit = MAX_TOTAL_DISK_BYTES,
            fileCount = files
        )
    }

    fun clearAllLogs() {
        synchronized(lock) {
            ringBuffer.clear()
            pendingLines.clear()
            scheduledFlush?.cancel(false)
            scheduledFlush = null
        }
        runCatching {
            ioExecutor.submit {
                logsDir?.listFiles()?.forEach { it.delete() }
                exportDir?.listFiles()?.forEach { it.delete() }
            }.get(3, TimeUnit.SECONDS)
        }
    }

    fun createShareableLogFile(): File? {
        flushSynchronously()
        val expDir = exportDir ?: return null
        val logDir = logsDir
        return runCatching {
            ioExecutor.submit<File?> {
                cleanupStaleExports()
                expDir.mkdirs()

                val header = buildString {
                    appendLine("=== Nornir 诊断日志报告 ===")
                    appendLine("导出时间: ${formatTimestamp(System.currentTimeMillis())}")
                    appendLine("应用版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("设备系统: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
                    appendLine("配额上限: 磁盘 ${MAX_TOTAL_DISK_BYTES / 1024} KB (双文件轮转) / 内存 $MAX_MEMORY_ENTRIES 条")
                    appendLine("隐私说明: 已自动脱敏 API Key 与图片 Base64 数据")
                    appendLine("========================================")
                }

                val sections = mutableListOf(header)
                if (logDir != null) {
                    val prev = File(logDir, PREVIOUS_FILE)
                    val curr = File(logDir, CURRENT_FILE)
                    if (prev.exists() && prev.length() > 0) {
                        sections.add("--- 历史轮转日志 (previous) ---\n${prev.readText(Charsets.UTF_8)}")
                    }
                    if (curr.exists() && curr.length() > 0) {
                        sections.add("--- 当前日志 (current) ---\n${curr.readText(Charsets.UTF_8)}")
                    }
                }
                if (sections.size == 1) {
                    val mem = recentEntries().joinToString("\n") { it.formattedLine }
                    sections.add(mem.ifEmpty { "（当前暂无日志记录）" })
                }

                val stamp = fileStampFormatter.format(Instant.now().atZone(ZoneId.systemDefault()))
                val outFile = File(expDir, "Nornir-Logs-$stamp.txt")
                outFile.writeText(sections.joinToString("\n\n"), Charsets.UTF_8)
                outFile
            }.get(4, TimeUnit.SECONDS)
        }.getOrNull()
    }

    fun buildShareIntent(context: Context): Intent? {
        val file = createShareableLogFile() ?: return null
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Nornir 诊断日志")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun sanitizeAndTruncate(raw: String): String {
        var text = raw.replace("\r\n", " ").replace("\n", " ")
        text = bearerRegex.replace(text, "Bearer [REDACTED]")
        text = apiKeyRegex.replace(text, "[REDACTED_KEY]")
        text = base64ImgRegex.replace(text, "[IMAGE_BASE64_OMITTED]")
        return if (text.length > MAX_MESSAGE_LENGTH) text.take(MAX_MESSAGE_LENGTH) + "…" else text
    }

    fun formatTimestamp(epochMs: Long): String =
        timestampFormatter.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

    private fun flushPendingToDisk() {
        val dir = logsDir ?: return
        val batch = synchronized(lock) {
            if (pendingLines.isEmpty()) return
            val copy = pendingLines.toList()
            pendingLines.clear()
            copy
        }
        dir.mkdirs()
        val bytes = (batch.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) return

        val current = File(dir, CURRENT_FILE)
        val previous = File(dir, PREVIOUS_FILE)
        val existingLen = if (current.exists()) current.length() else 0L
        if (existingLen + bytes.size > MAX_SINGLE_FILE_BYTES) {
            if (previous.exists()) previous.delete()
            if (current.exists()) current.renameTo(previous)
        }

        val toWrite = if (bytes.size > MAX_SINGLE_FILE_BYTES) {
            bytes.copyOfRange(bytes.size - MAX_SINGLE_FILE_BYTES.toInt(), bytes.size)
        } else {
            bytes
        }
        runCatching { current.appendBytes(toWrite) }
    }

    private fun pruneExpiredFiles() {
        val dir = logsDir ?: return
        val cutoff = System.currentTimeMillis() - MAX_FILE_AGE_MS
        dir.listFiles()?.forEach { file ->
            if (file.name != CURRENT_FILE && file.name != PREVIOUS_FILE) {
                file.delete()
            } else if (file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    private fun cleanupStaleExports() {
        val dir = exportDir ?: return
        val cutoff = System.currentTimeMillis() - 3600_000L
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) file.delete()
        }
    }
}
