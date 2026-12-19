package io.github.jwtiyar.simplertask.data

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.jwtiyar.simplertask.data.local.TaskDatabase
import io.github.jwtiyar.simplertask.data.local.dao.TaskListRow
import io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.repository.TaskRepository
import io.github.jwtiyar.simplertask.service.NotificationHelper
import io.github.jwtiyar.simplertask.task.TaskLifecycle
import io.github.jwtiyar.simplertask.utils.TaskDateUtils
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class TaskChecklistTest {

    private lateinit var context: Context
    private lateinit var db: TaskDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TaskDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun completingRecurringTaskCopiesChecklistAsPending() = runBlocking {
        val taskId = db.taskDao().insertTask(
            Task(
                title = "Daily plan",
                description = "",
                dueDateMillis = System.currentTimeMillis(),
                recurrenceType = RecurrenceType.DAILY,
                recurrenceInterval = 1
            )
        ).toInt()
        db.subtaskDao().insertSubtasks(
            listOf(
                Subtask(taskId = taskId, title = "Step A", isCompleted = true, sortOrder = 0),
                Subtask(taskId = taskId, title = "Step B", isCompleted = false, sortOrder = 1)
            )
        )

        val completion = db.taskDao().completeTask(taskId.toLong())

        assertNotNull(completion?.next)
        val nextId = completion!!.next!!.id
        val copied = db.subtaskDao().getSubtasksForTask(nextId)
        assertEquals(listOf("Step A", "Step B"), copied.map { it.title })
        assertEquals(listOf(0, 1), copied.map { it.sortOrder })
        assertTrue(copied.none { it.isCompleted })
        val original = db.subtaskDao().getSubtasksForTask(taskId)
        assertEquals(listOf(true, false), original.map { it.isCompleted })
    }

    @Test
    fun undoCompletionRemovesNextOccurrenceAndItsChecklist() = runBlocking {
        val taskId = db.taskDao().insertTask(
            Task(
                title = "Weekly review",
                description = "",
                dueDateMillis = System.currentTimeMillis(),
                recurrenceType = RecurrenceType.WEEKLY,
                recurrenceInterval = 1
            )
        ).toInt()
        db.subtaskDao().insertSubtask(Subtask(taskId = taskId, title = "Collect notes", sortOrder = 0))
        val completion = db.taskDao().completeTask(taskId.toLong())!!
        val nextId = completion.next!!.id
        assertEquals(1, db.subtaskDao().getSubtasksForTask(nextId).size)

        val undone = db.taskDao().undoCompletion(taskId.toLong(), nextId.toLong())

        assertNotNull(undone)
        assertFalse(db.taskDao().getTaskById(taskId.toLong())!!.isCompleted)
        assertNull(db.taskDao().getTaskById(nextId.toLong()))
        assertTrue(db.subtaskDao().getSubtasksForTask(nextId).isEmpty())
        assertEquals(1, db.subtaskDao().getSubtasksForTask(taskId).size)
        assertNull(db.taskDao().undoCompletion(taskId.toLong(), nextId.toLong()))
    }

    @Test
    fun resetAllTasksClearsChecklistsAndSnapshotRestoresThem() = runBlocking {
        val taskId = db.taskDao().insertTask(
            Task(title = "Pack", description = "", isCompleted = true)
        ).toInt()
        val pendingTaskId = db.taskDao().insertTask(
            Task(title = "Open item", description = "", isCompleted = false)
        ).toInt()
        val doneSubtaskId = db.subtaskDao().insertSubtask(
            Subtask(taskId = taskId, title = "Charger", isCompleted = true, sortOrder = 0)
        ).toInt()
        val openSubtaskId = db.subtaskDao().insertSubtask(
            Subtask(taskId = taskId, title = "Socks", isCompleted = false, sortOrder = 1)
        ).toInt()
        db.subtaskDao().insertSubtask(
            Subtask(taskId = pendingTaskId, title = "Still open", isCompleted = true, sortOrder = 0)
        )

        val snapshot = db.taskDao().resetAllTasksToPending()

        assertTrue(taskId in snapshot.taskIds)
        assertTrue(doneSubtaskId in snapshot.subtaskIds)
        assertFalse(openSubtaskId in snapshot.subtaskIds)
        assertFalse(db.taskDao().getTaskById(taskId.toLong())!!.isCompleted)
        assertFalse(db.taskDao().getTaskById(pendingTaskId.toLong())!!.isCompleted)
        assertTrue(db.subtaskDao().getSubtasksForTask(taskId).none { it.isCompleted })
        assertTrue(db.subtaskDao().getSubtasksForTask(pendingTaskId).none { it.isCompleted })

        db.taskDao().restoreCompletion(snapshot)

        assertTrue(db.taskDao().getTaskById(taskId.toLong())!!.isCompleted)
        assertFalse(db.taskDao().getTaskById(pendingTaskId.toLong())!!.isCompleted)
        val restoredSubtasks = db.subtaskDao().getSubtasksForTask(taskId).associateBy { it.id }
        assertTrue(restoredSubtasks[doneSubtaskId]!!.isCompleted)
        assertFalse(restoredSubtasks[openSubtaskId]!!.isCompleted)
    }

    @Test
    fun resetAllTasksLeavesArchivedChecklistsUntouched() = runBlocking {
        val activeTaskId = db.taskDao().insertTask(
            Task(title = "Active done", description = "", isCompleted = true, isArchived = false)
        ).toInt()
        val activeDoneSubtaskId = db.subtaskDao().insertSubtask(
            Subtask(taskId = activeTaskId, title = "Active step", isCompleted = true, sortOrder = 0)
        ).toInt()
        val archivedCompletedTaskId = db.taskDao().insertTask(
            Task(title = "Archived done", description = "", isCompleted = true, isArchived = true)
        ).toInt()
        val archivedDoneSubtaskId = db.subtaskDao().insertSubtask(
            Subtask(taskId = archivedCompletedTaskId, title = "Archived done step", isCompleted = true, sortOrder = 0)
        ).toInt()
        val archivedOpenSubtaskId = db.subtaskDao().insertSubtask(
            Subtask(taskId = archivedCompletedTaskId, title = "Archived open step", isCompleted = false, sortOrder = 1)
        ).toInt()
        val archivedPendingTaskId = db.taskDao().insertTask(
            Task(title = "Archived pending", description = "", isCompleted = false, isArchived = true)
        ).toInt()
        val archivedPendingDoneSubtaskId = db.subtaskDao().insertSubtask(
            Subtask(taskId = archivedPendingTaskId, title = "Archived pending done step", isCompleted = true, sortOrder = 0)
        ).toInt()

        val snapshot = db.taskDao().resetAllTasksToPending()

        assertEquals(listOf(activeTaskId), snapshot.taskIds)
        assertEquals(listOf(activeDoneSubtaskId), snapshot.subtaskIds)
        assertFalse(db.taskDao().getTaskById(activeTaskId.toLong())!!.isCompleted)
        assertTrue(db.subtaskDao().getSubtasksForTask(activeTaskId).none { it.isCompleted })

        assertTrue(db.taskDao().getTaskById(archivedCompletedTaskId.toLong())!!.isCompleted)
        val archivedCompletedSubtasks = db.subtaskDao().getSubtasksForTask(archivedCompletedTaskId).associateBy { it.id }
        assertTrue(archivedCompletedSubtasks[archivedDoneSubtaskId]!!.isCompleted)
        assertFalse(archivedCompletedSubtasks[archivedOpenSubtaskId]!!.isCompleted)
        assertFalse(db.taskDao().getTaskById(archivedPendingTaskId.toLong())!!.isCompleted)
        assertTrue(db.subtaskDao().getSubtasksForTask(archivedPendingTaskId).single().isCompleted)

        // Restore active task normally; archived tasks remain untouched.
        db.taskDao().restoreCompletion(snapshot)

        assertTrue(db.taskDao().getTaskById(activeTaskId.toLong())!!.isCompleted)
        assertTrue(db.subtaskDao().getSubtasksForTask(activeTaskId).single().isCompleted)
        assertTrue(db.taskDao().getTaskById(archivedCompletedTaskId.toLong())!!.isCompleted)
        assertTrue(db.subtaskDao().getSubtasksForTask(archivedCompletedTaskId).first { it.id == archivedDoneSubtaskId }.isCompleted)
        assertFalse(db.subtaskDao().getSubtasksForTask(archivedCompletedTaskId).first { it.id == archivedOpenSubtaskId }.isCompleted)
        assertFalse(db.taskDao().getTaskById(archivedPendingTaskId.toLong())!!.isCompleted)
        assertTrue(db.subtaskDao().getSubtasksForTask(archivedPendingTaskId).first { it.id == archivedPendingDoneSubtaskId }.isCompleted)

        // Archiving the previously active task after reset prevents restoreCompletion from touching it or its subtask.
        val secondSnapshot = db.taskDao().resetAllTasksToPending()
        val resetActive = db.taskDao().getTaskById(activeTaskId.toLong())!!
        db.taskDao().updateTask(resetActive.copy(isArchived = true))

        db.taskDao().restoreCompletion(secondSnapshot)

        assertFalse(db.taskDao().getTaskById(activeTaskId.toLong())!!.isCompleted)
        assertFalse(db.subtaskDao().getSubtasksForTask(activeTaskId).single().isCompleted)
    }

    @Test
    fun todayPagingProjectsSubtaskProgressCounts() = runBlocking {
        val bounds = TaskDateUtils.dayBounds(LocalDate.now())
        val withChecklist = db.taskDao().insertTask(
            Task(title = "Report", description = "", dueDateMillis = bounds.startInclusive + 3_600_000)
        ).toInt()
        db.taskDao().insertTask(
            Task(title = "No checklist", description = "", dueDateMillis = bounds.startInclusive + 7_200_000)
        )
        db.subtaskDao().insertSubtasks(
            listOf(
                Subtask(taskId = withChecklist, title = "One", isCompleted = true, sortOrder = 0),
                Subtask(taskId = withChecklist, title = "Two", isCompleted = true, sortOrder = 1),
                Subtask(taskId = withChecklist, title = "Three", isCompleted = false, sortOrder = 2)
            )
        )

        val result = db.taskDao().pagingTodayTasks(bounds.startInclusive, bounds.endExclusive)
            .load(PagingSource.LoadParams.Refresh(null, 10, false))

        assertTrue(result is PagingSource.LoadResult.Page)
        val rows = (result as PagingSource.LoadResult.Page<Int, TaskListRow>).data
        val row = rows.first { it.task.title == "Report" }
        assertEquals(3, row.subtaskTotal)
        assertEquals(2, row.subtaskDone)
        assertEquals(2, row.toTask().subtaskDone)
        assertEquals(3, row.toTask().subtaskTotal)
        val plain = rows.first { it.task.title == "No checklist" }
        assertEquals(0, plain.subtaskTotal)
        assertEquals(0, plain.subtaskDone)
    }

    @Test
    fun deletingTaskCascadesChecklistRows() = runBlocking {
        val taskId = db.taskDao().insertTask(Task(title = "Temp", description = "")).toInt()
        db.subtaskDao().insertSubtask(Subtask(taskId = taskId, title = "Child", sortOrder = 0))
        val saved = db.taskDao().getTaskById(taskId.toLong())!!

        db.taskDao().deleteTask(saved)

        assertTrue(db.subtaskDao().getSubtasksForTask(taskId).isEmpty())
    }

    @Test
    fun dayPaging_limitsResultsToHalfOpenDateRangeAndCompletionFilter() = runBlocking {
        val targetDay = LocalDate.now().plusDays(3)
        val bounds = TaskDateUtils.dayBounds(targetDay)
        db.taskDao().insertTask(
            Task(title = "Earlier pending", description = "", isCompleted = false, dueDateMillis = bounds.startInclusive - 60_000L)
        )
        db.taskDao().insertTask(
            Task(title = "Day pending", description = "", isCompleted = false, dueDateMillis = bounds.startInclusive)
        )
        db.taskDao().insertTask(
            Task(title = "Day completed", description = "", isCompleted = true, dueDateMillis = bounds.endExclusive - 1L)
        )
        db.taskDao().insertTask(
            Task(title = "Next midnight", description = "", isCompleted = false, dueDateMillis = bounds.endExclusive)
        )

        suspend fun loadTitles(completed: Boolean?): List<String> {
            val result = db.taskDao().pagingTasksForDay(bounds.startInclusive, bounds.endExclusive, completed)
                .load(PagingSource.LoadParams.Refresh(null, 10, false))
            assertTrue(result is PagingSource.LoadResult.Page)
            return (result as PagingSource.LoadResult.Page<Int, TaskListRow>).data.map { it.task.title }
        }

        assertEquals(listOf("Day pending", "Day completed"), loadTitles(null))
        assertEquals(listOf("Day pending"), loadTitles(false))
        assertEquals(listOf("Day completed"), loadTitles(true))
    }

    @Test
    fun saveWithSubtasks_preservesSubtaskIdsAcrossEditsAndAllowsResetUndo() = runBlocking {
        val lifecycle = TaskLifecycle(
            TaskRepository(db.taskDao(), db.categoryDao(), db.subtaskDao()),
            NotificationHelper(context),
            context,
            db
        )
        val task = lifecycle.createWithSubtasks(
            Task(title = "Checklist task", description = "", isCompleted = true),
            listOf(
                Subtask(taskId = 0, title = "Step 1", isCompleted = true, sortOrder = 0),
                Subtask(taskId = 0, title = "Step 2", isCompleted = true, sortOrder = 1)
            )
        )
        val originalSubtasks = db.subtaskDao().getSubtasksForTask(task.id)
        val step1Id = originalSubtasks[0].id
        val step2Id = originalSubtasks[1].id

        val snapshot = lifecycle.resetCompleted()
        assertTrue(db.subtaskDao().getSubtasksForTask(task.id).none { it.isCompleted })

        // Title-only edit keeps both subtask IDs intact so undo restores completion.
        val resetTask = db.taskDao().getTaskById(task.id.toLong())!!
        val resetSubtasks = db.subtaskDao().getSubtasksForTask(task.id)
        assertTrue(lifecycle.saveWithSubtasks(resetTask.copy(title = "Renamed task"), resetSubtasks))
        val afterTitleEdit = db.subtaskDao().getSubtasksForTask(task.id)
        assertEquals(listOf(step1Id, step2Id), afterTitleEdit.map { it.id })

        lifecycle.undoResetCompleted(snapshot)
        val afterUndo = db.subtaskDao().getSubtasksForTask(task.id)
        assertTrue(afterUndo.all { it.isCompleted })
        assertEquals(listOf(step1Id, step2Id), afterUndo.map { it.id })

        // Updating one row, deleting another and adding a new row preserves the surviving ID.
        assertTrue(
            lifecycle.saveWithSubtasks(
                db.taskDao().getTaskById(task.id.toLong())!!,
                listOf(
                    afterUndo[0].copy(title = "Step 1 updated", isCompleted = false),
                    Subtask(id = 0, taskId = task.id, title = "Step 3", isCompleted = false, sortOrder = 1)
                )
            )
        )
        val reconciled = db.subtaskDao().getSubtasksForTask(task.id)
        assertEquals(2, reconciled.size)
        assertEquals(step1Id, reconciled[0].id)
        assertEquals("Step 1 updated", reconciled[0].title)
        assertEquals("Step 3", reconciled[1].title)
        assertTrue(reconciled[1].id != step2Id)
    }

    @Test
    fun deleteCapturesChecklistAtomicallyAndRestoreRecoversSnapshot() = runBlocking {
        val lifecycle = TaskLifecycle(
            TaskRepository(db.taskDao(), db.categoryDao(), db.subtaskDao()),
            NotificationHelper(context),
            context,
            db
        )
        val task = lifecycle.createWithSubtasks(
            Task(title = "Atomic delete", description = "Check"),
            listOf(
                Subtask(taskId = 0, title = "One", isCompleted = true, sortOrder = 0),
                Subtask(taskId = 0, title = "Two", isCompleted = false, sortOrder = 1)
            )
        )
        val currentSubtasks = db.subtaskDao().getSubtasksForTask(task.id)
        assertTrue(
            lifecycle.saveWithSubtasks(
                task,
                currentSubtasks + Subtask(id = 0, taskId = task.id, title = "Three", isCompleted = false, sortOrder = 2)
            )
        )

        val deleted = lifecycle.delete(task.id.toLong())
        assertNotNull(deleted)
        assertEquals(listOf("One", "Two", "Three"), deleted!!.subtasks.map { it.title })
        assertEquals(listOf(true, false, false), deleted.subtasks.map { it.isCompleted })
        assertNull(db.taskDao().getTaskById(task.id.toLong()))
        assertTrue(db.subtaskDao().getSubtasksForTask(task.id).isEmpty())

        // Delete another task and discard the returned snapshot.
        val discarded = lifecycle.createWithSubtasks(
            Task(title = "Drop me", description = ""),
            listOf(Subtask(taskId = 0, title = "Gone", sortOrder = 0))
        )
        assertNotNull(lifecycle.delete(discarded.id.toLong()))
        assertNull(db.taskDao().getTaskById(discarded.id.toLong()))

        // Restoring the first snapshot recovers the task and exact checklist state.
        lifecycle.restore(deleted)
        assertEquals("Atomic delete", db.taskDao().getTaskById(task.id.toLong())?.title)
        val restored = db.subtaskDao().getSubtasksForTask(task.id)
        assertEquals(listOf("One", "Two", "Three"), restored.map { it.title })
        assertEquals(listOf(true, false, false), restored.map { it.isCompleted })
        assertEquals(listOf(0, 1, 2), restored.map { it.sortOrder })
    }
}
