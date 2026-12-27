package com.duorhythm.app.util

import android.content.Context
import com.duorhythm.app.data.local.pref.AppSettings
import java.util.Calendar

/**
 * Centralized, deterministic micro-copy pool honoring `pref_playful_copy_enabled`.
 * Keeps RecyclerView rebinds stable via seeded `Math.floorMod(seed, options.size)`.
 * Strict length caps prevent layout clipping across widgets, chips, titles, and banners.
 */
object MicroCopyPool {

    enum class Tone {
        PLAYFUL,
        CLASSIC
    }

    enum class Category {
        EMPTY_STATES,
        DUE_AND_REMINDERS,
        SUCCESS_AND_STREAK
    }

    enum class Slot(
        val category: Category,
        val maxLength: Int,
        val playful: List<String>,
        val classic: List<String>
    ) {
        // --- EMPTY_STATES: Titles (<= 32 chars) & Subtitles ---
        EMPTY_GOALS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("No aim in sight today", "Zero quests on the radar", "Ambition is on standby"),
            listOf("No Active Goals", "No Goals Found")
        ),
        EMPTY_GOALS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Plot one tiny goal before vibes take over.", "Pick one target worth chasing this week."),
            listOf("Tap + to set a target and track your milestone progress.")
        ),
        EMPTY_GOALS_FILTERED_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Nothing matches that hunt", "No goals in this corner"),
            listOf("No matching goals")
        ),
        EMPTY_GOALS_FILTERED_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Try another filter or ease the search terms."),
            listOf("Try adjusting your search or filter.")
        ),
        EMPTY_TASKS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Inbox zero? Who is this?", "Suspiciously clear list", "Zero dragons left to slay"),
            listOf("All Caught Up!", "No Tasks Pending")
        ),
        EMPTY_TASKS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Drop your next task before future-you panics.", "Enjoy the calm — or plot one small win."),
            listOf("No tasks found. Tap + to create a new task.")
        ),
        EMPTY_TASKS_FILTERED_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("No tasks hiding here", "Search came up empty"),
            listOf("No matching tasks")
        ),
        EMPTY_TASKS_FILTERED_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Try a different filter or clear the search."),
            listOf("Try changing your search query or filters.")
        ),
        EMPTY_NOTES_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Memory is overrated. Jot it.", "Blank page, big potential"),
            listOf("No notes yet")
        ),
        EMPTY_NOTES_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Pin a quick thought before it evaporates."),
            listOf("Tap + to capture a quick note or reminder.")
        ),
        EMPTY_SUBS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Zero leaks. Wallet breathes.", "No rogue renewals here"),
            listOf("No Subscriptions")
        ),
        EMPTY_SUBS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Add recurring bills so surprise charges can't sneak in."),
            listOf("Track your recurring bills and monthly commitments.")
        ),
        EMPTY_CLASSES_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("No lectures. Enjoy the peace.", "Chalkboards are resting today"),
            listOf("No Classes Scheduled", "No Classes Today")
        ),
        EMPTY_CLASSES_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("No timetable entries today — recharge or get ahead."),
            listOf("You have no classes scheduled for today.")
        ),
        EMPTY_CLASSES_QUIET_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Your schedule is clear — guilt-free coffee time."),
            listOf("Enjoy your quiet day.")
        ),
        EMPTY_CLASSES_ALL_DONE_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("You survived today's classes. Nice work!"),
            listOf("All classes completed for today.")
        ),
        EMPTY_SCHEDULE_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Plot twist: a free day", "No lectures on this day"),
            listOf("No Classes Scheduled")
        ),
        EMPTY_SCHEDULE_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Add a session if needed, or savor the blank canvas."),
            listOf("No classes scheduled for this day.")
        ),
        EMPTY_BUCKETS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("No vaults yet. Let's fix it.", "Your money needs a home"),
            listOf("No Accounts Yet")
        ),
        EMPTY_BUCKETS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Create Cash, Bank, or mobile wallet buckets to start."),
            listOf("Tap + to add your first Cash, Bank, or Wallet account.")
        ),
        EMPTY_TXNS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Ledger is whisper quiet", "Zero coins moved yet"),
            listOf("No Transactions Yet")
        ),
        EMPTY_TXNS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Log an income or expense to wake this trail up."),
            listOf("Transactions in this account will appear here.")
        ),
        EMPTY_CATEGORIES_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("No labels in the drawer", "Fresh category shelf"),
            listOf("No Custom Categories")
        ),
        EMPTY_CATEGORIES_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Add a tag so your spending stops being a mystery."),
            listOf("Add custom categories to organize your records.")
        ),
        EMPTY_DUES_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Zero IOUs. Clean conscience.", "No tabs left open"),
            listOf("No Dues or Debts")
        ),
        EMPTY_DUES_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Nothing lent or borrowed — friendships stay intact."),
            listOf("Track money you lent or borrowed here.")
        ),
        EMPTY_ASSESSMENTS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Exam radar is blissfully quiet", "No pop quizzes lurking"),
            listOf("No Assessments Scheduled")
        ),
        EMPTY_ASSESSMENTS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Enjoy the calm — or schedule upcoming tests early."),
            listOf("No exams, quizzes, or assignments match this filter.")
        ),
        EMPTY_SUBJECTS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Course shelf is wide open", "Zero subjects enrolled yet"),
            listOf("No Subjects Added")
        ),
        EMPTY_SUBJECTS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Add your courses to unlock notes, exams & attendance."),
            listOf("Tap + to add your academic subjects and courses.")
        ),
        EMPTY_CONTACTS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Directory is a ghost town", "No lifelines saved yet"),
            listOf("No Contacts Saved")
        ),
        EMPTY_CONTACTS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Save faculty, classmates, or handy links right here."),
            listOf("Save professors, classmates, and useful academic links.")
        ),
        EMPTY_ORDERS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Client queue is wide open", "Zero gigs waiting right now"),
            listOf("No Active Orders")
        ),
        EMPTY_ORDERS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Log a new project to keep deadlines and pay in check."),
            listOf("Track client projects, deadlines, and payouts here.")
        ),
        EMPTY_WORK_CONTACTS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("No clients on speed dial", "Rolodex awaits its VIPs"),
            listOf("No Client Contacts")
        ),
        EMPTY_WORK_CONTACTS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Add client details so briefs are always one tap away."),
            listOf("Keep your client and collaborator contacts organized.")
        ),
        EMPTY_MATERIALS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Folder's dusty. Drop a slide.", "No study loot stored yet"),
            listOf("No Study Materials")
        ),
        EMPTY_MATERIALS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Attach PDFs, notes, or links before exam week hits."),
            listOf("Add lecture slides, PDFs, or reference links.")
        ),
        EMPTY_SUBJECT_ITEMS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Nothing due for this course", "Suspiciously homework-free"),
            listOf("No Items Yet")
        ),
        EMPTY_SUBJECT_ITEMS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Log homework or exams here to stay ahead of the curve."),
            listOf("Add homework, quizzes, or exams for this subject.")
        ),
        EMPTY_ATTENDANCE_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Zero classes logged that day", "Attendance sheet is blank"),
            listOf("No Classes Recorded")
        ),
        EMPTY_ATTENDANCE_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Nothing to mark here — pick another date on the grid."),
            listOf("No scheduled classes found for the selected date.")
        ),
        EMPTY_SNAPSHOTS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("No safety net saved yet", "Zero backups on deck"),
            listOf("No Saved Snapshots")
        ),
        EMPTY_SNAPSHOTS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Create a backup so future-you sleeps peacefully."),
            listOf("Create a backup snapshot to protect your data.")
        ),
        EMPTY_ICONS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("No icons matched that vibe", "Icon vault came up blank"),
            listOf("No Icons Found")
        ),
        EMPTY_ICONS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Try a shorter keyword to spot the right glyph."),
            listOf("Try searching with a different keyword.")
        ),
        EMPTY_TAGS_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("No tags pinned just yet", "Tag rack is spotless"),
            listOf("No Tags Yet")
        ),
        EMPTY_TAGS_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Create quick tags to slice and filter items faster."),
            listOf("Add tags to categorize and filter your records.")
        ),
        EMPTY_HISTORY_TITLE(
            Category.EMPTY_STATES, 32,
            listOf("Nothing in the vault yet", "History log is spotless"),
            listOf("No History Found")
        ),
        EMPTY_HISTORY_SUBTITLE(
            Category.EMPTY_STATES, 96,
            listOf("Records will roll in here as soon as you log them."),
            listOf("Matching activity records will appear here.")
        ),

        // --- EMPTY_STATES: Active XML TextViews ---
        EMPTY_SYLLABUS_TEXT(
            Category.EMPTY_STATES, 55,
            listOf("No syllabus yet — paste topics when ready."),
            listOf("No syllabus added yet. Tap edit to add topics.")
        ),
        EMPTY_ANALYTICS_TEXT(
            Category.EMPTY_STATES, 55,
            listOf("Quiet charts — log records to plot trends."),
            listOf("No transactions found for this period.")
        ),
        EMPTY_ANALYTICS_BREAKDOWN_TEXT(
            Category.EMPTY_STATES, 55,
            listOf("No category splits yet — spend or save first."),
            listOf("No category data available for this period.")
        ),
        EMPTY_WIDGET_ACADEMIC_TEXT(
            Category.EMPTY_STATES, 24,
            listOf("No classes. Breathe.", "Clear schedule today."),
            listOf("No classes scheduled")
        ),
        EMPTY_EXPORT_ASSESSMENTS_TEXT(
            Category.EMPTY_STATES, 55,
            listOf("Nothing to export yet — radar is clear."),
            listOf("No assessments match this filter.")
        ),
        EMPTY_CALENDAR_TEXT(
            Category.EMPTY_STATES, 55,
            listOf("Free day — zero events on the calendar."),
            listOf("No events scheduled for this day.")
        ),

        // --- DUE_AND_REMINDERS ---
        DUE_TODAY(
            Category.DUE_AND_REMINDERS, 55,
            listOf("Pay it before it strikes back.", "Due today — no procrastinating.", "Clock is ticking on this one."),
            listOf("Due today")
        ),
        DUE_OVERDUE(
            Category.DUE_AND_REMINDERS, 55,
            listOf("Past due — time to face the boss.", "Overdue — give this one priority."),
            listOf("Overdue")
        ),
        DUE_SOON(
            Category.DUE_AND_REMINDERS, 55,
            listOf("Coming up fast — stay sharp.", "Heads up, deadline ahead."),
            listOf("Due soon")
        ),
        DUE_CLEAR(
            Category.DUE_AND_REMINDERS, 55,
            listOf("Zero fires to put out today.", "Smooth sailing — nothing overdue."),
            listOf("Everything clear")
        ),
        CHIP_TODAY(
            Category.DUE_AND_REMINDERS, 16,
            listOf("TODAY · GO!", "DUE TODAY"),
            listOf("TODAY")
        ),
        CHIP_TOMORROW(
            Category.DUE_AND_REMINDERS, 16,
            listOf("TOMORROW", "NEXT UP"),
            listOf("TOMORROW")
        ),
        CHIP_OVERDUE(
            Category.DUE_AND_REMINDERS, 16,
            listOf("OVERDUE!", "PAST DUE"),
            listOf("OVERDUE")
        ),
        CHIP_DUE_SOON(
            Category.DUE_AND_REMINDERS, 16,
            listOf("COMING UP", "DUE SOON"),
            listOf("UPCOMING")
        ),
        BRIEFING_CLEAR(
            Category.DUE_AND_REMINDERS, 55,
            listOf("All clear today — zero fires, enjoy the pace.", "Everything clear — smooth skies ahead."),
            listOf("Everything clear")
        ),
        WIDGET_ACADEMIC_CLEAR(
            Category.DUE_AND_REMINDERS, 24,
            listOf("All clear today", "Zero deadlines left"),
            listOf("All clear")
        ),
        WIDGET_SCHEDULE_CLEAR(
            Category.DUE_AND_REMINDERS, 24,
            listOf("No classes. Relax.", "Free day ahead"),
            listOf("No classes today")
        ),

        // --- SUCCESS_AND_STREAK ---
        GREETING_MORNING(
            Category.SUCCESS_AND_STREAK, 32,
            listOf("Rise & roll, %s", "Fresh start, %s"),
            listOf("Good morning, %s")
        ),
        GREETING_AFTERNOON(
            Category.SUCCESS_AND_STREAK, 32,
            listOf("Keep cruising, %s", "Power hour, %s"),
            listOf("Good afternoon, %s")
        ),
        GREETING_EVENING(
            Category.SUCCESS_AND_STREAK, 32,
            listOf("Nice pace today, %s", "Golden hour, %s"),
            listOf("Good evening, %s")
        ),
        GREETING_NIGHT(
            Category.SUCCESS_AND_STREAK, 32,
            listOf("Late grind, %s?", "Wind down, %s"),
            listOf("Good night, %s")
        ),
        POMODORO_DONE(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Focus unlocked. Stretch that spine.", "Session crushed. Hydrate & exhale."),
            listOf("Focus session completed!")
        ),
        POMODORO_FOCUS_START(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Lock in — distractions off.", "Deep focus mode activated."),
            listOf("Focus Session")
        ),
        POMODORO_BREAK_START(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Hands off keyboard. Breathe.", "Quick recharge earned."),
            listOf("Break Time")
        ),
        BACKUP_SAVED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Safe and sound. Disaster denied.", "Locked in. Your future self approves."),
            listOf("Backup saved successfully")
        ),
        TASK_COMPLETED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Checked off. One less ghost haunting you.", "Task crushed. Keep the streak rolling."),
            listOf("Task completed")
        ),
        GOAL_COMPLETED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("100%! Take a victory lap.", "Goal smashed. Next boss please."),
            listOf("Goal completed!")
        ),
        SUB_PAID(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Bill tamed for the month.", "Paid & boxed. Zero stress left."),
            listOf("Marked paid for this month")
        ),
        DUE_SETTLED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Tab closed. Peace restored.", "Settled cleanly. Friendship safe."),
            listOf("Due settled")
        ),
        INCOME_SAVED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Cha-ching! Wallet just leveled up.", "Fresh cash logged in the vault."),
            listOf("Income recorded")
        ),
        EXPENSE_SAVED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Logged. Your budget saw that.", "Spent & tracked — zero mystery leaks."),
            listOf("Expense recorded")
        ),
        TRANSFER_SAVED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Moved cleanly. Balance stays true.", "Transfer landed without a hitch."),
            listOf("Transfer completed")
        ),
        ORDER_COMPLETED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Delivered & banked. Smooth work!", "Client win logged and deposited."),
            listOf("Order completed & deposited")
        ),
        CLASS_ADDED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Class locked into the grid.", "Added — your timetable is sharp."),
            listOf("Class added to schedule")
        ),
        EXAM_ADDED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Exam pinned. No sneaky surprises.", "Scheduled — future-you is warned."),
            listOf("Assessment scheduled")
        ),
        NOTE_SAVED(
            Category.SUCCESS_AND_STREAK, 55,
            listOf("Pinned before it faded away.", "Thought captured. Brain freed."),
            listOf("Note saved")
        )
    }

    private fun pick(options: List<String>, seed: Int): String {
        if (options.isEmpty()) return ""
        return options[Math.floorMod(seed, options.size)]
    }

    fun defaultDaySeed(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    }

    fun isPlayful(context: Context?): Boolean {
        val ctx = context ?: return true
        return AppSettings.isPlayfulCopyEnabled(ctx)
    }

    fun getTone(context: Context?): Tone {
        return if (isPlayful(context)) Tone.PLAYFUL else Tone.CLASSIC
    }

    fun get(context: Context?, slot: Slot, seed: Int = defaultDaySeed()): String {
        return get(getTone(context), slot, seed)
    }

    fun get(tone: Tone, slot: Slot, seed: Int = 0): String {
        val options = if (tone == Tone.PLAYFUL) slot.playful else slot.classic
        return pick(options, seed)
    }

    fun formatGreeting(
        context: Context?,
        slot: Slot,
        profileName: String?,
        seed: Int = defaultDaySeed()
    ): String {
        val cleanName = profileName?.trim().orEmpty()
        if (cleanName.isEmpty()) {
            return if (isPlayful(context)) "Welcome, Champion" else "Welcome"
        }
        val template = get(context, slot, seed)
        val raw = if (template.contains("%s")) {
            template.format(cleanName)
        } else {
            "$template, $cleanName"
        }
        if (raw.length <= 32) return raw
        val maxNameLen = (32 - (template.replace("%s", "").length) - 1).coerceAtLeast(3)
        val trimmedName = cleanName.take(maxNameLen).trimEnd() + "…"
        val shortened = if (template.contains("%s")) template.format(trimmedName) else "$template, $trimmedName"
        return shortened.take(32)
    }
}
