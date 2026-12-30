package com.duorhythm.app.ui.portal

import com.duorhythm.app.R
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.data.model.StudentSubject
import com.duorhythm.app.data.model.SubjectAttendanceItem
import com.duorhythm.app.databinding.ItemStudentSubjectBinding

class StudentSubjectsAdapter(
    subjects: List<StudentSubject>,
    private var attendanceMap: Map<String, SubjectAttendanceItem> = emptyMap(),
    private var progressMap: Map<Long, Int> = emptyMap(),
    private val onSubjectClick: (StudentSubject) -> Unit,
    private val onDeleteClick: (StudentSubject) -> Unit
) : RecyclerView.Adapter<StudentSubjectsAdapter.SubjectViewHolder>() {

    private val items: MutableList<StudentSubject> = subjects.toMutableList()

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long {
        return if (position in items.indices) items[position].id else RecyclerView.NO_ID
    }

    fun updateList(
        newSubjects: List<StudentSubject>,
        newAttendance: Map<String, SubjectAttendanceItem> = attendanceMap,
        newProgress: Map<Long, Int> = progressMap
    ) {
        applyDiff(newSubjects, newAttendance, newProgress)
    }

    fun submitList(
        list: List<StudentSubject>?,
        newAttendance: Map<String, SubjectAttendanceItem> = attendanceMap,
        newProgress: Map<Long, Int> = progressMap,
        commitCallback: (() -> Unit)? = null
    ) {
        val next = if (list != null) ArrayList(list) else emptyList()
        applyDiff(next, newAttendance, newProgress)
        commitCallback?.invoke()
    }

    private fun applyDiff(
        newSubjects: List<StudentSubject>,
        newAttendance: Map<String, SubjectAttendanceItem>,
        newProgress: Map<Long, Int>
    ) {
        val mapsChanged = (newAttendance != attendanceMap || newProgress != progressMap)
        val oldList = items.toList()
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldList.size
            override fun getNewListSize(): Int = newSubjects.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return oldList[oldItemPosition].id == newSubjects[newItemPosition].id
            }
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return !mapsChanged && oldList[oldItemPosition] == newSubjects[newItemPosition]
            }
        })
        attendanceMap = newAttendance
        progressMap = newProgress
        items.clear()
        items.addAll(newSubjects)
        diff.dispatchUpdatesTo(this)
    }

    fun removeItemAnimated(position: Int): StudentSubject? {
        if (position !in items.indices) return null
        val removed = items.removeAt(position)
        notifyItemRemoved(position)
        return removed
    }

    fun removeByIdAnimated(id: Long): StudentSubject? {
        val idx = items.indexOfFirst { it.id == id }
        return if (idx >= 0) removeItemAnimated(idx) else null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SubjectViewHolder {
        val binding = ItemStudentSubjectBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return SubjectViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SubjectViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class SubjectViewHolder(private val binding: ItemStudentSubjectBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(subject: StudentSubject) {
            binding.root.alpha = 1f
            binding.tvSubjectName.text = subject.name
            binding.tvSubjectCredits.text = "${subject.credits} Credits"
            binding.tvSubjectCode.text = if (subject.code.isNotEmpty()) subject.code else "SUBJECT"

            // Instructor tag
            val instructor = if (subject.instructorName.isNotBlank()) subject.instructorName else "Course Faculty"
            binding.tvInstructorTag.text = instructor

            // Attendance badge & dynamic status
            val att = attendanceMap[subject.name]
            val totalSessions = att?.totalClasses ?: 0
            if (totalSessions > 0) {
                val percentage = (att!!.attendedClasses * 100) / totalSessions
                binding.badgeAttendance.visibility = View.VISIBLE
                binding.tvAttendancePercentage.text = "$percentage% Attendance"
                binding.tvAttendanceRatio.text = "$percentage% Attendance (${att.attendedClasses}/$totalSessions)"

                val ctx = binding.root.context
                val isHealthy = percentage >= 75
                val bgColor = androidx.core.content.ContextCompat.getColor(
                    ctx, if (isHealthy) R.color.chip_tint_work_bg else R.color.chip_tint_rose_bg
                )
                val textColor = androidx.core.content.ContextCompat.getColor(
                    ctx, if (isHealthy) R.color.accent_emerald_work else R.color.accent_rose_danger
                )
                val iconColor = textColor
                val strokeColor = androidx.core.content.ContextCompat.getColor(
                    ctx, if (isHealthy) R.color.chip_tint_work_stroke else R.color.chip_tint_rose_stroke
                )

                binding.badgeAttendance.setCardBackgroundColor(bgColor)
                binding.badgeAttendance.strokeColor = strokeColor
                binding.tvAttendancePercentage.setTextColor(textColor)
                binding.ivAttendanceIcon.imageTintList = ColorStateList.valueOf(iconColor)
            } else {
                // When no sessions recorded yet:
                binding.badgeAttendance.visibility = View.VISIBLE
                binding.tvAttendancePercentage.text = "--% Attendance"
                binding.tvAttendanceRatio.text = "--% Attendance"
                val ctx = binding.root.context
                val neutralBg = androidx.core.content.ContextCompat.getColor(ctx, com.duorhythm.app.R.color.badge_neutral_bg)
                val neutralStroke = androidx.core.content.ContextCompat.getColor(ctx, com.duorhythm.app.R.color.badge_neutral_stroke)
                val neutralText = androidx.core.content.ContextCompat.getColor(ctx, com.duorhythm.app.R.color.badge_neutral_text)
                binding.badgeAttendance.setCardBackgroundColor(neutralBg)
                binding.badgeAttendance.strokeColor = neutralStroke
                binding.tvAttendancePercentage.setTextColor(neutralText)
                binding.ivAttendanceIcon.imageTintList = ColorStateList.valueOf(neutralText)
            }

            // Dynamic Subject Progress based on completed tasks/assessments
            val showProgressBar = binding.root.context
                .getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                .getBoolean("show_course_progress_bar", false)

            if (showProgressBar) {
                binding.layoutSubjectProgress.visibility = View.VISIBLE
                val progressPercentage = progressMap[subject.id] ?: 0
                binding.pbSubjectProgress.progress = progressPercentage
                binding.tvSubjectProgress.text = "$progressPercentage% Progress"
            } else {
                binding.layoutSubjectProgress.visibility = View.GONE
                binding.pbSubjectProgress.progress = 0
            }

            binding.tvSubjectNotes.text = if (subject.notes.isNotBlank()) subject.notes else "Syllabus active • Tap to view homework and practicals."

            val parsedColor = try {
                Color.parseColor(subject.colorHex)
            } catch (_: Exception) {
                0xFF2563EB.toInt()
            }
            val density = binding.root.resources.displayMetrics.density
            val pillDrawable = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 2f * density
                setColor(parsedColor)
            }
            binding.viewSubjectColor.background = pillDrawable

            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in items.indices) onSubjectClick(items[pos])
            }

            binding.btnDeleteSubject.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in items.indices) onDeleteClick(items[pos])
            }
        }
    }
}
