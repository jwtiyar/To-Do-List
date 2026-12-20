package io.github.jwtiyar.simplertask.task

import android.content.Context
import androidx.room.withTransaction
import io.github.jwtiyar.simplertask.data.local.dao.CompletionSnapshot
import io.github.jwtiyar.simplertask.data.local.dao.TaskDao
import io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.repository.TaskRepository
import io.github.jwtiyar.simplertask.data.local.TaskDatabase
import io.github.jwtiyar.simplertask.service.NotificationHelper
import io.github.jwtiyar.simplertask.widget.TaskWidgetProvider
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class TaskLifecycleTest {
    private val repository = mockk<TaskRepository>(relaxed = true)
    private val reminders = mockk<NotificationHelper>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)
    private val lifecycle = TaskLifecycle(repository, reminders, context, mockk<TaskDatabase>())

    @Before
    fun setup() {
        mockkObject(TaskWidgetProvider)
        every { TaskWidgetProvider.updateAllWidgets(any()) } just Runs
    }

    @After
    fun teardown() {
        unmockkObject(TaskWidgetProvider)
    }

    @Test
    fun completingRecurringTaskCancelsOldReminderAndSchedulesNext() = runTest {
        val original = Task(id = 7, title = "Water plants", description = "", recurrenceType = RecurrenceType.WEEKLY)
        val next = original.copy(id = 8, parentTaskId = 7, dueDateMillis = System.currentTimeMillis() + 60_000)
        coEvery { repository.completeTask(7) } returns TaskDao.Completion(original, next)

        assertEquals(8L, lifecycle.complete(7))

        verify(exactly = 1) { reminders.cancelNotification(original) }
        verify(exactly = 1) { reminders.scheduleNotification(next) }
        verify(exactly = 1) { TaskWidgetProvider.updateAllWidgets(context) }
    }

    @Test
    fun completingAlreadyCompletedTaskDoesNotChangeReminders() = runTest {
        coEvery { repository.completeTask(7) } returns null

        assertEquals(null, lifecycle.complete(7))

        verify(exactly = 0) { reminders.cancelNotification(any()) }
        verify(exactly = 0) { reminders.scheduleNotification(any()) }
        verify(exactly = 0) { TaskWidgetProvider.updateAllWidgets(any()) }
    }

    @Test
    fun archivingTaskCancelsAlarmAfterDatabaseUpdate() = runTest {
        val task = Task(id = 7, title = "Water plants", description = "", dueDateMillis = System.currentTimeMillis() + 60_000)
        coEvery { repository.getTaskById(7) } returns task

        lifecycle.update(task.copy(isArchived = true))

        coVerify { repository.updateTask(task.copy(isArchived = true)) }
        verify { reminders.cancelNotification(task) }
        verify { reminders.scheduleNotification(task.copy(isArchived = true)) }
    }

    @Test
    fun resetCompletedReturnsSnapshotAndReschedulesPendingReminders() = runTest {
        val completed = Task(
            id = 3,
            title = "Done task",
            description = "",
            isCompleted = true,
            dueDateMillis = System.currentTimeMillis() + 60_000
        )
        val snapshot = CompletionSnapshot(taskIds = listOf(3), subtaskIds = listOf(9))
        coEvery { repository.getAllTasksForBackup() } returns listOf(completed)
        coEvery { repository.resetAllTasksToPending() } returns snapshot

        val result = lifecycle.resetCompleted()

        assertEquals(snapshot, result)
        coVerify { repository.resetAllTasksToPending() }
        verify { reminders.scheduleNotification(completed.copy(isCompleted = false)) }
        verify { TaskWidgetProvider.updateAllWidgets(context) }
    }

    @Test
    fun undoResetCompletedRestoresCompletionAndCancelsReminders() = runTest {
        val snapshot = CompletionSnapshot(taskIds = listOf(3), subtaskIds = listOf(9))
        val restoredTask = Task(id = 3, title = "Done task", description = "", isCompleted = true)
        coEvery { repository.getAllTasksForBackup() } returns listOf(restoredTask)

        lifecycle.undoResetCompleted(snapshot)

        coVerify { repository.restoreCompletion(snapshot) }
        verify(exactly = 1) { reminders.cancelNotification(restoredTask) }
        verify(exactly = 1) { TaskWidgetProvider.updateAllWidgets(context) }
    }

    @Test
    fun saveWithSubtasksSkipsSideEffectsWhenTransactionRollsBack() = runTest {
        val db = mockk<TaskDatabase>()
        val txLifecycle = TaskLifecycle(repository, reminders, context, db)
        val task = Task(id = 10, title = "Updated", description = "", dueDateMillis = System.currentTimeMillis() + 60_000)
        mockkStatic("androidx.room.RoomDatabaseKt")
        try {
            coEvery { db.withTransaction(any<suspend () -> Task?>()) } throws IllegalStateException("commit failed")

            val failure = runCatching { txLifecycle.saveWithSubtasks(task, emptyList()) }.exceptionOrNull()

            assertEquals("commit failed", failure?.message)
            verify(exactly = 0) { reminders.cancelNotification(any()) }
            verify(exactly = 0) { reminders.scheduleNotification(any()) }
            verify(exactly = 0) { TaskWidgetProvider.updateAllWidgets(any()) }
        } finally {
            unmockkStatic("androidx.room.RoomDatabaseKt")
        }
    }

    @Test
    fun saveWithSubtasksRunsSideEffectsOnlyAfterTransactionCommits() = runTest {
        val db = mockk<TaskDatabase>()
        val txLifecycle = TaskLifecycle(repository, reminders, context, db)
        val previous = Task(id = 10, title = "Old", description = "", dueDateMillis = System.currentTimeMillis() + 60_000)
        val updated = previous.copy(title = "New")
        mockkStatic("androidx.room.RoomDatabaseKt")
        try {
            coEvery { db.withTransaction(any<suspend () -> Task?>()) } returns previous

            val saved = txLifecycle.saveWithSubtasks(updated, emptyList())

            assertEquals(true, saved)
            verifyOrder {
                reminders.cancelNotification(previous)
                reminders.scheduleNotification(updated)
                TaskWidgetProvider.updateAllWidgets(context)
            }
        } finally {
            unmockkStatic("androidx.room.RoomDatabaseKt")
        }
    }

    @Test
    fun createWithSubtasksInsertsThroughDaoInsideTransactionAndRunsSideEffectsAfterCommit() = runTest {
        val db = mockk<TaskDatabase>()
        val taskDao = mockk<TaskDao>()
        val subtaskDao = mockk<io.github.jwtiyar.simplertask.data.local.dao.SubtaskDao>()
        val txLifecycle = TaskLifecycle(repository, reminders, context, db)
        val task = Task(title = "Groceries", description = "", dueDateMillis = System.currentTimeMillis() + 60_000)
        val subtask = io.github.jwtiyar.simplertask.data.local.entity.Subtask(taskId = 0, title = "Milk", sortOrder = 0)
        every { db.taskDao() } returns taskDao
        every { db.subtaskDao() } returns subtaskDao
        coEvery { taskDao.insertTask(task) } returns 12L
        coEvery { subtaskDao.insertSubtasks(any()) } just Runs
        mockkStatic("androidx.room.RoomDatabaseKt")
        try {
            coEvery { db.withTransaction(any<suspend () -> Task>()) } coAnswers {
                secondArg<suspend () -> Task>().invoke()
            }

            val inserted = txLifecycle.createWithSubtasks(task, listOf(subtask))

            assertEquals(12, inserted.id)
            coVerify(exactly = 1) { taskDao.insertTask(task) }
            coVerify(exactly = 0) { repository.insertTask(any()) }
            coVerify(exactly = 1) { subtaskDao.insertSubtasks(listOf(subtask.copy(taskId = 12, sortOrder = 0))) }
            verifyOrder {
                reminders.scheduleNotification(inserted)
                TaskWidgetProvider.updateAllWidgets(context)
            }
        } finally {
            unmockkStatic("androidx.room.RoomDatabaseKt")
        }
    }
}
