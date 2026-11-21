package io.github.jwtiyar.simplertask

import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import io.github.jwtiyar.simplertask.databinding.ActivitySettingsBinding
import io.github.jwtiyar.simplertask.service.NotificationHelper
import io.github.jwtiyar.simplertask.ui.MainActivityBackupDelegate
import io.github.jwtiyar.simplertask.ui.SettingsDialogs
import io.github.jwtiyar.simplertask.ui.UiEvent
import io.github.jwtiyar.simplertask.utils.ThemePreferences
import io.github.jwtiyar.simplertask.viewmodel.TaskViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    @Inject lateinit var backupDelegate: MainActivityBackupDelegate
    @Inject lateinit var notificationHelper: NotificationHelper

    private val taskViewModel: TaskViewModel by viewModels()

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { backupDelegate.exportBackupToUri(it) }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { backupDelegate.importBackupFromUri(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.settingsToolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.settingsToolbar.setNavigationOnClickListener { finish() }

        backupDelegate.attach(this)

        val baseScrollBottomPadding = binding.settingsScrollView.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { _, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.settingsAppBar.updatePadding(top = systemBars.top)
            binding.settingsScrollView.updatePadding(
                left = systemBars.left,
                right = systemBars.right,
                bottom = baseScrollBottomPadding + systemBars.bottom
            )
            insets
        }

        setupRows()
        observeEvents()
        updateThemeSummary()
        binding.textAppVersion.text = getString(R.string.settings_version_format, BuildConfig.VERSION_NAME)
    }

    override fun onResume() {
        super.onResume()
        updateThemeSummary()
    }

    private fun setupRows() {
        binding.rowTheme.setOnClickListener {
            SettingsDialogs.showThemeSelectionDialog(this) {
                updateThemeSummary()
            }
        }
        binding.rowNotifications.setOnClickListener {
            notificationHelper.openNotificationSettings()
        }
        binding.rowExportBackup.setOnClickListener {
            exportBackupLauncher.launch(backupDelegate.generateBackupFilename())
        }
        binding.rowImportBackup.setOnClickListener {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
        }
        binding.rowAbout.setOnClickListener {
            SettingsDialogs.showAboutDialog(this)
        }
    }

    private fun updateThemeSummary() {
        val labelRes = when (ThemePreferences.getNightMode(this)) {
            AppCompatDelegate.MODE_NIGHT_NO -> R.string.theme_light
            AppCompatDelegate.MODE_NIGHT_YES -> R.string.theme_dark
            else -> R.string.theme_system_default
        }
        binding.textCurrentTheme.setText(labelRes)
    }

    private fun observeEvents() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                taskViewModel.events.collect { event ->
                    when (event) {
                        is UiEvent.ShowToast -> {
                            Toast.makeText(this@SettingsActivity, event.message, Toast.LENGTH_SHORT).show()
                        }
                        is UiEvent.ShowSnackbar -> {
                            val sb = Snackbar.make(binding.root, event.message, Snackbar.LENGTH_LONG)
                            if (event.actionLabel != null && event.action != null) {
                                sb.setAction(event.actionLabel) { event.action.invoke() }
                            }
                            sb.show()
                        }
                        is UiEvent.RefreshList -> {}
                    }
                }
            }
        }
    }
}
