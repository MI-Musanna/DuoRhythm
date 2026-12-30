package com.duorhythm.app.ui.portal

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.database.Cursor
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.duorhythm.app.R
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.pref.ProfileManager
import com.duorhythm.app.data.model.StudentSubject
import com.duorhythm.app.data.model.SubjectMaterial
import com.duorhythm.app.data.model.SubjectWorkItem
import com.duorhythm.app.databinding.ActivityStudentSubjectDetailBinding
import com.duorhythm.app.databinding.DialogAddSubjectItemBinding
import com.duorhythm.app.databinding.DialogEditSubjectBinding
import com.duorhythm.app.service.ReminderManager
import com.duorhythm.app.util.AnimationUtils
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class StudentSubjectDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SUBJECT_ID = "extra_subject_id"

        internal fun sanitizeDisplayFileName(rawName: String): String {
            val base = rawName.replace('\\', '/').substringAfterLast('/')
            val cleaned = base
                .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
                .trim()
                .trimStart('.')
            return cleaned.ifBlank { "material" }
        }
    }

    private lateinit var binding: ActivityStudentSubjectDetailBinding
    private lateinit var dbHelper: DatabaseHelper
    private lateinit var itemsAdapter: SubjectItemsAdapter
    private lateinit var materialsAdapter: CourseDocumentAdapter

    private var subjectId: Long = -1
    private var currentSubject: StudentSubject? = null
    private var currentFilter: String = "ALL"
    private var activeCategoryFilter: String = "All"
    private var allMaterials: List<SubjectMaterial> = emptyList()
    private var currentDocFilter: String = "ALL"
    private var pendingAttachmentPath: String = ""
    private var activeDialogBinding: DialogAddSubjectItemBinding? = null

    private val pickAttachmentLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let { saveAttachmentFromUri(it) }
        }

    private val pickMaterialLauncher =
        registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris: List<Uri> ->
            if (uris.isNotEmpty()) {
                saveMaterialsFromUris(uris)
            }
        }

    private val pickSyllabusLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let { saveSyllabusFromUri(it) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.duorhythm.app.data.local.pref.ThemeManager.applySystemBarAppearance(this, transparentBars = false)
        binding = ActivityStudentSubjectDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        dbHelper = DatabaseHelper.getInstance(this)
        subjectId = intent.getLongExtra(EXTRA_SUBJECT_ID, -1)

        setSupportActionBar(binding.toolbarSubject)
        binding.toolbarSubject.setNavigationOnClickListener {
            if (binding.speedDialSubjectDetail.isExpanded) {
                binding.speedDialSubjectDetail.collapse()
            } else {
                finish()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.speedDialSubjectDetail.isExpanded) {
                    binding.speedDialSubjectDetail.collapse()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            binding.appBarSubject.setPadding(0, systemBars.top, 0, 0)
            insets
        }

        setupRecyclerView()
        setupListeners()
        loadSubject()
        setupSpeedDial()

        // Phase 2: Smooth Scroll-Driven Collapsing Subject Header
        try {
            val root = window.decorView as? android.view.ViewGroup
            fun findNestedScroll(vg: android.view.ViewGroup?): androidx.core.widget.NestedScrollView? {
                if (vg == null) return null
                for (i in 0 until vg.childCount) {
                    val c = vg.getChildAt(i)
                    if (c is androidx.core.widget.NestedScrollView) return c
                    if (c is android.view.ViewGroup) findNestedScroll(c)?.let { return it }
                }
                return null
            }
            val nsv = findNestedScroll(root)
            val heroTitle = binding.tvDetailSubjectTitle
            val thresholdPx = 72f * resources.displayMetrics.density
            nsv?.setOnScrollChangeListener(
                androidx.core.widget.NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, _ ->
                    val progress = (scrollY / thresholdPx).coerceIn(0f, 1f)
                    val scale = 1f - (0.24f * progress)
                    heroTitle.pivotX = 0f
                    heroTitle.pivotY = heroTitle.height / 2f
                    heroTitle.scaleX = scale
                    heroTitle.scaleY = scale
                    heroTitle.alpha = (1f - (progress * 0.75f)).coerceIn(0.25f, 1f)
                    binding.appBarSubject.elevation = (2f + progress * 8f) * resources.displayMetrics.density
                }
            )
        } catch (_: Exception) {}
    }

    private fun setupRecyclerView() {
        itemsAdapter = SubjectItemsAdapter(
            emptyList(),
            onToggleStatus = { item, newStatus ->
                dbHelper.updateSubjectWorkItemStatus(item.id, newStatus)
                if (newStatus == "COMPLETED" || newStatus == "DONE") {
                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                        this,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_COMPLETED
                    )
                }
                com.duorhythm.app.scheduler.AlarmSyncManager.resyncAll(this)
                loadItems()
            },
            onDeleteClick = { item ->
                AlertDialog.Builder(this)
                    .setTitle("Delete Assessment")
                    .setMessage("Remove '${item.title}'?")
                    .setPositiveButton("Delete") { _, _ ->
                        dbHelper.deleteSubjectWorkItem(item.id)
                        com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                            this,
                            com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                            "🗑️"
                        )
                        ReminderManager.cancelExamReminder(this, item.id)
                        com.duorhythm.app.scheduler.AlarmSyncManager.resyncAll(this)
                        loadItems()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )
        binding.rvSubjectItems.layoutManager = LinearLayoutManager(this)
        binding.rvSubjectItems.adapter = itemsAdapter
        AnimationUtils.applySlideUpLayoutAnimation(binding.rvSubjectItems)

        materialsAdapter = CourseDocumentAdapter(
            emptyList(),
            onDeleteClick = { material ->
                AlertDialog.Builder(this)
                    .setTitle("Delete Material")
                    .setMessage("Remove '${material.title}'?")
                    .setPositiveButton("Delete") { _, _ ->
                        dbHelper.deleteSubjectMaterial(material.id)
                        try {
                            File(material.filePath).delete()
                        } catch (_: Exception) {}
                        com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                            this,
                            com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                            "🗑️"
                        )
                        loadMaterials()
                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Document removed")
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )
        binding.rvSubjectMaterials.layoutManager = LinearLayoutManager(this)
        binding.rvSubjectMaterials.adapter = materialsAdapter
        AnimationUtils.applySlideUpLayoutAnimation(binding.rvSubjectMaterials)
    }

    private fun setupListeners() {
        binding.chipGroupDocumentFilter.setOnCheckedChangeListener { _, checkedId ->
            currentDocFilter = when (checkedId) {
                R.id.chipDocFilterPdfs -> "PDF"
                R.id.chipDocFilterImages -> "IMG"
                R.id.chipDocFilterDocs -> "DOC"
                else -> "ALL"
            }
            applyDocumentFilter()
        }


        binding.btnAddSubjectItem.setOnClickListener { showAddItemDialog() }
        binding.btnAddTaskExam.setOnClickListener { showAddItemDialog() }

        binding.btnAddMaterial.setOnClickListener { pickMaterialLauncher.launch("*/*") }

        binding.btnAttachSyllabusFile.setOnClickListener { pickSyllabusLauncher.launch("*/*") }
        binding.btnViewSyllabusFile.setOnClickListener { openSyllabusFile() }

        binding.btnEditSubjectDetails.setOnClickListener { showEditSubjectDialog() }

        AnimationUtils.attachTactileFeedback(
            binding.btnAddSubjectItem,
            binding.btnAddTaskExam,
            binding.btnAddMaterial,
            binding.btnAttachSyllabusFile,
            binding.btnViewSyllabusFile,
            binding.btnEditSubjectDetails
        )

        binding.tvDetailSubjectEmail.setOnClickListener {
            val email = currentSubject?.instructorEmail.orEmpty().trim()
            if (email.isNotEmpty()) {
                try {
                    val intent = Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("mailto:$email")
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Email: $email")
                }
            }
        }
    }

    private fun setupSpeedDial() {
        try {
            binding.btnAddTaskExam.visibility = View.GONE
            binding.btnAddMaterial.visibility = View.GONE
            binding.speedDialSubjectDetail.setBottomOffsetDp(24f)
            binding.speedDialSubjectDetail.setItems(listOf(
                com.duorhythm.app.ui.views.SpeedDialFabView.SpeedDialItem(
                    label = "Add Task / Exam",
                    iconRes = R.drawable.ic_quiz,
                    accentHex = "#38BDF8"
                ) {
                    showAddItemDialog()
                },
                com.duorhythm.app.ui.views.SpeedDialFabView.SpeedDialItem(
                    label = "Add Document",
                    iconRes = R.drawable.ic_article,
                    accentHex = "#38BDF8"
                ) {
                    pickMaterialLauncher.launch("*/*")
                },
                com.duorhythm.app.ui.views.SpeedDialFabView.SpeedDialItem(
                    label = "New Category",
                    iconRes = R.drawable.ic_category,
                    accentHex = "#F59E0B"
                ) {
                    val profileId = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(this)
                    showCreateCategoryModal(profileId, subjectId)
                }
            ))
        } catch (_: Exception) {}
    }

    private fun loadSubject() {
        currentSubject = dbHelper.getStudentSubjectById(subjectId)
        if (currentSubject == null) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Subject not found")
            finish()
            return
        }

        val subject = currentSubject!!
        binding.toolbarSubject.title = subject.name
        binding.tvDetailSubjectTitle.text = subject.name
        binding.tvDetailSubjectCode.text = subject.code.ifEmpty { "SECTION" }
        binding.tvDetailSubjectCredits.text = "${subject.credits} Credits"

        // Instructor
        if (subject.instructorName.isNotBlank()) {
            binding.tvDetailSubjectInstructor.text = "Instructor: ${subject.instructorName}"
            binding.tvDetailSubjectInstructor.visibility = View.VISIBLE
        } else {
            binding.tvDetailSubjectInstructor.text = "Instructor: Not specified"
        }

        if (subject.instructorEmail.isNotBlank()) {
            binding.tvDetailSubjectEmail.text = subject.instructorEmail
            binding.tvDetailSubjectEmail.visibility = View.VISIBLE
        } else {
            binding.tvDetailSubjectEmail.visibility = View.GONE
        }

        if (subject.instructorPhone.isNotBlank()) {
            binding.tvDetailSubjectPhone.text = subject.instructorPhone
            binding.tvDetailSubjectPhone.visibility = View.VISIBLE
            binding.tvDetailSubjectPhone.setOnClickListener {
                val clean = subject.instructorPhone.replace(Regex("[^0-9+]"), "").trim()
                if (clean.isNotEmpty()) {
                    try {
                        val cleanPhone = Uri.encode(clean)
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleanPhone")))
                    } catch (_: ActivityNotFoundException) {
                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "No dialer app installed on this device")
                    } catch (_: Exception) {
                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Cannot open dialer for $clean")
                    }
                }
            }
        } else {
            binding.tvDetailSubjectPhone.visibility = View.GONE
        }

        binding.tvDetailSubjectNotes.text = subject.notes.ifEmpty { "No extra notes available." }

        // Syllabus
        val syllabusText = if (subject.syllabusText.isNotBlank()) subject.syllabusText else subject.notes
        binding.tvSyllabusText.text = if (syllabusText.isNotBlank()) {
            syllabusText
        } else {
            com.duorhythm.app.util.MicroCopyPool.get(this, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_SYLLABUS_TEXT)
        }

        if (subject.syllabusPath.isNotBlank() && File(subject.syllabusPath).exists()) {
            val syllabusFile = File(subject.syllabusPath)
            binding.btnViewSyllabusFile.visibility = View.VISIBLE
            binding.btnViewSyllabusFile.text = "View Syllabus (${syllabusFile.name})"
            binding.btnAttachSyllabusFile.text = "Replace Syllabus PDF"
        } else {
            binding.btnViewSyllabusFile.visibility = View.GONE
            binding.btnAttachSyllabusFile.text = "+ Attach Syllabus PDF"
        }

        loadMaterials()
        loadItems()
        populateDynamicCourseCategoryFilters(subjectId)
    }

    private fun loadMaterials() {
        allMaterials = dbHelper.getMaterialsForSubject(subjectId)
        applyDocumentFilter()
    }

    private fun applyDocumentFilter() {
        val filtered = when (currentDocFilter) {
            "PDF" -> allMaterials.filter { getFileTypeCategory(it) == "PDF" }
            "IMG" -> allMaterials.filter { getFileTypeCategory(it) == "IMG" }
            "DOC" -> allMaterials.filter { getFileTypeCategory(it) == "DOC" }
            else -> allMaterials
        }

        materialsAdapter.updateList(filtered)
        if (filtered.isEmpty()) {
            binding.rvSubjectMaterials.visibility = View.GONE
            binding.layoutEmptyMaterials.visibility = View.VISIBLE
            binding.layoutEmptyMaterials.setState(
                iconRes = R.drawable.ic_file_pdf,
                title = if (allMaterials.isEmpty()) com.duorhythm.app.util.MicroCopyPool.get(this, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_MATERIALS_TITLE) else "No matching materials",
                subtitle = if (allMaterials.isEmpty()) {
                    com.duorhythm.app.util.MicroCopyPool.get(this, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_MATERIALS_SUBTITLE)
                } else {
                    "Switch filters above or attach another document for this course."
                },
                actionText = "+ Attach File"
            ) {
                pickMaterialLauncher.launch("*/*")
            }
            binding.layoutEmptyMaterials.setAccentColor(Color.parseColor("#38BDF8"))
        } else {
            binding.rvSubjectMaterials.visibility = View.VISIBLE
            binding.layoutEmptyMaterials.visibility = View.GONE
        }
    }

    private fun getFileTypeCategory(material: SubjectMaterial): String {
        val ext = File(material.filePath).extension.lowercase()
            .ifEmpty { material.title.substringAfterLast('.', "").lowercase() }
        return when {
            ext == "pdf" || (ext.isEmpty() && material.type == "PDF_DOCUMENT") -> "PDF"
            ext in listOf("jpg", "jpeg", "png", "webp", "gif") || (ext.isEmpty() && material.type == "IMAGE_NOTE") -> "IMG"
            ext in listOf("txt", "doc", "docx", "rtf") -> "DOC"
            else -> "OTHER"
        }
    }

    private fun loadItems() {
        filterCourseAssessments(subjectId, activeCategoryFilter)
    }

    private fun getFileNameFromUri(uri: Uri): String {
        var name = "document_${System.currentTimeMillis()}"
        var cursor: Cursor? = null
        try {
            cursor = contentResolver.query(uri, null, null, null, null)
            if (cursor != null && cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) {
                    name = cursor.getString(nameIndex) ?: name
                }
            }
        } catch (_: Exception) {
        } finally {
            cursor?.close()
        }
        return name
    }

    private fun saveMaterialsFromUris(uris: List<Uri>) {
        try {
            val materialsDir = File(filesDir, "materials").apply { mkdirs() }
            val materialsCanonical = materialsDir.canonicalPath + File.separator
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            var savedCount = 0

            for (uri in uris) {
                try {
                    val originalName = sanitizeDisplayFileName(getFileNameFromUri(uri))
                    val uniquePrefix = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                    val destFile = File(materialsDir, "${uniquePrefix}_$originalName")
                    if (!destFile.canonicalPath.startsWith(materialsCanonical)) continue

                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output)
                        }
                    }

                    val ext = originalName.substringAfterLast('.', "").lowercase()
                    val type = when {
                        ext == "pdf" -> "PDF_DOCUMENT"
                        ext in listOf("jpg", "jpeg", "png", "webp", "gif") -> "IMAGE_NOTE"
                        originalName.contains("syllabus", ignoreCase = true) -> "SYLLABUS"
                        else -> "PDF_DOCUMENT"
                    }

                    val material = SubjectMaterial(
                        subjectId = subjectId,
                        title = originalName,
                        type = type,
                        filePath = destFile.absolutePath,
                        createdAt = today
                    )
                    dbHelper.insertSubjectMaterial(material)
                    savedCount++
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            if (savedCount > 0) {
                loadMaterials()
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    this,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                    "📚"
                )
                val msg = if (savedCount == 1) "Document attached successfully!" else "$savedCount documents attached successfully!"
                com.duorhythm.app.ui.custom.DuoAlertBanner.success(this, msg)
            } else {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Failed to attach documents")
            }
        } catch (e: Exception) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Failed to attach documents: ${e.message}")
        }
    }

    private fun saveMaterialFromUri(uri: Uri) {
        saveMaterialsFromUris(listOf(uri))
    }

    private fun saveSyllabusFromUri(uri: Uri) {
        try {
            val originalName = sanitizeDisplayFileName(getFileNameFromUri(uri))
            val syllabusDir = File(filesDir, "syllabus").apply { mkdirs() }
            val destFile = File(syllabusDir, "${System.currentTimeMillis()}_$originalName")
            if (!destFile.canonicalPath.startsWith(syllabusDir.canonicalPath + File.separator)) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Invalid syllabus file name")
                return
            }

            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }

            currentSubject?.let { subject ->
                val updated = subject.copy(syllabusPath = destFile.absolutePath)
                dbHelper.updateStudentSubject(updated)
                loadSubject()
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    this,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                    "📚"
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.success(this, "Syllabus document attached!")
            }
        } catch (e: Exception) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Failed to attach syllabus: ${e.message}")
        }
    }

    private fun openSyllabusFile() {
        val path = currentSubject?.syllabusPath.orEmpty()
        if (path.isEmpty()) return
        val file = File(path)
        if (!file.exists()) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Syllabus file not found")
            return
        }
        try {
            val authority = "$packageName.fileprovider"
            val fileUri = FileProvider.getUriForFile(this, authority, file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(fileUri, if (file.name.endsWith(".pdf", ignoreCase = true)) "application/pdf" else "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Open Syllabus"))
        } catch (e: Exception) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Cannot open syllabus: ${e.message}")
        }
    }

    private fun showEditSubjectDialog() {
        val subject = currentSubject ?: return
        val dialogBinding = DialogEditSubjectBinding.inflate(layoutInflater)
        dialogBinding.etEditSubjectName.setText(subject.name)
        dialogBinding.etEditSubjectCode.setText(subject.code)
        dialogBinding.etEditSubjectCredits.setText(subject.credits.toString())
        dialogBinding.etEditSubjectInstructor.setText(subject.instructorName)
        dialogBinding.etEditSubjectEmail.setText(subject.instructorEmail)
        dialogBinding.etEditSubjectPhone.setText(subject.instructorPhone)
        dialogBinding.etEditSubjectSyllabus.setText(if (subject.syllabusText.isNotBlank()) subject.syllabusText else subject.notes)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnSaveEditSubject.setOnClickListener {
            val name = dialogBinding.etEditSubjectName.text?.toString()?.trim().orEmpty()
            val code = dialogBinding.etEditSubjectCode.text?.toString()?.trim().orEmpty()
            val credits = dialogBinding.etEditSubjectCredits.text?.toString()?.trim()?.toIntOrNull() ?: 3
            val instructor = dialogBinding.etEditSubjectInstructor.text?.toString()?.trim().orEmpty()
            val email = dialogBinding.etEditSubjectEmail.text?.toString()?.trim().orEmpty()
            val phone = dialogBinding.etEditSubjectPhone.text?.toString()?.trim().orEmpty()
            val syllabus = dialogBinding.etEditSubjectSyllabus.text?.toString()?.trim().orEmpty()

            if (name.isEmpty() || name.all { it.isDigit() }) {
                val msg = if (name.isEmpty()) "Subject name is required" else "Subject name cannot be purely numeric"
                dialogBinding.etEditSubjectName.error = msg
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
                return@setOnClickListener
            }
            if (code.isNotEmpty() && !code.all { it.isDigit() }) {
                val msg = "Subject code must contain digits only"
                dialogBinding.etEditSubjectCode.error = msg
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
                return@setOnClickListener
            }

            val updated = subject.copy(
                name = name,
                code = code,
                credits = credits,
                instructorName = instructor,
                instructorEmail = email,
                instructorPhone = phone,
                syllabusText = syllabus
            )
            val repo = com.duorhythm.app.data.repository.CourseRepository(this)
            repo.updateCourseAndSyncDependencies(subject, updated)
            dialog.dismiss()
            loadSubject()
            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                this,
                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                "📚"
            )
            com.duorhythm.app.ui.custom.DuoAlertBanner.success(this, "Course info & timetable synced!")
        }

        dialogBinding.btnDeleteSubject.setOnClickListener {
            dialog.dismiss()
            AlertDialog.Builder(this)
                .setTitle("Delete Course")
                .setMessage("Are you sure you want to delete '${subject.name}'? All classes, exams, attendance records, and syllabus materials will be removed.")
                .setPositiveButton("Delete") { _, _ ->
                    val repo = com.duorhythm.app.data.repository.CourseRepository(this)
                    repo.deleteCourseCascadeSync(subject.id, subject.code, subject.profileId)
                    com.duorhythm.app.ui.views.ConfettiOverlayView.schedulePending(
                        this,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                        "🗑️"
                    )
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Course and all related records deleted.")
                    finish()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            setDimAmount(0.65f)
        }
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
    }

    private fun saveAttachmentFromUri(uri: Uri) {
        try {
            val originalName = getFileNameFromUri(uri)
            val attachDir = File(filesDir, "attachments").apply { mkdirs() }
            val destFile = File(attachDir, "${System.currentTimeMillis()}_$originalName")

            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            pendingAttachmentPath = destFile.absolutePath
            activeDialogBinding?.tvAttachmentPreview?.text = "Attached: $originalName"
            activeDialogBinding?.tvAttachmentPreview?.setTextColor(0xFF10B981.toInt())
        } catch (e: Exception) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Failed to copy attachment")
        }
    }

    private fun showAddItemDialog() {
        com.duorhythm.app.ui.courses.AddHomeworkDialogFragment.newInstance(subjectId) {
            loadItems()
            populateDynamicCourseCategoryFilters(subjectId)
        }.show(supportFragmentManager, "ADD_HOMEWORK")
    }

    private fun populateDynamicCourseCategoryFilters(courseId: Long) {
        val db = DatabaseHelper.getInstance(this)
        val profileId = ProfileManager.getActiveProfileId()

        // Ensure default categories are seeded if empty
        try {
            db.assessmentCategoryDao.ensureDefaultCategories(profileId)
        } catch (_: Exception) {}

        // 1. Fetch categories that have assessments or are defined for this profile
        val allCourseAssessments = db.getAssessmentsForCourse(courseId)
        val usedCategories = allCourseAssessments
            .map { it.type.trim() }
            .filter { it.isNotBlank() }
        val definedCategories = try { db.getAssessmentCategories(profileId) } catch (_: Exception) { emptyList() }
        val distinctUsedCategories = (usedCategories + definedCategories).distinct().filter { it.isNotBlank() }

        binding.chipGroupCourseFilters.removeAllViews()

        val accentColor = androidx.core.content.ContextCompat.getColor(this, R.color.accent_cyan_primary)
        val strokeInactive = androidx.core.content.ContextCompat.getColor(this, R.color.border_glass_stroke)
        val primaryText = androidx.core.content.ContextCompat.getColor(this, R.color.text_primary_white)
        // Chip "All"
        val chipAll = com.google.android.material.chip.Chip(this).apply {
            text = "All"
            isCheckable = true
            isChecked = (activeCategoryFilter == "All")
            setChipBackgroundColorResource(android.R.color.transparent)
            chipStrokeWidth = 2f
            chipStrokeColor = ColorStateList.valueOf(if (isChecked) accentColor else strokeInactive)
            setTextColor(primaryText)
            setOnClickListener {
                activeCategoryFilter = "All"
                filterCourseAssessments(courseId, "All")
                populateDynamicCourseCategoryFilters(courseId)
            }
        }
        binding.chipGroupCourseFilters.addView(chipAll)

        // Dynamically add chips for categories present in this course or defined
        for (category in distinctUsedCategories) {
            val chip = com.google.android.material.chip.Chip(this).apply {
                text = category
                isCheckable = true
                isChecked = (activeCategoryFilter == category)
                setChipBackgroundColorResource(android.R.color.transparent)
                chipStrokeWidth = 2f
                chipStrokeColor = ColorStateList.valueOf(if (isChecked) accentColor else strokeInactive)
                setTextColor(primaryText)
                checkedIconTint = ColorStateList.valueOf(accentColor)

                setOnClickListener {
                    activeCategoryFilter = category
                    filterCourseAssessments(courseId, category)
                    populateDynamicCourseCategoryFilters(courseId)
                }

                setOnLongClickListener {
                    // Manage: Rename or Delete this category
                    showManageCategoryDialog(profileId, category, courseId)
                    true
                }
            }
            binding.chipGroupCourseFilters.addView(chip)
        }

        // Direct "+ Category" Quick-Create Chip
        val chipAdd = com.google.android.material.chip.Chip(this).apply {
            text = "+ Category"
            isCheckable = false
            setChipBackgroundColorResource(android.R.color.transparent)
            chipStrokeWidth = 2f
            chipStrokeColor = ColorStateList.valueOf(Color.parseColor("#38BDF8"))
            setTextColor(Color.parseColor("#38BDF8"))
            setOnClickListener {
                showCreateCategoryModal(profileId, courseId)
            }
        }
        binding.chipGroupCourseFilters.addView(chipAdd)
    }

    // COMPLETE CATEGORY PURGE: Deletes from category store AND clears category tag on matching items so chip never resurrects
    private fun purgeSubjectCategoryCompletely(subjectId: Long, categoryName: String) {
        try {
            val dbHelper = com.duorhythm.app.data.local.db.DatabaseHelper.getInstance(this)
            val wdb = dbHelper.writableDatabase
            wdb.beginTransaction()
            try {
                // Attempt purge across both Room & SQLite table conventions safely
                val tables = listOf("assessment_categories", "subject_categories", "categories")
                for (tbl in tables) {
                    try {
                        wdb.execSQL("DELETE FROM $tbl WHERE LOWER(TRIM(name)) = LOWER(TRIM(?)) OR LOWER(TRIM(category_name)) = LOWER(TRIM(?))", arrayOf(categoryName, categoryName))
                    } catch (_: Exception) {}
                }
                // Clear orphaned category reference on assessments/subject items so distinct query doesn't revive deleted chip
                val itemTables = listOf("assessments", "subject_items", "subject_works", "subject_work_items")
                for (itbl in itemTables) {
                    try {
                        wdb.execSQL("UPDATE $itbl SET category = '' WHERE LOWER(TRIM(category)) = LOWER(TRIM(?))", arrayOf(categoryName))
                    } catch (_: Exception) {}
                    try {
                        wdb.execSQL("UPDATE $itbl SET type = 'General' WHERE LOWER(TRIM(type)) = LOWER(TRIM(?))", arrayOf(categoryName))
                    } catch (_: Exception) {}
                    try {
                        wdb.execSQL("UPDATE $itbl SET exam_type = 'General' WHERE LOWER(TRIM(exam_type)) = LOWER(TRIM(?))", arrayOf(categoryName))
                    } catch (_: Exception) {}
                    try {
                        wdb.execSQL("UPDATE $itbl SET item_type = 'General' WHERE LOWER(TRIM(item_type)) = LOWER(TRIM(?))", arrayOf(categoryName))
                    } catch (_: Exception) {}
                }
                wdb.setTransactionSuccessful()
            } finally {
                wdb.endTransaction()
            }
        } catch (_: Exception) {}
    }

    private fun showManageCategoryDialog(profileId: Long, categoryName: String, courseId: Long) {
        val options = arrayOf("✏️ Rename Category", "🗑️ Delete Category")
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Category: $categoryName")
            .setItems(options) { _, which ->
                val db = DatabaseHelper.getInstance(this)
                when (which) {
                    0 -> {
                        val input = android.widget.EditText(this).apply {
                            setText(categoryName)
                            setSelection(categoryName.length)
                            setTextColor(androidx.core.content.ContextCompat.getColor(this@StudentSubjectDetailActivity, R.color.text_primary_white))
                        }
                        androidx.appcompat.app.AlertDialog.Builder(this)
                            .setTitle("Rename Category")
                            .setView(input)
                            .setPositiveButton("Save") { _, _ ->
                                val newName = input.text.toString().trim()
                                if (newName.isNotBlank() && newName != categoryName) {
                                    db.updateAssessmentCategory(profileId, categoryName, newName)
                                    activeCategoryFilter = newName
                                    populateDynamicCourseCategoryFilters(courseId)
                                    filterCourseAssessments(courseId, newName)
                                }
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                    1 -> {
                        androidx.appcompat.app.AlertDialog.Builder(this)
                            .setTitle("Delete Category")
                            .setMessage("Delete '$categoryName'? Assessments under this category will not be lost but category will be removed.")
                            .setPositiveButton("Delete") { _, _ ->
                                purgeSubjectCategoryCompletely(courseId, categoryName)
                                db.deleteAssessmentCategory(profileId, categoryName)
                                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                    this,
                                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                                    "🗑️"
                                )
                                activeCategoryFilter = "All"
                                populateDynamicCourseCategoryFilters(courseId)
                                filterCourseAssessments(courseId, "All")
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun filterCourseAssessments(courseId: Long, category: String) {
        activeCategoryFilter = category
        val allItems = dbHelper.getItemsForSubject(courseId, null)
        val filtered = if (category.equals("All", ignoreCase = true)) {
            allItems
        } else {
            allItems.filter { item ->
                item.examType.equals(category, ignoreCase = true) ||
                item.itemType.equals(category, ignoreCase = true)
            }
        }
        itemsAdapter.updateList(filtered)
        if (filtered.isEmpty()) {
            binding.rvSubjectItems.visibility = View.GONE
            binding.layoutEmptySubjectItems.visibility = View.VISIBLE
            binding.layoutEmptySubjectItems.setState(
                iconRes = R.drawable.ic_tasks,
                title = if (category.equals("All", ignoreCase = true)) com.duorhythm.app.util.MicroCopyPool.get(this, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_SUBJECT_ITEMS_TITLE) else "No items in $category",
                subtitle = com.duorhythm.app.util.MicroCopyPool.get(this, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_SUBJECT_ITEMS_SUBTITLE),
                actionText = "+ Add Entry"
            ) {
                showAddItemDialog()
            }
            binding.layoutEmptySubjectItems.setAccentColor(Color.parseColor("#38BDF8"))
        } else {
            binding.rvSubjectItems.visibility = View.VISIBLE
            binding.layoutEmptySubjectItems.visibility = View.GONE
        }
    }

    private fun showCreateCategoryModal(profileId: Long, courseId: Long) {
        val input = android.widget.EditText(this).apply {
            hint = "Category Name"
            setHintTextColor(androidx.core.content.ContextCompat.getColor(this@StudentSubjectDetailActivity, R.color.text_secondary_slate))
            setTextColor(androidx.core.content.ContextCompat.getColor(this@StudentSubjectDetailActivity, R.color.text_primary_white))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(50, 20, 50, 10)
            addView(input)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("New Assessment Category")
            .setView(container)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotBlank()) {
                    val db = DatabaseHelper.getInstance(this)
                    db.addAssessmentCategory(profileId, name)
                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                        this,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                        "🏷️"
                    )
                    activeCategoryFilter = name
                    populateDynamicCourseCategoryFilters(courseId)
                    filterCourseAssessments(courseId, name)
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
    }
}

typealias CourseDetailActivity = StudentSubjectDetailActivity
typealias CourseDetailsActivity = StudentSubjectDetailActivity
