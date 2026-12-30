package com.duorhythm.app.ui.wallet

import com.duorhythm.app.R
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.databinding.ItemSubscriptionCardBinding
import com.duorhythm.app.util.CurrencyUtils
import com.duorhythm.app.util.DateRollValidator
import com.duorhythm.app.util.SubscriptionStatus
import database.entities.SubscriptionEntity
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

class SubscriptionsAdapter(
    subscriptions: List<SubscriptionEntity>,
    private var currencySymbol: String,
    private var currencyRate: Double,
    private val onEditClick: (SubscriptionEntity) -> Unit,
    private val onDeleteClick: (SubscriptionEntity) -> Unit,
    private val onMarkPaidClick: (SubscriptionEntity) -> Unit
) : RecyclerView.Adapter<SubscriptionsAdapter.ViewHolder>() {

    private val items: MutableList<SubscriptionEntity> = subscriptions.toMutableList()

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long {
        return if (position in items.indices) items[position].id else RecyclerView.NO_ID
    }

    fun getItemsSnapshot(): List<SubscriptionEntity> = items.toList()

    fun submitList(list: List<SubscriptionEntity>, commitCallback: (() -> Unit)? = null) {
        applyDiff(list, currencySymbol, currencyRate)
        commitCallback?.invoke()
    }

    fun updateData(newList: List<SubscriptionEntity>, symbol: String, rate: Double) {
        applyDiff(newList, symbol, rate)
    }

    private fun applyDiff(newList: List<SubscriptionEntity>, symbol: String, rate: Double) {
        val metaChanged = (symbol != currencySymbol || rate != currencyRate)
        val oldList = items.toList()
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldList.size
            override fun getNewListSize(): Int = newList.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return oldList[oldItemPosition].id == newList[newItemPosition].id
            }
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val o = oldList[oldItemPosition]
                val n = newList[newItemPosition]
                return !metaChanged && o == n && o.accountName == n.accountName
            }
        })
        currencySymbol = symbol
        currencyRate = rate
        items.clear()
        items.addAll(newList)
        diff.dispatchUpdatesTo(this)
    }

    fun removeItemAnimated(position: Int): SubscriptionEntity? {
        if (position !in items.indices) return null
        val removed = items.removeAt(position)
        notifyItemRemoved(position)
        return removed
    }

    fun removeByIdAnimated(id: Long): SubscriptionEntity? {
        val idx = items.indexOfFirst { it.id == id }
        return if (idx >= 0) removeItemAnimated(idx) else null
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
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(private val binding: ItemSubscriptionCardBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(sub: SubscriptionEntity) {
            binding.root.alpha = 1f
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

            val ctx = binding.root.context
            val onPrimary = androidx.core.content.ContextCompat.getColor(ctx, R.color.on_primary)
            val accentCyan = androidx.core.content.ContextCompat.getColor(ctx, R.color.accent_cyan_primary)
            when (status) {
                SubscriptionStatus.PAID -> {
                    binding.tvStatusBadge.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.accent_emerald_work))
                    binding.tvStatusBadge.backgroundTintList = ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(ctx, R.color.chip_tint_work_bg)
                    )

                    binding.btnMarkPaid.text = "Undo"
                    binding.btnMarkPaid.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_secondary_slate))
                    binding.btnMarkPaid.backgroundTintList = ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(ctx, R.color.surface_card_slate)
                    )
                    binding.btnMarkPaid.strokeWidth = strokePx
                    binding.btnMarkPaid.strokeColor = ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(ctx, R.color.border_glass_stroke)
                    )
                    binding.btnMarkPaid.isEnabled = true
                    binding.btnMarkPaid.alpha = 1f
                }
                SubscriptionStatus.DUE_NOW -> {
                    binding.tvStatusBadge.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.accent_amber_exam))
                    binding.tvStatusBadge.backgroundTintList = ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(ctx, R.color.chip_tint_amber_bg)
                    )

                    binding.btnMarkPaid.text = "Mark Paid"
                    binding.btnMarkPaid.setTextColor(onPrimary)
                    binding.btnMarkPaid.backgroundTintList = ColorStateList.valueOf(accentCyan)
                    binding.btnMarkPaid.strokeWidth = 0
                    binding.btnMarkPaid.strokeColor = ColorStateList.valueOf(Color.TRANSPARENT)
                    binding.btnMarkPaid.isEnabled = true
                    binding.btnMarkPaid.alpha = 1f
                }
                SubscriptionStatus.OVERDUE -> {
                    binding.tvStatusBadge.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.accent_rose_danger))
                    binding.tvStatusBadge.backgroundTintList = ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(ctx, R.color.chip_tint_rose_bg)
                    )

                    binding.btnMarkPaid.text = "Mark Paid"
                    binding.btnMarkPaid.setTextColor(onPrimary)
                    binding.btnMarkPaid.backgroundTintList = ColorStateList.valueOf(accentCyan)
                    binding.btnMarkPaid.strokeWidth = 0
                    binding.btnMarkPaid.strokeColor = ColorStateList.valueOf(Color.TRANSPARENT)
                    binding.btnMarkPaid.isEnabled = true
                    binding.btnMarkPaid.alpha = 1f
                }
                SubscriptionStatus.UPCOMING -> {
                    binding.tvStatusBadge.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_secondary_slate))
                    binding.tvStatusBadge.backgroundTintList = ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(ctx, R.color.surface_card_elevated)
                    )

                    binding.btnMarkPaid.text = "Mark Paid"
                    binding.btnMarkPaid.setTextColor(onPrimary)
                    binding.btnMarkPaid.backgroundTintList = ColorStateList.valueOf(accentCyan)
                    binding.btnMarkPaid.strokeWidth = 0
                    binding.btnMarkPaid.strokeColor = ColorStateList.valueOf(Color.TRANSPARENT)
                    binding.btnMarkPaid.isEnabled = true
                    binding.btnMarkPaid.alpha = 1f
                }
            }

            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in items.indices) onEditClick(items[pos])
            }

            binding.btnMarkPaid.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in items.indices) onMarkPaidClick(items[pos])
            }

            binding.btnEditSub.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in items.indices) onEditClick(items[pos])
            }

            binding.btnDeleteSub.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in items.indices) onDeleteClick(items[pos])
            }
        }
    }
}
