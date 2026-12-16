package com.duorhythm.app.automation

import android.content.Context
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.model.ClassScheduleItem
import database.entities.AssessmentEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class DayOverrideState {
    NONE,
    HOLIDAY,
    SKIP_DAY,
    MULTI_DAY_BREAK,
    TIER3_EXAM_WEEK,
    TIER2_MAJOR_EXAM,
    TIER1_SLOT_OR_COURSE
}

data class EffectiveDaySchedule(
    val dateStr: String,
    val isoDayOfWeek: Int,
    val activeClasses: List<ClassScheduleItem>,
    val suppressedClasses: List<ClassScheduleItem>,
    val pendingExams: List<AssessmentEntity>,
    val overrideState: DayOverrideState,
    val bannerTitle: String,
    val bannerSubtitle: String
)

data class ActiveBreakSummary(
    val isInActiveMultiDayBreak: Boolean,
    val startDate: String = "",
    val endDate: String = "",
    val reason: String = "",
    val overrideState: DayOverrideState = DayOverrideState.NONE,
    val bannerTitle: String = "",
    val bannerSubtitle: String = ""
)

/**
 * Single Source of Truth (SSOT) resolving effective classes for a given date & profile
 * across Briefings, Home AppWidgets, Home Dashboard, Schedule Tab, and Class/DND Alarms.
 */
object EffectiveScheduleResolver {

    fun calendarDayToIso(calDay: Int): Int {
        return when (calDay) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            Calendar.SUNDAY -> 7
            else -> 1
        }
    }

    fun parseTimeToMinutes(timeStr: String?): Int {
        if (timeStr.isNullOrBlank()) return -1
        return try {
            val regex = Regex("""(\d{1,2})[:.](\d{2})\s*([AaPp][Mm])?""")
            val match = regex.find(timeStr.trim()) ?: return -1
            var hour = match.groupValues[1].toIntOrNull() ?: return -1
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val ampm = match.groupValues[3].uppercase(Locale.US)
            if (ampm == "PM" && hour < 12) hour += 12
            if (ampm == "AM" && hour == 12) hour = 0
            hour * 60 + minute
        } catch (_: Exception) {
            -1
        }
    }

    fun resolveDay(
        context: Context,
        profileId: Long,
        dateStr: String,
        isoDayOfWeek: Int,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time),
        rawClassesOverride: List<ClassScheduleItem>? = null
    ): EffectiveDaySchedule {
        val db = DatabaseHelper.getInstance(context)
        val resolvedProfileId = if (profileId > 0L) profileId else db.getActiveProfileId()
        val resolvedIsoDay = if (isoDayOfWeek in 1..7) isoDayOfWeek else 1
        val cleanDate = dateStr.trim().ifBlank { todayStr }

        val rawClasses = rawClassesOverride ?: db.getClassesForIsoDay(resolvedProfileId, resolvedIsoDay)
        val pendingExams = try {
            db.getPendingExamsForDate(cleanDate, resolvedProfileId)
        } catch (_: Exception) {
            emptyList()
        }

        // Priority 1: Explicit Calendar Holiday
        val isHoliday = try {
            db.holidayDao.isHoliday(resolvedProfileId, cleanDate)
        } catch (_: Exception) {
            false
        }
        if (isHoliday) {
            return EffectiveDaySchedule(
                dateStr = cleanDate,
                isoDayOfWeek = resolvedIsoDay,
                activeClasses = emptyList(),
                suppressedClasses = rawClasses,
                pendingExams = pendingExams,
                overrideState = DayOverrideState.HOLIDAY,
                bannerTitle = "Holiday • No Classes",
                bannerSubtitle = "Regular classes suspended for holiday"
            )
        }

        // Priority 2: 1-Tap Skip Day / Study Leave
        if (SmartAutomationManager.isDateSkipped(context, resolvedProfileId, cleanDate, todayStr)) {
            return EffectiveDaySchedule(
                dateStr = cleanDate,
                isoDayOfWeek = resolvedIsoDay,
                activeClasses = emptyList(),
                suppressedClasses = rawClasses,
                pendingExams = pendingExams,
                overrideState = DayOverrideState.SKIP_DAY,
                bannerTitle = "Study Leave / Day Off",
                bannerSubtitle = "Today's regular classes are muted"
            )
        }

        // Priority 3: Multi-Day Break / Vacation / Exam Week Mode
        val breakCfg = SmartAutomationManager.isBreakActiveForDate(context, resolvedProfileId, cleanDate, todayStr)
        if (breakCfg.isActive) {
            val endDate = breakCfg.endDate
            return when (breakCfg.reason) {
                SmartAutomationManager.BREAK_REASON_VACATION -> EffectiveDaySchedule(
                    dateStr = cleanDate,
                    isoDayOfWeek = resolvedIsoDay,
                    activeClasses = emptyList(),
                    suppressedClasses = rawClasses,
                    pendingExams = pendingExams,
                    overrideState = DayOverrideState.MULTI_DAY_BREAK,
                    bannerTitle = "Vacation / Break",
                    bannerSubtitle = if (endDate.isNotBlank()) "Classes paused through $endDate" else "Classes paused for Vacation / Break"
                )
                SmartAutomationManager.BREAK_REASON_PERSONAL_LEAVE -> EffectiveDaySchedule(
                    dateStr = cleanDate,
                    isoDayOfWeek = resolvedIsoDay,
                    activeClasses = emptyList(),
                    suppressedClasses = rawClasses,
                    pendingExams = pendingExams,
                    overrideState = DayOverrideState.MULTI_DAY_BREAK,
                    bannerTitle = "Personal Leave",
                    bannerSubtitle = if (endDate.isNotBlank()) "Classes paused through $endDate" else "Classes paused for Personal Leave"
                )
                else -> EffectiveDaySchedule(
                    dateStr = cleanDate,
                    isoDayOfWeek = resolvedIsoDay,
                    activeClasses = emptyList(),
                    suppressedClasses = rawClasses,
                    pendingExams = pendingExams,
                    overrideState = DayOverrideState.TIER3_EXAM_WEEK,
                    bannerTitle = "Exam Week Mode",
                    bannerSubtitle = if (endDate.isNotBlank()) "Regular classes paused through $endDate" else "Regular classes paused for exam preparation"
                )
            }
        }

        // Priorities 4 & 5: Exam-vs-Class Override (if enabled)
        if (SmartAutomationManager.isExamClassOverrideEnabled(context) && pendingExams.isNotEmpty()) {
            // Priority 4: Tier 2 Major Exam (Midterm / Final / SEMESTER_FINAL)
            val majorExams = pendingExams.filter { SmartAutomationManager.isMajorExam(it) }
            if (majorExams.isNotEmpty()) {
                val leadExam = majorExams.first()
                val examTitle = leadExam.title.ifBlank { leadExam.subjectName.ifBlank { leadExam.type } }
                return EffectiveDaySchedule(
                    dateStr = cleanDate,
                    isoDayOfWeek = resolvedIsoDay,
                    activeClasses = emptyList(),
                    suppressedClasses = rawClasses,
                    pendingExams = pendingExams,
                    overrideState = DayOverrideState.TIER2_MAJOR_EXAM,
                    bannerTitle = "Exam Day (${leadExam.type})",
                    bannerSubtitle = "Regular classes suspended for $examTitle"
                )
            }

            // Priority 5: Tier 1 In-Class Assessment (CT / Quiz / Lab / Viva)
            val suppressed = mutableListOf<ClassScheduleItem>()
            val active = mutableListOf<ClassScheduleItem>()
            for (cls in rawClasses) {
                val matchesExam = pendingExams.any { exam ->
                    SmartAutomationManager.doesTier1ExamMatchClass(db, exam, cls)
                }
                if (matchesExam) {
                    suppressed.add(cls)
                } else {
                    active.add(cls)
                }
            }
            val leadExam = pendingExams.first()
            val pausedCount = suppressed.size
            val subtitle = if (pausedCount > 0) {
                "$pausedCount matching class ${if (pausedCount == 1) "alarm" else "alarms"} paused; other classes remain active"
            } else {
                "${leadExam.type}: ${leadExam.title.ifBlank { leadExam.subjectName }} — remaining classes stay active"
            }
            return EffectiveDaySchedule(
                dateStr = cleanDate,
                isoDayOfWeek = resolvedIsoDay,
                activeClasses = active,
                suppressedClasses = suppressed,
                pendingExams = pendingExams,
                overrideState = DayOverrideState.TIER1_SLOT_OR_COURSE,
                bannerTitle = "Quiz / Class Test Scheduled",
                bannerSubtitle = subtitle
            )
        }

        // Priority 6: Normal Instructional Day
        return EffectiveDaySchedule(
            dateStr = cleanDate,
            isoDayOfWeek = resolvedIsoDay,
            activeClasses = rawClasses,
            suppressedClasses = emptyList(),
            pendingExams = pendingExams,
            overrideState = DayOverrideState.NONE,
            bannerTitle = "",
            bannerSubtitle = ""
        )
    }

    fun getActiveBreakSummary(
        context: Context,
        profileId: Long,
        dateStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time),
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ): ActiveBreakSummary {
        val db = DatabaseHelper.getInstance(context)
        val resolvedProfileId = if (profileId > 0L) profileId else db.getActiveProfileId()
        val cleanDate = dateStr.trim().ifBlank { todayStr }
        val cfg = SmartAutomationManager.isBreakActiveForDate(context, resolvedProfileId, cleanDate, todayStr)
        if (!cfg.isActive) {
            return ActiveBreakSummary(isInActiveMultiDayBreak = false)
        }
        val endDate = cfg.endDate
        return when (cfg.reason) {
            SmartAutomationManager.BREAK_REASON_VACATION -> ActiveBreakSummary(
                isInActiveMultiDayBreak = true,
                startDate = cfg.startDate,
                endDate = endDate,
                reason = cfg.reason,
                overrideState = DayOverrideState.MULTI_DAY_BREAK,
                bannerTitle = "Vacation / Break",
                bannerSubtitle = if (endDate.isNotBlank()) "Classes paused through $endDate" else "Classes paused for Vacation / Break"
            )
            SmartAutomationManager.BREAK_REASON_PERSONAL_LEAVE -> ActiveBreakSummary(
                isInActiveMultiDayBreak = true,
                startDate = cfg.startDate,
                endDate = endDate,
                reason = cfg.reason,
                overrideState = DayOverrideState.MULTI_DAY_BREAK,
                bannerTitle = "Personal Leave",
                bannerSubtitle = if (endDate.isNotBlank()) "Classes paused through $endDate" else "Classes paused for Personal Leave"
            )
            else -> ActiveBreakSummary(
                isInActiveMultiDayBreak = true,
                startDate = cfg.startDate,
                endDate = endDate,
                reason = cfg.reason,
                overrideState = DayOverrideState.TIER3_EXAM_WEEK,
                bannerTitle = "Exam Week Mode",
                bannerSubtitle = if (endDate.isNotBlank()) "Regular classes paused through $endDate" else "Regular classes paused for exam preparation"
            )
        }
    }

    fun isClassSuppressed(
        context: Context,
        classItem: ClassScheduleItem,
        dateStr: String,
        todayStr: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    ): Boolean {
        val db = DatabaseHelper.getInstance(context)
        val profileId = if (classItem.profileId > 0L) classItem.profileId else db.getActiveProfileId()
        val resolved = resolveDay(
            context = context,
            profileId = profileId,
            dateStr = dateStr,
            isoDayOfWeek = classItem.dayOfWeek,
            todayStr = todayStr,
            rawClassesOverride = listOf(classItem)
        )
        return resolved.activeClasses.isEmpty()
    }
}
