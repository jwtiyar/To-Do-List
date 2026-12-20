package io.github.jwtiyar.simplertask.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.scopes.ActivityScoped
import io.github.jwtiyar.simplertask.MainActivity
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.databinding.ActivityMainBinding
import io.github.jwtiyar.simplertask.databinding.ItemWeekDayBinding
import io.github.jwtiyar.simplertask.ui.dialogs.CalendarDialog
import io.github.jwtiyar.simplertask.utils.TaskDateUtils
import io.github.jwtiyar.simplertask.utils.WeekDayState
import io.github.jwtiyar.simplertask.viewmodel.TaskViewModel
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Drives the Today dashboard: daily progress, the scrollable 61-day date strip (±30 days)
 * and the calendar entry. Selecting a day puts the task list into local day browsing; tapping
 * the selected day again returns to the regular list.
 */
@ActivityScoped
class TodayDashboardDelegate @Inject constructor() {
    private lateinit var activity: MainActivity
    private lateinit var binding: ActivityMainBinding
    private lateinit var viewModel: TaskViewModel
    private lateinit var dateStripAdapter: DateStripAdapter
    private var itemWidthPx: Int = 0
    private var hasPositionedInitial = false
    private var lastSelectedDay: LocalDate? = null
    private var lastStripFirstDate: LocalDate? = null

    private val locale: Locale get() = Locale.getDefault()
    private val monthFormatter: DateTimeFormatter get() = DateTimeFormatter.ofPattern("MMM", locale)
    private val weekDayFormatter: DateTimeFormatter get() = DateTimeFormatter.ofPattern("EEE", locale)
    private val fullDateFormatter: DateTimeFormatter get() = DateTimeFormatter.ofPattern("EEE, MMM d", locale)

    fun attach(activity: MainActivity, binding: ActivityMainBinding) {
        this.activity = activity
        this.binding = binding
        this.viewModel = ViewModelProvider(activity)[TaskViewModel::class.java]
        this.itemWidthPx = (52 * activity.resources.displayMetrics.density).toInt()
    }

    fun setup() {
        val dashboard = binding.todayDashboard
        hasPositionedInitial = false
        lastSelectedDay = null
        lastStripFirstDate = null
        dateStripAdapter = DateStripAdapter { date ->
            val current = viewModel.selectedDay.value
            viewModel.selectDay(if (current == date) null else date)
        }
        dashboard.weekStripRecyclerView.apply {
            layoutManager = LinearLayoutManager(activity, LinearLayoutManager.HORIZONTAL, false)
            adapter = dateStripAdapter
            itemAnimator = null
        }
        dashboard.btnOpenCalendar.setOnClickListener { CalendarDialog(activity, viewModel).show() }
        dashboard.btnClearDayFilter.setOnClickListener { viewModel.selectDay(null) }

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        viewModel.dashboardState,
                        viewModel.uiState.map { it.currentFilter }
                    ) { state, filter -> state to filter }
                        .collect { (state, filter) ->
                            val visible = filter == TaskViewModel.TaskFilter.PENDING ||
                                filter == TaskViewModel.TaskFilter.COMPLETED ||
                                filter == TaskViewModel.TaskFilter.ALL
                            dashboard.root.visibility = if (visible) View.VISIBLE else View.GONE
                            if (visible) render(state)
                        }
                }
                val clockChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
                launch {
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(context: Context?, intent: Intent?) {
                            viewModel.refreshToday()
                            clockChanges.tryEmit(Unit)
                        }
                    }
                    val filter = IntentFilter().apply {
                        addAction(Intent.ACTION_DATE_CHANGED)
                        addAction(Intent.ACTION_TIME_CHANGED)
                        addAction(Intent.ACTION_TIMEZONE_CHANGED)
                    }
                    ContextCompat.registerReceiver(activity, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                    try {
                        awaitCancellation()
                    } finally {
                        activity.unregisterReceiver(receiver)
                    }
                }
                launch {
                    merge(flowOf(Unit), clockChanges).collectLatest {
                        while (true) {
                            delay(TaskDateUtils.millisUntilNextMidnight() + 50L)
                            viewModel.refreshToday()
                        }
                    }
                }
            }
        }
    }

    private fun render(state: TaskViewModel.DashboardState) {
        val dashboard = binding.todayDashboard
        val summary = state.todaySummary

        dashboard.todayProgressText.text = if (summary.total == 0) {
            activity.getString(R.string.today_progress_none)
        } else {
            activity.getString(R.string.today_progress, summary.completed, summary.total)
        }
        dashboard.todayProgressBar.progress = (summary.progress * 100).roundToInt()
        dashboard.todayProgressBar.contentDescription = activity.getString(
            R.string.today_progress_description,
            summary.completed,
            summary.total
        )

        if (state.overdueCount > 0) {
            dashboard.overdueText.visibility = View.VISIBLE
            dashboard.overdueText.text = activity.getString(R.string.overdue_badge, state.overdueCount)
            dashboard.overdueText.contentDescription =
                activity.getString(R.string.overdue_badge_description, state.overdueCount)
        } else {
            dashboard.overdueText.visibility = View.GONE
        }

        dashboard.btnClearDayFilter.visibility =
            if (state.selectedDay != null) View.VISIBLE else View.GONE

        val days = state.weekDays
        val stripFirstDate = days.firstOrNull()?.date
        val needsInitialCenter = !hasPositionedInitial || lastStripFirstDate != stripFirstDate
        val selectionChanged = state.selectedDay != lastSelectedDay
        val previousSelected = state.selectedDay
        dateStripAdapter.submitList(days) {
            if (days.isEmpty()) return@submitList
            val recyclerView = dashboard.weekStripRecyclerView
            if (needsInitialCenter) {
                centerOnDate(recyclerView, days, previousSelected ?: state.today)
                hasPositionedInitial = true
            } else if (selectionChanged) {
                centerOnDate(
                    recyclerView = recyclerView,
                    days = days,
                    targetDate = previousSelected ?: state.today,
                    onlyIfOutsideVisible = true
                )
            }
            lastSelectedDay = previousSelected
            lastStripFirstDate = stripFirstDate
        }
    }

    private fun centerOnDate(
        recyclerView: RecyclerView,
        days: List<WeekDayState>,
        targetDate: LocalDate,
        onlyIfOutsideVisible: Boolean = false
    ) {
        val index = days.indexOfFirst { it.date == targetDate }
        if (index < 0) return
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
        if (onlyIfOutsideVisible) {
            val firstVisible = layoutManager.findFirstCompletelyVisibleItemPosition()
            val lastVisible = layoutManager.findLastCompletelyVisibleItemPosition()
            if (firstVisible != RecyclerView.NO_POSITION && index in firstVisible..lastVisible) {
                return
            }
        }
        recyclerView.post {
            val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return@post
            val offset = ((recyclerView.width - itemWidthPx) / 2).coerceAtLeast(0)
            lm.scrollToPositionWithOffset(index, offset)
        }
    }

    private inner class DateStripAdapter(
        private val onDayClick: (LocalDate) -> Unit
    ) : ListAdapter<WeekDayState, DateStripAdapter.DayVH>(DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayVH =
            DayVH(ItemWeekDayBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: DayVH, position: Int) {
            holder.bind(getItem(position), position)
        }

        inner class DayVH(private val item: ItemWeekDayBinding) : RecyclerView.ViewHolder(item.root) {
            fun bind(day: WeekDayState, position: Int) {
                val root = item.root
                val primary = MaterialColors.getColor(root, com.google.android.material.R.attr.colorPrimary)
                val onPrimary = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnPrimary)
                val todayContainer = MaterialColors.getColor(
                    root,
                    com.google.android.material.R.attr.colorSecondaryContainer
                )
                val onTodayContainer = MaterialColors.getColor(
                    root,
                    com.google.android.material.R.attr.colorOnSecondaryContainer
                )
                val onSurface = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurface)
                val onSurfaceVariant = MaterialColors.getColor(
                    root,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )

                val showMonth = day.date.dayOfMonth == 1 || position == 0
                item.weekDayMonth.text = day.date.format(monthFormatter)
                item.weekDayMonth.visibility = if (showMonth) View.VISIBLE else View.INVISIBLE
                item.weekDayMonth.setTextColor(if (day.isSelected) primary else onSurfaceVariant)

                item.weekDayName.text = day.date.format(weekDayFormatter)
                item.weekDayNumber.text = day.date.dayOfMonth.toString()

                val numberBackground = when {
                    day.isSelected -> GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(primary)
                    }
                    day.isToday -> GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(todayContainer)
                    }
                    else -> null
                }
                item.weekDayNumber.background = numberBackground
                item.weekDayNumber.setTextColor(
                    when {
                        day.isSelected -> onPrimary
                        day.isToday -> onTodayContainer
                        else -> onSurface
                    }
                )
                item.weekDayName.setTextColor(if (day.isSelected) primary else onSurfaceVariant)

                item.weekDayDot.visibility = if (day.summary.hasTasks) View.VISIBLE else View.INVISIBLE
                item.weekDayDot.backgroundTintList = ColorStateList.valueOf(
                    if (day.summary.isComplete) onSurfaceVariant else primary
                )

                root.isSelected = day.isSelected
                root.contentDescription = activity.getString(
                    R.string.week_day_description,
                    day.date.format(fullDateFormatter),
                    day.summary.total,
                    day.summary.completed
                )
                root.setOnClickListener { onDayClick(day.date) }
            }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<WeekDayState>() {
            override fun areItemsTheSame(oldItem: WeekDayState, newItem: WeekDayState): Boolean =
                oldItem.date == newItem.date

            override fun areContentsTheSame(oldItem: WeekDayState, newItem: WeekDayState): Boolean =
                oldItem == newItem
        }
    }
}
