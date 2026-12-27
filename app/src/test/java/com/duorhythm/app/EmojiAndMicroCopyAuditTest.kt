package com.duorhythm.app

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.duorhythm.app.data.local.pref.AppSettings
import com.duorhythm.app.ui.views.ConfettiOverlayView
import com.duorhythm.app.util.DateRollValidator
import com.duorhythm.app.util.MicroCopyPool
import com.duorhythm.app.util.SubscriptionStatus
import database.entities.SubscriptionEntity
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class EmojiAndMicroCopyAuditTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        ShadowDatabaseHelper.reset()
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(AppSettings.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        ConfettiOverlayView.resetDebounceTimerForTesting()
    }

    @Test
    fun copy01_playfulAndClassicDistinctAndHonorsPreference() {
        val categories = listOf(
            MicroCopyPool.Category.EMPTY_STATES,
            MicroCopyPool.Category.DUE_AND_REMINDERS,
            MicroCopyPool.Category.SUCCESS_AND_STREAK
        )
        for (cat in categories) {
            val slots = MicroCopyPool.Slot.values().filter { it.category == cat }
            assertTrue("Category $cat must have slots", slots.isNotEmpty())
            var anyDistinctInCategory = false
            for (slot in slots) {
                val playful = MicroCopyPool.get(MicroCopyPool.Tone.PLAYFUL, slot, seed = 7)
                val classic = MicroCopyPool.get(MicroCopyPool.Tone.CLASSIC, slot, seed = 7)
                assertTrue("PLAYFUL blank for $slot", playful.isNotBlank())
                assertTrue("CLASSIC blank for $slot", classic.isNotBlank())
                if (playful != classic) anyDistinctInCategory = true
            }
            assertTrue("Category $cat must differentiate PLAYFUL vs CLASSIC", anyDistinctInCategory)
        }

        // Default is PLAYFUL
        assertTrue(AppSettings.isPlayfulCopyEnabled(context))
        assertEquals(MicroCopyPool.Tone.PLAYFUL, MicroCopyPool.getTone(context))
        val defaultGoals = MicroCopyPool.get(context, MicroCopyPool.Slot.EMPTY_GOALS_TITLE, seed = 0)
        assertEquals(
            MicroCopyPool.get(MicroCopyPool.Tone.PLAYFUL, MicroCopyPool.Slot.EMPTY_GOALS_TITLE, seed = 0),
            defaultGoals
        )

        // Flip preference to CLASSIC
        AppSettings.setPlayfulCopyEnabled(context, false)
        assertFalse(AppSettings.isPlayfulCopyEnabled(context))
        assertEquals(MicroCopyPool.Tone.CLASSIC, MicroCopyPool.getTone(context))
        val classicGoals = MicroCopyPool.get(context, MicroCopyPool.Slot.EMPTY_GOALS_TITLE, seed = 0)
        assertEquals(
            MicroCopyPool.get(MicroCopyPool.Tone.CLASSIC, MicroCopyPool.Slot.EMPTY_GOALS_TITLE, seed = 0),
            classicGoals
        )
        assertNotEquals(defaultGoals, classicGoals)
    }

    @Test
    fun copy02_seededLookupIsDeterministic() {
        for (slot in MicroCopyPool.Slot.values()) {
            val first = MicroCopyPool.get(MicroCopyPool.Tone.PLAYFUL, slot, seed = 42)
            repeat(5) {
                assertEquals(
                    "Seeded lookup must be deterministic for $slot",
                    first,
                    MicroCopyPool.get(MicroCopyPool.Tone.PLAYFUL, slot, seed = 42)
                )
            }
            val firstNegative = MicroCopyPool.get(MicroCopyPool.Tone.PLAYFUL, slot, seed = -42)
            assertTrue(firstNegative.isNotBlank())
        }
    }

    @Test
    fun copy03_lengthCapsEnforcedAcrossEveryPoolEntry() {
        for (slot in MicroCopyPool.Slot.values()) {
            assertTrue("Slot $slot playful pool empty", slot.playful.isNotEmpty())
            assertTrue("Slot $slot classic pool empty", slot.classic.isNotEmpty())
            val allEntries = slot.playful + slot.classic
            for (entry in allEntries) {
                assertTrue("Entry blank in $slot", entry.isNotBlank())
                assertTrue(
                    "Entry '$entry' in $slot exceeds cap ${slot.maxLength} (len=${entry.length})",
                    entry.length <= slot.maxLength
                )
            }
        }

        // Strict category ceilings spot-check
        assertTrue(MicroCopyPool.Slot.WIDGET_ACADEMIC_CLEAR.maxLength <= 24)
        assertTrue(MicroCopyPool.Slot.WIDGET_SCHEDULE_CLEAR.maxLength <= 24)
        assertTrue(MicroCopyPool.Slot.EMPTY_WIDGET_ACADEMIC_TEXT.maxLength <= 24)
        assertTrue(MicroCopyPool.Slot.CHIP_TODAY.maxLength <= 16)
        assertTrue(MicroCopyPool.Slot.CHIP_TOMORROW.maxLength <= 16)
        assertTrue(MicroCopyPool.Slot.CHIP_OVERDUE.maxLength <= 16)
        assertTrue(MicroCopyPool.Slot.CHIP_DUE_SOON.maxLength <= 16)
        assertTrue(MicroCopyPool.Slot.EMPTY_GOALS_TITLE.maxLength <= 32)
        assertTrue(MicroCopyPool.Slot.EMPTY_TASKS_TITLE.maxLength <= 32)
        assertTrue(MicroCopyPool.Slot.BRIEFING_CLEAR.maxLength <= 55)
        assertTrue(MicroCopyPool.Slot.BACKUP_SAVED.maxLength <= 55)
        assertTrue(MicroCopyPool.Slot.POMODORO_DONE.maxLength <= 55)

        // Greeting truncation cap respects <= 32 chars with very long profile name
        val longNameGreeting = MicroCopyPool.formatGreeting(
            context,
            MicroCopyPool.Slot.GREETING_MORNING,
            "Alexandria Bartholomew-Wellington",
            seed = 0
        )
        assertTrue("Greeting exceeded 32 chars: '$longNameGreeting'", longNameGreeting.length <= 32)
        val blankNameGreeting = MicroCopyPool.formatGreeting(
            context,
            MicroCopyPool.Slot.GREETING_MORNING,
            "   ",
            seed = 0
        )
        assertTrue(blankNameGreeting.startsWith("Welcome"))
        assertTrue(blankNameGreeting.length <= 32)
    }

    @Test
    fun effects01_effectTypeClassificationContract() {
        assertTrue(ConfettiOverlayView.EffectType.MONEY_IN.isCelebratory)
        assertFalse(ConfettiOverlayView.EffectType.MONEY_IN.isMuted)

        assertTrue(ConfettiOverlayView.EffectType.ITEM_COMPLETED.isCelebratory)
        assertFalse(ConfettiOverlayView.EffectType.ITEM_COMPLETED.isMuted)

        assertFalse(ConfettiOverlayView.EffectType.MONEY_OUT.isCelebratory)
        assertFalse(ConfettiOverlayView.EffectType.TRANSFER.isCelebratory)
        assertFalse(ConfettiOverlayView.EffectType.ITEM_CREATED.isCelebratory)

        assertFalse(ConfettiOverlayView.EffectType.ITEM_REMOVED.isCelebratory)
        assertTrue(ConfettiOverlayView.EffectType.ITEM_REMOVED.isMuted)

        assertFalse(ConfettiOverlayView.EffectType.WARNING.isCelebratory)
        assertTrue(ConfettiOverlayView.EffectType.WARNING.isMuted)
    }

    @Test
    fun effects02_guardsRespectPrefAndReducedMotion() {
        assertTrue(ConfettiOverlayView.shouldEmit(context))

        // Disabled via preference
        AppSettings.setVisualEffectsEnabled(context, false)
        assertFalse(ConfettiOverlayView.shouldEmit(context))
        assertFalse(ConfettiOverlayView.emit(context, ConfettiOverlayView.EffectType.MONEY_IN))

        // Re-enabled pref, but OS reduced motion (animator scale = 0f)
        AppSettings.setVisualEffectsEnabled(context, true)
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f
        )
        assertFalse(ConfettiOverlayView.shouldEmit(context))
        assertFalse(ConfettiOverlayView.emit(context, ConfettiOverlayView.EffectType.ITEM_COMPLETED))

        // Restored both
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        assertTrue(ConfettiOverlayView.shouldEmit(context))
    }

    @Test
    fun copy04_dateRollValidatorStatusLabelsUnchanged() {
        val sub = SubscriptionEntity(id = 1L, name = "Internet", amount = 500.0, isRange = false, dueDay = 15)
        val calUpcoming = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 10) }
        val calDue = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 15) }
        val calOverdue = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 20) }
        val paidSub = sub.copy(lastPaidMonthYear = "2026-12")

        assertEquals(SubscriptionStatus.UPCOMING to "Upcoming", DateRollValidator.evaluateStatus(sub, calUpcoming))
        assertEquals(SubscriptionStatus.DUE_NOW to "Due Now", DateRollValidator.evaluateStatus(sub, calDue))
        assertEquals(SubscriptionStatus.OVERDUE to "Overdue", DateRollValidator.evaluateStatus(sub, calOverdue))
        assertEquals(SubscriptionStatus.PAID to "Paid · Dec", DateRollValidator.evaluateStatus(paidSub, calDue))
    }
}
