package io.github.jwtiyar.simplertask.utils

import io.github.jwtiyar.simplertask.data.local.entity.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DayProgressTest {

    private val zone = ZoneId.of("Asia/Baghdad")

    private fun at(date: LocalDate, hour: Int = 9, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun task(
        id: Int,
        due: Long?,
        completed: Boolean = false,
        archived: Boolean = false
    ) = Task(
        id = id,
        title = "Task $id",
        description = "",
        dueDateMillis = due,
        isCompleted = completed,
        isArchived = archived
    )

    @Test
    fun summarize_countsOnlyActiveTasksInsideLocalDay() {
        val day = LocalDate.of(2026, 12, 19)
        val bounds = TaskDateUtils.dayBounds(day, zone)
        val tasks = listOf(
            task(1, at(day, 8), completed = true),
            task(2, at(day, 23, 59)),
            task(3, at(day.plusDays(1), 0, 0)),
            task(4, at(day, 10), archived = true),
            task(5, null),
            task(6, at(day.minusDays(1), 23, 59), completed = true)
        )

        val summary = DayProgress.summarize(tasks, bounds.startInclusive, bounds.endExclusive)

        assertEquals(2, summary.total)
        assertEquals(1, summary.completed)
        assertEquals(1, summary.pending)
        assertFalse(summary.isComplete)
        assertEquals(0.5f, summary.progress, 0.0001f)
    }

    @Test
    fun summariesByDate_groupsTasksPerLocalDateAndSkipsArchived() {
        val monday = LocalDate.of(2026, 12, 14)
        val tasks = listOf(
            task(1, at(monday, 0, 0)),
            task(2, at(monday, 12), completed = true),
            task(3, at(monday.plusDays(2), 18)),
            task(4, at(monday.plusDays(2), 19), archived = true),
            task(5, null)
        )

        val summaries = DayProgress.summariesByDate(tasks, zone)

        assertEquals(DaySummary(total = 2, completed = 1), summaries[monday])
        assertEquals(DaySummary(total = 1, completed = 0), summaries[monday.plusDays(2)])
        assertEquals(2, summaries.size)
    }

    @Test
    fun summariesByDate_respectsCallerTimeZoneAcrossMidnight() {
        val instant = LocalDate.of(2026, 12, 19).atTime(23, 30).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val tasks = listOf(task(1, instant))

        val utc = DayProgress.summariesByDate(tasks, ZoneId.of("UTC"))
        val baghdad = DayProgress.summariesByDate(tasks, zone)

        assertEquals(1, utc[LocalDate.of(2026, 12, 19)]?.total)
        assertEquals(1, baghdad[LocalDate.of(2026, 12, 20)]?.total)
    }

    @Test
    fun weekState_marksTodaySelectedAndMissingDays() {
        val today = LocalDate.of(2026, 12, 15)
        val selected = LocalDate.of(2026, 12, 16)
        val week = TaskDateUtils.weekDays(today, java.util.Locale.US)
        val summaries = mapOf(
            today to DaySummary(total = 4, completed = 4),
            selected to DaySummary(total = 2, completed = 1)
        )

        val state = DayProgress.weekState(week, summaries, today, selected)

        assertEquals(7, state.size)
        val todayCell = state.first { it.date == today }
        assertTrue(todayCell.isToday)
        assertFalse(todayCell.isSelected)
        assertTrue(todayCell.summary.isComplete)
        assertEquals(1f, todayCell.summary.progress, 0.0001f)

        val selectedCell = state.first { it.date == selected }
        assertTrue(selectedCell.isSelected)
        assertEquals(DaySummary(total = 2, completed = 1), selectedCell.summary)

        val emptyCell = state.first { it.date == today.minusDays(1) }
        assertEquals(DaySummary(), emptyCell.summary)
        assertFalse(emptyCell.summary.hasTasks)
    }

    @Test
    fun overdueCount_countsPendingUnarchivedTasksBeforeTodayStart() {
        val today = LocalDate.of(2026, 12, 19)
        val todayStart = TaskDateUtils.dayBounds(today, zone).startInclusive
        val tasks = listOf(
            task(1, todayStart - 1),
            task(2, todayStart - 60_000, completed = true),
            task(3, todayStart - 60_000, archived = true),
            task(4, todayStart),
            task(5, todayStart + 60_000),
            task(6, null)
        )

        assertEquals(1, DayProgress.overdueCount(tasks, todayStart))
    }

    @Test
    fun daySummary_emptyDayHasNoProgressAndIsNotComplete() {
        val empty = DaySummary()

        assertFalse(empty.hasTasks)
        assertFalse(empty.isComplete)
        assertEquals(0f, empty.progress, 0.0001f)
        assertEquals(0, empty.pending)
        assertEquals(100, (DaySummary(total = 3, completed = 3).progress * 100).toInt())
    }

    @Test
    fun weekState_setsShowMonthOnFirstItemAndFirstOfMonthAndUpdatesOnWindowShift() {
        val today = LocalDate.of(2026, 12, 20)
        val initialDays = TaskDateUtils.dateStripDays(today)
        val initialState = DayProgress.weekState(initialDays, emptyMap(), today, null)

        val nov20 = initialState.first()
        val nov21Before = initialState.first { it.date == LocalDate.of(2026, 11, 21) }
        val dec01 = initialState.first { it.date == LocalDate.of(2026, 12, 1) }
        val jan01 = initialState.first { it.date == LocalDate.of(2027, 1, 1) }
        assertEquals(LocalDate.of(2026, 11, 20), nov20.date)
        assertTrue(nov20.showMonth)
        assertFalse(nov21Before.showMonth)
        assertTrue(dec01.showMonth)
        assertTrue(jan01.showMonth)

        val shiftedDays = TaskDateUtils.dateStripDays(today.plusDays(1))
        val shiftedState = DayProgress.weekState(shiftedDays, emptyMap(), today, null)
        val nov21After = shiftedState.first()
        assertEquals(LocalDate.of(2026, 11, 21), nov21After.date)
        assertTrue(nov21After.showMonth)
        assertTrue(nov21Before != nov21After)

        val revertedState = DayProgress.weekState(initialDays, emptyMap(), today, null)
        val nov21Reverted = revertedState.first { it.date == LocalDate.of(2026, 11, 21) }
        assertFalse(nov21Reverted.showMonth)
        assertTrue(nov21After != nov21Reverted)
    }
}
