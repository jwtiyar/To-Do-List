package io.github.jwtiyar.simplertask.task

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import io.github.jwtiyar.simplertask.data.local.TaskDatabase
import io.github.jwtiyar.simplertask.data.local.dao.CompletionSnapshot
import io.github.jwtiyar.simplertask.data.backup.BackupManager
import androidx.room.withTransaction
import io.github.jwtiyar.simplertask.data.repository.TaskRepository
import io.github.jwtiyar.simplertask.service.NotificationHelper
import io.github.jwtiyar.simplertask.widget.TaskWidgetProvider
import javax.inject.Inject

/** Keeps task writes, alarms and the home-screen widget in step. */
class TaskLifecycle @Inject constructor(
    private val repository: TaskRepository,
    private val reminders: NotificationHelper,
    @ApplicationContext private val context: Context,
    private val database: TaskDatabase
) {
    /** Persisted task and checklist rows captured atomically on delete so undo can restore them. */
    data class DeletedTask(
        val task: Task,
        val subtasks: List<Subtask> = emptyList()
    )

    suspend fun backupData(): BackupManager.BackupData = database.withTransaction {
        BackupManager.BackupData(
            tasks = database.taskDao().getAllTasksForBackup(),
            categories = database.categoryDao().getAllCategoriesForBackup(),
            includesCategories = true,
            subtasks = database.subtaskDao().getAllSubtasksForBackup()
        )
    }

    suspend fun importBackup(data: BackupManager.BackupData, replaceExisting: Boolean): Int {
        val originalIds = data.tasks.map { it.id }
        require(originalIds.all { it > 0 } && originalIds.distinct().size == originalIds.size) {
            "Backup contains duplicate or invalid task IDs"
        }
        require(data.tasks.all { it.recurrenceType == null || it.recurrenceInterval > 0 }) {
            "Backup contains an invalid recurrence interval"
        }
        require(data.categories.map { it.id }.distinct().size == data.categories.size) {
            "Backup contains duplicate category IDs"
        }
        val incomingTaskIds = data.tasks.map { it.id }.toSet()
        require(data.subtasks.map { it.id }.filter { it > 0 }.distinct().size ==
            data.subtasks.map { it.id }.filter { it > 0 }.size) {
            "Backup contains duplicate subtask IDs"
        }
        require(data.subtasks.all { it.taskId in incomingTaskIds }) {
            "Backup contains a checklist item referencing a missing task"
        }

        val before = if (replaceExisting) repository.getAllTasksForBackup() else emptyList()
        val restored = database.withTransaction {
            val categoryIds = mutableMapOf<Int, Int>()
            val categoryDao = database.categoryDao()
            if (replaceExisting) {
                database.taskDao().clearAllTasks()
                if (data.includesCategories) categoryDao.clearAllCategories()
            }
            for (category in data.categories) {
                val existing = categoryDao.getCategoryByName(category.name)
                categoryIds[category.id] = existing?.id ?: categoryDao.insertCategory(category.copy(id = 0)).toInt()
            }
            val existingTasks = if (replaceExisting) {
                emptyList()
            } else {
                database.taskDao().getAllTasksForBackup()
            }
            val consumedExistingIds = mutableSetOf<Int>()
            val taskIds = mutableMapOf<Int, Int>()
            val newlyInserted = mutableListOf<Pair<Task, Task>>()
            for (task in data.tasks) {
                val categoryId = task.categoryId?.let { categoryIds[it] }
                val existing = if (!replaceExisting) {
                    findMatchingExistingTask(existingTasks, consumedExistingIds, task, categoryId)
                } else {
                    null
                }
                if (existing != null) {
                    consumedExistingIds.add(existing.id)
                    taskIds[task.id] = existing.id
                    val incomingChildren = data.subtasks
                        .filter { it.taskId == task.id }
                        .sortedWith(compareBy<Subtask> { it.sortOrder }.thenBy { it.id })
                    if (incomingChildren.isNotEmpty()) {
                        val subtaskDao = database.subtaskDao()
                        val existingChildren = subtaskDao.getSubtasksForTask(existing.id)
                        val consumedSubtasks = mutableSetOf<Int>()
                        val matchedIncomingIndices = mutableSetOf<Int>()

                        // Pass 1: match exact (title, isCompleted) pairs first so mixed duplicate titles keep their states.
                        incomingChildren.forEachIndexed { index, incoming ->
                            val exact = existingChildren.firstOrNull {
                                it.id !in consumedSubtasks &&
                                    it.title == incoming.title &&
                                    it.isCompleted == incoming.isCompleted
                            }
                            if (exact != null) {
                                consumedSubtasks.add(exact.id)
                                matchedIncomingIndices.add(index)
                            }
                        }

                        // Pass 2: reconcile remaining incoming items by title or insert as missing.
                        var nextSortOrder = (existingChildren.maxOfOrNull { it.sortOrder } ?: -1) + 1
                        val missingChildren = mutableListOf<Subtask>()
                        incomingChildren.forEachIndexed { index, incoming ->
                            if (index in matchedIncomingIndices) return@forEachIndexed
                            val byTitle = existingChildren.firstOrNull {
                                it.id !in consumedSubtasks && it.title == incoming.title
                            }
                            if (byTitle != null) {
                                consumedSubtasks.add(byTitle.id)
                                if (!byTitle.isCompleted && incoming.isCompleted) {
                                    subtaskDao.updateSubtask(byTitle.copy(isCompleted = true))
                                }
                            } else {
                                missingChildren.add(
                                    incoming.copy(id = 0, taskId = existing.id, sortOrder = nextSortOrder++)
                                )
                            }
                        }
                        if (missingChildren.isNotEmpty()) {
                            subtaskDao.insertSubtasks(missingChildren)
                        }
                    }
                } else {
                    // Legacy backups did not carry category records; keep their tasks uncategorized.
                    val row = task.copy(id = 0, parentTaskId = null, categoryId = categoryId, notificationId = null)
                    val id = database.taskDao().insertTask(row).toInt()
                    taskIds[task.id] = id
                    newlyInserted.add(task to row.copy(id = id))
                    val children = data.subtasks
                        .filter { it.taskId == task.id }
                        .sortedWith(compareBy<Subtask> { it.sortOrder }.thenBy { it.id })
                        .mapIndexed { index, subtask ->
                            subtask.copy(id = 0, taskId = id, sortOrder = index)
                        }
                    if (children.isNotEmpty()) database.subtaskDao().insertSubtasks(children)
                }
            }
            newlyInserted.map { (originalTask, insertedRow) ->
                val parentId = originalTask.parentTaskId?.let(taskIds::get)
                insertedRow.copy(parentTaskId = parentId).also {
                    if (parentId != null) database.taskDao().updateTask(it)
                }
            }
        }
        before.forEach(reminders::cancelNotification)
        restored.forEach(reminders::scheduleNotification)
        TaskWidgetProvider.updateAllWidgets(context)
        return restored.size
    }

    private fun findMatchingExistingTask(
        existingTasks: List<Task>,
        consumedExistingIds: Set<Int>,
        incoming: Task,
        mappedCategoryId: Int?
    ): Task? {
        return existingTasks.firstOrNull {
            it.id !in consumedExistingIds && it.id == incoming.id && matchesIncoming(it, incoming, mappedCategoryId)
        } ?: existingTasks.firstOrNull {
            it.id !in consumedExistingIds && matchesIncoming(it, incoming, mappedCategoryId)
        }
    }

    private fun matchesIncoming(existing: Task, incoming: Task, mappedCategoryId: Int?): Boolean =
        existing.title == incoming.title &&
            existing.description == incoming.description &&
            existing.isCompleted == incoming.isCompleted &&
            existing.isSaved == incoming.isSaved &&
            existing.isArchived == incoming.isArchived &&
            existing.dueDateMillis == incoming.dueDateMillis &&
            existing.priority == incoming.priority &&
            existing.recurrenceType == incoming.recurrenceType &&
            existing.recurrenceInterval == incoming.recurrenceInterval &&
            existing.recurrenceEndDate == incoming.recurrenceEndDate &&
            existing.categoryId == mappedCategoryId

    suspend fun create(task: Task): Task = createWithSubtasks(task, emptyList())

    suspend fun createWithSubtasks(task: Task, subtasks: List<Subtask>): Task {
        val inserted = database.withTransaction {
            val id = database.taskDao().insertTask(task)
            val saved = task.copy(id = id.toInt())
            val children = subtasks
                .filter { it.title.isNotBlank() }
                .mapIndexed { index, subtask ->
                    subtask.copy(id = 0, taskId = saved.id, sortOrder = index)
                }
            if (children.isNotEmpty()) database.subtaskDao().insertSubtasks(children)
            saved
        }
        reminders.scheduleNotification(inserted)
        TaskWidgetProvider.updateAllWidgets(context)
        return inserted
    }

    suspend fun saveWithSubtasks(task: Task, subtasks: List<Subtask>): Boolean {
        val previous = database.withTransaction {
            val existingTask = database.taskDao().getTaskById(task.id.toLong()) ?: return@withTransaction null
            val updated = database.taskDao().updateTask(task)
            if (updated == 0) return@withTransaction null
            val subtaskDao = database.subtaskDao()
            val existingById = subtaskDao.getSubtasksForTask(task.id).associateBy { it.id }
            val normalized = subtasks
                .filter { it.title.isNotBlank() }
                .mapIndexed { index, subtask ->
                    subtask.copy(
                        taskId = task.id,
                        title = subtask.title.trim(),
                        sortOrder = index
                    )
                }
            val keptIds = mutableSetOf<Int>()
            val toInsert = mutableListOf<Subtask>()
            for (item in normalized) {
                val existing = if (item.id > 0 && item.id !in keptIds) existingById[item.id] else null
                if (existing != null) {
                    keptIds.add(existing.id)
                    if (existing != item) {
                        subtaskDao.updateSubtask(item)
                    }
                } else {
                    toInsert.add(item.copy(id = 0))
                }
            }
            existingById.keys
                .filter { it !in keptIds }
                .forEach { subtaskDao.deleteById(it) }
            if (toInsert.isNotEmpty()) {
                subtaskDao.insertSubtasks(toInsert)
            }
            existingTask
        } ?: return false
        reminders.cancelNotification(previous)
        reminders.scheduleNotification(task)
        TaskWidgetProvider.updateAllWidgets(context)
        return true
    }

    suspend fun complete(id: Long): Long? {
        val completed = repository.completeTask(id) ?: return null
        reminders.cancelNotification(completed.original)
        completed.next?.let(reminders::scheduleNotification)
        TaskWidgetProvider.updateAllWidgets(context)
        return completed.next?.id?.toLong()
    }

    suspend fun reopen(id: Long) {
        val task = repository.getTaskById(id) ?: return
        if (!task.isCompleted) return
        val reopened = task.copy(isCompleted = false)
        repository.updateTask(reopened)
        reminders.scheduleNotification(reopened)
        TaskWidgetProvider.updateAllWidgets(context)
    }

    suspend fun undoCompletion(id: Long, nextId: Long?) {
        val undone = repository.undoCompletion(id, nextId) ?: return
        undone.removedNext?.let(reminders::cancelNotification)
        reminders.scheduleNotification(undone.restored)
        TaskWidgetProvider.updateAllWidgets(context)
    }

    suspend fun update(task: Task) {
        val previous = repository.getTaskById(task.id.toLong()) ?: return
        repository.updateTask(task)
        reminders.cancelNotification(previous)
        reminders.scheduleNotification(task)
        TaskWidgetProvider.updateAllWidgets(context)
    }

    suspend fun delete(id: Long): DeletedTask? {
        val deleted = database.withTransaction {
            val task = database.taskDao().getTaskById(id) ?: return@withTransaction null
            val children = database.subtaskDao().getSubtasksForTask(task.id)
            database.taskDao().deleteTask(task)
            DeletedTask(task, children)
        } ?: return null
        reminders.cancelNotification(deleted.task)
        TaskWidgetProvider.updateAllWidgets(context)
        return deleted
    }

    suspend fun restore(deleted: DeletedTask) = restore(deleted.task, deleted.subtasks)

    suspend fun restore(task: Task, subtasks: List<Subtask> = emptyList()) {
        database.withTransaction {
            database.taskDao().insertRestoredTask(task)
            if (subtasks.isNotEmpty()) {
                database.subtaskDao().insertSubtasks(
                    subtasks.mapIndexed { index, child ->
                        child.copy(id = 0, taskId = task.id, sortOrder = index)
                    }
                )
            }
        }
        reminders.scheduleNotification(task)
        TaskWidgetProvider.updateAllWidgets(context)
    }

    suspend fun snooze(id: Long, until: Long) {
        val task = repository.getTaskById(id) ?: return
        if (task.isCompleted || task.isArchived) return
        update(task.copy(dueDateMillis = until))
    }

    suspend fun clearCompleted() {
        val completed = repository.getAllTasksForBackup().filter { it.isCompleted && !it.isArchived }
        repository.deleteCompletedTasks()
        completed.forEach(reminders::cancelNotification)
        TaskWidgetProvider.updateAllWidgets(context)
    }

    suspend fun resetCompleted(): CompletionSnapshot {
        val completed = repository.getAllTasksForBackup().filter { it.isCompleted && !it.isArchived }
        val snapshot = repository.resetAllTasksToPending()
        completed.forEach { reminders.scheduleNotification(it.copy(isCompleted = false)) }
        TaskWidgetProvider.updateAllWidgets(context)
        return snapshot
    }

    suspend fun undoResetCompleted(snapshot: CompletionSnapshot) {
        repository.restoreCompletion(snapshot)
        val restoredIds = snapshot.taskIds.toSet()
        repository.getAllTasksForBackup()
            .filter { it.id in restoredIds }
            .forEach(reminders::cancelNotification)
        TaskWidgetProvider.updateAllWidgets(context)
    }
}
