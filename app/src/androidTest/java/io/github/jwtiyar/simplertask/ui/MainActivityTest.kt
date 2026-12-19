package io.github.jwtiyar.simplertask.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.action.ViewActions.swipeUp
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.jwtiyar.simplertask.BuildConfig
import io.github.jwtiyar.simplertask.MainActivity
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.data.local.TaskDatabase
import io.github.jwtiyar.simplertask.data.local.entity.Category
import io.github.jwtiyar.simplertask.data.local.entity.Task
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityTest {

    private val clearTasksRule = object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            runBlocking {
                TaskDatabase.getDatabase(context).taskDao().clearAllTasks()
            }
        }
    }

    private val activityRule = ActivityScenarioRule(MainActivity::class.java)

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(clearTasksRule).around(activityRule)

    private fun expandAdvancedOptions() {
        onView(ViewMatchers.withId(R.id.btnMoreOptions)).perform(click())
    }

    @Test
    fun fab_isDisplayed() {
        onView(ViewMatchers.withId(R.id.fabAddTask))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun tabLayout_isDisplayed() {
        onView(ViewMatchers.withId(R.id.tabLayout))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun clickFab_opensAddTaskDialog() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun dialog_titleInputExists() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun dialog_descriptionInputExists() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.editTextDescription))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun dialog_priorityChipsExist() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.chipLow))
            .check(matches(ViewMatchers.withEffectiveVisibility(ViewMatchers.Visibility.VISIBLE)))
        onView(ViewMatchers.withId(R.id.chipMedium))
            .check(matches(ViewMatchers.withEffectiveVisibility(ViewMatchers.Visibility.VISIBLE)))
        onView(ViewMatchers.withId(R.id.chipHigh))
            .check(matches(ViewMatchers.withEffectiveVisibility(ViewMatchers.Visibility.VISIBLE)))
    }

    @Test
    fun dialog_categorySpinnerExists() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.spinnerCategory))
            .check(matches(ViewMatchers.withEffectiveVisibility(ViewMatchers.Visibility.VISIBLE)))
    }

    @Test
    fun dialog_reminderSwitchExists() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.switchReminder))
            .check(matches(ViewMatchers.withEffectiveVisibility(ViewMatchers.Visibility.VISIBLE)))
    }

    @Test
    fun dialog_recurringSwitchExists() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.switchRecurring))
            .check(matches(ViewMatchers.withEffectiveVisibility(ViewMatchers.Visibility.VISIBLE)))
    }

    @Test
    fun search_emptyQueryShowsPrompt() {
        onView(ViewMatchers.withId(R.id.action_search)).perform(click())
        onView(ViewMatchers.withId(R.id.searchStatus))
            .check(matches(ViewMatchers.isDisplayed()))
            .check(matches(ViewMatchers.withText(R.string.search_prompt)))
    }

    @Test
    fun taskActionsProvideDeleteWithoutSwiping() {
        val title = "Action menu ${System.nanoTime()}"
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText(title), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())
        onView(
            allOf(
                ViewMatchers.withId(R.id.btnTaskActions),
                ViewMatchers.withContentDescription("Actions for $title")
            )
        ).perform(click())
        onView(ViewMatchers.withText(R.string.delete)).check(matches(ViewMatchers.isDisplayed()))
        onView(ViewMatchers.withText(R.string.delete)).perform(click())
        onView(ViewMatchers.withText(R.string.undo)).check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun checkboxCompletionShowsUndoAndRestoresTask() {
        val title = "Checkbox undo ${System.nanoTime()}"
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText(title), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        onView(
            allOf(
                ViewMatchers.withId(R.id.checkboxComplete),
                ViewMatchers.withContentDescription("Complete $title")
            )
        ).perform(click())

        onView(ViewMatchers.withText(R.string.undo))
            .check(matches(ViewMatchers.isDisplayed()))
            .perform(click())

        onView(ViewMatchers.withText(title))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun drawerNavigatesToSettingsAndThemeDialog() {
        onView(ViewMatchers.withContentDescription(R.string.navigation_drawer_open)).perform(click())
        onView(ViewMatchers.withId(R.id.navigationView)).perform(swipeUp())
        onView(ViewMatchers.withText(R.string.nav_manage_categories))
            .check(matches(ViewMatchers.isDisplayed()))
        onView(ViewMatchers.withText(R.string.menu_settings)).perform(click())

        onView(ViewMatchers.withId(R.id.textAppVersion))
            .check(matches(ViewMatchers.withText(containsString(BuildConfig.VERSION_NAME))))
        onView(ViewMatchers.withId(R.id.rowTheme)).perform(click())
        onView(ViewMatchers.withId(R.id.radioDark)).perform(click())
        onView(ViewMatchers.withText(R.string.button_ok)).perform(click())
        onView(ViewMatchers.withId(R.id.textCurrentTheme))
            .check(matches(ViewMatchers.withText(R.string.theme_dark)))

        // Reset back to System Default so subsequent tests run under default theme
        onView(ViewMatchers.withId(R.id.rowTheme)).perform(click())
        onView(ViewMatchers.withId(R.id.radioSystem)).perform(click())
        onView(ViewMatchers.withText(R.string.button_ok)).perform(click())
    }

    @Test
    fun completedTab_showsContextualEmptyState() {
        onView(ViewMatchers.withText(R.string.tab_completed)).perform(click())
        onView(allOf(ViewMatchers.withId(R.id.emptyTitle), ViewMatchers.isDisplayed()))
            .check(matches(ViewMatchers.withText(R.string.empty_completed_title)))
    }

    @Test
    fun addTaskDraftSurvivesRotation() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText("Finish quarterly report"), closeSoftKeyboard())
        activityRule.scenario.recreate()
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.withText("Finish quarterly report")))
    }

    @Test
    fun recurrenceDraftSurvivesRotation() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.switchRecurring)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(R.id.editRecurrenceInterval)).perform(scrollTo(), replaceText("3"), closeSoftKeyboard())
        activityRule.scenario.recreate()
        onView(ViewMatchers.withId(R.id.switchRecurring))
            .check(matches(ViewMatchers.isChecked()))
        onView(ViewMatchers.withId(R.id.editRecurrenceInterval))
            .check(matches(ViewMatchers.withText("3")))
    }

    @Test
    fun editTaskDraftSurvivesRotation() {
        val title = "Edit draft ${System.nanoTime()}"
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText(title), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())
        onView(ViewMatchers.withText(title)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(replaceText("Edited before rotation"), closeSoftKeyboard())
        activityRule.scenario.recreate()
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.withText("Edited before rotation")))
    }

    @Test
    fun editCategorizedTaskPreservesCategoryAcrossEditsAndRotation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TaskDatabase.getDatabase(context)
        val originalTitle = "Categorized ${System.nanoTime()}"
        val updatedTitle = "Renamed ${System.nanoTime()}"
        val workCategory = runBlocking {
            val existing = db.categoryDao().getCategoryByName("Work")
            if (existing != null) {
                existing
            } else {
                val id = db.categoryDao().insertCategory(Category(name = "Work", color = 0xFF1E88E5.toInt())).toInt()
                Category(id = id, name = "Work", color = 0xFF1E88E5.toInt())
            }
        }
        val taskId = runBlocking {
            db.taskDao().insertTask(
                Task(title = originalTitle, description = "", categoryId = workCategory.id)
            )
        }

        activityRule.scenario.recreate()
        onView(ViewMatchers.withText(originalTitle)).perform(click())
        onView(ViewMatchers.withId(R.id.spinnerCategory))
            .perform(scrollTo())
            .check(matches(ViewMatchers.withText("Work")))
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .perform(scrollTo(), replaceText(updatedTitle), closeSoftKeyboard())

        activityRule.scenario.recreate()
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.withText(updatedTitle)))
        onView(ViewMatchers.withId(R.id.spinnerCategory))
            .perform(scrollTo())
            .check(matches(ViewMatchers.withText("Work")))
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        var saved: Task? = null
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            saved = runBlocking { db.taskDao().getTaskById(taskId) }
            if (saved?.title == updatedTitle) break
            Thread.sleep(100)
        }
        assertEquals(updatedTitle, saved?.title)
        assertEquals(workCategory.id, saved?.categoryId)
    }

    @Test
    fun cancelEditedTaskRequiresDiscardConfirmation() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText("Keep this draft"), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnCancelTask)).perform(click())
        onView(ViewMatchers.withText("Discard changes?"))
            .check(matches(ViewMatchers.isDisplayed()))
        onView(ViewMatchers.withText("Keep editing")).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.withText("Keep this draft")))
    }

    @Test
    fun backFromEditedTaskRequiresDiscardConfirmation() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.isDisplayed()))
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText("Keep draft on back"), closeSoftKeyboard())
        pressBack()
        onView(ViewMatchers.withText("Discard changes?"))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun emptyPendingListShowsGuidance() {
        onView(allOf(ViewMatchers.withId(R.id.emptyTitle), ViewMatchers.isDisplayed()))
            .check(matches(ViewMatchers.withText(R.string.empty_tasks_title)))
    }

    @Test
    fun searchBackCollapsesSearchInsteadOfLeavingApp() {
        onView(ViewMatchers.withId(R.id.action_search)).perform(click())
        pressBack()
        onView(ViewMatchers.withId(R.id.fabAddTask))
            .check(matches(ViewMatchers.isDisplayed()))
    }
}
