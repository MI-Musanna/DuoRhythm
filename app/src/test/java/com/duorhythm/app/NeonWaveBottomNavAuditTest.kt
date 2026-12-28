package com.duorhythm.app

import android.content.Context
import android.graphics.Color
import android.graphics.RectF
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import androidx.test.core.app.ApplicationProvider
import com.duorhythm.app.ui.views.NeonWaveBottomNavView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class NeonWaveBottomNavAuditTest {

    private lateinit var context: Context
    private lateinit var themedCtx: Context

    @Before
    fun setUp() {
        ShadowDatabaseHelper.reset()
        context = ApplicationProvider.getApplicationContext()
        themedCtx = ContextThemeWrapper(context, R.style.Theme_DuoRhythm)
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }

    @Test
    fun wave01_inflatesAsNeonWaveWithAllRequiredIds() {
        assertEquals(
            "NeonWaveBottomNavView must reside in R8-kept ui.views package",
            "com.duorhythm.app.ui.views.NeonWaveBottomNavView",
            NeonWaveBottomNavView::class.java.name
        )

        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val container = root.findViewById<android.view.View>(R.id.bottomNavContainer)
        val nav = root.findViewById<android.view.View>(R.id.bottomNav)
        assertTrue("bottomNavContainer must exist", container != null)
        assertTrue("R.id.bottomNav must inflate as NeonWaveBottomNavView", nav is NeonWaveBottomNavView)

        val tabIds = listOf(
            R.id.nav_wallet,
            R.id.nav_tasks,
            R.id.nav_home,
            R.id.nav_schedule,
            R.id.nav_portal
        )
        for (id in tabIds) {
            assertTrue("Missing tab id $id", root.findViewById<android.view.View>(id) != null)
        }
        assertEquals(5, (nav as NeonWaveBottomNavView).childCount)
    }

    @Test
    fun wave02_buildWavePathBoundsRemainFiniteAndContained() {
        val bounds = RectF()
        val densities = listOf(2f, 3f)
        val capsuleWidthsDp = listOf(336f, 387f) // 360dp and 411dp minus 24dp margins
        val positions = listOf(0f, 0.5f, 1f, 1.75f, 2f, 2.5f, 3f, 3.3f, 4f)

        for (density in densities) {
            val heightPx = 74f * density
            val bodyTopPx = 14f * density
            val cornerPx = 24f * density
            val waveHeightPx = 9.5f * density
            val waveHalfWidthPx = 29f * density
            val strokeInsetPx = 3.5f * density

            for (capsuleDp in capsuleWidthsDp) {
                val widthPx = capsuleDp * density
                val innerPadPx = 6f * density
                val slotWidthPx = (widthPx - innerPadPx * 2f) / 5f
                val firstCenter = innerPadPx + slotWidthPx * 0.5f

                for (pos in positions) {
                    val peakX = firstCenter + pos * slotWidthPx
                    val path = NeonWaveBottomNavView.buildWavePath(
                        widthPx = widthPx,
                        heightPx = heightPx,
                        peakX = peakX,
                        cornerRadiusPx = cornerPx,
                        bodyTopPx = bodyTopPx,
                        waveHeightPx = waveHeightPx,
                        waveHalfWidthPx = waveHalfWidthPx,
                        strokeInsetPx = strokeInsetPx
                    )
                    assertFalse("Wave path must not be empty at pos=$pos", path.isEmpty)
                    path.computeBounds(bounds, true)
                    assertTrue(
                        "Bounds left/right invalid for density=$density w=$capsuleDp pos=$pos: $bounds",
                        bounds.left.isFinite() && bounds.right.isFinite() &&
                            bounds.left >= strokeInsetPx - 1f && bounds.right <= widthPx - strokeInsetPx + 1f
                    )
                    assertTrue(
                        "Bounds top/bottom invalid for density=$density w=$capsuleDp pos=$pos: $bounds",
                        bounds.top.isFinite() && bounds.bottom.isFinite() &&
                            bounds.top >= 0f && bounds.bottom <= heightPx
                    )
                }
            }
        }
    }

    @Test
    fun wave03_setActivePositionUpdatesImmediatelyAndSetsSelectedState() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)

        nav.setActivePosition(4, animated = false)
        assertEquals(4, nav.getActivePosition())
        assertEquals(4f, nav.getAnimatedPositionForTesting(), 0.001f)
        for (i in 0 until nav.childCount) {
            assertEquals("Tab $i isSelected mismatch", i == 4, nav.getChildAt(i).isSelected)
        }

        nav.setActivePosition(0, animated = false)
        assertEquals(0, nav.getActivePosition())
        assertEquals(0f, nav.getAnimatedPositionForTesting(), 0.001f)
        assertTrue(nav.getChildAt(0).isSelected)
        assertFalse(nav.getChildAt(4).isSelected)
    }

    @Test
    fun wave04_reducedMotionSnapsWithoutHangingAnimator() {
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f
        )
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)

        nav.setActivePosition(2, animated = false)
        nav.setActivePosition(1, animated = true)
        assertEquals(1, nav.getActivePosition())
        assertEquals(1f, nav.getAnimatedPositionForTesting(), 0.001f)
        assertFalse("Animator must not stay running when duration scale is 0", nav.isAnimatingForTesting())
    }

    @Test
    fun wave05_accentColorSwitchesBetweenStudentAndWorkWithoutMovingPosition() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)
        val studentColor = Color.parseColor("#38BDF8")
        val workColor = Color.parseColor("#10B981")

        nav.setActivePosition(3, animated = false)
        nav.setAccentColor(studentColor, animated = false)
        assertEquals(studentColor, nav.getAccentColor())
        assertEquals(3, nav.getActivePosition())

        nav.setAccentColor(workColor, animated = false)
        assertEquals(workColor, nav.getAccentColor())
        assertEquals(3, nav.getActivePosition())
    }

    @Test
    fun wave06_distanceBasedDurationBoundsAndMonotonic() {
        val d0 = NeonWaveBottomNavView.computeTravelDurationMs(0f)
        val d1 = NeonWaveBottomNavView.computeTravelDurationMs(1f)
        val d2 = NeonWaveBottomNavView.computeTravelDurationMs(2f)
        val d4 = NeonWaveBottomNavView.computeTravelDurationMs(4f)
        val dExtreme = NeonWaveBottomNavView.computeTravelDurationMs(10f)

        assertEquals("0-tab delta must return 0ms", 0L, d0)
        assertTrue("1-tab hop duration must be >= 360ms, was $d1", d1 >= 360L)
        assertTrue("2-tab hop duration must be >= 460ms, was $d2", d2 >= 460L)
        assertTrue("4-tab jump duration must be >= 600ms, was $d4", d4 >= 600L)
        assertTrue("Duration must be capped <= 640ms, was $dExtreme", dExtreme <= 640L)
        assertTrue("Duration must grow monotonically with distance", d1 < d2 && d2 < d4)
        assertEquals(d1, NeonWaveBottomNavView.computeTravelDurationMs(-1f))
    }

    @Test
    fun wave07_edgeCornersStaySmoothAndUnpinchedOn360dp() {
        val bounds = RectF()
        for (density in listOf(2f, 3f)) {
            val widthPx = 336f * density
            val heightPx = 74f * density
            val bodyTopPx = 14f * density
            val cornerPx = 20f * density
            val waveHeightPx = 10.0f * density
            val waveHalfWidthPx = 26f * density
            val strokeInsetPx = 3.5f * density

            val leftCorner = NeonWaveBottomNavView.computeEdgeCornerRadiusPx(
                widthPx = widthPx,
                peakX = 38.4f * density,
                cornerRadiusPx = cornerPx,
                waveHalfWidthPx = waveHalfWidthPx,
                strokeInsetPx = strokeInsetPx,
                isLeft = true,
                density = density
            )
            val rightCorner = NeonWaveBottomNavView.computeEdgeCornerRadiusPx(
                widthPx = widthPx,
                peakX = 297.6f * density,
                cornerRadiusPx = cornerPx,
                waveHalfWidthPx = waveHalfWidthPx,
                strokeInsetPx = strokeInsetPx,
                isLeft = false,
                density = density
            )
            assertTrue("Left corner pinched at density=$density: ${leftCorner / density}dp", leftCorner >= 12f * density)
            assertTrue("Right corner pinched at density=$density: ${rightCorner / density}dp", rightCorner >= 12f * density)

            for (peakDp in listOf(38.4f, 297.6f)) {
                val path = NeonWaveBottomNavView.buildWavePath(
                    widthPx = widthPx,
                    heightPx = heightPx,
                    peakX = peakDp * density,
                    cornerRadiusPx = cornerPx,
                    bodyTopPx = bodyTopPx,
                    waveHeightPx = waveHeightPx,
                    waveHalfWidthPx = waveHalfWidthPx,
                    strokeInsetPx = strokeInsetPx
                )
                assertFalse(path.isEmpty)
                path.computeBounds(bounds, true)
                assertTrue(bounds.left.isFinite() && bounds.right.isFinite())
                assertTrue(bounds.left >= strokeInsetPx - 1f && bounds.right <= widthPx - strokeInsetPx + 1f)
                assertTrue(bounds.top >= 0f && bounds.bottom <= heightPx)
            }
        }
    }

    @Test
    fun wave08_progressCallbackAndTabProximityLockstep() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)
        val reported = mutableListOf<Float>()
        nav.onPositionChangedListener = { pos -> reported.add(pos) }

        nav.setActivePosition(4, animated = false)
        assertEquals(4f, reported.last(), 0.001f)

        nav.setSwipePosition(2.35f)
        assertEquals(2.35f, reported.last(), 0.001f)

        assertEquals(1f, NeonWaveBottomNavView.computeTabProximity(2, 2.0f), 0.001f)
        assertEquals(0f, NeonWaveBottomNavView.computeTabProximity(1, 2.0f), 0.001f)
        assertEquals(0.6f, NeonWaveBottomNavView.computeTabProximity(1, 1.4f), 0.001f)
    }

    @Test
    fun wave09_frameDeltaClampingAndSymmetricEaseInOutCubic() {
        assertEquals(24f, NeonWaveBottomNavView.clampFrameDtMs(180f), 0.001f)
        assertEquals(24f, NeonWaveBottomNavView.clampFrameDtMs(500f), 0.001f)
        assertEquals(4f, NeonWaveBottomNavView.clampFrameDtMs(0f), 0.001f)
        assertEquals(4f, NeonWaveBottomNavView.clampFrameDtMs(1.5f), 0.001f)
        assertEquals(16.67f, NeonWaveBottomNavView.clampFrameDtMs(16.67f), 0.001f)

        assertEquals(0f, NeonWaveBottomNavView.easeInOutCubic(0f), 0.001f)
        assertEquals(0.5f, NeonWaveBottomNavView.easeInOutCubic(0.5f), 0.001f)
        assertEquals(1f, NeonWaveBottomNavView.easeInOutCubic(1f), 0.001f)
        assertEquals(0.0625f, NeonWaveBottomNavView.easeInOutCubic(0.25f), 0.001f)
        assertEquals(0.9375f, NeonWaveBottomNavView.easeInOutCubic(0.75f), 0.001f)
        assertEquals(0f, NeonWaveBottomNavView.easeInOutCubic(-0.5f), 0.001f)
        assertEquals(1f, NeonWaveBottomNavView.easeInOutCubic(1.5f), 0.001f)
    }

    @Test
    fun wave10_frameStepperClampsStallAndGlidesSmoothly() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)
        nav.layout(0, 0, 1080, 222)

        val reported = mutableListOf<Float>()
        nav.onPositionChangedListener = { pos -> reported.add(pos) }

        // Start at Home (2), glide to Schedule (3)
        nav.setActivePosition(2, animated = false)
        reported.clear()
        nav.setActivePosition(3, animated = true)
        assertTrue("Wave glide must be active immediately after setActivePosition(animated=true)", nav.isAnimatingForTesting())

        // Simulate a heavy 200ms ViewPager2 frame stall on the first step
        val stillRunningAfterStall = nav.stepWaveProgress(200f)
        assertTrue("Wave must still be animating after a 200ms stall", stillRunningAfterStall)
        assertTrue(
            "Elapsed ms must clamp stall to <= 24ms, was ${nav.getWaveElapsedMsForTesting()}",
            nav.getWaveElapsedMsForTesting() <= 24.001f
        )
        assertTrue(
            "Animated position must stay visibly near start tab (2f) after stall, was ${nav.getAnimatedPositionForTesting()}",
            nav.getAnimatedPositionForTesting() < 2.05f
        )
        assertTrue("onPositionChangedListener must be invoked on frame step", reported.isNotEmpty())

        // Now test clean 16.67ms frame progression from Wallet (0) -> Portal (4)
        nav.setActivePosition(0, animated = false)
        nav.setActivePosition(4, animated = true)
        val durationMs = nav.getWaveDurationMsForTesting()
        assertTrue("4-tab duration must be in 600..640ms, was $durationMs", durationMs in 600L..640L)

        val halfSteps = (durationMs / 2f / 16.67f).toInt()
        for (i in 0 until halfSteps) {
            assertTrue(nav.stepWaveProgress(16.67f))
        }
        val midPos = nav.getAnimatedPositionForTesting()
        assertTrue("Midpoint position must be near 2.0f, was $midPos", midPos in 1.5f..2.5f)

        var ticks = 0
        while (nav.stepWaveProgress(16.67f) && ticks < 100) {
            ticks++
        }
        assertFalse("Wave must stop animating upon completion", nav.isAnimatingForTesting())
        assertEquals(4f, nav.getAnimatedPositionForTesting(), 0.0001f)
    }

    @Test
    fun wave11_halfAnimatorScaleStillGlidesWhileZeroSnaps() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)
        nav.layout(0, 0, 1080, 222)

        // 0.5x system scale must STILL run full real-time clamped-dt glide
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0.5f
        )
        nav.setActivePosition(2, animated = false)
        nav.setActivePosition(0, animated = true)
        assertTrue("0.5x animator scale must still glide instead of snapping", nav.isAnimatingForTesting())
        assertEquals(
            "0.5x scale duration must match real-time 2-tab duration",
            NeonWaveBottomNavView.computeTravelDurationMs(2f),
            nav.getWaveDurationMsForTesting()
        )
        assertTrue(nav.stepWaveProgress(16.67f))
        assertTrue(nav.getAnimatedPositionForTesting() > 1.9f)

        // 0f system scale (Remove Animations) MUST snap immediately
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f
        )
        nav.setActivePosition(4, animated = true)
        assertFalse("0f animator scale must snap without running glide", nav.isAnimatingForTesting())
        assertEquals(4f, nav.getAnimatedPositionForTesting(), 0.001f)
    }
}
