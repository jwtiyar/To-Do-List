package io.github.jwtiyar.simplertask.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.LoadState
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.search.SearchView
import com.google.android.material.tabs.TabLayoutMediator
import dagger.hilt.android.scopes.ActivityScoped
import io.github.jwtiyar.simplertask.MainActivity
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.model.TaskAction
import io.github.jwtiyar.simplertask.databinding.ActivityMainBinding
import io.github.jwtiyar.simplertask.ui.adapters.TaskPagingAdapter
import io.github.jwtiyar.simplertask.ui.dialogs.TaskDialogManager
import io.github.jwtiyar.simplertask.ui.fragments.TaskListFragment
import io.github.jwtiyar.simplertask.viewmodel.TaskViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Delegate responsible for MainActivity UI setup and management.
 * Handles ViewPager, buttons, search UI, deep linking, and basic UI interactions.
 */
@ActivityScoped
class MainUiDelegate @Inject constructor(
    private val dialogManager: TaskDialogManager
) {
    private lateinit var activity: MainActivity
    private lateinit var binding: ActivityMainBinding
    private lateinit var viewModel: TaskViewModel

    lateinit var searchAdapter: TaskPagingAdapter
        private set

    fun attach(activity: MainActivity, binding: ActivityMainBinding) {
        this.activity = activity
        this.binding = binding
        this.viewModel = ViewModelProvider(activity)[TaskViewModel::class.java]

        searchAdapter = createSearchAdapter()
    }

    fun setupViewPager() {
        val pagerAdapter = TasksPagerAdapter(activity)
        binding.viewPager.adapter = pagerAdapter

        TabLayoutMediator(binding.tabLayout, binding.viewPager) { tab, position ->
            when (position) {
                0 -> {
                    tab.text = activity.getString(R.string.tab_pending)
                    tab.setIcon(R.drawable.ic_pending_24dp)
                }
                1 -> {
                    tab.text = activity.getString(R.string.tab_completed)
                    tab.setIcon(R.drawable.ic_check_circle_outline_24dp)
                }
            }
        }.attach()

        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                // Switching tabs leaves single-day browsing so the tab shows its own list.
                viewModel.selectDay(null)
                activity.invalidateOptionsMenu()
            }
        })

        val badgeBgColor = MaterialColors.getColor(
            binding.tabLayout,
            com.google.android.material.R.attr.colorPrimaryContainer
        )
        val badgeTextColor = MaterialColors.getColor(
            binding.tabLayout,
            com.google.android.material.R.attr.colorOnPrimaryContainer
        )

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.pendingCount.collect { count ->
                        val tab = binding.tabLayout.getTabAt(0)
                        if (count > 0) {
                            tab?.orCreateBadge?.apply {
                                isVisible = true
                                number = count
                                backgroundColor = badgeBgColor
                                this.badgeTextColor = badgeTextColor
                            }
                        } else {
                            tab?.badge?.isVisible = false
                        }
                    }
                }
                launch {
                    viewModel.completedCount.collect { count ->
                        val tab = binding.tabLayout.getTabAt(1)
                        if (count > 0) {
                            tab?.orCreateBadge?.apply {
                                isVisible = true
                                number = count
                                backgroundColor = badgeBgColor
                                this.badgeTextColor = badgeTextColor
                            }
                        } else {
                            tab?.badge?.isVisible = false
                        }
                    }
                }
            }
        }
    }

    fun setupButtons() {
        binding.fabAddTask.setOnClickListener { showAddTaskDialog() }
    }

    fun confirmClearCompleted() {
        val completedCount = viewModel.completedCount.value
        if (completedCount == 0) {
            viewModel.postToast(activity.getString(R.string.no_completed_tasks))
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setMessage(activity.getString(R.string.confirm_clear_completed, completedCount))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.clear_completed) { _, _ -> viewModel.clearCompletedTasks() }
            .show()
    }

    fun confirmResetTasks() {
        MaterialAlertDialogBuilder(activity)
            .setMessage(R.string.confirm_reset_tasks)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.reset_tasks) { _, _ -> viewModel.resetAllTasks() }
            .show()
    }

    fun setupSearchBar() {
        binding.searchRecyclerView.layoutManager = LinearLayoutManager(activity)
        binding.searchRecyclerView.adapter = searchAdapter

        binding.searchView.addTransitionListener { _, _, newState ->
            val lockMode = when (newState) {
                SearchView.TransitionState.SHOWING,
                SearchView.TransitionState.SHOWN -> DrawerLayout.LOCK_MODE_LOCKED_CLOSED
                else -> DrawerLayout.LOCK_MODE_UNLOCKED
            }
            binding.drawerLayout.setDrawerLockMode(lockMode)
        }

        binding.searchView.editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString().orEmpty().trim()
                updateSearchStatus(query, LoadState.Loading)
                viewModel.searchTasks(query)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.searchStatus.setOnClickListener { searchAdapter.retry() }

        updateSearchStatus(
            binding.searchView.editText.text?.toString().orEmpty(),
            LoadState.Loading
        )

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    searchAdapter.loadStateFlow.collect { states ->
                        val query = binding.searchView.editText.text?.toString().orEmpty().trim()
                        updateSearchStatus(query, states.refresh)
                    }
                }
                launch {
                    viewModel.categories.collectLatest {
                        if (searchAdapter.itemCount > 0) {
                            searchAdapter.notifyDataSetChanged()
                        }
                    }
                }
            }
        }
    }

    private fun updateSearchStatus(query: String, refresh: LoadState) {
        val message = when {
            query.isEmpty() -> R.string.search_prompt
            refresh is LoadState.Loading -> R.string.search_loading
            refresh is LoadState.Error -> R.string.search_retry
            searchAdapter.itemCount == 0 -> R.string.search_no_results
            else -> null
        }
        binding.searchStatus.visibility = if (message == null) View.GONE else View.VISIBLE
        if (message != null) binding.searchStatus.setText(message)
        binding.searchStatus.isClickable = refresh is LoadState.Error
        binding.searchStatus.isFocusable = binding.searchStatus.isClickable
    }

    private fun createSearchAdapter(): TaskPagingAdapter {
        return TaskPagingAdapter(
            onTaskClick = { task ->
                activity.lifecycleScope.launch {
                    val wasCompleted = task.isCompleted
                    val nextTaskId = viewModel.toggleTaskCompletion(task)
                    val message = if (!wasCompleted) {
                        activity.getString(R.string.task_completed, task.title)
                    } else {
                        activity.getString(R.string.task_pending, task.title)
                    }
                    viewModel.postSnackbar(
                        message = message,
                        actionLabel = activity.getString(R.string.undo),
                        action = {
                            if (wasCompleted) viewModel.setTaskCompletion(task, true)
                            else viewModel.undoCompletion(task, nextTaskId)
                        }
                    )
                }
            },
            onEditClick = { task -> showEditTaskDialog(task) },
            onTaskAction = { task, action ->
                if (action == TaskAction.DELETE) {
                    activity.lifecycleScope.launch {
                        val deleted = viewModel.deleteTaskForUndo(task)
                        if (deleted != null) {
                            viewModel.postSnackbar(
                                activity.getString(R.string.task_deleted, deleted.task.title),
                                activity.getString(R.string.undo),
                                action = { viewModel.restoreDeletedTask(deleted) }
                            )
                        }
                    }
                } else {
                    val updated = when (action) {
                        TaskAction.SAVE -> task.copy(isSaved = true)
                        TaskAction.UNSAVE -> task.copy(isSaved = false)
                        TaskAction.ARCHIVE -> task.copy(isArchived = true, isSaved = false)
                        TaskAction.UNARCHIVE -> task.copy(isArchived = false)
                        TaskAction.DELETE -> task
                    }
                    viewModel.updateTask(updated)
                    val msgRes = when (action) {
                        TaskAction.SAVE -> R.string.task_saved
                        TaskAction.UNSAVE -> R.string.task_unsaved
                        TaskAction.ARCHIVE -> R.string.task_archived
                        TaskAction.UNARCHIVE -> R.string.task_unarchived
                        TaskAction.DELETE -> R.string.task_deleted
                    }
                    viewModel.postToast(activity.getString(msgRes))
                }
            },
            categories = { viewModel.categories.value }
        )
    }

    fun openTaskById(taskId: Int) {
        if (taskId <= 0) return
        activity.intent?.removeExtra("task_id")
        if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
            binding.drawerLayout.closeDrawer(GravityCompat.START)
        }
        if (binding.searchView.isShowing) {
            binding.searchView.hide()
        }
        if (dialogManager.isEditorOpen()) return
        activity.lifecycleScope.launch {
            val task = viewModel.getTaskForEditor(taskId) ?: return@launch
            showEditTaskDialog(task)
        }
    }

    private fun showEditTaskDialog(task: Task) {
        activity.lifecycleScope.launch {
            val categories = viewModel.getCategoriesForEditor()
            val subtasks = viewModel.getSubtasksForEditor(task.id)
            dialogManager.showEditTaskDialog(task, categories, subtasks) { updatedTask, updatedSubtasks ->
                val saved = viewModel.saveTaskWithSubtasks(updatedTask, updatedSubtasks)
                if (saved && updatedTask.dueDateMillis != null) requestReminderPermissions()
                saved
            }
        }
    }

    fun restoreDraft(savedState: Bundle?) {
        val draft = dialogManager.savedDraft(savedState) ?: return
        val baseline = dialogManager.savedBaseline(savedState)
        val defaultDate = dialogManager.savedDefaultDate(savedState) ?: viewModel.selectedDay.value
        activity.lifecycleScope.launch {
            val categories = viewModel.getCategoriesForEditor()
            val id = draft.getInt("taskId")
            if (id == 0) {
                dialogManager.showAddTaskDialog(
                    categories = categories,
                    initial = draft,
                    defaultDate = defaultDate,
                    initialBaseline = baseline
                ) { task, subtasks ->
                    val saved = viewModel.createTaskWithSubtasks(task, subtasks)
                    if (saved) {
                        if (isCompletedView()) {
                            binding.viewPager.setCurrentItem(0, false)
                        }
                        viewModel.alignSelectedDayAfterCreate(task)
                        if (task.dueDateMillis != null && task.dueDateMillis!! > System.currentTimeMillis()) {
                            requestReminderPermissions()
                        }
                    }
                    saved
                }
            } else {
                val task = viewModel.getTaskForEditor(id) ?: return@launch
                val subtasks = viewModel.getSubtasksForEditor(id)
                dialogManager.showEditTaskDialog(task, categories, subtasks, draft, baseline) { updated, updatedSubtasks ->
                    val saved = viewModel.saveTaskWithSubtasks(updated, updatedSubtasks)
                    if (saved && updated.dueDateMillis != null) requestReminderPermissions()
                    saved
                }
            }
        }
    }

    private fun requestReminderPermissions() {
        activity.requestReminderPermissions()
    }

    private fun showAddTaskDialog() {
        activity.lifecycleScope.launch {
            val categories = viewModel.getCategoriesForEditor()
            val selectedDay = viewModel.selectedDay.value
            dialogManager.showAddTaskDialog(categories, defaultDate = selectedDay) { task, subtasks ->
                val saved = viewModel.createTaskWithSubtasks(task, subtasks)
                if (saved) {
                    if (isCompletedView()) {
                        binding.viewPager.setCurrentItem(0, false)
                    }
                    viewModel.alignSelectedDayAfterCreate(task)
                    if (task.dueDateMillis != null && task.dueDateMillis!! > System.currentTimeMillis()) {
                        requestReminderPermissions()
                    }
                }
                saved
            }
        }
    }

    fun updateUI(title: String) {
        binding.topAppBar.title = title
    }

    fun updateTabVisibility(visible: Boolean) {
        binding.tabLayout.visibility = if (visible) View.VISIBLE else View.GONE
        binding.viewPager.isUserInputEnabled = visible
        activity.invalidateOptionsMenu()
    }

    fun isCompletedView(): Boolean =
        binding.tabLayout.visibility == View.VISIBLE && binding.viewPager.currentItem == 1

    /**
     * ViewPager2 adapter for swipe navigation between Pending and Completed tabs.
     */
    private inner class TasksPagerAdapter(activity: AppCompatActivity) : FragmentStateAdapter(activity) {
        private val filters = listOf(
            TaskViewModel.TaskFilter.PENDING,
            TaskViewModel.TaskFilter.COMPLETED
        )

        override fun getItemCount(): Int = filters.size

        override fun createFragment(position: Int): Fragment {
            return TaskListFragment.newInstance(filters[position])
        }
    }
}
