package io.github.jwtiyar.simplertask.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class TaskDateUtilsTest {

    private val zone = ZoneId.of("Asia/Baghdad")

    @Test
    fun dayBounds_coversLocalDayWithHalfOpenEnd() {
        val date = LocalDate.of(2026, 12, 19)
        val bounds = TaskDateUtils.dayBounds(date, zone)

        assertEquals(
            ZonedDateTime.of(date, LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            bounds.startInclusive
        )
        assertEquals(
            ZonedDateTime.of(date.plusDays(1), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            bounds.endExclusive
        )
        assertTrue(bounds.endExclusive > bounds.startInclusive)
    }

    @Test
    fun dayBounds_followsDaylightSavingLength() {
        val dstZone = ZoneId.of("America/New_York")
        val springForward = TaskDateUtils.dayBounds(LocalDate.of(2026, 3, 8), dstZone)

        assertEquals(23L * 60 * 60 * 1000, springForward.endExclusive - springForward.startInclusive)
    }

    @Test
    fun weekStart_respectsLocaleFirstDayOfWeek() {
        val saturday = LocalDate.of(2026, 12, 19)

        assertEquals(DayOfWeek.SUNDAY, TaskDateUtils.weekStart(saturday, Locale.US).dayOfWeek)
        assertEquals(DayOfWeek.MONDAY, TaskDateUtils.weekStart(saturday, Locale.UK).dayOfWeek)
    }

    @Test
    fun weekDays_returnsSevenConsecutiveDatesContainingSelectedDay() {
        val selected = LocalDate.of(2026, 12, 19)
        val days = TaskDateUtils.weekDays(selected, Locale.US)

        assertEquals(7, days.size)
        assertTrue(days.contains(selected))
        days.zipWithNext().forEach { (current, next) ->
            assertEquals(current.plusDays(1), next)
        }
    }

    @Test
    fun weekBounds_spansExactlyOneLocaleWeek() {
        val selected = LocalDate.of(2026, 12, 19)
        val bounds = TaskDateUtils.weekBounds(selected, Locale.US, zone)

        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 12, 13), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(), bounds.startInclusive)
        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 12, 20), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(), bounds.endExclusive)
    }

    @Test
    fun monthGridDays_returnsSixCompleteWeeks() {
        val month = YearMonth.of(2026, 12)
        val grid = TaskDateUtils.monthGridDays(month, Locale.US)

        assertEquals(42, grid.size)
        assertEquals(TaskDateUtils.weekStart(month.atDay(1), Locale.US), grid.first())
        assertEquals(grid.first().plusDays(41), grid.last())
        grid.zipWithNext().forEach { (current, next) ->
            assertEquals(current.plusDays(1), next)
        }
        (1..month.lengthOfMonth()).forEach { day ->
            assertTrue(grid.contains(month.atDay(day)))
        }
    }

    @Test
    fun monthBounds_coversWholeLocalMonth() {
        val month = YearMonth.of(2026, 2)
        val bounds = TaskDateUtils.monthBounds(month, zone)

        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 2, 1), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            bounds.startInclusive
        )
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 3, 1), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            bounds.endExclusive
        )
    }

    @Test
    fun monthGridBounds_coversAll42GridCells() {
        val month = YearMonth.of(2026, 12)

        val usGrid = TaskDateUtils.monthGridDays(month, Locale.US)
        val usBounds = TaskDateUtils.monthGridBounds(month, Locale.US, zone)
        assertEquals(
            ZonedDateTime.of(usGrid.first(), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            usBounds.startInclusive
        )
        assertEquals(
            ZonedDateTime.of(usGrid.last().plusDays(1), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            usBounds.endExclusive
        )
        assertTrue(usGrid.first().isBefore(month.atDay(1)))
        assertTrue(usGrid.last().isAfter(month.atEndOfMonth()))

        val ukGrid = TaskDateUtils.monthGridDays(month, Locale.UK)
        val ukBounds = TaskDateUtils.monthGridBounds(month, Locale.UK, zone)
        assertEquals(
            ZonedDateTime.of(ukGrid.first(), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            ukBounds.startInclusive
        )
        assertEquals(
            ZonedDateTime.of(ukGrid.last().plusDays(1), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            ukBounds.endExclusive
        )
    }

    @Test
    fun millisUntilNextMidnight_computesLocalDelayIncludingDst() {
        val lateEvening = ZonedDateTime.of(LocalDate.of(2026, 12, 19), LocalTime.of(23, 59, 30), zone)
            .toInstant().toEpochMilli()
        assertEquals(30_000L, TaskDateUtils.millisUntilNextMidnight(lateEvening, zone))

        val nyZone = ZoneId.of("America/New_York")
        val springStart = ZonedDateTime.of(LocalDate.of(2026, 3, 8), LocalTime.MIDNIGHT, nyZone)
            .toInstant().toEpochMilli()
        assertEquals(23L * 60 * 60 * 1000, TaskDateUtils.millisUntilNextMidnight(springStart, nyZone))

        val fallStart = ZonedDateTime.of(LocalDate.of(2026, 11, 1), LocalTime.MIDNIGHT, nyZone)
            .toInstant().toEpochMilli()
        assertEquals(25L * 60 * 60 * 1000, TaskDateUtils.millisUntilNextMidnight(fallStart, nyZone))
    }

    @Test
    fun dateStripDays_returnsSixtyOneConsecutiveDaysCenteredOnTarget() {
        val center = LocalDate.of(2026, 12, 20)
        val days = TaskDateUtils.dateStripDays(center)

        assertEquals(61, days.size)
        assertEquals(center.minusDays(30), days.first())
        assertEquals(center, days[30])
        assertEquals(center.plusDays(30), days.last())
        days.zipWithNext().forEach { (current, next) ->
            assertEquals(current.plusDays(1), next)
        }
    }

    @Test
    fun dateStripBounds_coversEntireStripIncludingDst() {
        val nyZone = ZoneId.of("America/New_York")
        val center = LocalDate.of(2026, 3, 8) // US DST spring-forward date
        val days = TaskDateUtils.dateStripDays(center)
        val bounds = TaskDateUtils.dateStripBounds(center, zone = nyZone)

        assertEquals(
            ZonedDateTime.of(days.first(), LocalTime.MIDNIGHT, nyZone).toInstant().toEpochMilli(),
            bounds.startInclusive
        )
        assertEquals(
            ZonedDateTime.of(days.last().plusDays(1), LocalTime.MIDNIGHT, nyZone).toInstant().toEpochMilli(),
            bounds.endExclusive
        )
    }
}
