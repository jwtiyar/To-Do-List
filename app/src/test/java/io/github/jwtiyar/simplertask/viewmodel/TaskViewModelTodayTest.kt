package io.github.jwtiyar.simplertask.viewmodel

import android.app.Application
import android.appwidget.AppWidgetManager
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.paging.PagingData
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.data.local.TaskDatabase
import io.github.jwtiyar.simplertask.data.local.dao.CompletionSnapshot
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.repository.TaskRepository
import io.github.jwtiyar.simplertask.task.TaskLifecycle
import io.github.jwtiyar.simplertask.ui.UiEvent
import io.github.jwtiyar.simplertask.utils.TaskDateUtils
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class TaskViewModelTodayTest {

    @get:Rule
    val instantExecutorRule = InstantTaskExecutorRule()

    private lateinit var repository: TaskRepository
    private lateinit var taskLifecycle: TaskLifecycle
    private lateinit var application: Application
    private lateinit var viewModel: TaskViewModel
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        repository = mockk(relaxed = true)
        taskLifecycle = mockk(relaxed = true)
        application = mockk(relaxed = true)
        every { application.getString(any()) } returns ""
        every { application.getString(any(), *anyVararg()) } returns ""
        every { repository.getPendingTasksCount() } returns flowOf(0)
        every { repository.getCompletedTasksCount() } returns flowOf(0)
        every { repository.getSavedTasksCount() } returns flowOf(0)
        every { repository.getArchivedTasksCount() } returns flowOf(0)
        every { repository.getRecurringTasksCount() } returns flowOf(0)
        every { repository.getAllCategories() } returns flowOf(emptyList())
        mockkObject(io.github.jwtiyar.simplertask.widget.TaskWidgetProvider)
        every { io.github.jwtiyar.simplertask.widget.TaskWidgetProvider.updateAllWidgets(any()) } just Runs
        mockkStatic(AppWidgetManager::class)
        every { AppWidgetManager.getInstance(any()) } returns mockk(relaxed = true)
        viewModel = TaskViewModel(repository, application, taskLifecycle)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkObject(io.github.jwtiyar.simplertask.widget.TaskWidgetProvider)
        unmockkStatic(AppWidgetManager::class)
    }

    @Test
    fun selectDay_updatesSelectedDayAndNullClearsIt() = runTest {
        val day = LocalDate.of(2026, 12, 21)

        viewModel.selectDay(day)
        assertEquals(day, viewModel.selectedDay.value)

        viewModel.selectDay(null)
        assertNull(viewModel.selectedDay.value)
    }

    @Test
    fun getPagedTasksForDay_usesLocalDayBoundsAndTabFilter() = runTest {
        val day = LocalDate.of(2026, 12, 21)
        val bounds = TaskDateUtils.dayBounds(day)
        every { repository.pageTasksForDay(bounds.startInclusive, bounds.endExclusive, any()) } returns flowOf(PagingData.empty<Task>())

        viewModel.getPagedTasksForDay(day, TaskViewModel.TaskFilter.ALL).first()
        viewModel.getPagedTasksForDay(day, TaskViewModel.TaskFilter.PENDING).first()
        viewModel.getPagedTasksForDay(day, TaskViewModel.TaskFilter.COMPLETED).first()

        verify { repository.pageTasksForDay(bounds.startInclusive, bounds.endExclusive, TaskRepository.TaskScope.ALL) }
        verify { repository.pageTasksForDay(bounds.startInclusive, bounds.endExclusive, TaskRepository.TaskScope.PENDING) }
        verify { repository.pageTasksForDay(bounds.startInclusive, bounds.endExclusive, TaskRepository.TaskScope.COMPLETED) }
    }

    @Test
    fun observeMonthSummaries_coversAdjacentMonthPaddingDays() = runTest {
        val zone = ZoneId.systemDefault()
        val locale = Locale.US
        val month = YearMonth.of(2026, 12)
        val grid = TaskDateUtils.monthGridDays(month, locale)
        val leadingDay = grid.first()
        val inMonthDay = LocalDate.of(2026, 12, 21)
        val trailingDay = grid.last()
        assertTrue(YearMonth.from(leadingDay) != month)
        assertTrue(YearMonth.from(trailingDay) != month)

        val bounds = TaskDateUtils.monthGridBounds(month, locale)
        val tasks = listOf(
            Task(id = 1, title = "Leading", description = "", isCompleted = true, dueDateMillis = leadingDay.atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()),
            Task(id = 2, title = "Pay bills", description = "", dueDateMillis = inMonthDay.atTime(LocalTime.of(10, 0)).atZone(zone).toInstant().toEpochMilli()),
            Task(id = 3, title = "Trailing", description = "", dueDateMillis = trailingDay.atTime(LocalTime.of(11, 0)).atZone(zone).toInstant().toEpochMilli())
        )
        every { repository.observeTasksBetween(bounds.startInclusive, bounds.endExclusive) } returns flowOf(tasks)

        val summaries = viewModel.observeMonthSummaries(month, locale).first()

        assertEquals(1, summaries[leadingDay]?.total)
        assertEquals(1, summaries[leadingDay]?.completed)
        assertEquals(1, summaries[inMonthDay]?.total)
        assertEquals(0, summaries[inMonthDay]?.completed)
        assertEquals(1, summaries[trailingDay]?.total)
        assertEquals(0, summaries[trailingDay]?.completed)
    }

    @Test
    fun resetAllTasks_undoActionRestoresSnapshot() = runTest {
        val snapshot = CompletionSnapshot(taskIds = listOf(5), subtaskIds = listOf(8))
        coEvery { taskLifecycle.resetCompleted() } returns snapshot
        val events = mutableListOf<UiEvent>()
        val job = CoroutineScope(UnconfinedTestDispatcher(testScheduler)).launch {
            viewModel.events.collect { events.add(it) }
        }

        viewModel.resetAllTasks()
        advanceUntilIdle()

        val snackbar = events.filterIsInstance<UiEvent.ShowSnackbar>().firstOrNull()
        assertTrue(snackbar?.action != null)
        snackbar?.action?.invoke()
        advanceUntilIdle()

        coVerify { taskLifecycle.undoResetCompleted(snapshot) }
        job.cancel()
    }

    @Test
    fun createTaskWithSubtasks_delegatesToLifecycleAndToast() = runTest {
        val task = Task(title = "Trip", description = "")
        val subtasks = listOf(
            io.github.jwtiyar.simplertask.data.local.entity.Subtask(taskId = 0, title = "Pack", sortOrder = 0)
        )
        coEvery { taskLifecycle.createWithSubtasks(task, subtasks) } returns task.copy(id = 3)

        val events = mutableListOf<UiEvent>()
        val job = CoroutineScope(UnconfinedTestDispatcher(testScheduler)).launch {
            viewModel.events.collect { events.add(it) }
        }

        val saved = viewModel.createTaskWithSubtasks(task, subtasks)
        advanceUntilIdle()

        assertTrue(saved)
        coVerify { taskLifecycle.createWithSubtasks(task, subtasks) }
        assertTrue(events.any { it is UiEvent.ShowToast })
        job.cancel()
    }

    @Test
    fun saveTaskWithSubtasks_returnsFalseWhenPersistenceFails() = runTest {
        val task = Task(id = 4, title = "Trip", description = "")
        coEvery { taskLifecycle.saveWithSubtasks(task, emptyList()) } returns false
        every { application.getString(any(), *anyVararg()) } returns "Failed"

        val saved = viewModel.saveTaskWithSubtasks(task, emptyList())

        assertEquals(false, saved)
    }
}
