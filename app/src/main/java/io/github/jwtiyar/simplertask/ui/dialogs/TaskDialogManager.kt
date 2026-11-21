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
import android.widget.RadioGroup
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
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
import io.github.jwtiyar.simplertask.data.local.entity.Task
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject

@ActivityScoped
class TaskDialogManager @Inject constructor() {

    private lateinit var activity: FragmentActivity
    private var activeDraft: (() -> Bundle)? = null

    /** Guards against rapid double taps opening two sheets at once. */
    private var sheetOpen = false

    private val dateFormat = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    fun attach(activity: FragmentActivity) {
        this.activity = activity
    }

    fun saveDraft(outState: Bundle) {
        activeDraft?.invoke()?.let { outState.putBundle("task_editor_draft", it) }
    }

    fun savedDraft(state: Bundle?): Bundle? = state?.getBundle("task_editor_draft")

    /** True while an editor sheet is on screen; callers skip a second open. */
    fun isEditorOpen(): Boolean = sheetOpen

    fun showAddTaskDialog(
        categories: List<Category>,
        initial: Bundle? = null,
        onTaskAdded: suspend (Task) -> Boolean
    ) {
        showTaskEditor(
            existingTask = null,
            categories = categories,
            initial = initial,
            onSave = onTaskAdded
        )
    }

    fun showEditTaskDialog(
        task: Task,
        categories: List<Category>,
        initial: Bundle? = null,
        onTaskUpdated: suspend (Task) -> Boolean
    ) {
        showTaskEditor(
            existingTask = task,
            categories = categories,
            initial = initial,
            onSave = onTaskUpdated
        )
    }

    private fun showTaskEditor(
        existingTask: Task?,
        categories: List<Category>,
        initial: Bundle?,
        onSave: suspend (Task) -> Boolean
    ) {
        if (sheetOpen) return

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_add_task, null)
        val scrollView = view as? NestedScrollView ?: view.findViewById(R.id.taskEditorScrollView)
        val dialogTitle = view.findViewById<TextView>(R.id.dialogTitle)
        val titleInput = view.findViewById<EditText>(R.id.editTextTitle)
        val descInput = view.findViewById<EditText>(R.id.editTextDescription)
        val chipGroup = view.findViewById<ChipGroup>(R.id.chipGroupPriority)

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

        val spinnerCategory = view.findViewById<AutoCompleteTextView>(R.id.spinnerCategory)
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
            MaterialColors.getColor(
                view,
                com.google.android.material.R.attr.colorSecondaryContainer,
                0
            )
        )

        var dueDateMillis: Long? = existingTask?.dueDateMillis
        var selectedDate: Long? = null
        val defaultReminderCal = nextWholeHourCalendar()
        var selectedHour: Int = defaultReminderCal.get(Calendar.HOUR_OF_DAY)
        var selectedMinute: Int = defaultReminderCal.get(Calendar.MINUTE)
        var selectedRecurrenceEndDate: Long? = existingTask?.recurrenceEndDate

        if (existingTask != null) {
            dialogTitle.setText(R.string.dialog_edit_task_title)
            btnSave.setText(R.string.button_save)
            titleInput.setText(existingTask.title)
            descInput.setText(existingTask.description)

            when (existingTask.priority) {
                Priority.HIGH -> chipGroup.check(R.id.chipHigh)
                Priority.MEDIUM -> chipGroup.check(R.id.chipMedium)
                Priority.LOW -> chipGroup.check(R.id.chipLow)
            }

            val categoryName = categories.firstOrNull { it.id == existingTask.categoryId }?.name ?: noCategory
            spinnerCategory.setText(categoryName, false)

            if (dueDateMillis != null) {
                val localCal = Calendar.getInstance().apply { timeInMillis = dueDateMillis!! }
                selectedHour = localCal.get(Calendar.HOUR_OF_DAY)
                selectedMinute = localCal.get(Calendar.MINUTE)
                selectedDate = utcMidnightForLocalCalendar(localCal)
                switchReminder.isChecked = true
                reminderDetailsLayout.visibility = View.VISIBLE
            }

            val existingRecurrence = existingTask.recurrenceType
            if (existingRecurrence != null) {
                switchRecurring.isChecked = true
                recurrenceDetailsLayout.visibility = View.VISIBLE
                editRecurrenceInterval.setText(existingTask.recurrenceInterval.toString())

                val typeText = when (existingRecurrence) {
                    RecurrenceType.DAILY -> recurrenceTypes[0]
                    RecurrenceType.WEEKLY -> recurrenceTypes[1]
                    RecurrenceType.MONTHLY -> recurrenceTypes[2]
                    RecurrenceType.CUSTOM -> recurrenceTypes[0]
                }
                spinnerRecurrenceType.setText(typeText, false)

                if (selectedRecurrenceEndDate != null) {
                    radioEndDate.isChecked = true
                    btnRecurrenceEndDate.isEnabled = true
                    btnRecurrenceEndDate.text = dateFormat.format(Date(selectedRecurrenceEndDate!!))
                } else {
                    radioNever.isChecked = true
                    btnRecurrenceEndDate.isEnabled = false
                }
            } else {
                spinnerRecurrenceType.setText(recurrenceTypes[0], false)
                radioNever.isChecked = true
                btnRecurrenceEndDate.isEnabled = false
            }
        } else {
            dialogTitle.setText(R.string.dialog_add_task_title)
            btnSave.setText(R.string.add)
            chipGroup.check(R.id.chipMedium)
            spinnerCategory.setText(noCategory, false)
            spinnerRecurrenceType.setText(recurrenceTypes[0], false)
            radioNever.isChecked = true
            btnRecurrenceEndDate.isEnabled = false
        }

        fun clearReminderError() {
            reminderErrorText.visibility = View.GONE
            reminderErrorText.text = null
        }

        fun updateDueDateMillis() {
            selectedDate?.let { dateMillis ->
                // MaterialDatePicker returns UTC midnight. Extract YMD in UTC
                // and apply it to a local Calendar to avoid timezone shifts.
                val utcCalendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    timeInMillis = dateMillis
                }
                val localCalendar = Calendar.getInstance().apply {
                    set(Calendar.YEAR, utcCalendar.get(Calendar.YEAR))
                    set(Calendar.MONTH, utcCalendar.get(Calendar.MONTH))
                    set(Calendar.DAY_OF_MONTH, utcCalendar.get(Calendar.DAY_OF_MONTH))
                    set(Calendar.HOUR_OF_DAY, selectedHour)
                    set(Calendar.MINUTE, selectedMinute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                dueDateMillis = localCalendar.timeInMillis
            }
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
                updateDueDateMillis()
                updateButtonTexts()
                clearReminderError()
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

        switchReminder.setOnCheckedChangeListener { _, checked ->
            clearReminderError()
            reminderDetailsLayout.visibility = if (checked) View.VISIBLE else View.GONE
            if (!checked) {
                dueDateMillis = null
                selectedDate = null
            } else if (selectedDate == null) {
                val futureCal = nextWholeHourCalendar()
                selectedDate = utcMidnightForLocalCalendar(futureCal)
                selectedHour = futureCal.get(Calendar.HOUR_OF_DAY)
                selectedMinute = futureCal.get(Calendar.MINUTE)
                updateDueDateMillis()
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
            updateDueDateMillis()
            updateButtonTexts()
            clearReminderError()
            scrollChildIntoView(reminderDetailsLayout)
        }

        chipDueTomorrow.setOnClickListener {
            val targetCal = tomorrowAtNineCalendar()
            selectedDate = utcMidnightForLocalCalendar(targetCal)
            selectedHour = targetCal.get(Calendar.HOUR_OF_DAY)
            selectedMinute = targetCal.get(Calendar.MINUTE)
            switchReminder.isChecked = true
            updateDueDateMillis()
            updateButtonTexts()
            clearReminderError()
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
                updateDueDateMillis()
                updateButtonTexts()
                clearReminderError()
            }
            timePicker.show(activity.supportFragmentManager, "TIME_PICKER")
        }

        switchRecurring.setOnCheckedChangeListener { _, checked ->
            recurrenceDetailsLayout.visibility = if (checked) View.VISIBLE else View.GONE
            if (checked) {
                scrollChildIntoView(recurrenceDetailsLayout)
            } else {
                selectedRecurrenceEndDate = null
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
                .setSelection(selectedRecurrenceEndDate ?: MaterialDatePicker.todayInUtcMilliseconds())
                .build()

            datePicker.addOnPositiveButtonClickListener { selection ->
                selectedRecurrenceEndDate = selection
                btnRecurrenceEndDate.text = dateFormat.format(Date(selection))
            }
            datePicker.show(activity.supportFragmentManager, "RECURRENCE_DATE_PICKER")
        }

        radioGroupRecurrenceEnd.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.radioNever -> {
                    btnRecurrenceEndDate.isEnabled = false
                    selectedRecurrenceEndDate = null
                    btnRecurrenceEndDate.setText(R.string.select_end_date)
                }
                R.id.radioEndDate -> {
                    btnRecurrenceEndDate.isEnabled = true
                    if (selectedRecurrenceEndDate == null) {
                        val baseCal = Calendar.getInstance().apply {
                            dueDateMillis?.let { timeInMillis = it }
                            add(Calendar.MONTH, 1)
                        }
                        selectedRecurrenceEndDate = utcMidnightForLocalCalendar(baseCal)
                        btnRecurrenceEndDate.text = dateFormat.format(Date(selectedRecurrenceEndDate!!))
                    }
                }
            }
        }

        updateButtonTexts()

        val taskId = existingTask?.id ?: 0
        val dialog = protectedDialog(view) {
            draft(view, taskId, selectedDate, selectedHour, selectedMinute, dueDateMillis, selectedRecurrenceEndDate)
        }
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true

        btnCancel.setOnClickListener { dialog.cancel() }
        btnSave.setOnClickListener {
            val title = titleInput.text?.toString()?.trim().orEmpty()
            if (title.isBlank()) {
                titleInput.error = activity.getString(R.string.task_title_required)
                titleInput.requestFocus()
                return@setOnClickListener
            }

            val finalDueDateMillis = if (switchReminder.isChecked) dueDateMillis else null
            if (finalDueDateMillis != null &&
                finalDueDateMillis <= System.currentTimeMillis() &&
                existingTask?.dueDateMillis != finalDueDateMillis
            ) {
                reminderErrorText.setText(R.string.reminder_time_past)
                reminderErrorText.visibility = View.VISIBLE
                scrollChildIntoView(reminderErrorText)
                return@setOnClickListener
            }

            var finalRecurrenceType: RecurrenceType? = null
            var finalRecurrenceInterval = 1
            var finalRecurrenceEndDate: Long? = null

            if (switchRecurring.isChecked) {
                finalRecurrenceType = when (spinnerRecurrenceType.text.toString()) {
                    activity.getString(R.string.recurrence_daily) -> RecurrenceType.DAILY
                    activity.getString(R.string.recurrence_weekly) -> RecurrenceType.WEEKLY
                    activity.getString(R.string.recurrence_monthly) -> RecurrenceType.MONTHLY
                    else -> RecurrenceType.DAILY
                }
                val interval = editRecurrenceInterval.text?.toString()?.toIntOrNull()
                if (interval == null || interval < 1) {
                    editRecurrenceInterval.error = activity.getString(R.string.recurrence_interval_error)
                    editRecurrenceInterval.requestFocus()
                    return@setOnClickListener
                }
                finalRecurrenceInterval = interval
                finalRecurrenceEndDate = if (radioEndDate.isChecked) selectedRecurrenceEndDate else null
            }

            val desc = descInput.text?.toString()?.trim().orEmpty()
            val priority = when (chipGroup.checkedChipId) {
                R.id.chipHigh -> Priority.HIGH
                R.id.chipMedium -> Priority.MEDIUM
                else -> Priority.LOW
            }
            val selectedCategory = categories.firstOrNull { it.name == spinnerCategory.text.toString() }?.id

            val taskToSave = existingTask?.copy(
                title = title,
                description = desc,
                priority = priority,
                dueDateMillis = finalDueDateMillis,
                recurrenceType = finalRecurrenceType,
                recurrenceInterval = finalRecurrenceInterval,
                recurrenceEndDate = finalRecurrenceEndDate,
                categoryId = selectedCategory
            ) ?: Task(
                id = 0,
                title = title,
                description = desc,
                priority = priority,
                dueDateMillis = finalDueDateMillis,
                recurrenceType = finalRecurrenceType,
                recurrenceInterval = finalRecurrenceInterval,
                recurrenceEndDate = finalRecurrenceEndDate,
                categoryId = selectedCategory
            )

            submitTask(dialog, btnSave, taskToSave, onSave)
        }

        initial?.let { state ->
            restoreFields(view, state)
            selectedHour = state.getInt("hour", selectedHour)
            selectedMinute = state.getInt("minute", selectedMinute)
            selectedDate = if (state.containsKey("selectedDate")) state.getLong("selectedDate") else null
            switchReminder.isChecked = state.getBoolean("reminder")
            dueDateMillis = when {
                !switchReminder.isChecked -> null
                state.containsKey("dueDateMillis") -> state.getLong("dueDateMillis")
                else -> null
            }
            if (switchReminder.isChecked && dueDateMillis == null) {
                updateDueDateMillis()
            }
            updateButtonTexts()
            switchRecurring.isChecked = state.getBoolean("recurring")
            selectedRecurrenceEndDate =
                if (state.containsKey("recurrenceEndDate")) state.getLong("recurrenceEndDate") else null
            if (state.getBoolean("endDateSelected")) {
                radioEndDate.isChecked = true
                selectedRecurrenceEndDate?.let { btnRecurrenceEndDate.text = dateFormat.format(Date(it)) }
            } else {
                radioNever.isChecked = true
            }
        }

        if (existingTask == null && initial == null) {
            titleInput.requestFocus()
        }

        activeDraft = {
            draft(view, taskId, selectedDate, selectedHour, selectedMinute, dueDateMillis, selectedRecurrenceEndDate)
        }
        dialog.setOnDismissListener {
            activeDraft = null
            sheetOpen = false
        }
        sheetOpen = true
        dialog.show()
    }

    private fun draft(
        view: View,
        taskId: Int,
        selectedDate: Long?,
        hour: Int,
        minute: Int,
        dueDateMillis: Long?,
        recurrenceEndDate: Long?
    ): Bundle = Bundle().apply {
        val reminderChecked = view.findViewById<MaterialSwitch>(R.id.switchReminder).isChecked
        val recurringChecked = view.findViewById<MaterialSwitch>(R.id.switchRecurring).isChecked
        putInt("taskId", taskId)
        putString("title", view.findViewById<EditText>(R.id.editTextTitle).text.toString())
        putString("description", view.findViewById<EditText>(R.id.editTextDescription).text.toString())
        putInt("priority", view.findViewById<ChipGroup>(R.id.chipGroupPriority).checkedChipId)
        putBoolean("reminder", reminderChecked)
        if (reminderChecked) {
            selectedDate?.let { putLong("selectedDate", it) }
            putInt("hour", hour)
            putInt("minute", minute)
            dueDateMillis?.let { putLong("dueDateMillis", it) }
        }
        putBoolean("recurring", recurringChecked)
        if (recurringChecked) {
            putString("recurrenceType", view.findViewById<AutoCompleteTextView>(R.id.spinnerRecurrenceType).text.toString())
            putString("interval", view.findViewById<EditText>(R.id.editRecurrenceInterval).text.toString())
            putBoolean("endDateSelected", view.findViewById<MaterialRadioButton>(R.id.radioEndDate).isChecked)
            recurrenceEndDate?.let { putLong("recurrenceEndDate", it) }
        }
        putString("category", view.findViewById<AutoCompleteTextView>(R.id.spinnerCategory).text.toString())
    }

    private fun restoreFields(view: View, state: Bundle) {
        view.findViewById<EditText>(R.id.editTextTitle).setText(state.getString("title", ""))
        view.findViewById<EditText>(R.id.editTextDescription).setText(state.getString("description", ""))
        view.findViewById<ChipGroup>(R.id.chipGroupPriority).check(state.getInt("priority", R.id.chipMedium))
        state.getString("category")?.let {
            view.findViewById<AutoCompleteTextView>(R.id.spinnerCategory).setText(it, false)
        }
        state.getString("recurrenceType")?.let {
            view.findViewById<AutoCompleteTextView>(R.id.spinnerRecurrenceType).setText(it, false)
        }
        state.getString("interval")?.let {
            view.findViewById<EditText>(R.id.editRecurrenceInterval).setText(it)
        }
    }

    private fun protectedDialog(view: View, currentDraft: () -> Bundle): BottomSheetDialog =
        object : BottomSheetDialog(activity) {
            private var original: Bundle? = null

            override fun onStart() {
                super.onStart()
                original = currentDraft()
            }

            override fun cancel() {
                val before = original
                val after = currentDraft()
                val allKeys = before?.let { it.keySet() + after.keySet() }.orEmpty()
                if (before == null || allKeys.all { key ->
                        before.containsKey(key) == after.containsKey(key) && when (key) {
                            "taskId", "priority", "hour", "minute" -> before.getInt(key) == after.getInt(key)
                            "reminder", "recurring", "endDateSelected" -> before.getBoolean(key) == after.getBoolean(key)
                            "selectedDate", "dueDateMillis", "recurrenceEndDate" ->
                                before.getLong(key) == after.getLong(key)
                            else -> before.getString(key) == after.getString(key)
                        }
                    }
                ) {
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
        onSave: suspend (Task) -> Boolean
    ) {
        if (!saveButton.isEnabled) return
        saveButton.isEnabled = false
        activity.lifecycleScope.launch {
            try {
                if (onSave(task) && dialog.isShowing) dialog.dismiss()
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
}
