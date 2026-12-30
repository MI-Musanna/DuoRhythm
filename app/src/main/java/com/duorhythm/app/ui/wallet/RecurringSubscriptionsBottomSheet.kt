package com.duorhythm.app.ui.wallet

import com.duorhythm.app.R
import android.app.AlertDialog
import android.content.DialogInterface
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.pref.ProfileManager
import com.duorhythm.app.data.model.TransactionEntity
import com.duorhythm.app.data.repository.SubscriptionRepository
import com.duorhythm.app.databinding.DialogRecurringSubscriptionsBinding
import com.duorhythm.app.ui.custom.DuoAlertBanner
import com.duorhythm.app.util.CurrencyUtils
import com.duorhythm.app.util.DateRollValidator
import com.duorhythm.app.widget.WidgetSyncHelper
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.snackbar.BaseTransientBottomBar
import com.google.android.material.snackbar.Snackbar
import database.entities.SubscriptionEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

val DialogRecurringSubscriptionsBinding.btnAddSubscription: View get() = btnAddNewSubscription

class RecurringSubscriptionsBottomSheet : BottomSheetDialogFragment() {

    private var _binding: DialogRecurringSubscriptionsBinding? = null
    val binding get() = _binding!!

    private lateinit var dbHelper: DatabaseHelper
    private lateinit var repository: SubscriptionRepository
    private lateinit var subscriptionsAdapter: SubscriptionsAdapter
    private var currencySymbol: String = "৳"
    private var currencyRate: Double = 1.0
    private var activeProfileId: Long = 1L
    private var flowJob: Job? = null
    private val inFlightSubIds = mutableSetOf<Long>()
    private var pendingExternalUndo: Triple<Long, Long, String>? = null
    private var activeUndoSnackbar: Snackbar? = null
    private var isHandingOffUndo = false
    private var isAnimatingDelete = false

    var onDataChangedListener: (() -> Unit)? = null
    var onPendingUndoOnDismiss: ((subId: Long, profileId: Long, subName: String) -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogRecurringSubscriptionsBinding.inflate(inflater, container, false)
        return binding.root
    }

    fun loadSubscriptions() {
        if (_binding == null || !isAdded) return
        val ctx = context ?: return
        val profileId = ProfileManager.getActiveProfileId(ctx).let { if (it > 0L) it else 1L }
        activeProfileId = profileId
        val items = dbHelper.subscriptionDao.getActiveSubscriptions(profileId)
        val accounts = dbHelper.accountDao.getAccounts(profileId).associateBy { it.id }
        for (sub in items) {
            if (sub.linkedAccountId != null && sub.linkedAccountId > 0) {
                sub.accountName = accounts[sub.linkedAccountId]?.name ?: "Missing Account"
            }
        }
        val resolvedSymbol = currencySymbol.ifBlank { CurrencyUtils.getActiveCurrencySymbol(ctx) }
        subscriptionsAdapter.submitList(ArrayList(items))
        val totalProjected = items.sumOf { it.amount }
        binding.tvHeaderSubtitle.text = String.format(
            Locale.US,
            "Total Projected: %s%.0f / mo • %d Tracked",
            resolvedSymbol,
            totalProjected,
            items.size
        )
        if (items.isEmpty()) {
            binding.tvEmptyState.visibility = View.VISIBLE
            binding.rvSubscriptions.visibility = View.GONE
            binding.tvEmptyState.setState(
                iconRes = com.duorhythm.app.R.drawable.ic_subscription,
                title = com.duorhythm.app.util.MicroCopyPool.get(requireContext(), com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_SUBS_TITLE),
                subtitle = com.duorhythm.app.util.MicroCopyPool.get(requireContext(), com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_SUBS_SUBTITLE),
                actionText = "+ Add Subscription"
            ) {
                binding.btnAddSubscription.performClick()
            }
            binding.tvEmptyState.setAccentColor(Color.parseColor("#38BDF8"))
        } else {
            binding.tvEmptyState.visibility = View.GONE
            binding.rvSubscriptions.visibility = View.VISIBLE
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.duorhythm.app.util.ViewAnimationExtensions.applySpringToAllButtons(view)
        val context = requireContext()
        dbHelper = DatabaseHelper.getInstance(context)
        repository = SubscriptionRepository(context)

        currencySymbol = arguments?.getString(ARG_SYMBOL)?.takeIf { it.isNotBlank() }
            ?: CurrencyUtils.getActiveCurrencySymbol(context)
        currencyRate = arguments?.getDouble(ARG_RATE) ?: 1.0

        activeProfileId = ProfileManager.getActiveProfileId(context).let { if (it > 0) it else 1L }

        subscriptionsAdapter = SubscriptionsAdapter(
            emptyList(),
            currencySymbol,
            currencyRate,
            onEditClick = { sub ->
                EditSubscriptionDialog(context, sub) {
                    loadSubscriptions()
                    onDataChangedListener?.invoke()
                }.show()
            },
            onDeleteClick = { sub ->
                confirmDelete(sub)
            },
            onMarkPaidClick = { sub ->
                handleMarkPaid(sub)
            }
        )

        binding.rvSubscriptions.layoutManager = LinearLayoutManager(context)
        binding.rvSubscriptions.adapter = subscriptionsAdapter
        binding.rvSubscriptions.itemAnimator = com.duorhythm.app.util.SmoothGapCollapseAnimator()

        loadSubscriptions()

        binding.btnAddSubscription.setOnClickListener {
            val dialog = AddSubscriptionDialog()
            dialog.onSubscriptionAddedListener = {
                loadSubscriptions()
                onDataChangedListener?.invoke()
            }
            dialog.show(childFragmentManager, "ADD_SUB_DIALOG")
        }

        // Observe reactive database updates tied to view lifecycle
        flowJob = viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    dbHelper.subscriptionUpdateFlow.collect {
                        if (_binding != null && isAdded && !isAnimatingDelete) {
                            loadSubscriptions()
                        }
                    }
                } catch (e: Exception) {
                    Log.e("DUO_WALLET", "Safe flow collection catch", e)
                }
            }
        }
    }

    private fun formatAmount(amount: Double): String {
        return if (amount % 1.0 == 0.0) {
            String.format(Locale.US, "%.0f", amount)
        } else {
            String.format(Locale.US, "%.2f", amount)
        }
    }

    private fun handleMarkPaid(sub: SubscriptionEntity) {
        if (!isAdded || _binding == null) return
        if (!inFlightSubIds.add(sub.id)) return

        try {
            val ctx = requireContext()
            val appCtx = ctx.applicationContext
            val dbRef = DatabaseHelper.getInstance(appCtx)
            val profileId = if (sub.profileId > 0L) sub.profileId else activeProfileId
            val nowCal = Calendar.getInstance()
            val cycleMonthYear = DateRollValidator.getBillingCycleMonthYear(sub, nowCal)
            val isSettledThisCycle = sub.isPaidForMonth(cycleMonthYear)
            val symbol = currencySymbol.ifBlank { CurrencyUtils.getActiveCurrencySymbol(ctx) }

            if (isSettledThisCycle) {
                showUndoConfirmationDialog(ctx, appCtx, dbRef, sub, profileId)
            } else {
                val linkedId = sub.linkedAccountId
                if (linkedId != null && linkedId > 0L) {
                    val bucket = dbRef.getWalletBucketById(linkedId)
                    val amountLabel = "$symbol${formatAmount(sub.amount)}"
                    val msg = when {
                        bucket == null ->
                            "The linked wallet account for '${sub.name}' no longer exists. You can use 'Just Mark Paid' instead."
                        bucket.balance < sub.amount ->
                            "Deduct $amountLabel from '${bucket.name}' (Balance: $symbol${formatAmount(bucket.balance)} — lower than bill amount), or just mark this subscription as paid?"
                        else ->
                            "Deduct $amountLabel from '${bucket.name}' (Balance: $symbol${formatAmount(bucket.balance)}) and log a transaction, or just mark this subscription as paid?"
                    }

                    val builder = AlertDialog.Builder(ctx)
                        .setTitle("Record Wallet Expense?")
                        .setMessage(msg)
                        .setNeutralButton("Just Mark Paid") { _, _ ->
                            val ok = dbRef.markSubscriptionPaidWithTransaction(
                                subId = sub.id,
                                profileId = profileId,
                                monthYear = cycleMonthYear,
                                tx = null
                            )
                            if (ok) {
                                WalletDataSyncManager.notifyChanged()
                                WidgetSyncHelper.refreshAllWidgets(appCtx)
                                if (isAdded) {
                                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                        activity,
                                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_COMPLETED,
                                        targetWindow = dialog?.window
                                    )
                                    DuoAlertBanner.success(
                                        ctx,
                                        com.duorhythm.app.util.MicroCopyPool.get(ctx, com.duorhythm.app.util.MicroCopyPool.Slot.SUB_PAID)
                                    )
                                }
                            }
                        }
                        .setNegativeButton("Cancel", null)

                    if (bucket != null) {
                        builder.setPositiveButton("Deduct & Mark Paid") { _, _ ->
                            val tx = TransactionEntity(
                                profileId = profileId,
                                accountId = linkedId,
                                bucketId = linkedId,
                                title = "Subscription: ${sub.name}",
                                amount = sub.amount,
                                type = "EXPENSE",
                                category = "Subscription",
                                date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(nowCal.time),
                                note = "Auto-logged subscription deduction",
                                currency = "BDT"
                            )
                            val ok = dbRef.markSubscriptionPaidWithTransaction(
                                subId = sub.id,
                                profileId = profileId,
                                monthYear = cycleMonthYear,
                                tx = tx
                            )
                            if (ok) {
                                WalletDataSyncManager.notifyChanged()
                                WidgetSyncHelper.refreshAllWidgets(appCtx)
                                if (isAdded) {
                                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                        activity,
                                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.MONEY_OUT,
                                        targetWindow = dialog?.window
                                    )
                                    DuoAlertBanner.success(
                                        ctx,
                                        com.duorhythm.app.util.MicroCopyPool.get(ctx, com.duorhythm.app.util.MicroCopyPool.Slot.SUB_PAID)
                                    )
                                }
                            } else if (isAdded) {
                                DuoAlertBanner.show(ctx, "Linked wallet account unavailable. Use 'Just Mark Paid'.")
                            }
                        }
                    }

                    builder.show()
                } else {
                    val ok = dbRef.markSubscriptionPaidWithTransaction(
                        subId = sub.id,
                        profileId = profileId,
                        monthYear = cycleMonthYear,
                        tx = null
                    )
                    if (ok) {
                        WalletDataSyncManager.notifyChanged()
                        WidgetSyncHelper.refreshAllWidgets(appCtx)
                        if (isAdded) {
                            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                activity,
                                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_COMPLETED,
                                targetWindow = dialog?.window
                            )
                        }
                        showExternalPaidUndoSnackbar(sub.id, profileId, sub.name)
                    }
                }
            }
        } finally {
            inFlightSubIds.remove(sub.id)
        }
    }

    private fun showUndoConfirmationDialog(
        ctx: android.content.Context,
        appCtx: android.content.Context,
        dbRef: DatabaseHelper,
        sub: SubscriptionEntity,
        profileId: Long
    ) {
        val builder = AlertDialog.Builder(ctx)
            .setTitle("Undo Payment?")
            .setNegativeButton("Cancel", null)

        if (sub.lastPaidTransactionId != null) {
            builder
                .setMessage("Mark '${sub.name}' unpaid for this billing cycle? You can also remove and refund the exact logged wallet transaction.")
                .setPositiveButton("Undo & Refund Wallet") { _, _ ->
                    val ok = dbRef.unmarkSubscriptionPaid(sub.id, profileId, reverseTransaction = true)
                    if (ok) {
                        WalletDataSyncManager.notifyChanged()
                        WidgetSyncHelper.refreshAllWidgets(appCtx)
                        if (isAdded) {
                            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                activity,
                                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.MONEY_IN,
                                "↩️",
                                targetWindow = dialog?.window
                            )
                            DuoAlertBanner.success(ctx, "Unmarked '${sub.name}' and refunded wallet")
                        }
                    }
                }
                .setNeutralButton("Mark Unpaid Only") { _, _ ->
                    val ok = dbRef.unmarkSubscriptionPaid(sub.id, profileId, reverseTransaction = false)
                    if (ok) {
                        WalletDataSyncManager.notifyChanged()
                        WidgetSyncHelper.refreshAllWidgets(appCtx)
                        if (isAdded) {
                            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                activity,
                                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.WARNING,
                                "↩️",
                                targetWindow = dialog?.window
                            )
                            DuoAlertBanner.show(ctx, "Unmarked '${sub.name}' as paid")
                        }
                    }
                }
        } else {
            builder
                .setMessage("Mark '${sub.name}' unpaid for this billing cycle?")
                .setPositiveButton("Mark Unpaid") { _, _ ->
                    val ok = dbRef.unmarkSubscriptionPaid(sub.id, profileId, reverseTransaction = false)
                    if (ok) {
                        WalletDataSyncManager.notifyChanged()
                        WidgetSyncHelper.refreshAllWidgets(appCtx)
                        if (isAdded) {
                            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                activity,
                                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.WARNING,
                                "↩️",
                                targetWindow = dialog?.window
                            )
                            DuoAlertBanner.show(ctx, "Unmarked '${sub.name}' as paid")
                        }
                    }
                }
        }
        builder.show()
    }

    private fun showExternalPaidUndoSnackbar(subId: Long, profileId: Long, subName: String) {
        if (!isAdded || _binding == null) return
        val appCtx = requireContext().applicationContext
        val dbRef = DatabaseHelper.getInstance(appCtx)

        activeUndoSnackbar?.dismiss()
        pendingExternalUndo = Triple(subId, profileId, subName)

        val anchor: View = dialog?.findViewById(com.google.android.material.R.id.design_bottom_sheet)
            ?: binding.root
        val snackbar = Snackbar.make(
            anchor,
            "Marked '$subName' as paid (External)",
            Snackbar.LENGTH_LONG
        )
            .setBackgroundTint(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.snackbar_bg))
            .setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.snackbar_text))
            .setActionTextColor(Color.parseColor("#38BDF8")) // theme-ignore: high-contrast cyan action on dark snackbar
            .setAction("UNDO") {
                pendingExternalUndo = null
                val ok = dbRef.unmarkSubscriptionPaid(subId, profileId, reverseTransaction = false)
                if (ok) {
                    WalletDataSyncManager.notifyChanged()
                    WidgetSyncHelper.refreshAllWidgets(appCtx)
                    if (isAdded) {
                        com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                            activity,
                            com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.WARNING,
                            "↩️",
                            targetWindow = dialog?.window
                        )
                    }
                }
            }
        snackbar.addCallback(object : BaseTransientBottomBar.BaseCallback<Snackbar>() {
            override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                if (activeUndoSnackbar === transientBottomBar) {
                    activeUndoSnackbar = null
                }
                if (!isHandingOffUndo) {
                    pendingExternalUndo = null
                }
            }
        })
        activeUndoSnackbar = snackbar
        snackbar.show()
    }

    private fun confirmDelete(sub: SubscriptionEntity) {
        val ctx = context ?: return
        AlertDialog.Builder(ctx)
            .setTitle("Delete Subscription")
            .setMessage("Delete '${sub.name}'? This will remove it from tracked recurring expenses.")
            .setPositiveButton("Delete") { _, _ ->
                if (!inFlightSubIds.add(sub.id)) return@setPositiveButton
                isAnimatingDelete = true
                try {
                    repository.deleteSubscription(sub.id)
                    subscriptionsAdapter.removeByIdAnimated(sub.id)
                    val remaining = subscriptionsAdapter.getItemsSnapshot()
                    val resolvedSymbol = currencySymbol.ifBlank { CurrencyUtils.getActiveCurrencySymbol(ctx) }
                    if (_binding != null && isAdded) {
                        binding.tvHeaderSubtitle.text = String.format(
                            Locale.US,
                            "Total Projected: %s%.0f / mo • %d Tracked",
                            resolvedSymbol,
                            remaining.sumOf { it.amount },
                            remaining.size
                        )
                    }
                    onDataChangedListener?.invoke()
                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                        activity,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                        targetWindow = dialog?.window
                    )
                    DuoAlertBanner.show(ctx, "Deleted '${sub.name}'")

                    if (_binding != null && isAdded) {
                        val rv = binding.rvSubscriptions
                        rv.post {
                            val animator = rv.itemAnimator
                            if (animator != null) {
                                animator.isRunning {
                                    isAnimatingDelete = false
                                    if (_binding != null && isAdded) loadSubscriptions()
                                }
                            } else {
                                isAnimatingDelete = false
                                if (_binding != null && isAdded) loadSubscriptions()
                            }
                        }
                    } else {
                        isAnimatingDelete = false
                    }
                } finally {
                    inFlightSubIds.remove(sub.id)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDismiss(dialog: DialogInterface) {
        val pending = pendingExternalUndo
        if (pending != null) {
            isHandingOffUndo = true
            try {
                activeUndoSnackbar?.dismiss()
                activeUndoSnackbar = null
                pendingExternalUndo = null
                onPendingUndoOnDismiss?.invoke(pending.first, pending.second, pending.third)
            } finally {
                isHandingOffUndo = false
            }
        }
        super.onDismiss(dialog)
    }

    override fun onDestroyView() {
        flowJob?.cancel()
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_SYMBOL = "arg_symbol"
        private const val ARG_RATE = "arg_rate"

        fun newInstance(symbol: String = "৳", rate: Double = 1.0): RecurringSubscriptionsBottomSheet {
            return RecurringSubscriptionsBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_SYMBOL, symbol)
                    putDouble(ARG_RATE, rate)
                }
            }
        }
    }
}
