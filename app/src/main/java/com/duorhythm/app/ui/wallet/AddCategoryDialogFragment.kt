package com.duorhythm.app.ui.wallet

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import com.duorhythm.app.R
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.databinding.DialogAddCategoryBinding
import com.duorhythm.app.ui.common.AppIconRegistry
import com.duorhythm.app.ui.common.ColorPickerHelper

class AddCategoryDialogFragment : DialogFragment() {

    private var _binding: DialogAddCategoryBinding? = null
    private val binding get() = _binding!!

    private var onCategoryCreatedListener: (() -> Unit)? = null

    fun setOnCategoryCreatedListener(listener: () -> Unit) {
        this.onCategoryCreatedListener = listener
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        _binding = DialogAddCategoryBinding.inflate(layoutInflater)
        val context = requireContext()
        val dbHelper = DatabaseHelper.getInstance(context)

        var selectedColor = "#0284C7"
        var selectedIcon = "ic_wallet"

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

        var updateIconsRow: ((String, String) -> Unit)? = null
        var updateColorsRow: ((String) -> Unit)? = null

        fun updateUiColors() {
            val parsedColor = try { Color.parseColor(selectedColor) } catch (_: Exception) { Color.parseColor("#0284C7") }
            binding.btnSaveCategory.backgroundTintList = ColorStateList.valueOf(parsedColor)
            updateIconsRow?.invoke(selectedIcon, selectedColor)
        }

        updateIconsRow = AppIconRegistry.setupQuickPickIconsRow(
            context = context,
            container = binding.layoutCategoryIcons,
            initialIcon = selectedIcon,
            fragmentManager = childFragmentManager,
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

        val dialog = AlertDialog.Builder(context)
            .setView(binding.root)
            .create()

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

            val existing = dbHelper.getTransactionCategoryByName(name)
            if (existing != null) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Category '$name' already exists")
            } else {
                val newId = dbHelper.insertTransactionCategory(name, type, selectedColor, selectedIcon)
                if (newId > 0L) {
                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                        activity,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                        "🏷️"
                    )
                }
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Category '$name' added")
            }

            onCategoryCreatedListener?.invoke()
            dialog.dismiss()
        }

        return dialog
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "AddCategoryDialogFragment"

        fun newInstance(): AddCategoryDialogFragment {
            return AddCategoryDialogFragment()
        }
    }
}
