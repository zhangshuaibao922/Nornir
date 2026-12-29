package com.nornir.app.system

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.prefs.ConfigStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset

data class WorkoutCalendarSummary(
    val title: String,
    val notes: String
)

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

    suspend fun syncWorkoutDay(date: LocalDate, logs: List<WorkoutSetLogEntity>): Boolean =
        withContext(Dispatchers.IO) {
            val config = configStore.currentConfig()
            if (!config.syncCalendar) return@withContext false
            if (!hasCalendarPermission()) return@withContext false

            val calendarId = findOrCreateWorkoutCalendar() ?: return@withContext false
            val dayStartUtc = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val dayEndUtc = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val existingEventId = findExistingEventId(calendarId, dayStartUtc, dayEndUtc)

            val summary = formatWorkoutSummary(logs)
            if (summary == null) {
                if (existingEventId != null) {
                    val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingEventId)
                    return@withContext runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
                }
                return@withContext false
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

            runCatching {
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
                    if (desc.contains("由 Nornir 自动同步") || title.startsWith("🏋️ 训练")) {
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
            put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF24AD85.toInt())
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
         * Formats a clean four-phase title & structured notes body matching iOS CalendarSyncService.
         */
        fun formatWorkoutSummary(logs: List<WorkoutSetLogEntity>): WorkoutCalendarSummary? {
            if (logs.isEmpty()) return null
            val chronological = logs.sortedBy { it.performedAt }

            val activePhases = mutableListOf<WorkoutPhase>()
            val sections = mutableListOf<String>()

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
                        for (name in orderedNames) {
                            val setsText = grouped[name].orEmpty()
                                .joinToString(" / ") { it.formattedSummary }
                            lines.add("• $name：$setsText")
                        }
                    }
                    WorkoutPhase.WARMUP,
                    WorkoutPhase.CARDIO,
                    WorkoutPhase.STRETCH -> {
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
            val phaseTitles = activePhases.joinToString(" / ") { it.title }
            val title = "🏋️ 训练 · $phaseTitles"
            val notes = sections.joinToString("\n\n") + "\n\n由 Nornir 自动同步"
            return WorkoutCalendarSummary(title = title, notes = notes)
        }
    }
}
