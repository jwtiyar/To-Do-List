package io.github.jwtiyar.simplertask.data.local.dao

import androidx.room.*
import androidx.paging.PagingSource
import kotlinx.coroutines.flow.Flow
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.local.entity.getNextDueDate
import io.github.jwtiyar.simplertask.data.local.entity.isRecurring

data class TaskListRow(
    @Embedded val task: Task,
    @ColumnInfo(name = "subtask_total") val subtaskTotal: Int = 0,
    @ColumnInfo(name = "subtask_done") val subtaskDone: Int = 0
) {
    fun toTask(): Task = task.apply {
        subtaskTotal = this@TaskListRow.subtaskTotal
        subtaskDone = this@TaskListRow.subtaskDone
    }
}

data class DayCounts(
    @ColumnInfo(name = "total") val total: Int,
    @ColumnInfo(name = "completed") val completed: Int
)

/** IDs that were marked complete before a reset, kept so the reset can be undone. */
data class CompletionSnapshot(
    val taskIds: List<Int> = emptyList(),
    val subtaskIds: List<Int> = emptyList()
)

@Dao
interface TaskDao {
    @Transaction
    suspend fun completeTask(id: Long): Completion? {
        val task = getTaskById(id) ?: return null
        if (task.isCompleted || task.isArchived) return null

        val nextDue = if (task.isRecurring()) task.getNextDueDate() else null
        updateTask(task.copy(isCompleted = true))
        val next = nextDue?.let { due ->
            val occurrence = task.copy(
                id = 0,
                isCompleted = false,
                dueDateMillis = due,
                notificationId = null,
                parentTaskId = task.parentTaskId ?: task.id
            )
            val nextId = insertTask(occurrence).toInt()
            copySubtasksForRecurrence(task.id, nextId)
            occurrence.copy(id = nextId)
        }
        return Completion(task, next)
    }

    @Query("INSERT INTO subtask (taskId, title, isCompleted, sortOrder) SELECT :newTaskId, title, 0, sortOrder FROM subtask WHERE taskId = :oldTaskId ORDER BY sortOrder ASC, id ASC")
    suspend fun copySubtasksForRecurrence(oldTaskId: Int, newTaskId: Int)

    data class Completion(val original: Task, val next: Task?)

    @Transaction
    suspend fun undoCompletion(id: Long, nextId: Long?): Undo? {
        val task = getTaskById(id) ?: return null
        if (!task.isCompleted) return null
        val next = nextId?.let { getTaskById(it) }
        if (next != null && (next.parentTaskId != (task.parentTaskId ?: task.id) || next.isCompleted)) {
            return null
        }
        updateTask(task.copy(isCompleted = false))
        next?.let { deleteTask(it) }
        return Undo(task.copy(isCompleted = false), next)
    }

    data class Undo(val restored: Task, val removedNext: Task?)

    // Efficient count queries for UI indicators
    @Query("SELECT COUNT(*) FROM task WHERE isCompleted = 0 AND isArchived = 0")
    fun getPendingTasksCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM task WHERE isCompleted = 1 AND isArchived = 0")
    fun getCompletedTasksCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM task WHERE isSaved = 1 AND isArchived = 0")
    fun getSavedTasksCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM task WHERE isArchived = 1")
    fun getArchivedTasksCount(): Flow<Int>

    // Paginated search for efficient large result set handling
    @Query("""SELECT task.*,
        (SELECT COUNT(*) FROM subtask WHERE subtask.taskId = task.id) AS subtask_total,
        (SELECT COUNT(*) FROM subtask WHERE subtask.taskId = task.id AND subtask.isCompleted = 1) AS subtask_done
        FROM task WHERE (title LIKE :query OR description LIKE :query) AND isArchived = 0 ORDER BY id DESC""")
    fun searchTaskRowsPaged(query: String): PagingSource<Int, TaskListRow>

    @Query("SELECT * FROM task WHERE (title LIKE :query OR description LIKE :query) AND isArchived = 0 ORDER BY id DESC")
    fun searchTasksPaged(query: String): PagingSource<Int, Task>

    // Legacy search method - keep for compatibility but consider deprecating
    @Query("SELECT * FROM task WHERE (title LIKE :query OR description LIKE :query) AND isArchived = 0 ORDER BY id DESC")
    fun searchTasks(query: String): Flow<List<Task>>

    @Transaction
    suspend fun resetAllTasksToPending(): CompletionSnapshot {
        val taskIds = getActiveCompletedTaskIds()
        val subtaskIds = getCompletedSubtaskIds()
        resetAllTaskCompletion()
        resetSubtaskCompletion()
        return CompletionSnapshot(taskIds, subtaskIds)
    }

    @Query("SELECT id FROM task WHERE isCompleted = 1 AND isArchived = 0")
    suspend fun getActiveCompletedTaskIds(): List<Int>

    @Query("SELECT id FROM subtask WHERE isCompleted = 1 AND taskId IN (SELECT id FROM task WHERE isArchived = 0)")
    suspend fun getCompletedSubtaskIds(): List<Int>

    @Query("UPDATE task SET isCompleted = 0 WHERE isCompleted = 1 AND isArchived = 0")
    suspend fun resetAllTaskCompletion()

    @Query("UPDATE subtask SET isCompleted = 0 WHERE isCompleted = 1 AND taskId IN (SELECT id FROM task WHERE isArchived = 0)")
    suspend fun resetSubtaskCompletion()

    @Query("UPDATE task SET isCompleted = 1 WHERE id = :id AND isArchived = 0")
    suspend fun markTaskCompleted(id: Int)

    @Query("UPDATE subtask SET isCompleted = 1 WHERE id = :id AND taskId IN (SELECT id FROM task WHERE isArchived = 0)")
    suspend fun markSubtaskCompleted(id: Int)

    @Transaction
    suspend fun restoreCompletion(snapshot: CompletionSnapshot) {
        snapshot.taskIds.forEach { markTaskCompleted(it) }
        snapshot.subtaskIds.forEach { markSubtaskCompleted(it) }
    }
    @Query("SELECT * FROM task WHERE isArchived = 0 ORDER BY id DESC")
    fun getAllTasks(): Flow<List<Task>>

    @Query("SELECT * FROM task WHERE isArchived = 0 ORDER BY id DESC")
    fun pagingAllTasks(): PagingSource<Int, Task>

    @RawQuery(observedEntities = [Task::class, Subtask::class])
    fun pagingSortedTaskRows(query: androidx.sqlite.db.SupportSQLiteQuery): PagingSource<Int, TaskListRow>

    @RawQuery
    suspend fun getFirstSortedTaskId(query: androidx.sqlite.db.SupportSQLiteQuery): Int?

    @RawQuery(observedEntities = [Task::class])
    fun pagingSortedTasks(query: androidx.sqlite.db.SupportSQLiteQuery): PagingSource<Int, Task>

    // Today dashboard queries. Day boundaries are local start-of-day inclusive / next-day exclusive.
    @Query("""SELECT COUNT(*) AS total,
        COALESCE(SUM(CASE WHEN isCompleted = 1 THEN 1 ELSE 0 END), 0) AS completed
        FROM task
        WHERE isArchived = 0 AND dueDateMillis IS NOT NULL
        AND dueDateMillis >= :start AND dueDateMillis < :end""")
    fun observeDayCounts(start: Long, end: Long): Flow<DayCounts>

    @Query("""SELECT COUNT(*) FROM task
        WHERE isArchived = 0 AND isCompleted = 0 AND dueDateMillis IS NOT NULL
        AND dueDateMillis < :start""")
    fun observeOverdueCount(start: Long): Flow<Int>

    @Query("""SELECT * FROM task
        WHERE isArchived = 0 AND dueDateMillis IS NOT NULL
        AND dueDateMillis >= :start AND dueDateMillis < :end
        ORDER BY dueDateMillis ASC, id DESC""")
    fun observeTasksBetween(start: Long, end: Long): Flow<List<Task>>

    @Query("""SELECT task.*,
        (SELECT COUNT(*) FROM subtask WHERE subtask.taskId = task.id) AS subtask_total,
        (SELECT COUNT(*) FROM subtask WHERE subtask.taskId = task.id AND subtask.isCompleted = 1) AS subtask_done
        FROM task
        WHERE isArchived = 0 AND dueDateMillis IS NOT NULL
        AND ((dueDateMillis < :start AND isCompleted = 0)
            OR (dueDateMillis >= :start AND dueDateMillis < :end))
        ORDER BY CASE WHEN dueDateMillis < :start THEN 0 WHEN isCompleted = 0 THEN 1 ELSE 2 END,
            dueDateMillis ASC, id DESC""")
    fun pagingTodayTasks(start: Long, end: Long): PagingSource<Int, TaskListRow>

    @Query("""SELECT task.*,
        (SELECT COUNT(*) FROM subtask WHERE subtask.taskId = task.id) AS subtask_total,
        (SELECT COUNT(*) FROM subtask WHERE subtask.taskId = task.id AND subtask.isCompleted = 1) AS subtask_done
        FROM task
        WHERE isArchived = 0 AND dueDateMillis IS NOT NULL
        AND dueDateMillis >= :start AND dueDateMillis < :end
        AND (:completed IS NULL OR isCompleted = :completed)
        ORDER BY isCompleted ASC, dueDateMillis ASC, id DESC""")
    fun pagingTasksForDay(start: Long, end: Long, completed: Boolean? = null): PagingSource<Int, TaskListRow>

    @Query("""SELECT id FROM task
        WHERE isArchived = 0 AND dueDateMillis IS NOT NULL
        AND dueDateMillis >= :start AND dueDateMillis < :end
        AND (:completed IS NULL OR isCompleted = :completed)
        ORDER BY isCompleted ASC, dueDateMillis ASC, id DESC
        LIMIT 1""")
    suspend fun getFirstTaskIdForDay(start: Long, end: Long, completed: Boolean? = null): Int?


    @Query("SELECT * FROM task WHERE isCompleted = 0 AND isArchived = 0 ORDER BY id DESC")
    fun getPendingTasks(): Flow<List<Task>>

    @Query("SELECT * FROM task WHERE isCompleted = 0 AND isArchived = 0 ORDER BY id DESC")
    fun pagingPendingTasks(): PagingSource<Int, Task>


    @Query("SELECT * FROM task WHERE isCompleted = 1 AND isArchived = 0 ORDER BY id DESC")
    fun getCompletedTasks(): Flow<List<Task>>

    @Query("SELECT * FROM task WHERE isCompleted = 1 AND isArchived = 0 ORDER BY id DESC")
    fun pagingCompletedTasks(): PagingSource<Int, Task>

    
    @Query("SELECT * FROM task WHERE isSaved = 1 AND isArchived = 0 ORDER BY id DESC")
    fun getSavedTasks(): Flow<List<Task>>

    @Query("SELECT * FROM task WHERE isSaved = 1 AND isArchived = 0 ORDER BY id DESC")
    fun pagingSavedTasks(): PagingSource<Int, Task>

    
    @Query("SELECT * FROM task WHERE isArchived = 1 ORDER BY id DESC")
    fun getArchivedTasks(): Flow<List<Task>>

    @Query("SELECT * FROM task WHERE isArchived = 1 ORDER BY id DESC")
    fun pagingArchivedTasks(): PagingSource<Int, Task>

    // Recurring tasks queries
    @Query("SELECT * FROM task WHERE recurrenceType IS NOT NULL AND isArchived = 0 ORDER BY id DESC")
    fun getRecurringTasks(): Flow<List<Task>>

    @Query("SELECT * FROM task WHERE recurrenceType IS NOT NULL AND isArchived = 0 ORDER BY id DESC")
    fun pagingRecurringTasks(): PagingSource<Int, Task>

    @Query("SELECT * FROM task WHERE parentTaskId = :parentId ORDER BY dueDateMillis ASC")
    fun getTaskInstances(parentId: Int): Flow<List<Task>>

    @Query("SELECT COUNT(*) FROM task WHERE recurrenceType IS NOT NULL AND isArchived = 0")
    fun getRecurringTasksCount(): Flow<Int>

    // Category queries
    @Query("SELECT * FROM task WHERE categoryId = :categoryId AND isArchived = 0 ORDER BY id DESC")
    fun getTasksByCategory(categoryId: Int): Flow<List<Task>>

    @Query("SELECT * FROM task WHERE categoryId = :categoryId AND isArchived = 0 ORDER BY id DESC")
    fun pagingTasksByCategory(categoryId: Int): PagingSource<Int, Task>

    @Query("SELECT COUNT(*) FROM task WHERE categoryId = :categoryId AND isArchived = 0")
    fun getTasksCountByCategory(categoryId: Int): Flow<Int>


    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTask(task: Task): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRestoredTask(task: Task): Long

    @Update
    suspend fun updateTask(task: Task): Int

    @Delete
    suspend fun deleteTask(task: Task)

    @Query("DELETE FROM task WHERE isCompleted = 1 AND isArchived = 0")
    suspend fun deleteCompletedTasks()

    @Query("DELETE FROM task")
    suspend fun deleteAllTasks()

    @Query("SELECT * FROM task WHERE title = :title AND dueDateMillis = :dueDateMillis ORDER BY id DESC LIMIT 1")
    suspend fun getTaskByTitleAndDueDate(title: String, dueDateMillis: Long): Task?

    @Query("SELECT COUNT(*) FROM subtask WHERE taskId = :taskId")
    suspend fun getSubtaskCount(taskId: Int): Int

    @Query("SELECT COUNT(*) FROM subtask WHERE taskId = :taskId AND isCompleted = 1")
    suspend fun getCompletedSubtaskCount(taskId: Int): Int

    @Query("SELECT * FROM task WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: Long): Task?
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTasks(tasks: List<Task>)
    
    @Query("DELETE FROM task")
    suspend fun clearAllTasks()

    @Query("UPDATE task SET categoryId = NULL")
    suspend fun clearTaskCategoryReferences()

    @Query("UPDATE task SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun clearCategoryFromTasks(categoryId: Int)

    @Query("DELETE FROM category WHERE id = :categoryId")
    suspend fun deleteCategoryById(categoryId: Int)

    @Transaction
    suspend fun deleteCategoryAndClearTasks(categoryId: Int) {
        clearCategoryFromTasks(categoryId)
        deleteCategoryById(categoryId)
    }

    // For backup operations only - loads all tasks (use sparingly)
    @Query("SELECT * FROM task ORDER BY id DESC")
    suspend fun getAllTasksForBackup(): List<Task>

    // For BootReceiver - gets pending tasks with due dates for notification rescheduling
    @Query("SELECT * FROM task WHERE isCompleted = 0 AND isArchived = 0 AND dueDateMillis IS NOT NULL AND dueDateMillis > :currentTime ORDER BY dueDateMillis ASC")
    suspend fun getPendingTasksForBootReschedule(currentTime: Long = System.currentTimeMillis()): List<Task>

    // For Widget - gets top pending tasks ordered by due date (soonest/overdue first)
    @Query("SELECT * FROM task WHERE isCompleted = 0 AND isArchived = 0 ORDER BY dueDateMillis IS NULL, dueDateMillis ASC, id DESC LIMIT :limit")
    suspend fun getTopPendingTasksForWidget(limit: Int = 10): List<Task>
}
