package com.duorhythm.app.ui.wallet

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.databinding.ItemSubscriptionPreviewBinding
import com.duorhythm.app.util.AnimationUtils
import com.duorhythm.app.util.DateRollValidator
import com.duorhythm.app.util.SubscriptionStatus
import database.entities.SubscriptionEntity
import java.util.Calendar
import java.util.Locale

class SubscriptionsPreviewAdapter(
    private var subscriptions: List<SubscriptionEntity>,
    private var currencySymbol: String,
    private var currencyRate: Double,
    private val onItemClick: (SubscriptionEntity) -> Unit
) : RecyclerView.Adapter<SubscriptionsPreviewAdapter.ViewHolder>() {

    fun updateData(newList: List<SubscriptionEntity>, symbol: String, rate: Double) {
        subscriptions = newList
        currencySymbol = symbol
        currencyRate = rate
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemSubscriptionPreviewBinding.inflate(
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

    override fun getItemCount(): Int = subscriptions.take(3).size

    inner class ViewHolder(private val binding: ItemSubscriptionPreviewBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(sub: SubscriptionEntity) {
            binding.tvSubServiceName.text = sub.name
            binding.tvSubBucketName.text = if (sub.linkedAccountId != null && sub.linkedAccountId > 0L) {
                "Deducts: ${sub.accountName.ifBlank { "Account" }}"
            } else {
                "External / No Deduction"
            }

            val symbol = currencySymbol.ifBlank { "৳" }
            val costStr = if (sub.amount % 1.0 == 0.0) {
                String.format(Locale.US, "%.0f", sub.amount)
            } else {
                String.format(Locale.US, "%.2f", sub.amount)
            }
            binding.tvSubCost.text = "$symbol$costStr / mo"

            val (status, label) = DateRollValidator.evaluateStatus(sub, Calendar.getInstance())
            binding.tvSubRenewalCountdown.text = label
            val statusColor = when (status) {
                SubscriptionStatus.PAID -> Color.parseColor("#34D399")
                SubscriptionStatus.DUE_NOW -> Color.parseColor("#FBBF24")
                SubscriptionStatus.OVERDUE -> Color.parseColor("#F87171")
                SubscriptionStatus.UPCOMING -> Color.parseColor("#38BDF8")
            }
            binding.tvSubRenewalCountdown.setTextColor(statusColor)

            binding.root.setOnClickListener {
                onItemClick(sub)
            }
        }
    }
}
