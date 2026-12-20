package io.github.jwtiyar.simplertask

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import io.github.jwtiyar.simplertask.data.backup.BackupManager
import io.github.jwtiyar.simplertask.databinding.ActivityMainBinding
import io.github.jwtiyar.simplertask.service.NotificationHelper
import io.github.jwtiyar.simplertask.ui.MainActivityBackupDelegate
import io.github.jwtiyar.simplertask.ui.MainUiDelegate
import io.github.jwtiyar.simplertask.ui.NavigationDelegate
import io.github.jwtiyar.simplertask.ui.SearchDelegate
import io.github.jwtiyar.simplertask.ui.TodayDashboardDelegate
import io.github.jwtiyar.simplertask.ui.UiEvent
import io.github.jwtiyar.simplertask.ui.dialogs.TaskDialogManager
import io.github.jwtiyar.simplertask.utils.PermissionManager
import io.github.jwtiyar.simplertask.viewmodel.TaskViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    @Inject lateinit var notificationHelper: NotificationHelper
    @Inject lateinit var backupManager: BackupManager
    @Inject lateinit var dialogManager: TaskDialogManager
    @Inject lateinit var permissionManager: PermissionManager
    @Inject lateinit var backupDelegate: MainActivityBackupDelegate
    @Inject lateinit var uiDelegate: MainUiDelegate
    @Inject lateinit var navigationDelegate: NavigationDelegate
    @Inject lateinit var searchDelegate: SearchDelegate
    @Inject lateinit var todayDashboardDelegate: TodayDashboardDelegate

    private val taskViewModel: TaskViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            Snackbar.make(binding.mainContent, getString(R.string.notification_permission_granted), Snackbar.LENGTH_SHORT).show()
        } else {
            Snackbar.make(binding.mainContent, getString(R.string.notification_permission_denied), Snackbar.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.topAppBar)

        dialogManager.attach(this)
        permissionManager.attach(this)
        backupDelegate.attach(this)
        uiDelegate.attach(this, binding)
        navigationDelegate.attach(this, binding)
        searchDelegate.attach(this, binding)
        todayDashboardDelegate.attach(this, binding)

        val baseFabBottomMarginPx = (16 * resources.displayMetrics.density).toInt()
        val baseSearchBottomPadding = binding.searchRecyclerView.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.mainContent) { _, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.appBarLayout.updatePadding(top = systemBars.top)
            binding.searchRecyclerView.updatePadding(bottom = baseSearchBottomPadding + systemBars.bottom)

            val fabLp = binding.fabAddTask.layoutParams as? ViewGroup.MarginLayoutParams
            fabLp?.let { lp ->
                lp.bottomMargin = systemBars.bottom + baseFabBottomMarginPx
                binding.fabAddTask.layoutParams = lp
            }
            insets
        }

        val navHeader = binding.navigationView.getHeaderView(0)
        val baseHeaderTopPadding = navHeader?.paddingTop ?: 0
        ViewCompat.setOnApplyWindowInsetsListener(binding.navigationView) { view, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            navHeader?.updatePadding(top = baseHeaderTopPadding + systemBars.top)
            view.updatePadding(bottom = systemBars.bottom)
            insets
        }

        binding.fabAddTask.post { ViewCompat.requestApplyInsets(binding.root) }

        observeViewModel()

        todayDashboardDelegate.setup()
        uiDelegate.setupViewPager()
        uiDelegate.setupButtons()
        uiDelegate.setupSearchBar()
        navigationDelegate.setupNavigationDrawer()
        searchDelegate.observeSearchResults()
        setupBackPressHandler()
        uiDelegate.restoreDraft(savedInstanceState)
        if (savedInstanceState == null) {
            handleDeepLinkIntent(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        taskViewModel.refreshToday()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val taskId = intent?.getIntExtra("task_id", -1) ?: -1
        if (taskId > 0) {
            intent?.removeExtra("task_id")
            uiDelegate.openTaskById(taskId)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        dialogManager.saveDraft(outState)
        super.onSaveInstanceState(outState)
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    taskViewModel.events.collect { event ->
                        when (event) {
                            is UiEvent.ShowToast -> {
                                Toast.makeText(this@MainActivity, event.message, Toast.LENGTH_SHORT).show()
                            }
                            is UiEvent.ShowSnackbar -> {
                                val sb = Snackbar.make(binding.mainContent, event.message, Snackbar.LENGTH_LONG)
                                if (event.actionLabel != null && event.action != null) {
                                    sb.setAction(event.actionLabel) { event.action.invoke() }
                                }
                                sb.show()
                            }
                            is UiEvent.RefreshList, is UiEvent.TaskCreated -> Unit
                        }
                    }
                }
                launch {
                    taskViewModel.completedCount
                        .map { it > 0 }
                        .distinctUntilChanged()
                        .collect { invalidateOptionsMenu() }
                }
            }
        }
    }

    /**
     * Request notification permission using modern ActivityResultContracts API.
     */
    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun requestReminderPermissions() {
        requestNotificationPermission()
        permissionManager.checkAndRequestExactAlarmPermission(binding.root)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_clear_completed)?.isVisible = uiDelegate.isCompletedView()
        menu.findItem(R.id.action_reset_tasks)?.isVisible = taskViewModel.completedCount.value > 0
        val selected = when (taskViewModel.uiState.value.sortBy) {
            TaskViewModel.SortBy.DATE -> R.id.sort_by_date
            TaskViewModel.SortBy.NAME -> R.id.sort_by_name
            TaskViewModel.SortBy.PRIORITY -> R.id.sort_by_priority
        }
        menu.findItem(selected)?.isChecked = true
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_search -> {
            binding.searchView.show()
            true
        }
        R.id.sort_by_date -> {
            taskViewModel.updateSortBy(TaskViewModel.SortBy.DATE)
            item.isChecked = true
            true
        }
        R.id.sort_by_name -> {
            taskViewModel.updateSortBy(TaskViewModel.SortBy.NAME)
            item.isChecked = true
            true
        }
        R.id.sort_by_priority -> {
            taskViewModel.updateSortBy(TaskViewModel.SortBy.PRIORITY)
            item.isChecked = true
            true
        }
        R.id.action_clear_completed -> {
            uiDelegate.confirmClearCompleted()
            true
        }
        R.id.action_reset_tasks -> {
            uiDelegate.confirmResetTasks()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val drawer = binding.drawerLayout
                if (drawer.isDrawerOpen(GravityCompat.START)) {
                    drawer.closeDrawer(GravityCompat.START)
                } else if (binding.searchView.isShowing) {
                    binding.searchView.hide()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }
}
