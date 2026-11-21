package io.github.jwtiyar.simplertask.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.GravityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.navigation.NavigationView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import dagger.hilt.android.scopes.ActivityScoped
import io.github.jwtiyar.simplertask.MainActivity
import io.github.jwtiyar.simplertask.R
import io.github.jwtiyar.simplertask.SettingsActivity
import io.github.jwtiyar.simplertask.data.local.entity.Category
import io.github.jwtiyar.simplertask.databinding.ActivityMainBinding
import io.github.jwtiyar.simplertask.databinding.ItemCategoryManageBinding
import io.github.jwtiyar.simplertask.service.NotificationHelper
import io.github.jwtiyar.simplertask.viewmodel.TaskViewModel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Delegate responsible for navigation drawer, category management, and settings entry in MainActivity.
 */
@ActivityScoped
class NavigationDelegate @Inject constructor(
    private val backupDelegate: MainActivityBackupDelegate,
    private val notificationHelper: NotificationHelper,
    private val uiDelegate: MainUiDelegate
) {
    private var activity: MainActivity? = null
    private var binding: ActivityMainBinding? = null
    private lateinit var viewModel: TaskViewModel

    private var exportBackupLauncher: ActivityResultLauncher<String>? = null
    private var importBackupLauncher: ActivityResultLauncher<Array<String>>? = null

    private val categoryMenuIds = mutableMapOf<Int, Int>()

    companion object {
        private const val CATEGORY_MENU_ID_OFFSET = 100_000

        private val CATEGORY_SWATCH_COLORS = intArrayOf(
            0xFF2B59C3.toInt(), // Cobalt
            0xFF00897B.toInt(), // Teal
            0xFF2E7D32.toInt(), // Forest Green
            0xFFD97706.toInt(), // Amber
            0xFFB85A3A.toInt(), // Terracotta
            0xFFC62828.toInt(), // Crimson
            0xFF7B1FA2.toInt(), // Plum
            0xFF4E5B73.toInt()  // Slate
        )
    }

    fun attach(activity: MainActivity, binding: ActivityMainBinding) {
        this.activity = activity
        this.binding = binding
        this.viewModel = ViewModelProvider(activity)[TaskViewModel::class.java]

        exportBackupLauncher = activity.registerForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            uri?.let { backupDelegate.exportBackupToUri(it) }
        }

        importBackupLauncher = activity.registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            uri?.let { backupDelegate.importBackupFromUri(it) }
        }
    }

    fun setupNavigationDrawer() {
        val currentActivity = activity ?: return
        val currentBinding = binding ?: return
        val drawerLayout = currentBinding.drawerLayout
        val navigationView = currentBinding.navigationView

        currentBinding.topAppBar.setNavigationOnClickListener { drawerLayout.openDrawer(GravityCompat.START) }
        navigationView.setNavigationItemSelectedListener { item ->
            handleNavigationItemSelected(item)
        }

        currentActivity.lifecycleScope.launch {
            currentActivity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.categories.collect { cats ->
                        if (viewModel.uiState.value.currentFilter == TaskViewModel.TaskFilter.CATEGORY &&
                            cats.none { it.id == viewModel.selectedCategoryId.value }
                        ) {
                            viewModel.selectCategory(null)
                            viewModel.loadTasks(TaskViewModel.TaskFilter.PENDING)
                        }
                        rebuildCategoryMenu(cats)
                        syncNavigationUi()
                    }
                }
                launch {
                    combine(
                        viewModel.uiState.map { it.currentFilter },
                        viewModel.selectedCategoryId
                    ) { filter, categoryId -> filter to categoryId }
                        .distinctUntilChanged()
                        .collect {
                            syncNavigationUi()
                        }
                }
            }
        }
    }

    private fun rebuildCategoryMenu(categories: List<Category>) {
        val currentActivity = activity ?: return
        val navigationView = binding?.navigationView ?: return
        val categoriesSection = navigationView.menu.findItem(R.id.nav_categories_section) ?: return
        val subMenu = categoriesSection.subMenu ?: return

        subMenu.clear()
        categoryMenuIds.clear()

        categories.forEachIndexed { index, category ->
            val menuId = CATEGORY_MENU_ID_OFFSET + category.id
            categoryMenuIds[menuId] = category.id
            subMenu.add(Menu.NONE, menuId, index, category.name).apply {
                isCheckable = true
                icon = createTintedCategoryIcon(currentActivity, category.color)
            }
        }

        subMenu.add(Menu.NONE, R.id.nav_manage_categories, categories.size, R.string.nav_manage_categories).apply {
            isCheckable = false
            setIcon(R.drawable.ic_label_24dp)
        }
    }

    private fun createTintedCategoryIcon(context: Context, color: Int): Drawable? {
        val base = ContextCompat.getDrawable(context, R.drawable.ic_label_24dp)?.mutate() ?: return null
        DrawableCompat.setTint(base, color)
        // Prevent NavigationMenuItemView from replacing the category color with itemIconTint.
        return object : DrawableWrapper(base) {
            override fun getConstantState(): ConstantState? = null
            override fun setTint(tintColor: Int) {}
            override fun setTintList(tint: ColorStateList?) {}
            override fun setTintMode(tintMode: PorterDuff.Mode?) {}
        }
    }

    private fun syncNavigationUi() {
        val currentActivity = activity ?: return
        val navigationView = binding?.navigationView ?: return
        val filter = viewModel.uiState.value.currentFilter
        val categoryId = viewModel.selectedCategoryId.value

        clearAllDrawerChecks(navigationView)

        when (filter) {
            TaskViewModel.TaskFilter.PENDING,
            TaskViewModel.TaskFilter.COMPLETED -> {
                uiDelegate.updateTabVisibility(true)
                uiDelegate.updateUI(currentActivity.getString(R.string.nav_all_tasks))
                navigationView.setCheckedItem(R.id.nav_all_tasks)
            }
            TaskViewModel.TaskFilter.ALL -> {
                uiDelegate.updateTabVisibility(false)
                uiDelegate.updateUI(currentActivity.getString(R.string.nav_all_tasks))
                navigationView.setCheckedItem(R.id.nav_all_tasks)
            }
            TaskViewModel.TaskFilter.SAVED -> {
                uiDelegate.updateTabVisibility(false)
                uiDelegate.updateUI(currentActivity.getString(R.string.nav_saved_tasks))
                navigationView.setCheckedItem(R.id.nav_saved_tasks)
            }
            TaskViewModel.TaskFilter.RECURRING -> {
                uiDelegate.updateTabVisibility(false)
                uiDelegate.updateUI(currentActivity.getString(R.string.nav_recurring_tasks))
                navigationView.setCheckedItem(R.id.nav_recurring)
            }
            TaskViewModel.TaskFilter.ARCHIVED -> {
                uiDelegate.updateTabVisibility(false)
                uiDelegate.updateUI(currentActivity.getString(R.string.nav_archive))
                navigationView.setCheckedItem(R.id.nav_archive)
            }
            TaskViewModel.TaskFilter.CATEGORY -> {
                uiDelegate.updateTabVisibility(false)
                val category = viewModel.categories.value.firstOrNull { it.id == categoryId }
                uiDelegate.updateUI(category?.name ?: currentActivity.getString(R.string.nav_all_tasks))
                if (category != null) {
                    navigationView.setCheckedItem(CATEGORY_MENU_ID_OFFSET + category.id)
                }
            }
        }
    }

    private fun clearAllDrawerChecks(navigationView: NavigationView) {
        listOf(
            R.id.nav_all_tasks,
            R.id.nav_saved_tasks,
            R.id.nav_recurring,
            R.id.nav_archive
        ).forEach { id ->
            navigationView.menu.findItem(id)?.isChecked = false
        }
        categoryMenuIds.keys.forEach { id ->
            navigationView.menu.findItem(id)?.isChecked = false
        }
    }

    private fun handleNavigationItemSelected(item: MenuItem): Boolean {
        val currentBinding = binding ?: return false
        val drawerLayout = currentBinding.drawerLayout
        val currentActivity = activity ?: return false

        when (item.itemId) {
            R.id.nav_all_tasks -> {
                viewModel.selectCategory(null)
                viewModel.loadTasks(TaskViewModel.TaskFilter.PENDING)
                currentBinding.viewPager.currentItem = 0
                drawerLayout.closeDrawer(GravityCompat.START)
                return true
            }
            R.id.nav_saved_tasks -> {
                viewModel.selectCategory(null)
                viewModel.loadTasks(TaskViewModel.TaskFilter.SAVED)
                drawerLayout.closeDrawer(GravityCompat.START)
                return true
            }
            R.id.nav_archive -> {
                viewModel.selectCategory(null)
                viewModel.loadTasks(TaskViewModel.TaskFilter.ARCHIVED)
                drawerLayout.closeDrawer(GravityCompat.START)
                return true
            }
            R.id.nav_recurring -> {
                viewModel.selectCategory(null)
                viewModel.loadTasks(TaskViewModel.TaskFilter.RECURRING)
                drawerLayout.closeDrawer(GravityCompat.START)
                return true
            }
            R.id.nav_manage_categories -> {
                drawerLayout.closeDrawer(GravityCompat.START)
                showManageCategoriesDialog()
                return false
            }
            R.id.nav_settings -> {
                drawerLayout.closeDrawer(GravityCompat.START)
                currentActivity.startActivity(Intent(currentActivity, SettingsActivity::class.java))
                return false
            }
            else -> {
                val categoryId = categoryMenuIds[item.itemId]
                if (categoryId != null) {
                    viewModel.selectCategory(categoryId)
                    viewModel.loadTasks(TaskViewModel.TaskFilter.CATEGORY)
                    drawerLayout.closeDrawer(GravityCompat.START)
                    return true
                }
            }
        }
        drawerLayout.closeDrawer(GravityCompat.START)
        return false
    }

    fun showManageCategoriesDialog() {
        val currentActivity = activity ?: return
        val dialogView = LayoutInflater.from(currentActivity).inflate(R.layout.dialog_manage_categories, null)
        val recyclerView = dialogView.findViewById<RecyclerView>(R.id.categoriesRecyclerView)
        val emptyText = dialogView.findViewById<TextView>(R.id.emptyCategoriesText)

        val adapter = CategoriesManageAdapter { category ->
            confirmDeleteCategory(category)
        }
        recyclerView.layoutManager = LinearLayoutManager(currentActivity)
        recyclerView.adapter = adapter

        val collectorJob = currentActivity.lifecycleScope.launch {
            viewModel.categories.collect { cats ->
                adapter.submitList(cats)
                val isEmpty = cats.isEmpty()
                emptyText.visibility = if (isEmpty) View.VISIBLE else View.GONE
                recyclerView.visibility = if (isEmpty) View.GONE else View.VISIBLE
            }
        }

        val dialog = MaterialAlertDialogBuilder(currentActivity)
            .setTitle(R.string.nav_manage_categories)
            .setView(dialogView)
            .setPositiveButton(R.string.add_category, null)
            .setNegativeButton(R.string.button_ok, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                showAddCategoryDialog()
            }
        }
        dialog.setOnDismissListener {
            collectorJob.cancel()
        }
        dialog.show()
    }

    private fun confirmDeleteCategory(category: Category) {
        val currentActivity = activity ?: return
        MaterialAlertDialogBuilder(currentActivity)
            .setMessage(currentActivity.getString(R.string.delete_category_confirm, category.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                currentActivity.lifecycleScope.launch {
                    viewModel.deleteCategory(category)
                }
            }
            .show()
    }

    fun showAddCategoryDialog() {
        val currentActivity = activity ?: return
        val dialogView = LayoutInflater.from(currentActivity).inflate(R.layout.dialog_add_category, null)
        val inputLayout = dialogView.findViewById<TextInputLayout>(R.id.categoryNameInputLayout)
        val nameEditText = dialogView.findViewById<TextInputEditText>(R.id.editCategoryName)
        val swatchGrid = dialogView.findViewById<GridLayout>(R.id.colorSwatchGrid)

        var selectedColor = CATEGORY_SWATCH_COLORS.first()
        val swatchCheckIcons = mutableListOf<Pair<Int, ImageView>>()
        val density = currentActivity.resources.displayMetrics.density
        val touchSizePx = (48 * density).toInt()
        val circleSizePx = (34 * density).toInt()
        val checkSizePx = (18 * density).toInt()

        CATEGORY_SWATCH_COLORS.forEachIndexed { index, color ->
            val container = FrameLayout(currentActivity).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = touchSizePx
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                }
                isClickable = true
                isFocusable = true
                contentDescription = currentActivity.getString(R.string.category_color_label) + " ${index + 1}"
            }

            val circleView = View(currentActivity).apply {
                layoutParams = FrameLayout.LayoutParams(circleSizePx, circleSizePx, Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }
            }

            val checkIcon = ImageView(currentActivity).apply {
                layoutParams = FrameLayout.LayoutParams(checkSizePx, checkSizePx, Gravity.CENTER)
                setImageResource(R.drawable.ic_check_circle_24dp)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                visibility = if (color == selectedColor) View.VISIBLE else View.GONE
            }

            container.addView(circleView)
            container.addView(checkIcon)
            swatchCheckIcons.add(color to checkIcon)

            container.setOnClickListener {
                selectedColor = color
                swatchCheckIcons.forEach { (swatchColor, iconView) ->
                    iconView.visibility = if (swatchColor == selectedColor) View.VISIBLE else View.GONE
                }
            }
            swatchGrid.addView(container)
        }

        nameEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                inputLayout.error = null
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val dialog = MaterialAlertDialogBuilder(currentActivity)
            .setTitle(R.string.add_category)
            .setView(dialogView)
            .setPositiveButton(R.string.add, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameEditText.text?.toString()?.trim().orEmpty()
                if (name.isBlank()) {
                    inputLayout.error = currentActivity.getString(R.string.category_name_required)
                    nameEditText.requestFocus()
                    return@setOnClickListener
                }
                currentActivity.lifecycleScope.launch {
                    viewModel.createCategory(name, selectedColor)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    fun showThemeSelectionDialog() {
        val currentActivity = activity ?: return
        SettingsDialogs.showThemeSelectionDialog(currentActivity) { selectedMode ->
            val msgRes = when (selectedMode) {
                AppCompatDelegate.MODE_NIGHT_NO -> R.string.theme_light
                AppCompatDelegate.MODE_NIGHT_YES -> R.string.theme_dark
                else -> R.string.theme_system_default
            }
            viewModel.postToast(currentActivity.getString(msgRes))
        }
    }

    fun showAboutDialog() {
        val currentActivity = activity ?: return
        SettingsDialogs.showAboutDialog(currentActivity)
    }

    fun startExportBackup() {
        val filename = backupDelegate.generateBackupFilename()
        exportBackupLauncher?.launch(filename)
    }

    fun startImportBackup() {
        importBackupLauncher?.launch(arrayOf("application/json", "text/plain"))
    }

    fun handleNotificationSettings() {
        notificationHelper.openNotificationSettings()
    }

    private class CategoriesManageAdapter(
        private val onDeleteClick: (Category) -> Unit
    ) : RecyclerView.Adapter<CategoriesManageAdapter.CategoryVH>() {

        private var items: List<Category> = emptyList()

        fun submitList(newItems: List<Category>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CategoryVH {
            val binding = ItemCategoryManageBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return CategoryVH(binding)
        }

        override fun onBindViewHolder(holder: CategoryVH, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class CategoryVH(private val binding: ItemCategoryManageBinding) :
            RecyclerView.ViewHolder(binding.root) {

            fun bind(category: Category) {
                binding.categoryColorDot.backgroundTintList = ColorStateList.valueOf(category.color)
                binding.categoryName.text = category.name
                binding.btnDeleteCategory.setOnClickListener { onDeleteClick(category) }
            }
        }
    }
}
