package io.github.jwtiyar.simplertask.ui.adapters

import android.content.res.ColorStateList
import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.data.local.entity.Category
import io.github.jwtiyar.simplertask.data.local.entity.Priority
import io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.data.local.entity.isRecurring
import io.github.jwtiyar.simplertask.data.model.TaskAction
import io.github.jwtiyar.simplertask.databinding.ItemSectionHeaderBinding
import io.github.jwtiyar.simplertask.databinding.ItemTaskBinding
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed class TaskListItem {
    data class Entry(val task: Task) : TaskListItem()
    data class Header(
        val id: String,
        val titleRes: Int,
        val isOverdue: Boolean = false
    ) : TaskListItem()
}

class TaskPagingAdapter(
    private val onTaskClick: (Task) -> Unit,
    private val onEditClick: (Task) -> Unit,
    private val onTaskAction: (Task, TaskAction) -> Unit,
    private val categories: () -> List<Category> = { emptyList() }
) : PagingDataAdapter<TaskListItem, RecyclerView.ViewHolder>(DIFF) {

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_TASK = 1

        private val DIFF = object : DiffUtil.ItemCallback<TaskListItem>() {
            override fun areItemsTheSame(oldItem: TaskListItem, newItem: TaskListItem): Boolean {
                return when {
                    oldItem is TaskListItem.Entry && newItem is TaskListItem.Entry ->
                        oldItem.task.id == newItem.task.id
                    oldItem is TaskListItem.Header && newItem is TaskListItem.Header ->
                        oldItem.id == newItem.id
                    else -> false
                }
            }

            override fun areContentsTheSame(oldItem: TaskListItem, newItem: TaskListItem): Boolean {
                return oldItem == newItem
            }
        }
    }

    fun getTaskAtPosition(position: Int): Task? {
        if (position !in 0 until itemCount) return null
        return (getItem(position) as? TaskListItem.Entry)?.task
    }

    private val timeFormatter = DateTimeFormatter.ofPattern("MMM dd, yyyy 'at' HH:mm", Locale.getDefault())

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is TaskListItem.Header -> VIEW_TYPE_HEADER
            else -> VIEW_TYPE_TASK
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> HeaderVH(ItemSectionHeaderBinding.inflate(inflater, parent, false))
            else -> TaskVH(ItemTaskBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is TaskListItem.Header -> (holder as HeaderVH).bind(item)
            is TaskListItem.Entry -> (holder as TaskVH).bind(item.task)
            null -> Unit
        }
    }

    inner class HeaderVH(private val binding: ItemSectionHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(header: TaskListItem.Header) {
            binding.sectionTitle.setText(header.titleRes)
            val colorAttr = if (header.isOverdue) {
                com.google.android.material.R.attr.colorError
            } else {
                com.google.android.material.R.attr.colorOnSurfaceVariant
            }
            binding.sectionTitle.setTextColor(MaterialColors.getColor(binding.sectionTitle, colorAttr))
        }
    }

    inner class TaskVH(private val binding: ItemTaskBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(task: Task) {
            val context = binding.root.context

            binding.taskTitle.text = task.title
            binding.iconStarred.visibility = if (task.isSaved) View.VISIBLE else View.GONE

            binding.checkboxComplete.isChecked = task.isCompleted
            binding.checkboxComplete.contentDescription = context.getString(
                if (task.isCompleted) R.string.mark_task_pending else R.string.mark_task_complete,
                task.title
            )
            binding.checkboxComplete.setOnClickListener {
                binding.checkboxComplete.isChecked = task.isCompleted
                onTaskClick(task)
            }

            if (task.description.isNotBlank()) {
                binding.taskDescription.text = task.description
                binding.taskDescription.visibility = View.VISIBLE
            } else {
                binding.taskDescription.visibility = View.GONE
            }

            binding.chipPriority.text = when (task.priority) {
                Priority.LOW -> context.getString(R.string.priority_low)
                Priority.MEDIUM -> context.getString(R.string.priority_medium)
                Priority.HIGH -> context.getString(R.string.priority_high)
            }
            binding.chipPriority.visibility = if (task.priority != Priority.MEDIUM) View.VISIBLE else View.GONE
            val (priorityBgRes, priorityFgRes) = when (task.priority) {
                Priority.LOW -> R.color.priority_low_bg to R.color.priority_low_fg
                Priority.MEDIUM -> R.color.priority_medium_bg to R.color.priority_medium_fg
                Priority.HIGH -> R.color.priority_high_bg to R.color.priority_high_fg
            }
            binding.chipPriority.setChipBackgroundColorResource(priorityBgRes)
            binding.chipPriority.setTextColor(ContextCompat.getColor(context, priorityFgRes))

            if (task.isRecurring()) {
                val unit = when (task.recurrenceType) {
                    RecurrenceType.DAILY,
                    RecurrenceType.CUSTOM -> R.string.recurrence_daily
                    RecurrenceType.WEEKLY -> R.string.recurrence_weekly
                    RecurrenceType.MONTHLY -> R.string.recurrence_monthly
                    null -> null
                }
                val summary = if (unit != null) {
                    context.getString(
                        R.string.task_repeats_summary,
                        task.recurrenceInterval,
                        context.getString(unit)
                    )
                } else {
                    context.getString(R.string.repeat_preview)
                }
                binding.iconRecurring.text = summary
                binding.iconRecurring.visibility = View.VISIBLE
            } else {
                binding.iconRecurring.visibility = View.GONE
            }

            val category = categories().firstOrNull { it.id == task.categoryId }
            if (category != null) {
                binding.categoryContainer.visibility = View.VISIBLE
                binding.categoryIndicator.backgroundTintList = ColorStateList.valueOf(category.color)
                binding.categoryLabel.text = category.name
            } else {
                binding.categoryContainer.visibility = View.GONE
            }

            binding.btnTaskActions.contentDescription = context.getString(
                R.string.task_actions_for,
                task.title
            )

            val dueMillis = task.dueDateMillis
            if (dueMillis != null) {
                val now = LocalDateTime.now()
                val dueLdt = LocalDateTime.ofInstant(Instant.ofEpochMilli(dueMillis), ZoneId.systemDefault())
                val timeOnly = dueLdt.format(DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()))
                val dateOnly = dueLdt.toLocalDate()
                val today = now.toLocalDate()
                val isOverdue = dueLdt.isBefore(now) && !task.isCompleted

                val dueText = when {
                    dateOnly == today -> context.getString(R.string.due_today, timeOnly)
                    dateOnly == today.plusDays(1) -> context.getString(R.string.due_tomorrow, timeOnly)
                    isOverdue -> context.getString(
                        R.string.due_overdue,
                        dueLdt.format(DateTimeFormatter.ofPattern("MMM dd, HH:mm", Locale.getDefault()))
                    )
                    else -> context.getString(R.string.due_prefix, dueLdt.format(timeFormatter))
                }
                binding.taskScheduledTime.text = dueText

                val textColor = MaterialColors.getColor(
                    binding.taskScheduledTime,
                    if (isOverdue) com.google.android.material.R.attr.colorError
                    else com.google.android.material.R.attr.colorPrimary
                )
                binding.taskScheduledTime.setTextColor(textColor)

                val iconSizePx = (14 * context.resources.displayMetrics.density).toInt()
                val calendarDrawable = ContextCompat.getDrawable(context, R.drawable.ic_calendar_today_24dp)
                    ?.mutate()
                    ?.apply { setBounds(0, 0, iconSizePx, iconSizePx) }
                binding.taskScheduledTime.setCompoundDrawablesRelative(calendarDrawable, null, null, null)
                TextViewCompat.setCompoundDrawableTintList(
                    binding.taskScheduledTime,
                    ColorStateList.valueOf(textColor)
                )
                binding.taskScheduledTime.visibility = View.VISIBLE
            } else {
                binding.taskScheduledTime.visibility = View.GONE
            }

            if (task.subtaskTotal > 0) {
                binding.subtaskProgressContainer.visibility = View.VISIBLE
                binding.subtaskProgressText.text = context.getString(
                    R.string.subtask_progress,
                    task.subtaskDone,
                    task.subtaskTotal
                )
                binding.subtaskProgressText.contentDescription = context.getString(
                    R.string.subtask_progress_description,
                    task.subtaskDone,
                    task.subtaskTotal
                )
                binding.subtaskProgressIcon.visibility =
                    if (task.subtaskDone >= task.subtaskTotal) View.VISIBLE else View.INVISIBLE
            } else {
                binding.subtaskProgressContainer.visibility = View.GONE
            }

            val hasMetadata = binding.taskScheduledTime.visibility == View.VISIBLE ||
                binding.chipPriority.visibility == View.VISIBLE ||
                binding.iconRecurring.visibility == View.VISIBLE ||
                binding.categoryContainer.visibility == View.VISIBLE ||
                binding.subtaskProgressContainer.visibility == View.VISIBLE
            binding.metadataContainer.visibility = if (hasMetadata) View.VISIBLE else View.GONE

            updateVisualState(task)
            binding.btnTaskActions.setOnClickListener { showActions(task) }
            binding.root.setOnClickListener { onEditClick(task) }
        }

        private fun showActions(task: Task) {
            val ctx = itemView.context
            val actionItems = buildList {
                add(if (task.isSaved) ctx.getString(R.string.action_unsave) to TaskAction.UNSAVE else ctx.getString(R.string.action_save) to TaskAction.SAVE)
                add(if (task.isArchived) ctx.getString(R.string.action_unarchive) to TaskAction.UNARCHIVE else ctx.getString(R.string.action_archive) to TaskAction.ARCHIVE)
                add(ctx.getString(R.string.delete) to TaskAction.DELETE)
            }
            PopupMenu(ctx, binding.btnTaskActions).apply {
                actionItems.forEach { (label, action) ->
                    menu.add(label).setOnMenuItemClickListener {
                        onTaskAction(task, action)
                        true
                    }
                }
                show()
            }
        }

        private fun updateVisualState(task: Task) {
            if (task.isCompleted) {
                binding.taskTitle.paintFlags = binding.taskTitle.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                binding.taskDescription.paintFlags = binding.taskDescription.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                itemView.alpha = 0.6f
            } else {
                binding.taskTitle.paintFlags = binding.taskTitle.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                binding.taskDescription.paintFlags = binding.taskDescription.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                itemView.alpha = 1f
            }
        }
    }
}
