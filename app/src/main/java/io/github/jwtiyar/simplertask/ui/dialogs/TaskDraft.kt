package io.github.jwtiyar.simplertask.ui.dialogs

import android.os.Bundle
import io.github.jwtiyar.simplertask.data.local.entity.Category
import io.github.jwtiyar.simplertask.data.local.entity.Priority
import io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import io.github.jwtiyar.simplertask.data.local.entity.Task
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Editable checklist row inside [TaskDraft]. */
data class SubtaskDraft(
    val id: Int = 0,
    val title: String = "",
    val isCompleted: Boolean = false
)

/**
 * Single source of truth for the task editor. The editor reads and writes only this
 * immutable snapshot, which keeps rotation, dirty-checking and save validation in one place.
 */
data class TaskDraft(
    val taskId: Int = 0,
    val title: String = "",
    val description: String = "",
    val priority: Priority = Priority.MEDIUM,
    val categoryId: Int? = null,
    val reminderEnabled: Boolean = false,
    val reminderDateUtcMillis: Long? = null,
    val reminderHour: Int = 9,
    val reminderMinute: Int = 0,
    val recurring: Boolean = false,
    val recurrenceType: RecurrenceType = RecurrenceType.DAILY,
    val recurrenceInterval: String = "1",
    val recurrenceHasEndDate: Boolean = false,
    val recurrenceEndDate: Long? = null,
    val subtasks: List<SubtaskDraft> = emptyList(),
    val expanded: Boolean = false
) {
    /** True when collapsed state would hide something the user already filled in. */
    val hasAdvancedContent: Boolean
        get() = description.isNotBlank() || priority != Priority.MEDIUM || recurring ||
            categoryId != null || subtasks.any { it.title.isNotBlank() }

    fun normalizedTitle(): String = title.trim()

    fun normalizedDescription(): String = description.trim()

    fun parsedInterval(): Int? = recurrenceInterval.trim().toIntOrNull()?.takeIf { it >= 1 }

    /** Local due moment derived from the selected UTC calendar day plus local time. */
    fun dueDateMillis(zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (!reminderEnabled) return null
        val utcDate = reminderDateUtcMillis ?: return null
        val localDate = Instant.ofEpochMilli(utcDate).atZone(ZoneOffset.UTC).toLocalDate()
        return localDate.atTime(reminderHour, reminderMinute).atZone(zone).toInstant().toEpochMilli()
    }

    /** True when the user-editable reminder date and time match [other]. */
    fun sameReminderAs(other: TaskDraft): Boolean =
        reminderEnabled == other.reminderEnabled &&
            reminderDateUtcMillis == other.reminderDateUtcMillis &&
            reminderHour == other.reminderHour &&
            reminderMinute == other.reminderMinute

    /**
     * Resolves the due timestamp to persist. Preserves [existingDueDateMillis] verbatim when
     * the reminder date and time were not changed relative to [baseline], so overdue tasks
     * whose stored timestamp has nonzero seconds/milliseconds can still be edited.
     */
    fun resolvedDueDateMillis(
        baseline: TaskDraft,
        existingDueDateMillis: Long?,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long? = if (reminderEnabled && existingDueDateMillis != null && sameReminderAs(baseline)) {
        existingDueDateMillis
    } else {
        dueDateMillis(zone)
    }

    fun toTask(existing: Task?, dueDateMillis: Long?): Task {
        val recurrence = if (recurring) recurrenceType else null
        val interval = if (recurring) parsedInterval() ?: 1 else 1
        val endDate = if (recurring && recurrenceHasEndDate) recurrenceEndDate else null
        return if (existing != null) {
            existing.copy(
                title = normalizedTitle(),
                description = normalizedDescription(),
                priority = priority,
                categoryId = categoryId,
                dueDateMillis = dueDateMillis,
                recurrenceType = recurrence,
                recurrenceInterval = interval,
                recurrenceEndDate = endDate
            )
        } else {
            Task(
                title = normalizedTitle(),
                description = normalizedDescription(),
                priority = priority,
                categoryId = categoryId,
                dueDateMillis = dueDateMillis,
                recurrenceType = recurrence,
                recurrenceInterval = interval,
                recurrenceEndDate = endDate
            )
        }
    }

    /** Non-blank checklist rows in display order, ready for persistence. */
    fun normalizedSubtasks(): List<SubtaskDraft> = subtasks.filter { it.title.isNotBlank() }

    fun toSubtasks(taskId: Int): List<Subtask> = normalizedSubtasks().mapIndexed { index, draft ->
        Subtask(
            id = if (taskId > 0) draft.id.coerceAtLeast(0) else 0,
            taskId = taskId,
            title = draft.title.trim(),
            isCompleted = draft.isCompleted,
            sortOrder = index
        )
    }

    /** Default recurrence end date (UTC midnight): one month after the current draft's reminder date, or [today]. */
    fun suggestedRecurrenceEndDateUtcMillis(
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone)
    ): Long {
        val baseDate = if (reminderEnabled && reminderDateUtcMillis != null) {
            Instant.ofEpochMilli(reminderDateUtcMillis).atZone(ZoneOffset.UTC).toLocalDate()
        } else {
            today
        }
        return baseDate.plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    /** True when recurrence has an end date strictly earlier than the first occurrence calendar date. */
    fun isRecurrenceEndDateBeforeFirstOccurrence(
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone)
    ): Boolean {
        if (!recurring || !recurrenceHasEndDate) return false
        val endUtc = recurrenceEndDate ?: return true
        val endDate = Instant.ofEpochMilli(endUtc).atZone(ZoneOffset.UTC).toLocalDate()
        val firstDate = if (reminderEnabled && reminderDateUtcMillis != null) {
            Instant.ofEpochMilli(reminderDateUtcMillis).atZone(ZoneOffset.UTC).toLocalDate()
        } else {
            today
        }
        return endDate.isBefore(firstDate)
    }

    /** Compares user content while ignoring pure UI state such as expansion. */
    fun sameContentAs(other: TaskDraft): Boolean =
        copy(expanded = false) == other.copy(expanded = false)

    fun toBundle(): Bundle = Bundle().apply {
        putInt(KEY_TASK_ID, taskId)
        putString(KEY_TITLE, title)
        putString(KEY_DESCRIPTION, description)
        putString(KEY_PRIORITY, priority.name)
        categoryId?.let { putInt(KEY_CATEGORY_ID, it) }
        putBoolean(KEY_REMINDER, reminderEnabled)
        reminderDateUtcMillis?.let { putLong(KEY_REMINDER_DATE, it) }
        putInt(KEY_HOUR, reminderHour)
        putInt(KEY_MINUTE, reminderMinute)
        putBoolean(KEY_RECURRING, recurring)
        putString(KEY_RECURRENCE_TYPE, recurrenceType.name)
        putString(KEY_RECURRENCE_INTERVAL, recurrenceInterval)
        putBoolean(KEY_RECURRENCE_HAS_END, recurrenceHasEndDate)
        recurrenceEndDate?.let { putLong(KEY_RECURRENCE_END, it) }
        putBoolean(KEY_EXPANDED, expanded)
        putIntArray(KEY_SUBTASK_IDS, subtasks.map { it.id }.toIntArray())
        putStringArrayList(KEY_SUBTASK_TITLES, ArrayList(subtasks.map { it.title }))
        putBooleanArray(KEY_SUBTASK_COMPLETED, subtasks.map { it.isCompleted }.toBooleanArray())
    }

    companion object {
        const val KEY_TASK_ID = "taskId"
        const val KEY_TITLE = "title"
        const val KEY_DESCRIPTION = "description"
        const val KEY_PRIORITY = "priority"
        const val KEY_CATEGORY_ID = "categoryId"
        const val KEY_REMINDER = "reminder"
        const val KEY_REMINDER_DATE = "selectedDate"
        const val KEY_HOUR = "hour"
        const val KEY_MINUTE = "minute"
        const val KEY_RECURRING = "recurring"
        const val KEY_RECURRENCE_TYPE = "recurrenceType"
        const val KEY_RECURRENCE_INTERVAL = "interval"
        const val KEY_RECURRENCE_HAS_END = "endDateSelected"
        const val KEY_RECURRENCE_END = "recurrenceEndDate"
        const val KEY_EXPANDED = "expanded"
        private const val KEY_SUBTASK_IDS = "subtaskIds"
        private const val KEY_SUBTASK_TITLES = "subtaskTitles"
        private const val KEY_SUBTASK_COMPLETED = "subtaskCompleted"

        /** Initial draft for a new task, pre-selecting [defaultDate] when a day filter is active. */
        fun forNewTask(
            defaultDate: LocalDate?,
            now: ZonedDateTime = ZonedDateTime.now()
        ): TaskDraft {
            if (defaultDate == null) return TaskDraft()
            val (hour, minute) = if (defaultDate.isEqual(now.toLocalDate())) {
                if (now.hour < 23) (now.hour + 1) to 0 else 23 to 59
            } else {
                9 to 0
            }
            return TaskDraft(
                reminderEnabled = true,
                reminderDateUtcMillis = defaultDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                reminderHour = hour,
                reminderMinute = minute,
                expanded = true
            )
        }

        fun fromTask(task: Task, subtasks: List<Subtask>): TaskDraft {
            val due = task.dueDateMillis
            val localTime = due?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
            return TaskDraft(
                taskId = task.id,
                title = task.title,
                description = task.description,
                priority = task.priority,
                categoryId = task.categoryId,
                reminderEnabled = due != null,
                reminderDateUtcMillis = due?.let { reminderDateUtcMillis(it) },
                reminderHour = localTime?.hour ?: 9,
                reminderMinute = localTime?.minute ?: 0,
                recurring = task.recurrenceType != null,
                recurrenceType = task.recurrenceType ?: RecurrenceType.DAILY,
                recurrenceInterval = task.recurrenceInterval.coerceAtLeast(1).toString(),
                recurrenceHasEndDate = task.recurrenceEndDate != null,
                recurrenceEndDate = task.recurrenceEndDate,
                subtasks = subtasks
                    .sortedWith(compareBy<Subtask> { it.sortOrder }.thenBy { it.id })
                    .map { SubtaskDraft(id = it.id, title = it.title, isCompleted = it.isCompleted) },
                expanded = false
            )
        }

        fun fromBundle(bundle: Bundle?): TaskDraft? {
            if (bundle == null) return null
            if (!bundle.containsKey(KEY_TASK_ID) && !bundle.containsKey(KEY_TITLE)) return null
            val ids = bundle.getIntArray(KEY_SUBTASK_IDS) ?: intArrayOf()
            val titles = bundle.getStringArrayList(KEY_SUBTASK_TITLES) ?: arrayListOf()
            val completed = bundle.getBooleanArray(KEY_SUBTASK_COMPLETED) ?: booleanArrayOf()
            val subtaskDrafts = titles.indices.map { index ->
                SubtaskDraft(
                    id = ids.getOrElse(index) { 0 },
                    title = titles[index],
                    isCompleted = completed.getOrElse(index) { false }
                )
            }
            return TaskDraft(
                taskId = bundle.getInt(KEY_TASK_ID, 0),
                title = bundle.getString(KEY_TITLE, "").orEmpty(),
                description = bundle.getString(KEY_DESCRIPTION, "").orEmpty(),
                priority = runCatching { Priority.valueOf(bundle.getString(KEY_PRIORITY) ?: Priority.MEDIUM.name) }
                    .getOrDefault(Priority.MEDIUM),
                categoryId = if (bundle.containsKey(KEY_CATEGORY_ID)) bundle.getInt(KEY_CATEGORY_ID) else null,
                reminderEnabled = bundle.getBoolean(KEY_REMINDER, false),
                reminderDateUtcMillis = if (bundle.containsKey(KEY_REMINDER_DATE)) bundle.getLong(KEY_REMINDER_DATE) else null,
                reminderHour = bundle.getInt(KEY_HOUR, 9),
                reminderMinute = bundle.getInt(KEY_MINUTE, 0),
                recurring = bundle.getBoolean(KEY_RECURRING, false),
                recurrenceType = runCatching {
                    RecurrenceType.valueOf(bundle.getString(KEY_RECURRENCE_TYPE) ?: RecurrenceType.DAILY.name)
                }.getOrDefault(RecurrenceType.DAILY),
                recurrenceInterval = bundle.getString(KEY_RECURRENCE_INTERVAL, "1").orEmpty(),
                recurrenceHasEndDate = bundle.getBoolean(KEY_RECURRENCE_HAS_END, false),
                recurrenceEndDate = if (bundle.containsKey(KEY_RECURRENCE_END)) bundle.getLong(KEY_RECURRENCE_END) else null,
                subtasks = subtaskDrafts,
                expanded = bundle.getBoolean(KEY_EXPANDED, false)
            )
        }

        /** UTC-midnight calendar day for a local due millis, matching MaterialDatePicker selections. */
        fun reminderDateUtcMillis(dueDateMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
            val date = Instant.ofEpochMilli(dueDateMillis).atZone(zone).toLocalDate()
            return date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }

        /** Display label for [categoryId], falling back to [noCategoryLabel] when absent or deleted. */
        fun resolveCategoryLabel(
            categoryId: Int?,
            categories: List<Category>,
            noCategoryLabel: String
        ): String = categories.firstOrNull { it.id == categoryId }?.name ?: noCategoryLabel

        /**
         * Resolves the persisted category ID from the tracked selection and current dropdown text.
         * Checking [selectedCategoryId] first avoids ambiguity when names collide, while still
         * honoring direct text updates.
         */
        fun resolveCategoryId(
            selectedCategoryId: Int?,
            displayedText: String?,
            categories: List<Category>,
            noCategoryLabel: String
        ): Int? {
            val text = displayedText.orEmpty()
            val selectedName = selectedCategoryId?.let { id ->
                categories.firstOrNull { it.id == id }?.name
            }
            if (selectedName != null && selectedName == text) return selectedCategoryId
            if (text.isBlank() || text == noCategoryLabel) return null
            return categories.firstOrNull { it.name == text }?.id
        }
    }
}
