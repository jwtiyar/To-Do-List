package io.github.jwtiyar.simplertask.utils

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

data class DayBounds(val startInclusive: Long, val endExclusive: Long)

/**
 * Local-calendar date math used by the dashboard and calendar. All boundaries are
 * computed through [ZoneId] rather than by adding fixed 24h offsets, so DST transitions
 * and timezone changes stay correct.
 */
object TaskDateUtils {

    const val STRIP_DAYS_BEFORE = 30L
    const val STRIP_DAYS_AFTER = 30L

    fun dayBounds(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): DayBounds =
        DayBounds(
            startInclusive = date.atStartOfDay(zone).toInstant().toEpochMilli(),
            endExclusive = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )

    fun weekStart(selected: LocalDate, locale: Locale = Locale.getDefault()): LocalDate {
        val firstDay: DayOfWeek = WeekFields.of(locale).firstDayOfWeek
        val diff = (selected.dayOfWeek.value - firstDay.value + 7) % 7
        return selected.minusDays(diff.toLong())
    }

    /** Half-open local bounds covering the locale week that contains [selected]. */
    fun weekBounds(
        selected: LocalDate,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault()
    ): DayBounds {
        val days = weekDays(selected, locale)
        return DayBounds(
            startInclusive = days.first().atStartOfDay(zone).toInstant().toEpochMilli(),
            endExclusive = days.last().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }

    /** Half-open local bounds covering the whole [month]. */
    fun monthBounds(month: YearMonth, zone: ZoneId = ZoneId.systemDefault()): DayBounds =
        DayBounds(
            startInclusive = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            endExclusive = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )

    /** Half-open local bounds covering all 42 cells rendered by [monthGridDays]. */
    fun monthGridBounds(
        month: YearMonth,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault()
    ): DayBounds {
        val gridDays = monthGridDays(month, locale)
        return DayBounds(
            startInclusive = gridDays.first().atStartOfDay(zone).toInstant().toEpochMilli(),
            endExclusive = gridDays.last().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }

    /** Seven consecutive local dates beginning at the locale-specific start of week. */
    fun weekDays(selected: LocalDate, locale: Locale = Locale.getDefault()): List<LocalDate> {
        val start = weekStart(selected, locale)
        return (0L..6L).map { start.plusDays(it) }
    }

    /** Consecutive local dates spanning [daysBefore] days before through [daysAfter] days after [center]. */
    fun dateStripDays(
        center: LocalDate,
        daysBefore: Long = STRIP_DAYS_BEFORE,
        daysAfter: Long = STRIP_DAYS_AFTER
    ): List<LocalDate> {
        require(daysBefore >= 0 && daysAfter >= 0) { "Day offsets must be non-negative" }
        return (-daysBefore..daysAfter).map { center.plusDays(it) }
    }

    /** Half-open local bounds covering all dates returned by [dateStripDays]. */
    fun dateStripBounds(
        center: LocalDate,
        daysBefore: Long = STRIP_DAYS_BEFORE,
        daysAfter: Long = STRIP_DAYS_AFTER,
        zone: ZoneId = ZoneId.systemDefault()
    ): DayBounds {
        val days = dateStripDays(center, daysBefore, daysAfter)
        return DayBounds(
            startInclusive = days.first().atStartOfDay(zone).toInstant().toEpochMilli(),
            endExclusive = days.last().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }

    /**
     * Six weeks of dates (42 cells) covering [month], padded with adjacent-month days so
     * every calendar row is complete and stable.
     */
    fun monthGridDays(month: YearMonth, locale: Locale = Locale.getDefault()): List<LocalDate> {
        val first = month.atDay(1)
        val gridStart = weekStart(first, locale)
        return (0L until 42L).map { gridStart.plusDays(it) }
    }

    /** Milliseconds from [nowMillis] until the next local midnight in [zone] (at least 1 ms). */
    fun millisUntilNextMidnight(
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Long {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return (nextMidnight - nowMillis).coerceAtLeast(1L)
    }
}
