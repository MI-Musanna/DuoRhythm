package com.duorhythm.app

import android.content.Context
import android.view.LayoutInflater
import androidx.test.core.app.ApplicationProvider
import com.duorhythm.app.automation.DayOverrideState
import com.duorhythm.app.automation.EffectiveScheduleResolver
import com.duorhythm.app.automation.SmartAutomationManager
import com.duorhythm.app.ui.views.SpeedDialFabView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h800dp-xxhdpi", shadows = [ShadowDatabaseHelper::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class PauseAndLayoutAuditTest {

    private lateinit var context: Context
    private val pid = 1L

    @Before
    fun setUp() {
        ShadowDatabaseHelper.reset()
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(SmartAutomationManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun pause01_blankCustomReasonRejectedWithoutOverwritingExistingBreak() {
        SmartAutomationManager.setMultiDayBreak(
            context = context,
            profileId = pid,
            enabled = true,
            startDate = "2026-12-26",
            endDate = "2026-12-30",
            reason = SmartAutomationManager.BREAK_REASON_VACATION
        )

        val rejected = SmartAutomationManager.setMultiDayBreak(
            context = context,
            profileId = pid,
            enabled = true,
            startDate = "2026-12-26",
            endDate = "2027-01-02",
            reason = SmartAutomationManager.BREAK_REASON_CUSTOM,
            customLabel = "    "
        )
        assertFalse("Blank custom label must be rejected", rejected)
        val cfg = SmartAutomationManager.getMultiDayBreakConfig(context, pid, todayStr = "2026-12-26")
        assertTrue(cfg.isActive)
        assertEquals(SmartAutomationManager.BREAK_REASON_VACATION, cfg.reason)
        assertEquals("2026-12-30", cfg.endDate)
        assertTrue(SmartAutomationManager.getSavedCustomBreakReasons(context, pid).isEmpty())
    }

    @Test
    fun pause02_customLabelTrimmedCappedPersistedAndResolvedThroughSSOT() {
        val ok = SmartAutomationManager.setMultiDayBreak(
            context = context,
            profileId = pid,
            enabled = true,
            startDate = "2026-12-26",
            endDate = "2026-12-31",
            reason = SmartAutomationManager.BREAK_REASON_CUSTOM,
            customLabel = "  Study Tour  "
        )
        assertTrue(ok)
        val prefs = context.getSharedPreferences(SmartAutomationManager.PREFS_NAME, Context.MODE_PRIVATE)
        assertEquals("Study Tour", prefs.getString("${SmartAutomationManager.KEY_BREAK_CUSTOM_LABEL_PREFIX}$pid", null))

        val resolved = EffectiveScheduleResolver.resolveDay(
            context = context,
            profileId = pid,
            dateStr = "2026-12-27",
            isoDayOfWeek = 7,
            todayStr = "2026-12-26",
            rawClassesOverride = emptyList()
        )
        assertEquals(DayOverrideState.MULTI_DAY_BREAK, resolved.overrideState)
        assertEquals("Study Tour", resolved.bannerTitle)
        assertTrue(resolved.bannerSubtitle.contains("2026-12-31"))

        val summary = EffectiveScheduleResolver.getActiveBreakSummary(context, pid, "2026-12-27", "2026-12-26")
        assertTrue(summary.isInActiveMultiDayBreak)
        assertEquals("Study Tour", summary.bannerTitle)
        assertEquals("Study Tour", summary.customLabel)

        // Length > 32 chars is trimmed & capped cleanly at 32 chars
        val longLabel = "   " + "A".repeat(45) + "   "
        assertTrue(
            SmartAutomationManager.setMultiDayBreak(
                context = context,
                profileId = pid,
                enabled = true,
                startDate = "2026-12-26",
                endDate = "2026-12-31",
                reason = SmartAutomationManager.BREAK_REASON_CUSTOM,
                customLabel = longLabel
            )
        )
        val savedLong = SmartAutomationManager.getMultiDayBreakConfig(context, pid, "2026-12-26").customLabel
        assertEquals(32, savedLong?.length)
    }

    @Test
    fun pause03_savedCustomChipsCapAtFiveUniqueCaseInsensitiveAndDeleteCleanly() {
        val inputs = listOf("Study Tour", "Sick Day", "study tour", "Eid Break", "Hackathon", "Family Trip", "Sports Week")
        for (lbl in inputs) {
            assertTrue(
                SmartAutomationManager.setMultiDayBreak(
                    context = context,
                    profileId = pid,
                    enabled = true,
                    startDate = "2026-12-26",
                    endDate = "2026-12-28",
                    reason = SmartAutomationManager.BREAK_REASON_CUSTOM,
                    customLabel = lbl
                )
            )
        }
        val saved = SmartAutomationManager.getSavedCustomBreakReasons(context, pid)
        assertEquals("Saved custom chips must cap at 5", 5, saved.size)
        assertEquals("Sports Week", saved[0])
        assertTrue(saved.none { it.equals("Study Tour", ignoreCase = true) && it != "study tour" } || saved.count { it.equals("study tour", ignoreCase = true) } <= 1)

        // Delete one preset without affecting others
        SmartAutomationManager.deleteSavedCustomBreakReason(context, pid, "Eid Break")
        val afterDelete = SmartAutomationManager.getSavedCustomBreakReasons(context, pid)
        assertEquals(4, afterDelete.size)
        assertFalse(afterDelete.any { it.equals("Eid Break", ignoreCase = true) })
        assertTrue(afterDelete.contains("Sports Week"))
    }

    @Test
    fun pause04_compactPillFormatterShortensLongLabels() {
        assertEquals(
            "Study Tour • Edit",
            SmartAutomationManager.formatCompactBreakPillLabel(SmartAutomationManager.BREAK_REASON_CUSTOM, "Study Tour")
        )
        assertEquals(
            "Paused • Edit",
            SmartAutomationManager.formatCompactBreakPillLabel(SmartAutomationManager.BREAK_REASON_CUSTOM, "Semester Break & Family Trip")
        )
        assertEquals(
            "Vacation • Edit",
            SmartAutomationManager.formatCompactBreakPillLabel(SmartAutomationManager.BREAK_REASON_VACATION, null)
        )
        assertEquals(
            "Leave • Edit",
            SmartAutomationManager.formatCompactBreakPillLabel(SmartAutomationManager.BREAK_REASON_PERSONAL_LEAVE, null)
        )
        assertEquals(
            "Exam Prep • Edit",
            SmartAutomationManager.formatCompactBreakPillLabel(SmartAutomationManager.BREAK_REASON_EXAM_PREP, null)
        )
    }

    @Test
    fun pause05_switchingBackToDefaultReasonClearsCustomLabel() {
        assertTrue(
            SmartAutomationManager.setMultiDayBreak(
                context = context,
                profileId = pid,
                enabled = true,
                startDate = "2026-12-26",
                endDate = "2026-12-29",
                reason = SmartAutomationManager.BREAK_REASON_CUSTOM,
                customLabel = "Study Tour"
            )
        )
        SmartAutomationManager.setMultiDayBreak(
            context = context,
            profileId = pid,
            enabled = true,
            startDate = "2026-12-26",
            endDate = "2026-12-29",
            reason = SmartAutomationManager.BREAK_REASON_VACATION
        )
        val cfg = SmartAutomationManager.getMultiDayBreakConfig(context, pid, "2026-12-26")
        assertEquals(SmartAutomationManager.BREAK_REASON_VACATION, cfg.reason)
        assertNull("Switching to default reason must clear customLabel", cfg.customLabel)
        val summary = EffectiveScheduleResolver.getActiveBreakSummary(context, pid, "2026-12-27", "2026-12-26")
        assertEquals("Vacation / Break", summary.bannerTitle)
    }

    @Test
    fun layout01_boundedBottomDockContainerAndSpeedDialOffset() {
        val themedCtx = android.view.ContextThemeWrapper(context, R.style.Theme_DuoRhythm)
        val mainView = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        assertTrue("activity_main must include opaque bottomNavContainer", mainView.findViewById<android.view.View>(R.id.bottomNavContainer) != null)
        assertTrue("activity_main must include bottomNav inside container", mainView.findViewById<android.view.View>(R.id.bottomNav) != null)

        val fab = SpeedDialFabView(themedCtx)
        assertEquals("SpeedDialFabView default bottom offset must sit cleanly above bounded pager", 16f, fab.getBaseBottomOffsetDp(), 0.01f)
    }
}
