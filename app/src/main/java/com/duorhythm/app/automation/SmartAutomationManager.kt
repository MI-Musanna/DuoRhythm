package com.duorhythm.app.automation

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.duorhythm.app.data.model.ClassScheduleItem
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.receiver.ClassDndReceiver
import com.duorhythm.app.receiver.DailyAutomationReceiver
import com.duorhythm.app.service.FinancialNotificationListenerService
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

object SmartAutomationManager {

    const val PREFS_NAME = "duorhythm_prefs"

    const val KEY_AUTO_SILENT_CLASSES = "key_auto_silent_classes"
    const val KEY_EXPENSE_DETECTION = "key_expense_detection"
    const val KEY_SMART_BRIEFINGS = "key_smart_briefings"
    const val KEY_SUBSCRIPTION_ALERTS = "key_subscription_alerts"
    const val KEY_EXAM_CLASS_OVERRIDE_ENABLED = "pref_exam_class_override_enabled"
    const val KEY_EXAM_WEEK_PAUSE_PREFIX = "pref_exam_week_pause_enabled_"
    const val KEY_EXAM_WEEK_PAUSE_END_PREFIX = "pref_exam_week_pause_end_date_"
    const val KEY_BREAK_START_PREFIX = "pref_break_start_date_"
    const val KEY_BREAK_END_PREFIX = "pref_break_end_date_"
    const val KEY_BREAK_REASON_PREFIX = "pref_break_reason_"
    const val KEY_BREAK_CUSTOM_LABEL_PREFIX = "pref_break_custom_label_"
    const val KEY_BREAK_SAVED_CUSTOM_REASONS_PREFIX = "pref_break_saved_custom_reasons_"
    const val KEY_SKIPPED_DATES_PREFIX = "pref_skipped_dates_"

    const val BREAK_REASON_VACATION = "VACATION"
    const val BREAK_REASON_EXAM_PREP = "EXAM_PREP"
    const val BREAK_REASON_PERSONAL_LEAVE = "PERSONAL_LEAVE"
    const val BREAK_REASON_CUSTOM = "CUSTOM"
    const val MAX_CUSTOM_BREAK_LABEL_LEN = 32
    const val MAX_SAVED_CUSTOM_REASONS = 5

    data class BreakPauseConfig(
        val isActive: Boolean,
        val startDate: String = "",
        val endDate: String = "",
        val reason: String = BREAK_REASON_VACATION,
        val customLabel: String? = null
    )

    enum class OverrideTier {
        NONE,
        HOLIDAY,
        TIER1_SLOT_OR_COURSE,
        TIER2_MAJOR_EXAM,
        TIER3_EXAM_WEEK,
        MULTI_DAY_BREAK,
        SUPPRESSED_SKIP_DAY
    }

    data class OverrideDecision(
        val isSuppressed: Boolean,
        val tier: OverrideTier,
        val reason: String = "",
        val matchingExams: List<database.entities.AssessmentEntity> = emptyList()
    )

    data class DayOverrideSummary(
        val tier: OverrideTier,
        val exams: List<database.entities.AssessmentEntity> = emptyList(),
        val suppressedClassIds: Set<Long> = emptySet(),
        val examWeekEndDate: String = ""
    )

    const val CHANNEL_EXPENSE_DETECTION = "duorhythm_expense_detection"
    const val CHANNEL_BRIEFINGS = "duorhythm_briefings_channel"
    const val CHANNEL_SUBSCRIPTIONS = "duorhythm_subscriptions_channel"
    const val CHANNEL_DND = "duorhythm_dnd_channel"

    const val REQUEST_CODE_MORNING = 31001
    const val REQUEST_CODE_EVENING = 31002
    const val REQUEST_CODE_SUBSCRIPTION = 31003

    fun init(context: Context) {
        createNotificationChannels(context)
        scheduleMorningBriefing(context)
        scheduleEveningBriefing(context)
        scheduleSubscriptionCheck(context)
        rescheduleAllClassDnd(context)
    }

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            // 1. Expense Detection Channel
            val expenseChannel = NotificationChannel(
                CHANNEL_EXPENSE_DETECTION,
                "Smart Expense Detection",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Interactive 1-tap logging prompts for bKash, Nagad, and bank transactions"
                enableLights(true)
                enableVibration(true)
            }
            nm.createNotificationChannel(expenseChannel)

            // 2. Morning & Evening Briefings
            val briefingChannel = NotificationChannel(
                CHANNEL_BRIEFINGS,
                "Daily Smart Briefings",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "8:00 AM class/task agenda and 10:00 PM daily expense summary"
            }
            nm.createNotificationChannel(briefingChannel)

            // 3. Subscriptions Countdown & Renewals
            val subChannel = NotificationChannel(
                CHANNEL_SUBSCRIPTIONS,
                "Subscription Renewals",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "24-48h advance renewal alerts and automatic recurring log confirmation"
                enableLights(true)
            }
            nm.createNotificationChannel(subChannel)

            // 4. Class DND status channel
            val dndChannel = NotificationChannel(
                CHANNEL_DND,
                "Lecture Silent Mode",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Status notifications when phone enters or leaves class silent mode"
            }
            nm.createNotificationChannel(dndChannel)
        }
    }

    // ==========================================
    // PERMISSION CHECKERS
    // ==========================================
    fun isNotificationListenerEnabled(context: Context): Boolean {
        val cn = ComponentName(context, FinancialNotificationListenerService::class.java)
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        return flat != null && flat.contains(cn.flattenToString())
    }

    fun isNotificationPolicyAccessGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            return nm?.isNotificationPolicyAccessGranted == true
        }
        return true
    }

    // ==========================================
    // PREFERENCE HELPERS
    // ==========================================
    fun isAutoSilentClassesEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_SILENT_CLASSES, true)
    }

    fun setAutoSilentClassesEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SILENT_CLASSES, enabled)
            .apply()

        if (enabled) {
            rescheduleAllClassDnd(context)
        } else {
            cancelAllClassDnd(context)
        }
    }

    fun isExpenseDetectionEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_EXPENSE_DETECTION, true)
    }

    fun setExpenseDetectionEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_EXPENSE_DETECTION, enabled)
            .apply()
    }

    fun isSmartBriefingsEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SMART_BRIEFINGS, true)
    }

    fun setSmartBriefingsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SMART_BRIEFINGS, enabled)
            .apply()

        if (enabled) {
            scheduleMorningBriefing(context)
            scheduleEveningBriefing(context)
        }
    }

    fun isSubscriptionAlertsEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SUBSCRIPTION_ALERTS, true)
    }

    fun setSubscriptionAlertsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SUBSCRIPTION_ALERTS, enabled)
            .apply()

        if (enabled) {
            scheduleSubscriptionCheck(context)
        }
    }

    // ==========================================
    // DAILY BRIEFING & SUBSCRIPTION SCHEDULERS
    // ==========================================
    fun scheduleMorningBriefing(context: Context) {
        com.duorhythm.app.scheduler.BriefingAlarmScheduler.scheduleMorningBriefing(context)
    }

    fun scheduleEveningBriefing(context: Context) {
        com.duorhythm.app.scheduler.BriefingAlarmScheduler.scheduleEveningBriefing(context)
    }

    fun scheduleSubscriptionCheck(context: Context) {
        // Neutralized: Subscription dues are consolidated in the 6:00 AM Daily Briefing, preventing duplicate 9:00 AM spam
    }

    private fun scheduleDailyAlarm(
        context: Context,
        action: String,
        hour: Int,
        minute: Int,
        requestCode: Int
    ) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }

        val intent = Intent(context, DailyAutomationReceiver::class.java).apply {
            this.action = action
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            }
        } catch (_: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        }
    }

    // ==========================================
    // CLASS SCHEDULE DND SCHEDULERS
    // ==========================================
    fun scheduleClassDndForClass(context: Context, item: ClassScheduleItem) {
        if (!isAutoSilentClassesEnabled(context)) return
        com.duorhythm.app.scheduler.ClassAlarmScheduler.scheduleClassAlarms(context, item)
    }

    fun cancelClassDndForClass(context: Context, classId: Long) {
        com.duorhythm.app.scheduler.ClassAlarmScheduler.cancelClassAlarms(context, classId)
    }

    fun rescheduleAllClassDnd(context: Context) {
        if (!isAutoSilentClassesEnabled(context)) return
        com.duorhythm.app.scheduler.ClassAlarmScheduler.rescheduleAll(context)
    }

    private fun cancelAllClassDnd(context: Context) {
        val db = DatabaseHelper.getInstance(context)
        val classes = db.getAllClasses()
        for (item in classes) {
            com.duorhythm.app.scheduler.ClassAlarmScheduler.cancelClassAlarms(context, item.id)
        }
    }

    private fun parseTime(timeStr: String): Pair<Int, Int>? {
        val clean = timeStr.trim()
        val formats = listOf("hh:mm a", "h:mm a", "HH:mm", "H:mm")
        for (fmt in formats) {
            try {
                val sdf = SimpleDateFormat(fmt, Locale.US)
                val d = sdf.parse(clean)
                if (d != null) {
                    val cal = Calendar.getInstance().apply { time = d }
                    return Pair(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
                }
            } catch (_: Exception) {}
        }
        return null
    }

    private fun calculateNextOccurrenceMs(dayOfWeek: Int, hourOfDay: Int, minute: Int): Long {
        val targetCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hourOfDay)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val targetCalendarDay = when (dayOfWeek) {
            1 -> Calendar.MONDAY
            2 -> Calendar.TUESDAY
            3 -> Calendar.WEDNESDAY
            4 -> Calendar.THURSDAY
            5 -> Calendar.FRIDAY
            6 -> Calendar.SATURDAY
            7 -> Calendar.SUNDAY
            else -> Calendar.MONDAY
        }

        val currentDayOfWeek = targetCal.get(Calendar.DAY_OF_WEEK)
        var daysUntil = targetCalendarDay - currentDayOfWeek
        if (daysUntil < 0 || (daysUntil == 0 && targetCal.timeInMillis <= System.currentTimeMillis())) {
            daysUntil += 7
        }
        targetCal.add(Calendar.DAY_OF_YEAR, daysUntil)
        return targetCal.timeInMillis
    }

    const val KEY_AUTO_RESTORE_GENERAL_AFTER_CLASS = "pref_auto_restore_general_after_class"

    fun isAutoRestoreGeneralAfterClassEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_RESTORE_GENERAL_AFTER_CLASS, true)
    }

    fun setAutoRestoreGeneralAfterClassEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_RESTORE_GENERAL_AFTER_CLASS, enabled)
            .apply()
    }

    // ==========================================
    // 3-TIER EXAM-VS-CLASS ALARM OVERRIDE
    // ==========================================
    fun isExamClassOverrideEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_EXAM_CLASS_OVERRIDE_ENABLED, true)
    }

    fun setExamClassOverrideEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_EXAM_CLASS_OVERRIDE_ENABLED, enabled)
            .apply()
    }

    fun getExamWeekPauseEndDate(context: Context, profileId: Long): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val breakEnd = prefs.getString("$KEY_BREAK_END_PREFIX$profileId", "")?.trim().orEmpty()
        if (breakEnd.isNotBlank()) return breakEnd
        return prefs.getString("$KEY_EXAM_WEEK_PAUSE_END_PREFIX$profileId", "")?.trim().orEmpty()
    }

    fun getBreakDisplayLabel(reason: String, customLabel: String?): String {
        val cleanCustom = customLabel?.trim()?.take(MAX_CUSTOM_BREAK_LABEL_LEN)?.takeIf { it.isNotEmpty() }
        return when (reason.trim().uppercase(Locale.US)) {
            BREAK_REASON_CUSTOM -> cleanCustom ?: "Break"
            BREAK_REASON_VACATION -> "Vacation / Break"
            BREAK_REASON_PERSONAL_LEAVE -> "Personal Leave"
            BREAK_REASON_EXAM_PREP -> "Exam Week Mode"
            else -> "Break"
        }
    }

    fun formatCompactBreakPillLabel(reason: String, customLabel: String?): String {
        val cleanCustom = customLabel?.trim()?.take(MAX_CUSTOM_BREAK_LABEL_LEN)?.takeIf { it.isNotEmpty() }
        return when (reason.trim().uppercase(Locale.US)) {
            BREAK_REASON_VACATION -> "Vacation • Edit"
            BREAK_REASON_PERSONAL_LEAVE -> "Leave • Edit"
            BREAK_REASON_EXAM_PREP -> "Exam Prep • Edit"
            BREAK_REASON_CUSTOM -> if (cleanCustom != null && cleanCustom.length <= 12) "$cleanCustom • Edit" else "Paused • Edit"
            else -> "Paused • Edit"
        }
    }

    fun getSavedCustomBreakReasons(context: Context, profileId: Long): List<String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("$KEY_BREAK_SAVED_CUSTOM_REASONS_PREFIX$profileId", null)
            ?.trim()
            .orEmpty()
        if (raw.isEmpty()) return emptyList()
        return try {
            val arr = org.json.JSONArray(raw)
            val result = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim().take(MAX_CUSTOM_BREAK_LABEL_LEN)
                if (item.isNotEmpty() && result.none { it.equals(item, ignoreCase = true) }) {
                    result.add(item)
                }
            }
            result.take(MAX_SAVED_CUSTOM_REASONS)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun deleteSavedCustomBreakReason(context: Context, profileId: Long, label: String) {
        val target = label.trim()
        if (target.isEmpty()) return
        val remaining = getSavedCustomBreakReasons(context, profileId)
            .filterNot { it.equals(target, ignoreCase = true) }
        val arr = org.json.JSONArray()
        remaining.forEach { arr.put(it) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$KEY_BREAK_SAVED_CUSTOM_REASONS_PREFIX$profileId", arr.toString())
            .apply()
    }

    private fun saveCustomReasonPreset(context: Context, profileId: Long, label: String) {
        val clean = label.trim().take(MAX_CUSTOM_BREAK_LABEL_LEN)
        if (clean.isEmpty()) return
        val existing = getSavedCustomBreakReasons(context, profileId)
            .filterNot { it.equals(clean, ignoreCase = true) }
        val updated = (listOf(clean) + existing).take(MAX_SAVED_CUSTOM_REASONS)
        val arr = org.json.JSONArray()
        updated.forEach { arr.put(it) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$KEY_BREAK_SAVED_CUSTOM_REASONS_PREFIX$profileId", arr.toString())
            .apply()
    }

    fun getMultiDayBreakConfig(
        context: Context,
        profileId: Long,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ): BreakPauseConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val breakStart = prefs.getString("$KEY_BREAK_START_PREFIX$profileId", "")?.trim().orEmpty()
        val breakEnd = prefs.getString("$KEY_BREAK_END_PREFIX$profileId", "")?.trim().orEmpty()
        val breakReason = prefs.getString("$KEY_BREAK_REASON_PREFIX$profileId", "")?.trim().orEmpty()
        val customLabel = prefs.getString("$KEY_BREAK_CUSTOM_LABEL_PREFIX$profileId", null)
            ?.trim()
            ?.take(MAX_CUSTOM_BREAK_LABEL_LEN)
            ?.takeIf { it.isNotEmpty() }
        val legacyEnabled = prefs.getBoolean("$KEY_EXAM_WEEK_PAUSE_PREFIX$profileId", false)
        val legacyEnd = prefs.getString("$KEY_EXAM_WEEK_PAUSE_END_PREFIX$profileId", "")?.trim().orEmpty()

        val hasBreak = legacyEnabled || breakEnd.isNotBlank() || breakReason.isNotBlank()
        if (!hasBreak) {
            return BreakPauseConfig(isActive = false)
        }

        val effectiveEnd = breakEnd.ifBlank { legacyEnd }
        if (effectiveEnd.isNotBlank() && todayStr > effectiveEnd) {
            // Auto-expire break/pause once configured end date has passed
            prefs.edit()
                .putBoolean("$KEY_EXAM_WEEK_PAUSE_PREFIX$profileId", false)
                .putString("$KEY_EXAM_WEEK_PAUSE_END_PREFIX$profileId", "")
                .remove("$KEY_BREAK_START_PREFIX$profileId")
                .remove("$KEY_BREAK_END_PREFIX$profileId")
                .remove("$KEY_BREAK_REASON_PREFIX$profileId")
                .remove("$KEY_BREAK_CUSTOM_LABEL_PREFIX$profileId")
                .apply()
            return BreakPauseConfig(isActive = false)
        }

        val resolvedReason = when (breakReason.uppercase(Locale.US)) {
            BREAK_REASON_VACATION -> BREAK_REASON_VACATION
            BREAK_REASON_PERSONAL_LEAVE -> BREAK_REASON_PERSONAL_LEAVE
            BREAK_REASON_CUSTOM -> BREAK_REASON_CUSTOM
            BREAK_REASON_EXAM_PREP -> BREAK_REASON_EXAM_PREP
            else -> BREAK_REASON_EXAM_PREP
        }
        return BreakPauseConfig(
            isActive = true,
            startDate = breakStart,
            endDate = effectiveEnd,
            reason = resolvedReason,
            customLabel = if (resolvedReason == BREAK_REASON_CUSTOM) customLabel else null
        )
    }

    fun isBreakActiveForDate(
        context: Context,
        profileId: Long,
        targetDateStr: String,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ): BreakPauseConfig {
        val cfg = getMultiDayBreakConfig(context, profileId, todayStr)
        if (!cfg.isActive) return cfg
        if (cfg.startDate.isNotBlank() && targetDateStr < cfg.startDate) {
            return cfg.copy(isActive = false)
        }
        if (cfg.endDate.isNotBlank() && targetDateStr > cfg.endDate) {
            return cfg.copy(isActive = false)
        }
        return cfg
    }

    fun setMultiDayBreak(
        context: Context,
        profileId: Long,
        enabled: Boolean,
        startDate: String = "",
        endDate: String = "",
        reason: String = BREAK_REASON_VACATION,
        customLabel: String? = null
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        if (enabled) {
            val cleanEnd = endDate.trim()
            val cleanStart = startDate.trim()
            val cleanReason = when (reason.trim().uppercase(Locale.US)) {
                BREAK_REASON_EXAM_PREP -> BREAK_REASON_EXAM_PREP
                BREAK_REASON_PERSONAL_LEAVE -> BREAK_REASON_PERSONAL_LEAVE
                BREAK_REASON_CUSTOM -> BREAK_REASON_CUSTOM
                else -> BREAK_REASON_VACATION
            }
            if (cleanReason == BREAK_REASON_CUSTOM) {
                val trimmedCustom = customLabel?.trim()?.take(MAX_CUSTOM_BREAK_LABEL_LEN).orEmpty()
                if (trimmedCustom.isEmpty()) {
                    return false
                }
                editor.putString("$KEY_BREAK_CUSTOM_LABEL_PREFIX$profileId", trimmedCustom)
                saveCustomReasonPreset(context, profileId, trimmedCustom)
            } else {
                editor.remove("$KEY_BREAK_CUSTOM_LABEL_PREFIX$profileId")
            }
            editor
                .putString("$KEY_BREAK_START_PREFIX$profileId", cleanStart)
                .putString("$KEY_BREAK_END_PREFIX$profileId", cleanEnd)
                .putString("$KEY_BREAK_REASON_PREFIX$profileId", cleanReason)
                .putBoolean("$KEY_EXAM_WEEK_PAUSE_PREFIX$profileId", true)
                .putString("$KEY_EXAM_WEEK_PAUSE_END_PREFIX$profileId", cleanEnd)
        } else {
            editor
                .remove("$KEY_BREAK_START_PREFIX$profileId")
                .remove("$KEY_BREAK_END_PREFIX$profileId")
                .remove("$KEY_BREAK_REASON_PREFIX$profileId")
                .remove("$KEY_BREAK_CUSTOM_LABEL_PREFIX$profileId")
                .putBoolean("$KEY_EXAM_WEEK_PAUSE_PREFIX$profileId", false)
                .putString("$KEY_EXAM_WEEK_PAUSE_END_PREFIX$profileId", "")
        }
        editor.apply()
        return true
    }

    fun isExamWeekPauseEnabled(
        context: Context,
        profileId: Long,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ): Boolean {
        return getMultiDayBreakConfig(context, profileId, todayStr).isActive
    }

    fun isExamWeekPauseActiveForDate(
        context: Context,
        profileId: Long,
        targetDateStr: String,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ): Boolean {
        return isBreakActiveForDate(context, profileId, targetDateStr, todayStr).isActive
    }

    fun setExamWeekPause(
        context: Context,
        profileId: Long,
        enabled: Boolean,
        endDate: String = ""
    ) {
        setMultiDayBreak(
            context = context,
            profileId = profileId,
            enabled = enabled,
            startDate = "",
            endDate = endDate,
            reason = BREAK_REASON_EXAM_PREP
        )
    }

    // ==========================================
    // PER-DATE SKIP DAY / STUDY LEAVE OVERRIDE
    // ==========================================
    private fun loadAndPruneSkippedDates(
        context: Context,
        profileId: Long,
        todayStr: String
    ): MutableSet<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "$KEY_SKIPPED_DATES_PREFIX$profileId"
        val rawSet = prefs.getStringSet(key, emptySet()) ?: emptySet()
        val cleaned = rawSet.map { it.trim() }
            .filter { it.isNotBlank() && it >= todayStr }
            .toMutableSet()
        if (cleaned.size != rawSet.size) {
            prefs.edit().putStringSet(key, HashSet(cleaned)).apply()
        }
        return cleaned
    }

    fun isDateSkipped(
        context: Context,
        profileId: Long,
        dateStr: String,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ): Boolean {
        val target = dateStr.trim()
        if (target.isBlank()) return false
        val validDates = loadAndPruneSkippedDates(context, profileId, todayStr)
        return target in validDates
    }

    fun setDateSkipped(
        context: Context,
        profileId: Long,
        dateStr: String,
        skipped: Boolean,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ) {
        val target = dateStr.trim()
        if (target.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "$KEY_SKIPPED_DATES_PREFIX$profileId"
        val updated = loadAndPruneSkippedDates(context, profileId, todayStr)
        if (skipped) {
            if (target >= todayStr) {
                updated.add(target)
            }
        } else {
            updated.remove(target)
        }
        prefs.edit().putStringSet(key, HashSet(updated)).apply()
    }

    internal fun isMajorExam(exam: database.entities.AssessmentEntity): Boolean {
        val t = exam.type.trim().uppercase(Locale.US)
        return t.contains("FINAL") ||
            t.contains("MIDTERM") ||
            t.contains("MID-TERM") ||
            t.contains("SEMESTER_FINAL") ||
            t.contains("TERM EXAM")
    }

    private fun normalizeSubjectBase(raw: String): String {
        return raw.substringBefore("(").trim().lowercase(Locale.US)
    }

    internal fun doesTier1ExamMatchClass(
        db: DatabaseHelper,
        exam: database.entities.AssessmentEntity,
        classItem: ClassScheduleItem
    ): Boolean {
        val classRaw = classItem.subjectName.trim().lowercase(Locale.US)
        val classBase = normalizeSubjectBase(classItem.subjectName)

        // 1. Course / Subject matching
        val course = if (exam.subjectId > 0L) db.getCourseById(exam.subjectId) else null
        val examSubName = exam.subjectName.ifBlank { course?.name ?: "" }.trim()
        val examSubLower = examSubName.lowercase(Locale.US)
        val examSubBase = normalizeSubjectBase(examSubName)
        val examCode = exam.courseCode.ifBlank { course?.code ?: "" }.trim().lowercase(Locale.US)

        if (examSubBase.isNotBlank() && classBase.isNotBlank()) {
            if (classRaw == examSubLower || classBase == examSubBase) return true
        }
        if (examCode.isNotBlank() && classRaw.contains(examCode)) {
            return true
        }
        if (examSubBase.isBlank() && classBase.isNotBlank()) {
            val titleLower = exam.title.trim().lowercase(Locale.US)
            if (titleLower == classBase || titleLower.startsWith("$classBase ")) {
                return true
            }
        }

        // 2. Time-slot overlap (+/- 30 min buffer)
        if (exam.time.isNotBlank()) {
            val examPair = parseTime(exam.time)
            val startPair = parseTime(classItem.startTime)
            val endPair = parseTime(classItem.endTime)
            if (examPair != null && startPair != null && endPair != null) {
                val examMin = examPair.first * 60 + examPair.second
                val startMin = startPair.first * 60 + startPair.second
                var endMin = endPair.first * 60 + endPair.second
                if (endMin < startMin) endMin += 24 * 60
                if (examMin in (startMin - 30)..(endMin + 30)) {
                    return true
                }
            }
        }
        return false
    }

    fun evaluateClassSuppression(
        context: Context,
        classItem: ClassScheduleItem,
        dateStr: String,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ): OverrideDecision {
        val profileId = if (classItem.profileId > 0L) {
            classItem.profileId
        } else {
            DatabaseHelper.getInstance(context).getActiveProfileId()
        }
        val resolved = EffectiveScheduleResolver.resolveDay(
            context = context,
            profileId = profileId,
            dateStr = dateStr,
            isoDayOfWeek = classItem.dayOfWeek,
            todayStr = todayStr,
            rawClassesOverride = listOf(classItem)
        )
        val tier = mapOverrideStateToTier(resolved.overrideState)
        val isSuppressed = resolved.activeClasses.isEmpty()
        return if (isSuppressed) {
            OverrideDecision(
                isSuppressed = true,
                tier = tier,
                reason = resolved.bannerTitle.ifBlank { resolved.bannerSubtitle },
                matchingExams = resolved.pendingExams
            )
        } else {
            OverrideDecision(
                isSuppressed = false,
                tier = OverrideTier.NONE,
                matchingExams = resolved.pendingExams
            )
        }
    }

    private fun mapOverrideStateToTier(state: DayOverrideState): OverrideTier {
        return when (state) {
            DayOverrideState.HOLIDAY -> OverrideTier.HOLIDAY
            DayOverrideState.SKIP_DAY -> OverrideTier.SUPPRESSED_SKIP_DAY
            DayOverrideState.MULTI_DAY_BREAK -> OverrideTier.MULTI_DAY_BREAK
            DayOverrideState.TIER3_EXAM_WEEK -> OverrideTier.TIER3_EXAM_WEEK
            DayOverrideState.TIER2_MAJOR_EXAM -> OverrideTier.TIER2_MAJOR_EXAM
            DayOverrideState.TIER1_SLOT_OR_COURSE -> OverrideTier.TIER1_SLOT_OR_COURSE
            DayOverrideState.NONE -> OverrideTier.NONE
        }
    }

    fun evaluateDayExamSummary(
        context: Context,
        profileId: Long,
        dateStr: String,
        classesForDay: List<ClassScheduleItem>,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ): DayOverrideSummary {
        val isoDay = classesForDay.firstOrNull()?.dayOfWeek ?: 1
        val resolved = EffectiveScheduleResolver.resolveDay(
            context = context,
            profileId = profileId,
            dateStr = dateStr,
            isoDayOfWeek = isoDay,
            todayStr = todayStr,
            rawClassesOverride = classesForDay
        )
        return DayOverrideSummary(
            tier = mapOverrideStateToTier(resolved.overrideState),
            exams = resolved.pendingExams,
            suppressedClassIds = resolved.suppressedClasses.map { it.id }.toSet(),
            examWeekEndDate = getExamWeekPauseEndDate(context, profileId)
        )
    }
}
