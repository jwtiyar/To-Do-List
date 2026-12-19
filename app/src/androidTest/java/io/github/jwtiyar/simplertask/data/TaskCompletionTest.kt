package io.github.jwtiyar.simplertask.data

import androidx.room.Room
import androidx.paging.PagingSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.jwtiyar.simplertask.data.local.TaskDatabase
import io.github.jwtiyar.simplertask.data.local.entity.Category
import io.github.jwtiyar.simplertask.data.backup.BackupManager
import io.github.jwtiyar.simplertask.data.repository.TaskRepository
import io.github.jwtiyar.simplertask.service.NotificationHelper
import io.github.jwtiyar.simplertask.task.TaskLifecycle
import io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType
import io.github.jwtiyar.simplertask.data.local.entity.Priority
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import io.github.jwtiyar.simplertask.data.local.entity.Task
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class TaskCompletionTest {
    private lateinit var database: TaskDatabase

    @Before
    fun setup() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), TaskDatabase::class.java
        ).build()
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun completingTheSameRecurringTaskTwiceCreatesOnlyOneNextOccurrence() = runBlocking {
        val taskId = database.taskDao().insertTask(
            Task(
                title = "Water plants",
                description = "",
                dueDateMillis = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(1),
                recurrenceType = RecurrenceType.DAILY
            )
        )

        val first = database.taskDao().completeTask(taskId)
        val second = database.taskDao().completeTask(taskId)

        assertNotNull(first?.next)
        assertNull(second)
        assertEquals(true, database.taskDao().getTaskById(taskId)?.isCompleted)
        assertEquals(2, database.taskDao().getAllTasksForBackup().size)
        assertEquals(taskId.toInt(), first?.next?.parentTaskId)
    }

    @Test
    fun undoCompletionRestoresOriginalAndRemovesItsNextOccurrence() = runBlocking {
        val taskId = database.taskDao().insertTask(
            Task(
                title = "Water plants",
                description = "",
                dueDateMillis = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(1),
                recurrenceType = RecurrenceType.DAILY
            )
        )
        val nextId = database.taskDao().completeTask(taskId)?.next?.id?.toLong()

        val undo = database.taskDao().undoCompletion(taskId, nextId)

        assertNotNull(undo)
        assertEquals(false, database.taskDao().getTaskById(taskId)?.isCompleted)
        assertEquals(1, database.taskDao().getAllTasksForBackup().size)
    }

    @Test
    fun sortedPagingKeepsStableOrderAcrossPages() = runBlocking {
        val dao = database.taskDao()
        val repository = TaskRepository(dao, database.categoryDao())
        dao.insertTask(Task(title = "Zebra", description = "", priority = Priority.LOW, dueDateMillis = null))
        dao.insertTask(Task(title = "alpha", description = "", priority = Priority.HIGH, dueDateMillis = 1_000L))
        dao.insertTask(Task(title = "Alpha", description = "", priority = Priority.HIGH, dueDateMillis = 2_000L))

        suspend fun titles(order: TaskRepository.TaskOrder): List<String> {
            val source = dao.pagingSortedTasks(repository.sortedTaskQuery(TaskRepository.TaskScope.ALL, order))
            val first = source.load(PagingSource.LoadParams.Refresh<Int>(null, 2, false)) as PagingSource.LoadResult.Page
            val second = source.load(PagingSource.LoadParams.Append(first.nextKey!!, 2, false)) as PagingSource.LoadResult.Page
            return (first.data + second.data).map { it.title }
        }

        assertEquals(listOf("Alpha", "alpha", "Zebra"), titles(TaskRepository.TaskOrder.NAME))
        assertEquals(listOf("Alpha", "alpha", "Zebra"), titles(TaskRepository.TaskOrder.PRIORITY))
        assertEquals(listOf("alpha", "Alpha", "Zebra"), titles(TaskRepository.TaskOrder.DATE))
    }

    @Test
    fun undoDeleteCannotOverwriteAnotherTaskWithTheSameId() = runBlocking {
        val dao = database.taskDao()
        val removed = Task(id = 12, title = "Removed", description = "")
        dao.insertTask(Task(id = 12, title = "Current", description = ""))
        val lifecycle = TaskLifecycle(
            TaskRepository(dao, database.categoryDao()),
            NotificationHelper(ApplicationProvider.getApplicationContext()),
            ApplicationProvider.getApplicationContext(), database
        )

        val error = runCatching { lifecycle.restore(removed) }.exceptionOrNull()

        assertNotNull(error)
        assertEquals("Current", dao.getTaskById(12)?.title)
    }

    @Test
    fun replacingTasksFromBackupPreservesCategoryAndOccurrenceLinks() = runBlocking {
        val existingCategoryId = database.categoryDao().insertCategory(
            Category(name = "Bills", color = 0xff8822aa.toInt())
        ).toInt()
        val existingTaskId = database.taskDao().insertTask(Task(title = "Old task", description = ""))
        val parent = Task(
            id = 40, title = "Pay rent", description = "", recurrenceType = RecurrenceType.MONTHLY,
            recurrenceInterval = 1, categoryId = 9
        )
        val occurrence = parent.copy(id = 41, parentTaskId = 40, isCompleted = true)
        val lifecycle = TaskLifecycle(
            TaskRepository(database.taskDao(), database.categoryDao()),
            NotificationHelper(ApplicationProvider.getApplicationContext()),
            ApplicationProvider.getApplicationContext(),
            database
        )

        lifecycle.importBackup(
            BackupManager.BackupData(
                listOf(parent, occurrence),
                listOf(Category(id = 9, name = "Bills", color = 0xff8822aa.toInt()))
            ),
            replaceExisting = true
        )

        val restored = database.taskDao().getAllTasksForBackup()
        assertEquals(2, restored.size)
        assertNull(database.taskDao().getTaskById(existingTaskId))
        val restoredParent = restored.single { it.parentTaskId == null }
        val restoredOccurrence = restored.single { it.parentTaskId != null }
        assertEquals(restoredParent.id, restoredOccurrence.parentTaskId)
        assertEquals(existingCategoryId, restoredParent.categoryId)
        assertEquals(true, restoredOccurrence.isCompleted)
    }

    @Test
    fun invalidBackupDoesNotDeleteExistingTasks() = runBlocking {
        val existingId = database.taskDao().insertTask(Task(title = "Keep me", description = ""))
        val lifecycle = TaskLifecycle(
            TaskRepository(database.taskDao(), database.categoryDao()),
            NotificationHelper(ApplicationProvider.getApplicationContext()),
            ApplicationProvider.getApplicationContext(),
            database
        )

        try {
            lifecycle.importBackup(
                BackupManager.BackupData(
                    listOf(Task(id = 3, title = "Broken", description = "", recurrenceType = RecurrenceType.DAILY, recurrenceInterval = 0)),
                    emptyList()
                ),
                replaceExisting = true
            )
            throw AssertionError("Expected invalid parent reference to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Backup contains an invalid recurrence interval", expected.message)
        }

        assertEquals("Keep me", database.taskDao().getTaskById(existingId)?.title)
    }

    @Test
    fun clearAndResetCompletedPreserveArchivedTasks() = runBlocking {
        val dao = database.taskDao()
        val lifecycle = TaskLifecycle(
            TaskRepository(dao, database.categoryDao()),
            NotificationHelper(ApplicationProvider.getApplicationContext()),
            ApplicationProvider.getApplicationContext(),
            database
        )
        val completedId = dao.insertTask(Task(title = "Done pending", description = "", isCompleted = true, isArchived = false))
        val archivedCompletedId = dao.insertTask(Task(title = "Archived done", description = "", isCompleted = true, isArchived = true))

        lifecycle.resetCompleted()
        assertEquals(false, dao.getTaskById(completedId)?.isCompleted)
        assertEquals(true, dao.getTaskById(archivedCompletedId)?.isCompleted)

        dao.updateTask(dao.getTaskById(completedId)!!.copy(isCompleted = true))
        lifecycle.clearCompleted()
        assertNull(dao.getTaskById(completedId))
        assertNotNull(dao.getTaskById(archivedCompletedId))
        assertEquals(true, dao.getTaskById(archivedCompletedId)?.isArchived)
    }

    @Test
    fun backupDataIncludesCategoriesFlagAndWidgetOrdersByDueDate() = runBlocking {
        val dao = database.taskDao()
        database.categoryDao().insertCategory(Category(name = "Work", color = 0xFF1E88E5.toInt()))
        dao.insertTask(Task(title = "Anytime", description = "", dueDateMillis = null))
        dao.insertTask(Task(title = "Later", description = "", dueDateMillis = 2_000L))
        dao.insertTask(Task(title = "Soonest", description = "", dueDateMillis = 1_000L))
        dao.insertTask(Task(title = "Archived soon", description = "", dueDateMillis = 500L, isArchived = true))
        val lifecycle = TaskLifecycle(
            TaskRepository(dao, database.categoryDao()),
            NotificationHelper(ApplicationProvider.getApplicationContext()),
            ApplicationProvider.getApplicationContext(),
            database
        )

        val backup = lifecycle.backupData()
        assertEquals(true, backup.includesCategories)
        assertEquals(1, backup.categories.size)

        val widgetTasks = dao.getTopPendingTasksForWidget(10)
        assertEquals(listOf("Soonest", "Later", "Anytime"), widgetTasks.map { it.title })
    }

    @Test
    fun addingTasksFromBackupSkipsExistingDuplicatesAndLinksNewOccurrences() = runBlocking {
        val dao = database.taskDao()
        val categoryId = database.categoryDao().insertCategory(
            Category(name = "Bills", color = 0xff8822aa.toInt())
        ).toInt()
        val parentId = dao.insertTask(
            Task(
                title = "Pay rent",
                description = "Monthly apartment rent",
                dueDateMillis = 1_000_000L,
                priority = Priority.HIGH,
                recurrenceType = RecurrenceType.MONTHLY,
                recurrenceInterval = 1,
                categoryId = categoryId
            )
        ).toInt()
        val existingOccurrenceId = dao.insertTask(
            Task(
                title = "Pay rent",
                description = "Monthly apartment rent",
                dueDateMillis = 2_000_000L,
                priority = Priority.HIGH,
                recurrenceType = RecurrenceType.MONTHLY,
                recurrenceInterval = 1,
                parentTaskId = parentId,
                categoryId = categoryId,
                isCompleted = true
            )
        ).toInt()
        val lifecycle = TaskLifecycle(
            TaskRepository(dao, database.categoryDao()),
            NotificationHelper(ApplicationProvider.getApplicationContext()),
            ApplicationProvider.getApplicationContext(),
            database
        )

        val snapshot = lifecycle.backupData()
        assertEquals(0, lifecycle.importBackup(snapshot, replaceExisting = false))
        assertEquals(2, dao.getAllTasksForBackup().size)

        val newChild = snapshot.tasks.first { it.id == parentId }.copy(
            id = existingOccurrenceId + 100,
            dueDateMillis = 3_000_000L,
            parentTaskId = parentId,
            isCompleted = false
        )
        val updatedBackup = snapshot.copy(tasks = listOf(newChild) + snapshot.tasks)
        assertEquals(1, lifecycle.importBackup(updatedBackup, replaceExisting = false))

        val allAfterMerge = dao.getAllTasksForBackup()
        assertEquals(3, allAfterMerge.size)
        val insertedChild = allAfterMerge.single { it.dueDateMillis == 3_000_000L }
        assertEquals(parentId, insertedChild.parentTaskId)
        assertEquals(categoryId, insertedChild.categoryId)
    }

    @Test
    fun mergeImportRestoresAndReconcilesChecklistsForMatchedTasks() = runBlocking {
        val dao = database.taskDao()
        val subtaskDao = database.subtaskDao()
        val existingTaskId = dao.insertTask(
            Task(title = "Trip prep", description = "Pack early", priority = Priority.MEDIUM)
        ).toInt()
        val existingTask = dao.getTaskById(existingTaskId.toLong())!!
        val lifecycle = TaskLifecycle(
            TaskRepository(dao, database.categoryDao(), subtaskDao),
            NotificationHelper(ApplicationProvider.getApplicationContext()),
            ApplicationProvider.getApplicationContext(),
            database
        )

        val backup = BackupManager.BackupData(
            tasks = listOf(existingTask),
            categories = emptyList(),
            includesCategories = true,
            subtasks = listOf(
                Subtask(id = 101, taskId = existingTaskId, title = "Step 1", isCompleted = true, sortOrder = 0),
                Subtask(id = 102, taskId = existingTaskId, title = "Step 2", isCompleted = false, sortOrder = 1)
            )
        )

        assertEquals(0, lifecycle.importBackup(backup, replaceExisting = false))
        val restored = subtaskDao.getSubtasksForTask(existingTaskId)
        assertEquals(listOf("Step 1", "Step 2"), restored.map { it.title })
        assertEquals(listOf(true, false), restored.map { it.isCompleted })
        assertEquals(listOf(0, 1), restored.map { it.sortOrder })

        // Re-importing the same backup must not duplicate checklist items.
        assertEquals(0, lifecycle.importBackup(backup, replaceExisting = false))
        assertEquals(2, subtaskDao.getSubtasksForTask(existingTaskId).size)

        // Updating completion state and adding a new checklist row reconciles without duplicates.
        val updatedBackup = backup.copy(
            subtasks = listOf(
                Subtask(id = 101, taskId = existingTaskId, title = "Step 1", isCompleted = true, sortOrder = 0),
                Subtask(id = 102, taskId = existingTaskId, title = "Step 2", isCompleted = true, sortOrder = 1),
                Subtask(id = 103, taskId = existingTaskId, title = "Step 3", isCompleted = false, sortOrder = 2)
            )
        )
        assertEquals(0, lifecycle.importBackup(updatedBackup, replaceExisting = false))
        val reconciled = subtaskDao.getSubtasksForTask(existingTaskId)
        assertEquals(listOf("Step 1", "Step 2", "Step 3"), reconciled.map { it.title })
        assertEquals(listOf(true, true, false), reconciled.map { it.isCompleted })
    }

    @Test
    fun mergeImportPreservesMixedCompletionStatesForDuplicateSubtaskTitles() = runBlocking {
        val dao = database.taskDao()
        val subtaskDao = database.subtaskDao()
        val lifecycle = TaskLifecycle(
            TaskRepository(dao, database.categoryDao(), subtaskDao),
            NotificationHelper(ApplicationProvider.getApplicationContext()),
            ApplicationProvider.getApplicationContext(),
            database
        )

        // Case 1: existing [Step (done=true)], incoming [Step (done=false), Step (done=true)]
        val firstTaskId = dao.insertTask(Task(title = "Dup A", description = "")).toInt()
        subtaskDao.insertSubtask(Subtask(taskId = firstTaskId, title = "Step", isCompleted = true, sortOrder = 0))
        val firstBackup = BackupManager.BackupData(
            tasks = listOf(dao.getTaskById(firstTaskId.toLong())!!),
            categories = emptyList(),
            includesCategories = true,
            subtasks = listOf(
                Subtask(id = 201, taskId = firstTaskId, title = "Step", isCompleted = false, sortOrder = 0),
                Subtask(id = 202, taskId = firstTaskId, title = "Step", isCompleted = true, sortOrder = 1)
            )
        )
        assertEquals(0, lifecycle.importBackup(firstBackup, replaceExisting = false))
        val firstMerged = subtaskDao.getSubtasksForTask(firstTaskId)
        assertEquals(2, firstMerged.size)
        assertEquals(1, firstMerged.count { it.isCompleted })
        assertEquals(1, firstMerged.count { !it.isCompleted })

        // Repeat import stays idempotent.
        assertEquals(0, lifecycle.importBackup(firstBackup, replaceExisting = false))
        val firstRepeated = subtaskDao.getSubtasksForTask(firstTaskId)
        assertEquals(2, firstRepeated.size)
        assertEquals(1, firstRepeated.count { it.isCompleted })
        assertEquals(1, firstRepeated.count { !it.isCompleted })

        // Case 2: existing [Step (done=false)], incoming [Step (done=true), Step (done=false)]
        val secondTaskId = dao.insertTask(Task(title = "Dup B", description = "")).toInt()
        subtaskDao.insertSubtask(Subtask(taskId = secondTaskId, title = "Step", isCompleted = false, sortOrder = 0))
        val secondBackup = BackupManager.BackupData(
            tasks = listOf(dao.getTaskById(secondTaskId.toLong())!!),
            categories = emptyList(),
            includesCategories = true,
            subtasks = listOf(
                Subtask(id = 301, taskId = secondTaskId, title = "Step", isCompleted = true, sortOrder = 0),
                Subtask(id = 302, taskId = secondTaskId, title = "Step", isCompleted = false, sortOrder = 1)
            )
        )
        assertEquals(0, lifecycle.importBackup(secondBackup, replaceExisting = false))
        val secondMerged = subtaskDao.getSubtasksForTask(secondTaskId)
        assertEquals(2, secondMerged.size)
        assertEquals(1, secondMerged.count { it.isCompleted })
        assertEquals(1, secondMerged.count { !it.isCompleted })

        assertEquals(0, lifecycle.importBackup(secondBackup, replaceExisting = false))
        val secondRepeated = subtaskDao.getSubtasksForTask(secondTaskId)
        assertEquals(2, secondRepeated.size)
        assertEquals(1, secondRepeated.count { it.isCompleted })
        assertEquals(1, secondRepeated.count { !it.isCompleted })
    }
}
