package io.github.jwtiyar.simplertask.ui.dialogs

import io.github.jwtiyar.simplertask.data.local.entity.Category
import io.github.jwtiyar.simplertask.data.local.entity.Priority
import io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import io.github.jwtiyar.simplertask.data.local.entity.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class TaskDraftTest {

    private val zone = ZoneId.of("Asia/Baghdad")

    @Test
    fun newDraft_usesFastEntryDefaults() {
        val draft = TaskDraft()

        assertEquals(0, draft.taskId)
        assertEquals("", draft.title)
        assertEquals(Priority.MEDIUM, draft.priority)
        assertFalse(draft.reminderEnabled)
        assertFalse(draft.recurring)
        assertFalse(draft.expanded)
        assertEquals("1", draft.recurrenceInterval)
        assertTrue(draft.subtasks.isEmpty())
        assertFalse(draft.hasAdvancedContent)
    }

    @Test
    fun fromTask_roundTripsAllEditableFields() {
        val localZone = ZoneId.systemDefault()
        val due = LocalDate.of(2026, 12, 20).atTime(14, 30).atZone(localZone).toInstant().toEpochMilli()
        val task = Task(
            id = 12,
            title = "Quarterly report",
            description = "Bring numbers",
            priority = Priority.HIGH,
            dueDateMillis = due,
            recurrenceType = RecurrenceType.WEEKLY,
            recurrenceInterval = 3,
            recurrenceEndDate = 1_800_000_000_000L,
            categoryId = 5
        )

        val draft = TaskDraft.fromTask(task, emptyList())

        assertEquals(12, draft.taskId)
        assertEquals("Quarterly report", draft.title)
        assertEquals("Bring numbers", draft.description)
        assertEquals(Priority.HIGH, draft.priority)
        assertEquals(5, draft.categoryId)
        assertTrue(draft.reminderEnabled)
        assertEquals(14, draft.reminderHour)
        assertEquals(30, draft.reminderMinute)
        assertEquals(due, draft.dueDateMillis(localZone))
        assertTrue(draft.recurring)
        assertEquals(RecurrenceType.WEEKLY, draft.recurrenceType)
        assertEquals("3", draft.recurrenceInterval)
        assertTrue(draft.recurrenceHasEndDate)
        assertEquals(1_800_000_000_000L, draft.recurrenceEndDate)

        val rebuilt = draft.toTask(task, draft.dueDateMillis(localZone))
        assertEquals(task, rebuilt)
    }

    @Test
    fun fromTask_preservesCategoryIdWhenEditingOnlyTitleOrChecklist() {
        val task = Task(id = 15, title = "Original", description = "", categoryId = 3)
        val subtasks = listOf(Subtask(id = 1, taskId = 15, title = "Item 1", sortOrder = 0))

        val draft = TaskDraft.fromTask(task, subtasks)

        assertEquals(3, draft.categoryId)
        assertTrue(draft.hasAdvancedContent)

        val updated = draft.copy(
            title = "Updated title",
            subtasks = draft.subtasks + SubtaskDraft(title = "Item 2")
        ).toTask(task, null)

        assertEquals("Updated title", updated.title)
        assertEquals(3, updated.categoryId)
    }

    @Test
    fun toTask_updatesAndClearsCategoryId() {
        val existing = Task(id = 8, title = "Task", description = "", categoryId = 2)

        assertEquals(9, TaskDraft(title = "Task", categoryId = 9).toTask(existing, null).categoryId)
        assertNull(TaskDraft(title = "Task", categoryId = null).toTask(existing, null).categoryId)
        assertEquals(4, TaskDraft(title = "New", categoryId = 4).toTask(null, null).categoryId)
    }

    @Test
    fun fromTask_loadsSubtasksInDisplayOrder() {
        val task = Task(id = 4, title = "Trip", description = "")
        val subtasks = listOf(
            Subtask(id = 9, taskId = 4, title = "Book hotel", isCompleted = true, sortOrder = 1),
            Subtask(id = 3, taskId = 4, title = "Passport", isCompleted = false, sortOrder = 0)
        )

        val draft = TaskDraft.fromTask(task, subtasks)

        assertEquals(listOf("Passport", "Book hotel"), draft.subtasks.map { it.title })
        assertEquals(listOf(false, true), draft.subtasks.map { it.isCompleted })
        assertEquals(listOf(3, 9), draft.subtasks.map { it.id })
    }

    @Test
    fun toSubtasks_trimsBlankRowsAndAssignsSortOrder() {
        val draft = TaskDraft(
            subtasks = listOf(
                SubtaskDraft(id = 8, title = "  "),
                SubtaskDraft(title = "  Pack bags "),
                SubtaskDraft(title = "Check passport", isCompleted = true),
                SubtaskDraft(title = "")
            )
        )

        val subtasks = draft.toSubtasks(taskId = 21)

        assertEquals(2, subtasks.size)
        assertEquals(Subtask(id = 0, taskId = 21, title = "Pack bags", isCompleted = false, sortOrder = 0), subtasks[0])
        assertEquals(Subtask(id = 0, taskId = 21, title = "Check passport", isCompleted = true, sortOrder = 1), subtasks[1])
    }

    @Test
    fun dueDateMillis_usesLocalTimeOnSelectedUtcCalendarDate() {
        val utcDay = LocalDate.of(2026, 12, 20)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val draft = TaskDraft(
            reminderEnabled = true,
            reminderDateUtcMillis = utcDay,
            reminderHour = 8,
            reminderMinute = 45
        )

        val expected = LocalDate.of(2026, 12, 20).atTime(8, 45)
            .atZone(zone).toInstant().toEpochMilli()

        assertEquals(expected, draft.dueDateMillis(zone))
    }

    @Test
    fun dueDateMillis_isNullWhenReminderDisabledOrDateMissing() {
        assertNull(TaskDraft(reminderEnabled = false, reminderDateUtcMillis = 123L).dueDateMillis(zone))
        assertNull(TaskDraft(reminderEnabled = true, reminderDateUtcMillis = null).dueDateMillis(zone))
    }

    @Test
    fun toTask_clearsRecurrenceWhenRepeatIsOff() {
        val existing = Task(
            id = 5,
            title = "Old",
            description = "Old notes",
            dueDateMillis = 111L,
            recurrenceType = RecurrenceType.DAILY,
            recurrenceInterval = 4,
            recurrenceEndDate = 999L
        )
        val draft = TaskDraft(
            taskId = 5,
            title = "  New title  ",
            description = "  New notes ",
            priority = Priority.LOW,
            reminderEnabled = false,
            recurring = false,
            recurrenceHasEndDate = true,
            recurrenceEndDate = 999L
        )

        val updated = draft.toTask(existing, draft.dueDateMillis(zone))

        assertEquals("New title", updated.title)
        assertEquals("New notes", updated.description)
        assertEquals(Priority.LOW, updated.priority)
        assertNull(updated.dueDateMillis)
        assertNull(updated.recurrenceType)
        assertEquals(1, updated.recurrenceInterval)
        assertNull(updated.recurrenceEndDate)
        assertEquals(5, updated.id)
    }

    @Test
    fun parsedInterval_rejectsZeroNegativeAndGarbage() {
        assertEquals(7, TaskDraft(recurrenceInterval = " 7 ").parsedInterval())
        assertNull(TaskDraft(recurrenceInterval = "0").parsedInterval())
        assertNull(TaskDraft(recurrenceInterval = "-2").parsedInterval())
        assertNull(TaskDraft(recurrenceInterval = "").parsedInterval())
        assertNull(TaskDraft(recurrenceInterval = "abc").parsedInterval())
    }

    @Test
    fun sameContentAs_ignoresExpansionButDetectsEdits() {
        val base = TaskDraft(title = "Write tests", subtasks = listOf(SubtaskDraft(title = "Unit")))
        val expanded = base.copy(expanded = true)
        val edited = base.copy(title = "Write more tests")
        val subtaskToggled = base.copy(subtasks = listOf(SubtaskDraft(title = "Unit", isCompleted = true)))

        assertTrue(base.sameContentAs(expanded))
        assertFalse(base.sameContentAs(edited))
        assertFalse(base.sameContentAs(subtaskToggled))
    }

    @Test
    fun hasAdvancedContent_detectsCollapsedContent() {
        assertFalse(TaskDraft(title = "Quick task").hasAdvancedContent)
        assertTrue(TaskDraft(description = "Notes").hasAdvancedContent)
        assertTrue(TaskDraft(priority = Priority.HIGH).hasAdvancedContent)
        assertTrue(TaskDraft(categoryId = 5).hasAdvancedContent)
        assertFalse(TaskDraft(categoryId = null).hasAdvancedContent)
        assertTrue(TaskDraft(recurring = true).hasAdvancedContent)
        assertTrue(TaskDraft(subtasks = listOf(SubtaskDraft(title = "Step"))).hasAdvancedContent)
        assertFalse(TaskDraft(subtasks = listOf(SubtaskDraft(title = "   "))).hasAdvancedContent)
    }

    @Test
    fun resolveCategoryLabel_andResolveCategoryId_preserveSelectedAndHandleFallbacks() {
        val noCategory = "No category"
        val categories = listOf(
            Category(id = 1, name = "Work", color = 0),
            Category(id = 2, name = "Work", color = 1),
            Category(id = 3, name = noCategory, color = 2),
            Category(id = 4, name = "Personal", color = 3)
        )

        assertEquals("Work", TaskDraft.resolveCategoryLabel(1, categories, noCategory))
        assertEquals(noCategory, TaskDraft.resolveCategoryLabel(99, categories, noCategory))
        assertEquals(noCategory, TaskDraft.resolveCategoryLabel(null, categories, noCategory))

        assertEquals(2, TaskDraft.resolveCategoryId(2, "Work", categories, noCategory))
        assertEquals(1, TaskDraft.resolveCategoryId(1, "Work", categories, noCategory))
        assertEquals(3, TaskDraft.resolveCategoryId(3, noCategory, categories, noCategory))
        assertEquals(4, TaskDraft.resolveCategoryId(1, "Personal", categories, noCategory))
        assertNull(TaskDraft.resolveCategoryId(1, noCategory, categories, noCategory))
        assertNull(TaskDraft.resolveCategoryId(99, "Deleted", categories, noCategory))
        assertNull(TaskDraft.resolveCategoryId(null, "", categories, noCategory))
        assertEquals(1, TaskDraft.resolveCategoryId(null, "Work", categories, noCategory))
    }
}
