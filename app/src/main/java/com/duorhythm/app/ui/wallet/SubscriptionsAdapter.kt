package com.duorhythm.app.ui.wallet

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.databinding.ItemSubscriptionCardBinding
import com.duorhythm.app.util.AnimationUtils
import com.duorhythm.app.util.CurrencyUtils
import com.duorhythm.app.util.DateRollValidator
import com.duorhythm.app.util.SubscriptionStatus
import database.entities.SubscriptionEntity
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

class SubscriptionsAdapter(
    private var subscriptions: List<SubscriptionEntity>,
    private var currencySymbol: String,
    private var currencyRate: Double,
    private val onEditClick: (SubscriptionEntity) -> Unit,
    private val onDeleteClick: (SubscriptionEntity) -> Unit,
    private val onMarkPaidClick: (SubscriptionEntity) -> Unit
) : RecyclerView.Adapter<SubscriptionsAdapter.ViewHolder>() {

    fun submitList(list: List<SubscriptionEntity>, commitCallback: (() -> Unit)? = null) {
        subscriptions = list
        notifyDataSetChanged()
        commitCallback?.invoke()
    }

    fun updateData(newList: List<SubscriptionEntity>, symbol: String, rate: Double) {
        subscriptions = newList
        currencySymbol = symbol
        currencyRate = rate
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemSubscriptionCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(subscriptions[position])
        AnimationUtils.animateItemEntry(holder.itemView, position)
    }

    override fun getItemCount(): Int = subscriptions.size

    inner class ViewHolder(private val binding: ItemSubscriptionCardBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(sub: SubscriptionEntity) {
            binding.tvSubscriptionName.text = sub.name

            val daySuffix = { day: Int ->
                if (day in 11..13) "th" else when (day % 10) {
                    1 -> "st"
                    2 -> "nd"
                    3 -> "rd"
                    else -> "th"
                }
            }

            val windowText = if (sub.isRange) {
                "Window: ${sub.startDay}${daySuffix(sub.startDay)} - ${sub.endDay}${daySuffix(sub.endDay)}"
            } else {
                "Due: ${sub.dueDay}${daySuffix(sub.dueDay)}"
            }

            val sourceText = if (sub.linkedAccountId == null || sub.linkedAccountId <= 0L) {
                "Source: External"
            } else {
                "Source: ${sub.accountName.ifBlank { "Account" }}"
            }

            binding.tvSubscriptionMeta.text = "$windowText • $sourceText"

            val symbol = currencySymbol.ifBlank { CurrencyUtils.getActiveCurrencySymbol(binding.root.context) }
            val costVal = sub.amount
            val amountStr = if (costVal % 1.0 == 0.0) {
                String.format(Locale.US, "%.0f", costVal)
            } else {
                String.format(Locale.US, "%.2f", costVal)
            }
            binding.tvSubscriptionAmount.text = "$symbol$amountStr/mo"

            // Strictly derive pill state via canonical DateRollValidator SSOT
            val (status, label) = DateRollValidator.evaluateStatus(sub, Calendar.getInstance())
            val strokePx = (1f * binding.root.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)

            // Explicitly reset every stateful property on both badge & action button so recycling never leaks tint/stroke
            binding.tvStatusBadge.isClickable = false
            binding.tvStatusBadge.isFocusable = false
            binding.tvStatusBadge.isEnabled = true
            binding.tvStatusBadge.alpha = 1f
            binding.tvStatusBadge.text = label

            when (status) {
                SubscriptionStatus.PAID -> {
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#34D399"))
                    binding.tvStatusBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#132D2C"))

                    binding.btnMarkPaid.text = "Undo"
                    binding.btnMarkPaid.setTextColor(Color.parseColor("#CBD5E1"))
                    binding.btnMarkPaid.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#14171F"))
                    binding.btnMarkPaid.strokeWidth = strokePx
                    binding.btnMarkPaid.strokeColor = ColorStateList.valueOf(Color.parseColor("#64748B"))
                    binding.btnMarkPaid.isEnabled = true
                    binding.btnMarkPaid.alpha = 1f
                }
                SubscriptionStatus.DUE_NOW -> {
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#FBBF24"))
                    binding.tvStatusBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#2D2414"))

                    binding.btnMarkPaid.text = "Mark Paid"
                    binding.btnMarkPaid.setTextColor(Color.parseColor("#0F172A"))
                    binding.btnMarkPaid.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#38BDF8"))
                    binding.btnMarkPaid.strokeWidth = 0
                    binding.btnMarkPaid.strokeColor = ColorStateList.valueOf(Color.TRANSPARENT)
                    binding.btnMarkPaid.isEnabled = true
                    binding.btnMarkPaid.alpha = 1f
                }
                SubscriptionStatus.OVERDUE -> {
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#F87171"))
                    binding.tvStatusBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#311D24"))

                    binding.btnMarkPaid.text = "Mark Paid"
                    binding.btnMarkPaid.setTextColor(Color.parseColor("#0F172A"))
                    binding.btnMarkPaid.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#38BDF8"))
                    binding.btnMarkPaid.strokeWidth = 0
                    binding.btnMarkPaid.strokeColor = ColorStateList.valueOf(Color.TRANSPARENT)
                    binding.btnMarkPaid.isEnabled = true
                    binding.btnMarkPaid.alpha = 1f
                }
                SubscriptionStatus.UPCOMING -> {
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#CBD5E1"))
                    binding.tvStatusBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1C2230"))

                    binding.btnMarkPaid.text = "Mark Paid"
                    binding.btnMarkPaid.setTextColor(Color.parseColor("#0F172A"))
                    binding.btnMarkPaid.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#38BDF8"))
                    binding.btnMarkPaid.strokeWidth = 0
                    binding.btnMarkPaid.strokeColor = ColorStateList.valueOf(Color.TRANSPARENT)
                    binding.btnMarkPaid.isEnabled = true
                    binding.btnMarkPaid.alpha = 1f
                }
            }

            binding.root.setOnClickListener {
                onEditClick(sub)
            }

            binding.btnMarkPaid.setOnClickListener {
                onMarkPaidClick(sub)
            }

            binding.btnEditSub.setOnClickListener {
                onEditClick(sub)
            }

            binding.btnDeleteSub.setOnClickListener {
                onDeleteClick(sub)
            }
        }
    }
}
