package io.github.jwtiyar.simplertask.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.local.entity.Priority
import io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType
import io.github.jwtiyar.simplertask.data.local.entity.isRecurring
import io.github.jwtiyar.simplertask.data.repository.TaskRepository
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import io.github.jwtiyar.simplertask.utils.DayProgress
import io.github.jwtiyar.simplertask.utils.DaySummary
import io.github.jwtiyar.simplertask.utils.TaskDateUtils
import io.github.jwtiyar.simplertask.ui.UiEvent
import io.github.jwtiyar.simplertask.widget.TaskWidgetProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject

/**
 * ViewModel managing task UI state & operations.
 *
 * Exposes immutable [StateFlow]s for:
 * - [uiState]: holistic screen state (loading, errors, filters, sorting, query)
 * - [pagedTasks]: paginated tasks respecting current filter & sort
 * - [pagedSearchResults]: paginated filtered tasks for active search queries
 *
 * All write operations are launched in [viewModelScope]. Repository handles dispatcher switching.
 */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class TaskViewModel @Inject constructor(
    private val repository: TaskRepository,
    private val application: Application,
    private val taskLifecycle: io.github.jwtiyar.simplertask.task.TaskLifecycle
) : ViewModel() {

    // Single source of truth for UI state
    data class TaskUiState(
        val isLoading: Boolean = false,
        val currentFilter: TaskFilter = TaskFilter.PENDING,
        val searchQuery: String = "",
        val sortBy: SortBy = SortBy.DATE
    )

    enum class TaskFilter {
        PENDING, COMPLETED, SAVED, ARCHIVED, RECURRING, CATEGORY, ALL
    }

    enum class SortBy {
        DATE, NAME, PRIORITY
    }

    // Single state flow for all UI state
    private val _uiState = MutableStateFlow(TaskUiState())
    val uiState: StateFlow<TaskUiState> = _uiState.asStateFlow()

    // Efficient count flows for UI indicators (tab badges, stats)
    val pendingCount: StateFlow<Int> = repository.getPendingTasksCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val completedCount: StateFlow<Int> = repository.getCompletedTasksCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val savedCount: StateFlow<Int> = repository.getSavedTasksCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val archivedCount: StateFlow<Int> = repository.getArchivedTasksCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val recurringCount: StateFlow<Int> = repository.getRecurringTasksCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    // Category state
    private val _selectedCategoryId = MutableStateFlow<Int?>(null)
    val selectedCategoryId: StateFlow<Int?> = _selectedCategoryId.asStateFlow()

    // Category data
    val categories: StateFlow<List<io.github.jwtiyar.simplertask.data.local.entity.Category>> = repository.getAllCategories()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    data class DashboardState(
        val today: LocalDate = LocalDate.now(),
        val todaySummary: DaySummary = DaySummary(),
        val overdueCount: Int = 0,
        val weekDays: List<io.github.jwtiyar.simplertask.utils.WeekDayState> = emptyList(),
        val selectedDay: LocalDate? = null
    )

    // Local day browsing selected from the Today dashboard or the calendar.
    private val _selectedDay = MutableStateFlow<LocalDate?>(null)
    val selectedDay: StateFlow<LocalDate?> = _selectedDay.asStateFlow()

    private data class DayAnchor(
        val date: LocalDate = LocalDate.now(),
        val zone: ZoneId = ZoneId.systemDefault()
    )

    private val dayAnchorFlow = MutableStateFlow(DayAnchor())

    /** Daily progress, overdue count and the scrollable date strip for the Today dashboard. */
    val dashboardState: StateFlow<DashboardState> = combine(dayAnchorFlow, _selectedDay) { anchor, selected ->
        anchor to selected
    }.flatMapLatest { (anchor, selected) ->
        val day = TaskDateUtils.dayBounds(anchor.date, anchor.zone)
        val stripCenter = if (
            selected != null &&
            (selected.isBefore(anchor.date.minusDays(TaskDateUtils.STRIP_DAYS_BEFORE)) ||
                selected.isAfter(anchor.date.plusDays(TaskDateUtils.STRIP_DAYS_AFTER)))
        ) {
            selected
        } else {
            anchor.date
        }
        val stripDays = TaskDateUtils.dateStripDays(stripCenter)
        val stripBounds = TaskDateUtils.dateStripBounds(stripCenter, zone = anchor.zone)
        combine(
            repository.observeDayCounts(day.startInclusive, day.endExclusive),
            repository.observeOverdueCount(day.startInclusive),
            repository.observeTasksBetween(stripBounds.startInclusive, stripBounds.endExclusive)
        ) { counts, overdue, stripTasks ->
            val summaries = DayProgress.summariesByDate(stripTasks, anchor.zone)
            DashboardState(
                today = anchor.date,
                todaySummary = DaySummary(counts.total, counts.completed),
                overdueCount = overdue,
                weekDays = DayProgress.weekState(stripDays, summaries, anchor.date, selected),
                selectedDay = selected
            )
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        DashboardState(today = LocalDate.now(), weekDays = emptyList())
    )

    /** Selects a local day for browsing, or null to return to the regular task list. */
    fun selectDay(date: LocalDate?) {
        _selectedDay.value = date
    }

    /** Aligns the active day filter after creating a task so the new task is visible immediately. */
    fun alignSelectedDayAfterCreate(task: Task, zone: ZoneId = dayAnchorFlow.value.zone) {
        val currentDay = _selectedDay.value ?: return
        val taskDay = task.dueDateMillis?.let { DayProgress.dateOf(it, zone) }
        if (taskDay != currentDay) {
            _selectedDay.value = taskDay
        }
    }

    /** Re-anchors the dashboard when the local date or timezone changes. */
    fun refreshToday(
        date: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault()
    ) {
        dayAnchorFlow.value = DayAnchor(date, zone)
    }

    fun getPagedTasksForDay(
        day: LocalDate,
        filter: TaskFilter = TaskFilter.ALL
    ): Flow<androidx.paging.PagingData<Task>> {
        val scope = TaskRepository.TaskScope.valueOf(filter.name)
        return dayAnchorFlow
            .map { it.zone }
            .distinctUntilChanged()
            .flatMapLatest { zone ->
                val bounds = TaskDateUtils.dayBounds(day, zone)
                repository.pageTasksForDay(bounds.startInclusive, bounds.endExclusive, scope)
            }
    }

    suspend fun isTaskFirstInList(
        taskId: Int,
        filter: TaskFilter,
        sortBy: SortBy,
        browsingDay: LocalDate?
    ): Boolean {
        if (taskId <= 0) return false
        val scope = TaskRepository.TaskScope.valueOf(filter.name)
        val firstId = if (browsingDay != null) {
            val bounds = TaskDateUtils.dayBounds(browsingDay, dayAnchorFlow.value.zone)
            repository.getFirstTaskIdForDay(bounds.startInclusive, bounds.endExclusive, scope)
        } else {
            val order = TaskRepository.TaskOrder.valueOf(sortBy.name)
            repository.getFirstTaskId(scope, order, _selectedCategoryId.value)
        }
        return firstId == taskId
    }

    /** Per-day task counts for all 42 cells in the calendar month grid, including adjacent-month padding days. */
    fun observeMonthSummaries(
        month: YearMonth,
        locale: Locale = Locale.getDefault()
    ): Flow<Map<LocalDate, DaySummary>> = dayAnchorFlow
        .map { it.zone }
        .distinctUntilChanged()
        .flatMapLatest { zone ->
            val bounds = TaskDateUtils.monthGridBounds(month, locale, zone)
            repository.observeTasksBetween(bounds.startInclusive, bounds.endExclusive)
                .map { DayProgress.summariesByDate(it, zone) }
        }

    suspend fun getCategoriesForEditor() = repository.getAllCategories().first()

    suspend fun getTaskForEditor(id: Int): Task? = repository.getTaskById(id.toLong())

    suspend fun getSubtasksForEditor(taskId: Int): List<Subtask> = repository.getSubtasksForTask(taskId)

    // Paginated data flow - observes the global filter from uiState
    val pagedTasks: Flow<androidx.paging.PagingData<Task>> = combine(
        _uiState.map { it.currentFilter }.distinctUntilChanged(),
        _selectedCategoryId
    ) { filter, categoryId ->
        filter to categoryId
    }.flatMapLatest { (filter, categoryId) ->
        getPagedTasks(filter)
    }

    /**
     * Get paginated data flow for a specific filter.
     * This allows multiple UI components to observe different filtered lists at once.
     */
    fun getPagedTasks(filter: TaskFilter): Flow<androidx.paging.PagingData<Task>> {
        return combine(_selectedCategoryId, _uiState.map { it.sortBy }.distinctUntilChanged()) { categoryId, sort ->
            categoryId to sort
        }.flatMapLatest { (categoryId, sort) ->
            repository.pageTasks(
                TaskRepository.TaskScope.valueOf(filter.name),
                TaskRepository.TaskOrder.valueOf(sort.name),
                categoryId
            )
        }
    }

    // Search results with pagination for large datasets
    val pagedSearchResults: Flow<androidx.paging.PagingData<Task>> = _uiState
        .map { it.searchQuery }
        .distinctUntilChanged()
        .debounce(300)
        .flatMapLatest { query ->
            if (query.isBlank()) emptyFlow()
            else repository.searchTasksPaged(query)
        }

    // Events flow for UI notifications
    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    /**
     * Notify home screen widgets to refresh their data after task mutations
     */
    private fun refreshWidgets() {
        TaskWidgetProvider.updateAllWidgets(application)
    }

    // Public helpers to emit events from UI layer safely
    fun postToast(message: String) {
        viewModelScope.launch { _events.emit(UiEvent.ShowToast(message)) }
    }

    fun postSnackbar(message: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        viewModelScope.launch { _events.emit(UiEvent.ShowSnackbar(message, actionLabel, action)) }
    }

    private fun postTaskCreated(taskId: Int) {
        if (taskId > 0) {
            viewModelScope.launch { _events.emit(UiEvent.TaskCreated(taskId)) }
        }
    }

    /**
     * Load tasks based on current filter
     */
    fun loadTasks(filter: TaskFilter) {
        _uiState.update { it.copy(isLoading = true, currentFilter = filter) }
    }

    /**
     * Add a new task
     */
    fun addTask(
        title: String,
        description: String,
        priority: Priority = Priority.MEDIUM,
        dueDateMillis: Long? = null,
        categoryId: Int? = null,
        onTaskInserted: ((Task) -> Unit)? = null
    ) {
        launchWithError(
            onError = { postSnackbar(errorText(R.string.error_add_task_detail, it)) }
        ) {
            val task = Task(title = title, description = description, priority = priority, dueDateMillis = dueDateMillis, categoryId = categoryId)
            val insertedTask = taskLifecycle.create(task)

            postTaskCreated(insertedTask.id)
            onTaskInserted?.invoke(insertedTask)
            postToast(application.getString(R.string.task_added_toast))
        }
    }

    /**
     * Re-insert a task (used for Undo)
     */
    fun insertTask(task: Task) {
        launchWithError(
            onError = { postSnackbar(errorText(R.string.error_restore_task_detail, it)) }
        ) {
            taskLifecycle.restore(task)
        }
    }

    /**
     * Add a new recurring task
     */
    fun addRecurringTask(
        title: String,
        description: String,
        priority: Priority = Priority.MEDIUM,
        dueDateMillis: Long? = null,
        recurrenceType: RecurrenceType,
        recurrenceInterval: Int = 1,
        recurrenceEndDate: Long? = null,
        categoryId: Int? = null,
        onTaskInserted: ((Task) -> Unit)? = null
    ) {
        launchWithError(
            onError = { postSnackbar(errorText(R.string.error_add_task_detail, it)) }
        ) {
            val task = Task(
                title = title,
                description = description,
                priority = priority,
                dueDateMillis = dueDateMillis,
                recurrenceType = recurrenceType,
                recurrenceInterval = recurrenceInterval,
                recurrenceEndDate = recurrenceEndDate,
                categoryId = categoryId
            )
            val insertedTask = taskLifecycle.create(task)

            postTaskCreated(insertedTask.id)
            onTaskInserted?.invoke(insertedTask)
            postToast(application.getString(R.string.recurring_task_added_toast))
        }
    }

    suspend fun createTask(task: Task): Boolean = try {
        val inserted = taskLifecycle.create(task)
        postTaskCreated(inserted.id)
        val msgRes = if (task.isRecurring()) R.string.recurring_task_added_toast else R.string.task_added_toast
        postToast(application.getString(msgRes))
        true
    } catch (e: Exception) {
        postSnackbar(errorText(R.string.error_add_task_detail, e))
        false
    }

    suspend fun saveTask(task: Task): Boolean = try {
        taskLifecycle.update(task)
        true
    } catch (e: Exception) {
        postSnackbar(errorText(R.string.error_update_task_detail, e))
        false
    }

    /** Creates a task together with its checklist and reports success. */
    suspend fun createTaskWithSubtasks(task: Task, subtasks: List<Subtask>): Boolean = try {
        val inserted = taskLifecycle.createWithSubtasks(task, subtasks)
        postTaskCreated(inserted.id)
        val msgRes = if (task.isRecurring()) R.string.recurring_task_added_toast else R.string.task_added_toast
        postToast(application.getString(msgRes))
        true
    } catch (e: Exception) {
        postSnackbar(errorText(R.string.error_add_task_detail, e))
        false
    }

    /** Saves a task and replaces its checklist atomically. */
    suspend fun saveTaskWithSubtasks(task: Task, subtasks: List<Subtask>): Boolean = try {
        taskLifecycle.saveWithSubtasks(task, subtasks)
    } catch (e: Exception) {
        postSnackbar(errorText(R.string.error_update_task_detail, e))
        false
    }
    
    /**
     * Update an existing task
     */
    fun updateTask(task: Task) {
        launchWithError({ postSnackbar(errorText(R.string.error_update_task_detail, it)) }) {
            taskLifecycle.update(task)
        }
    }

    /**
     * Set task completion status explicitly
     */
    fun setTaskCompletion(task: Task, isCompleted: Boolean) {
        launchWithError({ postSnackbar(errorText(R.string.error_update_task_detail, it)) }) {
            if (isCompleted) taskLifecycle.update(task.copy(isCompleted = true))
            else taskLifecycle.reopen(task.id.toLong())
        }
    }

    fun undoCompletion(task: Task, nextTaskId: Long?) {
        launchWithError({ postSnackbar(errorText(R.string.error_undo_completion_detail, it)) }) {
            taskLifecycle.undoCompletion(task.id.toLong(), nextTaskId)
        }
    }

    /**
     * Toggle task completion status. Returns ID of next occurrence if created.
     */
    suspend fun toggleTaskCompletion(task: Task): Long? {
        return try {
            if (task.isCompleted) {
                taskLifecycle.reopen(task.id.toLong())
                null
            } else {
                val nextTaskId = taskLifecycle.complete(task.id.toLong())
                if (nextTaskId != null) postToast(application.getString(R.string.next_occurrence_created))
                nextTaskId
            }
        } catch (e: Exception) {
            postSnackbar(errorText(R.string.error_update_task_detail, e))
            null
        }
    }

    /**
     * Delete a task by ID
     */
    fun deleteTaskById(id: Long) {
        launchWithError({ postSnackbar(errorText(R.string.error_delete_task_detail, it)) }) {
            taskLifecycle.delete(id)
        }
    }

    /**
     * Toggle task saved status
     */
    fun toggleTaskSaved(task: Task) {
        launchWithError({ postSnackbar(errorText(R.string.error_save_task_detail, it)) }) {
            repository.toggleTaskSaved(task)
            refreshWidgets()
        }
    }

    /**
     * Archive or unarchive a task
     */
    fun toggleTaskArchived(task: Task) {
        launchWithError({ postSnackbar(errorText(R.string.error_archive_task_detail, it)) }) {
            taskLifecycle.update(task.copy(isArchived = !task.isArchived, isSaved = if (task.isArchived) task.isSaved else false))
        }
    }

    /**
     * Delete a task
     */
    fun deleteTask(task: Task) {
        launchWithError({ postSnackbar(errorText(R.string.error_delete_task_detail, it)) }) {
            taskLifecycle.delete(task.id.toLong())
        }
    }

    suspend fun deleteTaskForUndo(task: Task): io.github.jwtiyar.simplertask.task.TaskLifecycle.DeletedTask? = try {
        taskLifecycle.delete(task.id.toLong())
    } catch (e: Exception) {
        postSnackbar(errorText(R.string.error_delete_task_detail, e))
        null
    }

    fun restoreDeletedTask(deleted: io.github.jwtiyar.simplertask.task.TaskLifecycle.DeletedTask) {
        launchWithError({ postSnackbar(errorText(R.string.error_restore_task_detail, it)) }) {
            taskLifecycle.restore(deleted)
        }
    }

    /**
     * Clear all completed tasks
     */
    fun clearCompletedTasks() {
        launchWithError({ postSnackbar(errorText(R.string.error_clear_completed_detail, it)) }) {
            taskLifecycle.clearCompleted()
            postToast(application.getString(R.string.completed_tasks_cleared))
        }
    }

    /**
     * Reset all tasks to pending
     */
    fun resetAllTasks() {
        launchWithError({ postSnackbar(errorText(R.string.error_reset_tasks_detail, it)) }) {
            val snapshot = taskLifecycle.resetCompleted()
            postSnackbar(
                message = application.getString(R.string.all_tasks_marked_pending),
                actionLabel = application.getString(R.string.undo),
                action = {
                    viewModelScope.launch {
                        try {
                            taskLifecycle.undoResetCompleted(snapshot)
                        } catch (e: Exception) {
                            postSnackbar(errorText(R.string.error_reset_tasks_detail, e))
                        }
                    }
                }
            )
        }
    }
    
    /**
     * Search tasks
     */
    fun searchTasks(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    /**
     * Update sort order
     */
    fun updateSortBy(sortBy: SortBy) {
        _uiState.update { it.copy(sortBy = sortBy) }
    }

    // Category management methods
    fun selectCategory(categoryId: Int?) {
        _selectedCategoryId.value = categoryId
    }

    suspend fun createCategory(name: String, color: Int): Long {
        val category = io.github.jwtiyar.simplertask.data.local.entity.Category(name = name, color = color)
        val id = repository.insertCategory(category)
        postToast(application.getString(R.string.category_added))
        return id
    }

    suspend fun updateCategory(category: io.github.jwtiyar.simplertask.data.local.entity.Category) {
        repository.updateCategory(category)
    }

    suspend fun deleteCategory(category: io.github.jwtiyar.simplertask.data.local.entity.Category) {
        repository.deleteCategory(category)
        postToast(application.getString(R.string.category_deleted))
    }

    private fun errorText(resId: Int, error: Throwable): String =
        application.getString(resId, error.message ?: application.getString(R.string.unknown))

    fun getCategoryById(id: Int): io.github.jwtiyar.simplertask.data.local.entity.Category? {
        return categories.value.find { it.id == id }
    }

    /**
     * Export all tasks for backup
     */
    suspend fun getAllTasksForBackup(): List<Task> {
        return repository.getAllTasksForBackup()
    }

    suspend fun getBackupData() = taskLifecycle.backupData()
    
    /**
     * Import tasks from backup with specified mode
     */
    suspend fun importTasksFromBackup(
        data: io.github.jwtiyar.simplertask.data.backup.BackupManager.BackupData,
        replaceExisting: Boolean = false
    ) {
        val importedCount = taskLifecycle.importBackup(data, replaceExisting)
        postToast(application.getString(R.string.task_imported_count, importedCount))
    }
}
