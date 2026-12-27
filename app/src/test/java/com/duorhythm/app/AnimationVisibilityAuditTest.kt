package com.duorhythm.app

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.duorhythm.app.data.local.pref.AppSettings
import com.duorhythm.app.ui.views.ConfettiOverlayView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h800dp-xxhdpi", shadows = [ShadowDatabaseHelper::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class AnimationVisibilityAuditTest {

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
    fun anim01_everyEffectTypeRendersEmojisNeverDotsOnly() {
        for (type in ConfettiOverlayView.EffectType.values()) {
            assertTrue("EffectType $type must have emojiRatio >= 1", type.emojiRatio >= 1)
            assertTrue("EffectType $type must have non-empty defaultEmojis", type.defaultEmojis.isNotEmpty())
            assertTrue(
                "EffectType $type defaultEmojis must contain non-blank glyphs",
                type.defaultEmojis.all { it.isNotBlank() }
            )
        }
        assertTrue(ConfettiOverlayView.EffectType.ITEM_REMOVED.defaultEmojis.contains("🗑️"))
        assertTrue(ConfettiOverlayView.EffectType.WARNING.defaultEmojis.contains("⚠️"))
    }

    @Test
    fun anim02_readableDurationsAndVisibilityFloorsHold() {
        assertTrue(ConfettiOverlayView.EffectType.ITEM_REMOVED.durationMs >= 1150L)
        assertTrue(ConfettiOverlayView.EffectType.WARNING.durationMs >= 1200L)
        assertTrue(ConfettiOverlayView.EffectType.ITEM_CREATED.durationMs >= 1300L)
        assertTrue(ConfettiOverlayView.EffectType.TRANSFER.durationMs >= 1300L)
        assertTrue(ConfettiOverlayView.EffectType.MONEY_OUT.durationMs >= 1350L)
        assertTrue(ConfettiOverlayView.EffectType.MONEY_IN.durationMs >= 1800L)
        assertTrue(ConfettiOverlayView.EffectType.ITEM_COMPLETED.durationMs >= 1900L)

        assertTrue(ConfettiOverlayView.EffectType.ITEM_REMOVED.maxAlpha >= 220)
        assertTrue(ConfettiOverlayView.EffectType.ITEM_REMOVED.fadeStart >= 0.55f)
    }

    @Test
    fun anim03_deltaTimeNormalizationClampsAndMatchesFrameRates() {
        val scale60Hz = ConfettiOverlayView.computeDtScale(16_666_667L)
        val scale120Hz = ConfettiOverlayView.computeDtScale(8_333_333L)
        val scaleZero = ConfettiOverlayView.computeDtScale(0L)
        val scaleStall = ConfettiOverlayView.computeDtScale(500_000_000L)

        assertEquals(1.0f, scale60Hz, 0.02f)
        assertEquals(0.5f, scale120Hz, 0.02f)
        assertEquals(0.25f, scaleZero, 0.001f)
        assertEquals(3.0f, scaleStall, 0.001f)

        // Two 120Hz ticks travel roughly the same distance as one 60Hz tick
        val vx = 10f
        assertEquals(vx * scale60Hz, (vx * scale120Hz) * 2f, 0.05f)
    }

    @Test
    fun anim04_pendingEffectBusDeliversOnceAndExpiresAfter5Seconds() {
        val now = System.currentTimeMillis()
        ConfettiOverlayView.schedulePending(
            context,
            ConfettiOverlayView.EffectType.ITEM_REMOVED,
            "🗑️",
            nowMs = now
        )
        val consumed = ConfettiOverlayView.takePendingForTesting(context, nowMs = now + 500L)
        assertNotNull(consumed)
        assertEquals(ConfettiOverlayView.EffectType.ITEM_REMOVED, consumed!!.first)
        assertEquals("🗑️", consumed.second)

        // Must clear immediately so stale effects never replay
        assertNull(ConfettiOverlayView.takePendingForTesting(context, nowMs = now + 600L))

        // Expired entry (> 5000ms) is dropped and cleared
        ConfettiOverlayView.schedulePending(
            context,
            ConfettiOverlayView.EffectType.ITEM_CREATED,
            "👤",
            nowMs = now
        )
        assertNull(ConfettiOverlayView.takePendingForTesting(context, nowMs = now + 5001L))
        assertNull(ConfettiOverlayView.takePendingForTesting(context, nowMs = now + 5002L))
    }

    @Test
    fun anim05_nonCelebratoryClassificationsPreserved() {
        assertFalse(ConfettiOverlayView.EffectType.MONEY_OUT.isCelebratory)
        assertFalse(ConfettiOverlayView.EffectType.TRANSFER.isCelebratory)
        assertFalse(ConfettiOverlayView.EffectType.ITEM_REMOVED.isCelebratory)
        assertFalse(ConfettiOverlayView.EffectType.WARNING.isCelebratory)

        assertTrue(ConfettiOverlayView.EffectType.MONEY_IN.isCelebratory)
        assertTrue(ConfettiOverlayView.EffectType.ITEM_COMPLETED.isCelebratory)
    }
}
