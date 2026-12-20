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
        assertTrue(events.any { it == UiEvent.TaskCreated(3) })
        assertTrue(events.any { it is UiEvent.ShowToast })
        job.cancel()
    }

    @Test
    fun createTask_emitsTaskCreatedOnSuccessAndNotOnFailure() = runTest {
        val task = Task(title = "Created", description = "")
        val events = mutableListOf<UiEvent>()
        val job = CoroutineScope(UnconfinedTestDispatcher(testScheduler)).launch {
            viewModel.events.collect { events.add(it) }
        }

        coEvery { taskLifecycle.create(task) } returns task.copy(id = 9)
        assertTrue(viewModel.createTask(task))
        advanceUntilIdle()
        assertTrue(events.any { it == UiEvent.TaskCreated(9) })

        events.clear()
        coEvery { taskLifecycle.create(task) } throws IllegalStateException("boom")
        assertEquals(false, viewModel.createTask(task))
        advanceUntilIdle()
        assertTrue(events.none { it is UiEvent.TaskCreated })
        assertTrue(events.any { it is UiEvent.ShowSnackbar })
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

    @Test
    fun refreshToday_recomputesDashboardAcrossMidnightWeekBoundaryAndTimezoneChange() = runTest {
        val utc = ZoneId.of("UTC")
        val ny = ZoneId.of("America/New_York")
        val sat = LocalDate.of(2026, 12, 19)
        val sun = LocalDate.of(2026, 12, 20)

        val satDay = TaskDateUtils.dayBounds(sat, utc)
        val sunUtcDay = TaskDateUtils.dayBounds(sun, utc)
        val sunNyDay = TaskDateUtils.dayBounds(sun, ny)
        val satStrip = TaskDateUtils.dateStripBounds(sat, zone = utc)
        val sunUtcStrip = TaskDateUtils.dateStripBounds(sun, zone = utc)
        val sunNyStrip = TaskDateUtils.dateStripBounds(sun, zone = ny)

        every { repository.observeDayCounts(any(), any()) } returns flowOf(io.github.jwtiyar.simplertask.data.local.dao.DayCounts(0, 0))
        every { repository.observeOverdueCount(any()) } returns flowOf(0)
        every { repository.observeTasksBetween(any(), any()) } returns flowOf(emptyList())

        val job = CoroutineScope(UnconfinedTestDispatcher(testScheduler)).launch {
            viewModel.dashboardState.collect {}
        }

        viewModel.refreshToday(sat, utc)
        advanceUntilIdle()
        assertEquals(sat, viewModel.dashboardState.value.today)
        assertEquals(61, viewModel.dashboardState.value.weekDays.size)
        verify { repository.observeDayCounts(satDay.startInclusive, satDay.endExclusive) }
        verify { repository.observeOverdueCount(satDay.startInclusive) }
        verify { repository.observeTasksBetween(satStrip.startInclusive, satStrip.endExclusive) }

        viewModel.refreshToday(sun, utc)
        advanceUntilIdle()
        assertEquals(sun, viewModel.dashboardState.value.today)
        assertEquals(61, viewModel.dashboardState.value.weekDays.size)
        assertTrue(viewModel.dashboardState.value.weekDays.any { it.date == sun && it.isToday })
        verify { repository.observeDayCounts(sunUtcDay.startInclusive, sunUtcDay.endExclusive) }
        verify { repository.observeOverdueCount(sunUtcDay.startInclusive) }
        verify { repository.observeTasksBetween(sunUtcStrip.startInclusive, sunUtcStrip.endExclusive) }

        viewModel.refreshToday(sun, ny)
        advanceUntilIdle()
        verify { repository.observeDayCounts(sunNyDay.startInclusive, sunNyDay.endExclusive) }
        verify { repository.observeOverdueCount(sunNyDay.startInclusive) }
        verify { repository.observeTasksBetween(sunNyStrip.startInclusive, sunNyStrip.endExclusive) }

        job.cancel()
    }

    @Test
    fun deleteTaskForUndo_returnsSnapshotAndRestoreDelegatesToLifecycle() = runTest {
        val task = Task(id = 42, title = "Groceries", description = "")
        val subtasks = listOf(
            io.github.jwtiyar.simplertask.data.local.entity.Subtask(id = 1, taskId = 42, title = "Milk", sortOrder = 0)
        )
        val snapshot = io.github.jwtiyar.simplertask.task.TaskLifecycle.DeletedTask(task, subtasks)
        coEvery { taskLifecycle.delete(42L) } returns snapshot

        val deleted = viewModel.deleteTaskForUndo(task)
        assertEquals(snapshot, deleted)

        viewModel.restoreDeletedTask(deleted!!)
        advanceUntilIdle()
        coVerify { taskLifecycle.restore(snapshot) }
    }

    @Test
    fun dayAndCalendarFlows_recomputeBoundsWhenTimezoneChanges() = runTest {
        val utc = ZoneId.of("UTC")
        val ny = ZoneId.of("America/New_York")
        val day = LocalDate.of(2026, 12, 20)
        val month = YearMonth.of(2026, 12)
        val crossMidnightDue = java.time.ZonedDateTime.of(day, LocalTime.of(2, 0), utc).toInstant().toEpochMilli()
        val task = Task(id = 7, title = "Late UTC", description = "", dueDateMillis = crossMidnightDue)

        val utcDayBounds = TaskDateUtils.dayBounds(day, utc)
        val nyDayBounds = TaskDateUtils.dayBounds(day, ny)
        val utcGridBounds = TaskDateUtils.monthGridBounds(month, Locale.US, utc)
        val nyGridBounds = TaskDateUtils.monthGridBounds(month, Locale.US, ny)

        every { repository.pageTasksForDay(any(), any(), any()) } returns flowOf(PagingData.empty())
        every { repository.observeTasksBetween(any(), any()) } returns flowOf(listOf(task))

        val dayEmissions = mutableListOf<PagingData<Task>>()
        val summaryEmissions = mutableListOf<Map<LocalDate, io.github.jwtiyar.simplertask.utils.DaySummary>>()
        val dayJob = CoroutineScope(UnconfinedTestDispatcher(testScheduler)).launch {
            viewModel.getPagedTasksForDay(day, TaskViewModel.TaskFilter.PENDING).collect { dayEmissions.add(it) }
        }
        val calJob = CoroutineScope(UnconfinedTestDispatcher(testScheduler)).launch {
            viewModel.observeMonthSummaries(month, Locale.US).collect { summaryEmissions.add(it) }
        }

        viewModel.refreshToday(day, utc)
        advanceUntilIdle()
        verify { repository.pageTasksForDay(utcDayBounds.startInclusive, utcDayBounds.endExclusive, TaskRepository.TaskScope.PENDING) }
        verify { repository.observeTasksBetween(utcGridBounds.startInclusive, utcGridBounds.endExclusive) }
        assertEquals(1, summaryEmissions.last()[LocalDate.of(2026, 12, 20)]?.total)
        assertNull(summaryEmissions.last()[LocalDate.of(2026, 12, 19)])

        viewModel.refreshToday(day, ny)
        advanceUntilIdle()
        verify { repository.pageTasksForDay(nyDayBounds.startInclusive, nyDayBounds.endExclusive, TaskRepository.TaskScope.PENDING) }
        verify { repository.observeTasksBetween(nyGridBounds.startInclusive, nyGridBounds.endExclusive) }
        assertEquals(1, summaryEmissions.last()[LocalDate.of(2026, 12, 19)]?.total)
        assertNull(summaryEmissions.last()[LocalDate.of(2026, 12, 20)])

        dayJob.cancel()
        calJob.cancel()
    }

    @Test
    fun dashboardState_recentersStripWhenSelectedDayIsOutsideThirtyDayWindow() = runTest {
        val utc = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 20)
        val farFuture = today.plusDays(45)
        val farBounds = TaskDateUtils.dateStripBounds(farFuture, zone = utc)

        every { repository.observeDayCounts(any(), any()) } returns flowOf(io.github.jwtiyar.simplertask.data.local.dao.DayCounts(0, 0))
        every { repository.observeOverdueCount(any()) } returns flowOf(0)
        every { repository.observeTasksBetween(any(), any()) } returns flowOf(emptyList())

        val job = CoroutineScope(UnconfinedTestDispatcher(testScheduler)).launch {
            viewModel.dashboardState.collect {}
        }

        viewModel.refreshToday(today, utc)
        viewModel.selectDay(farFuture)
        advanceUntilIdle()

        val days = viewModel.dashboardState.value.weekDays
        assertEquals(61, days.size)
        assertEquals(farFuture, days[30].date)
        assertTrue(days[30].isSelected)
        verify { repository.observeTasksBetween(farBounds.startInclusive, farBounds.endExclusive) }

        job.cancel()
    }

    @Test
    fun alignSelectedDayAfterCreate_matchesSwitchesOrClears() = runTest {
        val utc = ZoneId.of("UTC")
        val day1 = LocalDate.of(2026, 12, 18)
        val day2 = LocalDate.of(2026, 12, 25)
        val day1Millis = day1.atTime(9, 0).atZone(utc).toInstant().toEpochMilli()
        val day2Millis = day2.atTime(10, 0).atZone(utc).toInstant().toEpochMilli()

        viewModel.selectDay(day1)
        viewModel.alignSelectedDayAfterCreate(Task(title = "Same day", description = "", dueDateMillis = day1Millis), utc)
        assertEquals(day1, viewModel.selectedDay.value)

        viewModel.alignSelectedDayAfterCreate(Task(title = "Moved day", description = "", dueDateMillis = day2Millis), utc)
        assertEquals(day2, viewModel.selectedDay.value)

        viewModel.alignSelectedDayAfterCreate(Task(title = "No date", description = "", dueDateMillis = null), utc)
        assertNull(viewModel.selectedDay.value)
    }

    @Test
    fun isTaskFirstInList_returnsTrueOnlyWhenTaskSortsFirstForActiveFilterOrDay() = runTest {
        val utc = ZoneId.of("UTC")
        val day = LocalDate.of(2026, 12, 20)
        val bounds = TaskDateUtils.dayBounds(day, utc)
        viewModel.refreshToday(day, utc)

        assertEquals(false, viewModel.isTaskFirstInList(0, TaskViewModel.TaskFilter.PENDING, TaskViewModel.SortBy.DATE, null))

        coEvery { repository.getFirstTaskId(TaskRepository.TaskScope.PENDING, TaskRepository.TaskOrder.DATE, null) } returns 15
        assertTrue(viewModel.isTaskFirstInList(15, TaskViewModel.TaskFilter.PENDING, TaskViewModel.SortBy.DATE, null))
        assertEquals(false, viewModel.isTaskFirstInList(16, TaskViewModel.TaskFilter.PENDING, TaskViewModel.SortBy.DATE, null))

        coEvery { repository.getFirstTaskId(TaskRepository.TaskScope.SAVED, TaskRepository.TaskOrder.DATE, null) } returns null
        assertEquals(false, viewModel.isTaskFirstInList(15, TaskViewModel.TaskFilter.SAVED, TaskViewModel.SortBy.DATE, null))

        coEvery { repository.getFirstTaskIdForDay(bounds.startInclusive, bounds.endExclusive, TaskRepository.TaskScope.PENDING) } returns 21
        assertTrue(viewModel.isTaskFirstInList(21, TaskViewModel.TaskFilter.PENDING, TaskViewModel.SortBy.DATE, day))
        assertEquals(false, viewModel.isTaskFirstInList(22, TaskViewModel.TaskFilter.PENDING, TaskViewModel.SortBy.DATE, day))
    }
}
