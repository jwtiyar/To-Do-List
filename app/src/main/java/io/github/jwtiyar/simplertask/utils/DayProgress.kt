package io.github.jwtiyar.simplertask.utils

import io.github.jwtiyar.simplertask.data.local.entity.Task
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Task counts for one local calendar day. */
data class DaySummary(val total: Int = 0, val completed: Int = 0) {
    val pending: Int get() = (total - completed).coerceAtLeast(0)
    val hasTasks: Boolean get() = total > 0
    val isComplete: Boolean get() = total > 0 && completed >= total
    val progress: Float get() = if (total == 0) 0f else (completed.toFloat() / total).coerceIn(0f, 1f)
}

/** One cell of the week strip on the Today dashboard. */
data class WeekDayState(
    val date: LocalDate,
    val summary: DaySummary = DaySummary(),
    val isToday: Boolean = false,
    val isSelected: Boolean = false,
    val showMonth: Boolean = false
)

/**
 * Pure local-calendar math for the Today dashboard and the calendar browser.
 * Every grouping uses [ZoneId] local dates so DST and timezone changes stay correct.
 */
object DayProgress {

    fun dateOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    /** Counts non-archived tasks due inside the half-open local-day window. */
    fun summarize(tasks: List<Task>, startInclusive: Long, endExclusive: Long): DaySummary {
        var total = 0
        var completed = 0
        tasks.forEach { task ->
            if (task.isArchived) return@forEach
            val due = task.dueDateMillis ?: return@forEach
            if (due >= startInclusive && due < endExclusive) {
                total++
                if (task.isCompleted) completed++
            }
        }
        return DaySummary(total, completed)
    }

    /** Groups non-archived, dated tasks by their local due date. */
    fun summariesByDate(tasks: List<Task>, zone: ZoneId = ZoneId.systemDefault()): Map<LocalDate, DaySummary> {
        val result = mutableMapOf<LocalDate, DaySummary>()
        tasks.forEach { task ->
            if (task.isArchived) return@forEach
            val due = task.dueDateMillis ?: return@forEach
            val date = dateOf(due, zone)
            val current = result[date] ?: DaySummary()
            result[date] = current.copy(
                total = current.total + 1,
                completed = current.completed + if (task.isCompleted) 1 else 0
            )
        }
        return result
    }

    fun weekState(
        weekDays: List<LocalDate>,
        summaries: Map<LocalDate, DaySummary>,
        today: LocalDate,
        selectedDay: LocalDate?
    ): List<WeekDayState> = weekDays.mapIndexed { index, date ->
        WeekDayState(
            date = date,
            summary = summaries[date] ?: DaySummary(),
            isToday = date == today,
            isSelected = date == selectedDay,
            showMonth = index == 0 || date.dayOfMonth == 1
        )
    }

    /** Pending, non-archived tasks due before the start of today. */
    fun overdueCount(tasks: List<Task>, todayStartMillis: Long): Int = tasks.count { task ->
        !task.isArchived && !task.isCompleted &&
            task.dueDateMillis != null && task.dueDateMillis!! < todayStartMillis
    }
}
