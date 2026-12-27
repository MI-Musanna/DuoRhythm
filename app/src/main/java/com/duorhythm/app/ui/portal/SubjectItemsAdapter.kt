package com.duorhythm.app.ui.portal

import android.content.Intent
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.R
import com.duorhythm.app.data.model.SubjectWorkItem
import com.duorhythm.app.databinding.ItemSubjectWorkBinding
import java.io.File

class SubjectItemsAdapter(
    private var items: List<SubjectWorkItem>,
    private val onToggleStatus: (SubjectWorkItem, String) -> Unit,
    private val onDeleteClick: (SubjectWorkItem) -> Unit,
    private val onItemClick: ((SubjectWorkItem) -> Unit)? = null
) : RecyclerView.Adapter<SubjectItemsAdapter.ItemViewHolder>() {

    fun updateList(newItems: List<SubjectWorkItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun submitList(list: List<SubjectWorkItem>?, commitCallback: (() -> Unit)? = null) {
        items = if (list != null) ArrayList(list) else emptyList()
        notifyDataSetChanged()
        commitCallback?.invoke()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ItemViewHolder {
        val binding = ItemSubjectWorkBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ItemViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ItemViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ItemViewHolder(private val binding: ItemSubjectWorkBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SubjectWorkItem) {
            val context = binding.root.context
            val typePrefix = when (item.itemType) {
                "HOMEWORK" -> "HOMEWORK"
                "PRACTICAL" -> "PRACTICAL"
                "EXAM" -> when {
                    item.examType.contains("Final", ignoreCase = true) -> "SEMESTER FINAL"
                    item.examType.contains("Midterm", ignoreCase = true) -> "MIDTERM EXAM"
                    item.examType.contains("CT", ignoreCase = true) || item.examType.contains("Class Test", ignoreCase = true) -> "CLASS TEST (CT)"
                    item.examType.contains("Quiz", ignoreCase = true) -> "QUIZ"
                    item.examType.contains("Lab", ignoreCase = true) -> "LAB EXAM"
                    item.examType.contains("Viva", ignoreCase = true) || item.examType.contains("Presentation", ignoreCase = true) -> "PRESENTATION / VIVA"
                    item.examType.isNotBlank() -> item.examType.uppercase()
                    else -> "EXAM"
                }
                else -> "ASSIGNMENT"
            }
            binding.tvWorkItemType.text = typePrefix
            binding.tvWorkItemTitle.text = item.title
            binding.tvWorkItemDescription.text = item.description
            binding.tvWorkItemDescription.visibility = if (item.description.isEmpty()) View.GONE else View.VISIBLE

            val daysRemaining = item.getDaysRemaining()
            val countdownBadge = when {
                daysRemaining < 0 -> " (${com.duorhythm.app.util.MicroCopyPool.get(context, com.duorhythm.app.util.MicroCopyPool.Slot.CHIP_OVERDUE, seed = item.id.toInt())})"
                daysRemaining == 0L -> " (${com.duorhythm.app.util.MicroCopyPool.get(context, com.duorhythm.app.util.MicroCopyPool.Slot.CHIP_TODAY, seed = item.id.toInt())})"
                daysRemaining == 1L -> " (${com.duorhythm.app.util.MicroCopyPool.get(context, com.duorhythm.app.util.MicroCopyPool.Slot.CHIP_TOMORROW, seed = item.id.toInt())})"
                else -> " (in $daysRemaining days)"
            }
            binding.tvWorkItemDates.text = "Start: ${item.startDate}  •  Due: ${item.endDate}$countdownBadge"

            if (item.scoreOrMarks.isNotEmpty()) {
                binding.tvWorkItemScore.visibility = View.VISIBLE
                binding.tvWorkItemScore.text = "Marks: ${item.scoreOrMarks}"
            } else {
                binding.tvWorkItemScore.visibility = View.GONE
            }

            binding.tvWorkItemStatus.text = item.status
            if (item.status == "DONE") {
                binding.tvWorkItemStatus.setTextColor(ContextCompat.getColor(context, R.color.income_green))
                binding.tvWorkItemStatus.setBackgroundColor(0x2210B981)
                binding.btnToggleComplete.text = "Mark as Pending"
            } else {
                binding.tvWorkItemStatus.setTextColor(ContextCompat.getColor(context, R.color.accent_amber))
                binding.tvWorkItemStatus.setBackgroundColor(0x22F59E0B)
                binding.btnToggleComplete.text = "Mark as Done"
            }

            // Bind Room correctly
            if (!item.room.isNullOrBlank()) {
                binding.tvAssessmentRoom.visibility = View.VISIBLE
                binding.tvAssessmentRoom.text = "Room: ${item.room}"
            } else {
                binding.tvAssessmentRoom.visibility = View.GONE
            }

            // Bind Attachment correctly
            if (!item.attachmentName.isNullOrBlank()) {
                binding.layoutAttachmentPreview.visibility = View.VISIBLE
                binding.tvAttachmentFileName.text = item.attachmentName
                binding.layoutAttachmentPreview.setOnClickListener {
                    val uriString = item.attachmentUri
                    if (!uriString.isNullOrBlank()) {
                        try {
                            val uri = Uri.parse(uriString)
                            val fileExists = com.duorhythm.app.util.FileUtils.checkFileExists(context, uri)
                            if (!fileExists) {
                                com.google.android.material.snackbar.Snackbar.make(binding.root, "Original file not found on this device.", com.google.android.material.snackbar.Snackbar.LENGTH_LONG).show()
                                return@setOnClickListener
                            }
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            com.google.android.material.snackbar.Snackbar.make(binding.root, "Unable to open attachment.", com.google.android.material.snackbar.Snackbar.LENGTH_SHORT).show()
                        }
                    }
                }
            } else {
                binding.layoutAttachmentPreview.visibility = View.GONE
            }

            if (item.itemType != "EXAM" && item.attachmentPath.isNotEmpty() && File(item.attachmentPath).exists()) {
                binding.layoutAttachment.visibility = View.VISIBLE
                val file = File(item.attachmentPath)
                binding.tvAttachmentName.text = "Attachment: ${file.name}"
                binding.layoutAttachment.setOnClickListener {
                    try {
                        val authority = "${context.packageName}.fileprovider"
                        val fileUri = FileProvider.getUriForFile(context, authority, file)
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(fileUri, "*/*")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Open File"))
                    } catch (_: Exception) {
                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "Attachment saved at: ${file.name}")
                    }
                }
            } else {
                binding.layoutAttachment.visibility = View.GONE
            }

            binding.btnToggleComplete.setOnClickListener {
                val nextStatus = if (item.status == "DONE") "PENDING" else "DONE"
                if (nextStatus == "DONE" || nextStatus == "COMPLETED") {
                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                        itemView.context,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_COMPLETED
                    )
                }
                onToggleStatus(item, nextStatus)
            }

            binding.root.setOnClickListener {
                onItemClick?.invoke(item)
            }

            binding.btnDeleteWorkItem.visibility = View.VISIBLE
            binding.btnDeleteWorkItem.setOnClickListener {
                onDeleteClick(item)
            }
        }
    }
}
