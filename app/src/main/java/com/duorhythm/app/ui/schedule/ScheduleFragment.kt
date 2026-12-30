package com.duorhythm.app.ui.schedule

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AutoCompleteTextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import kotlinx.coroutines.launch
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.R
import com.duorhythm.app.data.model.ClassScheduleItem
import com.duorhythm.app.data.model.StudentSubject
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.pref.AppSettings
import com.duorhythm.app.data.repository.TimetableRepository
import com.duorhythm.app.databinding.DialogAddClassBinding
import com.duorhythm.app.databinding.FragmentScheduleBinding
import com.duorhythm.app.service.ReminderManager
import com.duorhythm.app.scheduler.AlarmSyncManager
import com.duorhythm.app.scheduler.ClassAlarmScheduler
import com.duorhythm.app.util.AnimationUtils
import com.duorhythm.app.util.CalendarUtils
import com.duorhythm.app.util.ScheduleExportHelper
import com.duorhythm.app.util.TimetableUtils
import com.duorhythm.app.widget.TimetableGlanceWidget

val DialogAddClassBinding.etClassSubject: AutoCompleteTextView get() = actvSubjectName
val DialogAddClassBinding.etTeacher: com.google.android.material.textfield.TextInputEditText get() = etClassTeacher

class ScheduleFragment : Fragment() {

    private val subjectDao get() = dbHelper

    private var _binding: FragmentScheduleBinding? = null
    private val binding get() = _binding!!

    private lateinit var dbHelper: DatabaseHelper
    private lateinit var timetableRepository: TimetableRepository
    private lateinit var classesAdapter: ClassesAdapter
    private val inFlightDeleteClassIds = mutableSetOf<Long>()
    private val scheduleViewModel by lazy {
        androidx.lifecycle.ViewModelProvider(this)[ScheduleViewModel::class.java]
    }
    private var selectedDay = TimetableUtils.calendarDayToDbDay(java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK))
    private var selectedDateString: String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentScheduleBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.duorhythm.app.util.ViewAnimationExtensions.applySpringToAllButtons(view)
        try {
            dbHelper = DatabaseHelper.getInstance(requireContext())
            timetableRepository = TimetableRepository(requireContext())
            setupRecyclerViews()
            setupListeners()
            setupSpeedDial()
            setupCalendarDateStrip()
            observeScheduleState()

            ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
                // mainViewPager is already bounded above bottomNavContainer; keep clean FAB clearance only
                val density = resources.displayMetrics.density
                val basePaddingBottom = (92 * density).toInt()
                binding.rvClasses.setPadding(
                    binding.rvClasses.paddingLeft,
                    binding.rvClasses.paddingTop,
                    binding.rvClasses.paddingRight,
                    basePaddingBottom
                )
                insets
            }
        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            try {
                setupCalendarDateStrip()
                scheduleViewModel.selectDay(selectedDay)
                context?.let { ctx ->
                    AlarmSyncManager.resyncAll(ctx)
                }
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            try {
                setupCalendarDateStrip()
                renderScheduleClasses(scheduleViewModel.classesFlow.value)
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }

    private fun observeScheduleState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                scheduleViewModel.classesFlow.collect { classes ->
                    renderScheduleClasses(classes)
                }
            }
        }
    }

    private fun setupRecyclerViews() {
        classesAdapter = ClassesAdapter(
            emptyList(),
            selectedDay,
            onDeleteClick = { item ->
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Delete Class")
                    .setMessage("Remove '${item.subjectName}' from timetable?")
                    .setPositiveButton("Delete") { _, _ ->
                        if (!inFlightDeleteClassIds.add(item.id)) return@setPositiveButton
                        try {
                            val ctx = context ?: return@setPositiveButton
                            timetableRepository.deleteClass(item.id)
                            classesAdapter.removeByIdAnimated(item.id)
                            val count = classesAdapter.itemCount
                            if (_binding != null && isAdded) {
                                val dayName = TimetableUtils.getDayFullName(selectedDay)
                                binding.tvDaySummary.text = "$dayName • $count ${if (count == 1) "Class" else "Classes"}"
                                if (count == 0) {
                                    binding.rvClasses.visibility = View.GONE
                                    binding.emptyScheduleView.visibility = View.VISIBLE
                                }
                            }
                            TimetableGlanceWidget.pushUpdate(ctx.applicationContext)
                            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                activity,
                                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED
                            )
                            com.duorhythm.app.ui.custom.DuoAlertBanner.show(ctx, "Class deleted")
                        } finally {
                            inFlightDeleteClassIds.remove(item.id)
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            },
            onItemClick = { item ->
                showEditClassDialog(item)
            }
        )
        binding.rvClasses.layoutManager = LinearLayoutManager(requireContext())
        binding.rvClasses.adapter = classesAdapter
        binding.rvClasses.itemAnimator = com.duorhythm.app.util.SmoothGapCollapseAnimator()
        AnimationUtils.applySlideUpLayoutAnimation(binding.rvClasses)

        val itemTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val fromPos = viewHolder.bindingAdapterPosition
                val toPos = target.bindingAdapterPosition
                (binding.rvClasses.adapter as? ScheduleAdapter)?.onItemMove(fromPos, toPos)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
        })
        itemTouchHelper.attachToRecyclerView(binding.rvClasses)
    }

    private fun getSelectedDayName(): String = TimetableUtils.getDayFullName(selectedDay)

    private fun setupListeners() {
        binding.btnExportSchedule.setOnClickListener {
            ExportScheduleBottomSheet().show(childFragmentManager, "EXPORT_SCHEDULE_SHEET")
        }

        binding.btnAddClass.setOnClickListener {
            showAddClassDialog()
        }

        binding.btnToggleSkipDay.setOnClickListener {
            showPauseClassesSheet()
        }

        binding.btnToggleExamWeekPause.setOnClickListener {
            val ctx = context ?: return@setOnClickListener
            val pid = dbHelper.getActiveProfileId()
            val isPaused = com.duorhythm.app.automation.SmartAutomationManager.isExamWeekPauseEnabled(ctx, pid)
            if (isPaused) {
                com.duorhythm.app.automation.SmartAutomationManager.setMultiDayBreak(ctx, pid, false)
                AlarmSyncManager.resyncAll(ctx)
                com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(ctx)
                refreshSkipDayPill()
                updateExamOverrideBanner(scheduleViewModel.classesFlow.value)
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    activity,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_COMPLETED,
                    "🔔"
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(ctx, "Class pause turned off — routine resumed")
            } else {
                com.duorhythm.app.automation.SmartAutomationManager.setMultiDayBreak(
                    context = ctx,
                    profileId = pid,
                    enabled = true,
                    startDate = selectedDateString,
                    endDate = "",
                    reason = com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_EXAM_PREP
                )
                AlarmSyncManager.resyncAll(ctx)
                com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(ctx)
                refreshSkipDayPill()
                updateExamOverrideBanner(scheduleViewModel.classesFlow.value)
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    activity,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.WARNING,
                    "⏸️"
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(ctx, "Exam Week class pause enabled")
            }
        }

        AnimationUtils.attachTactileFeedback(
            binding.btnAddClass,
            binding.btnExportSchedule
        )
    }

    private fun setupCalendarDateStrip() {
        if (_binding == null) return
        try {
            val startOfWeek = CalendarUtils.getFirstDayOfWeekConstant(requireContext())
            val weekDays = TimetableUtils.getWeekDays(startOfWeek)
            binding.layoutDaysStrip.removeAllViews()

            val density = resources.displayMetrics.density
            val padH = (14 * density).toInt()
            val padV = (8 * density).toInt()
            val marginH = (4 * density).toInt()

            for (dayInfo in weekDays) {
                val isSelected = dayInfo.dbDay == selectedDay
                if (isSelected) {
                    selectedDateString = dayInfo.dateString
                }
                val dayView = android.widget.TextView(requireContext()).apply {
                    text = "${dayInfo.shortName} ${dayInfo.dayOfMonth}"
                    textSize = 12f
                    gravity = android.view.Gravity.CENTER
                    setPadding(padH, padV, padH, padV)
                    val lp = android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        (36 * density).toInt()
                    ).apply {
                        setMargins(marginH, 0, marginH, 0)
                    }
                    layoutParams = lp

                    val onPrimary = androidx.core.content.ContextCompat.getColor(context, R.color.on_primary)
                    val inactiveTab = androidx.core.content.ContextCompat.getColor(context, R.color.text_secondary_slate)
                    if (isSelected) {
                        setBackgroundResource(R.drawable.bg_pill_blue)
                        setTextColor(onPrimary)
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    } else {
                        setBackgroundResource(R.drawable.bg_pill_dark)
                        setTextColor(inactiveTab)
                        typeface = android.graphics.Typeface.DEFAULT
                    }

                    setOnClickListener {
                        if (selectedDay != dayInfo.dbDay) {
                            selectedDay = dayInfo.dbDay
                            selectedDateString = dayInfo.dateString
                            setupCalendarDateStrip()
                            scheduleViewModel.selectDay(selectedDay)
                        }
                    }
                }
                binding.layoutDaysStrip.addView(dayView)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun loadData() {
        scheduleViewModel.selectDay(selectedDay)
    }

    private fun renderScheduleClasses(classes: List<ClassScheduleItem>) {
        if (_binding == null || !isAdded || !::classesAdapter.isInitialized) return
        classesAdapter.updateList(classes, selectedDay)

        val dayName = TimetableUtils.getDayFullName(selectedDay)
        val count = classes.size
        binding.tvDaySummary.text = "$dayName • $count ${if (count == 1) "Class" else "Classes"}"
        refreshSkipDayPill()

        if (classes.isEmpty()) {
            binding.rvClasses.visibility = View.GONE
            binding.emptyScheduleView.visibility = View.VISIBLE
            binding.emptyScheduleView.setState(
                iconRes = R.drawable.ic_schedule,
                title = com.duorhythm.app.util.MicroCopyPool.get(requireContext(), com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_SCHEDULE_TITLE),
                subtitle = com.duorhythm.app.util.MicroCopyPool.get(requireContext(), com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_SCHEDULE_SUBTITLE),
                actionText = null,
                onAction = null
            )
            binding.emptyScheduleView.setAccentColor(android.graphics.Color.parseColor("#38BDF8"))
        } else {
            binding.rvClasses.visibility = View.VISIBLE
            binding.emptyScheduleView.visibility = View.GONE
        }

        updateExamOverrideBanner(classes)
    }

    private fun refreshSkipDayPill() {
        if (_binding == null || !isAdded || !::dbHelper.isInitialized) return
        val ctx = context ?: return
        val pid = dbHelper.getActiveProfileId()
        val isSkipped = com.duorhythm.app.automation.SmartAutomationManager.isDateSkipped(ctx, pid, selectedDateString)
        val breakCfg = com.duorhythm.app.automation.SmartAutomationManager.isBreakActiveForDate(ctx, pid, selectedDateString)
        when {
            isSkipped -> {
                binding.btnToggleSkipDay.text = "Classes Muted • Undo"
                binding.btnToggleSkipDay.setTextColor(android.graphics.Color.parseColor("#FB7185"))
                binding.btnToggleSkipDay.strokeColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#F43F5E"))
            }
            breakCfg.isActive -> {
                val label = com.duorhythm.app.automation.SmartAutomationManager.formatCompactBreakPillLabel(
                    breakCfg.reason,
                    breakCfg.customLabel
                )
                binding.btnToggleSkipDay.maxLines = 1
                binding.btnToggleSkipDay.ellipsize = android.text.TextUtils.TruncateAt.END
                binding.btnToggleSkipDay.text = label
                binding.btnToggleSkipDay.setTextColor(android.graphics.Color.parseColor("#FBBF24"))
                binding.btnToggleSkipDay.strokeColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#F59E0B"))
            }
            else -> {
                binding.btnToggleSkipDay.text = "Skip Day"
                binding.btnToggleSkipDay.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.text_secondary_slate))
                binding.btnToggleSkipDay.strokeColor = android.content.res.ColorStateList.valueOf(
                    androidx.core.content.ContextCompat.getColor(requireContext(), R.color.border_glass_stroke)
                )
            }
        }
    }

    private fun hasPendingExamsInRange(profileId: Long, startDateStr: String, endDateStr: String): Boolean {
        return try {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            val startDate = sdf.parse(startDateStr) ?: return false
            val endDate = sdf.parse(endDateStr) ?: return false
            val cal = java.util.Calendar.getInstance().apply { time = startDate }
            var steps = 0
            while (!cal.time.after(endDate) && steps < 35) {
                val d = sdf.format(cal.time)
                if (dbHelper.getPendingExamsForDate(d, profileId).isNotEmpty()) {
                    return true
                }
                cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                steps++
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun showPauseClassesSheet() {
        val ctx = context ?: return
        val pid = dbHelper.getActiveProfileId()
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val anchorDateStr = selectedDateString.ifBlank { sdf.format(java.util.Date()) }
        val anchorCal = java.util.Calendar.getInstance().apply {
            time = try { sdf.parse(anchorDateStr) ?: java.util.Date() } catch (_: Exception) { java.util.Date() }
        }
        val fiveDayCal = (anchorCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, 5) }
        val fiveDayEndStr = sdf.format(fiveDayCal.time)
        var customEndDateStr = sdf.format((anchorCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, 2) }.time)

        val isSkippedToday = com.duorhythm.app.automation.SmartAutomationManager.isDateSkipped(ctx, pid, anchorDateStr)
        val breakCfg = com.duorhythm.app.automation.SmartAutomationManager.isBreakActiveForDate(ctx, pid, anchorDateStr)

        val sheetDialog = com.google.android.material.bottomsheet.BottomSheetDialog(ctx)
        val sheetView = LayoutInflater.from(ctx).inflate(R.layout.dialog_pause_classes, null)
        sheetDialog.setContentView(sheetView)
        sheetDialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        sheetDialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        sheetDialog.behavior.skipCollapsed = true

        val tvTitle = sheetView.findViewById<android.widget.TextView>(R.id.tvPauseSheetTitle)
        val tvSubtitle = sheetView.findViewById<android.widget.TextView>(R.id.tvPauseSheetSubtitle)
        val layoutActive = sheetView.findViewById<View>(R.id.layoutActivePauseActions)
        val layoutPicker = sheetView.findViewById<View>(R.id.layoutPausePickerOptions)
        val btnResumeNow = sheetView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnResumeClassesNow)
        val btnEditDates = sheetView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnEditPauseDates)

        val cgDuration = sheetView.findViewById<com.google.android.material.chip.ChipGroup>(R.id.cgPauseDuration)
        val chipSingle = sheetView.findViewById<com.google.android.material.chip.Chip>(R.id.chipDurationSingleDay)
        val chipFiveDays = sheetView.findViewById<com.google.android.material.chip.Chip>(R.id.chipDurationFiveDays)
        val chipCustom = sheetView.findViewById<com.google.android.material.chip.Chip>(R.id.chipDurationCustomEnd)
        val layoutReason = sheetView.findViewById<View>(R.id.layoutPauseReasonContainer)
        val cgReason = sheetView.findViewById<com.google.android.material.chip.ChipGroup>(R.id.cgPauseReason)
        val chipVacation = sheetView.findViewById<com.google.android.material.chip.Chip>(R.id.chipReasonVacation)
        val chipExamPrep = sheetView.findViewById<com.google.android.material.chip.Chip>(R.id.chipReasonExamPrep)
        val chipPersonal = sheetView.findViewById<com.google.android.material.chip.Chip>(R.id.chipReasonPersonalLeave)
        val chipCustomReason = sheetView.findViewById<com.google.android.material.chip.Chip>(R.id.chipReasonCustom)
        val tilCustomReason = sheetView.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.tilCustomBreakReason)
        val etCustomReason = sheetView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etCustomBreakReason)
        val btnConfirm = sheetView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnConfirmPauseClasses)

        val dynamicCustomChips = mutableMapOf<Int, String>()
        var isSubmitting = false

        fun populateSavedCustomChips(selectedCustomLabel: String? = null) {
            // Remove any previously added dynamic preset chips while preserving the 3 defaults + "+ Custom"
            dynamicCustomChips.keys.toList().forEach { id ->
                cgReason.findViewById<View>(id)?.let { cgReason.removeView(it) }
            }
            dynamicCustomChips.clear()

            val presets = com.duorhythm.app.automation.SmartAutomationManager.getSavedCustomBreakReasons(ctx, pid)
            val insertBeforeIndex = cgReason.indexOfChild(chipCustomReason).coerceAtLeast(0)
            var matchedPresetId: Int? = null

            presets.forEachIndexed { idx, preset ->
                val chipId = View.generateViewId()
                val chip = com.google.android.material.chip.Chip(ctx).apply {
                    id = chipId
                    text = preset
                    isCheckable = true
                    isCloseIconVisible = true
                    setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_primary_white))
                    chipBackgroundColor = android.content.res.ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(ctx, R.color.surface_card_elevated)
                    )
                    chipCornerRadius = 12f * resources.displayMetrics.density
                    chipStrokeColor = android.content.res.ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(ctx, R.color.border_glass_stroke)
                    )
                    chipStrokeWidth = 1f * resources.displayMetrics.density
                    closeIconTint = android.content.res.ColorStateList.valueOf(
                        androidx.core.content.ContextCompat.getColor(ctx, R.color.text_secondary_slate)
                    )
                    setOnCloseIconClickListener {
                        com.duorhythm.app.automation.SmartAutomationManager.deleteSavedCustomBreakReason(ctx, pid, preset)
                        com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                            activity,
                            com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                            "🗑️",
                            targetWindow = sheetDialog.window
                        )
                        val wasChecked = isChecked
                        cgReason.removeView(this)
                        dynamicCustomChips.remove(chipId)
                        if (wasChecked) {
                            chipVacation.isChecked = true
                        }
                    }
                }
                dynamicCustomChips[chipId] = preset
                cgReason.addView(chip, insertBeforeIndex + idx)
                if (selectedCustomLabel != null && preset.equals(selectedCustomLabel, ignoreCase = true)) {
                    matchedPresetId = chipId
                }
            }

            if (matchedPresetId != null) {
                cgReason.check(matchedPresetId!!)
                tilCustomReason.visibility = View.GONE
            } else if (!selectedCustomLabel.isNullOrBlank()) {
                cgReason.check(R.id.chipReasonCustom)
                tilCustomReason.visibility = View.VISIBLE
                etCustomReason.setText(selectedCustomLabel)
            }
        }

        etCustomReason.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                tilCustomReason.error = null
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        chipSingle.text = "Only This Day ($anchorDateStr)"
        chipFiveDays.text = "Next 5 Days (through $fiveDayEndStr)"
        chipCustom.text = "Custom End Date..."

        fun syncReasonDefaultForRange(endDateStr: String) {
            if (hasPendingExamsInRange(pid, anchorDateStr, endDateStr)) {
                chipExamPrep.isChecked = true
            } else {
                chipVacation.isChecked = true
            }
        }

        if (isSkippedToday || breakCfg.isActive) {
            val activeLabel = com.duorhythm.app.automation.SmartAutomationManager.getBreakDisplayLabel(
                breakCfg.reason,
                breakCfg.customLabel
            )
            tvTitle.text = "Classes Paused"
            tvSubtitle.text = when {
                isSkippedToday -> "Single-day mute active for $anchorDateStr"
                breakCfg.endDate.isNotBlank() -> "$activeLabel active through ${breakCfg.endDate}"
                else -> "$activeLabel active until turned off"
            }
            layoutActive.visibility = View.VISIBLE
            layoutPicker.visibility = View.GONE
        } else {
            layoutActive.visibility = View.GONE
            layoutPicker.visibility = View.VISIBLE
            populateSavedCustomChips(null)
        }

        btnResumeNow.setOnClickListener {
            if (isSubmitting) return@setOnClickListener
            isSubmitting = true
            com.duorhythm.app.automation.SmartAutomationManager.setDateSkipped(ctx, pid, anchorDateStr, false)
            if (breakCfg.isActive) {
                com.duorhythm.app.automation.SmartAutomationManager.setMultiDayBreak(ctx, pid, false)
            }
            AlarmSyncManager.resyncAll(ctx)
            com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(ctx)
            refreshSkipDayPill()
            updateExamOverrideBanner(scheduleViewModel.classesFlow.value)
            sheetDialog.dismiss()
            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                activity,
                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_COMPLETED,
                "🔔"
            )
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(ctx, "Class alerts restored for $anchorDateStr")
        }

        btnEditDates.setOnClickListener {
            tvTitle.text = "Pause Classes"
            tvSubtitle.text = "Keep your weekly routine intact while muting class alerts & widgets"
            layoutActive.visibility = View.GONE
            layoutPicker.visibility = View.VISIBLE
            chipFiveDays.isChecked = true
            layoutReason.visibility = View.VISIBLE
            if (breakCfg.isActive) {
                when (breakCfg.reason) {
                    com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_CUSTOM -> {
                        populateSavedCustomChips(breakCfg.customLabel)
                    }
                    com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_EXAM_PREP -> {
                        populateSavedCustomChips(null)
                        chipExamPrep.isChecked = true
                        tilCustomReason.visibility = View.GONE
                    }
                    com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_PERSONAL_LEAVE -> {
                        populateSavedCustomChips(null)
                        chipPersonal.isChecked = true
                        tilCustomReason.visibility = View.GONE
                    }
                    else -> {
                        populateSavedCustomChips(null)
                        chipVacation.isChecked = true
                        tilCustomReason.visibility = View.GONE
                    }
                }
            } else {
                populateSavedCustomChips(null)
            }
        }

        var userPickedReasonManually = breakCfg.isActive
        cgReason.setOnCheckedStateChangeListener { _, checkedIds ->
            userPickedReasonManually = true
            val selectedId = checkedIds.firstOrNull()
            tilCustomReason.error = null
            tilCustomReason.visibility = if (selectedId == R.id.chipReasonCustom) View.VISIBLE else View.GONE
            if (selectedId == R.id.chipReasonCustom) {
                etCustomReason.requestFocus()
            }
        }

        cgDuration.setOnCheckedStateChangeListener { _, checkedIds ->
            val selectedId = checkedIds.firstOrNull() ?: R.id.chipDurationSingleDay
            when (selectedId) {
                R.id.chipDurationSingleDay -> {
                    layoutReason.visibility = View.GONE
                }
                R.id.chipDurationFiveDays -> {
                    layoutReason.visibility = View.VISIBLE
                    if (!userPickedReasonManually) syncReasonDefaultForRange(fiveDayEndStr)
                }
                R.id.chipDurationCustomEnd -> {
                    layoutReason.visibility = View.VISIBLE
                    val defaultCustomCal = (anchorCal.clone() as java.util.Calendar).apply {
                        add(java.util.Calendar.DAY_OF_YEAR, 2)
                    }
                    val dpd = android.app.DatePickerDialog(
                        ctx,
                        { _, year, month, dayOfMonth ->
                            val picked = java.util.Calendar.getInstance().apply { set(year, month, dayOfMonth) }
                            customEndDateStr = sdf.format(picked.time)
                            chipCustom.text = "Custom End Date ($customEndDateStr)"
                            if (!userPickedReasonManually) syncReasonDefaultForRange(customEndDateStr)
                        },
                        defaultCustomCal.get(java.util.Calendar.YEAR),
                        defaultCustomCal.get(java.util.Calendar.MONTH),
                        defaultCustomCal.get(java.util.Calendar.DAY_OF_MONTH)
                    )
                    dpd.datePicker.minDate = anchorCal.timeInMillis
                    dpd.setTitle("Pause Classes Through")
                    dpd.show()
                }
            }
        }

        btnConfirm.setOnClickListener {
            if (isSubmitting) return@setOnClickListener
            val selectedDuration = cgDuration.checkedChipId
            if (selectedDuration == R.id.chipDurationSingleDay) {
                isSubmitting = true
                com.duorhythm.app.automation.SmartAutomationManager.setDateSkipped(ctx, pid, anchorDateStr, true)
                AlarmSyncManager.resyncAll(ctx)
                com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(ctx)
                refreshSkipDayPill()
                updateExamOverrideBanner(scheduleViewModel.classesFlow.value)
                sheetDialog.dismiss()
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    activity,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.WARNING
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.warning(ctx, "Classes muted for $anchorDateStr (routine kept)")
            } else {
                val chosenEnd = if (selectedDuration == R.id.chipDurationFiveDays) fiveDayEndStr else customEndDateStr
                val checkedReasonId = cgReason.checkedChipId
                val presetLabel = dynamicCustomChips[checkedReasonId]
                val (chosenReason, chosenCustomLabel) = when {
                    presetLabel != null ->
                        com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_CUSTOM to presetLabel
                    checkedReasonId == R.id.chipReasonCustom -> {
                        val typed = etCustomReason.text?.toString()?.trim().orEmpty()
                        if (typed.isEmpty()) {
                            tilCustomReason.error = "Enter a short break label"
                            etCustomReason.requestFocus()
                            return@setOnClickListener
                        }
                        com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_CUSTOM to typed
                    }
                    checkedReasonId == R.id.chipReasonExamPrep ->
                        com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_EXAM_PREP to null
                    checkedReasonId == R.id.chipReasonPersonalLeave ->
                        com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_PERSONAL_LEAVE to null
                    else ->
                        com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_VACATION to null
                }
                val saved = com.duorhythm.app.automation.SmartAutomationManager.setMultiDayBreak(
                    context = ctx,
                    profileId = pid,
                    enabled = true,
                    startDate = anchorDateStr,
                    endDate = chosenEnd,
                    reason = chosenReason,
                    customLabel = chosenCustomLabel
                )
                if (!saved) {
                    tilCustomReason.error = "Enter a short break label"
                    return@setOnClickListener
                }
                isSubmitting = true
                AlarmSyncManager.resyncAll(ctx)
                com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(ctx)
                refreshSkipDayPill()
                updateExamOverrideBanner(scheduleViewModel.classesFlow.value)
                sheetDialog.dismiss()
                val reasonLabel = com.duorhythm.app.automation.SmartAutomationManager.getBreakDisplayLabel(
                    chosenReason,
                    chosenCustomLabel
                )
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    activity,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.WARNING
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.warning(ctx, "$reasonLabel active through $chosenEnd")
            }
        }

        sheetDialog.show()
    }

    private fun updateExamOverrideBanner(classes: List<ClassScheduleItem>) {
        if (_binding == null || !isAdded || !::dbHelper.isInitialized) return
        val ctx = context ?: return
        val dateStr = selectedDateString
        val dayForResolve = selectedDay
        viewLifecycleOwner.lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val profileId = dbHelper.getActiveProfileId()
            val resolved = com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(
                context = ctx,
                profileId = profileId,
                dateStr = dateStr,
                isoDayOfWeek = dayForResolve,
                rawClassesOverride = classes
            )
            val suppressedIds = resolved.suppressedClasses.map { it.id }.toSet()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (_binding == null || !isAdded) return@withContext
                if (::classesAdapter.isInitialized) {
                    classesAdapter.updateList(classes, dayForResolve, suppressedIds)
                }
                when (resolved.overrideState) {
                    com.duorhythm.app.automation.DayOverrideState.HOLIDAY -> {
                        binding.cardExamOverrideBanner.visibility = View.VISIBLE
                        binding.cardExamOverrideBanner.strokeColor = android.graphics.Color.parseColor("#F59E0B")
                        binding.tvExamOverrideBannerTitle.setTextColor(android.graphics.Color.parseColor("#FBBF24"))
                        binding.tvExamOverrideBannerTitle.text = resolved.bannerTitle
                        binding.tvExamOverrideBannerSubtitle.text = resolved.bannerSubtitle
                        binding.btnToggleExamWeekPause.visibility = View.GONE
                    }
                    com.duorhythm.app.automation.DayOverrideState.SKIP_DAY -> {
                        binding.cardExamOverrideBanner.visibility = View.VISIBLE
                        binding.cardExamOverrideBanner.strokeColor = android.graphics.Color.parseColor("#F43F5E")
                        binding.tvExamOverrideBannerTitle.setTextColor(android.graphics.Color.parseColor("#FB7185"))
                        binding.tvExamOverrideBannerTitle.text = resolved.bannerTitle
                        binding.tvExamOverrideBannerSubtitle.text = "Study Leave / Day Off • Today's class alerts muted"
                        binding.btnToggleExamWeekPause.visibility = View.GONE
                    }
                    com.duorhythm.app.automation.DayOverrideState.MULTI_DAY_BREAK -> {
                        binding.cardExamOverrideBanner.visibility = View.VISIBLE
                        binding.cardExamOverrideBanner.strokeColor = android.graphics.Color.parseColor("#F59E0B")
                        binding.tvExamOverrideBannerTitle.setTextColor(android.graphics.Color.parseColor("#FBBF24"))
                        binding.tvExamOverrideBannerTitle.text = resolved.bannerTitle
                        binding.tvExamOverrideBannerSubtitle.text = resolved.bannerSubtitle
                        binding.btnToggleExamWeekPause.visibility = View.VISIBLE
                        binding.btnToggleExamWeekPause.text = "Resume"
                    }
                    com.duorhythm.app.automation.DayOverrideState.TIER3_EXAM_WEEK -> {
                        binding.cardExamOverrideBanner.visibility = View.VISIBLE
                        binding.cardExamOverrideBanner.strokeColor = android.graphics.Color.parseColor("#F59E0B")
                        binding.tvExamOverrideBannerTitle.setTextColor(android.graphics.Color.parseColor("#FBBF24"))
                        binding.tvExamOverrideBannerTitle.text = resolved.bannerTitle
                        binding.tvExamOverrideBannerSubtitle.text = resolved.bannerSubtitle
                        binding.btnToggleExamWeekPause.visibility = View.VISIBLE
                        binding.btnToggleExamWeekPause.text = "Resume"
                    }
                    com.duorhythm.app.automation.DayOverrideState.TIER2_MAJOR_EXAM -> {
                        val leadExam = resolved.pendingExams.firstOrNull()
                        val examLabel = leadExam?.let { "${it.type}: ${it.title.ifBlank { it.subjectName }}" } ?: "Major Exam"
                        binding.cardExamOverrideBanner.visibility = View.VISIBLE
                        binding.cardExamOverrideBanner.strokeColor = android.graphics.Color.parseColor("#F43F5E")
                        binding.tvExamOverrideBannerTitle.setTextColor(android.graphics.Color.parseColor("#FB7185"))
                        binding.tvExamOverrideBannerTitle.text = "Major Exam Day • Class Alarms Paused"
                        binding.tvExamOverrideBannerSubtitle.text = "$examLabel — regular class alerts & DND skipped"
                        binding.btnToggleExamWeekPause.visibility = View.VISIBLE
                        binding.btnToggleExamWeekPause.text = "Exam Week"
                    }
                    com.duorhythm.app.automation.DayOverrideState.TIER1_SLOT_OR_COURSE -> {
                        val pausedCount = suppressedIds.size
                        binding.cardExamOverrideBanner.visibility = View.VISIBLE
                        binding.cardExamOverrideBanner.strokeColor = android.graphics.Color.parseColor("#38BDF8")
                        binding.tvExamOverrideBannerTitle.setTextColor(android.graphics.Color.parseColor("#38BDF8"))
                        binding.tvExamOverrideBannerTitle.text = resolved.bannerTitle
                        binding.tvExamOverrideBannerSubtitle.text = if (pausedCount > 0) {
                            "$pausedCount matching class ${if (pausedCount == 1) "alarm" else "alarms"} paused; other classes remain active"
                        } else {
                            "Regular class alarms stay active; exam alert handles assessment time"
                        }
                        binding.btnToggleExamWeekPause.visibility = View.GONE
                    }
                    com.duorhythm.app.automation.DayOverrideState.NONE -> {
                        binding.cardExamOverrideBanner.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun showTimePicker(editText: android.widget.EditText) {
        val currentText = editText.text?.toString()?.trim().orEmpty()
        var initialHour = 9
        var initialMinute = 0
        val parsed = ReminderManager.parseTimeString(currentText)
        if (parsed != null) {
            initialHour = parsed.first
            initialMinute = parsed.second
        } else {
            val cal = java.util.Calendar.getInstance()
            initialHour = cal.get(java.util.Calendar.HOUR_OF_DAY)
            initialMinute = cal.get(java.util.Calendar.MINUTE)
        }

        val picker = com.google.android.material.timepicker.MaterialTimePicker.Builder()
            .setTimeFormat(com.google.android.material.timepicker.TimeFormat.CLOCK_12H)
            .setHour(initialHour)
            .setMinute(initialMinute)
            .setTitleText("Select Time")
            .build()

        picker.addOnPositiveButtonClickListener {
            val hourOfDay = picker.hour
            val minute = picker.minute
            val amPm = if (hourOfDay >= 12) "PM" else "AM"
            val hour12 = when {
                hourOfDay == 0 -> 12
                hourOfDay > 12 -> hourOfDay - 12
                else -> hourOfDay
            }
            editText.setText(String.format(java.util.Locale.US, "%02d:%02d %s", hour12, minute, amPm))
        }

        try {
            picker.show(parentFragmentManager, "ClassTimePicker")
        } catch (e: Exception) {
            try {
                picker.show(childFragmentManager, "ClassTimePicker")
            } catch (e2: Exception) {
                android.util.Log.e("ScheduleFragment", "Error showing MaterialTimePicker", e2)
            }
        }
    }

    private fun showAddClassDialog() {
        EditClassDialog(
            context = requireContext(),
            fragmentManager = parentFragmentManager,
            classItem = null,
            defaultDayOfWeek = selectedDay
        ) { scheduledItem ->
            val activeProfileId = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(requireContext())
            val allSubjects = dbHelper.getAllStudentSubjects(activeProfileId)
            if (allSubjects.none { it.name.equals(scheduledItem.subjectName, ignoreCase = true) }) {
                val newSub = StudentSubject(
                    profileId = activeProfileId,
                    name = scheduledItem.subjectName,
                    code = "",
                    colorHex = "#2563EB",
                    notes = "",
                    credits = 3,
                    instructorName = scheduledItem.teacher
                )
                dbHelper.insertStudentSubject(newSub, autoTrackAttendance = false)
            }

            val classWithProfile = scheduledItem.copy(profileId = activeProfileId)
            timetableRepository.insertClass(classWithProfile)
            TimetableGlanceWidget.pushUpdate(requireContext())
            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                activity,
                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                "📅"
            )
            com.duorhythm.app.ui.custom.DuoAlertBanner.success(
                requireContext(),
                com.duorhythm.app.util.MicroCopyPool.get(requireContext(), com.duorhythm.app.util.MicroCopyPool.Slot.CLASS_ADDED)
            )
        }.show()
    }

    private fun showAddSubjectDialog() {
        val activity = requireActivity()
        val dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_add_subject, null)
        val etName = dialogView.findViewById<android.widget.EditText>(R.id.etSubjectName)
        val etCode = dialogView.findViewById<android.widget.EditText>(R.id.etSubjectCode)
        val etCredits = dialogView.findViewById<android.widget.EditText>(R.id.etCredits)
        val etInstructor = dialogView.findViewById<android.widget.EditText>(R.id.etInstructor)
        val btnSave = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnSaveSubject)

        dialogView.findViewById<android.view.View>(R.id.btnToggleSubjectMoreOptions)?.let { toggle ->
            com.duorhythm.app.util.AnimationUtils.setupMoreOptionsAccordion(
                toggleRow = toggle,
                chevronView = dialogView.findViewById(R.id.ivSubjectMoreOptionsChevron),
                contentContainer = dialogView.findViewById(R.id.layoutSubjectMoreOptions),
                transitionRoot = dialogView as? android.view.ViewGroup,
                initiallyExpanded = false
            )
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(dialogView)
            .create()

        btnSave?.setOnClickListener {
            val name = etName?.text?.toString()?.trim().orEmpty()
            if (name.isEmpty() || name.all { it.isDigit() }) {
                val msg = if (name.isEmpty()) "Subject name is required" else "Subject name cannot be purely numeric"
                etName?.error = msg
                activity?.let { act -> com.duorhythm.app.ui.custom.DuoAlertBanner.show(act, msg) }
                return@setOnClickListener
            }
            val code = etCode?.text?.toString()?.trim().orEmpty()
            if (code.isNotEmpty() && !code.all { it.isDigit() }) {
                val msg = "Subject code must contain digits only"
                etCode?.error = msg
                activity?.let { act -> com.duorhythm.app.ui.custom.DuoAlertBanner.show(act, msg) }
                return@setOnClickListener
            }
            val credits = etCredits?.text?.toString()?.trim()?.toIntOrNull() ?: 3
            val instructor = etInstructor?.text?.toString()?.trim().orEmpty()

            val activeProfileId = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(activity)
            val subject = StudentSubject(
                profileId = activeProfileId,
                name = name,
                code = code,
                colorHex = "#2563EB",
                notes = "",
                credits = credits,
                instructorName = instructor
            )
            val autoTrack = AppSettings.isAutoTrackAttendanceEnabled(activity)
            dbHelper.insertStudentSubject(subject, autoTrackAttendance = autoTrack)
            dialog.dismiss()
            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                activity,
                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_CREATED,
                "📚"
            )
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(activity, "Subject created!")
        }

        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            setDimAmount(0.65f)
        }
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
    }

    private fun showEditClassDialog(classItem: ClassScheduleItem) {
        EditClassDialog(
            context = requireContext(),
            fragmentManager = parentFragmentManager,
            classItem = classItem,
            defaultDayOfWeek = selectedDay
        ) { updated ->
            timetableRepository.updateClass(updated)
            TimetableGlanceWidget.pushUpdate(requireContext())
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(requireContext(), "Class schedule updated")
        }.show()
    }

    private fun setupSpeedDial() {
        try {
            binding.btnAddClass.visibility = View.GONE
            binding.speedDialSchedule.setItems(listOf(
                com.duorhythm.app.ui.views.SpeedDialFabView.SpeedDialItem("Add Class", com.duorhythm.app.R.drawable.ic_calendar, "#38BDF8") {
                    binding.btnAddClass.performClick()
                },
                com.duorhythm.app.ui.views.SpeedDialFabView.SpeedDialItem("Class Types", com.duorhythm.app.R.drawable.ic_category, "#38BDF8") {
                    try {
                        val pid = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(requireContext())
                        com.duorhythm.app.ui.schedule.ManageClassTypesDialog(requireContext(), pid) {
                            loadData()
                        }.show()
                    } catch (_: Exception) {}
                }
            ))
        } catch (_: Exception) {}
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

typealias TimetableFragment = ScheduleFragment
