package com.duorhythm.app.ui.tasks

import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.R
import com.duorhythm.app.data.model.TaskEntity
import com.duorhythm.app.data.model.TaskItem
import com.duorhythm.app.data.model.isScheduledForToday
import com.duorhythm.app.databinding.ItemTaskBinding
import com.duorhythm.app.util.AnimationUtils

class TasksAdapter(
    private var tasks: List<TaskItem> = emptyList(),
    private val onToggleCompleted: (TaskItem, Boolean) -> Unit,
    private val onTaskClick: (TaskItem) -> Unit,
    private val onDeleteClick: (TaskItem) -> Unit
) : RecyclerView.Adapter<TasksAdapter.TaskViewHolder>() {

    private var masterTaskList: List<TaskEntity> = emptyList()
    private var currentFilterType: String = "All"
    private var currentSearchQuery: String = ""
    private var suppressEntryAnimUntil: Long = 0L

    var onFilterApplied: ((filteredCount: Int, totalCount: Int) -> Unit)? = null
    val masterItemCount: Int get() = masterTaskList.size
    val pendingMasterCount: Int get() = masterTaskList.count { !it.isCompleted && it.progress < 100 }

    fun setMasterTasks(list: List<TaskEntity>) {
        masterTaskList = list
        applyFilters()
    }

    fun updateFilterType(filterType: String) {
        currentFilterType = filterType
        applyFilters()
    }

    fun updateSearchQuery(query: String) {
        currentSearchQuery = query.lowercase().trim()
        applyFilters()
    }

    private fun applyFilters() {
        val filtered = masterTaskList.filter { task ->
            val matchesType = when (currentFilterType) {
                "All", "ALL" -> true
                "Today", "TODAY" -> task.isScheduledForToday()
                "Completed", "COMPLETED" -> task.isCompleted
                else -> task.category.equals(currentFilterType, ignoreCase = true)
            }

            val matchesQuery = if (currentSearchQuery.isEmpty()) {
                true
            } else {
                task.title.lowercase().contains(currentSearchQuery) ||
                task.category.lowercase().contains(currentSearchQuery) ||
                task.priority.lowercase().contains(currentSearchQuery)
            }

            matchesType && matchesQuery
        }
        submitList(ArrayList(filtered))
        onFilterApplied?.invoke(filtered.size, masterTaskList.size)
    }

    fun submitList(list: List<TaskEntity>) {
        tasks = list
        notifyDataSetChanged()
    }

    fun updateList(newTasks: List<TaskItem>) {
        masterTaskList = newTasks
        applyFilters()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TaskViewHolder {
        val binding = ItemTaskBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return TaskViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TaskViewHolder, position: Int) {
        holder.bind(tasks[position])
        if (System.currentTimeMillis() > suppressEntryAnimUntil) {
            AnimationUtils.animateItemEntry(holder.itemView, position)
        } else {
            holder.itemView.alpha = 1f
            holder.itemView.translationY = 0f
        }
    }

    override fun getItemCount(): Int = tasks.size

    fun removeItemAnimated(task: com.duorhythm.app.data.model.TaskItem) {
        suppressEntryAnimUntil = System.currentTimeMillis() + 600L
        masterTaskList = masterTaskList.filter { it.id != task.id }
        val idx = tasks.indexOfFirst { it.id == task.id }
        if (idx != -1) {
            val mutable = tasks.toMutableList()
            mutable.removeAt(idx)
            tasks = mutable
            notifyItemRemoved(idx)
        }
        onFilterApplied?.invoke(tasks.size, masterTaskList.size)
    }

    fun removeItemAnimated(position: Int) {
        if (position in 0 until tasks.size) {
            val item = tasks[position]
            removeItemAnimated(item)
        }
    }

    inner class TaskViewHolder(private val binding: ItemTaskBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(task: TaskItem) {
            val context = binding.root.context
            binding.root.setOnClickListener {
                onTaskClick(task)
            }
            binding.tvTaskTitle.text = task.title
            binding.tvTaskDescription.text = task.description
            binding.tvTaskDescription.visibility = if (task.description.isEmpty()) View.GONE else View.VISIBLE

            binding.cbTaskCompleted.setOnCheckedChangeListener(null)
            binding.cbTaskCompleted.isChecked = task.isCompleted
            if (task.isCompleted) {
                binding.tvTaskTitle.paintFlags = binding.tvTaskTitle.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                binding.tvTaskTitle.setTextColor(ContextCompat.getColor(context, R.color.text_muted))
            } else {
                binding.tvTaskTitle.paintFlags = binding.tvTaskTitle.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                binding.tvTaskTitle.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            }

            binding.tvTaskCategory.text = task.category

            if (task.isGoal) {
                val hasDue = !task.dueDate.isNullOrBlank()
                val hasStart = !task.startDate.isNullOrBlank()
                if (hasDue && hasStart) {
                    binding.tvTaskDueDate.text = "${com.duorhythm.app.util.TaskDateUtils.formatDisplayDate(task.startDate)} → ${com.duorhythm.app.util.TaskDateUtils.formatDisplayDate(task.dueDate)}"
                    binding.tvTaskDueDate.setTextColor(ContextCompat.getColor(context, R.color.accent_amber))
                    binding.tvTaskDueDate.visibility = View.VISIBLE
                } else if (hasDue) {
                    binding.tvTaskDueDate.text = "Target: ${com.duorhythm.app.util.TaskDateUtils.formatDisplayDate(task.dueDate)}"
                    binding.tvTaskDueDate.setTextColor(ContextCompat.getColor(context, R.color.accent_amber))
                    binding.tvTaskDueDate.visibility = View.VISIBLE
                } else if (hasStart) {
                    binding.tvTaskDueDate.text = "Started: ${com.duorhythm.app.util.TaskDateUtils.formatDisplayDate(task.startDate)}"
                    binding.tvTaskDueDate.setTextColor(ContextCompat.getColor(context, R.color.accent_amber))
                    binding.tvTaskDueDate.visibility = View.VISIBLE
                } else {
                    binding.tvTaskDueDate.visibility = View.GONE
                }
            } else {
                if (task.dueDate.isNullOrBlank()) {
                    binding.tvTaskDueDate.visibility = View.GONE
                } else {
                    val today = com.duorhythm.app.util.TaskDateUtils.getTodayStorageDate()
                    val formattedDue = com.duorhythm.app.util.TaskDateUtils.formatDisplayDate(task.dueDate)
                    if (!task.isCompleted && task.dueDate < today) {
                        val chip = com.duorhythm.app.util.MicroCopyPool.get(
                            context,
                            com.duorhythm.app.util.MicroCopyPool.Slot.CHIP_OVERDUE,
                            seed = task.id.toInt()
                        )
                        binding.tvTaskDueDate.text = "$formattedDue ($chip)"
                        binding.tvTaskDueDate.setTextColor(ContextCompat.getColor(context, R.color.priority_high))
                    } else if (task.dueDate == today) {
                        binding.tvTaskDueDate.text = com.duorhythm.app.util.MicroCopyPool.get(
                            context,
                            com.duorhythm.app.util.MicroCopyPool.Slot.CHIP_TODAY,
                            seed = task.id.toInt()
                        )
                        binding.tvTaskDueDate.setTextColor(ContextCompat.getColor(context, R.color.accent_sky))
                    } else {
                        binding.tvTaskDueDate.text = formattedDue
                        binding.tvTaskDueDate.setTextColor(ContextCompat.getColor(context, R.color.text_muted))
                    }
                    binding.tvTaskDueDate.visibility = View.VISIBLE
                }
            }

            // Priority badge
            binding.tvTaskPriority.text = task.priority
            when (task.priority) {
                "HIGH" -> {
                    binding.tvTaskPriority.setTextColor(ContextCompat.getColor(context, R.color.priority_high))
                    binding.tvTaskPriority.setBackgroundColor(0x22EF4444)
                }
                "MEDIUM" -> {
                    binding.tvTaskPriority.setTextColor(ContextCompat.getColor(context, R.color.priority_medium))
                    binding.tvTaskPriority.setBackgroundColor(0x22F59E0B)
                }
                "LOW" -> {
                    binding.tvTaskPriority.setTextColor(ContextCompat.getColor(context, R.color.priority_low))
                    binding.tvTaskPriority.setBackgroundColor(0x223B82F6)
                }
                else -> {
                    binding.tvTaskPriority.setTextColor(ContextCompat.getColor(context, R.color.priority_none))
                    binding.tvTaskPriority.setBackgroundColor(0x2294A3B8)
                }
            }

            // Goal Progress vs Task Completion
            if (task.isGoal) {
                binding.cbTaskCompleted.visibility = View.GONE
                binding.layoutGoalProgress.visibility = View.VISIBLE
                binding.pbGoalProgress.progress = task.progress
                binding.tvGoalProgressPercent.text = "${task.progress}%"
            } else {
                binding.cbTaskCompleted.visibility = View.VISIBLE
                binding.layoutGoalProgress.visibility = View.GONE
            }

            binding.cbTaskCompleted.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) {
                    binding.cbTaskCompleted.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    binding.cbTaskCompleted.scaleX = 0.72f
                    binding.cbTaskCompleted.scaleY = 0.72f
                    binding.cbTaskCompleted.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(260L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(2.6f))
                        .start()
                }
                com.duorhythm.app.util.DuoMotionHelper.playTaskCompletionPop(binding.root) {
                    onToggleCompleted(task, isChecked)
                }
            }

            binding.btnDeleteTask.setOnClickListener {
                onDeleteClick(task)
            }
            AnimationUtils.attachTactileFeedback(binding.btnDeleteTask)
        }
    }
}
