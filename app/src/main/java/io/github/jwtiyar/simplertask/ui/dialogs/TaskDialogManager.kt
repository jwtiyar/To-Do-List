package io.github.jwtiyar.simplertask.ui.dialogs

import android.content.res.ColorStateList
import android.graphics.Rect
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import dagger.hilt.android.scopes.ActivityScoped
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.data.local.entity.Category
import io.github.jwtiyar.simplertask.data.local.entity.Priority
import io.github.jwtiyar.simplertask.data.local.entity.RecurrenceType
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import io.github.jwtiyar.simplertask.data.local.entity.Task
import io.github.jwtiyar.simplertask.databinding.ItemSubtaskEditorBinding
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject

/**
 * Hosts the task editor bottom sheet. All editable state lives in a single [TaskDraft]
 * snapshot: the editor renders a draft, captures it on save/cancel/rotation, and compares
 * drafts to decide whether closing needs confirmation.
 */
@ActivityScoped
class TaskDialogManager @Inject constructor() {

    private lateinit var activity: FragmentActivity
    private var activeDraft: (() -> TaskDraft)? = null
    private var activeBaseline: TaskDraft? = null
    private var activeDefaultDate: LocalDate? = null

    /** Guards against rapid double taps opening two sheets at once. */
    private var sheetOpen = false

    private val dateFormat = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    fun attach(activity: FragmentActivity) {
        this.activity = activity
    }

    fun saveDraft(outState: Bundle) {
        activeDraft?.invoke()?.let { outState.putBundle(KEY_EDITOR_DRAFT, it.toBundle()) }
        activeBaseline?.let { outState.putBundle(KEY_EDITOR_BASELINE, it.toBundle()) }
        activeDefaultDate?.let { outState.putLong(KEY_EDITOR_DEFAULT_DAY, it.toEpochDay()) }
        // The activity is being recreated, so the old sheet is gone; allow draft restore to reopen it.
        sheetOpen = false
    }

    fun savedDraft(state: Bundle?): Bundle? = state?.getBundle(KEY_EDITOR_DRAFT)

    fun savedBaseline(state: Bundle?): Bundle? = state?.getBundle(KEY_EDITOR_BASELINE)

    fun savedDefaultDate(state: Bundle?): LocalDate? =
        state?.takeIf { it.containsKey(KEY_EDITOR_DEFAULT_DAY) }
            ?.let { LocalDate.ofEpochDay(it.getLong(KEY_EDITOR_DEFAULT_DAY)) }

    /** True while an editor sheet is on screen; callers skip a second open. */
    fun isEditorOpen(): Boolean = sheetOpen

    fun showAddTaskDialog(
        categories: List<Category>,
        initial: Bundle? = null,
        defaultDate: LocalDate? = null,
        initialBaseline: Bundle? = null,
        onTaskAdded: suspend (Task, List<Subtask>) -> Boolean
    ) {
        showTaskEditor(
            existingTask = null,
            existingSubtasks = emptyList(),
            categories = categories,
            initial = initial,
            defaultDate = defaultDate,
            initialBaseline = initialBaseline,
            onSave = onTaskAdded
        )
    }

    fun showEditTaskDialog(
        task: Task,
        categories: List<Category>,
        subtasks: List<Subtask> = emptyList(),
        initial: Bundle? = null,
        initialBaseline: Bundle? = null,
        onTaskUpdated: suspend (Task, List<Subtask>) -> Boolean
    ) {
        showTaskEditor(
            existingTask = task,
            existingSubtasks = subtasks,
            categories = categories,
            initial = initial,
            defaultDate = null,
            initialBaseline = initialBaseline,
            onSave = onTaskUpdated
        )
    }

    private fun showTaskEditor(
        existingTask: Task?,
        existingSubtasks: List<Subtask>,
        categories: List<Category>,
        initial: Bundle?,
        defaultDate: LocalDate?,
        initialBaseline: Bundle?,
        onSave: suspend (Task, List<Subtask>) -> Boolean
    ) {
        if (sheetOpen) return

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_add_task, null)
        val scrollView = view as? NestedScrollView ?: view.findViewById(R.id.taskEditorScrollView)
        val dialogTitle = view.findViewById<TextView>(R.id.dialogTitle)
        val titleInput = view.findViewById<EditText>(R.id.editTextTitle)
        val descInput = view.findViewById<EditText>(R.id.editTextDescription)
        val chipGroup = view.findViewById<ChipGroup>(R.id.chipGroupPriority)
        val btnMoreOptions = view.findViewById<MaterialButton>(R.id.btnMoreOptions)
        val advancedSection = view.findViewById<View>(R.id.advancedSection)

        val switchReminder = view.findViewById<MaterialSwitch>(R.id.switchReminder)
        val chipDueToday = view.findViewById<Chip>(R.id.chipDueToday)
        val chipDueTomorrow = view.findViewById<Chip>(R.id.chipDueTomorrow)
        val chipDuePick = view.findViewById<Chip>(R.id.chipDuePick)
        val reminderDetailsLayout = view.findViewById<View>(R.id.reminderDetailsLayout)
        val btnDate = view.findViewById<MaterialButton>(R.id.btnDatePicker)
        val btnTime = view.findViewById<MaterialButton>(R.id.btnTimePicker)
        val reminderErrorText = view.findViewById<TextView>(R.id.reminderErrorText)

        val switchRecurring = view.findViewById<MaterialSwitch>(R.id.switchRecurring)
        val recurrenceDetailsLayout = view.findViewById<View>(R.id.recurrenceDetailsLayout)
        val editRecurrenceInterval = view.findViewById<EditText>(R.id.editRecurrenceInterval)
        val spinnerRecurrenceType = view.findViewById<AutoCompleteTextView>(R.id.spinnerRecurrenceType)
        val radioGroupRecurrenceEnd = view.findViewById<RadioGroup>(R.id.radioGroupRecurrenceEnd)
        val radioNever = view.findViewById<MaterialRadioButton>(R.id.radioNever)
        val radioEndDate = view.findViewById<MaterialRadioButton>(R.id.radioEndDate)
        val btnRecurrenceEndDate = view.findViewById<MaterialButton>(R.id.btnRecurrenceEndDate)
        val recurrenceEndDateErrorText = view.findViewById<TextView>(R.id.recurrenceEndDateErrorText)

        val spinnerCategory = view.findViewById<AutoCompleteTextView>(R.id.spinnerCategory)
        val subtaskContainer = view.findViewById<LinearLayout>(R.id.subtaskContainer)
        val subtaskEmptyHint = view.findViewById<View>(R.id.subtaskEmptyHint)
        val btnAddSubtask = view.findViewById<MaterialButton>(R.id.btnAddSubtask)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnCancelTask)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnSaveTask)

        val noCategory = activity.getString(R.string.no_category)
        val categoryNames = listOf(noCategory) + categories.map { it.name }
        spinnerCategory.setAdapter(
            ArrayAdapter(activity, android.R.layout.simple_dropdown_item_1line, categoryNames)
        )

        val recurrenceTypes = arrayOf(
            activity.getString(R.string.recurrence_daily),
            activity.getString(R.string.recurrence_weekly),
            activity.getString(R.string.recurrence_monthly)
        )
        spinnerRecurrenceType.setAdapter(
            ArrayAdapter(activity, android.R.layout.simple_dropdown_item_1line, recurrenceTypes)
        )

        val defaultDueChipBg = chipDueToday.chipBackgroundColor
        val selectedDueChipBg = ColorStateList.valueOf(
            MaterialColors.getColor(view, com.google.android.material.R.attr.colorSecondaryContainer, 0)
        )

        // One snapshot drives the whole editor: restored draft, existing task, or new task (optionally pre-dated).
        val newTaskDefaultDraft = TaskDraft.forNewTask(defaultDate)
        val sourceDraft = initial?.let { TaskDraft.fromBundle(it) }
            ?: existingTask?.let { TaskDraft.fromTask(it, existingSubtasks) }
            ?: newTaskDefaultDraft
        val baselineDraft = (
            initialBaseline?.let { TaskDraft.fromBundle(it) }
                ?: existingTask?.let { TaskDraft.fromTask(it, existingSubtasks) }
                ?: newTaskDefaultDraft
            ).let { base ->
            base.copy(
                categoryId = base.categoryId?.takeIf { id -> categories.any { it.id == id } },
                recurrenceType = if (base.recurrenceType == RecurrenceType.CUSTOM) RecurrenceType.DAILY else base.recurrenceType
            )
        }

        var selectedDate: Long? = if (sourceDraft.reminderEnabled) sourceDraft.reminderDateUtcMillis else null
        var selectedHour: Int = sourceDraft.reminderHour
        var selectedMinute: Int = sourceDraft.reminderMinute
        var selectedCategoryId: Int? = sourceDraft.categoryId?.takeIf { id -> categories.any { it.id == id } }
        var selectedRecurrenceEndDate: Long? = sourceDraft.recurrenceEndDate
        var expanded: Boolean = sourceDraft.expanded || (existingTask != null && sourceDraft.hasAdvancedContent)

        fun clearReminderError() {
            reminderErrorText.visibility = View.GONE
            reminderErrorText.text = null
        }

        fun clearRecurrenceEndDateError() {
            recurrenceEndDateErrorText.visibility = View.GONE
            recurrenceEndDateErrorText.text = null
        }

        fun updateQuickChipHighlights() {
            val todayUtc = utcMidnightForLocalCalendar(Calendar.getInstance())
            val tomorrowUtc = utcMidnightForLocalCalendar(
                Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1) }
            )
            val isReminderOn = switchReminder.isChecked && selectedDate != null
            chipDueToday.chipBackgroundColor =
                if (isReminderOn && selectedDate == todayUtc) selectedDueChipBg else defaultDueChipBg
            chipDueTomorrow.chipBackgroundColor =
                if (isReminderOn && selectedDate == tomorrowUtc) selectedDueChipBg else defaultDueChipBg
            chipDuePick.chipBackgroundColor =
                if (isReminderOn && selectedDate != todayUtc && selectedDate != tomorrowUtc) selectedDueChipBg else defaultDueChipBg
        }

        fun updateButtonTexts() {
            btnDate.text = selectedDate?.let { dateFormat.format(Date(it)) }
                ?: activity.getString(R.string.select_date)
            btnTime.text = DateFormat.getTimeFormat(activity).format(
                Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, selectedHour)
                    set(Calendar.MINUTE, selectedMinute)
                }.time
            )
            updateQuickChipHighlights()
        }

        fun openDatePicker() {
            val datePicker = MaterialDatePicker.Builder.datePicker()
                .setTitleText(R.string.select_date)
                .setSelection(selectedDate ?: MaterialDatePicker.todayInUtcMilliseconds())
                .build()

            datePicker.addOnPositiveButtonClickListener { selection ->
                selectedDate = selection
                updateButtonTexts()
                clearReminderError()
                clearRecurrenceEndDateError()
            }
            datePicker.show(activity.supportFragmentManager, "DATE_PICKER")
        }

        fun scrollChildIntoView(target: View) {
            scrollView?.post {
                val rect = Rect()
                target.getDrawingRect(rect)
                scrollView.offsetDescendantRectToMyCoords(target, rect)
                scrollView.smoothScrollTo(0, rect.bottom)
            }
        }

        fun applyExpanded(value: Boolean) {
            expanded = value
            advancedSection.visibility = if (value) View.VISIBLE else View.GONE
            btnMoreOptions.setText(if (value) R.string.fewer_task_options else R.string.more_task_options)
        }

        fun updateSubtaskHint() {
            subtaskEmptyHint.visibility = if (subtaskContainer.childCount == 0) View.VISIBLE else View.GONE
        }

        fun addSubtaskRow(subtask: SubtaskDraft, requestFocus: Boolean = false) {
            val rowBinding = ItemSubtaskEditorBinding.inflate(
                LayoutInflater.from(activity),
                subtaskContainer,
                false
            )
            rowBinding.root.tag = subtask.id
            rowBinding.subtaskCheckbox.isChecked = subtask.isCompleted
            rowBinding.editSubtaskTitle.setText(subtask.title)
            rowBinding.editSubtaskTitle.hint = activity.getString(R.string.subtask_hint)
            rowBinding.subtaskCheckbox.contentDescription = activity.getString(
                R.string.mark_task_complete,
                subtask.title.ifBlank { activity.getString(R.string.subtask_hint) }
            )
            rowBinding.btnRemoveSubtask.contentDescription = activity.getString(R.string.remove_subtask)
            rowBinding.btnRemoveSubtask.setOnClickListener {
                subtaskContainer.removeView(rowBinding.root)
                updateSubtaskHint()
            }
            subtaskContainer.addView(rowBinding.root)
            updateSubtaskHint()
            if (requestFocus) {
                rowBinding.editSubtaskTitle.requestFocus()
                scrollChildIntoView(rowBinding.root)
            }
        }

        fun readSubtaskRows(): List<SubtaskDraft> {
            val rows = mutableListOf<SubtaskDraft>()
            for (index in 0 until subtaskContainer.childCount) {
                val row = subtaskContainer.getChildAt(index)
                val checkbox = row.findViewById<MaterialCheckBox>(R.id.subtaskCheckbox)
                val titleField = row.findViewById<EditText>(R.id.editSubtaskTitle)
                rows.add(
                    SubtaskDraft(
                        id = row.tag as? Int ?: 0,
                        title = titleField.text?.toString().orEmpty(),
                        isCompleted = checkbox.isChecked
                    )
                )
            }
            return rows
        }

        fun captureDraft(): TaskDraft {
            val priority = when (chipGroup.checkedChipId) {
                R.id.chipHigh -> Priority.HIGH
                R.id.chipLow -> Priority.LOW
                else -> Priority.MEDIUM
            }
            val recurrenceType = when (spinnerRecurrenceType.text.toString()) {
                recurrenceTypes[1] -> RecurrenceType.WEEKLY
                recurrenceTypes[2] -> RecurrenceType.MONTHLY
                else -> RecurrenceType.DAILY
            }
            val categoryId = TaskDraft.resolveCategoryId(
                selectedCategoryId = selectedCategoryId,
                displayedText = spinnerCategory.text?.toString(),
                categories = categories,
                noCategoryLabel = noCategory
            )
            return TaskDraft(
                taskId = existingTask?.id ?: 0,
                title = titleInput.text?.toString().orEmpty(),
                description = descInput.text?.toString().orEmpty(),
                priority = priority,
                categoryId = categoryId,
                reminderEnabled = switchReminder.isChecked,
                reminderDateUtcMillis = selectedDate,
                reminderHour = selectedHour,
                reminderMinute = selectedMinute,
                recurring = switchRecurring.isChecked,
                recurrenceType = recurrenceType,
                recurrenceInterval = editRecurrenceInterval.text?.toString().orEmpty(),
                recurrenceHasEndDate = radioEndDate.isChecked,
                recurrenceEndDate = if (radioEndDate.isChecked) selectedRecurrenceEndDate else null,
                subtasks = readSubtaskRows(),
                expanded = expanded
            )
        }

        // Render the source draft into the form.
        dialogTitle.setText(if (existingTask != null) R.string.dialog_edit_task_title else R.string.dialog_add_task_title)
        btnSave.setText(if (existingTask != null) R.string.button_save else R.string.add)
        titleInput.setText(sourceDraft.title)
        descInput.setText(sourceDraft.description)
        when (sourceDraft.priority) {
            Priority.HIGH -> chipGroup.check(R.id.chipHigh)
            Priority.MEDIUM -> chipGroup.check(R.id.chipMedium)
            Priority.LOW -> chipGroup.check(R.id.chipLow)
        }
        val initialCategoryName = TaskDraft.resolveCategoryLabel(selectedCategoryId, categories, noCategory)
        spinnerCategory.setText(initialCategoryName, false)
        spinnerCategory.setOnItemClickListener { parent, _, position, _ ->
            selectedCategoryId = if (parent.count == categoryNames.size) {
                if (position == 0) null else categories.getOrNull(position - 1)?.id
            } else {
                val picked = parent.getItemAtPosition(position) as? String
                TaskDraft.resolveCategoryId(null, picked, categories, noCategory)
            }
        }
        val initialRecurrenceText = when (sourceDraft.recurrenceType) {
            RecurrenceType.WEEKLY -> recurrenceTypes[1]
            RecurrenceType.MONTHLY -> recurrenceTypes[2]
            else -> recurrenceTypes[0]
        }
        spinnerRecurrenceType.setText(initialRecurrenceText, false)
        editRecurrenceInterval.setText(sourceDraft.recurrenceInterval)
        switchReminder.isChecked = sourceDraft.reminderEnabled
        reminderDetailsLayout.visibility = if (sourceDraft.reminderEnabled) View.VISIBLE else View.GONE
        if (sourceDraft.reminderEnabled && selectedDate == null) {
            val futureCal = nextWholeHourCalendar()
            selectedDate = utcMidnightForLocalCalendar(futureCal)
            selectedHour = futureCal.get(Calendar.HOUR_OF_DAY)
            selectedMinute = futureCal.get(Calendar.MINUTE)
        }
        switchRecurring.isChecked = sourceDraft.recurring
        recurrenceDetailsLayout.visibility = if (sourceDraft.recurring) View.VISIBLE else View.GONE
        if (sourceDraft.recurrenceHasEndDate) {
            radioEndDate.isChecked = true
            btnRecurrenceEndDate.isEnabled = true
        } else {
            radioNever.isChecked = true
            btnRecurrenceEndDate.isEnabled = false
        }
        selectedRecurrenceEndDate?.let { btnRecurrenceEndDate.text = dateFormat.format(Date(it)) }
        sourceDraft.subtasks.forEach { addSubtaskRow(it) }
        applyExpanded(expanded)
        updateButtonTexts()

        switchReminder.setOnCheckedChangeListener { _, checked ->
            clearReminderError()
            clearRecurrenceEndDateError()
            reminderDetailsLayout.visibility = if (checked) View.VISIBLE else View.GONE
            if (!checked) {
                selectedDate = null
            } else if (selectedDate == null) {
                val futureCal = nextWholeHourCalendar()
                selectedDate = utcMidnightForLocalCalendar(futureCal)
                selectedHour = futureCal.get(Calendar.HOUR_OF_DAY)
                selectedMinute = futureCal.get(Calendar.MINUTE)
            }
            updateButtonTexts()
            if (checked) scrollChildIntoView(reminderDetailsLayout)
        }

        chipDueToday.setOnClickListener {
            val now = Calendar.getInstance()
            val targetCal = if (now.get(Calendar.HOUR_OF_DAY) >= 23) {
                tomorrowAtNineCalendar()
            } else {
                nextWholeHourCalendar()
            }
            selectedDate = utcMidnightForLocalCalendar(targetCal)
            selectedHour = targetCal.get(Calendar.HOUR_OF_DAY)
            selectedMinute = targetCal.get(Calendar.MINUTE)
            switchReminder.isChecked = true
            updateButtonTexts()
            clearReminderError()
            clearRecurrenceEndDateError()
            scrollChildIntoView(reminderDetailsLayout)
        }

        chipDueTomorrow.setOnClickListener {
            val targetCal = tomorrowAtNineCalendar()
            selectedDate = utcMidnightForLocalCalendar(targetCal)
            selectedHour = targetCal.get(Calendar.HOUR_OF_DAY)
            selectedMinute = targetCal.get(Calendar.MINUTE)
            switchReminder.isChecked = true
            updateButtonTexts()
            clearReminderError()
            clearRecurrenceEndDateError()
            scrollChildIntoView(reminderDetailsLayout)
        }

        chipDuePick.setOnClickListener {
            if (!switchReminder.isChecked) {
                switchReminder.isChecked = true
            }
            clearReminderError()
            openDatePicker()
        }

        btnDate.setOnClickListener { openDatePicker() }

        btnTime.setOnClickListener {
            val timePicker = MaterialTimePicker.Builder()
                .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
                .setTimeFormat(
                    if (DateFormat.is24HourFormat(activity)) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H
                )
                .setHour(selectedHour)
                .setMinute(selectedMinute)
                .setTitleText(R.string.select_time)
                .build()

            timePicker.addOnPositiveButtonClickListener {
                selectedHour = timePicker.hour
                selectedMinute = timePicker.minute
                updateButtonTexts()
                clearReminderError()
            }
            timePicker.show(activity.supportFragmentManager, "TIME_PICKER")
        }

        switchRecurring.setOnCheckedChangeListener { _, checked ->
            recurrenceDetailsLayout.visibility = if (checked) View.VISIBLE else View.GONE
            if (checked) {
                if (expanded) scrollChildIntoView(recurrenceDetailsLayout)
            } else {
                selectedRecurrenceEndDate = null
                clearRecurrenceEndDateError()
                editRecurrenceInterval.setText(R.string.default_recurrence_interval)
                editRecurrenceInterval.error = null
                spinnerRecurrenceType.setText(recurrenceTypes[0], false)
                radioGroupRecurrenceEnd.check(R.id.radioNever)
                btnRecurrenceEndDate.isEnabled = false
                btnRecurrenceEndDate.setText(R.string.select_end_date)
            }
        }

        btnRecurrenceEndDate.setOnClickListener {
            val datePicker = MaterialDatePicker.Builder.datePicker()
                .setTitleText(R.string.select_end_date)
                .setSelection(selectedRecurrenceEndDate ?: captureDraft().suggestedRecurrenceEndDateUtcMillis())
                .build()

            datePicker.addOnPositiveButtonClickListener { selection ->
                selectedRecurrenceEndDate = selection
                btnRecurrenceEndDate.text = dateFormat.format(Date(selection))
                clearRecurrenceEndDateError()
            }
            datePicker.show(activity.supportFragmentManager, "RECURRENCE_DATE_PICKER")
        }

        radioGroupRecurrenceEnd.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.radioNever -> {
                    btnRecurrenceEndDate.isEnabled = false
                    selectedRecurrenceEndDate = null
                    clearRecurrenceEndDateError()
                    btnRecurrenceEndDate.setText(R.string.select_end_date)
                }
                R.id.radioEndDate -> {
                    btnRecurrenceEndDate.isEnabled = true
                    clearRecurrenceEndDateError()
                    if (selectedRecurrenceEndDate == null) {
                        selectedRecurrenceEndDate = captureDraft().suggestedRecurrenceEndDateUtcMillis()
                        btnRecurrenceEndDate.text = dateFormat.format(Date(selectedRecurrenceEndDate!!))
                    }
                }
            }
        }

        btnMoreOptions.setOnClickListener {
            applyExpanded(!expanded)
        }

        btnAddSubtask.setOnClickListener {
            addSubtaskRow(SubtaskDraft(), requestFocus = true)
        }

        val taskId = existingTask?.id ?: 0
        val dialog = protectedDialog(view, baselineDraft) { captureDraft() }
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true

        btnCancel.setOnClickListener { dialog.cancel() }
        btnSave.setOnClickListener {
            val draft = captureDraft()
            if (draft.normalizedTitle().isBlank()) {
                titleInput.error = activity.getString(R.string.task_title_required)
                titleInput.requestFocus()
                if (!expanded && draft.expanded) applyExpanded(true)
                return@setOnClickListener
            }

            val finalDueDateMillis = draft.resolvedDueDateMillis(baselineDraft, existingTask?.dueDateMillis)
            val defaultDateUtcMillis = defaultDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
            val allowsSelectedDefaultDate = existingTask == null &&
                defaultDate != null &&
                draft.reminderDateUtcMillis == defaultDateUtcMillis &&
                (defaultDate.isBefore(LocalDate.now()) ||
                    (defaultDate.isEqual(LocalDate.now()) && draft.reminderHour == 23 && draft.reminderMinute == 59))
            if (finalDueDateMillis != null &&
                finalDueDateMillis <= System.currentTimeMillis() &&
                existingTask?.dueDateMillis != finalDueDateMillis &&
                !allowsSelectedDefaultDate
            ) {
                reminderErrorText.setText(R.string.reminder_time_past)
                reminderErrorText.visibility = View.VISIBLE
                if (!expanded) applyExpanded(true)
                scrollChildIntoView(reminderErrorText)
                return@setOnClickListener
            }

            if (draft.recurring && draft.parsedInterval() == null) {
                if (!expanded) applyExpanded(true)
                editRecurrenceInterval.error = activity.getString(R.string.recurrence_interval_error)
                editRecurrenceInterval.requestFocus()
                return@setOnClickListener
            }

            if (draft.recurring &&
                draft.recurrenceHasEndDate &&
                draft.isRecurrenceEndDateBeforeFirstOccurrence() &&
                (draft.reminderEnabled ||
                    existingTask?.recurrenceEndDate != draft.recurrenceEndDate ||
                    existingTask?.dueDateMillis != finalDueDateMillis)
            ) {
                recurrenceEndDateErrorText.setText(R.string.recurrence_end_date_before_due)
                recurrenceEndDateErrorText.visibility = View.VISIBLE
                if (!expanded) applyExpanded(true)
                scrollChildIntoView(recurrenceEndDateErrorText)
                return@setOnClickListener
            }

            val taskToSave = draft.toTask(existingTask, finalDueDateMillis)
            val subtasks = draft.toSubtasks(taskId)
            submitTask(dialog, btnSave, taskToSave, subtasks, onSave)
        }

        if (existingTask == null && initial == null) {
            titleInput.requestFocus()
        }

        activeDraft = { captureDraft() }
        activeBaseline = baselineDraft
        activeDefaultDate = defaultDate
        dialog.setOnDismissListener {
            activeDraft = null
            activeBaseline = null
            activeDefaultDate = null
            sheetOpen = false
        }
        sheetOpen = true
        dialog.show()
    }

    private fun protectedDialog(
        view: View,
        baselineDraft: TaskDraft,
        currentDraft: () -> TaskDraft
    ): BottomSheetDialog =
        object : BottomSheetDialog(activity) {
            override fun cancel() {
                if (baselineDraft.sameContentAs(currentDraft())) {
                    super.cancel()
                } else {
                    MaterialAlertDialogBuilder(activity)
                        .setMessage(R.string.discard_task_changes)
                        .setNegativeButton(R.string.keep_editing, null)
                        .setPositiveButton(R.string.discard_changes) { _, _ -> super.cancel() }
                        .show()
                }
            }
        }.apply { setContentView(view) }

    private fun submitTask(
        dialog: BottomSheetDialog,
        saveButton: MaterialButton,
        task: Task,
        subtasks: List<Subtask>,
        onSave: suspend (Task, List<Subtask>) -> Boolean
    ) {
        if (!saveButton.isEnabled) return
        saveButton.isEnabled = false
        activity.lifecycleScope.launch {
            try {
                if (onSave(task, subtasks) && dialog.isShowing) dialog.dismiss()
            } finally {
                saveButton.isEnabled = true
            }
        }
    }

    private fun nextWholeHourCalendar(): Calendar =
        Calendar.getInstance().apply {
            add(Calendar.HOUR_OF_DAY, 1)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

    private fun tomorrowAtNineCalendar(): Calendar =
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

    private fun utcMidnightForLocalCalendar(localCal: Calendar): Long =
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(Calendar.YEAR, localCal.get(Calendar.YEAR))
            set(Calendar.MONTH, localCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, localCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    companion object {
        private const val KEY_EDITOR_DRAFT = "task_editor_draft"
        private const val KEY_EDITOR_BASELINE = "task_editor_baseline"
        private const val KEY_EDITOR_DEFAULT_DAY = "task_editor_default_day"
    }
}
