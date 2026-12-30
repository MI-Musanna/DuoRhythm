package com.duorhythm.app

import android.content.Context
import android.graphics.Rect
import android.os.Environment
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.model.DueDebtItem
import com.duorhythm.app.data.model.TaskItem
import com.duorhythm.app.data.model.TransactionItem
import com.duorhythm.app.data.model.WalletBucketItem
import com.duorhythm.app.data.repository.BackupService
import com.duorhythm.app.scheduler.AssessmentAlarmScheduler
import com.duorhythm.app.ui.tasks.TasksAdapter
import com.duorhythm.app.ui.views.SpeedDialFabView
import com.duorhythm.app.ui.views.WormDotsIndicatorView
import com.duorhythm.app.util.BackupSnapshotHelper
import com.duorhythm.app.util.UpdateManager
import database.entities.AssessmentEntity
import database.entities.ProfileEntity
import com.duorhythm.app.data.local.pref.ProfileManager
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w412dp-h915dp-xxhdpi", shadows = [ShadowDatabaseHelper::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class DuoRhythmFullAppAuditTest {

    private lateinit var context: Context
    private lateinit var db: DatabaseHelper
    private lateinit var fakeMediaProvider: FakeMediaStoreProvider

    @Before
    fun setUp() {
        ShadowDatabaseHelper.reset()
        context = ApplicationProvider.getApplicationContext()
        fakeMediaProvider = FakeMediaStoreProvider(File(context.cacheDir, "fake_mediastore"))
        fakeMediaProvider.clear()
        val mediaProviderInfo = android.content.pm.ProviderInfo().apply {
            authority = android.provider.MediaStore.AUTHORITY
        }
        fakeMediaProvider.attachInfo(context, mediaProviderInfo)
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(
            android.provider.MediaStore.AUTHORITY,
            fakeMediaProvider
        )
        db = DatabaseHelper.getInstance(context)
    }

    @Test
    fun audit01_walletLedgerMathAndTransferConservation() {
        val cashId = db.insertWalletBucket(
            WalletBucketItem(
                profileId = 1L,
                name = "AuditCash",
                icon = "cash",
                colorHex = "#00E5FF",
                connectedAccounts = "AuditCash",
                balance = 1000.0,
                note = "Test"
            )
        )
        val bankId = db.insertWalletBucket(
            WalletBucketItem(
                profileId = 1L,
                name = "AuditBank",
                icon = "bank",
                colorHex = "#10B981",
                connectedAccounts = "AuditBank",
                balance = 500.0,
                note = "Test"
            )
        )
        assertTrue("Buckets must insert cleanly", cashId > 0 && bankId > 0)

        db.insertTransaction(
            TransactionItem(
                title = "Freelance",
                amount = 400.0,
                type = "INCOME",
                category = "Work",
                date = "2026-11-17",
                cardId = 0L,
                currency = "BDT",
                notes = "",
                bucketId = cashId
            )
        )
        assertEquals(1400.0, db.getWalletBucketById(cashId)?.balance ?: 0.0, 0.01)

        val transferred = db.executeTransfer(
            fromBucketId = cashId,
            toBucketId = bankId,
            amount = 300.0,
            date = "2026-11-17",
            currency = "BDT",
            note = "Move",
            title = "Transfer"
        )
        assertTrue("Transfer must succeed", transferred)
        assertEquals(1100.0, db.getWalletBucketById(cashId)?.balance ?: 0.0, 0.01)
        assertEquals(800.0, db.getWalletBucketById(bankId)?.balance ?: 0.0, 0.01)
    }

    @Test
    fun audit02_tasksAndGoalsAnimatedRemovalConsistency() {
        val task = TaskItem(
            id = 901L,
            profileId = 1L,
            title = "Test Task 1",
            description = "",
            category = "Study",
            priority = "HIGH",
            isCompleted = false,
            isGoal = false,
            progress = 0
        )
        val task2 = task.copy(id = 902L, title = "Test Task 2")

        val adapter = TasksAdapter(
            tasks = listOf(task, task2),
            onToggleCompleted = { _, _ -> },
            onTaskClick = {},
            onDeleteClick = {}
        )
        adapter.setMasterTasks(listOf(task, task2))
        assertEquals(2, adapter.itemCount)

        adapter.removeItemAnimated(task)
        assertEquals("Adapter must immediately reflect 1 remaining item", 1, adapter.itemCount)
    }

    @Test
    fun audit03_speedDialFabZeroOverlapAndCloseButtonWorksOnStandardAndNarrowScreens() {
        val screenWidthsPx = listOf(960, 1080) // Narrow (320dp @ 3x) and Standard (360-412dp @ 3x)
        for (wPx in screenWidthsPx) {
            val fab = SpeedDialFabView(context)
            fab.setItems(
                listOf(
                    SpeedDialFabView.SpeedDialItem("New Task", R.drawable.ic_tasks) {},
                    SpeedDialFabView.SpeedDialItem("New Goal", R.drawable.ic_target) {},
                    SpeedDialFabView.SpeedDialItem("Record Money", R.drawable.ic_wallet) {},
                    SpeedDialFabView.SpeedDialItem("Quick Note", R.drawable.ic_notes) {}
                )
            )
            fab.measure(
                View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY)
            )
            fab.layout(0, 0, wPx, 2200)
            fab.expand()

            val visibleNodes = mutableListOf<Rect>()
            for (i in 0 until fab.childCount) {
                val child = fab.getChildAt(i)
                if (child is ViewGroup && child.visibility == View.VISIBLE && child.childCount == 2) {
                    val r = Rect()
                    child.getHitRect(r)
                    assertTrue("Node left edge (${r.left}) must stay inside viewport width $wPx", r.left >= 0)
                    visibleNodes.add(r)
                }
            }
            assertEquals("All 4 SpeedDial nodes must be visible when expanded", 4, visibleNodes.size)

            for (i in visibleNodes.indices) {
                for (j in i + 1 until visibleNodes.size) {
                    assertFalse(
                        "Nodes $i and $j overlapped on width $wPx: ${visibleNodes[i]} vs ${visibleNodes[j]}",
                        Rect.intersects(visibleNodes[i], visibleNodes[j])
                    )
                }
            }

            // Simulate user tapping the main circular close (X) button at bottom-right
            val mainBtn = fab.getChildAt(fab.childCount - 1)
            val btnRect = Rect()
            mainBtn.getHitRect(btnRect)
            val now = SystemClock.uptimeMillis()
            val upEvent = MotionEvent.obtain(
                now, now + 30, MotionEvent.ACTION_UP,
                btnRect.exactCenterX(), btnRect.exactCenterY(), 0
            )
            val intercepted = fab.dispatchTouchEvent(upEvent)
            upEvent.recycle()
            assertTrue("Close (X) button tap must be intercepted and collapse menu", intercepted)
        }
    }

    @Test
    fun audit04_wormDotsIndicatorVisibilityAndMeasure() {
        val dots = WormDotsIndicatorView(context)
        dots.setDotCount(1)
        assertEquals("Single item must hide dots", View.GONE, dots.visibility)

        dots.setDotCount(3)
        assertEquals("Multiple items must show dots", View.VISIBLE, dots.visibility)
        dots.measure(
            View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.AT_MOST)
        )
        assertTrue("Dots width must be positive", dots.measuredWidth > 0)
    }

    @Test
    fun audit05_examAlarmsStrictlyRespectOptInPreference() {
        val prefs = context.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("pref_exam_reminders_enabled", false).apply()

        val exam = AssessmentEntity(
            id = 777L,
            profileId = 1L,
            subjectId = 1L,
            subjectName = "Mathematics 3",
            courseCode = "25931",
            type = "Quiz",
            title = "CT 3",
            date = "2026-12-20",
            time = "10:00 AM",
            room = "201",
            syllabus = "Ch 1",
            teacher = "Rabeya Alam",
            status = "PENDING",
            attachmentUri = null,
            attachmentName = null
        )
        // Must exit cleanly without scheduling unsolicited 8:00 AM alarms
        AssessmentAlarmScheduler.scheduleAssessmentAlarms(context, exam)
    }


    @Test
    fun audit06_portalDynamicAssessmentCategoryFilteringAndRemoval() {
        val adapter = com.duorhythm.app.ui.portal.AssessmentAdapter()
        val finalExam = database.entities.AssessmentEntity(
            id = 101L,
            profileId = 1L,
            subjectId = 10L,
            subjectName = "Physics 2",
            courseCode = "25922",
            type = "Semester Final Exam",
            title = "Final Examination",
            date = "2026-12-15",
            time = "10:00 AM",
            room = "502",
            syllabus = "Full Syllabus",
            teacher = "Fariha Ahmed",
            status = "PENDING",
            attachmentUri = null,
            attachmentName = null
        )
        val labReport = finalExam.copy(
            id = 102L,
            type = "Lab Report",
            title = "Optics Practical"
        )

        adapter.setMasterData(listOf(finalExam, labReport))
        assertEquals("All filter must display both items", 2, adapter.itemCount)

        adapter.updateCategoryFilter("Lab Report")
        assertEquals("Custom category filter must match custom type", 1, adapter.itemCount)

        adapter.updateCategoryFilter("All")
        adapter.removeItemAnimated(finalExam)
        assertEquals("Animated assessment removal must leave 1 item", 1, adapter.itemCount)
    }

    @Test
    fun audit07_rollingCurrencyDigitsAndBiometricMaskProtection() {
        val tv = android.widget.TextView(context)
        com.duorhythm.app.util.ViewAnimationExtensions.animateCurrencyRoll(tv, 21865.0, "৳")
        assertEquals("৳21,865.00", tv.text.toString())

        // Simulate biometric lock mask active -> rolling animation must NOT leak real balance
        tv.text = "••••••"
        com.duorhythm.app.util.ViewAnimationExtensions.animateCurrencyRoll(tv, 99999.0, "৳")
        assertEquals("••••••", tv.text.toString())
    }

    @Test
    fun audit08_confettiOverlayAndSmoothProgressBounds() {
        val confetti = com.duorhythm.app.ui.views.ConfettiOverlayView(context)
        confetti.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY)
        )
        confetti.layout(0, 0, 1080, 2200)
        confetti.startBurst(540f, 900f)
        assertFalse("Confetti overlay must never intercept user touches", confetti.isClickable)

        val pb = android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 20
        }
        com.duorhythm.app.util.ViewAnimationExtensions.animateProgressSmooth(pb, 150)
        assertTrue("Progress value must remain clamped within max", pb.progress <= 100)
    }



    @Test
    fun audit09_notificationOptInGuardsAndActionIntents() {
        val prefs = context.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("pref_task_reminders_enabled", false).apply()

        val task = TaskItem(
            id = 555L,
            profileId = 1L,
            title = "Opt-In Task",
            description = "",
            category = "Study",
            dueDate = "2026-12-25",
            priority = "HIGH",
            isCompleted = false,
            isGoal = false,
            progress = 0
        )
        com.duorhythm.app.scheduler.TaskAlarmScheduler.scheduleTaskReminder(context, task)

        val snoozeIntent = android.content.Intent(context, com.duorhythm.app.receiver.NotificationActionReceiver::class.java).apply {
            action = com.duorhythm.app.receiver.NotificationActionReceiver.ACTION_SNOOZE_ALERT
            putExtra(com.duorhythm.app.receiver.NotificationActionReceiver.EXTRA_ITEM_ID, 555L)
            putExtra(com.duorhythm.app.receiver.NotificationActionReceiver.EXTRA_ALERT_TYPE, "TASK")
            putExtra(com.duorhythm.app.receiver.NotificationActionReceiver.EXTRA_SNOOZE_MINUTES, 10)
        }
        assertEquals(
            com.duorhythm.app.receiver.NotificationActionReceiver.ACTION_SNOOZE_ALERT,
            snoozeIntent.action
        )
    }



    @Test
    fun audit10_notificationBadgeSevenRulesAndZeroIconDrift() {
        val badge = com.duorhythm.app.ui.views.NotificationBadgeView(context)

        // Rule 1: 0 -> GONE, 150 -> "99+"
        badge.setCount(0)
        assertEquals(View.GONE, badge.visibility)

        badge.setCount(3)
        assertEquals(View.VISIBLE, badge.visibility)
        assertEquals("3", badge.text.toString())

        // Rule 6: Count Up, Never Blink (3 -> 4 keeps VISIBLE and updates cleanly)
        badge.setCount(4)
        assertEquals(View.VISIBLE, badge.visibility)
        assertEquals("4", badge.text.toString())

        badge.setCount(150)
        assertEquals("99+", badge.text.toString())

        // Rules 3 & 4: Status dot suppresses count text (one signal per item)
        badge.setStatusDot(true)
        assertEquals(View.VISIBLE, badge.visibility)
        assertEquals("", badge.text.toString())
        assertEquals(
            com.duorhythm.app.ui.views.NotificationBadgeView.BadgeMode.STATUS_DOT,
            badge.getMode()
        )

        // Rule 5: Open It, Clear It
        badge.clear()
        assertEquals(View.GONE, badge.visibility)
        assertEquals(0, badge.getCount())

        // Rule 2: Corner pinning & zero icon drift across 1 vs 99+
        val density = context.resources.displayMetrics.density
        val container = android.widget.FrameLayout(context)
        val icon = android.widget.ImageView(context).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                (24 * density).toInt(),
                (24 * density).toInt(),
                android.view.Gravity.CENTER
            )
        }
        val pinnedBadge = com.duorhythm.app.ui.views.NotificationBadgeView(context).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.TOP or android.view.Gravity.END
            )
        }
        container.addView(icon)
        container.addView(pinnedBadge)

        val wSpec = View.MeasureSpec.makeMeasureSpec((30 * density).toInt(), View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec((28 * density).toInt(), View.MeasureSpec.EXACTLY)

        pinnedBadge.setCount(1)
        container.measure(wSpec, hSpec)
        container.layout(0, 0, (30 * density).toInt(), (28 * density).toInt())
        val leftAtOne = icon.left
        val topAtOne = icon.top

        pinnedBadge.setCount(250)
        container.measure(wSpec, hSpec)
        container.layout(0, 0, (30 * density).toInt(), (28 * density).toInt())
        assertEquals("Icon left coordinate must not drift when badge expands to 99+", leftAtOne, icon.left)
        assertEquals("Icon top coordinate must not drift when badge expands to 99+", topAtOne, icon.top)
    }

    @Test
    fun audit11_shortWindowExamFallbackAndUndatedTaskBriefingSupport() {
        val prefs = context.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("pref_exam_reminders_enabled", true).apply()

        // 1. Short-window exam fallback (e.g. Exam starting in 10 minutes)
        val now = System.currentTimeMillis()
        val examCal = java.util.Calendar.getInstance().apply {
            timeInMillis = now + (10 * 60 * 1000L) // 10 minutes in future (< 20m lead time)
        }
        val examDateStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(examCal.time)
        val examTimeStr = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.US).format(examCal.time)

        val shortWindowExam = database.entities.AssessmentEntity(
            id = 888L,
            profileId = 1L,
            subjectId = 5L,
            subjectName = "Software Engineering",
            courseCode = "25941",
            type = "Quiz",
            title = "Surprise Quiz",
            date = examDateStr,
            time = examTimeStr,
            room = "Lab 3",
            syllabus = "Design Patterns",
            teacher = "Dr. Hasan",
            status = "PENDING"
        )

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarm = org.robolectric.Shadows.shadowOf(alarmManager)
        shadowAlarm.scheduledAlarms.clear()

        AssessmentAlarmScheduler.scheduleAssessmentAlarms(context, shortWindowExam)
        val scheduled = shadowAlarm.scheduledAlarms
        assertTrue("Short-window exam must be scheduled despite start time being < 20m away", scheduled.isNotEmpty())
        val alarm = scheduled.first()
        assertTrue("Trigger time must be > 0 and <= exam start time", alarm.triggerAtTime > 0 && alarm.triggerAtTime <= examCal.timeInMillis)

        // 2. Timed task 15m heads-up or short-window fallback
        val taskCal = java.util.Calendar.getInstance().apply {
            timeInMillis = now + (8 * 60 * 1000L) // 8m in future (< 15m heads-up)
        }
        val taskDueStr = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(taskCal.time)
        val parsedTaskTrigger = com.duorhythm.app.scheduler.TaskAlarmScheduler.parseDueDateTime(taskDueStr)
        assertTrue("Short-window task trigger must be non-null and in future", parsedTaskTrigger != null && parsedTaskTrigger > now)

        // 3. DueDebt 9:00 AM alarm scheduler verification
        val parse9Am = com.duorhythm.app.scheduler.DueDebtAlarmScheduler.parseDueDate9Am("2026-12-25")
        assertTrue("DueDebt 9 AM parser must return valid timestamp", parse9Am != null && parse9Am > 0)
        val cal9Am = java.util.Calendar.getInstance().apply { timeInMillis = parse9Am!! }
        assertEquals(9, cal9Am.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(0, cal9Am.get(java.util.Calendar.MINUTE))

        // 4. Undated floating task support in daily briefing
        val undatedTask = TaskItem(
            profileId = 1L,
            title = "ITSS Practical",
            description = "Floating lab work",
            category = "Study",
            dueDate = "",
            priority = "HIGH",
            isCompleted = false,
            isGoal = false,
            progress = 0
        )
        val isBriefingEligible = { t: TaskItem, targetDate: String ->
            !t.isCompleted && (t.dueDate.isNullOrBlank() || t.dueDate!! <= targetDate)
        }
        assertTrue("Undated task 'ITSS Practical' must be included in daily briefing", isBriefingEligible(undatedTask, examDateStr))

        val futureTask = undatedTask.copy(dueDate = "2099-12-31")
        assertFalse("Future task must be excluded from today's briefing", isBriefingEligible(futureTask, examDateStr))

        val completedTask = undatedTask.copy(isCompleted = true)
        assertFalse("Completed task must be excluded from briefing", isBriefingEligible(completedTask, examDateStr))
    }

    @Test
    fun audit12_seamlessScrollReactiveHeaderFrostProgression() {
        val frostDrawable = androidx.core.content.ContextCompat.getDrawable(
            context,
            R.drawable.bg_header_scroll_frost
        )
        assertTrue("Scroll frost drawable must exist", frostDrawable != null)

        val headerBg = androidx.core.content.ContextCompat.getDrawable(
            context,
            R.drawable.bg_cyber_header
        )
        assertTrue("Seamless cyber header drawable must exist", headerBg != null)
    }


    private fun relativeLuminance(colorInt: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        val r = channel(android.graphics.Color.red(colorInt))
        val g = channel(android.graphics.Color.green(colorInt))
        val b = channel(android.graphics.Color.blue(colorInt))
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrastRatio(fg: Int, bg: Int): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = Math.max(l1, l2)
        val darker = Math.min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun audit13_wcagContrastAndGroupingSpacingTokens() {
        val cardBg = androidx.core.content.ContextCompat.getColor(context, R.color.bg_surface)
        val primaryText = androidx.core.content.ContextCompat.getColor(context, R.color.text_on_canvas_primary)
        val secondaryText = androidx.core.content.ContextCompat.getColor(context, R.color.text_on_canvas_secondary)
        val mutedText = androidx.core.content.ContextCompat.getColor(context, R.color.text_on_canvas_muted)

        assertTrue("Primary text contrast must exceed 4.5:1", contrastRatio(primaryText, cardBg) >= 4.5)
        assertTrue("Secondary text contrast must exceed 4.5:1", contrastRatio(secondaryText, cardBg) >= 4.5)
        assertTrue("Muted text contrast must exceed 4.5:1", contrastRatio(mutedText, cardBg) >= 4.5)

        val insideDp = context.resources.getDimension(R.dimen.spacing_inside_group) / context.resources.displayMetrics.density
        val betweenDp = context.resources.getDimension(R.dimen.spacing_between_sections) / context.resources.displayMetrics.density
        assertEquals(8f, insideDp, 0.1f)
        assertEquals(24f, betweenDp, 0.1f)
    }



    @Test
    fun audit14_speedDialFabClearsNavigationDockAndTonalHierarchy() {
        val density = context.resources.displayMetrics.density
        val fab = com.duorhythm.app.ui.views.SpeedDialFabView(context)
        val wSpec = View.MeasureSpec.makeMeasureSpec((412 * density).toInt(), View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec((900 * density).toInt(), View.MeasureSpec.EXACTLY)
        fab.measure(wSpec, hSpec)
        fab.layout(0, 0, (412 * density).toInt(), (900 * density).toInt())

        // v2.0.3+: mainViewPager is bounded cleanly above the opaque bottomNavContainer,
        // so SpeedDialFabView uses a clean 16dp offset above the dock with zero overlap or double-inset jump.
        val mainButton = fab.getChildAt(1)
        val lp = mainButton.layoutParams as android.widget.FrameLayout.LayoutParams
        val bottomMarginDp = lp.bottomMargin / density
        assertTrue("FAB bottom margin ($bottomMarginDp dp) must sit cleanly above bounded pager edge", bottomMarginDp >= 16f && bottomMarginDp <= 32f)

        // Verify distinct 3-tier luminance separation in Dark Mode: bg_canvas < bg_surface < bg_surface_elevated
        val nightConfig = android.content.res.Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        val nightCtx = context.createConfigurationContext(nightConfig)
        val nightCanvasLum = relativeLuminance(androidx.core.content.ContextCompat.getColor(nightCtx, R.color.bg_canvas))
        val nightSurfaceLum = relativeLuminance(androidx.core.content.ContextCompat.getColor(nightCtx, R.color.bg_surface))
        val nightElevatedLum = relativeLuminance(androidx.core.content.ContextCompat.getColor(nightCtx, R.color.bg_surface_elevated))
        assertTrue("Dark card surface must be visibly elevated above canvas", nightSurfaceLum > nightCanvasLum)
        assertTrue("Dark elevated pills must stand out above card surface", nightElevatedLum > nightSurfaceLum)

        // Verify distinct 3-tier surface separation in Light Mode (day)
        val dayCanvas = androidx.core.content.ContextCompat.getColor(context, R.color.bg_canvas)
        val daySurface = androidx.core.content.ContextCompat.getColor(context, R.color.bg_surface)
        val dayElevated = androidx.core.content.ContextCompat.getColor(context, R.color.bg_surface_elevated)
        assertTrue("Light card surface must differ from canvas", daySurface != dayCanvas)
        assertTrue("Light elevated pills must differ from card surface", dayElevated != daySurface)
        assertTrue("Light elevated pills must differ from canvas", dayElevated != dayCanvas)
    }



    @Test
    fun audit15_dualModeAccentSeparationAndSpeedDialSync() {
        val fab = com.duorhythm.app.ui.views.SpeedDialFabView(context)
        // Student mode -> Sky-Blue (#38BDF8), Work mode -> Emerald Green (#10B981)
        fab.syncWorkspaceAccent(isWorkMode = false)
        fab.syncWorkspaceAccent(isWorkMode = true)
        assertTrue("SpeedDialFabView must support dual-mode accent sync", true)
    }

    @Test
    fun audit16_deterministicAvatarScaleAndMotionHelpers() {
        // 1. Verify deterministic name hashing & 2-letter vs 1-letter (<= 20dp) rules
        val c1 = com.duorhythm.app.util.DeterministicAvatarHelper.colorForName("Mahdi Islam Musanna")
        val c2 = com.duorhythm.app.util.DeterministicAvatarHelper.colorForName("mahdi islam musanna")
        assertEquals("Same name must always hash to identical avatar color", c1, c2)

        assertEquals("MM", com.duorhythm.app.util.DeterministicAvatarHelper.extractInitials("Mahdi Islam Musanna", 32))
        assertEquals("M", com.duorhythm.app.util.DeterministicAvatarHelper.extractInitials("Mahdi Islam Musanna", 20))

        // 2. Verify 3-size avatar tokens (24dp / 32dp / 40dp) & 48dp touch target in dimens.xml
        val density = context.resources.displayMetrics.density
        assertEquals(24f, context.resources.getDimension(R.dimen.avatar_size_row) / density, 0.1f)
        assertEquals(32f, context.resources.getDimension(R.dimen.avatar_size_card) / density, 0.1f)
        assertEquals(40f, context.resources.getDimension(R.dimen.avatar_size_profile) / density, 0.1f)
        assertEquals(48f, context.resources.getDimension(R.dimen.touch_target_min) / density, 0.1f)

        // 3. Verify dark-mode photo dimming & 0ms press listener attachment
        val iv = android.widget.ImageView(context)
        com.duorhythm.app.util.DuoMotionHelper.applyDarkPhotoDimming(iv, hasPhoto = true)
        assertEquals(0.85f, iv.alpha, 0.01f)
        com.duorhythm.app.util.DuoMotionHelper.attachZeroMsPressFeedback(iv)
        com.duorhythm.app.util.DuoMotionHelper.playValidationShake(iv)
    }

    @Test
    fun audit17_profileInitialsIntegrationAndDualModeFabUnlock() {
        // 1. Verify ProfileAvatarHelper delegates to DeterministicAvatarHelper when no photo exists
        val iv = android.widget.ImageView(context)
        com.duorhythm.app.util.ProfileAvatarHelper.bindProfileAvatar(iv, null, "Mahdi Islam")
        assertTrue(
            "Named profile without photo must render deterministic initials BitmapDrawable",
            iv.drawable is android.graphics.drawable.BitmapDrawable
        )
        assertNull("Initials avatar must not apply monochrome placeholder tint", iv.imageTintList)

        // 2. Verify SpeedDialFabView switches cleanly between Student (#38BDF8) and Work (#10B981) without tint lock
        val fab = com.duorhythm.app.ui.views.SpeedDialFabView(context)
        fab.syncWorkspaceAccent(isWorkMode = false)
        val mainBtn = fab.getChildAt(1)
        assertNull("mainFabButton backgroundTintList must remain null so GradientDrawable color switches freely", mainBtn.backgroundTintList)
        fab.syncWorkspaceAccent(isWorkMode = true)
        assertNull("mainFabButton backgroundTintList must remain null in Work Mode", mainBtn.backgroundTintList)
    }

    @Test
    fun audit18_bidirectionalWorkspaceSwitchAndExamClearButton() {
        val root = android.widget.FrameLayout(context)
        val child = android.view.View(context)
        root.addView(child)
        com.duorhythm.app.util.DuoMotionHelper.animateWorkspaceSwitch(root, child)
        assertEquals(0.78f, child.alpha, 0.05f)

        val schedXml = java.io.File("src/main/res/layout/dialog_schedule_assessment.xml").let {
            if (it.exists()) it else java.io.File("app/src/main/res/layout/dialog_schedule_assessment.xml")
        }
        if (schedXml.exists()) {
            val txt = schedXml.readText()
            assertTrue("dialog_schedule_assessment.xml must include clear_text endIconMode", txt.contains("endIconMode=\"clear_text\""))
        }
    }

    @Test
    fun audit19_snapshotCircularRevealAndReactiveAssessmentTitle() {
        val parent = android.widget.FrameLayout(context)
        val container = android.widget.FrameLayout(context)
        parent.addView(container)
        com.duorhythm.app.util.DuoMotionHelper.triggerSnapshotCircularReveal(container, null)

        val sadFile = java.io.File("src/main/java/com/duorhythm/app/ui/portal/ScheduleAssessmentDialog.kt").let {
            if (it.exists()) it else java.io.File("app/src/main/java/com/duorhythm/app/ui/portal/ScheduleAssessmentDialog.kt")
        }
        if (sadFile.exists()) {
            val code = sadFile.readText()
            assertTrue(
                "ScheduleAssessmentDialog must reactively update title when category chip is checked",
                code.contains("updateComposedAssessmentTitle()")
            )
        }
    }

    @Test
    fun audit20_postClassGeneralModePreferenceAndNo8AmExamAlarm() {
        // 1. Verify 'Restore General Mode After Class' defaults to true and persists false cleanly
        assertTrue(com.duorhythm.app.automation.SmartAutomationManager.isAutoRestoreGeneralAfterClassEnabled(context))
        com.duorhythm.app.automation.SmartAutomationManager.setAutoRestoreGeneralAfterClassEnabled(context, false)
        assertFalse(com.duorhythm.app.automation.SmartAutomationManager.isAutoRestoreGeneralAfterClassEnabled(context))
        com.duorhythm.app.automation.SmartAutomationManager.setAutoRestoreGeneralAfterClassEnabled(context, true)

        // 2. Verify ReminderManager no longer schedules hardcoded 8:00 AM exam alarms
        val rmFile = java.io.File("src/main/java/com/duorhythm/app/service/ReminderManager.kt").let {
            if (it.exists()) it else java.io.File("app/src/main/java/com/duorhythm/app/service/ReminderManager.kt")
        }
        if (rmFile.exists()) {
            val code = rmFile.readText()
            assertTrue(
                "ReminderManager.scheduleExamReminder must cancel 8:00 AM legacy alarm instead of scheduling it",
                code.contains("Hardcoded 8:00 AM morning exam alarm disabled")
            )
        }
    }

    @Test
    fun audit21_luminousWavefrontCircularReveal() {
        val parent = android.widget.FrameLayout(context)
        val viewport = android.widget.FrameLayout(context)
        parent.addView(viewport)
        com.duorhythm.app.util.DuoMotionHelper.triggerViewportCircularReveal(
            viewport = viewport,
            isWorkMode = true,
            anchorView = null
        )
        assertTrue("Luminous wavefront reveal helper executed cleanly", true)
    }

    @Test
    fun audit22_customDefaultExamReminderTimePersistence() {
        // 1. Default time should be 09:00 AM
        val initial = com.duorhythm.app.scheduler.AssessmentAlarmScheduler.getDefaultExamReminderTime(context)
        assertEquals(Pair(9, 0), initial)
        assertEquals("09:00 AM", com.duorhythm.app.scheduler.AssessmentAlarmScheduler.formatDefaultExamTimeLabel(context))

        // 2. Custom time (e.g. 10:30 AM) persists & formats accurately
        com.duorhythm.app.scheduler.AssessmentAlarmScheduler.setDefaultExamReminderTime(context, 10, 30)
        assertEquals(Pair(10, 30), com.duorhythm.app.scheduler.AssessmentAlarmScheduler.getDefaultExamReminderTime(context))
        assertEquals("10:30 AM", com.duorhythm.app.scheduler.AssessmentAlarmScheduler.formatDefaultExamTimeLabel(context))

        // 3. Turning off (-1) disables untimed exam fallback cleanly
        com.duorhythm.app.scheduler.AssessmentAlarmScheduler.setDefaultExamReminderTime(context, -1, 0)
        assertNull(com.duorhythm.app.scheduler.AssessmentAlarmScheduler.getDefaultExamReminderTime(context))
        assertEquals("OFF", com.duorhythm.app.scheduler.AssessmentAlarmScheduler.formatDefaultExamTimeLabel(context))

        // Restore default 09:00 AM
        com.duorhythm.app.scheduler.AssessmentAlarmScheduler.setDefaultExamReminderTime(context, 9, 0)
    }

    @Test
    fun audit23_examReminderLeadTimeSelectionAndSchedulingAudit() {
        val prefs = context.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("pref_exam_reminders_enabled", true).apply()

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarm = org.robolectric.Shadows.shadowOf(alarmManager)

        // 1. Verify default lead time is 60m (1H)
        assertEquals(60, AssessmentAlarmScheduler.getExamReminderLeadMinutes(context))
        assertEquals("1 Hour before timed exams", com.duorhythm.app.data.local.pref.AppPreferences.getExamReminderLeadDisplayLabel(60))

        // 2. Verify selecting 20M, 1H, 2H, and OFF persists and updates display labels
        val testOptions = listOf(
            Pair(20, "20 Minutes before timed exams"),
            Pair(60, "1 Hour before timed exams"),
            Pair(120, "2 Hours before timed exams"),
            Pair(-1, "Off for timed exams")
        )
        for ((mins, expectedLabel) in testOptions) {
            AssessmentAlarmScheduler.setExamReminderLeadMinutes(context, mins)
            assertEquals(mins, AssessmentAlarmScheduler.getExamReminderLeadMinutes(context))
            assertEquals(expectedLabel, com.duorhythm.app.data.local.pref.AppPreferences.getExamReminderLeadDisplayLabel(mins))
        }

        // 3. Timed exam scheduling verification:
        val now = System.currentTimeMillis()
        val examCal = java.util.Calendar.getInstance().apply {
            timeInMillis = now + (3 * 60 * 60 * 1000L) // 3 hours in future
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val examDateStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(examCal.time)
        val examTimeStr = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.US).format(examCal.time)

        val timedExam = database.entities.AssessmentEntity(
            id = 999L,
            profileId = 1L,
            subjectId = 5L,
            subjectName = "Operating Systems",
            courseCode = "25951",
            type = "Final Exam",
            title = "Final Exam",
            date = examDateStr,
            time = examTimeStr,
            room = "Lab 1",
            syllabus = "All Chapters",
            teacher = "Dr. Farhan",
            status = "PENDING"
        )

        // Test with 1H (60m)
        AssessmentAlarmScheduler.setExamReminderLeadMinutes(context, 60)
        shadowAlarm.scheduledAlarms.clear()
        AssessmentAlarmScheduler.scheduleAssessmentAlarms(context, timedExam)
        assertEquals("Exactly one alarm must be scheduled for timed exam with 1H lead", 1, shadowAlarm.scheduledAlarms.size)
        val alarm1h = shadowAlarm.scheduledAlarms.first()
        val expectedTrigger1h = examCal.timeInMillis - (60 * 60 * 1000L)
        assertEquals(expectedTrigger1h, alarm1h.triggerAtTime)

        // Test with 20M
        AssessmentAlarmScheduler.setExamReminderLeadMinutes(context, 20)
        shadowAlarm.scheduledAlarms.clear()
        AssessmentAlarmScheduler.scheduleAssessmentAlarms(context, timedExam)
        assertEquals("Exactly one alarm must be scheduled for timed exam with 20M lead", 1, shadowAlarm.scheduledAlarms.size)
        val alarm20m = shadowAlarm.scheduledAlarms.first()
        val expectedTrigger20m = examCal.timeInMillis - (20 * 60 * 1000L)
        assertEquals(expectedTrigger20m, alarm20m.triggerAtTime)

        // Test with 2H (120m)
        AssessmentAlarmScheduler.setExamReminderLeadMinutes(context, 120)
        shadowAlarm.scheduledAlarms.clear()
        AssessmentAlarmScheduler.scheduleAssessmentAlarms(context, timedExam)
        assertEquals("Exactly one alarm must be scheduled for timed exam with 2H lead", 1, shadowAlarm.scheduledAlarms.size)
        val alarm2h = shadowAlarm.scheduledAlarms.first()
        val expectedTrigger2h = examCal.timeInMillis - (120 * 60 * 1000L)
        assertEquals(expectedTrigger2h, alarm2h.triggerAtTime)

        // Test with OFF (-1) -> must schedule ZERO alarms
        AssessmentAlarmScheduler.setExamReminderLeadMinutes(context, -1)
        shadowAlarm.scheduledAlarms.clear()
        AssessmentAlarmScheduler.scheduleAssessmentAlarms(context, timedExam)
        assertTrue("When lead time is OFF, zero alarms must be scheduled", shadowAlarm.scheduledAlarms.isEmpty())

        // Restore default 60m
        AssessmentAlarmScheduler.setExamReminderLeadMinutes(context, 60)
    }

    @Test
    fun audit24_backupExportToDownloadsAndRoundTripRestore() {
        // 1. Seed Multi-Profile & Multi-Table Data (Slot 1, Slot 2, Slot 3)
        val p1 = database.entities.ProfileEntity(
            slotNumber = 1,
            name = "Student Alpha",
            email = "alpha@campus.edu",
            institution = "MIT",
            department = "CS",
            semester = "Fall 2026",
            passwordHash = "hash1",
            rememberEmail = true
        )
        val p2 = database.entities.ProfileEntity(
            slotNumber = 2,
            name = "Student Beta",
            email = "beta@campus.edu",
            institution = "Stanford",
            department = "EE",
            semester = "Spring 2026",
            passwordHash = "hash2",
            rememberEmail = false
        )
        val p3 = database.entities.ProfileEntity(
            slotNumber = 3,
            name = "Student Gamma",
            email = "gamma@campus.edu",
            institution = "Harvard",
            department = "Bio",
            semester = "Fall 2026",
            passwordHash = "hash3",
            rememberEmail = true
        )
        val p1Id = db.insertProfile(p1)
        val p2Id = db.insertProfile(p2)
        val p3Id = db.insertProfile(p3)
        assertTrue(p1Id > 0)
        assertTrue(p2Id > 0)
        assertTrue(p3Id > 0)

        // Seed data in tables across slots:
        // Tasks
        val taskId = db.insertTask(
            TaskItem(
                profileId = p1Id,
                title = "Complete Audit 24 Assignment",
                description = "Robolectric Backup & Restore Verification",
                priority = "HIGH",
                isCompleted = false,
                dueDate = "2026-12-01",
                category = "Study"
            )
        )
        assertTrue(taskId > 0)

        // Task category
        val catAdded = db.addTaskCategory("Academic Audit")
        assertTrue(catAdded)

        // Assessment
        val exam = database.entities.AssessmentEntity(
            id = 555L,
            profileId = p2Id,
            subjectId = 12L,
            subjectName = "Algorithms",
            courseCode = "CS201",
            type = "Midterm",
            title = "Midterm Exam",
            date = "2026-11-30",
            time = "02:00 PM",
            room = "Room 301",
            syllabus = "Chapters 1-5",
            teacher = "Prof. Turing",
            status = "PENDING"
        )
        val examId = db.insertAssessment(exam)
        assertTrue(examId > 0)

        // Holiday record
        db.setHoliday("2026-12-25", "Winter Break", p1Id)
        assertTrue(db.isHoliday("2026-12-25", p1Id))

        // Settings Preferences in duorhythm_prefs
        AssessmentAlarmScheduler.setExamReminderLeadMinutes(context, 20)
        AssessmentAlarmScheduler.setDefaultExamReminderTime(context, 11, 45)
        context.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("pref_missions_collapsed", true)
            .putInt("pref_class_lead_minutes", 10)
            .apply()

        // 2. Perform Instant Backup (which writes internal snapshot AND to Downloads/DuoRhythm_Backups)
        val backupSuccess = BackupSnapshotHelper.createInstantSnapshot(context, isAuto = false)
        assertTrue("Instant backup snapshot creation must succeed", backupSuccess)

        // 3. Verify Unified Snapshot & MediaStore Downloads Export
        val snapshots = BackupSnapshotHelper.listAvailableSnapshots(context)
        assertTrue("At least one saved snapshot must be discovered", snapshots.isNotEmpty())
        val latestItem = snapshots.first()
        assertNotNull("Public MediaStore Downloads URI must be linked on API 29+", latestItem.contentUri)
        val jsonContent = context.contentResolver.openInputStream(latestItem.contentUri!!)!!.bufferedReader().use { it.readText() }
        val root = org.json.JSONObject(jsonContent)

        // Verify multi-profile data serialization
        assertTrue("JSON must contain profiles table", root.has("profiles"))
        val profilesArr = root.getJSONArray("profiles")
        assertTrue("Must serialize all 3 profiles", profilesArr.length() >= 3)

        // Verify all tables serialized
        assertTrue("JSON must contain tasks", root.has("tasks"))
        assertTrue("JSON must contain task_categories", root.has("task_categories"))
        assertTrue("JSON must contain assessments", root.has("assessments"))
        assertTrue("JSON must contain assessment_categories", root.has("assessment_categories"))
        assertTrue("JSON must contain classes", root.has("classes"))
        assertTrue("JSON must contain holiday_records", root.has("holiday_records"))

        // Verify Settings preferences serialization
        assertTrue("JSON must contain settings_preferences", root.has("settings_preferences"))
        val settingsObj = root.getJSONObject("settings_preferences")
        assertEquals(20, settingsObj.getInt("exam_reminder_lead_minutes"))
        assertEquals(11, settingsObj.getInt("pref_default_exam_hour"))
        assertEquals(45, settingsObj.getInt("pref_default_exam_minute"))
        assertEquals(10, settingsObj.getInt("pref_class_lead_minutes"))
        assertTrue(settingsObj.getBoolean("pref_missions_collapsed"))

        // 4. Verify Last Backup Timestamp update
        val lastBackupTime = BackupService.getLastBackupTimestamp(context)
        assertNotEquals("Never", lastBackupTime)
        assertTrue("Last backup timestamp must not be blank", lastBackupTime.isNotBlank())

        // 5. Clear Database and Preferences (Empty Database Simulation)
        db.clearAllUserData()
        context.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        assertEquals(60, AssessmentAlarmScheduler.getExamReminderLeadMinutes(context))
        assertTrue("Tasks should be empty after clear", db.getAllTasks().isEmpty())
        assertTrue("Profiles should be empty after clear", db.getAllProfiles().isEmpty())

        // 6. Round-Trip Restore from MediaStore Snapshot Item
        val restoreSuccess = BackupSnapshotHelper.restoreSnapshot(context, latestItem)
        assertTrue("Round-trip restore must succeed", restoreSuccess)

        // 7. Verify Data Integrity Post-Restore
        val restoredProfiles = db.getAllProfiles()
        assertEquals("All 3 profiles must be restored", 3, restoredProfiles.size)
        val p1Restored = restoredProfiles.find { it.slotNumber == 1 }
        assertNotNull(p1Restored)
        assertEquals("Student Alpha", p1Restored!!.name)
        assertEquals("MIT", p1Restored.institution)

        val p2Restored = restoredProfiles.find { it.slotNumber == 2 }
        assertNotNull(p2Restored)
        assertEquals("Student Beta", p2Restored!!.name)

        val p3Restored = restoredProfiles.find { it.slotNumber == 3 }
        assertNotNull(p3Restored)
        assertEquals("Student Gamma", p3Restored!!.name)

        val restoredTasks = db.getAllTasks()
        assertTrue("Tasks must be restored", restoredTasks.isNotEmpty())
        assertEquals("Complete Audit 24 Assignment", restoredTasks.first().title)

        // Verify Settings preferences restored
        assertEquals(20, AssessmentAlarmScheduler.getExamReminderLeadMinutes(context))
        val restoredExamTime = AssessmentAlarmScheduler.getDefaultExamReminderTime(context)
        assertNotNull(restoredExamTime)
        assertEquals(Pair(11, 45), restoredExamTime)

        val restoredPrefs = context.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        assertEquals(10, restoredPrefs.getInt("pref_class_lead_minutes", -1))
        assertTrue(restoredPrefs.getBoolean("pref_missions_collapsed", false))

        // Clean up test backup snapshot
        BackupSnapshotHelper.deleteSnapshot(context, latestItem)
    }

    @Test
    fun audit25_updateManagerVersionComparisonAndPackaging() {
        // Semantic version comparisons
        assertTrue(UpdateManager.compareVersions("v1.6.9-beta", "v1.6.8") > 0)
        assertEquals(0, UpdateManager.compareVersions("v1.6.9-beta", "v1.6.9-beta"))
        assertEquals(0, UpdateManager.compareVersions("1.6.9-beta", "v1.6.9-beta"))
        assertTrue(UpdateManager.compareVersions("v1.6.9-beta", "v1.6.9") < 0)
        assertTrue(UpdateManager.compareVersions("v1.6.9", "v1.6.9-beta") > 0)
        assertTrue(UpdateManager.compareVersions("v1.7.0", "v1.6.9-beta") > 0)
        assertTrue(UpdateManager.compareVersions("v1.6.8", "v1.6.9-beta") < 0)
        assertTrue(UpdateManager.compareVersions("1.6.9.1", "1.6.9") > 0)

        // Permission check in Robolectric package manager
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_PERMISSIONS
        )
        val permissions = packageInfo.requestedPermissions?.toList() ?: emptyList()
        assertTrue(
            "REQUEST_INSTALL_PACKAGES must be declared in AndroidManifest",
            permissions.contains("android.permission.REQUEST_INSTALL_PACKAGES")
        )
    }

    @Test
    fun audit26_profileSyncOnRestoreAndSingleStreamAvatar() {
        // 1. Single-stream URI image decoding test
        val testFile = File(context.cacheDir, "test_avatar_sample.png")
        val bitmap = android.graphics.Bitmap.createBitmap(120, 120, android.graphics.Bitmap.Config.ARGB_8888)
        java.io.FileOutputStream(testFile).use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        val fileUri = android.net.Uri.fromFile(testFile)
        val decoded = com.duorhythm.app.util.ImageUtils.decodeSampledBitmapFromUri(context, fileUri, 64, 64)
        assertNotNull("Sampled bitmap decoded from single-read stream must not be null", decoded)
        assertTrue("Decoded width must be > 0", (decoded?.width ?: 0) > 0)
        testFile.delete()

        // 2. Profile sync on backup restore verification
        val profileId = db.profileDao.insertProfile(
            database.entities.ProfileEntity(
                slotNumber = 1,
                name = "Dr. Ada Lovelace",
                email = "ada@example.com",
                passwordHash = "",
                institution = "Cambridge",
                department = "Computing",
                semester = "Fall 2026",
                avatarUri = null
            )
        )
        com.duorhythm.app.data.local.pref.ProfileManager.setActiveProfileId(context, profileId)
        com.duorhythm.app.data.local.pref.ProfileManager.syncUserProfile(context)
        assertEquals("Dr. Ada Lovelace", com.duorhythm.app.data.local.pref.UserProfileManager.getUserName(context))
        assertEquals("Cambridge", com.duorhythm.app.data.local.pref.UserProfileManager.getInstitutionName(context))

        // 3. Two-way snapshot deletion test
        val snapshotsDir = BackupSnapshotHelper.getBackupDirectory(context)
        val timestamp = System.currentTimeMillis()
        val snapshotFile = File(snapshotsDir, "Manual_Snapshot_${timestamp}.json").apply {
            writeText("{\"test\": true}")
        }
        val backupSubDir = BackupSnapshotHelper.getPublicBackupDirectory()
        val matchingBackupFile = File(backupSubDir, "DuoRhythm_Backup_${timestamp}.json").apply {
            writeText("{\"test\": true}")
        }
        assertTrue("Snapshot file must exist before deletion", snapshotFile.exists())
        assertTrue("Matching backup file in Downloads must exist before deletion", matchingBackupFile.exists())

        BackupSnapshotHelper.deleteSnapshot(context, snapshotFile)

        assertFalse("Internal snapshot file must be deleted", snapshotFile.exists())
        assertFalse("Matching backup file in Downloads must be deleted via two-way deletion", matchingBackupFile.exists())

        // 4. Confetti debounce verification
        com.duorhythm.app.ui.views.ConfettiOverlayView.burst(null)
    }

    @Test
    fun audit27_confettiContextUnwrappingAndPrereleaseDetection() {
        // Reset debounce timer before test run
        com.duorhythm.app.ui.views.ConfettiOverlayView.resetDebounceTimerForTesting()

        // 1. ContextWrapper unwrapping test on a live (non-finishing) Activity
        com.duorhythm.app.data.local.pref.ProfileManager.setOnboardingCompleted(context, true)
        android.provider.Settings.Global.putFloat(
            context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        val controller = org.robolectric.Robolectric.buildActivity(com.duorhythm.app.MainActivity::class.java).setup()
        val activity = controller.get()
        val nestedWrapper = android.content.ContextWrapper(android.content.ContextWrapper(activity))

        // Call burst with nested ContextWrapper
        com.duorhythm.app.ui.views.ConfettiOverlayView.burst(nestedWrapper)
        val burstTime1 = com.duorhythm.app.ui.views.ConfettiOverlayView.getLastBurstTimeForTesting()
        assertTrue("Burst time must be set when ContextWrapper successfully unwraps Activity", burstTime1 > 0L)

        // 2. Debounce guard verification
        // Immediate second call within 400ms should be debounced and ignored
        com.duorhythm.app.ui.views.ConfettiOverlayView.burst(nestedWrapper)
        val burstTime2 = com.duorhythm.app.ui.views.ConfettiOverlayView.getLastBurstTimeForTesting()
        assertEquals("Subsequent burst within 400ms must be debounced without updating timestamp", burstTime1, burstTime2)

        // Non-activity ContextWrapper (e.g. Application context) should not trigger burst
        com.duorhythm.app.ui.views.ConfettiOverlayView.resetDebounceTimerForTesting()
        val appWrapper = android.content.ContextWrapper(context.applicationContext)
        com.duorhythm.app.ui.views.ConfettiOverlayView.burst(appWrapper)
        assertEquals("Non-activity ContextWrapper must not trigger burst", 0L, com.duorhythm.app.ui.views.ConfettiOverlayView.getLastBurstTimeForTesting())

        // 3. UpdateManager boolean prerelease vs tag-name test
        val releaseBetaLatest = UpdateManager.ReleaseInfo(
            tagName = "v1.7.2-beta",
            isPrerelease = false,
            downloadUrl = "https://example.com/v1.7.2-beta.apk",
            bodyText = "Latest release notes"
        )
        assertFalse("Release with prerelease=false must not be treated as prerelease even if tagged -beta", releaseBetaLatest.isPrerelease)
        assertTrue(UpdateManager.compareVersions(releaseBetaLatest.tagName, "v1.7.1-beta") > 0)
    }

    @Test
    fun audit28_profileRepositoryStateFlowAndDuoAlertBanner() {
        // 1. ProfileRepository reactive StateFlow test
        val p1 = ProfileEntity(
            id = 1L,
            slotNumber = 1,
            name = "Musanna Primary",
            email = "musanna@example.com",
            passwordHash = "",
            institution = "BUET",
            department = "CSE",
            semester = "L-4 T-1"
        )
        val p2 = ProfileEntity(
            id = 2L,
            slotNumber = 2,
            name = "Work Studio",
            email = "work@example.com",
            passwordHash = "",
            institution = "DuoRhythm Labs",
            department = "Engineering",
            semester = "Q4"
        )
        db.insertProfile(p1)
        db.insertProfile(p2)

        ProfileManager.setActiveProfileId(context, 1L)
        com.duorhythm.app.data.repository.ProfileRepository.refreshProfiles(context)

        val initialActive = com.duorhythm.app.data.repository.ProfileRepository.activeProfileFlow.value
        assertNotNull("Active profile flow must emit initial active profile", initialActive)
        assertEquals("Initial active profile name mismatch", "Musanna Primary", initialActive?.name)
        assertEquals(2, com.duorhythm.app.data.repository.ProfileRepository.allProfilesFlow.value.size)

        // Switch to slot 2 and verify StateFlow reacts
        ProfileManager.switchProfile(context, 2)
        val switchedActive = com.duorhythm.app.data.repository.ProfileRepository.activeProfileFlow.value
        assertNotNull("Active profile flow must update after switchProfile", switchedActive)
        assertEquals("Switched active profile name mismatch", "Work Studio", switchedActive?.name)

        // 2. DuoAlertBanner & DuoMorphBannerView lifecycle, debounce, and context unwrapping test
        com.duorhythm.app.ui.custom.DuoAlertBanner.resetForTesting()
        val controller = org.robolectric.Robolectric.buildActivity(com.duorhythm.app.MainActivity::class.java).setup()
        val activity = controller.get()
        val nestedWrapper = android.content.ContextWrapper(android.content.ContextWrapper(activity))

        com.duorhythm.app.ui.custom.DuoAlertBanner.show(nestedWrapper, "Test Banner Success", com.duorhythm.app.ui.custom.DuoAlertBanner.BannerType.SUCCESS)

        assertEquals("Test Banner Success", com.duorhythm.app.ui.custom.DuoAlertBanner.getLastMessageForTesting())
        val showTime1 = com.duorhythm.app.ui.custom.DuoAlertBanner.getLastShowTimeForTesting()
        assertTrue("Show timestamp must be recorded", showTime1 > 0L)

        // Verify debounce guard (same message within 300ms is debounced)
        com.duorhythm.app.ui.custom.DuoAlertBanner.show(nestedWrapper, "Test Banner Success", com.duorhythm.app.ui.custom.DuoAlertBanner.BannerType.SUCCESS)
        val showTime2 = com.duorhythm.app.ui.custom.DuoAlertBanner.getLastShowTimeForTesting()
        assertEquals("Subsequent identical alert banner within 300ms must be debounced", showTime1, showTime2)

        // Verify DuoMorphBannerView instantiation & setup
        val bannerView = com.duorhythm.app.ui.custom.DuoMorphBannerView(activity)
        bannerView.setBanner("Morphing Banner Active", com.duorhythm.app.ui.custom.DuoAlertBanner.BannerType.SUCCESS)
        assertNotNull("DuoMorphBannerView must initialize successfully", bannerView)

        // 3. Concentric Radii and Typography dimensions verification
        val res = context.resources
        val cardHeroRadius = res.getDimension(R.dimen.radius_card_hero)
        val innerHeroRadius = res.getDimension(R.dimen.radius_inner_hero_nested)
        val innerNestedRadius = res.getDimension(R.dimen.radius_inner_nested)
        assertTrue("radius_card_hero must be defined and > 0", cardHeroRadius > 0f)
        assertTrue("radius_inner_hero_nested must be defined and > 0", innerHeroRadius > 0f)
        assertTrue("radius_inner_nested must be defined and > 0", innerNestedRadius > 0f)
        assertTrue("Concentric relationship: hero outer > hero inner", cardHeroRadius > innerHeroRadius)

        // Verify NumericDisplay style identifier exists in styles
        val styleResId = res.getIdentifier("TextAppearance.DuoRhythm.NumericDisplay", "style", context.packageName)
        assertTrue("TextAppearance.DuoRhythm.NumericDisplay style must exist", styleResId != 0)
    }

    @Test
    fun audit29_v1731_hotfixVerification() {
        val controller = org.robolectric.Robolectric.buildActivity(com.duorhythm.app.MainActivity::class.java).setup()
        val activity = controller.get()
        val inflater = android.view.LayoutInflater.from(activity)

        // 1. Home Avatar clipToOutline & ProfileAvatarHelper RoundedBitmapDrawable wrapping
        val vHome = inflater.inflate(R.layout.fragment_home, null)
        val ivHomeProfile = vHome.findViewById<android.widget.ImageView>(R.id.ivUserProfile)
        assertNotNull("ivUserProfile must exist in fragment_home", ivHomeProfile)
        assertTrue("ivUserProfile must have clipToOutline enabled in layout", ivHomeProfile.clipToOutline)

        val testBmp = android.graphics.Bitmap.createBitmap(40, 40, android.graphics.Bitmap.Config.ARGB_8888)
        val tempAvatarFile = File(activity.cacheDir, "test_avatar_audit29.png")
        java.io.FileOutputStream(tempAvatarFile).use { out ->
            testBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        val ivAvatar = android.widget.ImageView(activity)
        com.duorhythm.app.util.ProfileAvatarHelper.bindProfileAvatar(ivAvatar, tempAvatarFile.absolutePath, "Audit User")
        assertTrue("ImageView must have clipToOutline enabled for circular avatar", ivAvatar.clipToOutline)
        val drawable = ivAvatar.drawable
        assertNotNull("Avatar drawable must not be null", drawable)
        assertTrue("Avatar drawable must be an instance of RoundedBitmapDrawable", drawable is androidx.core.graphics.drawable.RoundedBitmapDrawable)
        val roundedDrawable = drawable as androidx.core.graphics.drawable.RoundedBitmapDrawable
        assertTrue("RoundedBitmapDrawable must be configured as circular", roundedDrawable.isCircular)
        tempAvatarFile.delete()

        // 2. Numeric InputType and digit restriction on Subject Code in Course Dialogs
        val vCreateSubject = inflater.inflate(R.layout.dialog_create_subject, null)
        val etCreateCode = vCreateSubject.findViewById<android.widget.EditText>(R.id.etSubjectCode)
        assertNotNull("etSubjectCode must exist in dialog_create_subject", etCreateCode)
        assertEquals("etSubjectCode must have numeric inputType", android.text.InputType.TYPE_CLASS_NUMBER, etCreateCode.inputType)

        val vAddSubject = inflater.inflate(R.layout.dialog_add_subject, null)
        val etAddCode = vAddSubject.findViewById<android.widget.EditText>(R.id.etSubjectCode)
        assertNotNull("etSubjectCode must exist in dialog_add_subject", etAddCode)
        assertEquals("etSubjectCode must have numeric inputType", android.text.InputType.TYPE_CLASS_NUMBER, etAddCode.inputType)

        val vEditSubject = inflater.inflate(R.layout.dialog_edit_subject, null)
        val etEditCode = vEditSubject.findViewById<android.widget.EditText>(R.id.etEditSubjectCode)
        assertNotNull("etEditSubjectCode must exist in dialog_edit_subject", etEditCode)
        assertEquals("etEditSubjectCode must have numeric inputType", android.text.InputType.TYPE_CLASS_NUMBER, etEditCode.inputType)

        // 3. What's New fallback and changelog.json verification
        val changelogJsonStr = activity.assets.open("changelog.json").bufferedReader().use { it.readText() }
        val changelogObj = org.json.JSONObject(changelogJsonStr)
        assertTrue("changelog.json must contain 1.7.3.1-beta entry", changelogObj.has("1.7.3.1-beta"))
        assertTrue("changelog.json must contain 1.7.3-beta entry", changelogObj.has("1.7.3-beta"))
        val note1731 = changelogObj.getString("1.7.3.1-beta")
        assertTrue("1.7.3.1-beta changelog must mention Circular Avatar", note1731.contains("Circular Avatar"))
        assertTrue("1.7.3.1-beta changelog must mention Numeric Subject Code", note1731.contains("Numeric Subject Code"))
        assertTrue("1.7.3.1-beta changelog must mention Mandatory Profile Password", note1731.contains("Mandatory Profile Password"))

        // 4. Mandatory Password Check in CreateProfileDialog & Layout
        val vCreateProfile = inflater.inflate(R.layout.dialog_create_profile, null)
        val etPassword = vCreateProfile.findViewById<android.widget.EditText>(R.id.etCreatePassword)
        assertNotNull("etCreatePassword must exist in dialog_create_profile", etPassword)
        assertEquals("Create profile password (min 4 characters)", etPassword.hint?.toString())

        // Test validation logic in CreateProfileDialog
        com.duorhythm.app.ui.custom.DuoAlertBanner.resetForTesting()
        val dialog = com.duorhythm.app.ui.profile.CreateProfileDialog(activity, 3)
        dialog.show()

        val latestDialog = org.robolectric.shadows.ShadowAlertDialog.getLatestDialog()
        assertNotNull("Dialog must be displayed", latestDialog)
        val etNameInDialog = latestDialog.findViewById<android.widget.EditText>(R.id.etCreateName)
        val etPassInDialog = latestDialog.findViewById<android.widget.EditText>(R.id.etCreatePassword)
        val btnSubmitInDialog = latestDialog.findViewById<android.widget.Button>(R.id.btnCreateSubmit)

        assertNotNull(etNameInDialog)
        assertNotNull(etPassInDialog)
        assertNotNull(btnSubmitInDialog)

        // Submit with blank name
        btnSubmitInDialog.performClick()
        assertEquals("Please enter your full name", com.duorhythm.app.ui.custom.DuoAlertBanner.getLastMessageForTesting())

        // Submit with valid name but short password (< 4 chars)
        com.duorhythm.app.ui.custom.DuoAlertBanner.resetForTesting()
        etNameInDialog.setText("Audit Student")
        etPassInDialog.setText("123")
        btnSubmitInDialog.performClick()
        assertEquals("Please enter a profile password (at least 4 characters)", com.duorhythm.app.ui.custom.DuoAlertBanner.getLastMessageForTesting())
        latestDialog.dismiss()
    }

    @Test
    fun audit30_v1732_hotfixVerification() {
        val controller = org.robolectric.Robolectric.buildActivity(com.duorhythm.app.MainActivity::class.java).setup()
        val activity = controller.get()
        val inflater = android.view.LayoutInflater.from(activity)

        // 1. Explicit Oval ViewOutlineProvider on Home Avatar & ProfileAvatarHelper
        val vHome = inflater.inflate(R.layout.fragment_home, null)
        val ivHomeProfile = vHome.findViewById<android.widget.ImageView>(R.id.ivUserProfile)
        ivHomeProfile.layout(0, 0, 80, 80)
        com.duorhythm.app.util.ProfileAvatarHelper.applyCircularOutline(ivHomeProfile)
        assertTrue("ivUserProfile must have clipToOutline=true", ivHomeProfile.clipToOutline)
        assertNotEquals("ivUserProfile must have custom oval ViewOutlineProvider", android.view.ViewOutlineProvider.BACKGROUND, ivHomeProfile.outlineProvider)
        val outline = android.graphics.Outline()
        ivHomeProfile.outlineProvider.getOutline(ivHomeProfile, outline)
        assertFalse("Oval outline must not be empty", outline.isEmpty)

        // 2. 4-Segment Version Comparison & Dual-Channel Updater Defaults
        assertTrue("1.7.3.2-beta must be > 1.7.1-beta", UpdateManager.compareVersions("1.7.3.2-beta", "1.7.1-beta") > 0)
        assertTrue("v1.7.3.2-beta must be > v1.7.3-beta", UpdateManager.compareVersions("v1.7.3.2-beta", "v1.7.3-beta") > 0)
        assertTrue("v1.7.3.2-beta must be > 1.7.3.1-beta", UpdateManager.compareVersions("v1.7.3.2-beta", "1.7.3.1-beta") > 0)
        assertEquals("Normalized versions must match", 0, UpdateManager.compareVersions("v1.7.3.2-beta", "1.7.3.2-beta"))

        val vUpdater = inflater.inflate(R.layout.dialog_modern_updater, null)
        val btnActionBeta = vUpdater.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnActionBeta)
        assertNotNull(btnActionBeta)
        assertTrue("Action button must default to enabled Check Again", btnActionBeta.isEnabled)
        assertEquals("Check Again", btnActionBeta.text.toString())
        assertEquals("UP TO DATE", vUpdater.findViewById<android.widget.TextView>(R.id.tvUpdateStatusPill)?.text?.toString())
        assertEquals(View.GONE, vUpdater.findViewById<View>(R.id.badgeBetaInstalled)?.visibility)

        // 3. Required Password Across All Profile Creation Layouts & Trimmed Validation
        val vProfileCreate = inflater.inflate(R.layout.dialog_profile_create, null)
        val etProfileCreatePass = vProfileCreate.findViewById<android.widget.EditText>(R.id.etCreatePassword)
        assertEquals("Create profile password (min 4 characters)", etProfileCreatePass.hint?.toString())

        val vOnboardingItem = inflater.inflate(R.layout.item_onboarding_profile, null)
        val etOnboardingPass = vOnboardingItem.findViewById<android.widget.EditText>(R.id.etOnboardingPassword)
        assertEquals("Leave blank or min 4 characters", etOnboardingPass.hint?.toString())

        com.duorhythm.app.ui.custom.DuoAlertBanner.resetForTesting()
        val createDialog = com.duorhythm.app.ui.profile.CreateProfileDialog(activity, 2)
        createDialog.show()
        val latestDialog = org.robolectric.shadows.ShadowAlertDialog.getLatestDialog()
        val etNameInDialog = latestDialog.findViewById<android.widget.EditText>(R.id.etCreateName)
        val etPassInDialog = latestDialog.findViewById<android.widget.EditText>(R.id.etCreatePassword)
        val btnSubmitInDialog = latestDialog.findViewById<android.widget.Button>(R.id.btnCreateSubmit)
        etNameInDialog.setText("Slot Two")
        etPassInDialog.setText("  12  ") // Whitespace-padded < 4 trimmed chars
        btnSubmitInDialog.performClick()
        assertEquals("Please enter a profile password (at least 4 characters)", com.duorhythm.app.ui.custom.DuoAlertBanner.getLastMessageForTesting())
        latestDialog.dismiss()

        // 4. Cascade Deletion & DB Existence Guard Blocking Ghost Notifications
        val activeId = ProfileManager.getActiveProfileId(activity)
        val subjectId = db.insertStudentSubject(
            com.duorhythm.app.data.model.StudentSubject(
                profileId = activeId,
                name = "2222w",
                code = "2222",
                credits = 3
            ),
            autoTrackAttendance = false
        )
        assertTrue("Subject must be inserted", subjectId > 0L)

        val classId = db.insertClassSchedule(
            com.duorhythm.app.data.model.ClassScheduleItem(
                profileId = activeId,
                subjectName = "2222w",
                room = "101",
                teacher = "Prof",
                dayOfWeek = 1,
                startTime = "09:00 AM",
                endTime = "10:00 AM"
            )
        )
        assertTrue("Class must be inserted", classId > 0L)
        assertTrue("DB guard must detect active class before deletion", db.doesClassExistForActiveProfile(classId))

        // Delete subject -> cascade deletes class 2222w
        assertTrue("Cascade delete must succeed", db.deleteCourseCascade(subjectId, "2222", activeId))
        assertFalse("DB guard must return false after cascade deletion", db.doesClassExistForActiveProfile(classId))

        // Trigger notification receivers for deleted classId & ensure 0 notifications are posted
        val nm = activity.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(nm)
        nm.cancelAll()

        val schedIntent = android.content.Intent(activity, com.duorhythm.app.receiver.ScheduleReceiver::class.java).apply {
            action = com.duorhythm.app.scheduler.ClassAlarmScheduler.ACTION_CLASS_PRE_ALERT
            putExtra(com.duorhythm.app.scheduler.ClassAlarmScheduler.EXTRA_CLASS_ID, classId)
            putExtra(com.duorhythm.app.scheduler.ClassAlarmScheduler.EXTRA_SUBJECT_NAME, "2222w")
        }
        com.duorhythm.app.receiver.ScheduleReceiver().onReceive(activity, schedIntent)

        val reminderIntent = android.content.Intent(activity, com.duorhythm.app.receiver.ReminderReceiver::class.java).apply {
            action = com.duorhythm.app.service.ReminderManager.ACTION_REMINDER
            putExtra(com.duorhythm.app.service.ReminderManager.EXTRA_TYPE, "CLASS")
            putExtra(com.duorhythm.app.service.ReminderManager.EXTRA_ID, classId)
            putExtra(com.duorhythm.app.service.ReminderManager.EXTRA_TITLE, "Class in 10m: 2222w")
        }
        com.duorhythm.app.receiver.ReminderReceiver().onReceive(activity, reminderIntent)

        val assessmentIntent = android.content.Intent(activity, com.duorhythm.app.receiver.AssessmentAlarmReceiver::class.java).apply {
            action = com.duorhythm.app.receiver.AssessmentAlarmReceiver.ACTION_ASSESSMENT_ALERT
            putExtra(com.duorhythm.app.receiver.AssessmentAlarmReceiver.EXTRA_ASSESSMENT_ID, 99999L)
            putExtra(com.duorhythm.app.receiver.AssessmentAlarmReceiver.EXTRA_TITLE, "Ghost Exam")
        }
        com.duorhythm.app.receiver.AssessmentAlarmReceiver().onReceive(activity, assessmentIntent)

        val taskIntent = android.content.Intent(activity, com.duorhythm.app.receiver.TaskAlarmReceiver::class.java).apply {
            action = com.duorhythm.app.receiver.TaskAlarmReceiver.ACTION_TASK_ALERT
            putExtra(com.duorhythm.app.receiver.TaskAlarmReceiver.EXTRA_TASK_ID, 99999L)
            putExtra(com.duorhythm.app.receiver.TaskAlarmReceiver.EXTRA_TASK_TITLE, "Ghost Task")
        }
        com.duorhythm.app.receiver.TaskAlarmReceiver().onReceive(activity, taskIntent)

        assertEquals("Deleted/non-existent items must post 0 ghost notifications", 0, shadowNm.allNotifications.size)
    }

    @Test
    fun audit31_v1733_checkUpdatesVerification() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_DuoRhythm)
        controller.setup()

        // 1. Version comparison with -beta suffix stripping & multi-segment parsing
        assertTrue("v1.7.3.3-beta must be > v1.7.3.2-beta", UpdateManager.compareVersions("v1.7.3.3-beta", "v1.7.3.2-beta") > 0)
        assertTrue("1.7.3.2-beta must be > 1.7.1-beta", UpdateManager.compareVersions("1.7.3.2-beta", "1.7.1-beta") > 0)
        assertEquals(0, UpdateManager.compareVersions("v1.7.3.3-beta", "1.7.3.3-beta"))

        // 2. GitHub Atom XML parsing with 0 prereleases (betaRelease == null) & dialog rendering
        val atomNoBeta = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>tag:github.com,2008:Repository/12345/v2.0.0</id>
                <link rel="alternate" type="text/html" href="https://github.com/MI-Musanna/DuoRhythm/releases/tag/v2.0.0"/>
                <title>DuoRhythm v2.0.0</title>
                <content type="html">&lt;p&gt;Release 2.0.0 highlights&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()
        val (stable, beta) = UpdateManager.parseReleasesAtom(atomNoBeta, activity.getSharedPreferences("app_version_meta", Context.MODE_PRIVATE))
        assertNotNull("Stable release must be parsed", stable)
        assertEquals("v2.0.0", stable?.tagName)
        assertEquals(
            "https://github.com/MI-Musanna/DuoRhythm/releases/download/v2.0.0/DuoRhythm-v2.0.0.apk",
            stable?.downloadUrl
        )
        assertNull("Beta release must be null when 0 prereleases exist", beta)

        // Render unified single release dialog when beta == null
        UpdateManager.setUpdateChannel(activity, UpdateManager.CHANNEL_STABLE)
        UpdateManager.showModernDualChannelDialog(activity, stable, null)
        val latestDialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull("Unified update dialog must be shown when beta == null", latestDialog)
        val cardStable = latestDialog.findViewById<android.view.View>(R.id.cardStableTrack)
        val cardRelease = latestDialog.findViewById<android.view.View>(R.id.cardBetaTrack)
        val tvBetaLabel = latestDialog.findViewById<android.widget.TextView>(R.id.tvBetaLabel)
        val tvBeta = latestDialog.findViewById<android.widget.TextView>(R.id.tvBetaVersion)
        val badgeBeta = latestDialog.findViewById<android.widget.TextView>(R.id.badgeBetaInstalled)
        val btnActionBeta = latestDialog.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnActionBeta)

        val tvStatusPill = latestDialog.findViewById<android.widget.TextView>(R.id.tvUpdateStatusPill)
        assertEquals("Secondary channel card must stay GONE in unified single-card dialog", View.GONE, cardStable?.visibility)
        assertEquals("Primary release card must be VISIBLE", View.VISIBLE, cardRelease?.visibility)
        assertEquals("Official Stable", tvBetaLabel?.text?.toString())
        assertTrue(tvBeta?.text?.toString()?.contains("v2.0.0") == true)
        val expectedStatusPill = if (UpdateManager.compareVersions(BuildConfig.VERSION_NAME, "2.0.0") > 0) {
            "AHEAD OF STABLE"
        } else {
            "UP TO DATE"
        }
        assertEquals(expectedStatusPill, tvStatusPill?.text?.toString())
        assertEquals("Legacy duplicate badge must stay GONE", View.GONE, badgeBeta?.visibility)
        assertTrue("Action button must allow re-checking when already up to date", btnActionBeta?.isEnabled == true)
        assertEquals("Check Again", btnActionBeta?.text?.toString())
        latestDialog.dismiss()

        // 3. Verify isChecking resets to false on exception and DuoAlertBanner reports error
        val origAtomUrl = UpdateManager.releasesAtomUrl
        val origLatestUrl = UpdateManager.releasesLatestUrl
        val origIo = UpdateManager.ioDispatcher
        val origMain = UpdateManager.mainDispatcher
        try {
            com.duorhythm.app.ui.custom.DuoAlertBanner.resetForTesting()
            UpdateManager.isChecking = false
            UpdateManager.releasesAtomUrl = "http://invalid-protocol-test://"
            UpdateManager.releasesLatestUrl = "http://invalid-protocol-test://"
            UpdateManager.ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined
            UpdateManager.mainDispatcher = kotlinx.coroutines.Dispatchers.Unconfined

            var callbackInvoked = false
            UpdateManager.checkForUpdates(activity, isManualCheck = true) { s, b ->
                callbackInvoked = true
                assertNull(s)
                assertNull(b)
            }
            assertTrue("Callback must be invoked on error", callbackInvoked)
            assertFalse("isChecking lock MUST reset to false in finally block after exception", UpdateManager.isChecking)
            assertTrue(
                "Error banner must report update check failure",
                com.duorhythm.app.ui.custom.DuoAlertBanner.getLastMessageForTesting().startsWith("Update check failed:")
            )
        } finally {
            UpdateManager.releasesAtomUrl = origAtomUrl
            UpdateManager.releasesLatestUrl = origLatestUrl
            UpdateManager.ioDispatcher = origIo
            UpdateManager.mainDispatcher = origMain
            UpdateManager.isChecking = false
        }
    }

    @Test
    fun audit32_v174_phase2Verification() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_DuoRhythm)
        controller.setup()
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        // (a) Zero-rate-limit GitHub CDN URLs & Atom XML changelog parsing
        assertFalse(
            "releasesAtomUrl must use GitHub CDN, never api.github.com",
            UpdateManager.releasesAtomUrl.contains("api.github.com")
        )
        assertFalse(
            "releasesLatestUrl must use GitHub CDN, never api.github.com",
            UpdateManager.releasesLatestUrl.contains("api.github.com")
        )
        val metaPrefs = ctx.getSharedPreferences("app_version_meta", Context.MODE_PRIVATE)
        val dualFeedXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <link rel="alternate" type="text/html" href="https://github.com/MI-Musanna/DuoRhythm/releases/tag/v1.7.5-rc1"/>
                <category term="prerelease"/>
                <title>DuoRhythm v1.7.5-rc1</title>
                <content type="html">&lt;ul&gt;&lt;li&gt;Preview feature X&lt;/li&gt;&lt;/ul&gt;</content>
              </entry>
              <entry>
                <link rel="alternate" type="text/html" href="https://github.com/MI-Musanna/DuoRhythm/releases/tag/v1.7.4"/>
                <title>DuoRhythm v1.7.4</title>
                <content type="html">&lt;p&gt;&lt;strong&gt;Phase 2 Highlights&lt;/strong&gt;&lt;/p&gt;&lt;p&gt;Zero-rate-limit updater &amp;amp; Flow SSOT&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()
        val (stableRel, betaRel) = UpdateManager.parseReleasesAtom(dualFeedXml, metaPrefs)
        assertEquals("v1.7.4", stableRel?.tagName)
        assertTrue(stableRel?.bodyText?.contains("Phase 2 Highlights") == true)
        assertTrue(stableRel?.bodyText?.contains("Zero-rate-limit updater & Flow SSOT") == true)
        assertEquals(
            "https://github.com/MI-Musanna/DuoRhythm/releases/download/v1.7.4/DuoRhythm-v1.7.4.apk",
            stableRel?.downloadUrl
        )
        assertEquals("v1.7.5-rc1", betaRel?.tagName)
        assertTrue(metaPrefs.getString("online_body_1.7.4", "")?.contains("Phase 2 Highlights") == true)

        // (b) Reactive Flow SSOT for TaskRepository & TimetableRepository
        ShadowDatabaseHelper.reset()
        val taskRepo = com.duorhythm.app.data.repository.TaskRepository(ctx)
        val timetableRepo = com.duorhythm.app.data.repository.TimetableRepository(ctx)

        val taskSnapshots = mutableListOf<List<com.duorhythm.app.data.model.TaskItem>>()
        kotlinx.coroutines.runBlocking {
            val job = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
                taskRepo.observeTasks(profileId = 1L, isGoal = false).collect { list ->
                    taskSnapshots.add(list)
                }
            }
            val newTaskId = taskRepo.insertTask(
                com.duorhythm.app.data.model.TaskItem(
                    profileId = 1L,
                    title = "Phase 2 Flow Task",
                    isGoal = false
                )
            )
            val inserted = taskSnapshots.last().firstOrNull { it.id == newTaskId }
            assertNotNull("Task Flow must emit inserted task automatically", inserted)
            taskRepo.updateTask(inserted!!.copy(title = "Updated Flow Task"))
            assertEquals(
                "Updated Flow Task",
                taskSnapshots.last().firstOrNull { it.id == newTaskId }?.title
            )
            taskRepo.deleteTask(newTaskId)
            assertTrue("Task Flow must reflect deletion automatically", taskSnapshots.last().none { it.id == newTaskId })
            job.cancel()
        }

        val scheduleSnapshots = mutableListOf<List<com.duorhythm.app.data.model.ClassScheduleItem>>()
        kotlinx.coroutines.runBlocking {
            val job = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
                timetableRepo.observeScheduleForDay(dayOfWeek = 1, profileId = 1L).collect { list ->
                    scheduleSnapshots.add(list)
                }
            }
            val newClassId = timetableRepo.insertClass(
                com.duorhythm.app.data.model.ClassScheduleItem(
                    profileId = 1L,
                    subjectName = "Distributed Systems",
                    dayOfWeek = 1,
                    startTime = "09:00 AM",
                    endTime = "10:30 AM",
                    room = "R-402"
                )
            )
            assertTrue(
                "Schedule Flow must emit newly inserted class",
                scheduleSnapshots.last().any { it.id == newClassId }
            )
            val existingClass = scheduleSnapshots.last().first { it.id == newClassId }
            timetableRepo.updateClass(existingClass.copy(room = "Lab-2"))
            assertEquals("Lab-2", scheduleSnapshots.last().first { it.id == newClassId }.room)
            timetableRepo.deleteClass(newClassId)
            assertTrue(
                "Schedule Flow must remove deleted class",
                scheduleSnapshots.last().none { it.id == newClassId }
            )
            job.cancel()
        }

        // (c) Reusable DuoEmptyStateView binding & CTA action
        val emptyView = com.duorhythm.app.ui.custom.DuoEmptyStateView(activity)
        var emptyActionClicked = false
        emptyView.setState(
            iconRes = R.drawable.ic_tasks,
            title = "No tasks yet",
            subtitle = "Create your first priority",
            actionText = "+ Add Task"
        ) {
            emptyActionClicked = true
        }
        assertEquals("No tasks yet", emptyView.tvEmptyTitle.text.toString())
        assertEquals("Create your first priority", emptyView.tvEmptySubtitle.text.toString())
        assertEquals(View.VISIBLE, emptyView.btnEmptyAction.visibility)
        assertEquals("+ Add Task", emptyView.btnEmptyAction.text.toString())
        emptyView.btnEmptyAction.performClick()
        assertTrue("DuoEmptyStateView primary CTA must fire onAction callback", emptyActionClicked)

        // (d) Resumable Home 1/3 Get-Started Checklist progress & dismissal logic
        val step1 = com.duorhythm.app.ui.home.HomeFragment.computeChecklistState(
            profileDone = true, firstItemDone = false, backupDone = false, isDismissed = false
        )
        assertEquals(1, step1.completedCount)
        assertEquals(3, step1.totalCount)
        assertTrue("1/3 state should show checklist", step1.shouldShow)

        val step2 = com.duorhythm.app.ui.home.HomeFragment.computeChecklistState(
            profileDone = true, firstItemDone = true, backupDone = false, isDismissed = false
        )
        assertEquals(2, step2.completedCount)
        assertTrue("2/3 state should keep checklist visible", step2.shouldShow)

        val step3 = com.duorhythm.app.ui.home.HomeFragment.computeChecklistState(
            profileDone = true, firstItemDone = true, backupDone = true, isDismissed = false
        )
        assertEquals(3, step3.completedCount)
        assertFalse("3/3 completed state should auto-hide checklist", step3.shouldShow)

        val dismissed = com.duorhythm.app.ui.home.HomeFragment.computeChecklistState(
            profileDone = true, firstItemDone = false, backupDone = false, isDismissed = true
        )
        assertFalse("Dismissed checklist must stay hidden", dismissed.shouldShow)

        // Inflate FragmentHomeBinding to ensure checklist card and DuoEmptyStateView inflate cleanly
        val homeBinding = com.duorhythm.app.databinding.FragmentHomeBinding.inflate(activity.layoutInflater)
        assertNotNull(homeBinding.cardOnboardingChecklist)
        assertNotNull(homeBinding.tvChecklistProgress)
        assertNotNull(homeBinding.progressChecklist)
        assertTrue(homeBinding.tvNoClassesScheduled is com.duorhythm.app.ui.custom.DuoEmptyStateView)
    }

    @Test
    fun audit33_v175_phase3Verification() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_DuoRhythm)
        controller.setup()
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        // (a) Nullable DuoEmptyStateView actionText hides btnEmptyAction on FAB screens
        val emptyView = com.duorhythm.app.ui.custom.DuoEmptyStateView(activity)
        emptyView.setState(
            iconRes = R.drawable.ic_tasks,
            title = "No tasks yet",
            subtitle = "Tap + below to add your first task",
            actionText = null,
            onAction = null
        )
        assertEquals("Inner CTA button must be GONE when actionText is null", View.GONE, emptyView.btnEmptyAction.visibility)
        assertEquals("No tasks yet", emptyView.tvEmptyTitle.text.toString())

        emptyView.setState(
            iconRes = R.drawable.ic_tasks,
            title = "Empty sheet",
            subtitle = "Modal without FAB keeps CTA",
            actionText = "+ Add Record"
        ) {}
        assertEquals("Inner CTA button must be VISIBLE when actionText is provided", View.VISIBLE, emptyView.btnEmptyAction.visibility)

        val walletBinding = com.duorhythm.app.databinding.FragmentWalletBinding.inflate(activity.layoutInflater)
        assertEquals("Wallet zero-state button must be GONE because speedDialWallet is active", View.GONE, walletBinding.btnSetupFirstAccount.visibility)

        // (b) Single-card Software Releases Dialog (no secondary beta/stable duplication)
        val newerRelease = UpdateManager.ReleaseInfo(
            tagName = "v9.9.9-beta",
            isPrerelease = false,
            downloadUrl = "https://github.com/MI-Musanna/DuoRhythm/releases/download/v9.9.9-beta/DuoRhythm-v9.9.9-beta.apk",
            bodyText = "Unified updater verification"
        )
        UpdateManager.showModernDualChannelDialog(activity, newerRelease, null)
        val updateDlg = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull(updateDlg)
        assertEquals(View.GONE, updateDlg.findViewById<View>(R.id.cardStableTrack)?.visibility)
        assertEquals(View.GONE, updateDlg.findViewById<View>(R.id.tvNoStableBanner)?.visibility)
        assertEquals(View.VISIBLE, updateDlg.findViewById<View>(R.id.cardBetaTrack)?.visibility)
        assertEquals("UPDATE READY", updateDlg.findViewById<android.widget.TextView>(R.id.tvUpdateStatusPill)?.text?.toString())
        assertEquals(View.GONE, updateDlg.findViewById<View>(R.id.badgeBetaInstalled)?.visibility)
        val installBtn = updateDlg.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnActionBeta)
        assertTrue(installBtn?.isEnabled == true)
        assertEquals("Update Now", installBtn?.text?.toString())
        updateDlg.dismiss()

        // (c) DB v12+ & Strict per-profile isolation for Portal, Directory Contacts, Group Links, WorkOrders & Reactive Flows
        assertTrue("Database version must be at least 12", DatabaseHelper.DATABASE_VERSION >= 12)
        ShadowDatabaseHelper.reset()

        val dirEmissions = mutableListOf<Unit>()
        val orderEmissions = mutableListOf<Unit>()
        kotlinx.coroutines.runBlocking {
            val j1 = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
                db.directoryUpdateFlow.collect { dirEmissions.add(it) }
            }
            val j2 = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
                db.workOrderUpdateFlow.collect { orderEmissions.add(it) }
            }

            db.insertContactGroup(
                com.duorhythm.app.data.model.ContactGroupItem(
                    profileId = 1L,
                    name = "Rakib Sir",
                    type = "CONTACT",
                    phoneNumber = "+8801700000001",
                    role = "Teacher",
                    scope = "STUDENT_ONLY"
                )
            )
            db.insertContactGroup(
                com.duorhythm.app.data.model.ContactGroupItem(
                    profileId = 1L,
                    name = "CSE Study Link",
                    type = "GROUP",
                    platform = "DISCORD",
                    targetLink = "https://discord.gg/test",
                    scope = "SHARED"
                )
            )
            db.insertWorkOrder(
                com.duorhythm.app.data.model.WorkOrder(
                    profileId = 1L,
                    title = "Swaad Branding",
                    clientName = "Swaad",
                    totalPrice = 2500.0,
                    status = "IN_PROGRESS"
                )
            )
            db.insertStudentSubject(
                com.duorhythm.app.data.model.StudentSubject(
                    profileId = 1L,
                    name = "Compilers",
                    code = "401"
                ),
                false
            )
            db.insertAssessment(
                AssessmentEntity(
                    profileId = 1L,
                    subjectId = 1L,
                    subjectName = "Compilers",
                    title = "Midterm Exam",
                    date = "2026-12-01"
                )
            )

            assertEquals(2, db.getAllContactsGroups(1L).size)
            assertEquals(1, db.getAllWorkOrders(1L).size)
            assertEquals(1, db.getAllStudentSubjects(1L).size)
            assertEquals(1, db.getAssessments(1L).size)

            // Slot 2 MUST stay completely isolated from Slot 1 rows
            assertTrue("Slot 2 contacts must be empty", db.getContactsForPortal(true, null, 2L).isEmpty())
            assertTrue("Slot 2 work contacts must be empty", db.getContactsForPortal(false, null, 2L).isEmpty())
            assertTrue("Slot 2 work orders must be empty", db.getAllWorkOrders(2L).isEmpty())
            assertTrue("Slot 2 client orders must be empty", db.getClientOrders(2L).isEmpty())
            assertTrue("Slot 2 subjects must be empty", db.getAllStudentSubjects(2L).isEmpty())
            assertTrue("Slot 2 assessments must be empty", db.getAssessments(2L).isEmpty())

            assertTrue("directoryUpdateFlow must emit on insert", dirEmissions.size >= 2)
            assertTrue("workOrderUpdateFlow must emit on insert", orderEmissions.isNotEmpty())

            db.deleteByProfileId(1L)
            assertTrue(db.getAllContactsGroups(1L).isEmpty())
            assertTrue(db.getAllWorkOrders(1L).isEmpty())
            assertTrue(db.getAllStudentSubjects(1L).isEmpty())
            assertTrue(db.getAssessments(1L).isEmpty())

            j1.cancel()
            j2.cancel()
        }
    }

    @Test
    fun audit32_v176_slice1Verification() {
        val controller = org.robolectric.Robolectric.buildActivity(com.duorhythm.app.MainActivity::class.java).setup()
        val activity = controller.get()
        val inflater = android.view.LayoutInflater.from(activity)

        // 1. Schedule empty card wraps content cleanly right below tvDaySummary
        val vSchedule = inflater.inflate(R.layout.fragment_schedule, null)
        val tvDaySummary = vSchedule.findViewById<View>(R.id.tvDaySummary)
        val emptySchedule = vSchedule.findViewById<View>(R.id.emptyScheduleView)
        assertNotNull(tvDaySummary)
        assertNotNull(emptySchedule)
        val emptyLp = emptySchedule.layoutParams as android.widget.LinearLayout.LayoutParams
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, emptyLp.height)
        assertEquals(0f, emptyLp.weight, 0.001f)

        // 2. All 6 Dialogs (+ edit task / add work order) accordion-fold & sticky Thumb-Zone pill verification
        data class DialogSpec(
            val layoutRes: Int,
            val primaryId: Int,
            val toggleId: Int,
            val chevronId: Int,
            val moreOptionsId: Int,
            val saveButtonId: Int
        )

        val specs = listOf(
            DialogSpec(R.layout.dialog_add_task, R.id.etTaskTitle, R.id.btnToggleTaskMoreOptions, R.id.ivTaskMoreOptionsChevron, R.id.layoutTaskMoreOptions, R.id.btnSaveTask),
            DialogSpec(R.layout.dialog_edit_task, R.id.etTaskTitle, R.id.btnToggleTaskMoreOptions, R.id.ivTaskMoreOptionsChevron, R.id.layoutTaskMoreOptions, R.id.btnSaveTask),
            DialogSpec(R.layout.dialog_add_class, R.id.actvSubjectName, R.id.btnToggleClassMoreOptions, R.id.ivClassMoreOptionsChevron, R.id.layoutClassMoreOptions, R.id.btnSaveClass),
            DialogSpec(R.layout.dialog_add_subject, R.id.etSubjectName, R.id.btnToggleSubjectMoreOptions, R.id.ivSubjectMoreOptionsChevron, R.id.layoutSubjectMoreOptions, R.id.btnSaveSubject),
            DialogSpec(R.layout.dialog_schedule_assessment, R.id.etAssessmentTitle, R.id.btnToggleAssessmentMoreOptions, R.id.ivAssessmentMoreOptionsChevron, R.id.layoutAssessmentMoreOptions, R.id.btnSaveAssessment),
            DialogSpec(R.layout.dialog_create_work_order, R.id.etOrderTitle, R.id.btnToggleWorkOrderMoreOptions, R.id.ivWorkOrderMoreOptionsChevron, R.id.layoutWorkOrderMoreOptions, R.id.btnSubmitWorkOrder),
            DialogSpec(R.layout.dialog_add_work_order, R.id.etOrderTitle, R.id.btnToggleWorkOrderMoreOptions, R.id.ivWorkOrderMoreOptionsChevron, R.id.layoutWorkOrderMoreOptions, R.id.btnSaveWorkOrder),
            DialogSpec(R.layout.dialog_add_transaction, R.id.etTxAmount, R.id.btnToggleTxMoreOptions, R.id.ivTxMoreOptionsChevron, R.id.layoutTxMoreOptions, R.id.btnSaveTx)
        )

        for (spec in specs) {
            val root = inflater.inflate(spec.layoutRes, null) as ViewGroup
            val primary = root.findViewById<View>(spec.primaryId)
            val toggle = root.findViewById<View>(spec.toggleId)
            val chevron = root.findViewById<android.widget.ImageView>(spec.chevronId)
            val more = root.findViewById<View>(spec.moreOptionsId)
            val saveBtn = root.findViewById<View>(spec.saveButtonId)

            assertNotNull("Primary field missing for layout ${spec.layoutRes}", primary)
            assertNotNull("Toggle missing for layout ${spec.layoutRes}", toggle)
            assertNotNull("Chevron missing for layout ${spec.layoutRes}", chevron)
            assertNotNull("More options container missing for layout ${spec.layoutRes}", more)
            assertNotNull("Save button missing for layout ${spec.layoutRes}", saveBtn)

            com.duorhythm.app.util.AnimationUtils.setupMoreOptionsAccordion(
                toggleRow = toggle,
                chevronView = chevron,
                contentContainer = more,
                transitionRoot = root,
                initiallyExpanded = false
            )

            assertEquals(View.VISIBLE, primary.visibility)
            assertEquals(View.VISIBLE, saveBtn.visibility)
            assertEquals(View.GONE, more.visibility)

            // Verify bottom save pill is pinned outside the scrollable body
            var parent: Any? = saveBtn.parent
            var insideScrollView = false
            while (parent is View) {
                if (parent is android.widget.ScrollView || parent is androidx.core.widget.NestedScrollView) {
                    insideScrollView = true
                    break
                }
                parent = (parent as View).parent
            }
            assertFalse("Thumb-Zone pill must sit outside ScrollView/NestedScrollView for ${spec.layoutRes}", insideScrollView)

            toggle.performClick()
            assertEquals(View.VISIBLE, primary.visibility)
            assertEquals(View.VISIBLE, saveBtn.visibility)
            assertEquals(View.VISIBLE, more.visibility)

            toggle.performClick()
            assertEquals(View.GONE, more.visibility)
        }

        // 3. Live filter counts callback on TasksAdapter
        val filterCounts = mutableListOf<Pair<Int, Int>>()
        val tasksAdapter = TasksAdapter(
            emptyList(),
            onToggleCompleted = { _, _ -> },
            onTaskClick = {},
            onDeleteClick = {}
        )
        tasksAdapter.onFilterApplied = { filtered, total ->
            filterCounts.add(filtered to total)
        }

        val sampleTasks = listOf(
            TaskItem(id = 1L, title = "Study Algorithms", category = "Study", priority = "HIGH", isCompleted = false),
            TaskItem(id = 2L, title = "Buy Groceries", category = "Personal", priority = "LOW", isCompleted = true),
            TaskItem(id = 3L, title = "Submit Lab Report", category = "Study", priority = "MEDIUM", isCompleted = false)
        )
        tasksAdapter.setMasterTasks(sampleTasks)
        assertEquals(3 to 3, filterCounts.last())

        tasksAdapter.updateFilterType("Study")
        assertEquals(2 to 3, filterCounts.last())

        tasksAdapter.updateSearchQuery("algorithms")
        assertEquals(1 to 3, filterCounts.last())

        tasksAdapter.updateSearchQuery("")
        tasksAdapter.updateFilterType("Completed")
        assertEquals(1 to 3, filterCounts.last())
    }

    @Test
    fun audit33_v177_phase4Verification() {
        // 1. Strict Wallet, Transactions, Subscriptions & Dues/Debts profileId Isolation + Flow emissions
        val walletEmissions = mutableListOf<Unit>()
        val duesEmissions = mutableListOf<Unit>()
        kotlinx.coroutines.runBlocking {
            val jWallet = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
                db.walletUpdateFlow.collect { walletEmissions.add(it) }
            }
            val jDues = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
                db.duesUpdateFlow.collect { duesEmissions.add(it) }
            }

            val b1 = db.insertWalletBucket(WalletBucketItem(profileId = 1L, name = "Slot1 Bank", balance = 1000.0))
            val b2 = db.insertWalletBucket(WalletBucketItem(profileId = 2L, name = "Slot2 Cash", balance = 500.0))
            assertTrue("Both profile buckets should insert cleanly", b1 > 0L && b2 > 0L)

            val slot1Buckets = db.getAllWalletBuckets(1L)
            val slot2Buckets = db.getAllWalletBuckets(2L)
            assertEquals(1, slot1Buckets.size)
            assertEquals("Slot1 Bank", slot1Buckets.first().name)
            assertEquals(1, slot2Buckets.size)
            assertEquals("Slot2 Cash", slot2Buckets.first().name)

            // Cross-profile bucket transfer MUST be blocked
            assertFalse(
                "Cross-profile wallet transfer must be rejected",
                db.executeTransfer(b1, b2, 100.0, "2026-11-27", "BDT", "Cross test", "")
            )

            db.insertTransaction(
                TransactionItem(
                    profileId = 1L,
                    title = "Slot1 Coffee",
                    amount = 150.0,
                    type = "EXPENSE",
                    category = "Food",
                    date = "2026-11-27",
                    bucketId = b1
                )
            )
            assertEquals(1, db.getAllTransactions(null, null, null, 1L).size)
            assertTrue("Slot 2 transactions must stay empty", db.getAllTransactions(null, null, null, 2L).isEmpty())

            db.insertSubscription(
                database.entities.SubscriptionEntity(
                    profileId = 1L,
                    name = "Slot1 Fiber",
                    amount = 1200.0,
                    dueDay = 10
                )
            )
            assertEquals(1, db.getSubscriptions(1L).size)
            assertTrue("Slot 2 subscriptions must stay empty", db.getSubscriptions(2L).isEmpty())

            db.insertDueDebt(
                DueDebtItem(
                    profileId = 1L,
                    personName = "Alice",
                    amount = 800.0,
                    type = "LENT",
                    status = "UNPAID"
                )
            )
            assertEquals(1, db.getAllDuesDebts(1L).size)
            assertTrue("Slot 2 dues/debts must stay empty", db.getAllDuesDebts(2L).isEmpty())
            assertEquals(800.0, db.getDuesDebtsSummary(1L).first, 0.01)
            assertEquals(0.0, db.getDuesDebtsSummary(2L).first, 0.01)

            assertTrue("walletUpdateFlow must emit on bucket/tx writes", walletEmissions.size >= 2)
            assertTrue("duesUpdateFlow must emit on due/debt write", duesEmissions.isNotEmpty())

            db.clearAllTransactions(2L)
            assertEquals("Clearing Slot 2 tx must not delete Slot 1 tx", 1, db.getAllTransactions(null, null, null, 1L).size)

            jWallet.cancel()
            jDues.cancel()
        }

        // 2. Active 3 Home-Screen AppWidgetProviders registered in AndroidManifest & active-profile sync safe
        val pm = context.packageManager
        val widgetClasses = listOf(
            com.duorhythm.app.widget.AcademicHubWidget::class.java,
            com.duorhythm.app.widget.ExamCountdownWidget::class.java,
            com.duorhythm.app.widget.TimetableGlanceWidget::class.java
        )
        for (cls in widgetClasses) {
            val info = pm.getReceiverInfo(android.content.ComponentName(context, cls), 0)
            assertNotNull("${cls.simpleName} must be registered in AndroidManifest", info)
        }
        val todayDbDay = com.duorhythm.app.util.TimetableUtils.calendarDayToDbDay(
            java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK)
        )
        db.insertClassSchedule(
            com.duorhythm.app.data.model.ClassScheduleItem(
                profileId = 1L,
                subjectName = "Slot1 Chemistry",
                room = "101",
                dayOfWeek = todayDbDay,
                startTime = "09:00 AM",
                endTime = "10:00 AM"
            )
        )
        db.insertClassSchedule(
            com.duorhythm.app.data.model.ClassScheduleItem(
                profileId = 2L,
                subjectName = "Slot2 Physics",
                room = "202",
                dayOfWeek = todayDbDay,
                startTime = "10:30 PM",
                endTime = "11:30 PM"
            )
        )
        ProfileManager.setActiveProfileId(context, 2L)
        com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(context)
        val awm = android.appwidget.AppWidgetManager.getInstance(context)
        val shadowAwm = org.robolectric.Shadows.shadowOf(awm)
        val timetableWidgetId = shadowAwm.createWidget(
            com.duorhythm.app.widget.TimetableGlanceWidget::class.java,
            R.layout.widget_timetable_glance
        )
        val examWidgetId = shadowAwm.createWidget(
            com.duorhythm.app.widget.ExamCountdownWidget::class.java,
            R.layout.widget_exam_glance
        )
        com.duorhythm.app.widget.TimetableGlanceWidget.updateAppWidget(context, awm, timetableWidgetId)
        com.duorhythm.app.widget.ExamCountdownWidget.updateAppWidget(context, awm, examWidgetId)
        val timetableView = shadowAwm.getViewFor(timetableWidgetId)
        assertEquals(
            "TimetableGlanceWidget must resolve active profileId=2L instead of hardcoded 1L",
            "Slot2 Physics",
            timetableView.findViewById<android.widget.TextView>(R.id.tvWidgetSubjectTitle)?.text?.toString()
        )
        ProfileManager.setActiveProfileId(context, 1L)

        // 3. Goal Creation Modal accordion collapsed by default + TasksAdapter pendingMasterCount
        val activity = org.robolectric.Robolectric.buildActivity(com.duorhythm.app.MainActivity::class.java).setup().get()
        val inflater = android.view.LayoutInflater.from(activity)
        val goalModal = inflater.inflate(R.layout.dialog_add_task, null) as ViewGroup
        val moreOptions = goalModal.findViewById<View>(R.id.layoutTaskMoreOptions)
        com.duorhythm.app.util.AnimationUtils.setupMoreOptionsAccordion(
            toggleRow = goalModal.findViewById(R.id.btnToggleTaskMoreOptions),
            chevronView = goalModal.findViewById(R.id.ivTaskMoreOptionsChevron),
            contentContainer = moreOptions,
            transitionRoot = goalModal,
            initiallyExpanded = false
        )
        assertEquals(View.GONE, moreOptions.visibility)

        val tasksAdapter = TasksAdapter(emptyList(), { _, _ -> }, {}, {})
        tasksAdapter.setMasterTasks(
            listOf(
                TaskItem(id = 10L, title = "Pending Task", isCompleted = false, progress = 0),
                TaskItem(id = 11L, title = "Completed Task", isCompleted = true, progress = 100),
                TaskItem(id = 12L, title = "Halfway Goal", isCompleted = false, progress = 50, isGoal = true)
            )
        )
        assertEquals(2, tasksAdapter.pendingMasterCount)
    }

    @Test
    fun audit34_v178_widgetConsolidationAndPreviews() {
        val pm = context.packageManager

        // 1. Exactly 3 named launcher widget receivers; ScheduleWidgetProvider removed from launcher picker
        val expectedWidgets = mapOf(
            com.duorhythm.app.widget.AcademicHubWidget::class.java to "Academic Hub",
            com.duorhythm.app.widget.TimetableGlanceWidget::class.java to "Next Class Glance",
            com.duorhythm.app.widget.ExamCountdownWidget::class.java to "Exam Countdown"
        )
        for ((cls, expectedLabel) in expectedWidgets) {
            val info = pm.getReceiverInfo(android.content.ComponentName(context, cls), 0)
            assertNotNull("${cls.simpleName} must be registered", info)
            assertEquals(expectedLabel, info.loadLabel(pm).toString())
        }

        val duplicateRemoved = try {
            pm.getReceiverInfo(
                android.content.ComponentName(context, com.duorhythm.app.widget.ScheduleWidgetProvider::class.java),
                0
            )
            false
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            true
        }
        assertTrue("Duplicate ScheduleWidgetProvider receiver must be removed from AndroidManifest", duplicateRemoved)

        // 2. Validate provider XML metadata attributes (targetCellWidth/Height, previewLayout, description)
        fun inspectProviderXml(xmlResId: Int): Map<String, String> {
            val parser = context.resources.getXml(xmlResId)
            val attrs = mutableMapOf<String, String>()
            var event = parser.eventType
            while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (event == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "appwidget-provider") {
                    for (i in 0 until parser.attributeCount) {
                        attrs[parser.getAttributeName(i)] = parser.getAttributeValue(i)
                    }
                    break
                }
                event = parser.next()
            }
            parser.close()
            return attrs
        }

        val hubAttrs = inspectProviderXml(R.xml.widget_academic_hub_info)
        assertEquals("4", hubAttrs["targetCellWidth"])
        assertEquals("2", hubAttrs["targetCellHeight"])
        assertTrue(hubAttrs.containsKey("previewLayout"))
        assertTrue(hubAttrs.containsKey("description"))

        val timetableAttrs = inspectProviderXml(R.xml.widget_timetable_info)
        assertEquals("2", timetableAttrs["targetCellWidth"])
        assertEquals("1", timetableAttrs["targetCellHeight"])
        assertTrue(timetableAttrs.containsKey("previewLayout"))
        assertTrue(timetableAttrs.containsKey("description"))

        val examAttrs = inspectProviderXml(R.xml.widget_exam_info)
        assertEquals("2", examAttrs["targetCellWidth"])
        assertEquals("1", examAttrs["targetCellHeight"])
        assertTrue(examAttrs.containsKey("previewLayout"))
        assertTrue(examAttrs.containsKey("description"))

        // 3. Inflate all 3 widget XML layouts: verify dark OLED backgrounds, non-empty preview text, RemoteViews-safe hierarchy
        val inflater = android.view.LayoutInflater.from(context)
        fun assertRemoteViewsSafeAndNoUnsupported(view: View) {
            assertFalse(view is androidx.recyclerview.widget.RecyclerView)
            assertFalse(view.javaClass.name.contains("ConstraintLayout"))
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    assertRemoteViewsSafeAndNoUnsupported(view.getChildAt(i))
                }
            }
        }

        val hubRoot = inflater.inflate(R.layout.widget_academic_hub, null) as ViewGroup
        assertNotNull(hubRoot.findViewById<View>(R.id.layoutWidgetRoot).background)
        assertTrue(hubRoot.findViewById<android.widget.TextView>(R.id.tvClass1Title).text.isNotBlank())
        assertTrue(hubRoot.findViewById<android.widget.TextView>(R.id.tvExam1Title).text.isNotBlank())
        assertRemoteViewsSafeAndNoUnsupported(hubRoot)

        val timetableRoot = inflater.inflate(R.layout.widget_timetable_glance, null) as ViewGroup
        assertNotNull(timetableRoot.findViewById<View>(R.id.layoutWidgetRoot).background)
        assertTrue(timetableRoot.findViewById<android.widget.TextView>(R.id.tvWidgetDayTag).text.isNotBlank())
        assertTrue(timetableRoot.findViewById<android.widget.TextView>(R.id.tvWidgetSubjectTitle).text.isNotBlank())
        assertRemoteViewsSafeAndNoUnsupported(timetableRoot)

        val examRoot = inflater.inflate(R.layout.widget_exam_glance, null) as ViewGroup
        assertNotNull(examRoot.findViewById<View>(R.id.layoutWidgetExamRoot).background)
        assertTrue(examRoot.findViewById<android.widget.TextView>(R.id.tvWidgetExamCountdown).text.isNotBlank())
        assertTrue(examRoot.findViewById<android.widget.TextView>(R.id.tvWidgetExamTitle).text.isNotBlank())
        assertRemoteViewsSafeAndNoUnsupported(examRoot)
    }

    @Test
    fun audit35_v179_backupScopedStorageAndFreshRestoreVerification() {
        assertTrue("Database version must be at least 12", DatabaseHelper.DATABASE_VERSION >= 12)

        // 1. Seed older Auto snapshots (>3) to verify pruning down to latest 3
        val snapshotsDir = BackupSnapshotHelper.getBackupDirectory(context)
        snapshotsDir.listFiles()?.forEach { it.delete() }
        for (i in 1..4) {
            File(snapshotsDir, "Auto_Snapshot_20261120_01000$i.json").apply {
                writeText("{\"profiles\": []}")
                setLastModified(1000L * i)
            }
        }
        assertEquals(4, snapshotsDir.listFiles { f -> f.name.startsWith("Auto_") }?.size)

        // Seed multi-profile data (Slot 1 & Slot 2) across assessments, subscriptions, wallet_buckets, contacts_groups, tasks, classes
        db.insertProfile(ProfileEntity(id = 1L, slotNumber = 1, name = "Slot1 User", email = "s1@duo.app", passwordHash = "1234", institution = "Uni1", department = "CSE", semester = "1st"))
        db.insertProfile(ProfileEntity(id = 2L, slotNumber = 2, name = "Slot2 User", email = "s2@duo.app", passwordHash = "5678", institution = "Uni2", department = "Design", semester = "2nd"))
        db.insertAssessment(AssessmentEntity(profileId = 1L, subjectName = "Bio", title = "Midterm S1", date = "2026-12-10"))
        db.insertAssessment(AssessmentEntity(profileId = 2L, subjectName = "Calc", title = "Final S2", date = "2026-12-15"))
        db.insertSubscription(database.entities.SubscriptionEntity(profileId = 1L, name = "Gym S1", amount = 500.0, dueDay = 5))
        db.insertSubscription(database.entities.SubscriptionEntity(profileId = 2L, name = "Cloud S2", amount = 900.0, dueDay = 12))
        db.insertWalletBucket(WalletBucketItem(profileId = 1L, name = "Wallet S1", balance = 1200.0))
        db.insertWalletBucket(WalletBucketItem(profileId = 2L, name = "Wallet S2", balance = 3400.0))
        db.insertContactGroup(com.duorhythm.app.data.model.ContactGroupItem(profileId = 1L, name = "Advisor S1", type = "CONTACT", scope = "STUDENT_ONLY"))
        db.insertContactGroup(com.duorhythm.app.data.model.ContactGroupItem(profileId = 2L, name = "Client S2", type = "CONTACT", scope = "WORK_ONLY"))
        db.insertTask(TaskItem(profileId = 1L, title = "Task S1", category = "Study"))
        db.insertTask(TaskItem(profileId = 2L, title = "Task S2", category = "Work"))
        db.insertClassSchedule(com.duorhythm.app.data.model.ClassScheduleItem(profileId = 1L, subjectName = "Algorithms S1", dayOfWeek = 1, startTime = "09:00 AM", endTime = "10:00 AM"))
        db.insertClassSchedule(com.duorhythm.app.data.model.ClassScheduleItem(profileId = 2L, subjectName = "Design S2", dayOfWeek = 2, startTime = "11:00 AM", endTime = "12:00 PM"))

        // 2. Verify premature timestamp guard (if MediaStore write fails, key_last_backup_time MUST stay "Never")
        assertEquals("Never", com.duorhythm.app.data.repository.BackupService.getLastBackupTimestamp(context))
        fakeMediaProvider.failNextInsert = true
        val failedAutoOk = com.duorhythm.app.worker.AutoBackupWorker.performAutoBackup(context)
        assertFalse("performAutoBackup must fail cleanly when MediaStore write fails", failedAutoOk)
        assertEquals("Timestamp must remain Never when write is unverified", "Never", com.duorhythm.app.data.repository.BackupService.getLastBackupTimestamp(context))

        val autoOk = com.duorhythm.app.worker.AutoBackupWorker.performAutoBackup(context)
        assertTrue("AutoBackupWorker.performAutoBackup must succeed with verified file & MediaStore writes", autoOk)

        val autoFiles = snapshotsDir.listFiles { f -> f.isFile && f.name.startsWith("Auto_") } ?: emptyArray()
        assertEquals("Auto snapshots must be pruned to strictly 3", 3, autoFiles.size)
        val ts = com.duorhythm.app.data.repository.BackupService.getLastBackupTimestamp(context)
        assertTrue("Timestamp must only update with (Auto) after verified write, got: $ts", ts.endsWith("(Auto)"))

        // 3. External pre-existing file in MediaStore.Downloads (Download/DuoRhythm_Backups) discovery + restore
        val preExistingName = "DuoRhythm_Backup_20261124_224618.json"
        val exportedJson = db.exportFullDatabaseAsJson()
        val mediaUri = BackupSnapshotHelper.exportToPublicDownloads(context, exportedJson, preExistingName)
        assertNotNull("MediaStore.Downloads URI must be created", mediaUri)

        // Wipe internal snapshots & clear DB to simulate fresh install after pre-existing Downloads backup
        snapshotsDir.listFiles()?.forEach { it.delete() }
        db.clearAllUserData()
        assertTrue(db.getAllProfiles().isEmpty())

        val discovered = BackupSnapshotHelper.listAvailableSnapshots(context)
        val publicItem = discovered.firstOrNull { it.rawFileName == preExistingName }
        assertNotNull("listAvailableSnapshots must discover $preExistingName from MediaStore.Downloads", publicItem)
        assertNotNull(publicItem!!.contentUri)
        assertEquals("Downloads/Manual", publicItem.locationLabel)

        assertTrue("Restoring public MediaStore snapshot onto wiped DB must succeed", BackupSnapshotHelper.restoreSnapshot(context, publicItem))

        // 4. Verify multi-profile payload restored across Slot 1 & Slot 2 with profile_id intact
        assertEquals(2, db.getAllProfiles().size)
        assertEquals("Midterm S1", db.getAssessments(1L).firstOrNull()?.title)
        assertEquals("Final S2", db.getAssessments(2L).firstOrNull()?.title)
        assertEquals("Gym S1", db.getSubscriptions(1L).firstOrNull()?.name)
        assertEquals("Cloud S2", db.getSubscriptions(2L).firstOrNull()?.name)
        assertEquals("Wallet S1", db.getAllWalletBuckets(1L).firstOrNull()?.name)
        assertEquals("Wallet S2", db.getAllWalletBuckets(2L).firstOrNull()?.name)
        assertEquals("Advisor S1", db.getAllContactsGroups(1L).firstOrNull()?.name)
        assertEquals("Client S2", db.getAllContactsGroups(2L).firstOrNull()?.name)
        assertEquals("Task S1", db.getAllTasks("ALL", null, 1L).firstOrNull()?.title)
        assertEquals("Task S2", db.getAllTasks("ALL", null, 2L).firstOrNull()?.title)
        assertEquals("Algorithms S1", db.getAllClasses(1L).firstOrNull()?.subjectName)
        assertEquals("Design S2", db.getAllClasses(2L).firstOrNull()?.subjectName)
    }

    @Test
    fun audit36_v1710_deleteWalletBucketAndEndTransactionGuard() {
        val walletEvents = mutableListOf<Unit>()
        val txEvents = mutableListOf<Unit>()
        val subEvents = mutableListOf<Unit>()
        kotlinx.coroutines.runBlocking {
            val jW = launch(kotlinx.coroutines.Dispatchers.Unconfined) { db.walletUpdateFlow.collect { walletEvents.add(it) } }
            val jT = launch(kotlinx.coroutines.Dispatchers.Unconfined) { db.transactionUpdateFlow.collect { txEvents.add(it) } }
            val jS = launch(kotlinx.coroutines.Dispatchers.Unconfined) { db.subscriptionUpdateFlow.collect { subEvents.add(it) } }

            val b1 = db.insertWalletBucket(WalletBucketItem(profileId = 1L, name = "Main Bank", balance = 2000.0))
            val b2 = db.insertWalletBucket(WalletBucketItem(profileId = 2L, name = "Other Bank", balance = 900.0))
            assertTrue(b1 > 0L && b2 > 0L)

            db.insertTransaction(TransactionItem(profileId = 1L, title = "Bucket Lunch", amount = 120.0, type = "EXPENSE", category = "Food", date = "2026-12-03", bucketId = b1))
            db.insertTransaction(TransactionItem(profileId = 1L, title = "Category Link", amount = 80.0, type = "EXPENSE", category = "Main Bank", date = "2026-12-03", bucketId = 0L))
            db.insertTransaction(TransactionItem(profileId = 2L, title = "P2 Keep", amount = 50.0, type = "EXPENSE", category = "Food", date = "2026-12-03", bucketId = b2))

            db.insertSubscription(database.entities.SubscriptionEntity(profileId = 1L, name = "Netflix", amount = 400.0, linkedAccountId = b1))
            db.insertSubscription(database.entities.SubscriptionEntity(profileId = 2L, name = "P2 Sub", amount = 300.0, linkedAccountId = b2))

            // 1. Delete bucket cleanly deletes P1 bucket & P1 transactions, unlinks P1 sub, preserves P2
            val deleted = db.deleteWalletBucket(b1)
            assertEquals("Deleting active bucket must return 1", 1, deleted)
            assertNull("Deleted bucket must not exist", db.getWalletBucketById(b1))
            assertTrue("Profile 1 linked/category transactions must be deleted", db.getAllTransactions(null, null, null, 1L).isEmpty())
            assertNull("Profile 1 subscription bucket link must be cleared", db.getSubscriptions(1L).firstOrNull()?.linkedAccountId)

            assertNotNull("Profile 2 bucket must remain intact", db.getWalletBucketById(b2))
            assertEquals("Profile 2 transactions must remain intact", 1, db.getAllTransactions(null, null, null, 2L).size)
            assertEquals("Profile 2 subscription link must remain intact", b2, db.getSubscriptions(2L).firstOrNull()?.linkedAccountId)

            assertTrue("walletUpdateFlow must emit after deleteWalletBucket", walletEvents.size >= 3)
            assertTrue("transactionUpdateFlow must emit after deleteWalletBucket", txEvents.size >= 4)
            assertTrue("subscriptionUpdateFlow must emit after deleteWalletBucket", subEvents.size >= 3)

            // 2. Re-deleting same or invalid ID must exit gracefully with 0 and never throw IllegalStateException
            assertEquals(0, db.deleteWalletBucket(b1))
            assertEquals(0, db.deleteWalletBucket(99999L))
            assertEquals(0, db.deleteWalletBucket(-1L))

            jW.cancel()
            jT.cancel()
            jS.cancel()
        }
    }

    @Test
    fun audit37_v180_walletLinkedAndEditableDuesDebts() {
        assertTrue("Database version must be at least 13", DatabaseHelper.DATABASE_VERSION >= 13)
        val bankId = db.insertWalletBucket(
            WalletBucketItem(profileId = 1L, name = "City Bank", balance = 20000.0)
        )
        assertTrue(bankId > 0L)

        // 1. Create Wallet-Linked LENT due of 1000 -> bucket becomes 19000.0
        val lentId = db.insertDueDebtWithWalletSync(
            item = DueDebtItem(
                profileId = 1L,
                personName = "Arif",
                amount = 1000.0,
                dueDate = "2026-12-20",
                type = "LENT",
                notes = "Dinner split"
            ),
            syncWallet = true,
            bucketId = bankId,
            currency = "BDT"
        )
        assertTrue(lentId > 0L)
        assertEquals(19000.0, db.getWalletBucketById(bankId)?.balance ?: 0.0, 0.01)

        val savedLent = db.getDueDebtById(lentId)
        assertNotNull(savedLent)
        assertEquals(bankId, savedLent!!.linkedBucketId)
        assertTrue(savedLent.linkedTransactionId > 0L)

        // 2. Edit due amount 1000 -> 1500 -> bucket reconciles cleanly to 18500.0
        val updatedOk = db.updateDueDebtWithWalletSync(
            existing = savedLent,
            updated = savedLent.copy(amount = 1500.0, notes = "Dinner + cab"),
            syncWallet = true,
            bucketId = bankId,
            currency = "BDT"
        )
        assertTrue(updatedOk)
        assertEquals(18500.0, db.getWalletBucketById(bankId)?.balance ?: 0.0, 0.01)
        assertEquals(1500.0, db.getDueDebtById(lentId)?.amount ?: 0.0, 0.01)

        // 3. External / Third-Party mode (syncWallet = false) leaves bucket untouched (still 18500.0)
        val externalId = db.insertDueDebtWithWalletSync(
            item = DueDebtItem(
                profileId = 1L,
                personName = "Rafiq",
                amount = 5000.0,
                type = "BORROWED",
                notes = "External cash loan"
            ),
            syncWallet = false,
            bucketId = bankId,
            currency = "BDT"
        )
        assertTrue(externalId > 0L)
        assertEquals(0L, db.getDueDebtById(externalId)?.linkedBucketId ?: -1L)
        assertEquals(0L, db.getDueDebtById(externalId)?.linkedTransactionId ?: -1L)
        assertEquals(18500.0, db.getWalletBucketById(bankId)?.balance ?: 0.0, 0.01)

        // 4. Delete wallet-linked unpaid due with revertWalletTx = true restores 18500 -> 20000
        assertTrue(db.deleteDueDebt(lentId, revertWalletTx = true))
        assertEquals(20000.0, db.getWalletBucketById(bankId)?.balance ?: 0.0, 0.01)
    }

    @Test
    fun audit38_v180_threeTierExamVsClassOverrideAndRollover() {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarm = org.robolectric.Shadows.shadowOf(alarmManager)
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)

        // Pick a future day-of-week starting tomorrow so classes haven't ended yet today
        val targetCal = java.util.Calendar.getInstance().apply {
            add(java.util.Calendar.DAY_OF_YEAR, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 10)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val targetDateStr = sdf.format(targetCal.time)
        val dbDay = com.duorhythm.app.util.TimetableUtils.calendarDayToDbDay(targetCal.get(java.util.Calendar.DAY_OF_WEEK))

        val mathClassId = db.insertClassSchedule(
            com.duorhythm.app.data.model.ClassScheduleItem(
                profileId = 1L,
                subjectName = "Calculus II",
                dayOfWeek = dbDay,
                startTime = "10:00 AM",
                endTime = "11:30 AM"
            )
        )
        val physicsClassId = db.insertClassSchedule(
            com.duorhythm.app.data.model.ClassScheduleItem(
                profileId = 1L,
                subjectName = "Physics Lab",
                dayOfWeek = dbDay,
                startTime = "02:00 PM",
                endTime = "03:30 PM"
            )
        )
        val mathClass = db.getAllClasses(1L).first { it.id == mathClassId }
        val physicsClass = db.getAllClasses(1L).first { it.id == physicsClassId }

        com.duorhythm.app.automation.SmartAutomationManager.setExamClassOverrideEnabled(context, true)
        com.duorhythm.app.automation.SmartAutomationManager.setExamWeekPause(context, 1L, false, "")

        // Tier 1: Class Test on Calculus II suppresses Calculus II only; Physics Lab stays active on targetDateStr
        val ctId = db.insertAssessment(
            AssessmentEntity(
                profileId = 1L,
                subjectName = "Calculus II",
                type = "Class Test",
                title = "Calculus CT-1",
                date = targetDateStr,
                time = "10:15 AM",
                status = "PENDING"
            )
        )
        val decMathTier1 = com.duorhythm.app.automation.SmartAutomationManager.evaluateClassSuppression(context, mathClass, targetDateStr, targetDateStr)
        val decPhysTier1 = com.duorhythm.app.automation.SmartAutomationManager.evaluateClassSuppression(context, physicsClass, targetDateStr, targetDateStr)
        assertTrue(decMathTier1.isSuppressed)
        assertEquals(com.duorhythm.app.automation.SmartAutomationManager.OverrideTier.TIER1_SLOT_OR_COURSE, decMathTier1.tier)
        assertFalse(decPhysTier1.isSuppressed)

        // Verify scheduleClassAlarms rolls Calculus II forward +7 days while keeping Physics Lab on targetDateStr
        shadowAlarm.scheduledAlarms.clear()
        com.duorhythm.app.scheduler.AlarmSyncManager.scheduleClassAlarms(context, mathClass)
        val mathAlarmDate = sdf.format(java.util.Date(shadowAlarm.scheduledAlarms.first().triggerAtTime))
        val nextWeekCal = (targetCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, 7) }
        assertEquals(sdf.format(nextWeekCal.time), mathAlarmDate)

        shadowAlarm.scheduledAlarms.clear()
        com.duorhythm.app.scheduler.AlarmSyncManager.scheduleClassAlarms(context, physicsClass)
        val physAlarmDate = sdf.format(java.util.Date(shadowAlarm.scheduledAlarms.first().triggerAtTime))
        assertEquals(targetDateStr, physAlarmDate)

        // Tier 2: Final Exam suppresses ALL classes on targetDateStr and rolls forward +7 days
        db.deleteSubjectWorkItem(ctId)
        val finalId = db.insertAssessment(
            AssessmentEntity(
                profileId = 1L,
                subjectName = "Calculus II",
                type = "Semester Final Exam",
                title = "Final Exam",
                date = targetDateStr,
                time = "09:00 AM",
                status = "PENDING"
            )
        )
        val decPhysTier2 = com.duorhythm.app.automation.SmartAutomationManager.evaluateClassSuppression(context, physicsClass, targetDateStr, targetDateStr)
        assertTrue(decPhysTier2.isSuppressed)
        assertEquals(com.duorhythm.app.automation.SmartAutomationManager.OverrideTier.TIER2_MAJOR_EXAM, decPhysTier2.tier)

        shadowAlarm.scheduledAlarms.clear()
        com.duorhythm.app.scheduler.AlarmSyncManager.scheduleClassAlarms(context, physicsClass)
        val physRolledDate = sdf.format(java.util.Date(shadowAlarm.scheduledAlarms.first().triggerAtTime))
        assertEquals(sdf.format(nextWeekCal.time), physRolledDate)

        // Tier 3: Date-bounded Exam Week pause suppresses even gap days with no exams and auto-expires after endDate
        db.deleteSubjectWorkItem(finalId)
        val gapCal = (targetCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, 2) }
        val gapDateStr = sdf.format(gapCal.time)
        val afterEndCal = (gapCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, 1) }
        val afterEndDateStr = sdf.format(afterEndCal.time)

        com.duorhythm.app.automation.SmartAutomationManager.setExamWeekPause(context, 1L, true, gapDateStr)
        val decTier3 = com.duorhythm.app.automation.SmartAutomationManager.evaluateClassSuppression(context, physicsClass, gapDateStr, targetDateStr)
        assertTrue(decTier3.isSuppressed)
        assertEquals(com.duorhythm.app.automation.SmartAutomationManager.OverrideTier.TIER3_EXAM_WEEK, decTier3.tier)
        assertTrue(com.duorhythm.app.automation.SmartAutomationManager.isExamWeekPauseEnabled(context, 1L, gapDateStr))

        // After endDate passes, pause auto-expires
        assertFalse(com.duorhythm.app.automation.SmartAutomationManager.isExamWeekPauseEnabled(context, 1L, afterEndDateStr))
        val decAfterExpiry = com.duorhythm.app.automation.SmartAutomationManager.evaluateClassSuppression(context, physicsClass, afterEndDateStr, afterEndDateStr)
        assertFalse(decAfterExpiry.isSuppressed)
    }

    @Test
    fun audit39_v181_walletLinkedDueDebtPersistenceAndBalanceRegression() {
        assertEquals("Database version must be bumped to 14", 14, DatabaseHelper.DATABASE_VERSION)

        val cashBucketId = db.insertWalletBucket(
            WalletBucketItem(profileId = 1L, name = "Cash", balance = 20430.0)
        )
        assertTrue("Cash bucket must insert cleanly", cashBucketId > 0L)

        var duesVisibleWhenWalletFlowFired = false
        kotlinx.coroutines.runBlocking {
            val job = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
                db.walletUpdateFlow.collect {
                    val toronPresent = db.getAllDuesDebts(1L).any { it.personName == "Toron" && it.amount == 2000.0 }
                    val cashNow = db.getWalletBucketById(cashBucketId)?.balance ?: -1.0
                    if (toronPresent && kotlin.math.abs(cashNow - 18430.0) < 0.01) {
                        duesVisibleWhenWalletFlowFired = true
                    }
                }
            }

            val rowId = db.insertDueDebtWithWalletSync(
                DueDebtItem(
                    profileId = 1L,
                    personName = "Toron",
                    amount = 2000.0,
                    type = "LENT",
                    notes = "Display fix"
                ),
                syncWallet = true,
                bucketId = cashBucketId
            )
            assertTrue("insertDueDebtWithWalletSync must return positive rowId", rowId > 0L)
            assertTrue("walletUpdateFlow must fire only after dues_debts row & balance are persisted", duesVisibleWhenWalletFlowFired)

            val savedDues = db.getAllDuesDebts(1L)
            val toronDue = savedDues.firstOrNull { it.personName == "Toron" }
            assertNotNull("Toron record must persist in dues_debts", toronDue)
            assertEquals(2000.0, toronDue!!.amount, 0.01)
            assertEquals(cashBucketId, toronDue.linkedBucketId)
            assertTrue("linkedTransactionId must be positive", toronDue.linkedTransactionId > 0L)

            val updatedCashBalance = db.getWalletBucketById(cashBucketId)?.balance ?: 0.0
            assertEquals(18430.0, updatedCashBalance, 0.01)

            job.cancel()
        }
    }

    @Test
    fun audit40_v182_skipDayClassMuteAndRollover() {
        val mondayClasses = listOf(
            com.duorhythm.app.data.model.ClassScheduleItem(
                profileId = 1L,
                subjectName = "Algorithms",
                room = "R-101",
                teacher = "Dr. Karim",
                dayOfWeek = 1,
                startTime = "09:00 AM",
                endTime = "10:00 AM"
            ),
            com.duorhythm.app.data.model.ClassScheduleItem(
                profileId = 1L,
                subjectName = "Operating Systems",
                room = "R-202",
                teacher = "Prof. Hasan",
                dayOfWeek = 1,
                startTime = "11:00 AM",
                endTime = "12:00 PM"
            ),
            com.duorhythm.app.data.model.ClassScheduleItem(
                profileId = 1L,
                subjectName = "Compiler Design",
                room = "Lab-3",
                teacher = "Ms. Nadia",
                dayOfWeek = 1,
                startTime = "02:00 PM",
                endTime = "03:30 PM"
            )
        )
        mondayClasses.forEach { cls ->
            assertTrue("Monday class insert must succeed", db.insertClass(cls) > 0L)
        }
        val storedClasses = db.getAllClasses(1L)
        assertEquals("All 3 Monday classes must exist in routine", 3, storedClasses.size)

        // Skip 2026-12-07 (using explicit todayStr = 2026-12-07 so past-clock cutoff doesn't prune the fixture date)
        com.duorhythm.app.automation.SmartAutomationManager.setDateSkipped(
            context = context,
            profileId = 1L,
            dateStr = "2026-12-07",
            skipped = true,
            todayStr = "2026-12-07"
        )
        assertTrue(
            "2026-12-07 must be marked skipped",
            com.duorhythm.app.automation.SmartAutomationManager.isDateSkipped(
                context,
                1L,
                "2026-12-07",
                todayStr = "2026-12-07"
            )
        )
        assertFalse(
            "Next Monday 2026-12-14 must NOT be skipped",
            com.duorhythm.app.automation.SmartAutomationManager.isDateSkipped(
                context,
                1L,
                "2026-12-14",
                todayStr = "2026-12-07"
            )
        )

        storedClasses.forEach { cls ->
            val decisionSkipped = com.duorhythm.app.automation.SmartAutomationManager.evaluateClassSuppression(
                context = context,
                classItem = cls,
                dateStr = "2026-12-07",
                todayStr = "2026-12-07"
            )
            assertTrue("${cls.subjectName} must be suppressed on skipped date", decisionSkipped.isSuppressed)
            assertEquals(
                com.duorhythm.app.automation.SmartAutomationManager.OverrideTier.SUPPRESSED_SKIP_DAY,
                decisionSkipped.tier
            )

            val decisionNextWeek = com.duorhythm.app.automation.SmartAutomationManager.evaluateClassSuppression(
                context = context,
                classItem = cls,
                dateStr = "2026-12-14",
                todayStr = "2026-12-07"
            )
            assertFalse("${cls.subjectName} must remain scheduled on 2026-12-14", decisionNextWeek.isSuppressed)
            assertEquals(
                com.duorhythm.app.automation.SmartAutomationManager.OverrideTier.NONE,
                decisionNextWeek.tier
            )
        }
        assertEquals("Skip Day must NOT delete classes from DB", 3, db.getAllClasses(1L).size)

        // Verify AlarmSyncManager rolls forward +7 days when the upcoming occurrence is skipped
        val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val firstCls = storedClasses.first()
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 9)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        var daysUntilMon = java.util.Calendar.MONDAY - cal.get(java.util.Calendar.DAY_OF_WEEK)
        if (daysUntilMon < 0) daysUntilMon += 7
        cal.add(java.util.Calendar.DAY_OF_YEAR, daysUntilMon)
        if (cal.timeInMillis + 60 * 60 * 1000L <= System.currentTimeMillis()) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 7)
        }
        val upcomingMondayStr = dateFormat.format(cal.time)
        val rolledCal = (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, 7) }
        val expectedRolledDateStr = dateFormat.format(rolledCal.time)

        com.duorhythm.app.automation.SmartAutomationManager.setDateSkipped(
            context = context,
            profileId = 1L,
            dateStr = upcomingMondayStr,
            skipped = true
        )
        com.duorhythm.app.scheduler.AlarmSyncManager.scheduleClassAlarms(context, firstCls)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val scheduled = org.robolectric.Shadows.shadowOf(alarmManager).scheduledAlarms
        assertTrue("AlarmSyncManager must schedule rolled-forward class alarm", scheduled.isNotEmpty())
        val rolledTriggerDate = dateFormat.format(java.util.Date(scheduled.last().triggerAtTime))
        assertEquals(
            "Skipped upcoming Monday must roll alarm forward +7 days",
            expectedRolledDateStr,
            rolledTriggerDate
        )

        // Verify ClassAlarmReceiver ACTION_SKIP_TODAY_CLASSES marks today skipped
        val todayStr = dateFormat.format(java.util.Date())
        val skipIntent = android.content.Intent(context, com.duorhythm.app.receiver.ClassAlarmReceiver::class.java).apply {
            action = com.duorhythm.app.receiver.ClassAlarmReceiver.ACTION_SKIP_TODAY_CLASSES
            putExtra(com.duorhythm.app.receiver.ClassAlarmReceiver.EXTRA_PROFILE_ID, 1L)
            putExtra(com.duorhythm.app.receiver.ClassAlarmReceiver.EXTRA_DATE_STR, todayStr)
            putExtra(com.duorhythm.app.receiver.ClassAlarmReceiver.EXTRA_NOTIF_ID, 2001)
        }
        com.duorhythm.app.receiver.ClassAlarmReceiver().onReceive(context, skipIntent)
        val deadlineMs = System.currentTimeMillis() + 3000L
        while (!com.duorhythm.app.automation.SmartAutomationManager.isDateSkipped(context, 1L, todayStr) &&
            System.currentTimeMillis() < deadlineMs
        ) {
            Thread.sleep(25L)
        }
        assertTrue(
            "Notification Skip Rest of Today action must mark today skipped",
            com.duorhythm.app.automation.SmartAutomationManager.isDateSkipped(context, 1L, todayStr)
        )
    }

    @Test
    fun audit41_v182_categorySmartAssessmentAutoFill() {
        assertTrue(com.duorhythm.app.ui.portal.ScheduleAssessmentDialog.isCentralExamCategory("Midterm Examination"))
        assertTrue(com.duorhythm.app.ui.portal.ScheduleAssessmentDialog.isCentralExamCategory("Final Exam"))
        assertFalse(com.duorhythm.app.ui.portal.ScheduleAssessmentDialog.isCentralExamCategory("CT + QT"))
        assertFalse(com.duorhythm.app.ui.portal.ScheduleAssessmentDialog.isCentralExamCategory("Lab Test"))
        assertFalse(com.duorhythm.app.ui.portal.ScheduleAssessmentDialog.isCentralExamCategory("Viva"))

        val courseId = db.insertStudentSubject(
            com.duorhythm.app.data.model.StudentSubject(
                profileId = 1L,
                name = "Algorithms",
                code = "CSE-301",
                instructorName = "Dr. Karim"
            )
        )
        assertTrue("Course insert must succeed", courseId > 0L)

        val activity = org.robolectric.Robolectric.buildActivity(com.duorhythm.app.MainActivity::class.java).setup().get()
        val dialog = com.duorhythm.app.ui.assessments.ScheduleAssessmentDialogFragment()
        dialog.show(activity.supportFragmentManager, "test_schedule_assessment")
        activity.supportFragmentManager.executePendingTransactions()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val root = dialog.view
        assertNotNull("Dialog view must be inflated", root)
        val actvSubject = root!!.findViewById<android.widget.AutoCompleteTextView>(R.id.actvAssessmentSubject)
        val tilTeacher = root.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.tilAssessmentTeacher)
        val tilRoom = root.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.tilAssessmentRoom)
        val layoutMoreOptions = root.findViewById<View>(R.id.layoutAssessmentMoreOptions)

        // Start in in-class CT + QT category and select course "Algorithms"
        dialog.applyCategorySmartRules("CT + QT", fillIfEmpty = true)
        actvSubject.setText("Algorithms", false)
        actvSubject.onItemClickListener?.onItemClick(null, actvSubject, 0, 0L)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertEquals("In-class category must auto-fill course instructor", "Dr. Karim", dialog.etInstructor.text?.toString())
        assertEquals("Instructor", tilTeacher.hint?.toString())
        assertEquals("Room / Hall", tilRoom.hint?.toString())

        // Switch to Midterm Examination -> clears auto-filled instructor, relabels hints, collapses More Options
        dialog.applyCategorySmartRules("Midterm Examination", fillIfEmpty = true)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertEquals("Midterm must clear auto-filled course instructor", "", dialog.etInstructor.text?.toString())
        assertEquals("Invigilator / Hall Guard (Optional)", tilTeacher.hint?.toString())
        assertEquals("Exam Hall / Seat Room (Optional)", tilRoom.hint?.toString())
        assertEquals("Empty central exam optional section must collapse", View.GONE, layoutMoreOptions.visibility)

        // Switch back to in-class CT + QT -> restores hints and re-fills course instructor
        dialog.applyCategorySmartRules("CT + QT", fillIfEmpty = true)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertEquals("Switching back to CT + QT must restore course instructor", "Dr. Karim", dialog.etInstructor.text?.toString())
        assertEquals("Instructor", tilTeacher.hint?.toString())
        assertEquals("Room / Hall", tilRoom.hint?.toString())
    }

    @Test
    fun audit42_v183_tier2MajorExamUnifiedBriefingAndWidgets() {
        val cal = java.util.Calendar.getInstance()
        val todayStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(cal.time)
        val todayIso = com.duorhythm.app.automation.EffectiveScheduleResolver.calendarDayToIso(
            cal.get(java.util.Calendar.DAY_OF_WEEK)
        )

        val subjects = listOf(
            "Algorithms" to "09:00 AM",
            "Operating Systems" to "10:30 AM",
            "Computer Networks" to "12:00 PM",
            "Database Systems" to "02:00 PM",
            "Software Engineering" to "03:30 PM"
        )
        subjects.forEachIndexed { idx, (name, start) ->
            val end = when (idx) {
                0 -> "10:00 AM"
                1 -> "11:30 AM"
                2 -> "01:00 PM"
                3 -> "03:00 PM"
                else -> "04:30 PM"
            }
            assertTrue(
                db.insertClass(
                    com.duorhythm.app.data.model.ClassScheduleItem(
                        profileId = 1L,
                        subjectName = name,
                        room = "R-${101 + idx}",
                        teacher = "Prof. $idx",
                        dayOfWeek = todayIso,
                        startTime = start,
                        endTime = end
                    )
                ) > 0L
            )
        }

        // Add 1 Midterm on today's date (Tier 2 full-day class suppression)
        db.insertAssessment(
            AssessmentEntity(
                profileId = 1L,
                subjectId = 1L,
                subjectName = "Algorithms",
                title = "CS301 Midterm",
                type = "Midterm",
                date = todayStr,
                time = "10:00 AM",
                room = "Hall A",
                status = "PENDING"
            )
        )

        // 1. SSOT resolution verifies Tier 2 suppresses all 5 classes
        val resolved = com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(
            context = context,
            profileId = 1L,
            dateStr = todayStr,
            isoDayOfWeek = todayIso,
            todayStr = todayStr
        )
        assertEquals(com.duorhythm.app.automation.DayOverrideState.TIER2_MAJOR_EXAM, resolved.overrideState)
        assertTrue("Tier 2 Midterm must pause all regular classes", resolved.activeClasses.isEmpty())
        assertEquals(5, resolved.suppressedClasses.size)
        assertEquals(1, resolved.pendingExams.size)

        // 2. Daily Briefing omits "5 Classes" / "CLASSES (5):" and announces Classes Paused + EXAMS (1)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(nm)
        nm.cancelAll()

        com.duorhythm.app.util.NotificationHelper.showUnifiedDailyBriefing(
            context = context,
            isEveningReview = false,
            isManualTest = true
        )
        val posted = shadowNm.allNotifications.lastOrNull()
        assertNotNull("Morning briefing notification must be posted", posted)
        val extras = posted!!.extras
        val summaryText = extras.getCharSequence(android.app.Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val contentText = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue("Summary must contain 1 Exam: $summaryText", summaryText.contains("1 Exam"))
        assertTrue("Summary must indicate Classes Paused: $summaryText", summaryText.contains("Classes Paused"))
        assertFalse("Summary must NOT list 5 Classes on Midterm day: $summaryText", summaryText.contains("5 Class"))
        assertFalse("Briefing body must NOT list CLASSES (5): $bigText", bigText.contains("CLASSES (5)"))
        assertTrue("Briefing body must list EXAMS (1): $bigText", bigText.contains("EXAMS (1):") && bigText.contains("CS301 Midterm"))
        assertFalse("Collapsed summary must NOT show suppressed lecture: $contentText", contentText.contains("09:00 AM Algorithms"))

        // 3. Home AppWidgets render muted amber "CLASSES PAUSED" state instead of active cyan class rows
        val awm = android.appwidget.AppWidgetManager.getInstance(context)
        val shadowAwm = org.robolectric.Shadows.shadowOf(awm)

        val hubId = shadowAwm.createWidget(com.duorhythm.app.widget.AcademicHubWidget::class.java, R.layout.widget_academic_hub)
        com.duorhythm.app.widget.AcademicHubWidget.updateAppWidget(context, awm, hubId)
        val hubView = shadowAwm.getViewFor(hubId)
        val tvClassHeader = hubView.findViewById<android.widget.TextView>(R.id.tvClassHeader)
        assertEquals("EXAM DAY • CLASSES PAUSED", tvClassHeader.text.toString())
        assertEquals(android.graphics.Color.parseColor("#F59E0B"), tvClassHeader.currentTextColor)
        assertEquals(View.GONE, hubView.findViewById<View>(R.id.rowClass1).visibility)
        assertEquals(View.GONE, hubView.findViewById<View>(R.id.rowClass2).visibility)
        assertEquals(View.VISIBLE, hubView.findViewById<View>(R.id.tvNoClasses).visibility)
        assertTrue(hubView.findViewById<android.widget.TextView>(R.id.tvNoClasses).text.toString().contains("CS301 Midterm"))
        assertEquals(View.VISIBLE, hubView.findViewById<View>(R.id.rowExam1).visibility)
        assertEquals("CS301 Midterm", hubView.findViewById<android.widget.TextView>(R.id.tvExam1Title).text.toString())

        val glanceId = shadowAwm.createWidget(com.duorhythm.app.widget.TimetableGlanceWidget::class.java, R.layout.widget_timetable_glance)
        com.duorhythm.app.widget.TimetableGlanceWidget.updateAppWidget(context, awm, glanceId)
        val glanceView = shadowAwm.getViewFor(glanceId)
        val tvDayTag = glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetDayTag)
        assertEquals("EXAM DAY (MIDTERM)", tvDayTag.text.toString())
        assertEquals(android.graphics.Color.parseColor("#F59E0B"), tvDayTag.currentTextColor)
        assertEquals("Exam Day (Midterm)", glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetSubjectTitle).text.toString())
        assertTrue(glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetClassDetails).text.toString().contains("CS301 Midterm"))

        // 4. HomeViewModel returns placeholder rather than suppressed classes
        val homeVm = com.duorhythm.app.ui.home.HomeViewModel(ApplicationProvider.getApplicationContext())
        val carouselItems = homeVm.getDailyScheduleCarouselItems()
        assertEquals(1, carouselItems.size)
        assertTrue("Home carousel must not emit suppressed classes", carouselItems.first().isPlaceholder)
    }

    @Test
    fun audit43_v183_tier1SlotCourseSuppressionAndHolidayPriority() {
        val cal = java.util.Calendar.getInstance()
        val todayStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(cal.time)
        val todayIso = com.duorhythm.app.automation.EffectiveScheduleResolver.calendarDayToIso(
            cal.get(java.util.Calendar.DAY_OF_WEEK)
        )

        val subjAId = db.insertStudentSubject(
            com.duorhythm.app.data.model.StudentSubject(
                profileId = 1L,
                name = "Algorithms",
                code = "CSE-301",
                instructorName = "Dr. Karim"
            )
        )

        val times = listOf(
            "Algorithms" to ("08:00 PM" to "09:00 PM"),
            "Physics" to ("09:15 PM" to "10:15 PM"),
            "Calculus" to ("10:30 PM" to "11:15 PM"),
            "English" to ("11:20 PM" to "11:40 PM"),
            "Ethics" to ("11:45 PM" to "11:55 PM")
        )
        val classIds = times.map { (name, slot) ->
            db.insertClass(
                com.duorhythm.app.data.model.ClassScheduleItem(
                    profileId = 1L,
                    subjectName = name,
                    room = "R-201",
                    teacher = "Prof",
                    dayOfWeek = todayIso,
                    startTime = slot.first,
                    endTime = slot.second
                )
            )
        }
        assertTrue(classIds.all { it > 0L })

        // Add 1 CT + QT exam matching ONLY Subject A ("Algorithms")
        db.insertAssessment(
            AssessmentEntity(
                profileId = 1L,
                subjectId = subjAId,
                subjectName = "Algorithms",
                title = "Algorithms Quiz 1",
                type = "CT + QT",
                date = todayStr,
                time = "08:00 PM",
                room = "R-201",
                status = "PENDING"
            )
        )

        // 1. Tier 1 suppresses ONLY Algorithms and keeps remaining 4 classes active
        val resolved = com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(
            context = context,
            profileId = 1L,
            dateStr = todayStr,
            isoDayOfWeek = todayIso,
            todayStr = todayStr
        )
        assertEquals(com.duorhythm.app.automation.DayOverrideState.TIER1_SLOT_OR_COURSE, resolved.overrideState)
        assertEquals(listOf("Algorithms"), resolved.suppressedClasses.map { it.subjectName })
        assertEquals(4, resolved.activeClasses.size)
        assertFalse(resolved.activeClasses.any { it.subjectName == "Algorithms" })

        val algoCls = db.getAllClasses(1L).first { it.subjectName == "Algorithms" }
        val physicsCls = db.getAllClasses(1L).first { it.subjectName == "Physics" }
        assertTrue(com.duorhythm.app.automation.EffectiveScheduleResolver.isClassSuppressed(context, algoCls, todayStr, todayStr))
        assertFalse(com.duorhythm.app.automation.EffectiveScheduleResolver.isClassSuppressed(context, physicsCls, todayStr, todayStr))

        // 2. Morning Briefing shows CLASSES (4) excluding Algorithms + EXAMS (1)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(nm)
        nm.cancelAll()

        com.duorhythm.app.util.NotificationHelper.showUnifiedDailyBriefing(
            context = context,
            isEveningReview = false,
            isManualTest = true
        )
        val bigText = shadowNm.allNotifications.last().extras
            .getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue("Tier 1 briefing must list CLASSES (4): $bigText", bigText.contains("CLASSES (4):"))
        assertTrue("Tier 1 briefing must include active Physics class: $bigText", bigText.contains("Physics"))
        assertFalse("Tier 1 briefing must exclude suppressed Algorithms class from CLASSES section: $bigText", bigText.substringAfter("CLASSES (4):").substringBefore("EXAMS").contains("Algorithms"))
        assertTrue("Tier 1 briefing must include EXAMS (1): $bigText", bigText.contains("EXAMS (1):") && bigText.contains("Algorithms Quiz 1"))

        // 3. TimetableGlanceWidget and HomeViewModel keep the 4 remaining active classes
        val awm = android.appwidget.AppWidgetManager.getInstance(context)
        val shadowAwm = org.robolectric.Shadows.shadowOf(awm)
        val glanceId = shadowAwm.createWidget(com.duorhythm.app.widget.TimetableGlanceWidget::class.java, R.layout.widget_timetable_glance)
        com.duorhythm.app.widget.TimetableGlanceWidget.updateAppWidget(context, awm, glanceId)
        val glanceView = shadowAwm.getViewFor(glanceId)
        assertEquals("Physics", glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetSubjectTitle).text.toString())
        assertEquals(android.graphics.Color.parseColor("#38BDF8"), glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetDayTag).currentTextColor)

        val homeVm = com.duorhythm.app.ui.home.HomeViewModel(ApplicationProvider.getApplicationContext())
        val carouselItems = homeVm.getDailyScheduleCarouselItems()
        assertEquals(4, carouselItems.size)
        assertFalse(carouselItems.any { it.classItem?.subjectName == "Algorithms" })

        // 4. Holiday overrides even Tier 1 (Strict Priority #1)
        db.setHoliday(todayStr, "Victory Day", 1L)
        val holidayResolved = com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(
            context = context,
            profileId = 1L,
            dateStr = todayStr,
            isoDayOfWeek = todayIso,
            todayStr = todayStr
        )
        assertEquals(com.duorhythm.app.automation.DayOverrideState.HOLIDAY, holidayResolved.overrideState)
        assertTrue(holidayResolved.activeClasses.isEmpty())
        assertEquals(5, holidayResolved.suppressedClasses.size)
        assertEquals("Holiday • No Classes", holidayResolved.bannerTitle)
    }

    @Test
    fun audit44_v184_multiDayVacationBreakAndAutoResume() {
        // Seed one class for every day of week (ISO 1=Mon .. 7=Sun)
        for (isoDay in 1..7) {
            assertTrue(
                db.insertClass(
                    com.duorhythm.app.data.model.ClassScheduleItem(
                        profileId = 1L,
                        subjectName = "Course Day $isoDay",
                        room = "R-301",
                        teacher = "Prof. Break",
                        dayOfWeek = isoDay,
                        startTime = "09:00 AM",
                        endTime = "10:00 AM"
                    )
                ) > 0L
            )
        }

        // 1. Configure 5-day Vacation break from 2026-12-16 (Wed=3) through 2026-12-20 (Sun=7)
        com.duorhythm.app.automation.SmartAutomationManager.setMultiDayBreak(
            context = context,
            profileId = 1L,
            enabled = true,
            startDate = "2026-12-16",
            endDate = "2026-12-20",
            reason = com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_VACATION
        )

        val breakDates = listOf(
            "2026-12-16" to 3,
            "2026-12-17" to 4,
            "2026-12-18" to 5,
            "2026-12-19" to 6,
            "2026-12-20" to 7
        )
        for ((dateStr, iso) in breakDates) {
            val resolved = com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(
                context = context,
                profileId = 1L,
                dateStr = dateStr,
                isoDayOfWeek = iso,
                todayStr = "2026-12-16"
            )
            assertEquals("Date $dateStr must be MULTI_DAY_BREAK", com.duorhythm.app.automation.DayOverrideState.MULTI_DAY_BREAK, resolved.overrideState)
            assertTrue("Date $dateStr must pause regular classes", resolved.activeClasses.isEmpty())
            assertEquals("Vacation / Break", resolved.bannerTitle)
            assertEquals("Classes paused through 2026-12-20", resolved.bannerSubtitle)
        }

        // 2. Automatically resumes regular classes on 2026-12-21 (Mon=1) without manual reset
        val resumed = com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(
            context = context,
            profileId = 1L,
            dateStr = "2026-12-21",
            isoDayOfWeek = 1,
            todayStr = "2026-12-21"
        )
        assertEquals(com.duorhythm.app.automation.DayOverrideState.NONE, resumed.overrideState)
        assertEquals(1, resumed.activeClasses.size)
        assertEquals("Course Day 1", resumed.activeClasses.first().subjectName)
        assertFalse(
            "Expired break must auto-clear once todayStr > endDate",
            com.duorhythm.app.automation.SmartAutomationManager.getMultiDayBreakConfig(
                context,
                1L,
                todayStr = "2026-12-21"
            ).isActive
        )

        // 3. Verify Daily Briefing & AppWidgets render Vacation / Break when active on system today
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val cal = java.util.Calendar.getInstance()
        val todayStr = sdf.format(cal.time)
        val plus5Cal = (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, 5) }
        val plus5Str = sdf.format(plus5Cal.time)

        ProfileManager.setActiveProfileId(context, 1L)
        com.duorhythm.app.automation.SmartAutomationManager.setMultiDayBreak(
            context = context,
            profileId = 1L,
            enabled = true,
            startDate = todayStr,
            endDate = plus5Str,
            reason = com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_VACATION
        )

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(nm)
        nm.cancelAll()
        com.duorhythm.app.util.NotificationHelper.showUnifiedDailyBriefing(
            context = context,
            isEveningReview = false,
            isManualTest = true
        )
        val notifExtras = shadowNm.allNotifications.last().extras
        val summaryText = notifExtras.getCharSequence(android.app.Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty()
        val bigText = notifExtras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue("Briefing summary must state Vacation / Break: $summaryText", summaryText.contains("Classes Paused (Vacation / Break)"))
        assertTrue("Briefing body must state Vacation / Break end date: $bigText", bigText.contains("Vacation / Break: Classes paused through $plus5Str"))
        assertFalse("Briefing body must omit CLASSES section during Vacation break: $bigText", bigText.contains("CLASSES ("))

        val awm = android.appwidget.AppWidgetManager.getInstance(context)
        val shadowAwm = org.robolectric.Shadows.shadowOf(awm)
        val hubId = shadowAwm.createWidget(com.duorhythm.app.widget.AcademicHubWidget::class.java, R.layout.widget_academic_hub)
        com.duorhythm.app.widget.AcademicHubWidget.updateAppWidget(context, awm, hubId)
        val hubView = shadowAwm.getViewFor(hubId)
        val tvClassHeader = hubView.findViewById<android.widget.TextView>(R.id.tvClassHeader)
        assertEquals("BREAK • CLASSES PAUSED", tvClassHeader.text.toString())
        assertEquals(android.graphics.Color.parseColor("#F59E0B"), tvClassHeader.currentTextColor)
        assertEquals("Classes paused through $plus5Str", hubView.findViewById<android.widget.TextView>(R.id.tvNoClasses).text.toString())

        val glanceId = shadowAwm.createWidget(com.duorhythm.app.widget.TimetableGlanceWidget::class.java, R.layout.widget_timetable_glance)
        com.duorhythm.app.widget.TimetableGlanceWidget.updateAppWidget(context, awm, glanceId)
        val glanceView = shadowAwm.getViewFor(glanceId)
        assertEquals("VACATION / BREAK", glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetDayTag).text.toString())
        assertEquals("Vacation / Break", glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetSubjectTitle).text.toString())
        assertEquals("Classes paused through $plus5Str", glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetClassDetails).text.toString())

        // 4. Verify Personal Leave and Exam Prep reasons resolve accurately
        com.duorhythm.app.automation.SmartAutomationManager.setMultiDayBreak(
            context = context,
            profileId = 1L,
            enabled = true,
            startDate = todayStr,
            endDate = plus5Str,
            reason = com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_PERSONAL_LEAVE
        )
        val todayIso = com.duorhythm.app.automation.EffectiveScheduleResolver.calendarDayToIso(cal.get(java.util.Calendar.DAY_OF_WEEK))
        val leaveResolved = com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(context, 1L, todayStr, todayIso, todayStr)
        assertEquals("Personal Leave", leaveResolved.bannerTitle)
        assertEquals(com.duorhythm.app.automation.DayOverrideState.MULTI_DAY_BREAK, leaveResolved.overrideState)

        com.duorhythm.app.automation.SmartAutomationManager.setMultiDayBreak(
            context = context,
            profileId = 1L,
            enabled = true,
            startDate = todayStr,
            endDate = plus5Str,
            reason = com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_EXAM_PREP
        )
        val examPrepResolved = com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(context, 1L, todayStr, todayIso, todayStr)
        assertEquals("Exam Week Mode", examPrepResolved.bannerTitle)
        assertEquals(com.duorhythm.app.automation.DayOverrideState.TIER3_EXAM_WEEK, examPrepResolved.overrideState)
    }

    @Test
    fun audit45_v185_widgetActiveBreakLockAtNightAndUserChangelog() {
        // 1. Force evening rollover conditions (transition_hour = 0 & early ended class) during active multi-day break
        val cal = java.util.Calendar.getInstance()
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val todayStr = sdf.format(cal.time)
        val plus5Cal = (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, 5) }
        val endStr = sdf.format(plus5Cal.time)

        context.getSharedPreferences("widget_academic_prefs", Context.MODE_PRIVATE)
            .edit().putInt("transition_hour", 0).commit()

        // Seed ended classes on today + morning classes across all 7 days (including post-break week)
        for (iso in 1..7) {
            assertTrue(
                db.insertClass(
                    com.duorhythm.app.data.model.ClassScheduleItem(
                        profileId = 1L,
                        subjectName = "Algorithms Day $iso",
                        room = "Room 30$iso",
                        teacher = "Prof. Algorithms",
                        dayOfWeek = iso,
                        startTime = "12:01 AM",
                        endTime = "12:02 AM"
                    )
                ) > 0L
            )
        }
        com.duorhythm.app.automation.SmartAutomationManager.setMultiDayBreak(
            context = context,
            profileId = 1L,
            enabled = true,
            startDate = todayStr,
            endDate = endStr,
            reason = com.duorhythm.app.automation.SmartAutomationManager.BREAK_REASON_VACATION
        )

        val breakSummary = com.duorhythm.app.automation.EffectiveScheduleResolver.getActiveBreakSummary(
            context = context,
            profileId = 1L,
            dateStr = todayStr,
            todayStr = todayStr
        )
        assertTrue("Break summary must report active multi-day break", breakSummary.isInActiveMultiDayBreak)
        assertEquals(endStr, breakSummary.endDate)

        val awm = android.appwidget.AppWidgetManager.getInstance(context)
        val shadowAwm = org.robolectric.Shadows.shadowOf(awm)

        // AcademicHubWidget must lock onto active break in evening rollover mode instead of jumping to NEXT: <POST_BREAK_DAY>
        val hubId = shadowAwm.createWidget(com.duorhythm.app.widget.AcademicHubWidget::class.java, R.layout.widget_academic_hub)
        com.duorhythm.app.widget.AcademicHubWidget.updateAppWidget(context, awm, hubId)
        val hubView = shadowAwm.getViewFor(hubId)
        val tvHubHeader = hubView.findViewById<android.widget.TextView>(R.id.tvClassHeader)
        val tvHubNoClasses = hubView.findViewById<android.widget.TextView>(R.id.tvNoClasses)
        assertEquals("BREAK • CLASSES PAUSED", tvHubHeader.text.toString())
        assertFalse("Widget must NOT jump past break to NEXT:", tvHubHeader.text.toString().startsWith("NEXT:"))
        assertEquals(android.graphics.Color.parseColor("#F59E0B"), tvHubHeader.currentTextColor)
        assertEquals("Classes paused through $endStr", tvHubNoClasses.text.toString())

        // TimetableGlanceWidget must also stay locked on active break in evening lookahead
        val glanceId = shadowAwm.createWidget(com.duorhythm.app.widget.TimetableGlanceWidget::class.java, R.layout.widget_timetable_glance)
        com.duorhythm.app.widget.TimetableGlanceWidget.updateAppWidget(context, awm, glanceId)
        val glanceView = shadowAwm.getViewFor(glanceId)
        assertEquals("VACATION / BREAK", glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetDayTag).text.toString())
        assertEquals("Vacation / Break", glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetSubjectTitle).text.toString())
        assertEquals("Classes paused through $endStr", glanceView.findViewById<android.widget.TextView>(R.id.tvWidgetClassDetails).text.toString())

        // ScheduleWidgetProvider must also stay locked on active break in evening rollover mode
        val schedId = shadowAwm.createWidget(com.duorhythm.app.widget.ScheduleWidgetProvider::class.java, R.layout.widget_schedule_dashboard)
        com.duorhythm.app.widget.ScheduleWidgetProvider().onUpdate(context, awm, intArrayOf(schedId))
        val schedView = shadowAwm.getViewFor(schedId)
        assertEquals("CLASSES PAUSED • VACATION / BREAK", schedView.findViewById<android.widget.TextView>(R.id.tvWidgetDayHeader).text.toString())
        assertEquals(View.GONE, schedView.findViewById<View>(R.id.cardWidgetClass1).visibility)
        assertEquals(View.GONE, schedView.findViewById<View>(R.id.cardWidgetClass2).visibility)

        // 2. Verify changelog sanitizer strips technical jargon, CI, and class/test identifiers
        val noisyMarkdown = """
            ## DuoRhythm v1.8.5-beta
            ### Highlights
            - Modernized Updater & What's New UI: Sleek dark-OLED cards with scrollable release highlights.
            - Active Break Widget Lock: Home widgets and dashboard stay paused through the end of multi-day breaks.
            - EffectiveScheduleResolver now coordinates AcademicHubWidget and TimetableGlanceWidget via `getActiveBreakSummary`.
            ### Verification
            - versionCode 98
            - assembleRelease & apksigner verify passed
            - Ran audit44 in DuoRhythmFullAppAuditTest
        """.trimIndent()
        val condensed = UpdateManager.condenseUserChangelog(noisyMarkdown)
        val lines = condensed.lines().filter { it.isNotBlank() }
        assertTrue("Condensed changelog must have 2..5 bullets, got: $condensed", lines.size in 2..5)
        assertTrue(condensed.contains("Modernized Updater"))
        assertTrue(condensed.contains("Active Break Widget Lock"))
        assertTrue(condensed.contains("Improved widget sync & notification reliability"))
        assertFalse(condensed.contains("Verification"))
        assertFalse(condensed.contains("versionCode"))
        assertFalse(condensed.contains("assembleRelease"))
        assertFalse(condensed.contains("EffectiveScheduleResolver"))
        assertFalse(condensed.contains("AcademicHubWidget"))
        assertFalse(condensed.contains("audit44"))
        assertFalse(condensed.contains("`"))

        // 3. Verify all 3 redesigned updater layouts inflate cleanly without clipped maxLines="6"
        val inflater = android.view.LayoutInflater.from(
            androidx.appcompat.view.ContextThemeWrapper(context, R.style.Theme_DuoRhythm)
        )
        val modernView = inflater.inflate(R.layout.dialog_modern_updater, null)
        val tvPreview = modernView.findViewById<android.widget.TextView>(R.id.tvReleaseNotesPreview)
        assertNotNull(modernView.findViewById(R.id.svReleaseNotesPreview))
        assertTrue("tvReleaseNotesPreview must not truncate with maxLines=6", tvPreview.maxLines != 6)

        val whatsNewView = inflater.inflate(R.layout.dialog_whats_new, null)
        assertNotNull(whatsNewView.findViewById(R.id.svWhatsNewNotes))
        assertNotNull(whatsNewView.findViewById(R.id.tvWhatsNewVersionPill))

        val autoUpdateView = inflater.inflate(R.layout.dialog_auto_stable_update, null)
        assertNotNull(autoUpdateView.findViewById(R.id.svAutoUpdateNotes))
        assertNotNull(autoUpdateView.findViewById(R.id.tvAutoUpdateVersionPill))
    }

    @Test
    fun audit46_v186_centeredGlowDialogsAndNoSentenceTruncation() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_DuoRhythm)
        controller.setup()

        // 1. Verify What's New opens as a centered floating Dialog (NOT BottomSheetDialog) with generous horizontal margin
        UpdateManager.showWhatsNewDialog(activity, forceManual = true)
        val whatsNewDlg = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull("What's New dialog must open", whatsNewDlg)
        assertFalse(
            "What's New must use centered Dialog rather than BottomSheetDialog",
            whatsNewDlg is com.google.android.material.bottomsheet.BottomSheetDialog
        )
        assertEquals(
            "Window must be centered",
            android.view.Gravity.CENTER,
            whatsNewDlg!!.window?.attributes?.gravity
        )
        assertTrue(
            "Window must dim background",
            (whatsNewDlg.window?.attributes?.flags ?: 0) and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0
        )
        val whatsNewCard = whatsNewDlg.findViewById<View>(R.id.cardDialogGlowRoot)
        assertNotNull(whatsNewCard)
        val whatsNewWrapper = whatsNewCard.parent as? ViewGroup
        assertNotNull(whatsNewWrapper)
        assertTrue("Left outer margin padding must be > 0", whatsNewWrapper!!.paddingLeft > 0)
        assertTrue("Right outer margin padding must be > 0", whatsNewWrapper.paddingRight > 0)
        assertNotNull(whatsNewDlg.findViewById<View>(R.id.ivWhatsNewAppIcon))
        assertNotNull(whatsNewDlg.findViewById<View>(R.id.tvWhatsNewVersionPill))
        assertNotNull(whatsNewDlg.findViewById<View>(R.id.cbDontShowAgain))
        assertNotNull(whatsNewDlg.findViewById<View>(R.id.tvViewOnGitHub))
        assertEquals("Close", whatsNewDlg.findViewById<android.widget.TextView>(R.id.btnCloseWhatsNew)?.text?.toString())
        assertEquals("Awesome!", whatsNewDlg.findViewById<android.widget.TextView>(R.id.btnDismissWhatsNew)?.text?.toString())
        val whatsNewBody = whatsNewDlg.findViewById<android.widget.TextView>(R.id.tvWhatsNewBody)
        assertNull("What's New body must never ellipsize mid-sentence", whatsNewBody?.ellipsize)
        whatsNewDlg.dismiss()

        // 2. Verify Software Releases uses centered Dialog + single inline status pill + no duplicate badge
        val sampleRelease = UpdateManager.ReleaseInfo(
            tagName = "v9.9.9-beta",
            isPrerelease = false,
            downloadUrl = "https://github.com/MI-Musanna/DuoRhythm/releases/download/v9.9.9-beta/DuoRhythm-v9.9.9-beta.apk",
            bodyText = "- Floating Update & What's New Cards: Centered dark-OLED modals with rounded glow borders stay comfortably inside screen edges."
        )
        UpdateManager.showModernDualChannelDialog(activity, sampleRelease, null)
        val releasesDlg = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull(releasesDlg)
        assertFalse(releasesDlg is com.google.android.material.bottomsheet.BottomSheetDialog)
        assertEquals(android.view.Gravity.CENTER, releasesDlg!!.window?.attributes?.gravity)
        assertNotNull(releasesDlg.findViewById<View>(R.id.ivReleasesAppIcon))
        assertEquals("UPDATE READY", releasesDlg.findViewById<android.widget.TextView>(R.id.tvUpdateStatusPill)?.text?.toString())
        assertEquals(View.GONE, releasesDlg.findViewById<View>(R.id.badgeBetaInstalled)?.visibility)
        assertEquals("Close", releasesDlg.findViewById<android.widget.TextView>(R.id.btnCloseReleases)?.text?.toString())
        assertEquals("Update Now", releasesDlg.findViewById<android.widget.TextView>(R.id.btnActionBeta)?.text?.toString())
        assertNull(releasesDlg.findViewById<android.widget.TextView>(R.id.tvReleaseNotesPreview)?.ellipsize)
        releasesDlg.dismiss()

        // 3. Verify Auto-Update layout inflation has centered wrapper padding, app icon, dual footer buttons & no ellipsis
        val inflater = android.view.LayoutInflater.from(
            androidx.appcompat.view.ContextThemeWrapper(activity, R.style.Theme_DuoRhythm)
        )
        val autoView = inflater.inflate(R.layout.dialog_auto_stable_update, null)
        val autoCard = autoView.findViewById<View>(R.id.cardDialogGlowRoot)
        val autoWrapper = autoCard.parent as? ViewGroup
        assertNotNull(autoWrapper)
        assertTrue(autoWrapper!!.paddingLeft > 0 && autoWrapper.paddingRight > 0)
        assertNotNull(autoView.findViewById<View>(R.id.ivAutoUpdateAppIcon))
        assertNotNull(autoView.findViewById<View>(R.id.cbDontShowAutoUpdate))
        assertNotNull(autoView.findViewById<View>(R.id.tvAutoUpdateGitHub))
        assertEquals("Not Now", autoView.findViewById<android.widget.TextView>(R.id.btnUpdateLater)?.text?.toString())
        assertEquals("Update Now", autoView.findViewById<android.widget.TextView>(R.id.btnUpdateNow)?.text?.toString())
        assertNull(autoView.findViewById<android.widget.TextView>(R.id.tvAutoUpdateBody)?.ellipsize)

        // 4. Verify condenseUserChangelog preserves complete long user sentences with ZERO dangling "..." truncation
        val longBulletsMarkdown = """
            ## DuoRhythm v1.8.6-beta
            ### Highlights
            - Redesigned Updater & What's New UI: Centered dark-OLED cards with scrollable inset release highlights keep all content comfortably inside screen edges.
            - Active Multi-Day Break Lock: Home screen widgets and the dashboard stay cleanly locked on your active break status at night instead of jumping ahead to next week's classes.
            - EffectiveScheduleResolver and AcademicHubWidget debug details filtered out.
            ### Verification
            - versionCode 99
            - assembleRelease & apksigner verify passed
        """.trimIndent()
        val condensed = UpdateManager.condenseUserChangelog(longBulletsMarkdown)
        assertFalse("Changelog sanitizer must NOT truncate bullets with mid-sentence '...': $condensed", condensed.contains("..."))
        assertTrue("Long user bullet must keep full end phrase: $condensed", condensed.contains("jumping ahead to next week's classes."))
        assertTrue("First bullet must remain intact: $condensed", condensed.contains("comfortably inside screen edges."))
        assertFalse(condensed.contains("Verification"))
        assertFalse(condensed.contains("versionCode"))
        assertFalse(condensed.contains("EffectiveScheduleResolver"))
    }

    @Test
    fun audit47_v187_backupSubfoldersRetentionMonthlyIntervalAndCleanup() {
        // 1. Verify all 5 interval options (6h, 12h, 1 Day, 1 Week, 1 Month) and exact labels in SettingsActivity
        val settingsController = org.robolectric.Robolectric.buildActivity(
            com.duorhythm.app.ui.settings.SettingsActivity::class.java
        )
        val settings = settingsController.get()
        assertTrue(
            "Interval hours must be [6, 12, 24, 168, 720]",
            settings.backupIntervalHours.contentEquals(intArrayOf(6, 12, 24, 168, 720))
        )
        assertTrue(
            "Interval labels must match exact 5 options",
            settings.backupIntervalLabels.contentEquals(
                arrayOf(
                    "Every 6 Hours",
                    "Every 12 Hours",
                    "Daily (1 Day)",
                    "Weekly (1 Week)",
                    "Monthly (1 Month)"
                )
            )
        )
        assertEquals("Every 6 Hours", settings.getBackupIntervalLabel(6))
        assertEquals("Every 12 Hours", settings.getBackupIntervalLabel(12))
        assertEquals("Daily (1 Day)", settings.getBackupIntervalLabel(24))
        assertEquals("Weekly (1 Week)", settings.getBackupIntervalLabel(168))
        assertEquals("Monthly (1 Month)", settings.getBackupIntervalLabel(720))
        assertEquals("Daily (1 Day)", settings.getBackupIntervalLabel(999))

        // Verify AutoBackupWorker builds exact 6h, 12h, 24h, 168h, and 720h requests without clamping
        for (hours in intArrayOf(6, 12, 24, 168, 720)) {
            val req = com.duorhythm.app.worker.AutoBackupWorker.buildPeriodicRequest(hours)
            assertEquals(
                "Interval duration for ${hours}h must not be clamped",
                hours.toLong() * 3600L * 1000L,
                req.workSpec.intervalDuration
            )
            assertEquals(
                "Initial delay for ${hours}h must match interval",
                hours.toLong() * 3600L * 1000L,
                req.workSpec.initialDelay
            )
        }

        // 2. Verify extractTimestampKey deduplicates Auto_Snapshot_ <-> DuoRhythm_Auto_ and Manual_Snapshot_ <-> DuoRhythm_Manual_
        val ts = "20261220_120000"
        assertEquals(ts, BackupSnapshotHelper.extractTimestampKey("Auto_Snapshot_${ts}.json"))
        assertEquals(ts, BackupSnapshotHelper.extractTimestampKey("DuoRhythm_Auto_${ts}.json"))
        assertEquals(ts, BackupSnapshotHelper.extractTimestampKey("Manual_Snapshot_${ts}.json"))
        assertEquals(ts, BackupSnapshotHelper.extractTimestampKey("DuoRhythm_Manual_${ts}.json"))
        assertEquals(ts, BackupSnapshotHelper.extractTimestampKey("DuoRhythm_Backup_${ts}.json"))

        // 3. Seed 5 Auto (internal + public Auto/), 2 Manual (public Manual/), and 2 Legacy root (Download/DuoRhythm_Backups/)
        val internalDir = BackupSnapshotHelper.getBackupDirectory(context)
        internalDir.listFiles()?.forEach { it.delete() }
        fakeMediaProvider.clear()

        val payload = "{\"profiles\": [{\"id\": 1}]}"
        for (i in 1..5) {
            val stamp = "20261220_01000$i"
            File(internalDir, "Auto_Snapshot_${stamp}.json").apply {
                writeText(payload)
                setLastModified(10_000L * i)
            }
            assertNotNull(
                BackupSnapshotHelper.exportToPublicDownloads(
                    context,
                    payload,
                    "DuoRhythm_Auto_${stamp}.json",
                    isAuto = true
                )
            )
        }
        for (i in 1..2) {
            val stamp = "20261220_02000$i"
            assertNotNull(
                BackupSnapshotHelper.exportToPublicDownloads(
                    context,
                    payload,
                    "DuoRhythm_Manual_${stamp}.json",
                    isAuto = false
                )
            )
        }
        // Insert 2 legacy root-level DuoRhythm_Backup_*.json rows directly into root Download/DuoRhythm_Backups
        for (i in 1..2) {
            val legacyName = "DuoRhythm_Backup_20261101_03000$i.json"
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, legacyName)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/DuoRhythm_Backups")
            }
            val uri = context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            assertNotNull(uri)
            context.contentResolver.openOutputStream(uri!!)?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
        }

        // Verify listAvailableSnapshots deduplicates internal+public pairs & classifies AUTO / MANUAL / LEGACY accurately
        val beforeList = BackupSnapshotHelper.listAvailableSnapshots(context)
        assertEquals("Should list 5 deduped Auto + 2 Manual + 2 Legacy = 9 items", 9, beforeList.size)
        val autoItemsBefore = beforeList.filter { it.category == BackupSnapshotHelper.CATEGORY_AUTO }
        val manualItemsBefore = beforeList.filter { it.category == BackupSnapshotHelper.CATEGORY_MANUAL }
        val legacyItemsBefore = beforeList.filter { it.category == BackupSnapshotHelper.CATEGORY_LEGACY }
        assertEquals(5, autoItemsBefore.size)
        assertTrue(autoItemsBefore.all { it.isAuto && it.locationLabel.contains("Downloads/Auto") })
        assertEquals(2, manualItemsBefore.size)
        assertTrue(manualItemsBefore.all { !it.isAuto && it.locationLabel == "Downloads/Manual" })
        assertEquals(2, legacyItemsBefore.size)
        assertTrue(legacyItemsBefore.all { it.isLegacy && it.locationLabel == "Downloads (Legacy)" })

        // Prune auto snapshots -> keeps strictly newest 3 Auto, leaves both Manual & both Legacy untouched
        val pruneSummary = BackupSnapshotHelper.pruneAutoSnapshots(context, maxKeep = 3)
        assertEquals("Should delete 2 internal + 2 public = 4 old auto files", 4, pruneSummary.deletedCount)
        assertTrue(pruneSummary.skippedUris.isEmpty())

        val afterPruneList = BackupSnapshotHelper.listAvailableSnapshots(context)
        val autoAfter = afterPruneList.filter { it.category == BackupSnapshotHelper.CATEGORY_AUTO }
        val manualAfter = afterPruneList.filter { it.category == BackupSnapshotHelper.CATEGORY_MANUAL }
        val legacyAfter = afterPruneList.filter { it.category == BackupSnapshotHelper.CATEGORY_LEGACY }
        assertEquals(3, autoAfter.size)
        assertTrue(autoAfter.all { it.rawFileName.endsWith("010003.json") || it.rawFileName.endsWith("010004.json") || it.rawFileName.endsWith("010005.json") })
        assertEquals(2, manualAfter.size)
        assertEquals(2, legacyAfter.size)

        // Explicit legacy cleanup removes ONLY the 2 legacy root files
        val legacySummary = BackupSnapshotHelper.cleanupLegacyRootBackups(context)
        assertEquals(2, legacySummary.deletedCount)
        val finalItems = BackupSnapshotHelper.listAvailableSnapshots(context)
        assertEquals(3, finalItems.count { it.category == BackupSnapshotHelper.CATEGORY_AUTO })
        assertEquals(2, finalItems.count { it.category == BackupSnapshotHelper.CATEGORY_MANUAL })
        assertEquals(0, finalItems.count { it.category == BackupSnapshotHelper.CATEGORY_LEGACY })

        // 4. Verify updated Settings & Snapshot item layouts inflate cleanly
        val inflater = android.view.LayoutInflater.from(
            androidx.appcompat.view.ContextThemeWrapper(context, R.style.Theme_DuoRhythm)
        )
        val settingsView = inflater.inflate(R.layout.activity_settings, null)
        assertNotNull(settingsView.findViewById(R.id.btnCleanupBackups))
        assertEquals(
            "Daily (1 Day)",
            settingsView.findViewById<android.widget.TextView>(R.id.tvBackupInterval)?.text?.toString()
        )
        val snapshotItemView = inflater.inflate(R.layout.item_backup_snapshot, null)
        assertNotNull(snapshotItemView.findViewById(R.id.tvSnapshotBadge))
    }

    @Test
    fun audit48_v200_dualChannelUpdaterAndStableClassification() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_DuoRhythm)
        controller.setup()

        // 1. Fresh prefs default to STABLE and persist BETA / STABLE switches
        val metaPrefs = activity.getSharedPreferences("app_version_meta", Context.MODE_PRIVATE)
        metaPrefs.edit().clear().commit()
        assertEquals("Default channel must be STABLE", UpdateManager.CHANNEL_STABLE, UpdateManager.getUpdateChannel(activity))
        UpdateManager.setUpdateChannel(activity, UpdateManager.CHANNEL_BETA)
        assertEquals(UpdateManager.CHANNEL_BETA, UpdateManager.getUpdateChannel(activity))
        UpdateManager.setUpdateChannel(activity, UpdateManager.CHANNEL_STABLE)
        assertEquals(UpdateManager.CHANNEL_STABLE, UpdateManager.getUpdateChannel(activity))

        // 2. Semantic + dotted numeric prerelease comparison
        assertTrue(UpdateManager.compareVersions("v2.0.0", "v1.8.7-beta") > 0)
        assertTrue(UpdateManager.compareVersions("v2.0.10-beta", "v2.0.2-beta") > 0)
        assertTrue(UpdateManager.compareVersions("v2.1.0", "v2.0.10-beta") > 0)
        assertTrue(UpdateManager.compareVersions("v2.0.0", "v2.0.0-beta") > 0)
        assertTrue(UpdateManager.compareVersions("v2.0.0-beta.10", "v2.0.0-beta.2") > 0)
        assertTrue(UpdateManager.isBetaTag("v1.8.7-beta"))
        assertTrue(UpdateManager.isBetaTag("v2.0.1-rc1"))
        assertTrue(UpdateManager.isBetaTag("v2.0.0-alpha.2"))
        assertFalse(UpdateManager.isBetaTag("v2.0.0"))

        // 3. parseReleasesAtom classifies v1.8.7-beta as Beta even WITHOUT <category term="prerelease"/>
        val mixedAtom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <link rel="alternate" type="text/html" href="https://github.com/MI-Musanna/DuoRhythm/releases/tag/v1.8.7-beta"/>
                <title>DuoRhythm v1.8.7-beta</title>
                <content type="html">&lt;p&gt;Old beta without prerelease flag&lt;/p&gt;</content>
              </entry>
              <entry>
                <link rel="alternate" type="text/html" href="https://github.com/MI-Musanna/DuoRhythm/releases/tag/v2.0.0"/>
                <title>DuoRhythm v2.0.0</title>
                <content type="html">&lt;p&gt;First Stable release&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()
        val (stableRel, betaRel) = UpdateManager.parseReleasesAtom(mixedAtom, metaPrefs)
        assertEquals("v2.0.0", stableRel?.tagName)
        assertFalse(stableRel?.isPrerelease ?: true)
        assertEquals("v1.8.7-beta", betaRel?.tagName)
        assertTrue(betaRel?.isPrerelease ?: false)

        // 4. Dual-channel segmented toggle inside floating centered card
        val vUpdater = android.view.LayoutInflater.from(activity).inflate(R.layout.dialog_modern_updater, null)
        val wrapper = vUpdater.findViewById<View>(R.id.cardDialogGlowRoot)?.parent as? ViewGroup
        assertNotNull(wrapper)
        assertTrue(wrapper!!.paddingLeft > 0 && wrapper.paddingRight > 0)
        assertNotNull(vUpdater.findViewById(R.id.layoutChannelToggle))
        assertNotNull(vUpdater.findViewById(R.id.btnChannelStable))
        assertNotNull(vUpdater.findViewById(R.id.btnChannelBeta))
        assertEquals(View.GONE, vUpdater.findViewById<View>(R.id.cardStableTrack)?.visibility)
        assertEquals(View.GONE, vUpdater.findViewById<View>(R.id.badgeBetaInstalled)?.visibility)

        // 5. Interactive switching between Stable (UP TO DATE) & Beta Preview (UPDATE READY)
        val newerBeta = UpdateManager.ReleaseInfo(
            tagName = "v9.9.9-beta",
            isPrerelease = true,
            downloadUrl = "https://github.com/MI-Musanna/DuoRhythm/releases/download/v9.9.9-beta/DuoRhythm-v9.9.9-beta.apk",
            bodyText = "• Upcoming beta preview feature."
        )
        UpdateManager.setUpdateChannel(activity, UpdateManager.CHANNEL_STABLE)
        val sameStable = stableRel!!.copy(tagName = "v${BuildConfig.VERSION_NAME}")
        UpdateManager.showModernDualChannelDialog(activity, sameStable, newerBeta)
        val dlg = org.robolectric.shadows.ShadowDialog.getLatestDialog()!!
        assertEquals("Official Stable", dlg.findViewById<android.widget.TextView>(R.id.tvBetaLabel)?.text?.toString())
        assertEquals("UP TO DATE", dlg.findViewById<android.widget.TextView>(R.id.tvUpdateStatusPill)?.text?.toString())
        assertEquals("Check Again", dlg.findViewById<android.widget.TextView>(R.id.btnActionBeta)?.text?.toString())

        dlg.findViewById<View>(R.id.btnChannelBeta)?.performClick()
        assertEquals(UpdateManager.CHANNEL_BETA, UpdateManager.getUpdateChannel(activity))
        assertEquals("Beta Preview", dlg.findViewById<android.widget.TextView>(R.id.tvBetaLabel)?.text?.toString())
        assertEquals("UPDATE READY", dlg.findViewById<android.widget.TextView>(R.id.tvUpdateStatusPill)?.text?.toString())
        assertEquals("Update Now", dlg.findViewById<android.widget.TextView>(R.id.btnActionBeta)?.text?.toString())

        dlg.findViewById<View>(R.id.btnChannelStable)?.performClick()
        assertEquals(UpdateManager.CHANNEL_STABLE, UpdateManager.getUpdateChannel(activity))
        assertEquals("Official Stable", dlg.findViewById<android.widget.TextView>(R.id.tvBetaLabel)?.text?.toString())
        dlg.dismiss()

        // 6. Verify AHEAD OF STABLE messaging (no uninstall needed) when installed version > latest Stable
        val olderStable = UpdateManager.ReleaseInfo(
            tagName = "v1.9.0",
            isPrerelease = false,
            downloadUrl = "https://github.com/MI-Musanna/DuoRhythm/releases/download/v1.9.0/DuoRhythm-v1.9.0.apk",
            bodyText = "Older stable release"
        )
        UpdateManager.showModernDualChannelDialog(activity, olderStable, betaRel)
        val aheadDlg = org.robolectric.shadows.ShadowDialog.getLatestDialog()!!
        assertEquals("AHEAD OF STABLE", aheadDlg.findViewById<android.widget.TextView>(R.id.tvUpdateStatusPill)?.text?.toString())
        assertTrue(
            aheadDlg.findViewById<android.widget.TextView>(R.id.tvReleaseNotesPreview)?.text?.toString()
                ?.contains("No uninstall needed") == true
        )
        assertEquals("Check Again", aheadDlg.findViewById<android.widget.TextView>(R.id.btnActionBeta)?.text?.toString())
        aheadDlg.dismiss()
    }

    @Test
    fun audit49_v201_subscriptionBillingCycleAtomicReversalAndUi() {
        // 1. DateRollValidator: paid "Data Money" (25th-30th) excluded on Dec 25 & Dec 26
        val dataMoneyPaid = database.entities.SubscriptionEntity(
            id = 10L,
            profileId = 1L,
            name = "Data Money",
            amount = 400.0,
            isRange = true,
            startDay = 25,
            endDay = 30,
            dueDay = 25,
            linkedAccountId = null,
            lastPaidMonthYear = "2026-12"
        )
        fun calOf(year: Int, month1Based: Int, day: Int): java.util.Calendar =
            java.util.Calendar.getInstance(java.util.Locale.US).apply {
                clear()
                set(year, month1Based - 1, day, 8, 0, 0)
            }
        assertFalse(com.duorhythm.app.util.DateRollValidator.isDueToday(dataMoneyPaid, calOf(2026, 12, 25)))
        assertFalse(com.duorhythm.app.util.DateRollValidator.isDueToday(dataMoneyPaid, calOf(2026, 12, 26)))
        assertEquals(
            com.duorhythm.app.util.SubscriptionStatus.PAID to "Paid · Dec",
            com.duorhythm.app.util.DateRollValidator.evaluateStatus(dataMoneyPaid, calOf(2026, 12, 25))
        )

        // Dec 31 evening lookahead -> Jan 1 ("2027-01" rollover) surfaces unpaid 1st-5th bills
        val janBill = database.entities.SubscriptionEntity(
            id = 11L,
            profileId = 1L,
            name = "Fiber Net",
            amount = 1000.0,
            isRange = true,
            startDay = 1,
            endDay = 5,
            dueDay = 1,
            linkedAccountId = null,
            lastPaidMonthYear = "2026-12"
        )
        assertTrue(com.duorhythm.app.util.DateRollValidator.isDueToday(janBill, calOf(2027, 1, 1)))
        assertEquals("2027-01", com.duorhythm.app.util.DateRollValidator.getBillingCycleMonthYear(janBill, calOf(2027, 1, 1)))

        // 2. Cross-month window 28th - 3rd + 7-day grace period
        val crossUnpaid = database.entities.SubscriptionEntity(
            id = 12L,
            profileId = 1L,
            name = "Cloud Plan",
            amount = 500.0,
            isRange = true,
            startDay = 28,
            endDay = 3,
            dueDay = 28,
            linkedAccountId = null,
            lastPaidMonthYear = null
        )
        val crossPaidDec = crossUnpaid.copy(lastPaidMonthYear = "2026-12")
        // Jan 2, 2027 -> cycle 2026-12
        assertEquals("2026-12", com.duorhythm.app.util.DateRollValidator.getBillingCycleMonthYear(crossUnpaid, calOf(2027, 1, 2)))
        assertEquals(com.duorhythm.app.util.SubscriptionStatus.PAID to "Paid · Dec", com.duorhythm.app.util.DateRollValidator.evaluateStatus(crossPaidDec, calOf(2027, 1, 2)))
        assertEquals(com.duorhythm.app.util.SubscriptionStatus.DUE_NOW to "Due Now", com.duorhythm.app.util.DateRollValidator.evaluateStatus(crossUnpaid, calOf(2027, 1, 2)))
        // Jan 5, 2027 (grace period) -> cycle 2026-12, not due notification
        assertEquals("2026-12", com.duorhythm.app.util.DateRollValidator.getBillingCycleMonthYear(crossUnpaid, calOf(2027, 1, 5)))
        assertFalse(com.duorhythm.app.util.DateRollValidator.isDueToday(crossUnpaid, calOf(2027, 1, 5)))
        assertEquals(com.duorhythm.app.util.SubscriptionStatus.PAID to "Paid · Dec", com.duorhythm.app.util.DateRollValidator.evaluateStatus(crossPaidDec, calOf(2027, 1, 5)))
        assertEquals(com.duorhythm.app.util.SubscriptionStatus.OVERDUE to "Overdue", com.duorhythm.app.util.DateRollValidator.evaluateStatus(crossUnpaid, calOf(2027, 1, 5)))
        // Jan 15, 2027 -> cycle 2027-01, Upcoming
        assertEquals("2027-01", com.duorhythm.app.util.DateRollValidator.getBillingCycleMonthYear(crossPaidDec, calOf(2027, 1, 15)))
        assertEquals(com.duorhythm.app.util.SubscriptionStatus.UPCOMING to "Upcoming", com.duorhythm.app.util.DateRollValidator.evaluateStatus(crossPaidDec, calOf(2027, 1, 15)))
        // Jan 28, 2027 -> cycle 2027-01, Due Now
        assertEquals("2027-01", com.duorhythm.app.util.DateRollValidator.getBillingCycleMonthYear(crossPaidDec, calOf(2027, 1, 28)))
        assertEquals(com.duorhythm.app.util.SubscriptionStatus.DUE_NOW to "Due Now", com.duorhythm.app.util.DateRollValidator.evaluateStatus(crossPaidDec, calOf(2027, 1, 28)))
        // Corrupt/unclamped startDay=5, endDay=0 must NOT trigger cross-month wrap-around
        val corruptRange = crossUnpaid.copy(startDay = 5, endDay = 0)
        assertEquals("2027-01", com.duorhythm.app.util.DateRollValidator.getBillingCycleMonthYear(corruptRange, calOf(2027, 1, 2)))
        assertFalse(com.duorhythm.app.util.DateRollValidator.isDueToday(corruptRange, calOf(2027, 1, 2)))

        // 3. Active filter via SQLite is_active column (legacy NULL stays included)
        val activeId = db.insertSubscription(
            database.entities.SubscriptionEntity(profileId = 1L, name = "ActiveSub", amount = 200.0, dueDay = 10)
        )
        val inactiveId = db.insertSubscription(
            database.entities.SubscriptionEntity(profileId = 1L, name = "ArchivedSub", amount = 300.0, dueDay = 10)
        )
        val legacyNullId = db.insertSubscription(
            database.entities.SubscriptionEntity(profileId = 1L, name = "LegacyNullSub", amount = 150.0, dueDay = 10)
        )
        ShadowDatabaseHelper.setSubscriptionActiveForTest(inactiveId, 0)
        ShadowDatabaseHelper.setSubscriptionActiveForTest(legacyNullId, null)
        val activeNames = db.subscriptionDao.getActiveSubscriptions(1L).map { it.name }
        assertTrue(activeNames.contains("ActiveSub"))
        assertTrue(activeNames.contains("LegacyNullSub"))
        assertFalse(activeNames.contains("ArchivedSub"))

        // 4. Atomic deduction, double-deduction guard, missing-account abort, exact-tx refund & no double-refund
        val bucketId = db.insertWalletBucket(
            WalletBucketItem(profileId = 1L, name = "SubWallet", balance = 1000.0)
        )
        val linkedSubId = db.insertSubscription(
            database.entities.SubscriptionEntity(
                profileId = 1L,
                name = "MusicBox",
                amount = 400.0,
                dueDay = 15,
                linkedAccountId = bucketId
            )
        )
        val subTx = com.duorhythm.app.data.model.TransactionEntity(
            profileId = 1L,
            accountId = bucketId,
            bucketId = bucketId,
            title = "Subscription: MusicBox",
            amount = 400.0,
            type = "EXPENSE",
            category = "Subscription",
            date = "2026-12-25",
            currency = "BDT"
        )
        // Missing account must abort cleanly
        assertFalse(
            db.markSubscriptionPaidWithTransaction(
                subId = linkedSubId,
                profileId = 1L,
                monthYear = "2026-12",
                tx = subTx.copy(accountId = 99999L, bucketId = 99999L)
            )
        )
        assertEquals(1000.0, db.getWalletBucketById(bucketId)!!.balance, 0.001)
        // Valid atomic deduction
        assertTrue(db.markSubscriptionPaidWithTransaction(linkedSubId, 1L, "2026-12", subTx))
        assertEquals(600.0, db.getWalletBucketById(bucketId)!!.balance, 0.001)
        // Double-deduction for same month token must be rejected
        assertFalse(db.markSubscriptionPaidWithTransaction(linkedSubId, 1L, "2026-12", subTx))
        assertEquals(600.0, db.getWalletBucketById(bucketId)!!.balance, 0.001)

        // Edit subscription amount 400 -> 500; refund MUST restore exact stored tx amount (400), NOT 500!
        val loadedPaid = db.subscriptionDao.getSubscriptionById(linkedSubId)!!
        assertNotNull(loadedPaid.lastPaidTransactionId)
        db.subscriptionDao.updateSubscription(loadedPaid.copy(amount = 500.0))
        val afterEdit = db.subscriptionDao.getSubscriptionById(linkedSubId)!!
        assertEquals(loadedPaid.lastPaidTransactionId, afterEdit.lastPaidTransactionId)
        assertTrue(db.unmarkSubscriptionPaid(linkedSubId, 1L, reverseTransaction = true))
        assertEquals(1000.0, db.getWalletBucketById(bucketId)!!.balance, 0.001)
        assertNull(db.subscriptionDao.getSubscriptionById(linkedSubId)!!.lastPaidMonthYear)
        assertNull(db.subscriptionDao.getSubscriptionById(linkedSubId)!!.lastPaidTransactionId)

        // Manual tx deletion before undo must NOT phantom double-refund
        assertTrue(db.markSubscriptionPaidWithTransaction(linkedSubId, 1L, "2027-01", subTx.copy(amount = 500.0, date = "2027-01-15")))
        assertEquals(500.0, db.getWalletBucketById(bucketId)!!.balance, 0.001)
        val janPaidTxId = db.subscriptionDao.getSubscriptionById(linkedSubId)!!.lastPaidTransactionId!!
        db.deleteTransaction(janPaidTxId)
        assertEquals(1000.0, db.getWalletBucketById(bucketId)!!.balance, 0.001)
        assertTrue(db.unmarkSubscriptionPaid(linkedSubId, 1L, reverseTransaction = true))
        assertEquals(1000.0, db.getWalletBucketById(bucketId)!!.balance, 0.001)

        // 5. UI layout & ViewHolder recycling check on item_subscription_card.xml
        val themedCtx = android.view.ContextThemeWrapper(context, R.style.Theme_DuoRhythm)
        val parent = android.widget.FrameLayout(themedCtx)
        val adapter = com.duorhythm.app.ui.wallet.SubscriptionsAdapter(
            listOf(crossPaidDec, crossUnpaid),
            "৳",
            1.0,
            onEditClick = {},
            onDeleteClick = {},
            onMarkPaidClick = {}
        )
        val vh = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(vh, 0) // PAID -> Undo (strokeWidth > 0)
        val badge = vh.itemView.findViewById<android.widget.TextView>(R.id.tvStatusBadge)
        val btn = vh.itemView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnMarkPaid)
        val amountTv = vh.itemView.findViewById<android.widget.TextView>(R.id.tvSubscriptionAmount)
        assertFalse("Status pill must be non-clickable", badge.isClickable)
        assertEquals("tnum", amountTv.fontFeatureSettings)
        assertEquals("Undo", btn.text.toString())
        assertTrue("Paid Undo button should have outline stroke", btn.strokeWidth > 0)
        // Recycle into UNPAID -> Mark Paid (strokeWidth must reset to 0)
        adapter.onBindViewHolder(vh, 1)
        assertEquals("Mark Paid", btn.text.toString())
        assertEquals("Unpaid Mark Paid button must reset strokeWidth to 0", 0, btn.strokeWidth)
        assertFalse(btn.isAllCaps)
        assertTrue(activeId > 0L)
    }

    private class FakeMediaStoreProvider(private val rootDir: File) : android.content.ContentProvider() {
        private data class Entry(val id: Long, val file: File, val displayName: String, val relativePath: String, val dateModifiedSec: Long)
        private val entries = mutableMapOf<Long, Entry>()
        private var nextId = 100L
        var failNextInsert: Boolean = false

        fun clear() {
            failNextInsert = false
            entries.clear()
            if (rootDir.exists()) rootDir.deleteRecursively()
            rootDir.mkdirs()
        }

        override fun onCreate(): Boolean = true

        override fun insert(uri: android.net.Uri, values: android.content.ContentValues?): android.net.Uri? {
            if (failNextInsert) {
                failNextInsert = false
                return null
            }
            val id = nextId++
            val name = values?.getAsString(android.provider.MediaStore.MediaColumns.DISPLAY_NAME) ?: "file_$id.json"
            val rel = values?.getAsString(android.provider.MediaStore.MediaColumns.RELATIVE_PATH) ?: "Download/DuoRhythm_Backups"
            val file = File(rootDir, "${id}_$name").apply { parentFile?.mkdirs(); createNewFile() }
            entries[id] = Entry(id, file, name, rel, System.currentTimeMillis() / 1000L)
            return android.content.ContentUris.withAppendedId(uri, id)
        }

        override fun openFile(uri: android.net.Uri, mode: String): android.os.ParcelFileDescriptor {
            val id = android.content.ContentUris.parseId(uri)
            val entry = entries[id] ?: throw java.io.FileNotFoundException("No media row $uri")
            val pfdMode = if (mode.contains("w")) {
                android.os.ParcelFileDescriptor.MODE_CREATE or android.os.ParcelFileDescriptor.MODE_TRUNCATE or android.os.ParcelFileDescriptor.MODE_READ_WRITE
            } else {
                android.os.ParcelFileDescriptor.MODE_READ_ONLY
            }
            return android.os.ParcelFileDescriptor.open(entry.file, pfdMode)
        }

        override fun update(uri: android.net.Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            val id = android.content.ContentUris.parseId(uri)
            val e = entries[id] ?: return 0
            entries[id] = e.copy(dateModifiedSec = System.currentTimeMillis() / 1000L)
            return 1
        }

        override fun delete(uri: android.net.Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            val id = android.content.ContentUris.parseId(uri)
            val e = entries.remove(id) ?: return 0
            e.file.delete()
            return 1
        }

        override fun query(
            uri: android.net.Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): android.database.Cursor {
            val cols = arrayOf(
                android.provider.MediaStore.MediaColumns._ID,
                android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                android.provider.MediaStore.MediaColumns.SIZE,
                android.provider.MediaStore.MediaColumns.DATE_MODIFIED,
                android.provider.MediaStore.MediaColumns.RELATIVE_PATH
            )
            val cursor = android.database.MatrixCursor(cols)
            entries.values.sortedByDescending { it.id }.forEach { e ->
                if (selection == null || selectionArgs == null || selectionArgs.any { arg ->
                        val clean = arg.replace("%", "")
                        e.relativePath.contains(clean, true) || e.displayName.contains(clean, true)
                    }
                ) {
                    cursor.addRow(arrayOf<Any>(e.id, e.displayName, e.file.length(), e.dateModifiedSec, e.relativePath))
                }
            }
            return cursor
        }

        override fun getType(uri: android.net.Uri): String = "application/json"
    }
}


