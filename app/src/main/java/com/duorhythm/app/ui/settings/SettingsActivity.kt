package com.duorhythm.app.ui.settings

import android.app.Activity
import android.app.AlertDialog
import android.app.RecoverableSecurityException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duorhythm.app.util.BackupSnapshotHelper
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.duorhythm.app.R
import com.duorhythm.app.automation.SmartAutomationManager
import com.duorhythm.app.data.repository.BackupService
import com.duorhythm.app.data.repository.DataBackupHelper
import com.duorhythm.app.ui.history.ExportHistoryBottomSheet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.pref.AppPreferences
import com.duorhythm.app.data.local.pref.AppSettings
import com.duorhythm.app.databinding.ActivitySettingsBinding
import com.duorhythm.app.scheduler.AlarmSyncManager
import com.duorhythm.app.scheduler.BriefingAlarmScheduler
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import android.widget.CheckBox
import java.util.Calendar
import com.duorhythm.app.security.DuoRhythmSecurityManager
import com.duorhythm.app.util.NotificationHelper
import com.duorhythm.app.worker.LocalBackupWorker
import com.duorhythm.app.worker.AutoBackupWorker
import com.duorhythm.app.service.ReminderManager
import com.duorhythm.app.ui.common.PermissionRationaleDialogs
import com.duorhythm.app.ui.tools.SystemInfoBottomSheetDialog
import com.duorhythm.app.util.AnimationUtils
import com.duorhythm.app.util.KeyboardUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SettingSearchItem(
    val title: String,
    val subtitle: String,
    val targetView: View,
    val parentCard: View,
    val parentContentLayout: View,
    val parentChevron: ImageView
)

val ActivitySettingsBinding.cardPreferencesGeneralHeader: View get() = headerPreferencesGeneral
val ActivitySettingsBinding.layoutPreferencesGeneralContent: View get() = bodyPreferencesGeneral
val ActivitySettingsBinding.ivChevronGeneral: ImageView get() = ivChevronPreferencesGeneral

val ActivitySettingsBinding.cardAcademicAutomationsHeader: View get() = headerAcademicAutomations
val ActivitySettingsBinding.layoutAcademicAutomationsContent: View get() = bodyAcademicAutomations
val ActivitySettingsBinding.ivChevronAcademic: ImageView get() = ivChevronAcademicAutomations

val ActivitySettingsBinding.cardFinanceAutomationsHeader: View get() = headerFinanceAutomations
val ActivitySettingsBinding.layoutFinanceAutomationsContent: View get() = bodyFinanceAutomations
val ActivitySettingsBinding.ivChevronFinance: ImageView get() = ivChevronFinanceAutomations

val ActivitySettingsBinding.cardWorkPortalHeader: View get() = headerWorkPortal
val ActivitySettingsBinding.layoutWorkPortalContent: View get() = bodyWorkPortal
val ActivitySettingsBinding.ivChevronWork: ImageView get() = ivChevronWorkPortal

val ActivitySettingsBinding.cardSecurityBiometricsHeader: View get() = headerSecurityBiometrics
val ActivitySettingsBinding.layoutSecurityBiometricsContent: View get() = bodySecurityBiometrics
val ActivitySettingsBinding.ivChevronSecurity: ImageView get() = ivChevronSecurityBiometrics

val ActivitySettingsBinding.cardBackupRestoreHeader: View get() = headerAccordionBackup
val ActivitySettingsBinding.layoutBackupRestoreContent: View get() = bodyAccordionBackup

val ActivitySettingsBinding.cardStorageResetHeader: View get() = headerAccordionDataSlate
val ActivitySettingsBinding.layoutStorageResetContent: View get() = bodyAccordionDataSlate
val ActivitySettingsBinding.ivChevronStorage: ImageView get() = ivChevronDataSlate

val ActivitySettingsBinding.btnCheckUpdates: MaterialButton get() = btnCheckUpdatesTop
val ActivitySettingsBinding.tvAppVersion: TextView get() = tvCurrentVersionBadge
val ActivitySettingsBinding.cardSystemUpdates: MaterialCardView get() = cardSystemUpdateEngine

val ActivitySettingsBinding.cardAboutDeveloperHeader: View get() = headerAccordionAbout
val ActivitySettingsBinding.layoutAboutDeveloperContent: View get() = bodyAccordionAbout

val ActivitySettingsBinding.rowFirstDayOfWeek: View get() = itemStartOfWeek
val ActivitySettingsBinding.rowRunningBalance: View get() = rowShowRunningBalance
val ActivitySettingsBinding.rowAutoSms: View get() = rowAutoSmsDetection

val ActivitySettingsBinding.tvStartOfWeekValue: TextView get() = tvFirstDayOfWeekSubtitle
val ActivitySettingsBinding.switchAutoTrackAttendance: SwitchMaterial get() = switchAutoLinkAttendance
val ActivitySettingsBinding.switchClassReminders: SwitchMaterial get() = switchClassAlarms
val ActivitySettingsBinding.tvClassLeadTimeValue: TextView get() = tvClassLeadSubtitle
val ActivitySettingsBinding.switchAutoSilentClasses: SwitchMaterial get() = switchClassDnd
val ActivitySettingsBinding.switchShowRunningBalance: SwitchMaterial get() = switchRunningBalance
val ActivitySettingsBinding.switchSmartExpenseDetection: SwitchMaterial get() = switchAutoSmsDetection
val ActivitySettingsBinding.tvOrderLeadTimeValue: TextView get() = tvClientLeadSubtitle
val ActivitySettingsBinding.rowOrderLeadTime: View get() = rowClientLeadTime
val ActivitySettingsBinding.layoutSettingsRoot: ViewGroup get() = rootLayout
val ActivitySettingsBinding.cardAccordionPreferences: com.google.android.material.card.MaterialCardView get() = cardPreferencesGeneral
val ActivitySettingsBinding.cardAccordionSecurity: com.google.android.material.card.MaterialCardView get() = cardSecurityBiometrics
val ActivitySettingsBinding.cardAccordionBackup: com.google.android.material.card.MaterialCardView get() = cardBackupRestore
val ActivitySettingsBinding.cardAccordionDataSlate: com.google.android.material.card.MaterialCardView get() = cardStorageReset
val ActivitySettingsBinding.cardAccordionAbout: com.google.android.material.card.MaterialCardView get() = cardAboutDeveloper

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var dbHelper: DatabaseHelper
    private var isHydratingUI = false
    private var devClickCount = 0
    private var devFirstClickTime = 0L

    private val searchableItems = mutableListOf<SettingSearchItem>()

    private var selectedSlots: List<Int> = listOf(1, 2, 3)
    private var themePickerDialog: androidx.appcompat.app.AlertDialog? = null

    companion object {
        private const val STATE_SETTINGS_SCROLL_Y = "state_settings_scroll_y"
    }

    private val deletePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        updateBackupUI()
        loadSavedSnapshots()
        if (result.resultCode == Activity.RESULT_OK) {
            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                this,
                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                "🗑️"
            )
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Selected backup files removed from Downloads.")
        } else {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Cleanup canceled — Downloads files kept.")
        }
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { destinationUri ->
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                    val includeAttachments = prefs.getBoolean("pref_backup_include_attachments", false)
                    val backupJson = DataBackupHelper.generateSelectedProfilesBackupJson(
                        selectedSlots,
                        this@SettingsActivity,
                        includeAttachments
                    )
                    val bytes = backupJson.toByteArray(Charsets.UTF_8)
                    var bytesWritten = 0
                    if (bytes.isNotEmpty()) {
                        contentResolver.openOutputStream(destinationUri)?.use { outputStream ->
                            outputStream.write(bytes)
                            outputStream.flush()
                            bytesWritten = bytes.size
                        }
                    }
                    if (bytesWritten > 0) {
                        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
                        BackupService.setLastBackupTimestamp(this@SettingsActivity, now)
                        withContext(Dispatchers.Main) {
                            updateBackupUI()
                            com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                this@SettingsActivity,
                                com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_COMPLETED,
                                "💾"
                            )
                            com.duorhythm.app.ui.custom.DuoAlertBanner.success(
                                this@SettingsActivity,
                                com.duorhythm.app.util.MicroCopyPool.get(
                                    this@SettingsActivity,
                                    com.duorhythm.app.util.MicroCopyPool.Slot.BACKUP_SAVED
                                )
                            )
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this@SettingsActivity, "Failed to write backup file.")
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this@SettingsActivity, "Failed to write backup file.")
                    }
                }
            }
        }
    }

    private val importBackupLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let {
                val (success, message) = BackupService.restoreBackupWithVerification(this, it)
                if (success) {
                    updateBackupUI()
                    loadSavedSnapshots()
                    com.duorhythm.app.ui.views.ConfettiOverlayView.schedulePending(
                        this,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_COMPLETED,
                        "💾"
                    )
                    recreate()
                }
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, message)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            com.duorhythm.app.data.local.pref.ThemeManager.applySystemBarAppearance(this, transparentBars = false)
            isHydratingUI = true
            window.setBackgroundDrawableResource(R.drawable.bg_ambient_canvas)
            binding = ActivitySettingsBinding.inflate(layoutInflater)
            setContentView(binding.root)
            com.duorhythm.app.util.ViewAnimationExtensions.applySpringToAllButtons(binding.root)

            dbHelper = DatabaseHelper.getInstance(this)

            setupWindowInsets()
            setupToolbar()
            setupAppearanceThemeSwitcher()
            setupAccordions()
            setupPreferencesSection()
            setupAutoBackup()
            setupListeners()
            setupSearch()
            syncSwitchStates()
            refreshLeadTimesUI()
            updateBackupUI()
            refreshBriefingScheduleSubtitle()
            isHydratingUI = false

            val savedScrollY = savedInstanceState?.getInt(STATE_SETTINGS_SCROLL_Y, 0) ?: 0
            if (savedScrollY > 0) {
                binding.nestedScrollViewSettings.post {
                    binding.nestedScrollViewSettings.scrollTo(0, savedScrollY)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            isHydratingUI = false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::binding.isInitialized) {
            outState.putInt(STATE_SETTINGS_SCROLL_Y, binding.nestedScrollViewSettings.scrollY)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        themePickerDialog?.dismiss()
        themePickerDialog = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        com.duorhythm.app.ui.views.ConfettiOverlayView.consumePending(this)
        isHydratingUI = true
        refreshAppThemeSubtitle()
        refreshStartOfWeekUI()
        refreshAutoTrackAttendanceUI()
        refreshShowRunningBalanceUI()
        refreshShowBalanceTrailUI()
        refreshVisualEffectsUI()
        refreshPlayfulCopyUI()
        refreshLeadTimesUI()
        syncSwitchStates()
        syncAutoBackupState()
        updateBackupUI()
        refreshBriefingScheduleSubtitle()
        loadSavedSnapshots()
        isHydratingUI = false
    }



    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { _, insets ->
            try {
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                binding.appBarSettings.setPadding(0, systemBars.top, 0, 0)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            insets
        }
    }

    private fun setupAppearanceThemeSwitcher() {
        refreshAppThemeSubtitle()
        binding.cardAppearanceTheme.setOnClickListener {
            showAppThemePickerDialog()
        }
        binding.rowAppTheme.setOnClickListener {
            showAppThemePickerDialog()
        }
    }

    private fun refreshAppThemeSubtitle() {
        if (!::binding.isInitialized) return
        val saved = com.duorhythm.app.data.local.pref.ThemeManager.getSavedThemeMode(this)
        binding.tvAppThemeSubtitle.text = com.duorhythm.app.data.local.pref.ThemeManager.getThemeDisplayLabel(saved)
    }

    private fun showAppThemePickerDialog() {
        themePickerDialog?.dismiss()
        val modes = arrayOf(
            com.duorhythm.app.data.local.pref.ThemeManager.THEME_SYSTEM,
            com.duorhythm.app.data.local.pref.ThemeManager.THEME_LIGHT,
            com.duorhythm.app.data.local.pref.ThemeManager.THEME_DARK
        )
        val labels = arrayOf("Follow System", "Light Mode", "Dark Mode")
        val currentMode = com.duorhythm.app.data.local.pref.ThemeManager.getSavedThemeMode(this)
        val checkedIndex = modes.indexOf(currentMode).takeIf { it >= 0 } ?: 2

        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("App Theme")
            .setSingleChoiceItems(labels, checkedIndex) { dlg, which ->
                val chosenMode = modes[which]
                dlg.dismiss()
                themePickerDialog = null
                refreshAppThemeSubtitle()
                com.duorhythm.app.data.local.pref.ThemeManager.setThemeMode(this, chosenMode)
            }
            .setNegativeButton("Cancel") { dlg, _ ->
                dlg.dismiss()
                themePickerDialog = null
            }
            .setOnDismissListener {
                themePickerDialog = null
            }
            .create()
        themePickerDialog = dialog
        dialog.show()
    }

    private fun setupToolbar() {
        binding.btnSettingsBack.setOnClickListener {
            finish()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
            }
        })
    }

    fun setupAccordion(cardHeader: View, contentLayout: View, chevron: ImageView, defaultExpanded: Boolean = false) {
        contentLayout.visibility = if (defaultExpanded) View.VISIBLE else View.GONE
        chevron.rotation = if (defaultExpanded) 180f else 0f
        cardHeader.setOnClickListener {
            val isExpanding = contentLayout.visibility != View.VISIBLE
            TransitionManager.beginDelayedTransition(binding.rootLayout, AutoTransition().apply { duration = 180 })
            contentLayout.visibility = if (isExpanding) View.VISIBLE else View.GONE
            chevron.animate().rotation(if (isExpanding) 180f else 0f).setDuration(180).start()
        }
    }

    private fun setupAccordions() {
        setupAccordion(binding.cardPreferencesGeneralHeader, binding.layoutPreferencesGeneralContent, binding.ivChevronGeneral, defaultExpanded = false)
        setupAccordion(binding.cardAcademicAutomationsHeader, binding.layoutAcademicAutomationsContent, binding.ivChevronAcademic, defaultExpanded = false)
        setupAccordion(binding.cardFinanceAutomationsHeader, binding.layoutFinanceAutomationsContent, binding.ivChevronFinance, defaultExpanded = false)
        setupAccordion(binding.cardWorkPortalHeader, binding.layoutWorkPortalContent, binding.ivChevronWork, defaultExpanded = false)
        setupAccordion(binding.cardSecurityBiometricsHeader, binding.layoutSecurityBiometricsContent, binding.ivChevronSecurity, defaultExpanded = false)
        setupAccordion(binding.cardBackupRestoreHeader, binding.layoutBackupRestoreContent, binding.ivChevronBackup, defaultExpanded = false)
        setupAccordion(binding.cardStorageResetHeader, binding.layoutStorageResetContent, binding.ivChevronStorage, defaultExpanded = false)
        setupAccordion(binding.cardAboutDeveloperHeader, binding.layoutAboutDeveloperContent, binding.ivChevronAbout, defaultExpanded = false)
    }

    fun indexSettings() {
        searchableItems.clear()
        // Preferences / General
        searchableItems.add(SettingSearchItem("Master Notifications", "Enable or mute all 5 reminder channels", binding.rowMasterNotifications, binding.cardPreferencesGeneral, binding.layoutPreferencesGeneralContent, binding.ivChevronGeneral))
        searchableItems.add(SettingSearchItem("Visual Effects & Emoji Bursts", "Play subtle emoji animations for income, expenses, tasks & notes", binding.rowEmojiAnimations, binding.cardPreferencesGeneral, binding.layoutPreferencesGeneralContent, binding.ivChevronGeneral))
        searchableItems.add(SettingSearchItem("Playful Copy Tone", "Use witty messages on empty screens, due dates & reminders", binding.rowPlayfulCopyTone, binding.cardPreferencesGeneral, binding.layoutPreferencesGeneralContent, binding.ivChevronGeneral))
        searchableItems.add(SettingSearchItem("First Day of the Week", "Saturday start calendar configuration", binding.rowFirstDayOfWeek, binding.cardPreferencesGeneral, binding.layoutPreferencesGeneralContent, binding.ivChevronGeneral))
        searchableItems.add(SettingSearchItem("Smart Daily Briefings", "Configurable morning agenda & evening recap alarms", binding.rowDailyBriefings, binding.cardPreferencesGeneral, binding.layoutPreferencesGeneralContent, binding.ivChevronGeneral))

        // Academic & Schedule
        searchableItems.add(SettingSearchItem("Auto-link Attendance to Courses", "Automatically add newly created subjects to timetable", binding.rowAutoLinkAttendance, binding.cardAcademicAutomations, binding.layoutAcademicAutomationsContent, binding.ivChevronAcademic))
        searchableItems.add(SettingSearchItem("Task & Goal Deadline Alerts", "Remind on task & goal due dates", binding.rowTaskReminders, binding.cardAcademicAutomations, binding.layoutAcademicAutomationsContent, binding.ivChevronAcademic))
        searchableItems.add(SettingSearchItem("Class & Exam Alarms", "System alarm reminders before scheduled lectures", binding.rowClassAlarms, binding.cardAcademicAutomations, binding.layoutAcademicAutomationsContent, binding.ivChevronAcademic))
        searchableItems.add(SettingSearchItem("Class Reminder Lead Time", "Custom minutes before lecture", binding.rowClassLeadTime, binding.cardAcademicAutomations, binding.layoutAcademicAutomationsContent, binding.ivChevronAcademic))
        searchableItems.add(SettingSearchItem("Auto-Silent During Classes (DND)", "Silences ringer during scheduled lectures", binding.rowClassDnd, binding.cardAcademicAutomations, binding.layoutAcademicAutomationsContent, binding.ivChevronAcademic))
        searchableItems.add(SettingSearchItem("Restore General Mode After Class", "Return phone to General mode after final class; off stays Silent", binding.rowAutoRestoreGeneral, binding.cardAcademicAutomations, binding.layoutAcademicAutomationsContent, binding.ivChevronAcademic))
        searchableItems.add(SettingSearchItem("Exam Reminder Lead Time", "20M, 1H, 2H or Off before timed exams", binding.rowExamLeadTime, binding.cardAcademicAutomations, binding.layoutAcademicAutomationsContent, binding.ivChevronAcademic))
        searchableItems.add(SettingSearchItem("Default Exam Reminder Time", "Clock time used only when an exam has no specific time", binding.rowDefaultExamTime, binding.cardAcademicAutomations, binding.layoutAcademicAutomationsContent, binding.ivChevronAcademic))

        // Financial Ledger
        searchableItems.add(SettingSearchItem("Show Running Balance", "Display remaining balance underneath transactions", binding.rowRunningBalance, binding.cardFinanceAutomations, binding.layoutFinanceAutomationsContent, binding.ivChevronFinance))
        searchableItems.add(SettingSearchItem("Subscription Renewal Alerts", "Notify 2 days before recurring payments", binding.rowSubscriptionAlerts, binding.cardFinanceAutomations, binding.layoutFinanceAutomationsContent, binding.ivChevronFinance))
        searchableItems.add(SettingSearchItem("Auto SMS & Notification Expense Detection", "1-Tap logging prompts for bKash, Nagad, bank", binding.rowAutoSms, binding.cardFinanceAutomations, binding.layoutFinanceAutomationsContent, binding.ivChevronFinance))

        // Work Portal
        searchableItems.add(SettingSearchItem("Work Portal Module", "Enable freelance and business client tracking", binding.rowWorkPortal, binding.cardWorkPortal, binding.layoutWorkPortalContent, binding.ivChevronWork))
        searchableItems.add(SettingSearchItem("Client Deadline Alerts", "Custom hours lead alert", binding.rowClientLeadTime, binding.cardWorkPortal, binding.layoutWorkPortalContent, binding.ivChevronWork))

        // Security
        searchableItems.add(SettingSearchItem("Money Tracker & Wallet Lock", "Require biometric or device PIN to access financial data", binding.rowWalletBiometric, binding.cardSecurityBiometrics, binding.layoutSecurityBiometricsContent, binding.ivChevronSecurity))
        searchableItems.add(SettingSearchItem("Workspace Profile Switching Auth", "Biometric verification on profile switch", binding.rowProfileAuth, binding.cardSecurityBiometrics, binding.layoutSecurityBiometricsContent, binding.ivChevronSecurity))
    }

    private fun setupSearch() {
        indexSettings()

        binding.etSettingsSearch.doAfterTextChanged { text ->
            val query = text?.toString()?.trim()?.lowercase().orEmpty()
            binding.btnClearSearch.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE

            if (query.isEmpty()) {
                // Reset state: show all cards, keep all content layouts collapsed
                val allCards = listOf(
                    Pair(binding.cardPreferencesGeneral, binding.layoutPreferencesGeneralContent),
                    Pair(binding.cardAcademicAutomations, binding.layoutAcademicAutomationsContent),
                    Pair(binding.cardFinanceAutomations, binding.layoutFinanceAutomationsContent),
                    Pair(binding.cardWorkPortal, binding.layoutWorkPortalContent),
                    Pair(binding.cardSecurityBiometrics, binding.layoutSecurityBiometricsContent)
                )
                allCards.forEach { (card, content) ->
                    card.visibility = View.VISIBLE
                    content.visibility = View.GONE
                }
                listOf(
                    binding.ivChevronGeneral,
                    binding.ivChevronAcademic,
                    binding.ivChevronFinance,
                    binding.ivChevronWork,
                    binding.ivChevronSecurity
                ).forEach {
                    it.rotation = 0f
                }
                searchableItems.forEach { it.targetView.visibility = View.VISIBLE }
                binding.rowClientLeadTime.visibility = if (dbHelper.isWorkPortalEnabled()) View.VISIBLE else View.GONE
                listOf(binding.cardBackupRestore, binding.cardStorageReset, binding.cardAboutDeveloper).forEach {
                    it.visibility = View.VISIBLE
                }
                return@doAfterTextChanged
            }

            // Group matched items by parent card
            val activeMatchingCards = mutableSetOf<View>()
            searchableItems.forEach { item ->
                val matches = item.title.lowercase().contains(query) || item.subtitle.lowercase().contains(query)
                item.targetView.visibility = if (matches) View.VISIBLE else View.GONE
                if (matches) {
                    activeMatchingCards.add(item.parentCard)
                    item.parentContentLayout.visibility = View.VISIBLE
                    item.parentChevron.rotation = 180f
                }
            }

            // Hide cards that have zero matching rows; keep cards with matches visible
            val allCategories = searchableItems.map { it.parentCard }.distinct()
            allCategories.forEach { card ->
                card.visibility = if (activeMatchingCards.contains(card)) View.VISIBLE else View.GONE
            }
            listOf(binding.cardBackupRestore, binding.cardStorageReset, binding.cardAboutDeveloper).forEach {
                it.visibility = View.GONE
            }
        }

        binding.btnClearSearch.setOnClickListener {
            binding.etSettingsSearch.text?.clear()
        }
    }

    private fun setupPreferencesSection() {
        refreshStartOfWeekUI()
        refreshAutoTrackAttendanceUI()
        refreshShowRunningBalanceUI()
        refreshShowBalanceTrailUI()
        refreshVisualEffectsUI()
        refreshPlayfulCopyUI()

        binding.rowEmojiAnimations.setOnClickListener {
            binding.switchEmojiAnimations.toggle()
        }
        binding.rowPlayfulCopyTone.setOnClickListener {
            binding.switchPlayfulCopyTone.toggle()
        }

        binding.itemStartOfWeek.setOnClickListener {
            showStartOfWeekDialog()
        }
        binding.rowWidgetSettings?.setOnClickListener {
            startActivity(Intent(this, com.duorhythm.app.ui.widget.WidgetConfigActivity::class.java))
        }
        binding.rowAutoLinkAttendance.setOnClickListener {
            binding.switchAutoLinkAttendance.toggle()
        }
        binding.switchAutoLinkAttendance.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                    .edit().putBoolean("pref_auto_link_attendance", isChecked).apply()
                AppSettings.setAutoTrackAttendanceEnabled(this, isChecked)
            }
        }
        binding.rowShowRunningBalance.setOnClickListener {
            binding.switchRunningBalance.toggle()
        }
        binding.switchRunningBalance.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                    .edit().putBoolean("pref_show_running_balance", isChecked).apply()
                AppSettings.setShowRunningBalanceEnabled(this, isChecked)
            }
        }

        // Wire Running Balance Trail Preference
        val walletPrefs = getSharedPreferences("duorhythm_wallet_prefs", Context.MODE_PRIVATE)
        binding.rowBalanceTrail.setOnClickListener {
            binding.switchShowBalanceTrail.toggle()
        }
        binding.switchShowBalanceTrail.isChecked = walletPrefs.getBoolean("show_balance_trail", true)
        binding.switchShowBalanceTrail.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                walletPrefs.edit().putBoolean("show_balance_trail", isChecked).apply()
            }
        }
    }

    private fun refreshShowBalanceTrailUI() {
        val walletPrefs = getSharedPreferences("duorhythm_wallet_prefs", Context.MODE_PRIVATE)
        binding.switchShowBalanceTrail.setOnCheckedChangeListener(null)
        binding.switchShowBalanceTrail.isChecked = walletPrefs.getBoolean("show_balance_trail", true)
        binding.switchShowBalanceTrail.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                walletPrefs.edit().putBoolean("show_balance_trail", isChecked).apply()
            }
        }
    }

    private fun refreshVisualEffectsUI() {
        binding.switchEmojiAnimations.setOnCheckedChangeListener(null)
        binding.switchEmojiAnimations.isChecked = AppSettings.isVisualEffectsEnabled(this)
        binding.switchEmojiAnimations.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                AppSettings.setVisualEffectsEnabled(this, isChecked)
            }
        }
    }

    private fun refreshPlayfulCopyUI() {
        binding.switchPlayfulCopyTone.setOnCheckedChangeListener(null)
        binding.switchPlayfulCopyTone.isChecked = AppSettings.isPlayfulCopyEnabled(this)
        binding.switchPlayfulCopyTone.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                AppSettings.setPlayfulCopyEnabled(this, isChecked)
                com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(this)
                loadSavedSnapshots()
            }
        }
    }

    private fun refreshShowRunningBalanceUI() {
        binding.switchRunningBalance.setOnCheckedChangeListener(null)
        val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        val isEnabled = prefs.getBoolean("pref_show_running_balance", AppSettings.isShowRunningBalanceEnabled(this))
        binding.switchRunningBalance.isChecked = isEnabled
        binding.switchRunningBalance.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                prefs.edit().putBoolean("pref_show_running_balance", isChecked).apply()
                AppSettings.setShowRunningBalanceEnabled(this, isChecked)
            }
        }
    }

    private fun refreshAutoTrackAttendanceUI() {
        binding.switchAutoLinkAttendance.setOnCheckedChangeListener(null)
        val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        val isEnabled = prefs.getBoolean("pref_auto_link_attendance", AppSettings.isAutoTrackAttendanceEnabled(this))
        binding.switchAutoLinkAttendance.isChecked = isEnabled
        binding.switchAutoLinkAttendance.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                prefs.edit().putBoolean("pref_auto_link_attendance", isChecked).apply()
                AppSettings.setAutoTrackAttendanceEnabled(this, isChecked)
            }
        }
    }

    private fun refreshStartOfWeekUI() {
        val currentStart = AppSettings.getStartOfWeek(this)
        binding.tvFirstDayOfWeekSubtitle.text = AppSettings.getStartOfWeekDisplayLabel(currentStart)
    }

    private fun showStartOfWeekDialog() {
        val currentStart = AppSettings.getStartOfWeek(this)
        val selectedIndex = AppSettings.START_OF_WEEK_OPTIONS.indexOf(currentStart).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("First Day of the Week")
            .setSingleChoiceItems(AppSettings.START_OF_WEEK_LABELS, selectedIndex) { dialog, which ->
                if (which in AppSettings.START_OF_WEEK_OPTIONS.indices) {
                    val newStart = AppSettings.START_OF_WEEK_OPTIONS[which]
                    AppSettings.setStartOfWeek(this, newStart)
                    refreshStartOfWeekUI()
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Start of week set to ${AppSettings.START_OF_WEEK_LABELS[which]}")
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshLeadTimesUI() {
        val classMinutes = AppPreferences.getClassLeadMinutes(this)
        binding.tvClassLeadSubtitle.text = AppPreferences.getClassLeadMinutesDisplayLabel(classMinutes)
        val orderHours = AppPreferences.getOrderLeadHours(this)
        binding.tvClientLeadSubtitle.text = AppPreferences.getOrderLeadHoursDisplayLabel(orderHours)
        refreshExamLeadTimeUI()

        val wasHydrating = isHydratingUI
        isHydratingUI = true
        try {
            val targetId = when (classMinutes) {
                5 -> R.id.btnLead5m
                10 -> R.id.btnLead10m
                15 -> R.id.btnLead15m
                30 -> R.id.btnLead30m
                else -> View.NO_ID
            }
            if (targetId != View.NO_ID) {
                binding.toggleClassLeadPresets.check(targetId)
            } else {
                binding.toggleClassLeadPresets.clearChecked()
            }
            val presetButtons = listOf(
                Pair(R.id.btnLead5m, binding.btnLead5m),
                Pair(R.id.btnLead10m, binding.btnLead10m),
                Pair(R.id.btnLead15m, binding.btnLead15m),
                Pair(R.id.btnLead30m, binding.btnLead30m)
            )
            val accentColor = androidx.core.content.ContextCompat.getColor(this, R.color.accent_cyan_primary)
            val onPrimary = androidx.core.content.ContextCompat.getColor(this, R.color.on_primary)
            val inactiveColor = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary_slate)
            for ((id, btn) in presetButtons) {
                val selected = (id == targetId)
                btn.backgroundTintList = ColorStateList.valueOf(if (selected) accentColor else Color.TRANSPARENT)
                btn.setTextColor(if (selected) onPrimary else inactiveColor)
            }
        } finally {
            isHydratingUI = wasHydrating
        }
    }

    private fun refreshExamLeadTimeUI() {
        val leadMinutes = AppPreferences.getExamReminderLeadMinutes(this)
        binding.tvExamLeadTimeSubtitle.text = AppPreferences.getExamReminderLeadDisplayLabel(leadMinutes)

        val isMasterEnabled = binding.switchExamReminders.isChecked
        val alphaVal = if (isMasterEnabled) 1.0f else 0.4f

        binding.rowExamLeadTime.alpha = alphaVal
        binding.rowExamLeadTime.isEnabled = isMasterEnabled
        binding.toggleExamLeadPresets.alpha = alphaVal
        binding.toggleExamLeadPresets.isEnabled = isMasterEnabled
        for (i in 0 until binding.toggleExamLeadPresets.childCount) {
            binding.toggleExamLeadPresets.getChildAt(i).isEnabled = isMasterEnabled
        }

        binding.rowDefaultExamTime.alpha = alphaVal
        binding.rowDefaultExamTime.isEnabled = isMasterEnabled

        val wasHydrating = isHydratingUI
        isHydratingUI = true
        try {
            val targetId = when (leadMinutes) {
                20 -> R.id.btnExamLead20m
                60 -> R.id.btnExamLead1h
                120 -> R.id.btnExamLead2h
                -1 -> R.id.btnExamLeadOff
                else -> View.NO_ID
            }
            if (targetId != View.NO_ID) {
                binding.toggleExamLeadPresets.check(targetId)
            } else {
                binding.toggleExamLeadPresets.clearChecked()
            }
            val presetButtons = listOf(
                Pair(R.id.btnExamLead20m, binding.btnExamLead20m),
                Pair(R.id.btnExamLead1h, binding.btnExamLead1h),
                Pair(R.id.btnExamLead2h, binding.btnExamLead2h),
                Pair(R.id.btnExamLeadOff, binding.btnExamLeadOff)
            )
            val accentColor = androidx.core.content.ContextCompat.getColor(this, R.color.accent_cyan_primary)
            val onPrimary = androidx.core.content.ContextCompat.getColor(this, R.color.on_primary)
            val inactiveColor = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary_slate)
            for ((id, btn) in presetButtons) {
                val selected = (id == targetId)
                btn.backgroundTintList = ColorStateList.valueOf(if (selected) accentColor else Color.TRANSPARENT)
                btn.setTextColor(if (selected) onPrimary else inactiveColor)
            }
        } finally {
            isHydratingUI = wasHydrating
        }
    }

    private fun refreshBriefingScheduleSubtitle() {
        try {
            val nextSchedule = com.duorhythm.app.scheduler.BriefingAlarmScheduler.getNextMorningSchedulePreview(this)
            binding.tvBriefingScheduleSubtitle.text = "Next: $nextSchedule • AlarmClock Engine Active"
        } catch (_: Exception) {}
    }

    private fun showCustomLeadTimeDialog(isClassMode: Boolean) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_custom_lead_time, null)
        val tvTitle = dialogView.findViewById<TextView>(R.id.tvLeadDialogTitle)
        val tvSubtitle = dialogView.findViewById<TextView>(R.id.tvLeadDialogSubtitle)
        val switchLeadActive = dialogView.findViewById<SwitchMaterial>(R.id.switchLeadActive)
        val layoutLeadInput = dialogView.findViewById<View>(R.id.layoutLeadInput)
        val etLeadInput = dialogView.findViewById<TextInputEditText>(R.id.etLeadInput)
        val tvLeadUnit = dialogView.findViewById<TextView>(R.id.tvLeadUnit)
        val tvValidationError = dialogView.findViewById<TextView>(R.id.tvValidationError)
        val btnCancel = dialogView.findViewById<View>(R.id.btnCancelLead)
        val btnSave = dialogView.findViewById<View>(R.id.btnSaveLead)

        val minVal: Int
        val maxVal: Int
        val currentVal: Int
        val unitLabel: String
        val errorMsg: String

        if (isClassMode) {
            tvTitle.text = "Class Reminder Timing"
            tvSubtitle.text = "Set custom notification lead time before scheduled lectures"
            unitLabel = "Minutes before class"
            minVal = 1
            maxVal = 240
            errorMsg = "Enter between 1 to 240 minutes."
            currentVal = AppPreferences.getClassLeadMinutes(this)
        } else {
            tvTitle.text = "Client Deadline Alerts"
            tvSubtitle.text = "Set custom alert lead time before order deadlines"
            unitLabel = "Hours before deadline"
            minVal = 1
            maxVal = 72
            errorMsg = "Enter between 1 to 72 hours."
            currentVal = AppPreferences.getOrderLeadHours(this)
        }

        tvLeadUnit.text = unitLabel
        val isInitiallyEnabled = currentVal > 0
        switchLeadActive.isChecked = isInitiallyEnabled
        layoutLeadInput.visibility = if (isInitiallyEnabled) View.VISIBLE else View.GONE
        etLeadInput.setText(if (isInitiallyEnabled) currentVal.toString() else (if (isClassMode) "15" else "2"))
        etLeadInput.setSelection(etLeadInput.text?.length ?: 0)

        switchLeadActive.setOnCheckedChangeListener { _, isChecked ->
            layoutLeadInput.visibility = if (isChecked) View.VISIBLE else View.GONE
            tvValidationError.visibility = View.GONE
        }

        etLeadInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                tvValidationError.visibility = View.GONE
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        btnSave.setOnClickListener {
            val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
            if (!switchLeadActive.isChecked) {
                if (isClassMode) {
                    AppPreferences.setClassLeadMinutes(this, 0)
                    prefs.edit().putBoolean("pref_class_reminder_enabled", false).apply()
                    AlarmSyncManager.cancelAllClassLeadAlarms(this)
                } else {
                    AppPreferences.setOrderLeadHours(this, 0)
                    prefs.edit().putBoolean("pref_order_reminder_enabled", false).apply()
                    AlarmSyncManager.cancelAllOrderLeadAlarms(this)
                }
                refreshLeadTimesUI()
                AlarmSyncManager.resyncAll(this)
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Reminder alert disabled")
                dialog.dismiss()
                return@setOnClickListener
            }

            val text = etLeadInput.text?.toString()?.trim() ?: ""
            val inputNum = text.toIntOrNull()
            if (inputNum == null || inputNum < minVal || inputNum > maxVal) {
                tvValidationError.text = errorMsg
                tvValidationError.visibility = View.VISIBLE
                return@setOnClickListener
            }

            if (isClassMode) {
                AppPreferences.setClassLeadMinutes(this, inputNum)
                prefs.edit().putBoolean("pref_class_reminder_enabled", true).apply()
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Class reminder lead time set to $inputNum minutes")
            } else {
                AppPreferences.setOrderLeadHours(this, inputNum)
                prefs.edit().putBoolean("pref_order_reminder_enabled", true).apply()
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Deadline alert set to $inputNum hours before")
            }

            refreshLeadTimesUI()
            AlarmSyncManager.resyncAll(this)
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun showTimePickerDialog(isMorning: Boolean) {
        val currentTimeStr = if (isMorning) {
            AppPreferences.getMorningBriefingTime(this)
        } else {
            AppPreferences.getEveningBriefingTime(this)
        }

        val pair = BriefingAlarmScheduler.parseTime(currentTimeStr) ?: (if (isMorning) Pair(8, 0) else Pair(20, 30))

        val picker = com.google.android.material.timepicker.MaterialTimePicker.Builder()
            .setTimeFormat(com.google.android.material.timepicker.TimeFormat.CLOCK_12H)
            .setHour(pair.first)
            .setMinute(pair.second)
            .setTitleText(if (isMorning) "Morning Briefing Time" else "Evening Briefing Time")
            .build()

        picker.addOnPositiveButtonClickListener {
            val hour = picker.hour
            val minute = picker.minute
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
            }
            val formatted = SimpleDateFormat("hh:mm a", Locale.US).format(cal.time)
            if (isMorning) {
                AppPreferences.setMorningBriefingTime(this, formatted)
                binding.tvMorningBriefingTime.text = formatted
                com.duorhythm.app.scheduler.BriefingAlarmScheduler.saveMorningTime(this, hour, minute)
                refreshBriefingScheduleSubtitle()
            } else {
                AppPreferences.setEveningBriefingTime(this, formatted)
                binding.tvEveningBriefingTime.text = formatted
                com.duorhythm.app.scheduler.BriefingAlarmScheduler.saveEveningTime(this, hour, minute)
            }
            BriefingAlarmScheduler.resyncBriefings(this)
            refreshMasterNotificationTriState()
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Briefing time updated to $formatted")
        }

        picker.show(supportFragmentManager, "BRIEFING_TIME_PICKER")
    }

    private fun toggleAccordion(bodyView: View, dividerView: View, chevronView: ImageView) {
        val isExpanding = bodyView.visibility != View.VISIBLE
        AnimationUtils.beginAccordionTransition(binding.layoutSettingsRoot)
        bodyView.visibility = if (isExpanding) View.VISIBLE else View.GONE
        dividerView.visibility = if (isExpanding) View.VISIBLE else View.GONE
        AnimationUtils.rotateChevron(chevronView, isExpanding)
    }

    internal val backupIntervalLabels = arrayOf(
        "Every 6 Hours",
        "Every 12 Hours",
        "Daily (1 Day)",
        "Weekly (1 Week)",
        "Monthly (1 Month)"
    )
    internal val backupIntervalHours = intArrayOf(6, 12, 24, 168, 720)

    internal fun getBackupIntervalLabel(hours: Int): String {
        return when (hours) {
            6 -> "Every 6 Hours"
            12 -> "Every 12 Hours"
            24 -> "Daily (1 Day)"
            168 -> "Weekly (1 Week)"
            720 -> "Monthly (1 Month)"
            else -> "Daily (1 Day)"
        }
    }

    private fun setupAutoBackup() {
        val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        val isEnabled = prefs.getBoolean(
            AutoBackupWorker.KEY_AUTO_BACKUP_ENABLED,
            prefs.getBoolean(LocalBackupWorker.KEY_AUTO_BACKUP_ENABLED, false)
        )
        val savedHours = prefs.getInt(AutoBackupWorker.KEY_AUTO_BACKUP_INTERVAL_HOURS, 24)

        binding.switchAutoBackup.isChecked = isEnabled
        binding.layoutBackupFrequency.visibility = if (isEnabled) View.VISIBLE else View.GONE
        binding.tvBackupInterval.text = getBackupIntervalLabel(savedHours)

        binding.switchAutoBackup.setOnCheckedChangeListener { _, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            prefs.edit()
                .putBoolean(AutoBackupWorker.KEY_AUTO_BACKUP_ENABLED, isChecked)
                .putBoolean(LocalBackupWorker.KEY_AUTO_BACKUP_ENABLED, isChecked)
                .apply()

            TransitionManager.beginDelayedTransition(binding.layoutSettingsRoot)
            binding.layoutBackupFrequency.visibility = if (isChecked) View.VISIBLE else View.GONE

            if (isChecked) {
                val currentHours = prefs.getInt(AutoBackupWorker.KEY_AUTO_BACKUP_INTERVAL_HOURS, 24)
                AutoBackupWorker.schedulePeriodicBackup(this, currentHours, replaceExisting = true)
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Automatic local backup scheduled (${getBackupIntervalLabel(currentHours)})")
            } else {
                AutoBackupWorker.cancel(this)
                LocalBackupWorker.cancel(this)
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Automatic local backup disabled")
            }
        }

        binding.layoutBackupFrequency.setOnClickListener {
            showBackupIntervalDialog()
        }

        syncAutoBackupState()
    }

    private fun showBackupIntervalDialog() {
        val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        val currentHours = prefs.getInt(AutoBackupWorker.KEY_AUTO_BACKUP_INTERVAL_HOURS, 24)
        val selectedIndex = backupIntervalHours.indexOf(currentHours).let { if (it >= 0) it else 2 }

        MaterialAlertDialogBuilder(this)
            .setTitle("Backup Frequency Interval")
            .setSingleChoiceItems(backupIntervalLabels, selectedIndex) { dialog, which ->
                if (which in backupIntervalHours.indices) {
                    val chosenHours = backupIntervalHours[which]
                    prefs.edit()
                        .putInt(AutoBackupWorker.KEY_AUTO_BACKUP_INTERVAL_HOURS, chosenHours)
                        .apply()
                    binding.tvBackupInterval.text = backupIntervalLabels[which]
                    if (binding.switchAutoBackup.isChecked) {
                        AutoBackupWorker.schedulePeriodicBackup(this, chosenHours, replaceExisting = true)
                    }
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Auto-backup interval set to ${backupIntervalLabels[which]}")
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun syncAutoBackupState() {
        val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        val isEnabled = prefs.getBoolean(
            AutoBackupWorker.KEY_AUTO_BACKUP_ENABLED,
            prefs.getBoolean(LocalBackupWorker.KEY_AUTO_BACKUP_ENABLED, false)
        )
        val intervalHours = prefs.getInt(AutoBackupWorker.KEY_AUTO_BACKUP_INTERVAL_HOURS, 24)

        binding.switchAutoBackup.isChecked = isEnabled
        binding.layoutBackupFrequency.visibility = if (isEnabled) View.VISIBLE else View.GONE
        binding.tvBackupInterval.text = getBackupIntervalLabel(intervalHours)
    }

    private fun showBackupProfilesDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_backup_profiles, null)
        val cbSlot1 = dialogView.findViewById<CheckBox>(R.id.cbProfileSlot1)
        val cbSlot2 = dialogView.findViewById<CheckBox>(R.id.cbProfileSlot2)
        val cbSlot3 = dialogView.findViewById<CheckBox>(R.id.cbProfileSlot3)
        val switchInclude = dialogView.findViewById<SwitchMaterial>(R.id.switchIncludeAttachments)
        val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btnCancelBackupDialog)
        val btnConfirm = dialogView.findViewById<MaterialButton>(R.id.btnConfirmExportBackup)

        val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        val includeAttachments = prefs.getBoolean("pref_backup_include_attachments", false)
        switchInclude.isChecked = includeAttachments

        val profiles = try { dbHelper.getAllProfiles() } catch (_: Exception) { emptyList() }
        val p1 = profiles.firstOrNull { it.id == 1L }
        val p2 = profiles.firstOrNull { it.id == 2L }
        val p3 = profiles.firstOrNull { it.id == 3L }
        if (p1 != null) cbSlot1.text = "${p1.name} (Slot 1)"
        if (p2 != null) cbSlot2.text = "${p2.name} (Slot 2)"
        if (p3 != null) cbSlot3.text = "${p3.name} (Slot 3)"

        cbSlot1.isChecked = selectedSlots.contains(1)
        cbSlot2.isChecked = selectedSlots.contains(2)
        cbSlot3.isChecked = selectedSlots.contains(3)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        btnConfirm.setOnClickListener {
            val chosen = mutableListOf<Int>()
            if (cbSlot1.isChecked) chosen.add(1)
            if (cbSlot2.isChecked) chosen.add(2)
            if (cbSlot3.isChecked) chosen.add(3)

            if (chosen.isEmpty()) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Please select at least one workspace profile")
                return@setOnClickListener
            }

            val shouldInclude = switchInclude.isChecked
            prefs.edit().putBoolean("pref_backup_include_attachments", shouldInclude).apply()
            binding.switchIncludeAttachments.isChecked = shouldInclude
            selectedSlots = chosen

            dialog.dismiss()

            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val defaultFileName = "DuoRhythm_Backup_$timeStamp.json"
            exportBackupLauncher.launch(defaultFileName)
        }

        dialog.show()
    }

    private fun setupListeners() {
        binding.nestedScrollViewSettings.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            if (Math.abs(scrollY - oldScrollY) > 5) {
                KeyboardUtils.hideKeyboard(this)
            }
        }
        binding.nestedScrollViewSettings.setOnTouchListener { _, motionEvent ->
            if (motionEvent.action == android.view.MotionEvent.ACTION_MOVE) {
                KeyboardUtils.hideKeyboard(this)
            }
            false
        }

        // --- 1. Streamlined Data Backup & Restore Hub ---
        setupBackupSnapshotsView()

        binding.btnImportBackup.setOnClickListener {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }

        binding.rowExportHistory.setOnClickListener {
            ExportHistoryBottomSheet().show(supportFragmentManager, "EXPORT_HISTORY")
        }

        // --- 2. Storage & Reset ---
        binding.btnLoadDemoData.visibility = View.GONE

        binding.btnResetAppData.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Reset All Data")
                .setMessage("Erase all tasks, schedule, and ledger records? This cannot be undone.")
                .setPositiveButton("Reset All") { _, _ ->
                    dbHelper.clearAllUserData()
                    getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                        .edit().remove("cash_funds_usd").apply()
                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                        this,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.WARNING,
                        "⚠️"
                    )
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "All data has been reset")
                }
                .setNegativeButton("Cancel", null)
                .show()
                .apply {
                    getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#EF4444"))
                }
        }

        binding.btnLoadDemoData.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Load Demo Data")
                .setMessage("Populate sample preview data across wallet, tasks, and timetable?")
                .setPositiveButton("Load Demo") { _, _ ->
                    dbHelper.seedDemoData()
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Sample demo data loaded")
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // Hidden Developer Easter Egg: 7 taps within 3 seconds
        val easterEggListener = View.OnClickListener {
            val currentTime = System.currentTimeMillis()
            if (currentTime - devFirstClickTime > 3000L) {
                devClickCount = 1
                devFirstClickTime = currentTime
            } else {
                devClickCount++
                if (devClickCount >= 7) {
                    devClickCount = 0
                    devFirstClickTime = 0L
                    binding.btnLoadDemoData.visibility = View.VISIBLE
                    if (binding.bodyAccordionDataSlate.visibility != View.VISIBLE) {
                        binding.bodyAccordionDataSlate.visibility = View.VISIBLE
                        binding.ivChevronDataSlate.rotation = 180f
                        binding.dividerAccordionDataSlate.visibility = View.VISIBLE
                    }
                    Snackbar.make(binding.root, "Developer Options unlocked 🛠️", Snackbar.LENGTH_LONG)
                        .setBackgroundTint(androidx.core.content.ContextCompat.getColor(this, R.color.surface_variant))
                        .setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.text_primary))
                        .show()
                }
            }
        }
        binding.tvDeveloperBio.setOnClickListener(easterEggListener)
        binding.tvDeveloperName.setOnClickListener(easterEggListener)
        binding.tvCurrentVersionBadge.setOnClickListener(easterEggListener)

        // --- 3. About Developer ---
        binding.btnOpenAboutModal.setOnClickListener {
            SystemInfoBottomSheetDialog(this).show()
        }

        binding.cardAboutHub.setOnClickListener {
            openExternalUrl("https://taplink.cc/mi2007")
        }

        binding.cardAboutGithub.setOnClickListener {
            openExternalUrl("https://github.com/MI-Musanna")
        }

        binding.cardAboutTelegram.setOnClickListener {
            openExternalUrl("https://t.me/NetHunter2007")
        }

        binding.cardAboutBlog.setOnClickListener {
            openExternalUrl("https://mitecharsenal.blogspot.com")
        }

        binding.tvCurrentVersionBadge.text = "v${com.duorhythm.app.BuildConfig.VERSION_NAME}"
        binding.cardSystemUpdateEngine.setOnClickListener {
            com.duorhythm.app.util.UpdateManager.showWhatsNewDialog(this@SettingsActivity, forceManual = true)
        }
        binding.btnCheckUpdatesTop.setOnClickListener {
            com.duorhythm.app.ui.custom.DuoAlertBanner.info(this@SettingsActivity, "Checking for updates...")
            com.duorhythm.app.util.UpdateManager.checkForUpdates(this@SettingsActivity, isManualCheck = true)
        }
        binding.btnViewWhatsNewManual.setOnClickListener {
            com.duorhythm.app.util.UpdateManager.showWhatsNewDialog(this@SettingsActivity, forceManual = true)
        }

        binding.rowClassLeadTime.setOnClickListener {
            showCustomLeadTimeDialog(isClassMode = true)
        }
        binding.rowClientLeadTime.setOnClickListener {
            showCustomLeadTimeDialog(isClassMode = false)
        }
        
        binding.rowMasterNotifications.setOnClickListener {
            binding.switchMasterNotifications.toggle()
        }
        binding.rowTaskReminders.setOnClickListener {
            binding.switchTaskReminders.toggle()
        }
        binding.toggleClassLeadPresets.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isHydratingUI || !isChecked) return@addOnButtonCheckedListener
            val mins = when (checkedId) {
                R.id.btnLead5m -> 5
                R.id.btnLead10m -> 10
                R.id.btnLead15m -> 15
                R.id.btnLead30m -> 30
                else -> return@addOnButtonCheckedListener
            }
            AppPreferences.setClassLeadMinutes(this, mins)
            getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("pref_class_reminder_enabled", true).apply()
            ReminderManager.setRemindersEnabled(this, true)
            refreshLeadTimesUI()
            syncSwitchStates()
            AlarmSyncManager.resyncAll(this)
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Class reminder set to $mins minutes before")
        }

        binding.toggleExamLeadPresets.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isHydratingUI || !isChecked) return@addOnButtonCheckedListener
            val mins = when (checkedId) {
                R.id.btnExamLead20m -> 20
                R.id.btnExamLead1h -> 60
                R.id.btnExamLead2h -> 120
                R.id.btnExamLeadOff -> -1
                else -> return@addOnButtonCheckedListener
            }
            AppPreferences.setExamReminderLeadMinutes(this, mins)
            refreshExamLeadTimeUI()
            com.duorhythm.app.scheduler.AssessmentAlarmScheduler.rescheduleAll(this)
            val toastMsg = if (mins == -1) {
                "Exam reminders turned off for timed exams"
            } else {
                val label = com.duorhythm.app.scheduler.AssessmentAlarmScheduler.formatExamLeadTimeLabel(mins)
                "Exam reminder set to $label before"
            }
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, toastMsg)
        }
    
        binding.rowDailyBriefings.setOnClickListener {
            binding.switchDailyBriefings.toggle()
        }
        binding.rowClassAlarms.setOnClickListener {
            binding.switchClassAlarms.toggle()
        }
        binding.rowClassDnd.setOnClickListener {
            binding.switchClassDnd.toggle()
        }
        binding.rowAutoRestoreGeneral.setOnClickListener {
            binding.switchAutoRestoreGeneral.toggle()
        }
        binding.rowShowCourseProgress.setOnClickListener {
            binding.switchShowCourseProgress.toggle()
        }
        binding.rowExamReminders.setOnClickListener {
            binding.switchExamReminders.toggle()
        }
        binding.rowExamOverrideClasses.setOnClickListener {
            binding.switchExamOverrideClasses.toggle()
        }
        binding.rowExamWeekPause.setOnClickListener {
            binding.switchExamWeekPause.toggle()
        }
        binding.rowSubscriptionAlerts.setOnClickListener {
            binding.switchSubscriptionAlerts.toggle()
        }
        binding.rowAutoSmsDetection.setOnClickListener {
            binding.switchAutoSmsDetection.toggle()
        }
        binding.rowWorkPortal.setOnClickListener {
            binding.switchWorkPortal.toggle()
        }
        binding.rowWalletBiometric.setOnClickListener {
            binding.switchWalletBiometric.toggle()
        }

        binding.btnTestNotificationNow.setOnClickListener {
            com.duorhythm.app.util.NotificationHelper.showUnifiedDailyBriefing(this, isEveningReview = false, isManualTest = true)
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Morning Briefing Fired! Pull down notification shade.")
        }
        binding.btnTestNotificationNow.setOnLongClickListener {
            com.duorhythm.app.util.NotificationHelper.showUnifiedDailyBriefing(this, isEveningReview = true, isManualTest = true)
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Evening Review (Tomorrow's Preview) Fired!")
            true
        }

        AnimationUtils.attachTactileFeedback(
            binding.btnTestNotificationNow,
            binding.btnCreateBackup,
            binding.btnImportBackup,
            binding.btnResetAppData,
            binding.btnLoadDemoData,
            binding.btnOpenAboutModal,
            binding.btnCheckUpdatesTop,
            binding.btnViewWhatsNewManual,
            binding.cardSystemUpdateEngine,
            binding.cardAboutHub,
            binding.cardAboutGithub,
            binding.cardAboutTelegram,
            binding.cardAboutBlog,
            binding.rowClassLeadTime,
            binding.rowClientLeadTime,
            binding.rowExportHistory
        )
    }

    private fun updateBackupUI() {
        val lastBackup = BackupService.getLastBackupTimestamp(this)
        binding.tvLastBackupStatus.text = "Last Backup: $lastBackup"
    }

    private fun openExternalUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
        } catch (_: Exception) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Could not open link: $url")
        }
    }

    private fun syncSwitchStates() {
        val backupPrefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)

        // Include Attachments in Backup
        binding.switchIncludeAttachments.setOnCheckedChangeListener(null)
        binding.switchIncludeAttachments.isChecked = backupPrefs.getBoolean("pref_backup_include_attachments", false)
        binding.switchIncludeAttachments.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            backupPrefs.edit().putBoolean("pref_backup_include_attachments", isChecked).apply()
        }

        // Card 1: Preferences / General - Daily Briefings
        binding.switchDailyBriefings.setOnCheckedChangeListener(null)
        val briefingsEnabled = SmartAutomationManager.isSmartBriefingsEnabled(this)
        binding.switchDailyBriefings.isChecked = briefingsEnabled
        binding.layoutBriefingTimes.visibility = if (briefingsEnabled) View.VISIBLE else View.GONE
        binding.tvMorningBriefingTime.text = AppPreferences.getMorningBriefingTime(this)
        binding.tvEveningBriefingTime.text = AppPreferences.getEveningBriefingTime(this)
        binding.switchDailyBriefings.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            SmartAutomationManager.setSmartBriefingsEnabled(this, isChecked)
            binding.layoutBriefingTimes.visibility = if (isChecked) View.VISIBLE else View.GONE
            BriefingAlarmScheduler.resyncBriefings(this)
            refreshMasterNotificationTriState()
            val msg = if (isChecked) "Daily briefings enabled" else "Daily briefings disabled"
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
        }

        binding.rowMorningBriefing.setOnClickListener {
            showTimePickerDialog(isMorning = true)
        }
        binding.rowEveningBriefing.setOnClickListener {
            showTimePickerDialog(isMorning = false)
        }

        // Card 2: Academic - Auto-link Attendance
        refreshAutoTrackAttendanceUI()

        // Card 2: Academic - Class & Exam Alarms
        binding.switchClassAlarms.setOnCheckedChangeListener(null)
        binding.switchClassAlarms.isChecked = ReminderManager.isRemindersEnabled(this)
        binding.switchClassAlarms.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            ReminderManager.setRemindersEnabled(this, isChecked)
            AlarmSyncManager.resyncAll(this)
            refreshMasterNotificationTriState()
            val msg = if (isChecked) "Class alarms enabled" else "Class alarms disabled"
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
        }

        // Card 2: Academic - Auto-Silent During Classes (DND)
        binding.switchClassDnd.setOnCheckedChangeListener(null)
        val isDnd = backupPrefs.getBoolean("pref_class_dnd_enabled", SmartAutomationManager.isAutoSilentClassesEnabled(this))
        binding.switchClassDnd.isChecked = isDnd
        binding.switchClassDnd.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            backupPrefs.edit().putBoolean("pref_class_dnd_enabled", isChecked).apply()
            if (isChecked) {
                com.duorhythm.app.util.ClassSessionNotificationManager.checkAndPromptDndPermission(this)
            }
            SmartAutomationManager.setAutoSilentClassesEnabled(this, isChecked)
            AlarmSyncManager.resyncAll(this)
            val msg = if (isChecked) "Auto-silent during classes activated" else "Auto-silent disabled"
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
        }

        // Card 2: Academic - Restore General Mode After Class
        binding.switchAutoRestoreGeneral.setOnCheckedChangeListener(null)
        binding.switchAutoRestoreGeneral.isChecked = SmartAutomationManager.isAutoRestoreGeneralAfterClassEnabled(this)
        binding.switchAutoRestoreGeneral.setOnCheckedChangeListener { _, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            SmartAutomationManager.setAutoRestoreGeneralAfterClassEnabled(this, isChecked)
            val msg = if (isChecked) "Phone will return to General mode after class" else "Phone will stay in Silent mode after class"
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
        }

        // Card 2: Academic - Show Course Progress Bar
        binding.switchShowCourseProgress.setOnCheckedChangeListener(null)
        val showCourseProgress = backupPrefs.getBoolean("show_course_progress_bar", false)
        binding.switchShowCourseProgress.isChecked = showCourseProgress
        binding.switchShowCourseProgress.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                backupPrefs.edit().putBoolean("show_course_progress_bar", isChecked).apply()
            }
        }

        // Card 2: Academic - Exam & Quiz Reminders (Opt-in)
        binding.switchExamReminders.setOnCheckedChangeListener(null)
        val duoPrefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        val examReminders = duoPrefs.getBoolean("pref_exam_reminders_enabled", true)
        binding.switchExamReminders.isChecked = examReminders

        fun refreshDefaultExamTimeUI() {
            val label = com.duorhythm.app.scheduler.AssessmentAlarmScheduler.formatDefaultExamTimeLabel(this)
            binding.tvDefaultExamTimeBadge.text = label
            binding.tvDefaultExamTimeSubtitle.text = if (label == "OFF") {
                "Disabled for untimed exams (only exams with a set time alert)"
            } else {
                "Clock time used only when an exam has no specific time"
            }
            val isMasterEnabled = binding.switchExamReminders.isChecked
            val alphaVal = if (isMasterEnabled) 1.0f else 0.4f
            binding.rowDefaultExamTime.alpha = alphaVal
            binding.rowDefaultExamTime.isEnabled = isMasterEnabled
        }
        refreshDefaultExamTimeUI()
        refreshExamLeadTimeUI()

        binding.rowDefaultExamTime.setOnClickListener {
            if (!binding.switchExamReminders.isChecked) return@setOnClickListener
            val currentPair = com.duorhythm.app.scheduler.AssessmentAlarmScheduler.getDefaultExamReminderTime(this) ?: Pair(9, 0)
            val picker = android.app.TimePickerDialog(
                this,
                { _, hourOfDay, minute ->
                    com.duorhythm.app.scheduler.AssessmentAlarmScheduler.setDefaultExamReminderTime(this, hourOfDay, minute)
                    refreshDefaultExamTimeUI()
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Default exam reminder time set to ${com.duorhythm.app.scheduler.AssessmentAlarmScheduler.formatDefaultExamTimeLabel(this)}")
                },
                currentPair.first,
                currentPair.second,
                false
            )
            picker.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "Turn Off") { _, _ ->
                com.duorhythm.app.scheduler.AssessmentAlarmScheduler.setDefaultExamReminderTime(this, -1, 0)
                refreshDefaultExamTimeUI()
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Untimed exam reminders turned off")
            }
            picker.show()
        }

        binding.switchExamReminders.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                duoPrefs.edit().putBoolean("pref_exam_reminders_enabled", isChecked).apply()
                backupPrefs.edit().putBoolean("pref_exam_reminders_enabled", isChecked).apply()
                refreshDefaultExamTimeUI()
                refreshExamLeadTimeUI()
                com.duorhythm.app.scheduler.AssessmentAlarmScheduler.rescheduleAll(this)
                refreshMasterNotificationTriState()
            }
        }

        // Card 2: Academic - Smart Exam-vs-Class Override (Tier 1 & Tier 2)
        binding.switchExamOverrideClasses.setOnCheckedChangeListener(null)
        binding.switchExamOverrideClasses.isChecked = SmartAutomationManager.isExamClassOverrideEnabled(this)
        binding.switchExamOverrideClasses.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                SmartAutomationManager.setExamClassOverrideEnabled(this, isChecked)
                AlarmSyncManager.resyncAll(this)
                com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(this)
                val msg = if (isChecked) {
                    "Smart Exam-vs-Class override enabled"
                } else {
                    "Smart Exam-vs-Class override disabled"
                }
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
            }
        }

        // Card 2: Academic - Exam Week Class Pause (Tier 3)
        val activeProfileId = dbHelper.getActiveProfileId()
        fun refreshExamWeekPauseUI() {
            val cfg = SmartAutomationManager.getMultiDayBreakConfig(this, activeProfileId)
            val reasonLabel = when (cfg.reason) {
                SmartAutomationManager.BREAK_REASON_VACATION -> "Vacation / Break"
                SmartAutomationManager.BREAK_REASON_PERSONAL_LEAVE -> "Personal Leave"
                else -> "Exam Prep"
            }
            binding.tvExamWeekPauseSubtitle.text = when {
                cfg.isActive && cfg.endDate.isNotBlank() -> "$reasonLabel active through ${cfg.endDate}"
                cfg.isActive -> "$reasonLabel active until turned off"
                else -> "Off • Pause all regular class alarms through an optional end date"
            }
        }
        binding.switchExamWeekPause.setOnCheckedChangeListener(null)
        binding.switchExamWeekPause.isChecked = SmartAutomationManager.isExamWeekPauseEnabled(this, activeProfileId)
        refreshExamWeekPauseUI()
        binding.switchExamWeekPause.setOnCheckedChangeListener { _, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            if (isChecked) {
                SmartAutomationManager.setExamWeekPause(this, activeProfileId, true, "")
                refreshExamWeekPauseUI()
                AlarmSyncManager.resyncAll(this)
                com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(this)
                val cal = java.util.Calendar.getInstance().apply {
                    add(java.util.Calendar.DAY_OF_YEAR, 6)
                }
                val dpd = android.app.DatePickerDialog(
                    this,
                    { _, year, month, dayOfMonth ->
                        val chosen = java.util.Calendar.getInstance().apply { set(year, month, dayOfMonth) }
                        val endStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(chosen.time)
                        SmartAutomationManager.setExamWeekPause(this, activeProfileId, true, endStr)
                        refreshExamWeekPauseUI()
                        AlarmSyncManager.resyncAll(this)
                        com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(this)
                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Exam Week class pause active until $endStr")
                    },
                    cal.get(java.util.Calendar.YEAR),
                    cal.get(java.util.Calendar.MONTH),
                    cal.get(java.util.Calendar.DAY_OF_MONTH)
                )
                dpd.setTitle("Optional Exam Week End Date")
                dpd.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, "No End Date") { _, _ ->
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Exam Week class pause activated")
                }
                dpd.show()
            } else {
                SmartAutomationManager.setExamWeekPause(this, activeProfileId, false, "")
                refreshExamWeekPauseUI()
                AlarmSyncManager.resyncAll(this)
                com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(this)
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Exam Week class pause disabled")
            }
        }

        
        // Card 2: Academic - Task & Goal Deadline Alerts
        binding.switchTaskReminders.setOnCheckedChangeListener(null)
        val taskRemEnabled = duoPrefs.getBoolean("pref_task_reminders_enabled", true)
        binding.switchTaskReminders.isChecked = taskRemEnabled
        binding.switchTaskReminders.setOnCheckedChangeListener { _, isChecked ->
            if (!isHydratingUI) {
                duoPrefs.edit().putBoolean("pref_task_reminders_enabled", isChecked).apply()
                com.duorhythm.app.scheduler.TaskAlarmScheduler.resyncAllTaskReminders(this)
                refreshMasterNotificationTriState()
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, if (isChecked) "Task & goal alerts enabled" else "Task & goal alerts disabled")
            }
        }
    
        // Card 3: Financial - Show Running Balance
        refreshShowRunningBalanceUI()
        refreshShowBalanceTrailUI()

        // Card 3: Financial - Subscription Renewal Alerts
        binding.switchSubscriptionAlerts.setOnCheckedChangeListener(null)
        binding.switchSubscriptionAlerts.isChecked = SmartAutomationManager.isSubscriptionAlertsEnabled(this)
        binding.switchSubscriptionAlerts.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            SmartAutomationManager.setSubscriptionAlertsEnabled(this, isChecked)
            refreshMasterNotificationTriState()
            val msg = if (isChecked) "Subscription alerts & auto-log enabled" else "Subscription alerts disabled"
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
        }

        // Card 3: Financial - Auto SMS & Notification Expense Detection
        binding.switchAutoSmsDetection.setOnCheckedChangeListener(null)
        binding.switchAutoSmsDetection.isChecked = SmartAutomationManager.isExpenseDetectionEnabled(this)
        binding.switchAutoSmsDetection.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            if (isChecked && !SmartAutomationManager.isNotificationListenerEnabled(this)) {
                PermissionRationaleDialogs.showNotificationListenerRationale(this)
            }
            SmartAutomationManager.setExpenseDetectionEnabled(this, isChecked)
            val msg = if (isChecked) "Smart expense detection activated" else "Smart expense detection disabled"
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
        }

        // Card 4: Work - Work Portal Module & Client Deadline Alerts
        val isWorkEnabled = dbHelper.isWorkPortalEnabled()
        binding.switchWorkPortal.setOnCheckedChangeListener(null)
        binding.switchWorkPortal.isChecked = isWorkEnabled
        binding.rowClientLeadTime.visibility = if (isWorkEnabled) View.VISIBLE else View.GONE
        binding.switchWorkPortal.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            dbHelper.setWorkPortalEnabled(isChecked)
            binding.rowClientLeadTime.visibility = if (isChecked) View.VISIBLE else View.GONE
            val msg = if (isChecked) "Work Portal module enabled" else "Work Portal disabled (Student Mode only)"
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, msg)
        }

        // Card 5: Security - Wallet Biometric Lock
        binding.switchWalletBiometric.setOnCheckedChangeListener(null)
        binding.switchWalletBiometric.isChecked = AppPreferences.isWalletBiometricLocked(this)
        binding.switchWalletBiometric.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isHydratingUI) return@setOnCheckedChangeListener
            if (isChecked) {
                DuoRhythmSecurityManager.authenticate(
                    this,
                    title = "Verify Identity",
                    subtitle = "Confirm credentials to lock wallet",
                    onSuccess = {
                        AppPreferences.setWalletBiometricLocked(this, true)
                        backupPrefs.edit().putBoolean("pref_wallet_biometric_locked", true).apply()
                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Wallet Biometric Lock Activated")
                    },
                    onError = { err ->
                        binding.switchWalletBiometric.isChecked = false
                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Lock not enabled: $err")
                    }
                )
            } else {
                AppPreferences.setWalletBiometricLocked(this, false)
                backupPrefs.edit().putBoolean("pref_wallet_biometric_locked", false).apply()
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Wallet Biometric Lock Disabled")
            }
        }
        refreshMasterNotificationTriState()
    }

    private fun setupBackupSnapshotsView() {
        binding.rvBackupSnapshots.layoutManager = LinearLayoutManager(this)
        loadSavedSnapshots()

        binding.btnRefreshSnapshots.setOnClickListener {
            loadSavedSnapshots()
        }

        binding.btnCleanupBackups.setOnClickListener {
            showCleanupBackupsDialog()
        }

        binding.btnCreateBackup.setOnClickListener {
            val saved = BackupSnapshotHelper.createInstantSnapshot(this, isAuto = false)
            updateBackupUI()
            loadSavedSnapshots()
            if (saved) {
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                    this,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_COMPLETED,
                    "💾"
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.success(
                    this,
                    com.duorhythm.app.util.MicroCopyPool.get(
                        this,
                        com.duorhythm.app.util.MicroCopyPool.Slot.BACKUP_SAVED
                    )
                )
            } else {
                com.duorhythm.app.ui.custom.DuoAlertBanner.error(this, "Failed to save local backup snapshot.")
            }
        }
    }

    private fun requestMediaStoreDeletePermission(uris: List<Uri>) {
        if (uris.isEmpty()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pendingIntent = MediaStore.createDeleteRequest(contentResolver, uris)
                deletePermissionLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
            } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                try {
                    contentResolver.delete(uris.first(), null, null)
                    updateBackupUI()
                    loadSavedSnapshots()
                } catch (rse: RecoverableSecurityException) {
                    val sender = rse.userAction.actionIntent.intentSender
                    deletePermissionLauncher.launch(IntentSenderRequest.Builder(sender).build())
                }
            } else {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Could not delete selected backup files.")
            }
        } catch (e: Exception) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Permission prompt failed: ${e.message ?: "Unable to delete"}")
        }
    }

    private fun showCleanupBackupsDialog() {
        val excessAuto = BackupSnapshotHelper.getExcessAutoBackupCount(this, BackupSnapshotHelper.MAX_AUTO_SNAPSHOTS)
        val legacyBackups = BackupSnapshotHelper.getLegacyRootBackups(this)
        val legacyBytes = legacyBackups.sumOf { it.sizeBytes }
        val legacySizeLabel = BackupSnapshotHelper.formatSize(legacyBytes)

        if (excessAuto == 0 && legacyBackups.isEmpty()) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(
                this,
                "Already clean — keeping latest ${BackupSnapshotHelper.MAX_AUTO_SNAPSHOTS} auto backups."
            )
            return
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padH = (20 * resources.displayMetrics.density).toInt()
            val padV = (12 * resources.displayMetrics.density).toInt()
            setPadding(padH, padV, padH, 0)
        }
        val summaryText = TextView(this).apply {
            text = if (excessAuto > 0) {
                "Remove $excessAuto old automatic backup${if (excessAuto == 1) "" else "s"} (keeps latest ${BackupSnapshotHelper.MAX_AUTO_SNAPSHOTS}). Manual backups are never deleted automatically."
            } else {
                "Auto backups are already within the latest ${BackupSnapshotHelper.MAX_AUTO_SNAPSHOTS} limit."
            }
            setTextColor(androidx.core.content.ContextCompat.getColor(this@SettingsActivity, R.color.text_secondary_slate))
            textSize = 13.5f
        }
        container.addView(summaryText)

        val cbIncludeLegacy = if (legacyBackups.isNotEmpty()) {
            CheckBox(this).apply {
                text = "Also remove ${legacyBackups.size} legacy root backup${if (legacyBackups.size == 1) "" else "s"} ($legacySizeLabel)"
                isChecked = false
                setTextColor(Color.parseColor("#FCD34D"))
                buttonTintList = ColorStateList.valueOf(Color.parseColor("#F59E0B"))
                val top = (12 * resources.displayMetrics.density).toInt()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = top }
            }.also { container.addView(it) }
        } else {
            null
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Clean Up Old Backups")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clean Up") { _, _ ->
                val autoSummary = BackupSnapshotHelper.pruneAutoSnapshots(this, BackupSnapshotHelper.MAX_AUTO_SNAPSHOTS)
                val legacySummary = if (cbIncludeLegacy?.isChecked == true) {
                    BackupSnapshotHelper.cleanupLegacyRootBackups(this)
                } else {
                    BackupSnapshotHelper.CleanupSummary(0, emptyList(), 0)
                }
                val totalDeleted = autoSummary.deletedCount + legacySummary.deletedCount
                val totalFailed = autoSummary.failedCount + legacySummary.failedCount
                val permissionUris = (autoSummary.skippedUris + legacySummary.skippedUris).distinct()

                updateBackupUI()
                loadSavedSnapshots()

                if (permissionUris.isNotEmpty()) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(
                        this,
                        "Deleted $totalDeleted • Requesting permission for ${permissionUris.size} older file${if (permissionUris.size == 1) "" else "s"}."
                    )
                    requestMediaStoreDeletePermission(permissionUris)
                } else if (totalDeleted > 0) {
                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                        this,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                        "🗑️"
                    )
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(
                        this,
                        "Cleaned up $totalDeleted old backup${if (totalDeleted == 1) "" else "s"}."
                    )
                } else if (totalFailed > 0) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Could not remove old backups.")
                } else {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "No old backups needed cleanup.")
                }
            }
            .show()
    }

    private fun loadSavedSnapshots() {
        val snapshots = BackupSnapshotHelper.listAvailableSnapshots(this)
        if (snapshots.isEmpty()) {
            binding.rvBackupSnapshots.visibility = View.GONE
            binding.tvEmptySnapshots.visibility = View.VISIBLE
            binding.tvEmptySnapshots.setState(
                iconRes = R.drawable.ic_backup,
                title = com.duorhythm.app.util.MicroCopyPool.get(this, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_SNAPSHOTS_TITLE),
                subtitle = com.duorhythm.app.util.MicroCopyPool.get(this, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_SNAPSHOTS_SUBTITLE),
                actionText = "+ Create Backup"
            ) {
                binding.btnCreateBackup.performClick()
            }
            binding.tvEmptySnapshots.setAccentColor(Color.parseColor("#10B981"))
        } else {
            binding.rvBackupSnapshots.visibility = View.VISIBLE
            binding.tvEmptySnapshots.visibility = View.GONE

            binding.rvBackupSnapshots.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val v = LayoutInflater.from(parent.context).inflate(R.layout.item_backup_snapshot, parent, false)
                    return object : RecyclerView.ViewHolder(v) {}
                }

                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val item = snapshots[position]
                    val v = holder.itemView

                    v.findViewById<TextView>(R.id.tvSnapshotTitle).text = item.displayName
                    v.findViewById<TextView>(R.id.tvSnapshotDate).text = "${item.formattedDate} • ${item.sizeFormatted} • ${item.locationLabel}"

                    val tvBadge = v.findViewById<TextView>(R.id.tvSnapshotBadge)
                    val icon = v.findViewById<ImageView>(R.id.ivSnapshotType)
                    when (item.category) {
                        BackupSnapshotHelper.CATEGORY_AUTO -> {
                            tvBadge?.text = "AUTO"
                            tvBadge?.setTextColor(androidx.core.content.ContextCompat.getColor(this@SettingsActivity, R.color.accent_cyan_primary))
                            tvBadge?.setBackgroundResource(R.drawable.bg_version_pill_outline)
                            icon.setImageResource(R.drawable.ic_schedule)
                            icon.imageTintList = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(this@SettingsActivity, R.color.accent_cyan_primary))
                        }
                        BackupSnapshotHelper.CATEGORY_LEGACY -> {
                            tvBadge?.text = "LEGACY"
                            tvBadge?.setTextColor(androidx.core.content.ContextCompat.getColor(this@SettingsActivity, R.color.accent_amber_exam))
                            tvBadge?.setBackgroundResource(R.drawable.bg_status_pill_amber)
                            icon.setImageResource(R.drawable.ic_history)
                            icon.imageTintList = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(this@SettingsActivity, R.color.accent_amber_exam))
                        }
                        else -> {
                            tvBadge?.text = "MANUAL"
                            tvBadge?.setTextColor(androidx.core.content.ContextCompat.getColor(this@SettingsActivity, R.color.accent_emerald_work))
                            tvBadge?.setBackgroundResource(R.drawable.bg_status_pill_emerald)
                            icon.setImageResource(R.drawable.ic_save)
                            icon.imageTintList = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(this@SettingsActivity, R.color.accent_emerald_work))
                        }
                    }

                    // 1-Tap Direct Restore Action
                    v.findViewById<View>(R.id.btnRestoreSnapshot).setOnClickListener {
                        androidx.appcompat.app.AlertDialog.Builder(this@SettingsActivity)
                            .setTitle("Restore Database Snapshot?")
                            .setMessage("Are you sure you want to restore the snapshot from ${item.formattedDate}? Current unsaved changes will be replaced.")
                            .setPositiveButton("Restore") { _, _ ->
                                val success = BackupSnapshotHelper.restoreSnapshot(this@SettingsActivity, item)
                                if (success) {
                                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this@SettingsActivity, "Database restored successfully!")
                                    recreate() // Reload activity with restored data
                                } else {
                                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this@SettingsActivity, "Failed to parse snapshot file.")
                                }
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }

                    // Export / Share Snapshot Action
                    v.findViewById<View>(R.id.btnShareSnapshot)?.setOnClickListener {
                        try {
                            val shareIntent = BackupService.shareBackup(this@SettingsActivity, item)
                            startActivity(Intent.createChooser(shareIntent, "Export Snapshot"))
                        } catch (e: Exception) {
                            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this@SettingsActivity, "Failed to share snapshot: ${e.message}")
                        }
                    }

                    // Delete Action with Confirmation Dialog & Accurate Scoped Storage Feedback
                    v.findViewById<View>(R.id.btnDeleteSnapshot).setOnClickListener {
                        androidx.appcompat.app.AlertDialog.Builder(this@SettingsActivity)
                            .setTitle("Delete Backup Snapshot?")
                            .setMessage("Permanently delete snapshot (${item.formattedDate}) and its matching export from ${item.locationLabel}?")
                            .setPositiveButton("Delete") { _, _ ->
                                when (val result = BackupSnapshotHelper.deleteSnapshotDetailed(this@SettingsActivity, item)) {
                                    is BackupSnapshotHelper.SnapshotDeleteResult.Deleted -> {
                                        updateBackupUI()
                                        loadSavedSnapshots()
                                        com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                                            this@SettingsActivity,
                                            com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                                            "🗑️"
                                        )
                                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this@SettingsActivity, "Snapshot deleted.")
                                    }
                                    is BackupSnapshotHelper.SnapshotDeleteResult.NeedsPermission -> {
                                        updateBackupUI()
                                        loadSavedSnapshots()
                                        requestMediaStoreDeletePermission(result.uris)
                                    }
                                    is BackupSnapshotHelper.SnapshotDeleteResult.Failed -> {
                                        updateBackupUI()
                                        loadSavedSnapshots()
                                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this@SettingsActivity, "Could not delete snapshot.")
                                    }
                                }
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }

                override fun getItemCount(): Int = snapshots.size
            }
        }
    }


    private fun refreshMasterNotificationTriState() {
        val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        val states = listOf(
            SmartAutomationManager.isSmartBriefingsEnabled(this),
            ReminderManager.isRemindersEnabled(this),
            prefs.getBoolean("pref_exam_reminders_enabled", true),
            prefs.getBoolean("pref_task_reminders_enabled", true),
            SmartAutomationManager.isSubscriptionAlertsEnabled(this)
        )
        val activeCount = states.count { it }
        val totalCount = states.size

        val wasHydrating = isHydratingUI
        isHydratingUI = true
        try {
            binding.switchMasterNotifications.setOnCheckedChangeListener(null)
            when (activeCount) {
                totalCount -> {
                    binding.switchMasterNotifications.isChecked = true
                    binding.switchMasterNotifications.alpha = 1.0f
                    binding.badgeMasterNotifState.text = "ALL ACTIVE ($totalCount/$totalCount)"
                    binding.badgeMasterNotifState.setTextColor(Color.parseColor("#10B981"))
                    binding.tvMasterNotifSubtitle.text = "All 5 notification channels active • Tap to mute all"
                }
                0 -> {
                    binding.switchMasterNotifications.isChecked = false
                    binding.switchMasterNotifications.alpha = 1.0f
                    binding.badgeMasterNotifState.text = "ALL MUTED (0/$totalCount)"
                    binding.badgeMasterNotifState.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.text_tertiary_muted))
                    binding.tvMasterNotifSubtitle.text = "All notifications muted • Tap to activate all 5 channels"
                }
                else -> {
                    binding.switchMasterNotifications.isChecked = false
                    binding.switchMasterNotifications.alpha = 0.78f
                    binding.badgeMasterNotifState.text = "MIXED ($activeCount/$totalCount)"
                    binding.badgeMasterNotifState.setTextColor(Color.parseColor("#F59E0B"))
                    binding.tvMasterNotifSubtitle.text = "$activeCount of $totalCount channels active • Tap to enable all"
                }
            }
            binding.switchMasterNotifications.setOnCheckedChangeListener { _, isChecked ->
                if (isHydratingUI) return@setOnCheckedChangeListener
                applyMasterNotificationState(enableAll = isChecked)
            }
        } finally {
            isHydratingUI = wasHydrating
        }
    }

    private fun applyMasterNotificationState(enableAll: Boolean) {
        val prefs = getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("pref_exam_reminders_enabled", enableAll)
            .putBoolean("pref_task_reminders_enabled", enableAll)
            .apply()

        SmartAutomationManager.setSmartBriefingsEnabled(this, enableAll)
        ReminderManager.setRemindersEnabled(this, enableAll)
        SmartAutomationManager.setSubscriptionAlertsEnabled(this, enableAll)

        if (enableAll) {
            BriefingAlarmScheduler.resyncBriefings(this)
            refreshMasterNotificationTriState()
            AlarmSyncManager.resyncAll(this)
            com.duorhythm.app.scheduler.TaskAlarmScheduler.resyncAllTaskReminders(this)
            try {
                dbHelper.getAllExams().forEach { pair ->
                    val entity = database.entities.AssessmentEntity.fromSubjectWorkItem(
                        pair.first, pair.second.name, pair.second.code, pair.second.teacher
                    )
                    com.duorhythm.app.scheduler.AssessmentAlarmScheduler.scheduleAssessmentAlarms(this, entity)
                }
            } catch (_: Exception) {}
        } else {
            AlarmSyncManager.cancelAllClassLeadAlarms(this)
            com.duorhythm.app.scheduler.TaskAlarmScheduler.resyncAllTaskReminders(this)
            try {
                dbHelper.getAllExams().forEach { pair ->
                    com.duorhythm.app.scheduler.AssessmentAlarmScheduler.cancelAlarmsForAssessment(this, pair.first.id)
                }
            } catch (_: Exception) {}
        }

        isHydratingUI = true
        syncSwitchStates()
        isHydratingUI = false
        com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, if (enableAll) "All 5 notification channels enabled" else "All notification channels muted")
    }
    
}