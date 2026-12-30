package com.nornir.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

object DayKeyFormatter {
    private val zoneId: ZoneId get() = ZoneId.systemDefault()
    private val dayKeyFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    private val dotMonthDayFmt = DateTimeFormatter.ofPattern("MM.dd", Locale.US)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun dayKey(date: LocalDate): String = date.format(dayKeyFmt)

    fun dayKey(epochMillis: Long): String {
        val date = Instant.ofEpochMilli(epochMillis).atZone(zoneId).toLocalDate()
        return dayKey(date)
    }

    fun dateFromDayKey(dayKey: String): LocalDate? =
        runCatching { LocalDate.parse(dayKey, dayKeyFmt) }.getOrNull()

    fun monthPrefix(yearMonth: YearMonth): String =
        String.format(Locale.US, "%04d-%02d-", yearMonth.year, yearMonth.monthValue)

    fun monthTitle(yearMonth: YearMonth): String {
        val lang = L10n.currentLanguage
        val pattern = if (lang == AppLanguage.EN) "MMM yyyy" else "yyyy年M月"
        return yearMonth.format(DateTimeFormatter.ofPattern(pattern, lang.toLocale()))
    }

    fun shortDateTitle(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
        today -> L10n.t("今天")
        today.minusDays(1) -> L10n.t("昨天")
        else -> {
            val lang = L10n.currentLanguage
            val pattern = when (lang) {
                AppLanguage.EN -> "EEE, MMM d"
                AppLanguage.JA -> "M月d日(EEE)"
                else -> "M月d日 EEEE"
            }
            date.format(DateTimeFormatter.ofPattern(pattern, lang.toLocale()))
        }
    }

    fun timeString(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atZone(zoneId).format(timeFmt)

    fun combineDateWithCurrentTime(date: LocalDate): Long {
        val nowTime = LocalTime.now(zoneId).withNano(0)
        return date.atTime(nowTime).atZone(zoneId).toInstant().toEpochMilli()
    }

    fun startOfDayMillis(date: LocalDate): Long =
        date.atStartOfDay(zoneId).toInstant().toEpochMilli()

    /**
     * Monday-first calendar grid for a month, matching iOS TrainView.monthDates.
     */
    fun monthDates(yearMonth: YearMonth): List<LocalDate?> {
        val firstDay = yearMonth.atDay(1)
        val leadingBlanks = firstDay.dayOfWeek.value - DayOfWeek.MONDAY.value // Mon=0 .. Sun=6
        val result = MutableList<LocalDate?>(leadingBlanks) { null }
        for (day in 1..yearMonth.lengthOfMonth()) {
            result.add(yearMonth.atDay(day))
        }
        return result
    }

    /**
     * Monday-first 7-day week containing [date].
     */
    fun weekDates(date: LocalDate): List<LocalDate> {
        val monday = weekStartDate(date)
        return (0L..6L).map { monday.plusDays(it) }
    }

    fun weekStartDate(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun weekStartKey(date: LocalDate): String = dayKey(weekStartDate(date))

    fun weekRangeLabel(date: LocalDate): String {
        val start = weekStartDate(date)
        val end = start.plusDays(6)
        return "${start.format(dotMonthDayFmt)} – ${end.format(dotMonthDayFmt)}"
    }

    fun weekRangeFullLabel(date: LocalDate): String {
        val start = weekStartDate(date)
        val end = start.plusDays(6)
        return "${monthDayLabel(start)} — ${monthDayLabel(end)}"
    }

    fun monthDayLabel(date: LocalDate): String {
        val lang = L10n.currentLanguage
        val pattern = if (lang == AppLanguage.EN) "MMM d" else "M月d日"
        return date.format(DateTimeFormatter.ofPattern(pattern, lang.toLocale()))
    }

    fun weekdayShortLabel(isoWeekday: Int): String {
        val labels = when (L10n.currentLanguage) {
            AppLanguage.EN -> listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            AppLanguage.JA -> listOf("月", "火", "水", "木", "金", "土", "日")
            else -> listOf("一", "二", "三", "四", "五", "六", "日")
        }
        return labels.getOrElse(isoWeekday - 1) { labels[0] }
    }

    fun weekdayFullLabel(isoWeekday: Int): String = when (L10n.currentLanguage) {
        AppLanguage.EN -> weekdayShortLabel(isoWeekday)
        AppLanguage.JA -> "${weekdayShortLabel(isoWeekday)}曜"
        AppLanguage.ZH_HANT -> "週${weekdayShortLabel(isoWeekday)}"
        else -> "周${weekdayShortLabel(isoWeekday)}"
    }

    fun formatDurationMMSS(seconds: Int): String {
        val clamped = seconds.coerceAtLeast(0)
        val hrs = clamped / 3600
        val mins = (clamped % 3600) / 60
        val secs = clamped % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}
