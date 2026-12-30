package com.duorhythm.app.ui.wallet

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.duorhythm.app.R
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.model.DueDebtItem
import com.duorhythm.app.databinding.BottomSheetDuesDebtsBinding
import com.duorhythm.app.databinding.DialogAddDueDebtBinding
import com.duorhythm.app.databinding.DialogSettleDueDebtBinding
import com.duorhythm.app.util.CurrencyUtils
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class DuesDebtsBottomSheetDialog : BottomSheetDialogFragment() {

    companion object {
        private const val ARG_CURRENCY_SYMBOL = "arg_currency_symbol"
        private const val ARG_CURRENCY_CODE = "arg_currency_code"

        fun newInstance(currencySymbol: String = "৳", currencyCode: String = "BDT"): DuesDebtsBottomSheetDialog {
            return DuesDebtsBottomSheetDialog().apply {
                arguments = Bundle().apply {
                    putString(ARG_CURRENCY_SYMBOL, currencySymbol)
                    putString(ARG_CURRENCY_CODE, currencyCode)
                }
            }
        }
    }

    private var _binding: BottomSheetDuesDebtsBinding? = null
    private val binding get() = _binding!!

    private lateinit var dbHelper: DatabaseHelper
    private lateinit var adapter: DuesDebtsAdapter
    private val inFlightDeleteIds = mutableSetOf<Long>()

    private var currentSymbol = "৳"
    private var currentCurrency = "BDT"
    private var currentFilter = "ALL" // "ALL", "LENT", "BORROWED", "SETTLED"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentSymbol = arguments?.getString(ARG_CURRENCY_SYMBOL, "৳") ?: "৳"
        currentCurrency = arguments?.getString(ARG_CURRENCY_CODE, "BDT") ?: "BDT"
        dbHelper = DatabaseHelper.getInstance(requireContext())
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            if (bottomSheet != null) {
                bottomSheet.setBackgroundResource(R.drawable.bg_sheet_obsidian)
                val behavior = BottomSheetBehavior.from(bottomSheet)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetDuesDebtsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.duorhythm.app.util.ViewAnimationExtensions.applySpringToAllButtons(view)
        setupRecyclerView()
        setupListeners()
        loadData()
    }

    private fun setupRecyclerView() {
        adapter = DuesDebtsAdapter(
            items = emptyList(),
            currencySymbol = currentSymbol,
            onSettleClick = { item -> showSettleDialog(item) },
            onEditClick = { item -> showAddOrEditDueDebtDialog(item) },
            onDeleteClick = { item -> confirmDelete(item) },
            onItemClick = { item ->
                if (item.status.equals("UNPAID", ignoreCase = true)) {
                    showSettleDialog(item)
                } else {
                    showAddOrEditDueDebtDialog(item)
                }
            }
        )
        binding.rvDuesDebts.layoutManager = LinearLayoutManager(requireContext())
        binding.rvDuesDebts.adapter = adapter
        binding.rvDuesDebts.itemAnimator = com.duorhythm.app.util.SmoothGapCollapseAnimator()
    }

    private fun setupListeners() {
        binding.btnAddDueDebtHeader.setOnClickListener {
            showAddOrEditDueDebtDialog()
        }

        binding.chipGroupDueFilter.setOnCheckedChangeListener { _, checkedId ->
            currentFilter = when (checkedId) {
                R.id.chipFilterLent -> "LENT"
                R.id.chipFilterBorrowed -> "BORROWED"
                R.id.chipFilterSettled -> "SETTLED"
                else -> "ALL"
            }
            loadData()
        }
    }

    private fun loadData() {
        val activeProfileId = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(requireContext())
        val allItems = dbHelper.getAllDuesDebts(activeProfileId)
        val bucketNames = dbHelper.getAllWalletBuckets(activeProfileId).associate { it.id to it.name }

        val summary = dbHelper.getDuesDebtsSummary(activeProfileId)
        binding.tvTotalLent.text = String.format(Locale.US, "+%s%,.2f", currentSymbol, summary.first)
        binding.tvTotalBorrowed.text = String.format(Locale.US, "-%s%,.2f", currentSymbol, summary.second)

        val filtered = when (currentFilter) {
            "LENT" -> allItems.filter { it.type.equals("LENT", ignoreCase = true) && it.status.equals("UNPAID", ignoreCase = true) }
            "BORROWED" -> allItems.filter { it.type.equals("BORROWED", ignoreCase = true) && it.status.equals("UNPAID", ignoreCase = true) }
            "SETTLED" -> allItems.filter { it.status.equals("SETTLED", ignoreCase = true) }
            else -> allItems
        }

        adapter.updateData(filtered, currentSymbol, bucketNames)

        if (filtered.isEmpty()) {
            binding.rvDuesDebts.visibility = View.GONE
            binding.layoutEmptyDues.visibility = View.VISIBLE
            binding.layoutEmptyDues.setState(
                iconRes = R.drawable.ic_verified,
                title = com.duorhythm.app.util.MicroCopyPool.get(requireContext(), com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_DUES_TITLE),
                subtitle = com.duorhythm.app.util.MicroCopyPool.get(requireContext(), com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_DUES_SUBTITLE),
                actionText = "+ Add Record"
            ) {
                showAddOrEditDueDebtDialog()
            }
            binding.layoutEmptyDues.setAccentColor(Color.parseColor("#34D399"))
        } else {
            binding.rvDuesDebts.visibility = View.VISIBLE
            binding.layoutEmptyDues.visibility = View.GONE
        }
    }

    private fun showAddOrEditDueDebtDialog(existing: DueDebtItem? = null) {
        val isEdit = existing != null
        val isSettled = existing?.status?.equals("SETTLED", ignoreCase = true) == true
        val dialogBinding = DialogAddDueDebtBinding.inflate(layoutInflater)
        dialogBinding.tvAddDueTitle.text = if (isEdit) "Edit Due / Debt" else "Record Due / Debt"
        dialogBinding.btnSaveDueDebt.text = if (isEdit) "Update Record" else "Save Record"
        dialogBinding.tilDueAmount.hint = "Amount ($currentSymbol - $currentCurrency)"
        val whiteText = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.text_primary_white)
        val slateHint = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.text_secondary_slate)
        listOf(
            dialogBinding.etDueAmount,
            dialogBinding.etDuePersonName,
            dialogBinding.etDueContact,
            dialogBinding.etDueDate,
            dialogBinding.etDueNotes
        ).forEach { et ->
            et.setTextColor(whiteText)
            et.setHintTextColor(slateHint)
        }

        var selectedType = if (existing?.type.equals("BORROWED", ignoreCase = true)) "BORROWED" else "LENT"
        dialogBinding.toggleDueType.check(if (selectedType == "LENT") R.id.btnTypeLent else R.id.btnTypeBorrowed)

        val unselectedStroke = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.card_stroke)
        val unselectedText = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.text_secondary)
        val isNight = com.duorhythm.app.data.local.pref.ThemeManager.isNightActive(requireContext())

        fun updateToggleStyles(isLent: Boolean) {
            if (isLent) {
                dialogBinding.btnTypeLent.setBackgroundColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.chip_tint_work_bg))
                dialogBinding.btnTypeLent.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.accent_emerald_work))
                dialogBinding.btnTypeLent.strokeColor = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.chip_tint_work_stroke))

                dialogBinding.btnTypeBorrowed.setBackgroundColor(Color.TRANSPARENT)
                dialogBinding.btnTypeBorrowed.setTextColor(unselectedText)
                dialogBinding.btnTypeBorrowed.strokeColor = ColorStateList.valueOf(unselectedStroke)
            } else {
                dialogBinding.btnTypeBorrowed.setBackgroundColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.chip_tint_rose_bg))
                dialogBinding.btnTypeBorrowed.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.accent_rose_danger))
                dialogBinding.btnTypeBorrowed.strokeColor = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.chip_tint_rose_stroke))

                dialogBinding.btnTypeLent.setBackgroundColor(Color.TRANSPARENT)
                dialogBinding.btnTypeLent.setTextColor(unselectedText)
                dialogBinding.btnTypeLent.strokeColor = ColorStateList.valueOf(unselectedStroke)
            }
        }
        updateToggleStyles(selectedType == "LENT")

        dialogBinding.toggleDueType.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val isLent = (checkedId == R.id.btnTypeLent)
                selectedType = if (isLent) "LENT" else "BORROWED"
                updateToggleStyles(isLent)
            }
        }

        if (existing != null) {
            val formattedAmount = if (existing.amount % 1.0 == 0.0) {
                existing.amount.toLong().toString()
            } else {
                existing.amount.toString()
            }
            dialogBinding.etDueAmount.setText(formattedAmount)
            dialogBinding.etDuePersonName.setText(existing.personName)
            dialogBinding.etDueContact.setText(existing.phoneOrContact)
            dialogBinding.etDueDate.setText(existing.dueDate)
            dialogBinding.etDueNotes.setText(existing.notes)
        }

        val activeProfileId = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(requireContext())
        val buckets = dbHelper.getAllWalletBuckets(activeProfileId)
        val prefs = requireContext().getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        if (buckets.isEmpty()) {
            dialogBinding.cbSyncWalletDue.isChecked = false
            dialogBinding.cbSyncWalletDue.visibility = View.GONE
            dialogBinding.tilDueAccount.visibility = View.GONE
        } else {
            val bucketAdapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_dropdown_item_1line,
                buckets.map { it.name }
            )
            dialogBinding.actvDueAccount.setAdapter(bucketAdapter)
            val lastUsedBucketId = prefs.getLong("last_used_wallet_account_id", -1L)
            val preselectedBucket = buckets.find { it.id == (existing?.linkedBucketId ?: -1L) }
                ?: buckets.find { it.id == lastUsedBucketId }
                ?: buckets.first()
            dialogBinding.actvDueAccount.setText(preselectedBucket.name, false)
            dialogBinding.actvDueAccount.setOnClickListener { dialogBinding.actvDueAccount.showDropDown() }

            val initiallySynced = existing != null && existing.linkedTransactionId > 0L
            dialogBinding.cbSyncWalletDue.isChecked = initiallySynced
            dialogBinding.tilDueAccount.visibility = if (initiallySynced) View.VISIBLE else View.GONE
            dialogBinding.cbSyncWalletDue.setOnCheckedChangeListener { _, isChecked ->
                dialogBinding.tilDueAccount.visibility = if (isChecked) View.VISIBLE else View.GONE
            }
        }

        if (isSettled) {
            dialogBinding.toggleDueType.isEnabled = false
            dialogBinding.btnTypeLent.isEnabled = false
            dialogBinding.btnTypeBorrowed.isEnabled = false
            dialogBinding.etDueAmount.isEnabled = false
            dialogBinding.cbSyncWalletDue.isEnabled = false
            dialogBinding.tilDueAccount.isEnabled = false
            dialogBinding.actvDueAccount.isEnabled = false
            dialogBinding.cbSyncWalletDue.alpha = 0.5f
            dialogBinding.tilDueAccount.alpha = 0.5f
        }

        // Date Picker on Due Date
        dialogBinding.etDueDate.setOnClickListener {
            val cal = Calendar.getInstance()
            val dpd = DatePickerDialog(
                requireContext(),
                { _, year, month, dayOfMonth ->
                    val chosen = Calendar.getInstance().apply {
                        set(year, month, dayOfMonth)
                    }
                    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    dialogBinding.etDueDate.setText(sdf.format(chosen.time))
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            )
            dpd.show()
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnSaveDueDebt.setOnClickListener {
            val amountStr = dialogBinding.etDueAmount.text?.toString()?.trim().orEmpty()
            if (amountStr.isEmpty()) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(requireContext(), "Please enter an amount")
                dialogBinding.etDueAmount.requestFocus()
                return@setOnClickListener
            }

            val enteredAmount = amountStr.toDoubleOrNull() ?: 0.0
            if (enteredAmount <= 0.0) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(requireContext(), "Please enter a valid amount greater than 0")
                return@setOnClickListener
            }

            val personName = dialogBinding.etDuePersonName.text?.toString()?.trim().orEmpty()
            if (personName.isEmpty()) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(requireContext(), "Please enter person's name")
                dialogBinding.etDuePersonName.requestFocus()
                return@setOnClickListener
            }

            val contact = dialogBinding.etDueContact.text?.toString()?.trim().orEmpty()
            val dueDate = dialogBinding.etDueDate.text?.toString()?.trim().orEmpty()
            val notes = dialogBinding.etDueNotes.text?.toString()?.trim().orEmpty()
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

            val syncWallet = dialogBinding.cbSyncWalletDue.isChecked && buckets.isNotEmpty() && !isSettled
            val chosenBucketId = if (syncWallet) {
                val selectedName = dialogBinding.actvDueAccount.text?.toString()?.trim().orEmpty()
                val chosenBucket = buckets.firstOrNull { it.name.equals(selectedName, ignoreCase = true) } ?: buckets.first()
                prefs.edit().putLong("last_used_wallet_account_id", chosenBucket.id).apply()
                chosenBucket.id
            } else {
                0L
            }

            if (existing == null) {
                val item = DueDebtItem(
                    profileId = activeProfileId,
                    personName = personName,
                    phoneOrContact = contact,
                    amount = enteredAmount,
                    dueDate = dueDate,
                    type = selectedType,
                    status = "UNPAID",
                    notes = notes,
                    createdAt = today,
                    linkedBucketId = chosenBucketId
                )

                val insertedId = try {
                    dbHelper.insertDueDebtWithWalletSync(item, syncWallet, chosenBucketId, currentCurrency)
                } catch (_: Exception) {
                    -1L
                }
                if (insertedId <= 0L) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(
                        requireContext(),
                        "Failed to save record. Please try again."
                    )
                    return@setOnClickListener
                }

                val saved = dbHelper.getDueDebtById(insertedId) ?: item.copy(id = insertedId)
                com.duorhythm.app.scheduler.DueDebtAlarmScheduler.scheduleDueDebtAlarm(requireContext(), saved)
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    activity,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                    "🤝",
                    targetWindow = this@DuesDebtsBottomSheetDialog.dialog?.window
                )
                val typeLabel = if (selectedType == "LENT") "Lent due" else "Borrowed debt"
                com.duorhythm.app.ui.custom.DuoAlertBanner.success(requireContext(), "Recorded $typeLabel for $personName")
            } else {
                val updatedItem = existing.copy(
                    personName = personName,
                    phoneOrContact = contact,
                    amount = if (isSettled) existing.amount else enteredAmount,
                    dueDate = dueDate,
                    type = if (isSettled) existing.type else selectedType,
                    notes = notes
                )
                val updated = try {
                    dbHelper.updateDueDebtWithWalletSync(existing, updatedItem, syncWallet, chosenBucketId, currentCurrency)
                } catch (_: Exception) {
                    false
                }
                if (!updated) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(
                        requireContext(),
                        "Failed to save record. Please try again."
                    )
                    return@setOnClickListener
                }

                val reloaded = dbHelper.getDueDebtById(existing.id) ?: updatedItem
                com.duorhythm.app.scheduler.DueDebtAlarmScheduler.scheduleDueDebtAlarm(requireContext(), reloaded)
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    activity,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                    "✏️",
                    targetWindow = this@DuesDebtsBottomSheetDialog.dialog?.window
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(requireContext(), "Updated record for $personName")
            }

            com.duorhythm.app.MainActivity.notifyBadgeDataChanged(com.duorhythm.app.ui.common.MainPagerAdapter.INDEX_WALLET)
            dialog.dismiss()
            loadData()
            WalletDataSyncManager.notifyChanged()
        }

        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
        dialogBinding.etDueAmount.requestFocus()
    }

    private fun showSettleDialog(item: DueDebtItem) {
        val dialogBinding = DialogSettleDueDebtBinding.inflate(layoutInflater)
        dialogBinding.tvSettlePerson.text = item.personName
        val formattedAmt = CurrencyUtils.formatRawCurrency(item.amount, currentSymbol)
        val isLent = item.type.equals("LENT", ignoreCase = true)

        if (isLent) {
            dialogBinding.tvSettleTitle.text = "Settle Received Due"
            dialogBinding.tvSettleSubtitle.text = "Confirm you have received back the lent funds from ${item.personName}."
            dialogBinding.tvSettleAmount.text = "+$formattedAmt"
            dialogBinding.tvSettleAmount.setTextColor(Color.parseColor("#34D399"))
            dialogBinding.tilSettleAccount.hint = "Deposit Account (To Account)"
            dialogBinding.btnConfirmSettle.text = "✓ Confirm Received & Settle"
            dialogBinding.btnConfirmSettle.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#059669"))
        } else {
            dialogBinding.tvSettleTitle.text = "Settle Paid Debt"
            dialogBinding.tvSettleSubtitle.text = "Confirm you have paid back your borrowed debt to ${item.personName}."
            dialogBinding.tvSettleAmount.text = "-$formattedAmt"
            dialogBinding.tvSettleAmount.setTextColor(Color.parseColor("#F87171"))
            dialogBinding.tilSettleAccount.hint = "Payment Account (From Account)"
            dialogBinding.btnConfirmSettle.text = "✓ Confirm Paid & Settle"
            dialogBinding.btnConfirmSettle.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#991B1B"))
        }

        val activeProfileId = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(requireContext())
        val buckets = dbHelper.getAllWalletBuckets(activeProfileId)
        if (buckets.isEmpty()) {
            dialogBinding.cbLogTransaction.isChecked = false
            dialogBinding.cbLogTransaction.visibility = View.GONE
            dialogBinding.tilSettleAccount.visibility = View.GONE
        } else {
            val bucketNames = buckets.map { it.name }
            val bucketAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, bucketNames)
            dialogBinding.actvSettleAccount.setAdapter(bucketAdapter)
            val prefs = requireContext().getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
            val lastUsedBucketId = prefs.getLong("last_used_wallet_account_id", -1L)
            val defaultBucket = buckets.find { it.id == item.linkedBucketId && item.linkedBucketId > 0L }
                ?: buckets.find { it.id == lastUsedBucketId }
                ?: buckets.first()
            dialogBinding.actvSettleAccount.setText(defaultBucket.name, false)
            dialogBinding.actvSettleAccount.setOnClickListener { dialogBinding.actvSettleAccount.showDropDown() }

            dialogBinding.cbLogTransaction.setOnCheckedChangeListener { _, isChecked ->
                dialogBinding.tilSettleAccount.visibility = if (isChecked) View.VISIBLE else View.GONE
            }
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnConfirmSettle.setOnClickListener {
            val shouldLog = dialogBinding.cbLogTransaction.isChecked && buckets.isNotEmpty()
            val note = dialogBinding.etSettleNote.text?.toString()?.trim().orEmpty()

            var chosenBucketId: Long? = null
            if (shouldLog) {
                val selectedName = dialogBinding.actvSettleAccount.text?.toString()?.trim().orEmpty()
                val selectedBucket = buckets.firstOrNull { it.name.equals(selectedName, ignoreCase = true) } ?: buckets.first()
                chosenBucketId = selectedBucket.id
            }

            val settled = dbHelper.settleDueDebt(
                id = item.id,
                bucketId = chosenBucketId,
                recordTransaction = shouldLog,
                note = note,
                currency = currentCurrency
            )

            if (settled) {
                com.duorhythm.app.scheduler.DueDebtAlarmScheduler.cancelDueDebtAlarm(requireContext(), item.id)
                com.duorhythm.app.MainActivity.notifyBadgeDataChanged(com.duorhythm.app.ui.common.MainPagerAdapter.INDEX_WALLET)
                dialog.dismiss()
                loadData()
                WalletDataSyncManager.notifyChanged()
                val settleEffect = if (item.type == "LENT") {
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.MONEY_IN
                } else {
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.MONEY_OUT
                }
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    activity,
                    settleEffect,
                    targetWindow = this@DuesDebtsBottomSheetDialog.dialog?.window
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.success(
                    requireContext(),
                    com.duorhythm.app.util.MicroCopyPool.get(requireContext(), com.duorhythm.app.util.MicroCopyPool.Slot.DUE_SETTLED)
                )
            } else {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(requireContext(), "Failed to settle record")
            }
        }

        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
    }

    private fun confirmDelete(item: DueDebtItem) {
        val hasWalletLink = item.linkedTransactionId > 0L || item.settlementTransactionId > 0L
        var revertCheckBox: android.widget.CheckBox? = null
        val builder = AlertDialog.Builder(requireContext())
            .setTitle("Delete Record")
            .setMessage("Remove record for '${item.personName}' (${CurrencyUtils.formatRawCurrency(item.amount, currentSymbol)})?")

        if (hasWalletLink) {
            val container = android.widget.LinearLayout(requireContext()).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                val pad = (16 * resources.displayMetrics.density).toInt()
                setPadding(pad, 0, pad, 0)
            }
            val cb = android.widget.CheckBox(requireContext()).apply {
                text = "Also revert linked wallet transaction(s)"
                isChecked = true
            }
            revertCheckBox = cb
            container.addView(cb)
            builder.setView(container)
        }

        builder.setPositiveButton("Delete") { _, _ ->
            if (!inFlightDeleteIds.add(item.id)) return@setPositiveButton
            try {
                val ctx = context ?: return@setPositiveButton
                val appCtx = ctx.applicationContext
                val revertTx = revertCheckBox?.isChecked ?: false
                dbHelper.deleteDueDebt(item.id, revertWalletTx = revertTx)
                com.duorhythm.app.scheduler.DueDebtAlarmScheduler.cancelDueDebtAlarm(appCtx, item.id)
                com.duorhythm.app.MainActivity.notifyBadgeDataChanged(com.duorhythm.app.ui.common.MainPagerAdapter.INDEX_WALLET)
                adapter.removeByIdAnimated(item.id)
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    activity,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                    "🗑️",
                    targetWindow = this@DuesDebtsBottomSheetDialog.dialog?.window
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(ctx, "Record deleted")
                if (_binding != null && isAdded) {
                    val rv = binding.rvDuesDebts
                    rv.post {
                        if (_binding == null || !isAdded) return@post
                        val animator = rv.itemAnimator
                        if (animator != null) {
                            animator.isRunning {
                                if (_binding != null && isAdded) {
                                    loadData()
                                    WalletDataSyncManager.notifyChanged()
                                }
                            }
                        } else {
                            loadData()
                            WalletDataSyncManager.notifyChanged()
                        }
                    }
                } else {
                    WalletDataSyncManager.notifyChanged()
                }
            } finally {
                inFlightDeleteIds.remove(item.id)
            }
        }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
