package io.github.jwtiyar.simplertask.ui.dialogs

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.jwtiyar.simplertask.MainActivity
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.databinding.DialogCalendarBinding
import io.github.jwtiyar.simplertask.databinding.ItemCalendarDayBinding
import io.github.jwtiyar.simplertask.utils.DaySummary
import io.github.jwtiyar.simplertask.utils.TaskDateUtils
import io.github.jwtiyar.simplertask.viewmodel.TaskViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Month calendar for local day browsing. Day boundaries use [TaskDateUtils] local dates,
 * and each cell announces its task and completion counts for accessibility.
 */
class CalendarDialog(
    private val activity: MainActivity,
    private val viewModel: TaskViewModel
) {
    private val locale: Locale = Locale.getDefault()
    private val monthTitleFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
    private val dayNameFormatter = DateTimeFormatter.ofPattern("EE", locale)
    private val fullDateFormatter = DateTimeFormatter.ofPattern("EEEE, MMMM d", locale)
    private var month: YearMonth = YearMonth.now()
    private var collectJob: Job? = null

    fun show() {
        val binding = DialogCalendarBinding.inflate(LayoutInflater.from(activity))
        var dialog: androidx.appcompat.app.AlertDialog? = null
        val adapter = CalendarDayAdapter { date ->
            viewModel.selectDay(date)
            dialog?.dismiss()
        }

        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.calendar_title)
            .setView(binding.root)
            .create()

        binding.calendarWeekHeader.removeAllViews()
        TaskDateUtils.weekDays(LocalDate.now(), locale).forEach { date ->
            val header = TextView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                gravity = Gravity.CENTER
                text = date.format(dayNameFormatter)
                textSize = 12f
                setTextColor(
                    MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorOnSurfaceVariant)
                )
            }
            binding.calendarWeekHeader.addView(header)
        }

        binding.calendarGrid.layoutManager = GridLayoutManager(activity, 7)
        binding.calendarGrid.adapter = adapter
        binding.calendarGrid.isNestedScrollingEnabled = false

        fun renderHeader() {
            binding.txtMonthTitle.text = month.format(monthTitleFormatter)
        }

        fun loadMonth() {
            renderHeader()
            collectJob?.cancel()
            collectJob = activity.lifecycleScope.launch {
                viewModel.observeMonthSummaries(month, locale).collectLatest { summaries ->
                    adapter.submit(month, summaries)
                }
            }
        }

        binding.btnPrevMonth.setOnClickListener {
            month = month.minusMonths(1)
            loadMonth()
        }
        binding.btnNextMonth.setOnClickListener {
            month = month.plusMonths(1)
            loadMonth()
        }
        binding.btnCalendarToday.setOnClickListener {
            viewModel.selectDay(LocalDate.now())
            dialog?.dismiss()
        }
        binding.btnCalendarShowAll.setOnClickListener {
            viewModel.selectDay(null)
            dialog?.dismiss()
        }
        dialog?.setOnDismissListener { collectJob?.cancel(); collectJob = null }

        loadMonth()
        dialog?.show()
    }

    private inner class CalendarDayAdapter(
        private val onDayClick: (LocalDate) -> Unit
    ) : RecyclerView.Adapter<CalendarDayAdapter.DayVH>() {

        private var cells: List<CalendarCell> = emptyList()

        fun submit(month: YearMonth, summaries: Map<LocalDate, DaySummary>) {
            val today = LocalDate.now()
            val selected = viewModel.selectedDay.value
            cells = TaskDateUtils.monthGridDays(month, locale).map { date ->
                CalendarCell(
                    date = date,
                    summary = summaries[date] ?: DaySummary(),
                    inMonth = YearMonth.from(date) == month,
                    isToday = date == today,
                    isSelected = date == selected
                )
            }
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayVH =
            DayVH(ItemCalendarDayBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: DayVH, position: Int) {
            holder.bind(cells[position])
        }

        override fun getItemCount(): Int = cells.size

        inner class DayVH(private val binding: ItemCalendarDayBinding) :
            RecyclerView.ViewHolder(binding.root) {
            fun bind(cell: CalendarCell) {
                val root = binding.root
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
                val muted = MaterialColors.getColor(
                    root,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )

                binding.calendarDayNumber.text = cell.date.dayOfMonth.toString()
                val background = when {
                    cell.isSelected -> GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(primary)
                    }
                    cell.isToday -> GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(todayContainer)
                    }
                    else -> null
                }
                binding.calendarDayNumber.background = background
                binding.calendarDayNumber.setTextColor(
                    when {
                        cell.isSelected -> onPrimary
                        cell.isToday -> onTodayContainer
                        cell.inMonth -> onSurface
                        else -> muted
                    }
                )
                binding.calendarDayNumber.alpha = if (cell.inMonth) 1f else 0.55f

                if (cell.summary.total > 0) {
                    binding.calendarDayCount.visibility = View.VISIBLE
                    binding.calendarDayCount.text = activity.getString(
                        R.string.subtask_progress,
                        cell.summary.completed,
                        cell.summary.total
                    )
                    binding.calendarDayCount.setTextColor(
                        if (cell.summary.isComplete) muted else primary
                    )
                } else {
                    binding.calendarDayCount.visibility = View.GONE
                }

                root.isSelected = cell.isSelected
                root.contentDescription = activity.getString(
                    R.string.calendar_day_description,
                    cell.date.format(fullDateFormatter),
                    cell.summary.total,
                    cell.summary.completed
                )
                root.setOnClickListener { onDayClick(cell.date) }
            }
        }
    }

    private data class CalendarCell(
        val date: LocalDate,
        val summary: DaySummary,
        val inMonth: Boolean,
        val isToday: Boolean,
        val isSelected: Boolean
    )

}
