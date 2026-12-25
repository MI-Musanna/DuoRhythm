package com.duorhythm.app.util

import database.entities.SubscriptionEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class SubscriptionStatus {
    UPCOMING,
    DUE_NOW,
    OVERDUE,
    PAID
}

object DateRollValidator {

    private fun monthYearFormat(): SimpleDateFormat = SimpleDateFormat("yyyy-MM", Locale.US)

    private fun shortMonthFormat(): SimpleDateFormat = SimpleDateFormat("MMM", Locale.US)

    fun getClampedDay(targetDay: Int, calendar: Calendar): Int {
        val maxDaysInMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
        return targetDay.coerceIn(1, maxDaysInMonth)
    }

    /**
     * Shared cross-month check using 1..31 clamping so unclamped legacy values
     * (e.g., startDay=5, endDay=0) and Feb clamping (30..29 -> 28..28) never
     * disagree between cycle resolution, due matching, and UI status evaluation.
     */
    private fun isCrossMonthRange(sub: SubscriptionEntity): Boolean {
        return sub.isRange && sub.startDay in 1..31 && sub.endDay in 1..31 && sub.startDay > sub.endDay
    }

    private fun isPaidForCycle(sub: SubscriptionEntity, cycleMonthYear: String): Boolean {
        val paid = sub.lastPaidMonthYear?.trim()
        return !paid.isNullOrEmpty() && paid == cycleMonthYear
    }

    private fun formatShortMonth(cycleMonthYear: String): String {
        return try {
            val parsed = monthYearFormat().parse(cycleMonthYear)
            if (parsed != null) shortMonthFormat().format(parsed) else cycleMonthYear
        } catch (_: Exception) {
            cycleMonthYear
        }
    }

    /**
     * Returns the canonical "yyyy-MM" billing cycle token (Locale.US) for [cal].
     *
     * For cross-month ranges (e.g., 28th - 3rd), days in 1..graceEnd (where
     * graceEnd = min(effectiveEnd + 7, effectiveStart - 1)) belong to the previous
     * month's billing cycle so payment on Dec 29 remains Paid through Jan 3 + 7-day
     * grace period, then rolls over to January cleanly.
     */
    fun getBillingCycleMonthYear(sub: SubscriptionEntity, calendar: Calendar): String {
        if (isCrossMonthRange(sub)) {
            val maxDays = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
            val effectiveStart = sub.startDay.coerceIn(1, maxDays)
            val effectiveEnd = sub.endDay.coerceIn(1, maxDays)
            val graceEnd = minOf(effectiveEnd + 7, effectiveStart - 1)
            if (graceEnd >= 1 && calendar.get(Calendar.DAY_OF_MONTH) <= graceEnd) {
                val prevCal = (calendar.clone() as Calendar).apply {
                    // Always pin to day 1 before subtracting a month to avoid skip bugs on the 31st.
                    set(Calendar.DAY_OF_MONTH, 1)
                    add(Calendar.MONTH, -1)
                }
                return monthYearFormat().format(prevCal.time)
            }
        }
        return monthYearFormat().format(calendar.time)
    }

    /**
     * Returns true ONLY if [sub] is unpaid for its current billing cycle AND [calendar]
     * falls within its active due day/window (grace days are excluded from notifications).
     */
    fun isDueToday(sub: SubscriptionEntity, calendar: Calendar): Boolean {
        val cycleMonthYear = getBillingCycleMonthYear(sub, calendar)
        if (isPaidForCycle(sub, cycleMonthYear)) return false

        val maxDays = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
        val currentDay = calendar.get(Calendar.DAY_OF_MONTH)

        return if (isCrossMonthRange(sub)) {
            val effectiveStart = sub.startDay.coerceIn(1, maxDays)
            val effectiveEnd = sub.endDay.coerceIn(1, maxDays)
            currentDay >= effectiveStart || currentDay <= effectiveEnd
        } else if (sub.isRange) {
            val sStart = sub.startDay.coerceIn(1, maxDays)
            val sEnd = sub.endDay.coerceIn(sStart, maxDays)
            currentDay in sStart..sEnd
        } else {
            val effectiveDue = sub.dueDay.coerceIn(1, maxDays)
            currentDay == effectiveDue
        }
    }

    /**
     * Evaluates the display status pill for [sub] on [calendar].
     */
    fun evaluateStatus(sub: SubscriptionEntity, calendar: Calendar): Pair<SubscriptionStatus, String> {
        val cycleMonthYear = getBillingCycleMonthYear(sub, calendar)
        if (isPaidForCycle(sub, cycleMonthYear)) {
            return SubscriptionStatus.PAID to "Paid · ${formatShortMonth(cycleMonthYear)}"
        }
        if (isDueToday(sub, calendar)) {
            return SubscriptionStatus.DUE_NOW to "Due Now"
        }

        val maxDays = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
        val currentDay = calendar.get(Calendar.DAY_OF_MONTH)

        return when {
            isCrossMonthRange(sub) -> {
                val effectiveStart = sub.startDay.coerceIn(1, maxDays)
                val effectiveEnd = sub.endDay.coerceIn(1, maxDays)
                val graceEnd = minOf(effectiveEnd + 7, effectiveStart - 1)
                if (currentDay > effectiveEnd && currentDay <= graceEnd) {
                    SubscriptionStatus.OVERDUE to "Overdue"
                } else {
                    SubscriptionStatus.UPCOMING to "Upcoming"
                }
            }
            sub.isRange -> {
                val sStart = sub.startDay.coerceIn(1, maxDays)
                val sEnd = sub.endDay.coerceIn(sStart, maxDays)
                if (currentDay > sEnd) {
                    SubscriptionStatus.OVERDUE to "Overdue"
                } else {
                    SubscriptionStatus.UPCOMING to "Upcoming"
                }
            }
            else -> {
                val effectiveDue = sub.dueDay.coerceIn(1, maxDays)
                if (currentDay > effectiveDue) {
                    SubscriptionStatus.OVERDUE to "Overdue"
                } else {
                    SubscriptionStatus.UPCOMING to "Upcoming"
                }
            }
        }
    }
}
