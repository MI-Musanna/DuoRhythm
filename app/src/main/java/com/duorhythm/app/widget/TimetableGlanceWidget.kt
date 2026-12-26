package com.duorhythm.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.duorhythm.app.R
import com.duorhythm.app.automation.DayOverrideState
import com.duorhythm.app.automation.EffectiveScheduleResolver
import com.duorhythm.app.ui.main.MainActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class TimetableGlanceWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, widgetId)
        }
    }

    companion object {
        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_timetable_glance)
            val cal = Calendar.getInstance()
            val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
            val todayIsoDay = EffectiveScheduleResolver.calendarDayToIso(cal.get(Calendar.DAY_OF_WEEK))
            val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val dayName = SimpleDateFormat("EEEE", Locale.ENGLISH).format(cal.time)

            val profileId = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(context).let {
                if (it > 0L) it else 1L
            }
            val activeBreak = EffectiveScheduleResolver.getActiveBreakSummary(
                context = context,
                profileId = profileId,
                dateStr = todayStr,
                todayStr = todayStr
            )
            val effectiveToday = EffectiveScheduleResolver.resolveDay(
                context = context,
                profileId = profileId,
                dateStr = todayStr,
                isoDayOfWeek = todayIsoDay,
                todayStr = todayStr
            )
            val upcomingToday = effectiveToday.activeClasses.filter { cls ->
                val endMin = EffectiveScheduleResolver.parseTimeToMinutes(cls.endTime)
                endMin == -1 || nowMinutes < endMin
            }

            val isTodayPaused = activeBreak.isInActiveMultiDayBreak ||
                (effectiveToday.activeClasses.isEmpty() && effectiveToday.overrideState != DayOverrideState.NONE)

            val pausedTitle = if (activeBreak.isInActiveMultiDayBreak) activeBreak.bannerTitle else effectiveToday.bannerTitle
            val pausedSubtitle = if (activeBreak.isInActiveMultiDayBreak) activeBreak.bannerSubtitle else effectiveToday.bannerSubtitle

            val tomorrowPaused = if (!isTodayPaused && effectiveToday.activeClasses.isNotEmpty() && upcomingToday.isEmpty()) {
                val nextCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
                val nextDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(nextCal.time)
                val nextIsoDay = EffectiveScheduleResolver.calendarDayToIso(nextCal.get(Calendar.DAY_OF_WEEK))
                val effectiveTomorrow = EffectiveScheduleResolver.resolveDay(
                    context = context,
                    profileId = profileId,
                    dateStr = nextDateStr,
                    isoDayOfWeek = nextIsoDay,
                    todayStr = todayStr
                )
                if (effectiveTomorrow.activeClasses.isEmpty() && effectiveTomorrow.overrideState != DayOverrideState.NONE) {
                    effectiveTomorrow
                } else {
                    null
                }
            } else {
                null
            }

            when {
                isTodayPaused -> {
                    val tag = pausedTitle.trim().take(18).uppercase(Locale.US).ifBlank { "CLASSES PAUSED" }
                    views.setTextViewText(R.id.tvWidgetDayTag, tag)
                    views.setTextColor(R.id.tvWidgetDayTag, Color.parseColor("#F59E0B"))
                    views.setTextViewText(R.id.tvWidgetSubjectTitle, pausedTitle)
                    views.setTextViewText(R.id.tvWidgetClassDetails, pausedSubtitle)
                }
                upcomingToday.isNotEmpty() -> {
                    val nextClass = upcomingToday.first()
                    views.setTextViewText(R.id.tvWidgetDayTag, dayName.uppercase())
                    views.setTextColor(R.id.tvWidgetDayTag, Color.parseColor("#38BDF8"))
                    views.setTextViewText(R.id.tvWidgetSubjectTitle, nextClass.subjectName)
                    val roomPart = if (nextClass.room.isNotBlank()) " • Room ${nextClass.room}" else ""
                    val teacherPart = if (nextClass.teacherName.isNotBlank()) " • ${nextClass.teacherName}" else ""
                    views.setTextViewText(R.id.tvWidgetClassDetails, "${nextClass.startTime} - ${nextClass.endTime}$roomPart$teacherPart")
                }
                tomorrowPaused != null -> {
                    views.setTextViewText(R.id.tvWidgetDayTag, "TOMORROW • PAUSED")
                    views.setTextColor(R.id.tvWidgetDayTag, Color.parseColor("#F59E0B"))
                    views.setTextViewText(R.id.tvWidgetSubjectTitle, tomorrowPaused.bannerTitle)
                    views.setTextViewText(R.id.tvWidgetClassDetails, tomorrowPaused.bannerSubtitle)
                }
                effectiveToday.activeClasses.isNotEmpty() -> {
                    views.setTextViewText(R.id.tvWidgetDayTag, dayName.uppercase())
                    views.setTextColor(R.id.tvWidgetDayTag, Color.parseColor("#94A3B8"))
                    views.setTextViewText(R.id.tvWidgetSubjectTitle, "All classes finished today")
                    views.setTextViewText(R.id.tvWidgetClassDetails, "Tap to view upcoming timetable")
                }
                else -> {
                    views.setTextViewText(R.id.tvWidgetDayTag, dayName.uppercase())
                    views.setTextColor(R.id.tvWidgetDayTag, Color.parseColor("#38BDF8"))
                    views.setTextViewText(R.id.tvWidgetSubjectTitle, "No classes scheduled")
                    views.setTextViewText(R.id.tvWidgetClassDetails, "All clear for today • Tap to view schedule")
                }
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.layoutWidgetRoot, pendingIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        fun pushUpdate(context: Context) {
            try {
                AcademicHubWidget.pushUpdate(context)
            } catch (_: Exception) {}
            val intent = Intent(context, TimetableGlanceWidget::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            }
            val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(
                ComponentName(context, TimetableGlanceWidget::class.java)
            )
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            context.sendBroadcast(intent)
        }
    }
}
