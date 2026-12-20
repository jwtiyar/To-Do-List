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

    @Test
    fun cancelEditedNewTaskAfterRotationRequiresDiscardConfirmation() {
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .perform(typeText("Unsaved after rotate"), closeSoftKeyboard())
        activityRule.scenario.recreate()
        onView(ViewMatchers.withId(R.id.btnCancelTask)).perform(click())
        onView(ViewMatchers.withText(R.string.discard_task_changes))
            .check(matches(ViewMatchers.isDisplayed()))
        onView(ViewMatchers.withText(R.string.keep_editing)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.withText("Unsaved after rotate")))
    }

    @Test
    fun backOnEditedExistingTaskWithChecklistAfterRotationRequiresDiscardConfirmation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val originalTitle = "Existing ${System.nanoTime()}"
        val editedTitle = "Edited ${System.nanoTime()}"
        runBlocking {
            TaskDatabase.getDatabase(context).taskDao().insertTask(
                Task(title = originalTitle, description = "")
            )
        }
        activityRule.scenario.recreate()
        onView(ViewMatchers.withText(originalTitle)).perform(click())
        expandAdvancedOptions()
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .perform(scrollTo(), replaceText(editedTitle), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnAddSubtask)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(R.id.editSubtaskTitle))
            .perform(scrollTo(), typeText("Step one"), closeSoftKeyboard())

        activityRule.scenario.recreate()
        pressBack()
        onView(ViewMatchers.withText(R.string.discard_task_changes))
            .check(matches(ViewMatchers.isDisplayed()))
        onView(ViewMatchers.withText(R.string.keep_editing)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .check(matches(ViewMatchers.withText(editedTitle)))
        onView(ViewMatchers.withId(R.id.editSubtaskTitle))
            .perform(scrollTo())
            .check(matches(ViewMatchers.withText("Step one")))
    }

    @Test
    fun calendarPaddingDays_showCountsAndAccessibleDescriptions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TaskDatabase.getDatabase(context)
        val locale = java.util.Locale.getDefault()
        val zone = java.time.ZoneId.systemDefault()
        val month = java.time.YearMonth.now()
        val grid = io.github.jwtiyar.simplertask.utils.TaskDateUtils.monthGridDays(month, locale)
        val leadingDate = grid.firstOrNull { java.time.YearMonth.from(it) == month.minusMonths(1) }
        val trailingDate = grid.first { java.time.YearMonth.from(it) == month.plusMonths(1) }
        val fullDateFormatter = java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d", locale)

        runBlocking {
            leadingDate?.let { date ->
                db.taskDao().insertTask(
                    Task(
                        title = "Leading pad task",
                        description = "",
                        isCompleted = true,
                        dueDateMillis = date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
                    )
                )
            }
            db.taskDao().insertTask(
                Task(
                    title = "Trailing pad task",
                    description = "",
                    isCompleted = false,
                    dueDateMillis = trailingDate.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
                )
            )
        }

        activityRule.scenario.recreate()
        onView(ViewMatchers.withId(R.id.btnOpenCalendar)).perform(click())

        leadingDate?.let { date ->
            val expectedDesc = context.getString(
                R.string.calendar_day_description,
                date.format(fullDateFormatter),
                1,
                1
            )
            onView(ViewMatchers.withContentDescription(expectedDesc))
                .check(matches(ViewMatchers.isDisplayed()))
                .check(
                    matches(
                        ViewMatchers.hasDescendant(
                            allOf(
                                ViewMatchers.withId(R.id.calendarDayCount),
                                ViewMatchers.isDisplayed(),
                                ViewMatchers.withText("1/1")
                            )
                        )
                    )
                )
        }

        val trailingDesc = context.getString(
            R.string.calendar_day_description,
            trailingDate.format(fullDateFormatter),
            1,
            0
        )
        onView(ViewMatchers.withContentDescription(trailingDesc))
            .check(matches(ViewMatchers.isDisplayed()))
            .check(
                matches(
                    ViewMatchers.hasDescendant(
                        allOf(
                            ViewMatchers.withId(R.id.calendarDayCount),
                            ViewMatchers.isDisplayed(),
                            ViewMatchers.withText("0/1")
                        )
                    )
                )
            )
    }

    @Test
    fun editOverdueRecurringTaskWithNonzeroSeconds_allowsChecklistOnlyEdit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TaskDatabase.getDatabase(context)
        val title = "Overdue rec ${System.nanoTime()}"
        val base = System.currentTimeMillis() - 3_600_000L
        val originalDueDateMillis = base - (base % 60_000L) + 27_482L
        val taskId = runBlocking {
            db.taskDao().insertTask(
                Task(
                    title = title,
                    description = "",
                    dueDateMillis = originalDueDateMillis,
                    recurrenceType = io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType.DAILY,
                    recurrenceInterval = 1
                )
            )
        }

        activityRule.scenario.recreate()
        onView(ViewMatchers.withText(title)).perform(click())
        onView(ViewMatchers.withId(R.id.btnAddSubtask)).perform(scrollTo(), click())
        onView(ViewMatchers.withId(R.id.editSubtaskTitle))
            .perform(scrollTo(), typeText("Check step"), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        var subtaskTitles: List<String> = emptyList()
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            subtaskTitles = runBlocking { db.subtaskDao().getSubtasksForTask(taskId.toInt()).map { it.title } }
            if (subtaskTitles == listOf("Check step")) break
            Thread.sleep(100)
        }
        val saved = runBlocking { db.taskDao().getTaskById(taskId) }
        assertEquals(listOf("Check step"), subtaskTitles)
        assertEquals(originalDueDateMillis, saved?.dueDateMillis)
    }

    @Test
    fun clearingRecurrenceInterval_showsValidationErrorBeforeAndAfterRotation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TaskDatabase.getDatabase(context)
        val title = "Interval check ${System.nanoTime()}"
        val taskId = runBlocking {
            db.taskDao().insertTask(
                Task(
                    title = title,
                    description = "",
                    recurrenceType = io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType.DAILY,
                    recurrenceInterval = 3
                )
            )
        }

        activityRule.scenario.recreate()
        onView(ViewMatchers.withText(title)).perform(click())
        onView(ViewMatchers.withId(R.id.editRecurrenceInterval))
            .perform(scrollTo(), replaceText(""), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editRecurrenceInterval))
            .perform(scrollTo())
            .check(matches(ViewMatchers.hasErrorText(context.getString(R.string.recurrence_interval_error))))
        assertEquals(3, runBlocking { db.taskDao().getTaskById(taskId)?.recurrenceInterval })

        activityRule.scenario.recreate()
        onView(ViewMatchers.withId(R.id.editRecurrenceInterval))
            .perform(scrollTo())
            .check(matches(ViewMatchers.withText("")))
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editRecurrenceInterval))
            .perform(scrollTo())
            .check(matches(ViewMatchers.hasErrorText(context.getString(R.string.recurrence_interval_error))))
        assertEquals(3, runBlocking { db.taskDao().getTaskById(taskId)?.recurrenceInterval })
    }

    @Test
    fun addingMultipleTasksShowsAllImmediatelyWithoutTabSwitch() {
        val first = "First task ${System.nanoTime()}"
        val second = "Second task ${System.nanoTime()}"

        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText(first), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())
        onView(ViewMatchers.withText(first)).check(matches(ViewMatchers.isDisplayed()))

        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText(second), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())
        onView(ViewMatchers.withText(second)).check(matches(ViewMatchers.isDisplayed()))
        onView(ViewMatchers.withText(first)).check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun selectingFutureDatePrefillsEditorAndShowsAddedTaskImmediately() {
        val targetDate = java.time.LocalDate.now().plusDays(3)
        val title = "Future day ${System.nanoTime()}"
        val expectedDateLabel = formatEditorDate(targetDate)

        tapDateStripDay(targetDate)
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.switchReminder))
            .perform(scrollTo())
            .check(matches(ViewMatchers.isChecked()))
        onView(ViewMatchers.withId(R.id.btnDatePicker))
            .perform(scrollTo())
            .check(matches(ViewMatchers.withText(expectedDateLabel)))
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .perform(scrollTo(), typeText(title), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        onView(ViewMatchers.withText(title)).check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun selectingEarlierDatePrefillsEditorAllowsSaveAndShowsTaskImmediately() {
        val targetDate = java.time.LocalDate.now().minusDays(2)
        val title = "Past day ${System.nanoTime()}"
        val expectedDateLabel = formatEditorDate(targetDate)

        tapDateStripDay(targetDate)
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.switchReminder))
            .perform(scrollTo())
            .check(matches(ViewMatchers.isChecked()))
        onView(ViewMatchers.withId(R.id.btnDatePicker))
            .perform(scrollTo())
            .check(matches(ViewMatchers.withText(expectedDateLabel)))
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .perform(scrollTo(), typeText(title), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        onView(ViewMatchers.withText(title)).check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun selectingEarlierDateAndClearingReminderShowsTaskInPending() {
        val targetDate = java.time.LocalDate.now().minusDays(2)
        val title = "Undated from past ${System.nanoTime()}"

        tapDateStripDay(targetDate)
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.switchReminder))
            .perform(scrollTo(), click())
        onView(ViewMatchers.withId(R.id.editTextTitle))
            .perform(scrollTo(), typeText(title), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        onView(ViewMatchers.withId(R.id.btnClearDayFilter))
            .check(matches(ViewMatchers.withEffectiveVisibility(ViewMatchers.Visibility.GONE)))
        onView(ViewMatchers.withText(title)).check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun addingTaskWhileScrolledDownRevealsNewTaskAtTop() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TaskDatabase.getDatabase(context)
        val suffix = System.nanoTime()
        runBlocking {
            repeat(20) { index ->
                db.taskDao().insertTask(Task(title = "Seed $suffix #$index", description = ""))
            }
        }
        activityRule.scenario.recreate()

        onView(allOf(ViewMatchers.withId(R.id.recyclerView), ViewMatchers.isDisplayed()))
            .perform(scrollPendingListTo(targetPosition = 18, minItemCount = 19))

        val title = "Top created $suffix"
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText(title), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        onView(allOf(ViewMatchers.withId(R.id.recyclerView), ViewMatchers.isDisplayed()))
            .perform(waitForTaskInAdapter(title))

        onView(ViewMatchers.withText(title)).check(matches(ViewMatchers.isDisplayed()))
    }

    @Test
    fun nonCreateTopInsertDoesNotYankScrolledListToTop() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TaskDatabase.getDatabase(context)
        val suffix = System.nanoTime()
        runBlocking {
            repeat(15) { index ->
                db.taskDao().insertTask(Task(title = "Seed $suffix #$index", description = ""))
            }
        }
        activityRule.scenario.recreate()

        var initialCount = 0
        var firstVisibleBefore = -1
        onView(allOf(ViewMatchers.withId(R.id.recyclerView), ViewMatchers.isDisplayed()))
            .perform(object : androidx.test.espresso.ViewAction {
                override fun getConstraints() = ViewMatchers.isAssignableFrom(androidx.recyclerview.widget.RecyclerView::class.java)
                override fun getDescription() = "Wait for seeded tasks and scroll to position 2"
                override fun perform(uiController: androidx.test.espresso.UiController, view: android.view.View) {
                    val rv = view as androidx.recyclerview.widget.RecyclerView
                    val deadline = System.currentTimeMillis() + 5_000L
                    while ((rv.adapter?.itemCount ?: 0) < 16 && System.currentTimeMillis() < deadline) {
                        uiController.loopMainThreadForAtLeast(100)
                    }
                    val lm = rv.layoutManager as androidx.recyclerview.widget.LinearLayoutManager
                    lm.scrollToPositionWithOffset(2, 0)
                    uiController.loopMainThreadUntilIdle()
                    initialCount = rv.adapter?.itemCount ?: 0
                    firstVisibleBefore = lm.findFirstVisibleItemPosition()
                }
            })
        assertEquals(16, initialCount)
        org.junit.Assert.assertTrue("Expected firstVisible >= 2 before insert, was $firstVisibleBefore", firstVisibleBefore >= 2)

        val overdueTitle = "Overdue external $suffix"
        runBlocking {
            db.taskDao().insertTask(
                Task(
                    title = overdueTitle,
                    description = "",
                    dueDateMillis = System.currentTimeMillis() - 3_600_000L
                )
            )
        }

        var overduePresent = false
        var updatedCount = 0
        var firstVisibleAfter = -1
        onView(allOf(ViewMatchers.withId(R.id.recyclerView), ViewMatchers.isDisplayed()))
            .perform(object : androidx.test.espresso.ViewAction {
                override fun getConstraints() = ViewMatchers.isAssignableFrom(androidx.recyclerview.widget.RecyclerView::class.java)
                override fun getDescription() = "Wait for non-create top insert and verify scroll position stays anchored"
                override fun perform(uiController: androidx.test.espresso.UiController, view: android.view.View) {
                    val rv = view as androidx.recyclerview.widget.RecyclerView
                    val adapter = rv.adapter as io.github.jwtiyar.simplertask.ui.adapters.TaskPagingAdapter
                    val deadline = System.currentTimeMillis() + 5_000L
                    while (System.currentTimeMillis() < deadline) {
                        overduePresent = adapter.snapshot().items.any {
                            (it as? io.github.jwtiyar.simplertask.ui.adapters.TaskListItem.Entry)?.task?.title == overdueTitle
                        }
                        if (overduePresent) break
                        uiController.loopMainThreadForAtLeast(100)
                    }
                    uiController.loopMainThreadForAtLeast(150)
                    val lm = rv.layoutManager as androidx.recyclerview.widget.LinearLayoutManager
                    updatedCount = adapter.itemCount
                    firstVisibleAfter = lm.findFirstVisibleItemPosition()
                }
            })
        org.junit.Assert.assertTrue("Expected overdue task '$overdueTitle' in adapter snapshot", overduePresent)
        assertEquals(initialCount + 2, updatedCount)
        org.junit.Assert.assertTrue(
            "Expected list not to jump to top after non-create insert, firstVisibleAfter=$firstVisibleAfter",
            firstVisibleAfter >= 2
        )
    }

    @Test
    fun addingNonTopTaskWhileScrolledDownPreservesScrollPosition() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TaskDatabase.getDatabase(context)
        val suffix = System.nanoTime()
        val overdueBase = System.currentTimeMillis() - 3_600_000L
        runBlocking {
            repeat(15) { index ->
                db.taskDao().insertTask(
                    Task(
                        title = "Overdue seed $suffix #$index",
                        description = "",
                        dueDateMillis = overdueBase + index * 1_000L
                    )
                )
            }
        }
        activityRule.scenario.recreate()

        var firstVisibleBefore = -1
        onView(allOf(ViewMatchers.withId(R.id.recyclerView), ViewMatchers.isDisplayed()))
            .perform(object : androidx.test.espresso.ViewAction {
                override fun getConstraints() = ViewMatchers.isAssignableFrom(androidx.recyclerview.widget.RecyclerView::class.java)
                override fun getDescription() = "Wait for overdue tasks and scroll to position 6"
                override fun perform(uiController: androidx.test.espresso.UiController, view: android.view.View) {
                    val rv = view as androidx.recyclerview.widget.RecyclerView
                    val deadline = System.currentTimeMillis() + 5_000L
                    while ((rv.adapter?.itemCount ?: 0) < 16 && System.currentTimeMillis() < deadline) {
                        uiController.loopMainThreadForAtLeast(100)
                    }
                    val lm = rv.layoutManager as androidx.recyclerview.widget.LinearLayoutManager
                    lm.scrollToPositionWithOffset(6, 0)
                    uiController.loopMainThreadUntilIdle()
                    firstVisibleBefore = lm.findFirstVisibleItemPosition()
                }
            })
        org.junit.Assert.assertTrue("Expected firstVisible >= 6 before insert, was $firstVisibleBefore", firstVisibleBefore >= 6)

        val title = "Bottom undated $suffix"
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText(title), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        onView(allOf(ViewMatchers.withId(R.id.recyclerView), ViewMatchers.isDisplayed()))
            .perform(waitForTaskInAdapter(title))

        var firstVisibleAfter = -1
        onView(allOf(ViewMatchers.withId(R.id.recyclerView), ViewMatchers.isDisplayed()))
            .perform(object : androidx.test.espresso.ViewAction {
                override fun getConstraints() = ViewMatchers.isAssignableFrom(androidx.recyclerview.widget.RecyclerView::class.java)
                override fun getDescription() = "Capture scroll position after non-top task creation"
                override fun perform(uiController: androidx.test.espresso.UiController, view: android.view.View) {
                    uiController.loopMainThreadForAtLeast(250)
                    val rv = view as androidx.recyclerview.widget.RecyclerView
                    val lm = rv.layoutManager as androidx.recyclerview.widget.LinearLayoutManager
                    firstVisibleAfter = lm.findFirstVisibleItemPosition()
                }
            })
        org.junit.Assert.assertTrue(
            "Expected list to preserve scroll position for non-top task creation, firstVisibleAfter=$firstVisibleAfter",
            firstVisibleAfter >= 6
        )
    }

    @Test
    fun addingExcludedTaskInFilteredViewPreservesScrollPosition() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TaskDatabase.getDatabase(context)
        val suffix = System.nanoTime()
        runBlocking {
            repeat(15) { index ->
                db.taskDao().insertTask(
                    Task(
                        title = "Starred seed $suffix #$index",
                        description = "",
                        isSaved = true
                    )
                )
            }
        }
        activityRule.scenario.recreate()
        activityRule.scenario.onActivity { activity ->
            androidx.lifecycle.ViewModelProvider(activity)[io.github.jwtiyar.simplertask.viewmodel.TaskViewModel::class.java]
                .loadTasks(io.github.jwtiyar.simplertask.viewmodel.TaskViewModel.TaskFilter.SAVED)
        }

        var firstVisibleBefore = -1
        onView(allOf(ViewMatchers.withId(R.id.recyclerView), ViewMatchers.isDisplayed()))
            .perform(object : androidx.test.espresso.ViewAction {
                override fun getConstraints() = ViewMatchers.isAssignableFrom(androidx.recyclerview.widget.RecyclerView::class.java)
                override fun getDescription() = "Wait for starred tasks and scroll to position 6"
                override fun perform(uiController: androidx.test.espresso.UiController, view: android.view.View) {
                    val rv = view as androidx.recyclerview.widget.RecyclerView
                    val deadline = System.currentTimeMillis() + 5_000L
                    while ((rv.adapter?.itemCount ?: 0) < 15 && System.currentTimeMillis() < deadline) {
                        uiController.loopMainThreadForAtLeast(100)
                    }
                    val lm = rv.layoutManager as androidx.recyclerview.widget.LinearLayoutManager
                    lm.scrollToPositionWithOffset(6, 0)
                    uiController.loopMainThreadUntilIdle()
                    firstVisibleBefore = lm.findFirstVisibleItemPosition()
                }
            })
        org.junit.Assert.assertTrue("Expected firstVisible >= 6 before insert, was $firstVisibleBefore", firstVisibleBefore >= 6)

        val title = "Unstarred $suffix"
        onView(ViewMatchers.withId(R.id.fabAddTask)).perform(click())
        onView(ViewMatchers.withId(R.id.editTextTitle)).perform(typeText(title), closeSoftKeyboard())
        onView(ViewMatchers.withId(R.id.btnSaveTask)).perform(click())

        var inserted = false
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            inserted = runBlocking { db.taskDao().getAllTasksForBackup().any { it.title == title } }
            if (inserted) break
            Thread.sleep(100)
        }
        org.junit.Assert.assertTrue("Expected task '$title' to be persisted", inserted)

        var firstVisibleAfter = -1
        onView(allOf(ViewMatchers.withId(R.id.recyclerView), ViewMatchers.isDisplayed()))
            .perform(object : androidx.test.espresso.ViewAction {
                override fun getConstraints() = ViewMatchers.isAssignableFrom(androidx.recyclerview.widget.RecyclerView::class.java)
                override fun getDescription() = "Capture scroll position after filtered-out task creation"
                override fun perform(uiController: androidx.test.espresso.UiController, view: android.view.View) {
                    uiController.loopMainThreadForAtLeast(300)
                    val rv = view as androidx.recyclerview.widget.RecyclerView
                    val lm = rv.layoutManager as androidx.recyclerview.widget.LinearLayoutManager
                    firstVisibleAfter = lm.findFirstVisibleItemPosition()
                }
            })
        org.junit.Assert.assertTrue(
            "Expected list to preserve scroll position for excluded task creation, firstVisibleAfter=$firstVisibleAfter",
            firstVisibleAfter >= 6
        )
    }

    private fun waitForTaskInAdapter(title: String): androidx.test.espresso.ViewAction =
        object : androidx.test.espresso.ViewAction {
            override fun getConstraints() = ViewMatchers.isAssignableFrom(androidx.recyclerview.widget.RecyclerView::class.java)
            override fun getDescription() = "Wait for task '$title' to appear in adapter snapshot"
            override fun perform(uiController: androidx.test.espresso.UiController, view: android.view.View) {
                val rv = view as androidx.recyclerview.widget.RecyclerView
                val adapter = rv.adapter as io.github.jwtiyar.simplertask.ui.adapters.TaskPagingAdapter
                val deadline = System.currentTimeMillis() + 5_000L
                while (System.currentTimeMillis() < deadline) {
                    val found = adapter.snapshot().items.any {
                        (it as? io.github.jwtiyar.simplertask.ui.adapters.TaskListItem.Entry)?.task?.title == title
                    }
                    if (found) break
                    uiController.loopMainThreadForAtLeast(100)
                }
                uiController.loopMainThreadForAtLeast(150)
            }
        }

    private fun scrollPendingListTo(targetPosition: Int, minItemCount: Int): androidx.test.espresso.ViewAction =
        object : androidx.test.espresso.ViewAction {
            override fun getConstraints() = ViewMatchers.isAssignableFrom(androidx.recyclerview.widget.RecyclerView::class.java)
            override fun getDescription() = "Scroll pending list to position $targetPosition"
            override fun perform(uiController: androidx.test.espresso.UiController, view: android.view.View) {
                val rv = view as androidx.recyclerview.widget.RecyclerView
                val deadline = System.currentTimeMillis() + 5_000L
                while ((rv.adapter?.itemCount ?: 0) < minItemCount && System.currentTimeMillis() < deadline) {
                    uiController.loopMainThreadForAtLeast(100)
                }
                val lm = rv.layoutManager as androidx.recyclerview.widget.LinearLayoutManager
                lm.scrollToPositionWithOffset(targetPosition, 0)
                uiController.loopMainThreadUntilIdle()
            }
        }

    private fun tapDateStripDay(date: java.time.LocalDate) {
        val locale = java.util.Locale.getDefault()
        val label = date.format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d", locale))
        val targetPosition = java.time.temporal.ChronoUnit.DAYS.between(
            java.time.LocalDate.now().minusDays(io.github.jwtiyar.simplertask.utils.TaskDateUtils.STRIP_DAYS_BEFORE),
            date
        ).toInt()
        onView(ViewMatchers.withId(R.id.weekStripRecyclerView)).perform(
            object : androidx.test.espresso.ViewAction {
                override fun getConstraints() = ViewMatchers.isAssignableFrom(androidx.recyclerview.widget.RecyclerView::class.java)
                override fun getDescription() = "Scroll date strip to position $targetPosition"
                override fun perform(uiController: androidx.test.espresso.UiController, view: android.view.View) {
                    val rv = view as androidx.recyclerview.widget.RecyclerView
                    val lm = rv.layoutManager as androidx.recyclerview.widget.LinearLayoutManager
                    val itemWidth = (52 * view.resources.displayMetrics.density).toInt()
                    val offset = ((rv.width - itemWidth) / 2).coerceAtLeast(0)
                    lm.scrollToPositionWithOffset(targetPosition, offset)
                    uiController.loopMainThreadUntilIdle()
                }
            }
        )
        onView(ViewMatchers.withContentDescription(containsString(label))).perform(click())
    }

    private fun formatEditorDate(date: java.time.LocalDate): String {
        val utcMillis = date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        return java.text.SimpleDateFormat("MMM dd, yyyy", java.util.Locale.getDefault()).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(java.util.Date(utcMillis))
    }
}
