package io.github.jwtiyar.simplertask

import android.app.Application
import com.google.android.material.color.DynamicColors
import dagger.hilt.android.HiltAndroidApp
import io.github.jwtiyar.simplertask.utils.ThemePreferences

@HiltAndroidApp
class TaskApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ThemePreferences.applySavedTheme(this)
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
