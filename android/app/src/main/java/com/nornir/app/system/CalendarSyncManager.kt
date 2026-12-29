package com.nornir.app.system

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSessionEntity
import com.nornir.app.data.local.WorkoutSessionStatus
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.prefs.ConfigStore
import com.nornir.app.domain.DayKeyFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToInt

data class WorkoutCalendarSummary(
    val title: String,
    val notes: String
)

data class CalendarBatchSyncResult(
    val syncedDays: Int,
    val totalDays: Int,
    val errorMessage: String? = null
) {
    val statusText: String
        get() = when {
            !errorMessage.isNullOrBlank() -> errorMessage
            totalDays == 0 -> "已连接「Nornir 健身记录」日历：后续训练将自动汇总写入。"
            syncedDays == totalDays -> "已同步 $syncedDays 天训练记录到「Nornir 健身记录」日历。"
            else -> "已同步 $syncedDays/$totalDays 天训练记录到「Nornir 健身记录」日历。"
        }
}

/**
 * 1:1 port of iOS CalendarSyncService.swift using Android CalendarContract.
 * Creates, updates, or clears a single clean all-day event summarizing all four workout phases
 * in a dedicated "Nornir 健身记录" calendar.
 */
class CalendarSyncManager(
    private val context: Context,
    private val configStore: ConfigStore
) {
    fun hasCalendarPermission(): Boolean {
        val read = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
        val write = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR)
        return read == PackageManager.PERMISSION_GRANTED && write == PackageManager.PERMISSION_GRANTED
    }

    suspend fun syncWorkoutDay(
        date: LocalDate,
        logs: List<WorkoutSetLogEntity>,
        sessionTitle: String? = null,
        durationSeconds: Int = 0,
        ignorePreferenceFlag: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val config = configStore.currentConfig()
        if (!ignorePreferenceFlag && !config.syncCalendar) return@withContext false
        if (!hasCalendarPermission()) return@withContext false

        val calendarId = findOrCreateWorkoutCalendar() ?: return@withContext false
        writeEvent(calendarId, date, logs, sessionTitle, durationSeconds)
    }

    suspend fun syncAllWorkoutDays(
        logs: List<WorkoutSetLogEntity>,
        sessions: List<WorkoutSessionEntity> = emptyList()
    ): CalendarBatchSyncResult = withContext(Dispatchers.IO) {
        if (!hasCalendarPermission()) {
            return@withContext CalendarBatchSyncResult(0, 0, "未获得系统日历读写权限，请在系统设置中开启。")
        }
        val calendarId = findOrCreateWorkoutCalendar()
            ?: return@withContext CalendarBatchSyncResult(0, 0, "未找到可写入的系统日历账户。")

        val grouped = logs.groupBy { it.dayKey }
        val dayKeys = grouped.keys.sortedDescending()
        if (dayKeys.isEmpty()) {
            return@withContext CalendarBatchSyncResult(0, 0, null)
        }

        val completedSessionsByDay = sessions
            .filter { it.status == WorkoutSessionStatus.COMPLETED }
            .groupBy { it.dayKey }

        var synced = 0
        for (dk in dayKeys) {
            val dayDate = DayKeyFormatter.dateFromDayKey(dk) ?: continue
            val dayLogs = grouped[dk].orEmpty()
            if (dayLogs.isEmpty()) continue
            val daySessions = completedSessionsByDay[dk].orEmpty()
            val title = if (daySessions.size == 1) daySessions[0].title.takeIf { it.isNotBlank() } else null
            val duration = daySessions.sumOf { maxOf(0, it.durationSeconds) }
            if (writeEvent(calendarId, dayDate, dayLogs, title, duration)) {
                synced += 1
            }
        }
        CalendarBatchSyncResult(syncedDays = synced, totalDays = dayKeys.size)
    }

    private fun writeEvent(
        calendarId: Long,
        date: LocalDate,
        logs: List<WorkoutSetLogEntity>,
        sessionTitle: String?,
        durationSeconds: Int
    ): Boolean {
        val dayStartUtc = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dayEndUtc = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val existingEventId = findExistingEventId(calendarId, dayStartUtc, dayEndUtc)

        val summary = formatWorkoutSummary(logs, sessionTitle, durationSeconds)
        if (summary == null) {
            if (existingEventId != null) {
                val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingEventId)
                return runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
            }
            return false
        }

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, summary.title)
            put(CalendarContract.Events.DESCRIPTION, summary.notes)
            put(CalendarContract.Events.ALL_DAY, 1)
            put(CalendarContract.Events.DTSTART, dayStartUtc)
            put(CalendarContract.Events.DTEND, dayEndUtc)
            put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
        }

        return runCatching {
            if (existingEventId != null) {
                val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingEventId)
                context.contentResolver.update(uri, values, null, null) > 0
            } else {
                context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values) != null
            }
        }.getOrDefault(false)
    }

    private fun findExistingEventId(calendarId: Long, dayStartUtc: Long, dayEndUtc: Long): Long? {
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION
        )
        val selection = "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} < ? AND ${CalendarContract.Events.DELETED} = 0"
        val args = arrayOf(calendarId.toString(), dayStartUtc.toString(), dayEndUtc.toString())
        return runCatching {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val title = cursor.getString(1).orEmpty()
                    val desc = cursor.getString(2).orEmpty()
                    if (desc.contains("由 Nornir 自动同步") || title.startsWith("🏋️")) {
                        return cursor.getLong(0)
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun findOrCreateWorkoutCalendar(): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )

        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} = ?",
                arrayOf(CALENDAR_TITLE),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getLong(0)
            }
        }

        val syncAdapterUri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT_NAME)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()

        val values = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT_NAME)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, CALENDAR_TITLE)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CALENDAR_TITLE)
            put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF147357.toInt())
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, LOCAL_ACCOUNT_NAME)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
        }

        val createdId = runCatching {
            context.contentResolver.insert(syncAdapterUri, values)?.lastPathSegment?.toLongOrNull()
        }.getOrNull()
        if (createdId != null) return createdId

        return runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        }.getOrNull()
    }

    companion object {
        private const val CALENDAR_TITLE = "Nornir 健身记录"
        private const val LOCAL_ACCOUNT_NAME = "NornirLocal"

        /**
         * Formats a scannable title & structured four-phase workout summary matching iOS CalendarSyncService.
         */
        fun formatWorkoutSummary(
            logs: List<WorkoutSetLogEntity>,
            sessionTitle: String? = null,
            durationSeconds: Int = 0
        ): WorkoutCalendarSummary? {
            if (logs.isEmpty()) return null
            val chronological = logs.sortedBy { it.performedAt }

            val activePhases = mutableListOf<WorkoutPhase>()
            val sections = mutableListOf<String>()
            var distinctExerciseCount = 0

            for (phase in WorkoutPhase.entries) {
                val phaseLogs = chronological.filter { it.phase == phase }
                if (phaseLogs.isEmpty()) continue
                activePhases.add(phase)

                val lines = mutableListOf("【${phase.title}】")
                when (phase) {
                    WorkoutPhase.STRENGTH -> {
                        val orderedNames = mutableListOf<String>()
                        val grouped = linkedMapOf<String, MutableList<WorkoutSetLogEntity>>()
                        for (log in phaseLogs) {
                            if (log.equipmentNameSnapshot !in grouped) {
                                orderedNames.add(log.equipmentNameSnapshot)
                                grouped[log.equipmentNameSnapshot] = mutableListOf()
                            }
                            grouped[log.equipmentNameSnapshot]?.add(log)
                        }
                        distinctExerciseCount += orderedNames.size
                        for (name in orderedNames) {
                            val setsText = grouped[name].orEmpty()
                                .joinToString(" / ") { it.formattedSummary }
                            lines.add("• $name：$setsText")
                        }
                    }
                    WorkoutPhase.WARMUP,
                    WorkoutPhase.CARDIO,
                    WorkoutPhase.STRETCH -> {
                        distinctExerciseCount += phaseLogs.size
                        for (log in phaseLogs) {
                            val trimmedNote = log.note.trim()
                            val suffix = if (trimmedNote.isEmpty()) "" else "（$trimmedNote）"
                            lines.add("• ${log.equipmentNameSnapshot}：${log.formattedSummary}$suffix")
                        }
                    }
                }
                sections.add(lines.joinToString("\n"))
            }

            if (activePhases.isEmpty()) return null
            val strengthLogs = chronological.filter { it.phase == WorkoutPhase.STRENGTH }
            val totalSets = strengthLogs.size
            val totalVolumeKg = strengthLogs.sumOf { it.volumeInKg }.roundToInt()
            val totalTimedMinutes = chronological
                .filter { it.phase != WorkoutPhase.STRENGTH }
                .sumOf { it.durationMinutes }
            val prCount = strengthLogs.count { it.isPR }
            val cleanSessionTitle = sessionTitle?.trim().orEmpty()
            val phaseTitles = activePhases.joinToString(" / ") { it.title }
            val formattedVolume = NumberFormat.getIntegerInstance(Locale.US).format(totalVolumeKg)

            val title = when {
                cleanSessionTitle.isNotEmpty() -> when {
                    totalSets > 0 && totalVolumeKg > 0 -> "🏋️ $cleanSessionTitle · ${totalSets}组 · ${formattedVolume}kg"
                    totalSets > 0 -> "🏋️ $cleanSessionTitle · ${totalSets}组"
                    totalTimedMinutes > 0 -> "🏋️ $cleanSessionTitle · ${WorkoutSetLogEntity.cleanNumber(totalTimedMinutes)}分钟"
                    else -> "🏋️ $cleanSessionTitle"
                }
                totalSets > 0 && totalVolumeKg > 0 -> "🏋️ 训练 · ${totalSets}组 · ${formattedVolume}kg"
                totalSets > 0 -> "🏋️ 训练 · ${totalSets}组"
                totalTimedMinutes > 0 -> "🏋️ $phaseTitles · ${WorkoutSetLogEntity.cleanNumber(totalTimedMinutes)}分钟"
                else -> "🏋️ 训练 · $phaseTitles"
            }

            val overviewParts = mutableListOf<String>()
            if (distinctExerciseCount > 0) overviewParts.add("$distinctExerciseCount 个动作")
            if (totalSets > 0) overviewParts.add("$totalSets 组力量")
            if (totalVolumeKg > 0) overviewParts.add("容量 $formattedVolume kg")
            if (durationSeconds >= 60) {
                overviewParts.add("时长 ${(durationSeconds / 60.0).roundToInt()} 分钟")
            } else if (totalSets == 0 && totalTimedMinutes > 0) {
                overviewParts.add("时长 ${WorkoutSetLogEntity.cleanNumber(totalTimedMinutes)} 分钟")
            }
            if (prCount > 0) overviewParts.add("新 PR $prCount 项")

            val bodyBlocks = mutableListOf<String>()
            if (overviewParts.isNotEmpty()) {
                bodyBlocks.add("总览：${overviewParts.joinToString(" · ")}")
            }
            bodyBlocks.addAll(sections)
            bodyBlocks.add("由 Nornir 自动同步")

            return WorkoutCalendarSummary(
                title = title,
                notes = bodyBlocks.joinToString("\n\n")
            )
        }
    }
}
