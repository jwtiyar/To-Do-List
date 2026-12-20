package io.github.jwtiyar.simplertask.ui.fragments

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.CombinedLoadStates
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.insertSeparators
import androidx.paging.map
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.AndroidEntryPoint
import io.github.jwtiyar.simplertask.MainActivity
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.model.TaskAction
import io.github.jwtiyar.simplertask.databinding.FragmentTaskListBinding
import io.github.jwtiyar.simplertask.ui.UiEvent
import io.github.jwtiyar.simplertask.ui.adapters.TaskListItem
import io.github.jwtiyar.simplertask.ui.adapters.TaskPagingAdapter
import io.github.jwtiyar.simplertask.ui.adapters.TaskSwipeCallback
import io.github.jwtiyar.simplertask.ui.dialogs.TaskDialogManager
import io.github.jwtiyar.simplertask.utils.setupVertical
import io.github.jwtiyar.simplertask.viewmodel.TaskViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * Fragment displaying a list of tasks based on the filter type passed as argument.
 * Used by ViewPager2 to enable swipe navigation between Pending and Completed tabs.
 */
@AndroidEntryPoint
class TaskListFragment : Fragment() {

    private var _binding: FragmentTaskListBinding? = null
    private val binding get() = _binding!!

    private val taskViewModel: TaskViewModel by activityViewModels()
    private lateinit var taskAdapter: TaskPagingAdapter
    private var swipeCallback: TaskSwipeCallback? = null
    private var itemTouchHelper: ItemTouchHelper? = null
    private var latestRefreshState: LoadState = LoadState.Loading
    private var adapterDataObserver: RecyclerView.AdapterDataObserver? = null
    private var pendingScrollToCreatedTaskId: Int? = null
    private var pendingScrollJob: Job? = null
    private var scrollListener: RecyclerView.OnScrollListener? = null

    @Inject
    lateinit var dialogManager: TaskDialogManager

    private var filterType: TaskViewModel.TaskFilter = TaskViewModel.TaskFilter.PENDING

    private enum class DateBucket(val titleRes: Int) {
        OVERDUE(R.string.section_overdue),
        TODAY(R.string.section_today),
        TOMORROW(R.string.section_tomorrow),
        UPCOMING(R.string.section_upcoming),
        ANYTIME(R.string.section_anytime)
    }

    companion object {
        private const val ARG_FILTER_TYPE = "filter_type"

        fun newInstance(filter: TaskViewModel.TaskFilter): TaskListFragment {
            return TaskListFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_FILTER_TYPE, filter.name)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.getString(ARG_FILTER_TYPE)?.let { filterName ->
            filterType = TaskViewModel.TaskFilter.valueOf(filterName)
        }
        dialogManager.attach(requireActivity())
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTaskListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val baseRecyclerBottom = binding.recyclerView.paddingBottom
        val baseEmptyBottom = binding.emptyStateView.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.recyclerView.updatePadding(bottom = baseRecyclerBottom + systemBars.bottom)
            binding.emptyStateView.updatePadding(bottom = baseEmptyBottom + systemBars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(view)
        setupRecyclerView()
        observeViewModel()
    }

    private fun setupRecyclerView() {
        taskAdapter = TaskPagingAdapter(
            onTaskClick = { task ->
                handleToggleCompletion(task)
            },
            onEditClick = { task ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val categories = taskViewModel.getCategoriesForEditor()
                    val subtasks = taskViewModel.getSubtasksForEditor(task.id)
                    dialogManager.showEditTaskDialog(task, categories, subtasks) { updatedTask, updatedSubtasks ->
                        val saved = taskViewModel.saveTaskWithSubtasks(updatedTask, updatedSubtasks)
                        if (saved && updatedTask.dueDateMillis != null) {
                            (activity as? MainActivity)?.requestReminderPermissions()
                        }
                        saved
                    }
                }
            },
            onTaskAction = { task, action ->
                if (action == TaskAction.DELETE) {
                    deleteTaskWithUndo(task)
                } else {
                    val updated = when (action) {
                        TaskAction.SAVE -> task.copy(isSaved = true)
                        TaskAction.UNSAVE -> task.copy(isSaved = false)
                        TaskAction.ARCHIVE -> task.copy(isArchived = true, isSaved = false)
                        TaskAction.UNARCHIVE -> task.copy(isArchived = false)
                        TaskAction.DELETE -> task
                    }
                    taskViewModel.updateTask(updated)
                    val msgRes = when (action) {
                        TaskAction.SAVE -> R.string.task_saved
                        TaskAction.UNSAVE -> R.string.task_unsaved
                        TaskAction.ARCHIVE -> R.string.task_archived
                        TaskAction.UNARCHIVE -> R.string.task_unarchived
                        TaskAction.DELETE -> R.string.task_deleted
                    }
                    taskViewModel.postToast(getString(msgRes))
                }
            },
            categories = { taskViewModel.categories.value }
        )

        binding.recyclerView.setupVertical(taskAdapter)
        val observer = object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() {
                syncEmptyVisibility()
                maybeScrollToCreatedTask()
            }

            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                syncEmptyVisibility()
                if (positionStart <= 1 && itemCount > 0) {
                    maybeScrollToCreatedTask()
                }
            }

            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
                syncEmptyVisibility()
            }
        }
        taskAdapter.registerAdapterDataObserver(observer)
        adapterDataObserver = observer
        val listener = object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    cancelPendingCreatedScroll()
                }
            }
        }
        binding.recyclerView.addOnScrollListener(listener)
        scrollListener = listener
        setupSwipeActions()
    }

    private fun effectiveFilterFor(globalFilter: TaskViewModel.TaskFilter): TaskViewModel.TaskFilter {
        return when (globalFilter) {
            TaskViewModel.TaskFilter.SAVED,
            TaskViewModel.TaskFilter.ARCHIVED,
            TaskViewModel.TaskFilter.RECURRING,
            TaskViewModel.TaskFilter.CATEGORY,
            TaskViewModel.TaskFilter.ALL -> globalFilter
            else -> filterType
        }
    }

    private fun browsingDayFor(
        globalFilter: TaskViewModel.TaskFilter,
        selectedDay: LocalDate?
    ): LocalDate? = if (
        globalFilter == TaskViewModel.TaskFilter.PENDING ||
        globalFilter == TaskViewModel.TaskFilter.COMPLETED ||
        globalFilter == TaskViewModel.TaskFilter.ALL
    ) selectedDay else null

    private fun dateBucketFor(dueDateMillis: Long?, today: LocalDate, nowMillis: Long): DateBucket {
        if (dueDateMillis == null) return DateBucket.ANYTIME
        if (dueDateMillis < nowMillis) return DateBucket.OVERDUE
        val dueDate = Instant.ofEpochMilli(dueDateMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        return when {
            dueDate.isBefore(today) -> DateBucket.OVERDUE
            dueDate.isEqual(today) -> DateBucket.TODAY
            dueDate.isEqual(today.plusDays(1)) -> DateBucket.TOMORROW
            else -> DateBucket.UPCOMING
        }
    }

    private fun buildListItems(
        pagingData: PagingData<Task>,
        effectiveFilter: TaskViewModel.TaskFilter,
        sortBy: TaskViewModel.SortBy
    ): PagingData<TaskListItem> {
        val entries: PagingData<TaskListItem> = pagingData.map { TaskListItem.Entry(it) }
        if (effectiveFilter != TaskViewModel.TaskFilter.PENDING || sortBy != TaskViewModel.SortBy.DATE) {
            return entries
        }
        val today = LocalDate.now()
        val nowMillis = System.currentTimeMillis()
        return entries.insertSeparators { before: TaskListItem?, after: TaskListItem? ->
            val afterEntry = after as? TaskListItem.Entry ?: return@insertSeparators null
            val beforeEntry = before as? TaskListItem.Entry
            val afterBucket = dateBucketFor(afterEntry.task.dueDateMillis, today, nowMillis)
            val beforeBucket = beforeEntry?.let { dateBucketFor(it.task.dueDateMillis, today, nowMillis) }
            if (beforeBucket != afterBucket) {
                TaskListItem.Header(
                    id = "header_${afterBucket.name}",
                    titleRes = afterBucket.titleRes,
                    isOverdue = afterBucket == DateBucket.OVERDUE
                )
            } else {
                null
            }
        }
    }

    private fun updateEmptyState(effectiveFilter: TaskViewModel.TaskFilter) {
        val spec = when (effectiveFilter) {
            TaskViewModel.TaskFilter.COMPLETED -> EmptyStateSpec(
                R.drawable.ic_check_circle_outline_24dp,
                R.string.empty_completed_title,
                R.string.empty_completed_subtitle,
                false
            )
            TaskViewModel.TaskFilter.SAVED -> EmptyStateSpec(
                R.drawable.ic_star_border_24dp,
                R.string.empty_starred_title,
                R.string.empty_starred_subtitle,
                false
            )
            TaskViewModel.TaskFilter.ARCHIVED -> EmptyStateSpec(
                R.drawable.ic_menu_archive,
                R.string.empty_archive_title,
                R.string.empty_archive_subtitle,
                false
            )
            TaskViewModel.TaskFilter.RECURRING -> EmptyStateSpec(
                R.drawable.ic_repeat_24dp,
                R.string.empty_recurring_title,
                R.string.empty_recurring_subtitle,
                false
            )
            TaskViewModel.TaskFilter.CATEGORY -> EmptyStateSpec(
                R.drawable.ic_label_24dp,
                R.string.empty_category_title,
                R.string.empty_category_subtitle,
                false
            )
            TaskViewModel.TaskFilter.PENDING,
            TaskViewModel.TaskFilter.ALL -> EmptyStateSpec(
                R.drawable.ic_empty_state_illustration,
                R.string.empty_tasks_title,
                R.string.empty_tasks_subtitle,
                true
            )
        }
        applyEmptyState(spec)
    }

    private fun updateEmptyStateForDay(day: LocalDate) {
        applyEmptyState(
            EmptyStateSpec(
                R.drawable.ic_calendar_today_24dp,
                R.string.empty_day_title,
                R.string.empty_day_subtitle,
                false
            )
        )
    }

    private fun applyEmptyState(spec: EmptyStateSpec) {
        val currentBinding = _binding ?: return
        val (iconRes, titleRes, subtitleRes, useIllustrationSize) = spec
        currentBinding.emptyTitle.setText(titleRes)
        currentBinding.emptySubtitle.setText(subtitleRes)
        currentBinding.emptyIllustration.setImageResource(iconRes)

        val density = resources.displayMetrics.density
        val sizePx = ((if (useIllustrationSize) 120 else 72) * density).toInt()
        val lp = currentBinding.emptyIllustration.layoutParams
        if (lp.width != sizePx || lp.height != sizePx) {
            lp.width = sizePx
            lp.height = sizePx
            currentBinding.emptyIllustration.layoutParams = lp
        }
        if (useIllustrationSize) {
            currentBinding.emptyIllustration.imageTintList = null
            currentBinding.emptyIllustration.alpha = 0.85f
        } else {
            val tintColor = MaterialColors.getColor(
                currentBinding.emptyIllustration,
                com.google.android.material.R.attr.colorPrimary
            )
            currentBinding.emptyIllustration.imageTintList = ColorStateList.valueOf(tintColor)
            currentBinding.emptyIllustration.alpha = 0.6f
        }
    }

    private data class EmptyStateSpec(
        val iconRes: Int,
        val titleRes: Int,
        val subtitleRes: Int,
        val useIllustrationSize: Boolean
    )

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        taskViewModel.uiState.map { it.currentFilter to it.sortBy }.distinctUntilChanged(),
                        taskViewModel.selectedDay
                    ) { filterSort, day -> Triple(filterSort.first, filterSort.second, day) }
                        .distinctUntilChanged()
                        .collectLatest { (globalFilter, sortBy, selectedDay) ->
                            val effectiveFilter = effectiveFilterFor(globalFilter)
                            val browsingDay = browsingDayFor(globalFilter, selectedDay)

                            itemTouchHelper?.attachToRecyclerView(null)
                            itemTouchHelper?.attachToRecyclerView(binding.recyclerView)

                            if (browsingDay != null) {
                                updateEmptyStateForDay(browsingDay)
                                taskViewModel.getPagedTasksForDay(browsingDay, effectiveFilter).collectLatest { pagingData ->
                                    taskAdapter.submitData(pagingData.map { TaskListItem.Entry(it) })
                                }
                            } else {
                                updateEmptyState(effectiveFilter)
                                taskViewModel.getPagedTasks(effectiveFilter).collectLatest { pagingData ->
                                    taskAdapter.submitData(buildListItems(pagingData, effectiveFilter, sortBy))
                                }
                            }
                        }
                }

                launch {
                    taskViewModel.categories.collectLatest {
                        if (taskAdapter.itemCount > 0) {
                            taskAdapter.notifyDataSetChanged()
                        }
                    }
                }

                launch {
                    taskAdapter.loadStateFlow.collectLatest { loadStates: CombinedLoadStates ->
                        latestRefreshState = loadStates.refresh
                        syncEmptyVisibility()

                        val errorState = loadStates.refresh as? LoadState.Error
                            ?: loadStates.append as? LoadState.Error
                            ?: loadStates.prepend as? LoadState.Error
                        errorState?.let {
                            taskViewModel.postSnackbar(it.error.message ?: getString(R.string.error_generic))
                        }
                    }
                }

                launch {
                    taskViewModel.uiState
                        .map { it.currentFilter to it.sortBy }
                        .distinctUntilChanged()
                        .drop(1)
                        .collect { cancelPendingCreatedScroll() }
                }

                launch {
                    taskAdapter.onPagesUpdatedFlow.collect {
                        syncEmptyVisibility()
                        maybeScrollToCreatedTask()
                        val targetId = pendingScrollToCreatedTaskId
                        if (targetId != null && taskAdapter.snapshot().items.any { (it as? TaskListItem.Entry)?.task?.id == targetId }) {
                            pendingScrollToCreatedTaskId = null
                        }
                    }
                }

                launch {
                    taskViewModel.events.collect { event ->
                        when (event) {
                            is UiEvent.RefreshList -> taskAdapter.refresh()
                            is UiEvent.TaskCreated -> {
                                cancelPendingCreatedScroll()
                                // Dispatch on Main (non-immediate) so MainUiDelegate's synchronous post-save tab switch
                                // and alignSelectedDayAfterCreate finish before reading the settled filter/day state.
                                pendingScrollJob = launch(Dispatchers.Main) {
                                    handleTaskCreated(event.taskId)
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun handleToggleCompletion(task: Task) {
        viewLifecycleOwner.lifecycleScope.launch {
            val wasCompleted = task.isCompleted
            val nextTaskId = taskViewModel.toggleTaskCompletion(task)
            val message = if (!wasCompleted) {
                getString(R.string.task_completed, task.title)
            } else {
                getString(R.string.task_pending, task.title)
            }

            taskViewModel.postSnackbar(
                message = message,
                actionLabel = getString(R.string.undo),
                action = {
                    if (wasCompleted) taskViewModel.setTaskCompletion(task, true)
                    else taskViewModel.undoCompletion(task, nextTaskId)
                }
            )
        }
    }

    private fun setupSwipeActions() {
        val callback = TaskSwipeCallback(
            context = requireContext(),
            filterProvider = {
                effectiveFilterFor(taskViewModel.uiState.value.currentFilter)
            },
            onSwipeComplete = { task, _ ->
                handleToggleCompletion(task)
            },
            onSwipeDelete = { task, position ->
                deleteTaskWithUndo(task, position)
            }
        )
        this.swipeCallback = callback
        val helper = ItemTouchHelper(callback)
        this.itemTouchHelper = helper
        helper.attachToRecyclerView(binding.recyclerView)
    }

    private fun deleteTaskWithUndo(task: Task, position: Int? = null) {
        viewLifecycleOwner.lifecycleScope.launch {
            val deleted = taskViewModel.deleteTaskForUndo(task)
            if (deleted != null) {
                taskViewModel.postSnackbar(
                    message = getString(R.string.task_deleted, deleted.task.title),
                    actionLabel = getString(R.string.undo),
                    action = { taskViewModel.restoreDeletedTask(deleted) }
                )
            } else {
                position?.let(taskAdapter::notifyItemChanged)
            }
        }
    }

    private suspend fun handleTaskCreated(taskId: Int) {
        val state = taskViewModel.uiState.value
        val effectiveFilter = effectiveFilterFor(state.currentFilter)
        if (effectiveFilter == TaskViewModel.TaskFilter.COMPLETED ||
            effectiveFilter == TaskViewModel.TaskFilter.ARCHIVED
        ) {
            return
        }
        val selectedDay = taskViewModel.selectedDay.value
        val browsingDay = browsingDayFor(state.currentFilter, selectedDay)
        val isFirst = taskViewModel.isTaskFirstInList(taskId, effectiveFilter, state.sortBy, browsingDay)
        if (!isFirst) return
        val latestState = taskViewModel.uiState.value
        if (latestState.currentFilter != state.currentFilter ||
            latestState.sortBy != state.sortBy ||
            taskViewModel.selectedDay.value != selectedDay
        ) {
            return
        }
        pendingScrollToCreatedTaskId = taskId
        if (!maybeScrollToCreatedTask()) {
            _binding?.recyclerView?.scrollToPosition(0)
        }
    }

    private fun cancelPendingCreatedScroll() {
        pendingScrollJob?.cancel()
        pendingScrollJob = null
        pendingScrollToCreatedTaskId = null
    }

    private fun maybeScrollToCreatedTask(): Boolean {
        val targetId = pendingScrollToCreatedTaskId ?: return false
        val recyclerView = _binding?.recyclerView ?: return false
        val itemCount = taskAdapter.itemCount
        if (itemCount == 0) return false
        val first = taskAdapter.peek(0)
        val second = if (itemCount > 1) taskAdapter.peek(1) else null
        val createdAtTop =
            (first as? TaskListItem.Entry)?.task?.id == targetId ||
                (first is TaskListItem.Header && (second as? TaskListItem.Entry)?.task?.id == targetId)
        if (createdAtTop) {
            pendingScrollToCreatedTaskId = null
            recyclerView.scrollToPosition(0)
            return true
        }
        return false
    }

    private fun syncEmptyVisibility() {
        val currentBinding = _binding ?: return
        val isEmpty = taskAdapter.itemCount == 0 && latestRefreshState is LoadState.NotLoading
        currentBinding.emptyStateView.visibility = if (isEmpty) View.VISIBLE else View.GONE
        currentBinding.recyclerView.visibility = if (isEmpty) View.GONE else View.VISIBLE
    }

    override fun onDestroyView() {
        scrollListener?.let { _binding?.recyclerView?.removeOnScrollListener(it) }
        scrollListener = null
        cancelPendingCreatedScroll()
        adapterDataObserver?.let(taskAdapter::unregisterAdapterDataObserver)
        adapterDataObserver = null
        latestRefreshState = LoadState.Loading
        super.onDestroyView()
        _binding = null
    }
}
