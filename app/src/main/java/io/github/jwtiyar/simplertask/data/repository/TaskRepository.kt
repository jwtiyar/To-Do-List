package io.github.jwtiyar.simplertask.data.repository

import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import io.github.jwtiyar.simplertask.data.local.entity.isRecurring
import io.github.jwtiyar.simplertask.data.local.entity.getNextDueDate
import io.github.jwtiyar.simplertask.data.local.dao.TaskDao
import io.github.jwtiyar.simplertask.data.local.dao.TaskListRow
import io.github.jwtiyar.simplertask.data.local.dao.DayCounts
import io.github.jwtiyar.simplertask.data.local.dao.CategoryDao
import io.github.jwtiyar.simplertask.data.local.dao.SubtaskDao
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.sqlite.db.SimpleSQLiteQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Repository acting as the single source of truth for Tasks.
 *
 * Responsibilities:
 * - Expose paginated data streams for efficient UI rendering (prevents loading large datasets into memory).
 * - Perform write operations (insert / update / delete / toggle) on Dispatchers.IO.
 * - Encapsulate incidental business logic (toggling flags, archival rules).
 * - Provide efficient count queries for UI indicators.
 */
class TaskRepository @Inject constructor(
    private val taskDao: TaskDao,
    private val categoryDao: CategoryDao,
    private val subtaskDao: SubtaskDao
) {
    constructor(taskDao: TaskDao, categoryDao: CategoryDao) : this(
        taskDao,
        categoryDao,
        object : SubtaskDao {
            override fun getSubtasks(taskId: Int): Flow<List<Subtask>> = throw UnsupportedOperationException("SubtaskDao not configured")
            override suspend fun getSubtasksForTask(taskId: Int): List<Subtask> = emptyList()
            override suspend fun insertSubtask(subtask: Subtask): Long = throw UnsupportedOperationException("SubtaskDao not configured")
            override suspend fun insertSubtasks(subtasks: List<Subtask>) = throw UnsupportedOperationException("SubtaskDao not configured")
            override suspend fun updateSubtask(subtask: Subtask): Int = throw UnsupportedOperationException("SubtaskDao not configured")
            override suspend fun deleteSubtask(subtask: Subtask) = throw UnsupportedOperationException("SubtaskDao not configured")
            override suspend fun deleteById(id: Int) = throw UnsupportedOperationException("SubtaskDao not configured")
            override suspend fun deleteForTask(taskId: Int) = throw UnsupportedOperationException("SubtaskDao not configured")
            override suspend fun getAllSubtasksForBackup(): List<Subtask> = emptyList()
            override suspend fun clearAllSubtasks() = throw UnsupportedOperationException("SubtaskDao not configured")
        }
    )
    // Optimized paging configuration for smooth scrolling and memory efficiency
    private val pagingConfig = PagingConfig(
        pageSize = 20,                    // Load 20 items per page
        prefetchDistance = 5,             // Start loading next page when 5 items remain
        enablePlaceholders = false,       // Don't show placeholder items
        initialLoadSize = 20,             // Initial load size
        maxSize = 200                     // Keep max 200 items in memory (5 pages)
    )

    enum class TaskScope { ALL, PENDING, COMPLETED, SAVED, ARCHIVED, RECURRING, CATEGORY }
    enum class TaskOrder { DATE, NAME, PRIORITY }

    fun pageTasks(scope: TaskScope, order: TaskOrder, categoryId: Int? = null): Flow<PagingData<Task>> {
        val query = sortedTaskQuery(scope, order, categoryId)
        return Pager(pagingConfig) { taskDao.pagingSortedTaskRows(query) }.flow
            .map { pagingData -> pagingData.map(TaskListRow::toTask) }
    }

    fun pageTasksForDay(
        startInclusive: Long,
        endExclusive: Long,
        scope: TaskScope = TaskScope.ALL
    ): Flow<PagingData<Task>> {
        val completed = when (scope) {
            TaskScope.PENDING -> false
            TaskScope.COMPLETED -> true
            else -> null
        }
        return Pager(pagingConfig) {
            taskDao.pagingTasksForDay(startInclusive, endExclusive, completed)
        }.flow
            .map { pagingData -> pagingData.map(TaskListRow::toTask) }
    }

    fun observeDayCounts(startInclusive: Long, endExclusive: Long): Flow<DayCounts> =
        taskDao.observeDayCounts(startInclusive, endExclusive)

    fun observeOverdueCount(dayStartInclusive: Long): Flow<Int> =
        taskDao.observeOverdueCount(dayStartInclusive)

    fun observeTasksBetween(startInclusive: Long, endExclusive: Long): Flow<List<Task>> =
        taskDao.observeTasksBetween(startInclusive, endExclusive)

    fun getSubtasks(taskId: Int): Flow<List<Subtask>> = subtaskDao.getSubtasks(taskId)

    suspend fun getSubtasksForTask(taskId: Int): List<Subtask> = withContext(Dispatchers.IO) {
        subtaskDao.getSubtasksForTask(taskId)
    }

    suspend fun getAllSubtasksForBackup(): List<Subtask> = withContext(Dispatchers.IO) {
        subtaskDao.getAllSubtasksForBackup()
    }

    private fun filterWhereClause(scope: TaskScope, categoryId: Int?): Pair<String, Array<Any>> {
        val where = when (scope) {
            TaskScope.ALL -> "isArchived = 0"
            TaskScope.PENDING -> "isCompleted = 0 AND isArchived = 0"
            TaskScope.COMPLETED -> "isCompleted = 1 AND isArchived = 0"
            TaskScope.SAVED -> "isSaved = 1 AND isArchived = 0"
            TaskScope.ARCHIVED -> "isArchived = 1"
            TaskScope.RECURRING -> "recurrenceType IS NOT NULL AND isArchived = 0"
            TaskScope.CATEGORY -> if (categoryId == null) "isArchived = 0" else "categoryId = ? AND isArchived = 0"
        }
        val args = if (scope == TaskScope.CATEGORY && categoryId != null) arrayOf<Any>(categoryId) else emptyArray()
        return where to args
    }

    private fun orderByClause(order: TaskOrder): String = when (order) {
        TaskOrder.DATE -> "dueDateMillis IS NULL, dueDateMillis ASC, id DESC"
        TaskOrder.NAME -> "title COLLATE NOCASE ASC, id DESC"
        TaskOrder.PRIORITY -> "CASE priority WHEN 'HIGH' THEN 0 WHEN 'MEDIUM' THEN 1 ELSE 2 END, id DESC"
    }

    fun sortedTaskQuery(scope: TaskScope, order: TaskOrder, categoryId: Int? = null): SimpleSQLiteQuery {
        val (where, args) = filterWhereClause(scope, categoryId)
        val ordering = orderByClause(order)
        val projection = """task.*,
            (SELECT COUNT(*) FROM subtask WHERE subtask.taskId = task.id) AS subtask_total,
            (SELECT COUNT(*) FROM subtask WHERE subtask.taskId = task.id AND subtask.isCompleted = 1) AS subtask_done"""
        return SimpleSQLiteQuery("SELECT $projection FROM task WHERE $where ORDER BY $ordering", args)
    }

    fun firstTaskIdQuery(scope: TaskScope, order: TaskOrder, categoryId: Int? = null): SimpleSQLiteQuery {
        val (where, args) = filterWhereClause(scope, categoryId)
        val ordering = orderByClause(order)
        return SimpleSQLiteQuery("SELECT id FROM task WHERE $where ORDER BY $ordering LIMIT 1", args)
    }

    suspend fun getFirstTaskId(scope: TaskScope, order: TaskOrder, categoryId: Int? = null): Int? =
        withContext(Dispatchers.IO) {
            taskDao.getFirstSortedTaskId(firstTaskIdQuery(scope, order, categoryId))
        }

    suspend fun getFirstTaskIdForDay(
        startInclusive: Long,
        endExclusive: Long,
        scope: TaskScope = TaskScope.ALL
    ): Int? = withContext(Dispatchers.IO) {
        val completed = when (scope) {
            TaskScope.PENDING -> false
            TaskScope.COMPLETED -> true
            else -> null
        }
        taskDao.getFirstTaskIdForDay(startInclusive, endExclusive, completed)
    }

    // Paginated data flows for efficient UI rendering
    fun pageAllTasks(): Flow<PagingData<Task>> {
        return Pager(pagingConfig) { taskDao.pagingAllTasks() }.flow
    }
    fun pagePendingTasks(): Flow<PagingData<Task>> {
        return Pager(pagingConfig) { taskDao.pagingPendingTasks() }.flow
    }
    fun pageCompletedTasks(): Flow<PagingData<Task>> {
        return Pager(pagingConfig) { taskDao.pagingCompletedTasks() }.flow
    }
    fun pageSavedTasks(): Flow<PagingData<Task>> {
        return Pager(pagingConfig) { taskDao.pagingSavedTasks() }.flow
    }
    fun pageArchivedTasks(): Flow<PagingData<Task>> {
        return Pager(pagingConfig) { taskDao.pagingArchivedTasks() }.flow
    }

    fun pageRecurringTasks(): Flow<PagingData<Task>> {
        return Pager(pagingConfig) { taskDao.pagingRecurringTasks() }.flow
    }

    fun pageTasksByCategory(categoryId: Int): Flow<PagingData<Task>> {
        return Pager(pagingConfig) { taskDao.pagingTasksByCategory(categoryId) }.flow
    }

    // Recurring tasks management
    fun getRecurringTasks(): Flow<List<Task>> = taskDao.getRecurringTasks()
    fun getRecurringTasksCount(): Flow<Int> = taskDao.getRecurringTasksCount()
    fun getTaskInstances(parentId: Int): Flow<List<Task>> = taskDao.getTaskInstances(parentId)

    // Category management
    fun getAllCategories(): Flow<List<io.github.jwtiyar.simplertask.data.local.entity.Category>> = categoryDao.getAllCategories()
    fun getTasksByCategory(categoryId: Int): Flow<List<Task>> = taskDao.getTasksByCategory(categoryId)
    fun getTasksCountByCategory(categoryId: Int): Flow<Int> = taskDao.getTasksCountByCategory(categoryId)

    suspend fun getCategoryById(id: Int): io.github.jwtiyar.simplertask.data.local.entity.Category? = categoryDao.getCategoryById(id)
    suspend fun insertCategory(category: io.github.jwtiyar.simplertask.data.local.entity.Category): Long = categoryDao.insertCategory(category)
    suspend fun updateCategory(category: io.github.jwtiyar.simplertask.data.local.entity.Category) = categoryDao.updateCategory(category)
    suspend fun deleteCategory(category: io.github.jwtiyar.simplertask.data.local.entity.Category) = withContext(Dispatchers.IO) {
        taskDao.deleteCategoryAndClearTasks(category.id)
    }
    suspend fun initializeDefaultCategories() {
        if (categoryDao.getCategoryCount() == 0) {
            categoryDao.insertCategories(io.github.jwtiyar.simplertask.data.local.entity.Category.DEFAULT_CATEGORIES)
        }
    }

    // Efficient count queries for UI indicators (badges, stats)
    fun getPendingTasksCount(): Flow<Int> = taskDao.getPendingTasksCount()
    fun getCompletedTasksCount(): Flow<Int> = taskDao.getCompletedTasksCount()
    fun getSavedTasksCount(): Flow<Int> = taskDao.getSavedTasksCount()
    fun getArchivedTasksCount(): Flow<Int> = taskDao.getArchivedTasksCount()

    // Search with pagination for large result sets
    fun searchTasksPaged(query: String): Flow<PagingData<Task>> {
        val searchConfig = PagingConfig(
            pageSize = 15,               // Smaller pages for search results
            prefetchDistance = 3,
            enablePlaceholders = false,
            maxSize = 150
        )
        return Pager(searchConfig) { taskDao.searchTaskRowsPaged("%$query%") }.flow
            .map { pagingData -> pagingData.map(TaskListRow::toTask) }
    }

    // Keep one non-paginated method only for backup operations
    suspend fun getAllTasksForBackup(): List<Task> = withContext(Dispatchers.IO) {
        taskDao.getAllTasksForBackup()
    }

    // Special method for BootReceiver - gets pending tasks with due dates for notification rescheduling
    suspend fun getPendingTasksForBootReschedule(): List<Task> = withContext(Dispatchers.IO) {
        taskDao.getPendingTasksForBootReschedule()
    }


    /** Insert a new task. Returns new row id. */
    suspend fun insertTask(task: Task): Long = withContext(Dispatchers.IO) { 
        taskDao.insertTask(task)
    }
    /** Persist full task update. */
    suspend fun updateTask(task: Task) = withContext(Dispatchers.IO) { taskDao.updateTask(task) }
    /** Remove a single task. */
    suspend fun deleteTask(task: Task) = withContext(Dispatchers.IO) { taskDao.deleteTask(task) }
    /** Delete all tasks marked completed (non-archived). */
    suspend fun deleteCompletedTasks() = withContext(Dispatchers.IO) { taskDao.deleteCompletedTasks() }
    /** Reset all tasks and checklist items to pending. Returns what changed so it can be undone. */
    suspend fun resetAllTasksToPending(): io.github.jwtiyar.simplertask.data.local.dao.CompletionSnapshot =
        withContext(Dispatchers.IO) { taskDao.resetAllTasksToPending() }
    /** Re-apply completion flags captured by [resetAllTasksToPending]. */
    suspend fun restoreCompletion(snapshot: io.github.jwtiyar.simplertask.data.local.dao.CompletionSnapshot) =
        withContext(Dispatchers.IO) { taskDao.restoreCompletion(snapshot) }
    /** Toggle completion flag and persist. */
    suspend fun toggleTaskCompletion(task: Task) = withContext(Dispatchers.IO) { taskDao.updateTask(task.copy(isCompleted = !task.isCompleted)) }
    /** Toggle saved flag and persist. */
    suspend fun toggleTaskSaved(task: Task) = withContext(Dispatchers.IO) { taskDao.updateTask(task.copy(isSaved = !task.isSaved)) }
    /** Archive task (also clears saved so it does not appear in saved list). */
    suspend fun archiveTask(task: Task) = withContext(Dispatchers.IO) { taskDao.updateTask(task.copy(isArchived = true, isSaved = false)) }
    /** Unarchive task (does not alter completion state). */
    suspend fun unarchiveTask(task: Task) = withContext(Dispatchers.IO) { taskDao.updateTask(task.copy(isArchived = false)) }
    /** Fetch single task by id or null if missing. */
    suspend fun getTaskById(taskId: Long): Task? = withContext(Dispatchers.IO) { taskDao.getTaskById(taskId) }

    suspend fun completeTask(taskId: Long): TaskDao.Completion? = withContext(Dispatchers.IO) {
        taskDao.completeTask(taskId)
    }

    suspend fun undoCompletion(taskId: Long, nextId: Long?): TaskDao.Undo? = withContext(Dispatchers.IO) {
        taskDao.undoCompletion(taskId, nextId)
    }
    
    /** Get all tasks as a list for backup purposes */
    suspend fun getAllTasksAsList(): List<Task> = withContext(Dispatchers.IO) {
        taskDao.getAllTasks().first()
    }
    
    /** Insert multiple tasks (for import/restore) */
    suspend fun insertTasks(tasks: List<Task>) = withContext(Dispatchers.IO) {
        taskDao.insertTasks(tasks)
    }
    
    /** Clear all tasks (for import with replace) */
    suspend fun clearAllTasks() = withContext(Dispatchers.IO) {
        taskDao.clearAllTasks()
    }

    /** Create next occurrence of a recurring task. Returns new task ID or null. */
    suspend fun createNextRecurringTask(completedTask: Task): Long? = withContext(Dispatchers.IO) {
        if (!completedTask.isRecurring()) return@withContext null

        val nextDueDate: Long? = completedTask.getNextDueDate()
        if (nextDueDate != null) {
            val nextTask = completedTask.copy(
                id = 0, // Let database assign new ID
                isCompleted = false,
                dueDateMillis = nextDueDate,
                notificationId = null, // Will be assigned when notification is scheduled
                parentTaskId = completedTask.parentTaskId ?: completedTask.id // Link to original task
            )
            return@withContext insertTask(nextTask)
        }
        null
    }
}
