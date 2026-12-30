package com.duorhythm.app.ui.wallet

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.R
import com.duorhythm.app.data.model.DueDebtItem
import com.duorhythm.app.databinding.ItemDueDebtBinding
import com.duorhythm.app.util.CurrencyUtils
import java.util.Locale

class DuesDebtsAdapter(
    items: List<DueDebtItem>,
    private var currencySymbol: String = "৳",
    private val onSettleClick: (DueDebtItem) -> Unit,
    private val onEditClick: (DueDebtItem) -> Unit,
    private val onDeleteClick: (DueDebtItem) -> Unit,
    private val onItemClick: ((DueDebtItem) -> Unit)? = null
) : RecyclerView.Adapter<DuesDebtsAdapter.DueDebtViewHolder>() {

    private val itemsList: MutableList<DueDebtItem> = items.toMutableList()
    private var bucketNamesById: Map<Long, String> = emptyMap()

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long {
        return if (position in itemsList.indices) itemsList[position].id else RecyclerView.NO_ID
    }

    fun updateData(
        newItems: List<DueDebtItem>,
        newSymbol: String = currencySymbol,
        newBucketNames: Map<Long, String> = bucketNamesById
    ) {
        val metaChanged = (newSymbol != currencySymbol || newBucketNames != bucketNamesById)
        val oldList = itemsList.toList()
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldList.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return oldList[oldItemPosition].id == newItems[newItemPosition].id
            }
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return !metaChanged && oldList[oldItemPosition] == newItems[newItemPosition]
            }
        })
        currencySymbol = newSymbol
        bucketNamesById = newBucketNames
        itemsList.clear()
        itemsList.addAll(newItems)
        diff.dispatchUpdatesTo(this)
    }

    fun removeItemAnimated(position: Int): DueDebtItem? {
        if (position !in itemsList.indices) return null
        val removed = itemsList.removeAt(position)
        notifyItemRemoved(position)
        return removed
    }

    fun removeByIdAnimated(id: Long): DueDebtItem? {
        val idx = itemsList.indexOfFirst { it.id == id }
        return if (idx >= 0) removeItemAnimated(idx) else null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DueDebtViewHolder {
        val binding = ItemDueDebtBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DueDebtViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DueDebtViewHolder, position: Int) {
        holder.bind(itemsList[position])
    }

    override fun getItemCount(): Int = itemsList.size

    inner class DueDebtViewHolder(private val binding: ItemDueDebtBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DueDebtItem) {
            binding.root.alpha = 1f
            binding.btnSettleDue.isEnabled = true
            binding.btnSettleDue.alpha = 1f
            binding.btnSettleDue.strokeWidth = 0
            binding.btnSettleDue.strokeColor = ColorStateList.valueOf(Color.TRANSPARENT)
            binding.tvPersonName.text = item.personName

            val subtextParts = mutableListOf<String>()
            if (item.linkedBucketId > 0L) {
                val bucketLabel = bucketNamesById[item.linkedBucketId]
                subtextParts.add(if (!bucketLabel.isNullOrBlank()) "Wallet: $bucketLabel" else "Wallet-Linked")
            }
            if (item.phoneOrContact.isNotBlank()) subtextParts.add(item.phoneOrContact)
            if (item.dueDate.isNotBlank()) subtextParts.add("Due ${item.dueDate}")
            if (item.notes.isNotBlank()) subtextParts.add(item.notes)
            binding.tvDueSubtext.text = if (subtextParts.isNotEmpty()) {
                subtextParts.joinToString(" • ")
            } else {
                "Logged on ${item.createdAt}"
            }

            if (item.status.equals("SETTLED", ignoreCase = true)) {
                val muted = androidx.core.content.ContextCompat.getColor(binding.root.context, R.color.text_secondary_slate)
                binding.tvTypeBadge.text = "SETTLED"
                binding.tvTypeBadge.setTextColor(muted)
                binding.ivDueTypeIcon.setImageResource(R.drawable.ic_check)
                binding.ivDueTypeIcon.setColorFilter(muted)
                binding.tvDueAmount.text = CurrencyUtils.formatRawCurrency(item.amount, currencySymbol)
                binding.tvDueAmount.setTextColor(muted)
                binding.tvSettledLabel.visibility = View.VISIBLE
                binding.layoutSettleAction.visibility = View.GONE
            } else {
                binding.tvSettledLabel.visibility = View.GONE
                binding.layoutSettleAction.visibility = View.VISIBLE

                if (item.type.equals("LENT", ignoreCase = true)) {
                    binding.tvTypeBadge.text = "THEY OWE ME"
                    binding.tvTypeBadge.setTextColor(Color.parseColor("#34D399"))
                    binding.ivDueTypeIcon.setImageResource(R.drawable.ic_person)
                    binding.ivDueTypeIcon.setColorFilter(Color.parseColor("#34D399"))
                    binding.tvDueAmount.text = String.format(Locale.US, "+%s%,.2f", currencySymbol, item.amount)
                    binding.tvDueAmount.setTextColor(Color.parseColor("#34D399"))
                    binding.btnSettleDue.text = "✓ Mark as Received"
                    binding.btnSettleDue.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#059669"))
                } else {
                    binding.tvTypeBadge.text = "I OWE"
                    binding.tvTypeBadge.setTextColor(Color.parseColor("#F87171"))
                    binding.ivDueTypeIcon.setImageResource(R.drawable.ic_person)
                    binding.ivDueTypeIcon.setColorFilter(Color.parseColor("#F87171"))
                    binding.tvDueAmount.text = String.format(Locale.US, "-%s%,.2f", currencySymbol, item.amount)
                    binding.tvDueAmount.setTextColor(Color.parseColor("#F87171"))
                    binding.btnSettleDue.text = "✓ Mark as Paid"
                    binding.btnSettleDue.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#991B1B"))
                }
            }

            binding.btnSettleDue.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in itemsList.indices) onSettleClick(itemsList[pos])
            }
            binding.btnEditDue.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in itemsList.indices) onEditClick(itemsList[pos])
            }
            binding.btnDeleteDue.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in itemsList.indices) onDeleteClick(itemsList[pos])
            }
            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in itemsList.indices) onItemClick?.invoke(itemsList[pos])
            }
        }
    }
}
