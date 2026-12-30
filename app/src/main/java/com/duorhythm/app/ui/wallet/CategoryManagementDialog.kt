package com.duorhythm.app.ui.wallet

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.duorhythm.app.R
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.model.TransactionCategoryItem
import com.duorhythm.app.databinding.DialogAddCategoryBinding
import com.duorhythm.app.ui.common.AppIconRegistry
import com.duorhythm.app.ui.common.ColorPickerHelper
import java.util.Locale

object CategoryManagementDialog {

    fun getCategoryIconRes(iconName: String): Int {
        return AppIconRegistry.getIconDrawable(iconName)
    }

    fun show(
        context: Context,
        dbHelper: DatabaseHelper,
        onChanged: (() -> Unit)? = null
    ) {
        create(context, dbHelper, onChanged).show()
    }

    fun create(
        context: Context,
        dbHelper: DatabaseHelper,
        onChanged: (() -> Unit)? = null
    ): AlertDialog {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_manage_categories, null)
        val rv = view.findViewById<RecyclerView>(R.id.rvManageCategories)
        val layoutEmpty = view.findViewById<com.duorhythm.app.ui.custom.DuoEmptyStateView>(R.id.layoutEmptyCategories)
        val btnAdd = view.findViewById<MaterialButton>(R.id.btnDialogAddCategory)
        val btnDone = view.findViewById<MaterialButton>(R.id.btnDoneManageCategories)

        val categories = mutableListOf<TransactionCategoryItem>()
        lateinit var adapter: ManageCategoriesAdapter

        val dialog = AlertDialog.Builder(context)
            .setView(view)
            .create()

        fun refreshList() {
            categories.clear()
            categories.addAll(dbHelper.getAllTransactionCategories())
            if (categories.isEmpty()) {
                layoutEmpty.visibility = View.VISIBLE
                rv.visibility = View.GONE
                layoutEmpty.setState(
                    iconRes = R.drawable.ic_category,
                    title = com.duorhythm.app.util.MicroCopyPool.get(context, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_CATEGORIES_TITLE),
                    subtitle = com.duorhythm.app.util.MicroCopyPool.get(context, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_CATEGORIES_SUBTITLE),
                    actionText = "+ Add Category"
                ) {
                    btnAdd.performClick()
                }
            } else {
                layoutEmpty.visibility = View.GONE
                rv.visibility = View.VISIBLE
            }
            adapter.notifyDataSetChanged()
            onChanged?.invoke()
        }

        adapter = ManageCategoriesAdapter(
            context = context,
            items = categories,
            onEdit = { item ->
                showAddOrEditCategoryDialog(context, dbHelper, item) {
                    refreshList()
                }
            },
            onDelete = { item ->
                val linkedCount = dbHelper.getTransactionCountByCategory(item.name)
                if (linkedCount > 0) {
                    AlertDialog.Builder(context)
                        .setTitle("Warning: Linked Transactions")
                        .setMessage("There are $linkedCount recorded transactions linked to '${item.name}'. Deleting it will reassign these records to 'Uncategorized'. Delete anyway?")
                        .setPositiveButton("Reassign & Delete") { _, _ ->
                            dbHelper.deleteCategoryAndReassignTransactions(item.id, item.name, "Uncategorized")
                            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                context,
                                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                                "🗑️",
                                targetWindow = dialog.window
                            )
                            com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Deleted '${item.name}' and reassigned $linkedCount transactions to 'Uncategorized'")
                            refreshList()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                } else {
                    AlertDialog.Builder(context)
                        .setTitle("Delete Category")
                        .setMessage("Are you sure you want to delete '${item.name}'?")
                        .setPositiveButton("Delete") { _, _ ->
                            dbHelper.deleteTransactionCategory(item.id)
                            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                context,
                                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                                "🗑️",
                                targetWindow = dialog.window
                            )
                            com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Deleted '${item.name}'")
                            refreshList()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
        )

        rv.layoutManager = LinearLayoutManager(context)
        rv.adapter = adapter
        refreshList()

        btnAdd.setOnClickListener {
            showAddOrEditCategoryDialog(context, dbHelper, null) {
                refreshList()
            }
        }

        btnDone.setOnClickListener {
            dialog.dismiss()
        }

        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        return dialog
    }

    fun showAddOrEditCategoryDialog(
        context: Context,
        dbHelper: DatabaseHelper,
        itemToEdit: TransactionCategoryItem? = null,
        suggestedName: String = "",
        initialType: String = "EXPENSE",
        onSaved: ((TransactionCategoryItem) -> Unit)? = null
    ) {
        val binding = DialogAddCategoryBinding.inflate(LayoutInflater.from(context))
        val dialog = AlertDialog.Builder(context)
            .setView(binding.root)
            .create()

        val isEdit = itemToEdit != null
        binding.tvCategoryDialogTitle.text = if (isEdit) "Edit Category" else "Add New Category"
        binding.tvCategoryDialogSubtitle.text = if (isEdit) "Update category details." else "Choose name, type, color, and icon."
        binding.btnSaveCategory.text = if (isEdit) "Save Changes" else "Create"

        val initialName = itemToEdit?.name ?: suggestedName
        binding.etCategoryName.setText(initialName)
        if (initialName.isNotEmpty()) {
            binding.etCategoryName.setSelection(initialName.length)
        }

        // Smart Context-Aware Default
        val targetType = (itemToEdit?.type ?: initialType).uppercase(Locale.US)
        when (targetType) {
            "INCOME" -> binding.toggleCategoryType.check(R.id.btnTypeIncome)
            "BOTH" -> binding.toggleCategoryType.check(R.id.btnTypeBoth)
            else -> binding.toggleCategoryType.check(R.id.btnTypeExpense)
        }

        fun updateTypeToggleUi() {
            val checkedId = binding.toggleCategoryType.checkedButtonId
            val buttons = listOf(
                Pair(binding.btnTypeExpense, R.id.btnTypeExpense),
                Pair(binding.btnTypeIncome, R.id.btnTypeIncome),
                Pair(binding.btnTypeBoth, R.id.btnTypeBoth)
            )
            for ((btn, id) in buttons) {
                if (id == checkedId) {
                    btn.setBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.accent_cyan_primary))
                    btn.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.on_primary))
                    btn.strokeColor = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(context, R.color.accent_cyan_glow))
                } else {
                    btn.setBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.surface_variant))
                    btn.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.text_secondary))
                    btn.strokeColor = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(context, R.color.card_stroke))
                }
            }
        }
        binding.toggleCategoryType.addOnButtonCheckedListener { _, _, _ ->
            updateTypeToggleUi()
        }
        updateTypeToggleUi()

        var selectedColor = itemToEdit?.colorHex ?: "#0284C7"
        var selectedIcon = itemToEdit?.icon ?: "wallet"

        var updateIconsRow: ((String, String) -> Unit)? = null
        var updateColorsRow: ((String) -> Unit)? = null

        fun updateUiColors() {
            val parsedColor = try { Color.parseColor(selectedColor) } catch (_: Exception) { Color.parseColor("#0284C7") }
            binding.btnSaveCategory.backgroundTintList = ColorStateList.valueOf(parsedColor)
            updateIconsRow?.invoke(selectedIcon, selectedColor)
        }

        val fm = (context as? androidx.fragment.app.FragmentActivity)?.supportFragmentManager
        updateIconsRow = AppIconRegistry.setupQuickPickIconsRow(
            context = context,
            container = binding.layoutCategoryIcons,
            initialIcon = selectedIcon,
            fragmentManager = fm,
            initialAccentColor = selectedColor
        ) { newIcon ->
            selectedIcon = newIcon
            updateIconsRow?.invoke(selectedIcon, selectedColor)
        }

        updateColorsRow = ColorPickerHelper.setupPaletteRow(
            context = context,
            container = binding.layoutCategoryColors,
            initialColor = selectedColor
        ) { newColor ->
            selectedColor = newColor
            updateUiColors()
        }

        updateUiColors()

        binding.btnCancelCategory.setOnClickListener {
            dialog.dismiss()
        }

        binding.btnSaveCategory.setOnClickListener {
            val name = binding.etCategoryName.text?.toString()?.trim().orEmpty()
            if (name.isBlank()) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Category name cannot be empty")
                return@setOnClickListener
            }

            val type = when (binding.toggleCategoryType.checkedButtonId) {
                R.id.btnTypeIncome -> "INCOME"
                R.id.btnTypeBoth -> "BOTH"
                else -> "EXPENSE"
            }

            if (itemToEdit == null) {
                val existing = dbHelper.getTransactionCategoryByName(name)
                if (existing != null) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Category '$name' already exists")
                    onSaved?.invoke(existing)
                } else {
                    val newId = dbHelper.insertTransactionCategory(name, type, selectedColor, selectedIcon)
                    if (newId > 0L) {
                        com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                            context,
                            com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                            "🏷️"
                        )
                    }
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Category '$name' created")
                    val created = TransactionCategoryItem(
                        id = newId,
                        name = name,
                        type = type,
                        isDefault = false,
                        colorHex = selectedColor,
                        icon = selectedIcon
                    )
                    onSaved?.invoke(created)
                }
            } else {
                dbHelper.updateTransactionCategory(itemToEdit.id, name, type, selectedColor, selectedIcon)
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Category updated")
                val updated = itemToEdit.copy(
                    name = name,
                    type = type,
                    colorHex = selectedColor,
                    icon = selectedIcon
                )
                onSaved?.invoke(updated)
            }
            dialog.dismiss()
        }

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
    }

    data class CategoryFormData(
        val name: String,
        val type: String,
        val colorHex: String,
        val icon: String
    )

    fun buildCategoryFormView(
        context: Context,
        initialName: String,
        initialType: String,
        initialColor: String,
        initialIcon: String
    ): Pair<View, () -> CategoryFormData> {
        val binding = DialogAddCategoryBinding.inflate(LayoutInflater.from(context))
        binding.tvCategoryDialogTitle.visibility = View.GONE
        binding.tvCategoryDialogSubtitle.visibility = View.GONE
        binding.btnCancelCategory.visibility = View.GONE
        binding.btnSaveCategory.visibility = View.GONE

        binding.etCategoryName.setText(initialName)
        if (initialName.isNotEmpty()) {
            binding.etCategoryName.setSelection(initialName.length)
        }

        val targetType = initialType.uppercase(Locale.US)
        when (targetType) {
            "INCOME" -> binding.toggleCategoryType.check(R.id.btnTypeIncome)
            "BOTH" -> binding.toggleCategoryType.check(R.id.btnTypeBoth)
            else -> binding.toggleCategoryType.check(R.id.btnTypeExpense)
        }

        fun updateTypeToggleUi() {
            val checkedId = binding.toggleCategoryType.checkedButtonId
            val buttons = listOf(
                Pair(binding.btnTypeExpense, R.id.btnTypeExpense),
                Pair(binding.btnTypeIncome, R.id.btnTypeIncome),
                Pair(binding.btnTypeBoth, R.id.btnTypeBoth)
            )
            for ((btn, id) in buttons) {
                if (id == checkedId) {
                    btn.setBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.accent_cyan_primary))
                    btn.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.on_primary))
                    btn.strokeColor = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(context, R.color.accent_cyan_glow))
                } else {
                    btn.setBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.surface_variant))
                    btn.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.text_secondary))
                    btn.strokeColor = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(context, R.color.card_stroke))
                }
            }
        }
        binding.toggleCategoryType.addOnButtonCheckedListener { _, _, _ ->
            updateTypeToggleUi()
        }
        updateTypeToggleUi()

        var selectedColor = initialColor
        var selectedIcon = initialIcon

        var updateIconsRow: ((String, String) -> Unit)? = null
        var updateColorsRow: ((String) -> Unit)? = null

        val fm = (context as? androidx.fragment.app.FragmentActivity)?.supportFragmentManager
        updateIconsRow = AppIconRegistry.setupQuickPickIconsRow(
            context = context,
            container = binding.layoutCategoryIcons,
            initialIcon = selectedIcon,
            fragmentManager = fm,
            initialAccentColor = selectedColor
        ) { newIcon ->
            selectedIcon = newIcon
            updateIconsRow?.invoke(selectedIcon, selectedColor)
        }

        updateColorsRow = ColorPickerHelper.setupPaletteRow(
            context = context,
            container = binding.layoutCategoryColors,
            initialColor = selectedColor
        ) { newColor ->
            selectedColor = newColor
            updateIconsRow?.invoke(selectedIcon, selectedColor)
        }

        val getter = {
            val name = binding.etCategoryName.text?.toString()?.trim().orEmpty()
            val type = when (binding.toggleCategoryType.checkedButtonId) {
                R.id.btnTypeIncome -> "INCOME"
                R.id.btnTypeBoth -> "BOTH"
                else -> "EXPENSE"
            }
            CategoryFormData(name, type, selectedColor, selectedIcon)
        }

        return Pair(binding.root, getter)
    }

    private class ManageCategoriesAdapter(
        private val context: Context,
        private val items: List<TransactionCategoryItem>,
        private val onEdit: (TransactionCategoryItem) -> Unit,
        private val onDelete: (TransactionCategoryItem) -> Unit
    ) : RecyclerView.Adapter<ManageCategoriesAdapter.ViewHolder>() {

        class ViewHolder(v: View) : RecyclerView.ViewHolder(v) {
            val ivIcon: ImageView = v.findViewById(R.id.ivManageCategoryIcon)
            val tvName: TextView = v.findViewById(R.id.tvManageCategoryName)
            val tvType: TextView = v.findViewById(R.id.tvManageCategoryType)
            val btnEdit: ImageButton = v.findViewById(R.id.btnManageCategoryEdit)
            val btnDelete: ImageButton = v.findViewById(R.id.btnManageCategoryDelete)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val v = LayoutInflater.from(context).inflate(R.layout.item_manage_category, parent, false)
            return ViewHolder(v)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.tvName.text = item.name
            holder.tvType.text = if (item.type == "BOTH") "Income & Expense" else item.type.lowercase().replaceFirstChar { it.uppercase() }

            holder.ivIcon.setImageResource(getCategoryIconRes(item.icon))
            holder.ivIcon.imageTintList = ColorStateList.valueOf(Color.WHITE) // theme-ignore: white icon on saturated category circle
            try {
                holder.ivIcon.backgroundTintList = ColorStateList.valueOf(Color.parseColor(item.colorHex))
            } catch (_: Exception) {
                holder.ivIcon.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#0284C7"))
            }

            holder.btnEdit.setOnClickListener { onEdit(item) }
            holder.btnDelete.setOnClickListener { onDelete(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
