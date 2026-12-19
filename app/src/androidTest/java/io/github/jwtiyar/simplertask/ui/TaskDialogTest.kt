package io.github.jwtiyar.simplertask.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.jwtiyar.simplertask.MainActivity
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.data.local.TaskDatabase
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.ui.dialogs.TaskDraft
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matchers.not
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskDialogTest {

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
    fun fab_clickOpensAddTaskDialog() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun dialog_titleIsDisplayed() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.dialogTitle))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun dialog_titleInputFieldExists() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun save_withBlankTitleKeepsDialogOpenAndShowsValidation() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.hasErrorText("Enter a task title")))
    }

    @Test
    fun dialog_descriptionInputFieldExists() {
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
    fun dialog_defaultPriorityIsMedium() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.chipMedium))
            .check(matches(ViewMatchers.isChecked()))
    }

    @Test
    fun quickDueTodayChip_enablesReminderAndPopulatesDateTime() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.chipDueToday)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(R.id.switchReminder))
            .check(matches(ViewMatchers.isChecked()))
        onView(ViewMatchers.withId(R.id.reminderDetailsLayout))
            .perform(scrollTo())
            .check(matches(ViewMatchers.isDisplayed()))
        onView(ViewMatchers.withId(R.id.btnDatePicker))
            .check(matches(not(ViewMatchers.withText(R.string.select_date))))
    }

    @Test
    fun quickDueTomorrowChip_enablesReminderAndPopulatesDateTime() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.chipDueTomorrow)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(R.id.switchReminder))
            .check(matches(ViewMatchers.isChecked()))
        onView(ViewMatchers.withId(R.id.reminderDetailsLayout))
            .perform(scrollTo())
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun pastReminderTime_showsValidationErrorAndKeepsDialogOpen() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .perform(typeText("Past reminder check"), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.chipDueToday)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(R.id.btnDatePicker)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(com.google.android.material.R.id.mtrl_picker_header_toggle))
            .perform(click())
        onView(
            ViewMatchers.isAssignableFrom(android.widget.EditText::class.java)
        ).perform(replaceText("01/01/2020"), closeSoftKeyboard())
        onView(ViewMatchers.withId(com.google.android.material.R.id.confirm_button))
            .perform(click())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        onView(ViewMatchers.withId(R.id.reminderErrorText))
            .perform(scrollTo())
            .check(matches(ViewMatchers.isDisplayed()))
            .check(matches(ViewMatchers.withText(R.string.reminder_time_past)))
        onView(ViewMatchers.withId(R.id.dialogTitle))
            .check(matches(ViewMatchers.isDisplayed()))
        onView(ViewMatchers.withId(R.id.btnSaveTask))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun tabLayout_exists() {
        onView(ViewMatchers.withId(R.id.tabLayout))
            .check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun taskDraftBundle_preservesCategoryIdAndNullCategory() {
        val categorized = TaskDraft.fromTask(
            Task(id = 7, title = "Work item", description = "", categoryId = 5),
            emptyList()
        )
        val restoredCategorized = TaskDraft.fromBundle(categorized.toBundle())
        assertNotNull(restoredCategorized)
        assertEquals(5, restoredCategorized!!.categoryId)

        val uncategorized = TaskDraft(title = "Plain", categoryId = null)
        val restoredUncategorized = TaskDraft.fromBundle(uncategorized.toBundle())
        assertNotNull(restoredUncategorized)
        assertNull(restoredUncategorized!!.categoryId)
    }

    private fun formatPickerInput(date: java.time.LocalDate): String {
        val shortFormat = java.text.DateFormat.getDateInstance(
            java.text.DateFormat.SHORT,
            java.util.Locale.getDefault()
        ) as java.text.SimpleDateFormat
        val pattern = shortFormat.toPattern()
            .replace(Regex("y+"), "yyyy")
            .replace(Regex("M+"), "MM")
            .replace(Regex("d+"), "dd")
        return date.format(java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.getDefault()))
    }

    @Test
    fun recurrenceEndDate_defaultsFromSelectedReminderAndRejectsEarlierEndDate() {
        val futureDate = java.time.LocalDate.now().plusMonths(6)
        val expectedDefaultDate = futureDate.plusMonths(1)
        val earlierEndDate = futureDate.minusMonths(1)

        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .perform(typeText("Future recurring"), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.chipDueToday)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(R.id.btnDatePicker)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(com.google.android.material.R.id.mtrl_picker_header_toggle))
            .perform(click())
        onView(ViewMatchers.isAssignableFrom(android.widget.EditText::class.java))
            .perform(replaceText(formatPickerInput(futureDate)), closeSoftKeyboard())
        onView(ViewMatchers.withId(com.google.android.material.R.id.confirm_button))
            .perform(click())

        onView(ViewMatchers.withId(R.id.switchRecurring)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(R.id.radioEndDate)).perform(scrollTo(), click())

        val expectedDefault = java.text.SimpleDateFormat("MMM dd, yyyy", java.util.Locale.getDefault()).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(
            java.util.Date(
                expectedDefaultDate
                    .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            )
        )
        onView(ViewMatchers.withId(R.id.btnRecurrenceEndDate))
            .perform(scrollTo())
            .check(matches(ViewMatchers.withText(expectedDefault)))

        onView(ViewMatchers.withId(R.id.btnRecurrenceEndDate)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(com.google.android.material.R.id.mtrl_picker_header_toggle))
            .perform(click())
        onView(ViewMatchers.isAssignableFrom(android.widget.EditText::class.java))
            .perform(replaceText(formatPickerInput(earlierEndDate)), closeSoftKeyboard())
        onView(ViewMatchers.withId(com.google.android.material.R.id.confirm_button))
            .perform(click())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        onView(ViewMatchers.withId(R.id.recurrenceEndDateErrorText))
            .perform(scrollTo())
            .check(matches(ViewMatchers.isDisplayed()))
            .check(matches(ViewMatchers.withText(R.string.recurrence_end_date_before_due)))
        onView(ViewMatchers.withId(R.id.dialogTitle))
            .check(matches(ViewMatchers.isDisplayed()))
    }
}
