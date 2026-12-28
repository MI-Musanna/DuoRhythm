package com.duorhythm.app.ui.schedule

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.data.model.ClassScheduleItem
import com.duorhythm.app.databinding.ItemClassScheduleBinding
import com.duorhythm.app.service.ReminderManager
import com.duorhythm.app.util.AnimationUtils
import java.util.Calendar

class ClassesAdapter(
    private var classes: List<ClassScheduleItem>,
    private var selectedDayOfWeek: Int = 1,
    private val onDeleteClick: (ClassScheduleItem) -> Unit,
    private val onItemClick: ((ClassScheduleItem) -> Unit)? = null
) : RecyclerView.Adapter<ClassesAdapter.ClassViewHolder>() {

    val classesList = classes.toMutableList()
    private var suppressedClassIds: Set<Long> = emptySet()

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long {
        return if (position in classesList.indices) classesList[position].id else RecyclerView.NO_ID
    }

    fun updateList(
        newClasses: List<ClassScheduleItem>,
        dayOfWeek: Int,
        newSuppressedClassIds: Set<Long> = emptySet()
    ) {
        val metaChanged = (dayOfWeek != selectedDayOfWeek || newSuppressedClassIds != suppressedClassIds)
        val oldList = classesList.toList()
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldList.size
            override fun getNewListSize(): Int = newClasses.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return oldList[oldItemPosition].id == newClasses[newItemPosition].id
            }
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return !metaChanged && oldList[oldItemPosition] == newClasses[newItemPosition]
            }
        })
        classes = newClasses
        classesList.clear()
        classesList.addAll(newClasses)
        selectedDayOfWeek = dayOfWeek
        suppressedClassIds = newSuppressedClassIds
        diff.dispatchUpdatesTo(this)
    }

    fun onItemMove(fromPosition: Int, toPosition: Int) {
        if (fromPosition !in classesList.indices || toPosition !in classesList.indices) return
        if (fromPosition < toPosition) {
            for (i in fromPosition until toPosition) {
                java.util.Collections.swap(classesList, i, i + 1)
            }
        } else {
            for (i in fromPosition downTo toPosition + 1) {
                java.util.Collections.swap(classesList, i, i - 1)
            }
        }
        classes = classesList.toList()
        notifyItemMoved(fromPosition, toPosition)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ClassViewHolder {
        val binding = ItemClassScheduleBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ClassViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ClassViewHolder, position: Int) {
        holder.bind(classesList[position])
    }

    override fun getItemCount(): Int = classesList.size

    fun removeItemAnimated(position: Int) {
        if (position in 0 until classesList.size) {
            classesList.removeAt(position)
            classes = classesList.toList()
            notifyItemRemoved(position)
        }
    }

    fun removeByIdAnimated(id: Long): Boolean {
        val idx = classesList.indexOfFirst { it.id == id }
        if (idx >= 0) {
            removeItemAnimated(idx)
            return true
        }
        return false
    }

    inner class ClassViewHolder(private val binding: ItemClassScheduleBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ClassScheduleItem) {
            binding.tvClassSubject.text = item.subjectName

            // Details (Room & Teacher)
            val detailParts = mutableListOf<String>()
            if (item.room.isNotBlank()) detailParts.add("Room: ${item.room}")
            if (item.teacher.isNotBlank()) detailParts.add(item.teacher)
            val detailsText = detailParts.joinToString(" • ")
            binding.tvClassDetails.text = detailsText
            binding.tvClassDetails.visibility = if (detailsText.isEmpty()) View.GONE else View.VISIBLE

            // Class Type Pill
            val typeStr = item.classType.ifBlank { "LECTURE" }
            binding.tvClassType.text = typeStr
            when (typeStr.uppercase()) {
                "LAB" -> {
                    binding.tvClassType.setTextColor(0xFF059669.toInt())
                    binding.tvClassType.setBackgroundColor(0x2210B981)
                }
                "TUTORIAL" -> {
                    binding.tvClassType.setTextColor(0xFFD97706.toInt())
                    binding.tvClassType.setBackgroundColor(0x22F59E0B)
                }
                "SEMINAR" -> {
                    binding.tvClassType.setTextColor(0xFF7C3AED.toInt())
                    binding.tvClassType.setBackgroundColor(0x228B5CF6)
                }
                else -> {
                    binding.tvClassType.setTextColor(0xFF2563EB.toInt())
                    binding.tvClassType.setBackgroundColor(0x222563EB)
                }
            }

            // Building or link
            if (item.buildingOrLink.isNotBlank()) {
                binding.tvClassBuilding.visibility = View.VISIBLE
                binding.tvClassBuilding.text = item.buildingOrLink
            } else {
                binding.tvClassBuilding.visibility = View.GONE
            }

            binding.tvClassTime.text = "${item.startTime} - ${item.endTime}"

            val parsedColor = try {
                Color.parseColor(item.colorHex)
            } catch (_: Exception) {
                0xFF2563EB.toInt()
            }
            val density = binding.root.resources.displayMetrics.density
            val pillDrawable = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 2f * density
                setColor(parsedColor)
            }
            binding.viewClassColor.background = pillDrawable

            // Calculate live status: In Session Now vs Next Up
            val nowCal = Calendar.getInstance()
            val currentDayOfWeek = when (nowCal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> 1
                Calendar.TUESDAY -> 2
                Calendar.WEDNESDAY -> 3
                Calendar.THURSDAY -> 4
                Calendar.FRIDAY -> 5
                Calendar.SATURDAY -> 6
                Calendar.SUNDAY -> 7
                else -> 1
            }

            val isSuppressed = item.id in suppressedClassIds
            binding.root.alpha = if (isSuppressed) 0.55f else 1.0f

            val isToday = (currentDayOfWeek == selectedDayOfWeek)
            if (isSuppressed) {
                binding.tvClassLiveStatus.visibility = View.VISIBLE
                binding.tvClassLiveStatus.text = "⏸ PAUSED"
                binding.tvClassLiveStatus.setTextColor(0xFFF59E0B.toInt())
                binding.tvClassLiveStatus.setBackgroundColor(0x22F59E0B)
            } else if (isToday) {
                val nowMinutes = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
                val startPair = ReminderManager.parseTimeString(item.startTime)
                val endPair = ReminderManager.parseTimeString(item.endTime)

                if (startPair != null && endPair != null) {
                    val startMinutes = startPair.first * 60 + startPair.second
                    val endMinutes = endPair.first * 60 + endPair.second

                    if (nowMinutes in startMinutes..endMinutes) {
                        binding.tvClassLiveStatus.visibility = View.VISIBLE
                        binding.tvClassLiveStatus.text = "● IN SESSION NOW"
                        binding.tvClassLiveStatus.setTextColor(0xFF10B981.toInt())
                        binding.tvClassLiveStatus.setBackgroundColor(0x2210B981)
                    } else if (isNextUpcomingClass(nowMinutes, startMinutes)) {
                        binding.tvClassLiveStatus.visibility = View.VISIBLE
                        binding.tvClassLiveStatus.text = "⏳ NEXT UP"
                        binding.tvClassLiveStatus.setTextColor(0xFF0EA5E9.toInt())
                        binding.tvClassLiveStatus.setBackgroundColor(0x220EA5E9)
                    } else {
                        binding.tvClassLiveStatus.visibility = View.GONE
                    }
                } else {
                    binding.tvClassLiveStatus.visibility = View.GONE
                }
            } else {
                binding.tvClassLiveStatus.visibility = View.GONE
            }

            binding.btnDeleteClass.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in classesList.indices) {
                    onDeleteClick(classesList[pos])
                }
            }
            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in classesList.indices) {
                    onItemClick?.invoke(classesList[pos])
                }
            }
            AnimationUtils.attachTactileFeedback(binding.btnDeleteClass)
        }

        private fun isNextUpcomingClass(nowMinutes: Int, thisStartMinutes: Int): Boolean {
            if (thisStartMinutes <= nowMinutes) return false
            for (other in classes) {
                if (other.id in suppressedClassIds) continue
                val pair = ReminderManager.parseTimeString(other.startTime) ?: continue
                val otherStart = pair.first * 60 + pair.second
                if (otherStart > nowMinutes && otherStart < thisStartMinutes) {
                    return false
                }
            }
            return true
        }
    }
}
