package com.duorhythm.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import com.duorhythm.app.R
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.entity.AssessmentEntity
import com.duorhythm.app.ui.main.MainActivity
import com.duorhythm.app.util.ProfileManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class ScheduleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            try {
                AcademicHubWidget.pushUpdate(context)
            } catch (_: Exception) {}
            try {
                TimetableGlanceWidget.pushUpdate(context)
            } catch (_: Exception) {}
            try {
                ExamCountdownWidget.pushUpdate(context)
            } catch (_: Exception) {}
        }

        private fun updateWidget(context: Context, appWidgetManager: AppWidgetManager, widgetId: Int) {
            try {
                val views = RemoteViews(context.packageName, R.layout.widget_schedule_dashboard)
                val db = DatabaseHelper.getInstance(context)
                val profileId = ProfileManager.getActiveProfileId(context)

                // Click Intent to open app
                val intent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    widgetId,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.layoutWidgetRoot, pendingIntent)

                val cal = Calendar.getInstance()
                val todaySdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val todayStr = todaySdf.format(Date())

                // ==========================================
                // 1. LEFT COLUMN: TODAY'S CLASSES / TOMORROW ROLLOVER
                // ==========================================
                val isoDay = com.duorhythm.app.automation.EffectiveScheduleResolver.calendarDayToIso(cal.get(Calendar.DAY_OF_WEEK))
                val activeBreak = com.duorhythm.app.automation.EffectiveScheduleResolver.getActiveBreakSummary(
                    context = context,
                    profileId = profileId,
                    dateStr = todayStr,
                    todayStr = todayStr
                )
                val effectiveToday = com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(
                    context = context,
                    profileId = profileId,
                    dateStr = todayStr,
                    isoDayOfWeek = isoDay,
                    todayStr = todayStr
                )

                // SMART ROLLOVER ENGINE: Only rollover to tomorrow IF all today's active classes ended and no break/pause is active
                val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                val todayClasses = effectiveToday.activeClasses

                val activeOrUpcomingToday = todayClasses.filter {
                    val endMins = parseTimeToMinutes(it.endTime)
                    endMins >= nowMinutes
                }

                val isTodayPaused = activeBreak.isInActiveMultiDayBreak ||
                    (effectiveToday.activeClasses.isEmpty() && effectiveToday.overrideState != com.duorhythm.app.automation.DayOverrideState.NONE)

                val isTomorrow = !isTodayPaused && todayClasses.isNotEmpty() && activeOrUpcomingToday.isEmpty()
                val effectiveTomorrow = if (isTomorrow) {
                    val nextCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
                    val targetDateStr = todaySdf.format(nextCal.time)
                    val targetIsoDay = com.duorhythm.app.automation.EffectiveScheduleResolver.calendarDayToIso(nextCal.get(Calendar.DAY_OF_WEEK))
                    com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(
                        context = context,
                        profileId = profileId,
                        dateStr = targetDateStr,
                        isoDayOfWeek = targetIsoDay,
                        todayStr = todayStr
                    )
                } else {
                    null
                }

                val isTomorrowPaused = effectiveTomorrow != null &&
                    effectiveTomorrow.activeClasses.isEmpty() &&
                    effectiveTomorrow.overrideState != com.duorhythm.app.automation.DayOverrideState.NONE

                val displayClasses = if (effectiveTomorrow != null) {
                    effectiveTomorrow.activeClasses
                } else {
                    activeOrUpcomingToday.ifEmpty { todayClasses }
                }

                val headerPrefix = if (isTomorrow) "TOMORROW" else "TODAY"
                val targetDayName = if (isTomorrow) {
                    val nextCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
                    SimpleDateFormat("EEEE", Locale.ENGLISH).format(nextCal.time).uppercase()
                } else {
                    SimpleDateFormat("EEEE", Locale.ENGLISH).format(Date()).uppercase()
                }
                if (isTodayPaused) {
                    val title = if (activeBreak.isInActiveMultiDayBreak) activeBreak.bannerTitle else effectiveToday.bannerTitle
                    views.setTextViewText(R.id.tvWidgetDayHeader, "CLASSES PAUSED • ${title.uppercase()}")
                    views.setTextColor(R.id.tvWidgetDayHeader, Color.parseColor("#F59E0B"))
                } else if (isTomorrowPaused && effectiveTomorrow != null) {
                    views.setTextViewText(R.id.tvWidgetDayHeader, "TOMORROW • ${effectiveTomorrow.bannerTitle.uppercase()}")
                    views.setTextColor(R.id.tvWidgetDayHeader, Color.parseColor("#F59E0B"))
                } else {
                    views.setTextViewText(R.id.tvWidgetDayHeader, "$headerPrefix • $targetDayName")
                    views.setTextColor(R.id.tvWidgetDayHeader, Color.parseColor("#38BDF8"))
                }

                if (displayClasses.isNotEmpty()) {
                    val class1 = displayClasses[0]
                    views.setViewVisibility(R.id.cardWidgetClass1, View.VISIBLE)
                    views.setTextViewText(R.id.tvClass1Badge, if (isTomorrow) "TOMORROW" else "NEXT UP")
                    views.setTextViewText(R.id.tvClass1Title, class1.subjectName)
                    views.setTextViewText(R.id.tvClass1Time, "${class1.startTime} - ${class1.endTime}")
                    views.setTextViewText(R.id.tvClass1Room, "R:${class1.roomNo}")

                    if (displayClasses.size > 1) {
                        val class2 = displayClasses[1]
                        views.setViewVisibility(R.id.cardWidgetClass2, View.VISIBLE)
                        views.setTextViewText(R.id.tvClass2Badge, "UPCOMING")
                        views.setTextViewText(R.id.tvClass2Title, class2.subjectName)
                        views.setTextViewText(R.id.tvClass2Time, "${class2.startTime} - ${class2.endTime}")
                        views.setTextViewText(R.id.tvClass2Room, "R:${class2.roomNo}")
                    } else {
                        views.setViewVisibility(R.id.cardWidgetClass2, View.GONE)
                    }
                } else {
                    views.setViewVisibility(R.id.cardWidgetClass1, View.GONE)
                    views.setViewVisibility(R.id.cardWidgetClass2, View.GONE)
                }

                // ==========================================
                // 2. RIGHT COLUMN: UPCOMING EXAMS (FILTERED & SORTED)
                // ==========================================
                val examList = db.getUpcomingExamsForWidget(profileId)

                if (examList.isNotEmpty()) {
                    // Exam Slot 1
                    val exam1 = examList[0]
                    views.setViewVisibility(R.id.cardWidgetExam1, View.VISIBLE)
                    views.setTextViewText(R.id.tvExam1Title, exam1.title)
                    bindExamBadge(context, views, R.id.tvExam1Badge, R.id.tvExam1Room, exam1, todayStr)

                    // Exam Slot 2
                    if (examList.size > 1) {
                        val exam2 = examList[1]
                        views.setViewVisibility(R.id.cardWidgetExam2, View.VISIBLE)
                        views.setTextViewText(R.id.tvExam2Title, exam2.title)
                        bindExamBadge(context, views, R.id.tvExam2Badge, R.id.tvExam2Room, exam2, todayStr)
                    } else {
                        views.setViewVisibility(R.id.cardWidgetExam2, View.GONE)
                    }
                } else {
                    views.setViewVisibility(R.id.cardWidgetExam1, View.GONE)
                    views.setViewVisibility(R.id.cardWidgetExam2, View.GONE)
                }

                appWidgetManager.updateAppWidget(widgetId, views)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        private fun bindExamBadge(context: Context, views: RemoteViews, badgeViewId: Int, roomViewId: Int, exam: AssessmentEntity, todayStr: String) {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val examDate = try { sdf.parse(exam.dueDate) } catch (_: Exception) { null }
            val todayDate = try { sdf.parse(todayStr) } catch (_: Exception) { null }

            val diffDays = if (examDate != null && todayDate != null) {
                TimeUnit.DAYS.convert(examDate.time - todayDate.time, TimeUnit.MILLISECONDS)
            } else {
                0L
            }

            val roomText = if (exam.room.isNotBlank()) "R:${exam.room}" else ""
            views.setTextViewText(roomViewId, roomText)

            when {
                diffDays == 0L -> {
                    // TODAY'S EXAM!
                    val timeSub = if (exam.dueTime.isNotBlank()) " • ${exam.dueTime}" else ""
                    views.setTextViewText(badgeViewId, "TODAY$timeSub")
                    views.setTextColor(badgeViewId, Color.parseColor("#38BDF8"))
                }
                diffDays == 1L -> {
                    views.setTextViewText(
                        badgeViewId,
                        com.duorhythm.app.util.MicroCopyPool.get(
                            context,
                            com.duorhythm.app.util.MicroCopyPool.Slot.CHIP_TOMORROW
                        )
                    )
                    views.setTextColor(badgeViewId, Color.parseColor("#F59E0B"))
                }
                diffDays > 1L -> {
                    views.setTextViewText(badgeViewId, "IN $diffDays DAYS")
                    views.setTextColor(badgeViewId, Color.parseColor("#F59E0B"))
                }
                else -> {
                    // Overdue past date
                    views.setTextViewText(
                        badgeViewId,
                        com.duorhythm.app.util.MicroCopyPool.get(
                            context,
                            com.duorhythm.app.util.MicroCopyPool.Slot.CHIP_OVERDUE
                        )
                    )
                    views.setTextColor(badgeViewId, Color.parseColor("#EF4444"))
                }
            }
        }

        private fun parseTimeToMinutes(timeStr: String): Int {
            return AcademicHubWidget.parseTimeToMinutes(timeStr)
        }
    }
}
