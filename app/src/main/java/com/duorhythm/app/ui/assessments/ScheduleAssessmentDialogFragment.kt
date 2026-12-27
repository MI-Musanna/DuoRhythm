package com.duorhythm.app.ui.assessments

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.entity.AssessmentEntity
import com.duorhythm.app.data.local.pref.ProfileManager
import com.duorhythm.app.data.model.StudentSubject
import com.duorhythm.app.databinding.DialogScheduleAssessmentBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class ScheduleAssessmentDialogFragment : DialogFragment() {

    private var _binding: DialogScheduleAssessmentBinding? = null
    val binding get() = _binding!!

    private var existingAssessment: AssessmentEntity? = null
    private var isCreateMode: Boolean = true
    private var selectedCategory: String = "Semester Final Exam"
    private var courses: List<StudentSubject> = emptyList()
    private var selectedCourseId: Long = 0L
    private var selectedCourse: StudentSubject? = null
    private var lastAutoFilledInstructor: String = ""
    private var onSavedListener: (() -> Unit)? = null

    // Aliases to match property names in prompt
    val tvDialogTitle get() = binding.tvAssessmentDialogTitle
    val btnSubmitAssessment get() = binding.btnSaveAssessment
    val etTitle get() = binding.etAssessmentTitle
    val etDate get() = binding.etAssessmentDate
    val etTime get() = binding.etAssessmentTime
    val etRoom get() = binding.etAssessmentRoom
    val etInstructor get() = binding.etAssessmentTeacher
    val etSyllabus get() = binding.etAssessmentSyllabus

    fun setOnSavedListener(listener: () -> Unit) {
        onSavedListener = listener
    }

    fun setupEditMode(assessment: AssessmentEntity) {
        existingAssessment = assessment
        isCreateMode = false
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = DialogScheduleAssessmentBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.92).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.duorhythm.app.util.ViewAnimationExtensions.applySpringToAllButtons(view)
        val context = requireContext()
        val db = DatabaseHelper.getInstance(context)
        val profileId = ProfileManager.getActiveProfileId()

        courses = db.getAllStudentSubjects(profileId)
        val courseNames = courses.map { if (it.code.isNotBlank()) "[${it.code}] ${it.name}" else it.name }
        val courseAdapter = ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, courseNames)
        binding.actvAssessmentSubject.setAdapter(courseAdapter)

        val categories = try {
            db.getAssessmentCategories(profileId).ifEmpty {
                listOf("Class Test (CT)", "Quiz", "Midterm Examination", "Semester Final Exam", "Lab Exam / Practical", "Presentation / Viva")
            }
        } catch (_: Exception) {
            listOf("Class Test (CT)", "Quiz", "Midterm Examination", "Semester Final Exam", "Lab Exam / Practical", "Presentation / Viva")
        }

        binding.chipGroupAssessmentCategory.removeAllViews()
        for (cat in categories) {
            val chip = com.google.android.material.chip.Chip(context).apply {
                text = cat
                isCheckable = true
                isChecked = cat.equals(selectedCategory, ignoreCase = true)
                setOnCheckedChangeListener { _, isChecked ->
                    if (isChecked) {
                        applyCategorySmartRules(cat, fillIfEmpty = true)
                    }
                }
            }
            binding.chipGroupAssessmentCategory.addView(chip)
        }

        binding.actvAssessmentSubject.setOnItemClickListener { _, _, position, _ ->
            val pickedCourse = courses.getOrNull(position)
            if (pickedCourse != null) {
                selectedCourse = pickedCourse
                selectedCourseId = pickedCourse.id
                if (!com.duorhythm.app.ui.portal.ScheduleAssessmentDialog.isCentralExamCategory(selectedCategory)) {
                    val instructorName = if (pickedCourse.instructorName.isNotBlank()) pickedCourse.instructorName else pickedCourse.teacherName
                    val currentTeacher = binding.etAssessmentTeacher.text?.toString()?.trim().orEmpty()
                    if (currentTeacher.isEmpty() || currentTeacher == lastAutoFilledInstructor || isCreateMode) {
                        binding.etAssessmentTeacher.setText(instructorName)
                        lastAutoFilledInstructor = instructorName
                    }
                }
            }
        }

        existingAssessment?.let { populateExistingData(it) }
        applyCategorySmartRules(selectedCategory, fillIfEmpty = isCreateMode)

        val expandMore = existingAssessment?.let {
            it.room.isNotBlank() || it.instructor.isNotBlank() || it.syllabus.isNotBlank()
        } ?: false
        com.duorhythm.app.util.AnimationUtils.setupMoreOptionsAccordion(
            toggleRow = binding.btnToggleAssessmentMoreOptions,
            chevronView = binding.ivAssessmentMoreOptionsChevron,
            contentContainer = binding.layoutAssessmentMoreOptions,
            transitionRoot = binding.root as? ViewGroup,
            initiallyExpanded = expandMore
        )

        // Date Picker
        binding.etAssessmentDate.setOnClickListener {
            val cal = Calendar.getInstance()
            DatePickerDialog(context, { _, year, month, day ->
                val chosen = Calendar.getInstance().apply { set(year, month, day) }
                binding.etAssessmentDate.setText(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(chosen.time))
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }

        // Time Picker
        binding.etAssessmentTime.setOnClickListener {
            val cal = Calendar.getInstance()
            TimePickerDialog(context, { _, hourOfDay, minute ->
                cal.set(Calendar.HOUR_OF_DAY, hourOfDay)
                cal.set(Calendar.MINUTE, minute)
                binding.etAssessmentTime.setText(SimpleDateFormat("hh:mm a", Locale.US).format(cal.time))
            }, 10, 0, false).show()
        }

        binding.btnSaveAssessment.setOnClickListener {
            saveAssessment()
        }
    }

    fun applyCategorySmartRules(category: String, fillIfEmpty: Boolean = true) {
        selectedCategory = category
        val isCentral = com.duorhythm.app.ui.portal.ScheduleAssessmentDialog.isCentralExamCategory(category)
        if (_binding == null) return
        if (isCentral) {
            binding.tilAssessmentTeacher.hint = "Invigilator / Hall Guard (Optional)"
            binding.tilAssessmentRoom.hint = "Exam Hall / Seat Room (Optional)"
            val currentTeacher = binding.etAssessmentTeacher.text?.toString()?.trim().orEmpty()
            if (lastAutoFilledInstructor.isNotBlank() && currentTeacher == lastAutoFilledInstructor) {
                binding.etAssessmentTeacher.setText("")
                lastAutoFilledInstructor = ""
            }
            if (isCreateMode &&
                binding.etAssessmentRoom.text.isNullOrBlank() &&
                binding.etAssessmentSyllabus.text.isNullOrBlank() &&
                binding.etAssessmentTeacher.text.isNullOrBlank()
            ) {
                binding.layoutAssessmentMoreOptions.visibility = View.GONE
                binding.ivAssessmentMoreOptionsChevron.rotation = 0f
            }
        } else {
            binding.tilAssessmentTeacher.hint = "Instructor"
            binding.tilAssessmentRoom.hint = "Room / Hall"
            if (fillIfEmpty && binding.etAssessmentTeacher.text.isNullOrBlank()) {
                val course = selectedCourse ?: courses.find { it.id == selectedCourseId }
                val teacherName = course?.let {
                    if (it.instructorName.isNotBlank()) it.instructorName else it.teacherName
                }?.trim().orEmpty()
                if (teacherName.isNotBlank()) {
                    binding.etAssessmentTeacher.setText(teacherName)
                    lastAutoFilledInstructor = teacherName
                }
            }
        }
    }

    fun populateExistingData(assessment: AssessmentEntity) {
        selectedCategory = assessment.type
        binding.tvAssessmentDialogTitle.text = "Edit Assessment"
        binding.btnSaveAssessment.text = "UPDATE ASSESSMENT"
        binding.etAssessmentTitle.setText(assessment.title)
        binding.etAssessmentDate.setText(assessment.dueDate)
        binding.etAssessmentTime.setText(assessment.dueTime)
        binding.etAssessmentRoom.setText(assessment.room)

        val course = courses.find { it.id == assessment.courseId }
        selectedCourse = course
        val fallbackInstructor = course?.let {
            if (it.instructorName.isNotBlank()) it.instructorName else it.teacherName
        } ?: ""
        if (assessment.instructor.isNotBlank()) {
            binding.etAssessmentTeacher.setText(assessment.instructor)
        } else if (!com.duorhythm.app.ui.portal.ScheduleAssessmentDialog.isCentralExamCategory(assessment.type) && fallbackInstructor.isNotBlank()) {
            binding.etAssessmentTeacher.setText(fallbackInstructor)
            lastAutoFilledInstructor = fallbackInstructor
        }

        binding.etAssessmentSyllabus.setText(assessment.syllabus)
        selectedCourseId = assessment.courseId
        if (course != null) {
            val display = if (course.code.isNotBlank()) "[${course.code}] ${course.name}" else course.name
            binding.actvAssessmentSubject.setText(display, false)
        }
        applyCategorySmartRules(selectedCategory, fillIfEmpty = false)
    }

    private fun saveAssessment() {
        val title = binding.etAssessmentTitle.text?.toString()?.trim().orEmpty()
        val date = binding.etAssessmentDate.text?.toString()?.trim().orEmpty()
        val time = binding.etAssessmentTime.text?.toString()?.trim().orEmpty()
        val room = binding.etAssessmentRoom.text?.toString()?.trim().orEmpty()
        val syllabus = binding.etAssessmentSyllabus.text?.toString()?.trim().orEmpty()
        val instructorText = binding.etAssessmentTeacher.text?.toString()?.trim().orEmpty()

        if (title.isBlank()) {
            binding.tilAssessmentTitle.error = "Assessment title is required"
            return
        }

        val db = DatabaseHelper.getInstance(requireContext())
        val profileId = ProfileManager.getActiveProfileId()

        val entityToSave = existingAssessment?.copy(
            title = title,
            courseId = selectedCourseId,
            dueDate = date,
            dueTime = time,
            room = room,
            instructor = instructorText,
            syllabus = syllabus
        ) ?: AssessmentEntity(
            profileId = profileId,
            courseId = selectedCourseId,
            title = title,
            type = selectedCategory,
            dueDate = date,
            dueTime = time,
            room = room,
            instructor = instructorText,
            syllabus = syllabus
        )

        if (isCreateMode) {
            db.insertAssessment(entityToSave)
        } else {
            db.updateAssessment(entityToSave)
        }

        com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(requireContext())
        com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
            activity,
            com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
            "📚"
        )
        com.duorhythm.app.ui.custom.DuoAlertBanner.success(
            requireContext(),
            if (isCreateMode) com.duorhythm.app.util.MicroCopyPool.get(requireContext(), com.duorhythm.app.util.MicroCopyPool.Slot.EXAM_ADDED) else "Assessment updated!"
        )
        onSavedListener?.invoke()
        dismiss()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
