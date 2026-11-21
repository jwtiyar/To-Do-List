package io.github.jwtiyar.simplertask.ui

import android.content.Context
import android.view.LayoutInflater
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.jwtiyar.simplertask.BuildConfig
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.utils.ThemePreferences

object SettingsDialogs {

    fun showThemeSelectionDialog(
        context: Context,
        onThemeSelected: ((Int) -> Unit)? = null
    ) {
        val dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_theme_selection, null)
        val radioGroup = dialogView.findViewById<RadioGroup>(R.id.radioGroupTheme)
        val radioLight = dialogView.findViewById<RadioButton>(R.id.radioLight)
        val radioDark = dialogView.findViewById<RadioButton>(R.id.radioDark)
        val radioSystem = dialogView.findViewById<RadioButton>(R.id.radioSystem)

        when (ThemePreferences.getNightMode(context)) {
            AppCompatDelegate.MODE_NIGHT_NO -> radioLight.isChecked = true
            AppCompatDelegate.MODE_NIGHT_YES -> radioDark.isChecked = true
            else -> radioSystem.isChecked = true
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.dialog_theme_title)
            .setView(dialogView)
            .setPositiveButton(R.string.button_ok) { _, _ ->
                val selectedMode = when (radioGroup.checkedRadioButtonId) {
                    R.id.radioLight -> AppCompatDelegate.MODE_NIGHT_NO
                    R.id.radioDark -> AppCompatDelegate.MODE_NIGHT_YES
                    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                }
                ThemePreferences.setNightMode(context, selectedMode)
                onThemeSelected?.invoke(selectedMode)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun showAboutDialog(context: Context) {
        val dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_about, null)
        dialogView.findViewById<TextView>(R.id.aboutVersion)?.text =
            context.getString(R.string.settings_version_format, BuildConfig.VERSION_NAME)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.dialog_about_title)
            .setView(dialogView)
            .setPositiveButton(R.string.button_ok, null)
            .show()
    }
}
