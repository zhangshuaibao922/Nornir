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
    private val monthTitleFmt = DateTimeFormatter.ofPattern("yyyy年M月", Locale.SIMPLIFIED_CHINESE)
    private val shortDateFmt = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE)
    private val monthDayFmt = DateTimeFormatter.ofPattern("M月d日", Locale.SIMPLIFIED_CHINESE)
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

    fun monthTitle(yearMonth: YearMonth): String = yearMonth.format(monthTitleFmt)

    fun shortDateTitle(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> date.format(shortDateFmt)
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
        return "${start.format(monthDayFmt)} — ${end.format(monthDayFmt)}"
    }

    fun monthDayLabel(date: LocalDate): String = date.format(monthDayFmt)

    fun weekdayShortLabel(isoWeekday: Int): String = when (isoWeekday) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        7 -> "日"
        else -> "一"
    }

    fun weekdayFullLabel(isoWeekday: Int): String = "周${weekdayShortLabel(isoWeekday)}"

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
