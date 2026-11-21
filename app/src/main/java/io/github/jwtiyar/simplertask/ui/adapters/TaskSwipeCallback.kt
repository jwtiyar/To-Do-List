package io.github.jwtiyar.simplertask.ui.adapters

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.viewmodel.TaskViewModel
import kotlin.math.max
import kotlin.math.min

class TaskSwipeCallback(
    private val context: Context,
    private val filterProvider: () -> TaskViewModel.TaskFilter,
    private val onSwipeComplete: (Task, Int) -> Unit,
    private val onSwipeDelete: (Task, Int) -> Unit
) : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {

    private val density = context.resources.displayMetrics.density

    private val completeIcon: Drawable? = tintedWhiteDrawable(R.drawable.ic_check_circle_24dp)
    private val reopenIcon: Drawable? = tintedWhiteDrawable(R.drawable.ic_replay_24dp)
    private val deleteIcon: Drawable? = tintedWhiteDrawable(R.drawable.ic_delete_24dp)

    private val completeLabel = context.getString(R.string.swipe_complete)
    private val reopenLabel = context.getString(R.string.action_reopen)
    private val deleteLabel = context.getString(R.string.swipe_delete)

    private val completeBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.priority_low)
    }

    private val reopenBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.swipe_reopen_bg)
    }

    private val deleteBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.priority_high)
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 14f * density
        isFakeBoldText = true
    }

    private val iconMargin = 20f * density
    private val iconSize = 24f * density
    private val textGap = 12f * density
    private val cornerRadius = 16f * density

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vibratorManager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private fun tintedWhiteDrawable(resId: Int): Drawable? {
        return ContextCompat.getDrawable(context, resId)?.let { drawable ->
            DrawableCompat.wrap(drawable).mutate().also { wrapped ->
                DrawableCompat.setTint(wrapped, Color.WHITE)
            }
        }
    }

    private fun isStableFilter(filter: TaskViewModel.TaskFilter): Boolean {
        return filter == TaskViewModel.TaskFilter.SAVED ||
            filter == TaskViewModel.TaskFilter.ARCHIVED ||
            filter == TaskViewModel.TaskFilter.RECURRING
    }

    private fun performHapticFeedback() {
        vibrator?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                it.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                it.vibrate(50)
            }
        }
    }

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean = false

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        val position = viewHolder.bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION) return
        val adapter = viewHolder.bindingAdapter as? TaskPagingAdapter ?: return
        val task = adapter.getTaskAtPosition(position) ?: return

        performHapticFeedback()

        when (direction) {
            ItemTouchHelper.RIGHT -> onSwipeComplete(task, position)
            ItemTouchHelper.LEFT -> onSwipeDelete(task, position)
        }
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean
    ) {
        val adapter = viewHolder.bindingAdapter as? TaskPagingAdapter
        val position = viewHolder.bindingAdapterPosition
        val task = if (position != RecyclerView.NO_POSITION) adapter?.getTaskAtPosition(position) else null

        if (task == null || isStableFilter(filterProvider())) {
            super.onChildDraw(c, recyclerView, viewHolder, 0f, dY, actionState, false)
            return
        }

        val itemView = viewHolder.itemView
        val itemHeight = itemView.bottom - itemView.top
        val isCanceled = dX == 0f && !isCurrentlyActive

        if (isCanceled) {
            clearCanvas(c, itemView.left.toFloat(), itemView.top.toFloat(), itemView.right.toFloat(), itemView.bottom.toFloat())
            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            return
        }

        val cardRect = RectF(
            itemView.left.toFloat(),
            itemView.top.toFloat(),
            itemView.right.toFloat(),
            itemView.bottom.toFloat()
        )

        when {
            dX > 0f -> {
                val bgPaint = if (task.isCompleted) reopenBackgroundPaint else completeBackgroundPaint
                val icon = if (task.isCompleted) reopenIcon else completeIcon
                val label = if (task.isCompleted) reopenLabel else completeLabel

                val saveCount = c.save()
                c.clipRect(
                    cardRect.left,
                    cardRect.top,
                    min(cardRect.right, cardRect.left + dX + cornerRadius),
                    cardRect.bottom
                )
                c.drawRoundRect(cardRect, cornerRadius, cornerRadius, bgPaint)

                c.clipRect(
                    cardRect.left,
                    cardRect.top,
                    min(cardRect.right, cardRect.left + dX),
                    cardRect.bottom
                )

                val iconTop = itemView.top + (itemHeight - iconSize) / 2f
                val iconLeft = itemView.left + iconMargin
                icon?.let {
                    it.setBounds(
                        iconLeft.toInt(),
                        iconTop.toInt(),
                        (iconLeft + iconSize).toInt(),
                        (iconTop + iconSize).toInt()
                    )
                    it.draw(c)
                }

                labelPaint.textAlign = Paint.Align.LEFT
                val textX = iconLeft + iconSize + textGap
                val textY = itemView.top + itemHeight / 2f - (labelPaint.descent() + labelPaint.ascent()) / 2f
                c.drawText(label, textX, textY, labelPaint)
                c.restoreToCount(saveCount)
            }
            dX < 0f -> {
                val saveCount = c.save()
                c.clipRect(
                    max(cardRect.left, cardRect.right + dX - cornerRadius),
                    cardRect.top,
                    cardRect.right,
                    cardRect.bottom
                )
                c.drawRoundRect(cardRect, cornerRadius, cornerRadius, deleteBackgroundPaint)

                c.clipRect(
                    max(cardRect.left, cardRect.right + dX),
                    cardRect.top,
                    cardRect.right,
                    cardRect.bottom
                )

                val iconTop = itemView.top + (itemHeight - iconSize) / 2f
                val iconRight = itemView.right - iconMargin
                deleteIcon?.let {
                    it.setBounds(
                        (iconRight - iconSize).toInt(),
                        iconTop.toInt(),
                        iconRight.toInt(),
                        (iconTop + iconSize).toInt()
                    )
                    it.draw(c)
                }

                labelPaint.textAlign = Paint.Align.RIGHT
                val textX = iconRight - iconSize - textGap
                val textY = itemView.top + itemHeight / 2f - (labelPaint.descent() + labelPaint.ascent()) / 2f
                c.drawText(deleteLabel, textX, textY, labelPaint)
                c.restoreToCount(saveCount)
            }
        }

        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
    }

    override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float = 0.3f

    override fun getSwipeEscapeVelocity(defaultValue: Float): Float = defaultValue * 2

    private fun clearCanvas(c: Canvas?, left: Float, top: Float, right: Float, bottom: Float) {
        c?.drawRect(left, top, right, bottom, Paint().apply { color = Color.TRANSPARENT })
    }

    override fun isItemViewSwipeEnabled(): Boolean = !isStableFilter(filterProvider())

    override fun getMovementFlags(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
        val adapter = viewHolder.bindingAdapter as? TaskPagingAdapter ?: return makeMovementFlags(0, 0)
        val position = viewHolder.bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION) return makeMovementFlags(0, 0)
        adapter.getTaskAtPosition(position) ?: return makeMovementFlags(0, 0)

        return if (isStableFilter(filterProvider())) {
            makeMovementFlags(0, 0)
        } else {
            makeMovementFlags(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT)
        }
    }
}
