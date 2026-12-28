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
    fun wave06_oceanWaveTwoPhaseSinkJumpRise() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)
        nav.layout(0, 0, 1080, 222)

        nav.setActivePosition(0, animated = false)
        assertEquals(NeonWaveBottomNavView.WavePhase.IDLE, nav.getWavePhase())
        assertEquals(0f, nav.getAnimatedPosition(), 0.001f)
        assertEquals(1f, nav.getWaveAmplitude(), 0.001f)

        nav.setActivePosition(4, animated = true)
        assertEquals(NeonWaveBottomNavView.WavePhase.SINKING, nav.getWavePhase())
        assertEquals(0f, nav.getAnimatedPosition(), 0.001f)

        // Step through SINKING phase: amplitude decreases monotonically, crest locked at 0f
        var prevAmp = nav.getWaveAmplitude()
        var guard = 0
        while (nav.getWavePhase() == NeonWaveBottomNavView.WavePhase.SINKING && guard < 40) {
            assertTrue(nav.stepWaveProgress(16.67f))
            guard++
            if (nav.getWavePhase() == NeonWaveBottomNavView.WavePhase.SINKING) {
                assertEquals("Crest must stay locked at 0 during SINKING", 0f, nav.getAnimatedPosition(), 0.001f)
                assertTrue("Amplitude must decrease monotonically during SINKING", nav.getWaveAmplitude() < prevAmp)
                prevAmp = nav.getWaveAmplitude()
            }
        }

        // Crossing end of SINKING jumps crest directly to 4f at amplitude == 0f and enters RISING
        assertEquals(NeonWaveBottomNavView.WavePhase.RISING, nav.getWavePhase())
        assertEquals(4f, nav.getAnimatedPosition(), 0.001f)
        assertEquals(0f, nav.getWaveAmplitude(), 0.001f)

        // Step through RISING phase: amplitude increases monotonically from 0f -> 1f at crest 4f
        prevAmp = 0f
        guard = 0
        while (nav.getWavePhase() == NeonWaveBottomNavView.WavePhase.RISING && guard < 40) {
            val running = nav.stepWaveProgress(16.67f)
            guard++
            assertEquals("Crest must stay locked at 4 during RISING", 4f, nav.getAnimatedPosition(), 0.001f)
            assertTrue("Amplitude must increase monotonically during RISING", nav.getWaveAmplitude() > prevAmp)
            prevAmp = nav.getWaveAmplitude()
            if (!running) break
        }

        assertEquals(NeonWaveBottomNavView.WavePhase.IDLE, nav.getWavePhase())
        assertEquals(4f, nav.getAnimatedPosition(), 0.0001f)
        assertEquals(1f, nav.getWaveAmplitude(), 0.0001f)
        assertFalse(nav.isAnimatingForTesting())
    }

    @Test
    fun wave07_edgeCornersStaySmoothAndUnpinchedOn360dp() {
        val bounds = RectF()
        val positions = listOf(0f, 0.5f, 1f, 1.5f, 2f, 2.5f, 3f, 3.5f, 4f)
        for (density in listOf(2f, 3f)) {
            val heightPx = 74f * density
            val bodyTopPx = 16f * density
            val cornerPx = 24f * density
            val waveHeightPx = 12.0f * density
            val waveHalfWidthPx = 28f * density
            val strokeInsetPx = 3.0f * density

            for (widthDp in listOf(336f, 387f)) { // 360dp and 411dp screens minus 24dp horizontal margins
                val widthPx = widthDp * density
                val innerPadPx = 6f * density
                val slotW = (widthPx - innerPadPx * 2f) / 5f
                val firstCenter = innerPadPx + slotW * 0.5f
                val lastCenter = firstCenter + 4f * slotW

                val leftCorner = NeonWaveBottomNavView.computeEdgeCornerRadiusPx(
                    widthPx = widthPx,
                    peakX = firstCenter,
                    cornerRadiusPx = cornerPx,
                    waveHalfWidthPx = waveHalfWidthPx,
                    strokeInsetPx = strokeInsetPx,
                    isLeft = true,
                    density = density
                )
                val rightCorner = NeonWaveBottomNavView.computeEdgeCornerRadiusPx(
                    widthPx = widthPx,
                    peakX = lastCenter,
                    cornerRadiusPx = cornerPx,
                    waveHalfWidthPx = waveHalfWidthPx,
                    strokeInsetPx = strokeInsetPx,
                    isLeft = false,
                    density = density
                )
                assertTrue("Left corner pinched at w=${widthDp}dp d=$density: ${leftCorner / density}dp", leftCorner >= 12f * density)
                assertTrue("Right corner pinched at w=${widthDp}dp d=$density: ${rightCorner / density}dp", rightCorner >= 12f * density)

                // Flat-state geometry (waveHeightPx = 0f) must stay completely flat with >= 20dp rounded corners
                val flatLeftR = NeonWaveBottomNavView.computeEdgeCornerRadiusPx(
                    widthPx = widthPx,
                    peakX = firstCenter,
                    cornerRadiusPx = cornerPx,
                    waveHalfWidthPx = waveHalfWidthPx,
                    strokeInsetPx = strokeInsetPx,
                    isLeft = true,
                    density = density,
                    waveHeightPx = 0f
                )
                val flatRightR = NeonWaveBottomNavView.computeEdgeCornerRadiusPx(
                    widthPx = widthPx,
                    peakX = lastCenter,
                    cornerRadiusPx = cornerPx,
                    waveHalfWidthPx = waveHalfWidthPx,
                    strokeInsetPx = strokeInsetPx,
                    isLeft = false,
                    density = density,
                    waveHeightPx = 0f
                )
                assertTrue("Flat left corner must be >= 20dp, was ${flatLeftR / density}dp", flatLeftR >= 20f * density)
                assertTrue("Flat right corner must be >= 20dp, was ${flatRightR / density}dp", flatRightR >= 20f * density)

                val flatPath = NeonWaveBottomNavView.buildWavePath(
                    widthPx = widthPx,
                    heightPx = heightPx,
                    peakX = firstCenter,
                    cornerRadiusPx = cornerPx,
                    bodyTopPx = bodyTopPx,
                    waveHeightPx = 0f,
                    waveHalfWidthPx = waveHalfWidthPx,
                    strokeInsetPx = strokeInsetPx,
                    density = density
                )
                assertFalse(flatPath.isEmpty)
                flatPath.computeBounds(bounds, true)
                assertEquals("Flat top edge must sit exactly at bodyTopPx", bodyTopPx, bounds.top, 0.5f)
                assertTrue(bounds.left >= strokeInsetPx - 1f && bounds.right <= widthPx - strokeInsetPx + 1f)

                for (pos in positions) {
                    val peakX = firstCenter + pos * slotW
                    val path = NeonWaveBottomNavView.buildWavePath(
                        widthPx = widthPx,
                        heightPx = heightPx,
                        peakX = peakX,
                        cornerRadiusPx = cornerPx,
                        bodyTopPx = bodyTopPx,
                        waveHeightPx = waveHeightPx,
                        waveHalfWidthPx = waveHalfWidthPx,
                        strokeInsetPx = strokeInsetPx,
                        density = density
                    )
                    assertFalse(path.isEmpty)
                    path.computeBounds(bounds, true)
                    assertTrue(
                        "X bounds invalid for w=$widthDp d=$density pos=$pos: $bounds",
                        bounds.left.isFinite() && bounds.right.isFinite() &&
                            bounds.left >= strokeInsetPx - 1f && bounds.right <= widthPx - strokeInsetPx + 1f
                    )
                    assertTrue(
                        "Y bounds invalid for w=$widthDp d=$density pos=$pos: $bounds",
                        bounds.top.isFinite() && bounds.bottom.isFinite() &&
                            bounds.top >= 0f && bounds.bottom <= heightPx
                    )
                }
            }
        }
    }

    @Test
    fun wave08_progressCallbackAndTabActivationIsolation() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)
        val reported = mutableListOf<Float>()
        val stateReported = mutableListOf<Pair<Float, Float>>()
        nav.onPositionChangedListener = { pos -> reported.add(pos) }
        nav.onWaveStateChangedListener = { pos, amp -> stateReported.add(pos to amp) }

        nav.setActivePosition(4, animated = false)
        assertEquals(4f, reported.last(), 0.001f)
        assertEquals(4f to 1f, stateReported.last())

        nav.setSwipePosition(2.35f)
        assertEquals(2.35f, reported.last(), 0.001f)

        assertEquals(0.75f, NeonWaveBottomNavView.computeTabActivation(2, 2.0f, 0.75f), 0.001f)
        assertEquals(0f, NeonWaveBottomNavView.computeTabActivation(1, 2.0f, 0.75f), 0.001f)
        assertEquals(0f, NeonWaveBottomNavView.computeTabActivation(3, 2.0f, 0.75f), 0.001f)
        assertEquals(0f, NeonWaveBottomNavView.computeTabActivation(2, 2.0f, 0f), 0.001f)
    }

    @Test
    fun wave09_frameDeltaClampingAndSymmetricEaseInOutSine() {
        assertEquals(32f, NeonWaveBottomNavView.clampFrameDtMs(180f), 0.001f)
        assertEquals(32f, NeonWaveBottomNavView.clampFrameDtMs(500f), 0.001f)
        assertEquals(4f, NeonWaveBottomNavView.clampFrameDtMs(0f), 0.001f)
        assertEquals(4f, NeonWaveBottomNavView.clampFrameDtMs(1.5f), 0.001f)
        assertEquals(16.67f, NeonWaveBottomNavView.clampFrameDtMs(16.67f), 0.001f)

        assertEquals(0f, NeonWaveBottomNavView.easeInOutSine(0f), 0.001f)
        assertEquals(0.5f, NeonWaveBottomNavView.easeInOutSine(0.5f), 0.001f)
        assertEquals(1f, NeonWaveBottomNavView.easeInOutSine(1f), 0.001f)
        assertTrue(
            "Launch at t=0.10 must be >= 0.02 (no dead start), was ${NeonWaveBottomNavView.easeInOutSine(0.10f)}",
            NeonWaveBottomNavView.easeInOutSine(0.10f) >= 0.02f
        )
        assertEquals(0f, NeonWaveBottomNavView.easeOutCubic(0f), 0.001f)
        assertEquals(0.875f, NeonWaveBottomNavView.easeOutCubic(0.5f), 0.001f)
        assertEquals(1f, NeonWaveBottomNavView.easeOutCubic(1f), 0.001f)
    }

    @Test
    fun wave10_midFlightInterruptionAndReversalSafety() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)
        nav.layout(0, 0, 1080, 222)

        // Case A: Interrupt during RISING at tab 4 (~0.45f) toward tab 2
        nav.setActivePosition(0, animated = false)
        nav.setActivePosition(4, animated = true)
        var guard = 0
        while (nav.getWavePhase() == NeonWaveBottomNavView.WavePhase.SINKING && guard < 40) {
            nav.stepWaveProgress(16.67f)
            guard++
        }
        assertEquals(NeonWaveBottomNavView.WavePhase.RISING, nav.getWavePhase())
        while (nav.getWaveAmplitude() < 0.40f && guard < 80) {
            nav.stepWaveProgress(16.67f)
            guard++
        }
        val ampBeforeInterrupt = nav.getWaveAmplitude()
        assertTrue("Expected partial rising amplitude, was $ampBeforeInterrupt", ampBeforeInterrupt in 0.35f..0.75f)

        nav.setActivePosition(2, animated = true)
        assertEquals(NeonWaveBottomNavView.WavePhase.SINKING, nav.getWavePhase())
        assertEquals("Sinking must start from current partial amplitude without jump", ampBeforeInterrupt, nav.getWaveAmplitude(), 0.001f)
        assertEquals(4f, nav.getAnimatedPosition(), 0.001f)

        guard = 0
        while (nav.stepWaveProgress(16.67f) && guard < 100) {
            guard++
        }
        assertEquals(NeonWaveBottomNavView.WavePhase.IDLE, nav.getWavePhase())
        assertEquals(2f, nav.getAnimatedPosition(), 0.0001f)
        assertEquals(1f, nav.getWaveAmplitude(), 0.0001f)

        // Case B: Reverse back to tab 0 while SINKING away from 0
        nav.setActivePosition(0, animated = false)
        nav.setActivePosition(4, animated = true)
        nav.stepWaveProgress(24f)
        nav.stepWaveProgress(24f)
        val midSinkAmp = nav.getWaveAmplitude()
        assertTrue("Expected partial sinking amplitude, was $midSinkAmp", midSinkAmp in 0.15f..0.90f)

        nav.setActivePosition(0, animated = true)
        assertEquals(NeonWaveBottomNavView.WavePhase.RISING, nav.getWavePhase())
        assertEquals(0f, nav.getAnimatedPosition(), 0.001f)
        assertEquals(midSinkAmp, nav.getWaveAmplitude(), 0.001f)

        guard = 0
        while (nav.stepWaveProgress(16.67f) && guard < 100) {
            guard++
        }
        assertEquals(NeonWaveBottomNavView.WavePhase.IDLE, nav.getWavePhase())
        assertEquals(0f, nav.getAnimatedPosition(), 0.0001f)
        assertEquals(1f, nav.getWaveAmplitude(), 0.0001f)
    }

    @Test
    fun wave11_halfAnimatorScaleStillGlidesWhileZeroSnaps() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)
        nav.layout(0, 0, 1080, 222)

        // 0.5x system scale must STILL run full real-time clamped-dt ocean wave
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0.5f
        )
        nav.setActivePosition(2, animated = false)
        nav.setActivePosition(0, animated = true)
        assertTrue("0.5x animator scale must still animate", nav.isAnimatingForTesting())
        assertEquals(NeonWaveBottomNavView.WavePhase.SINKING, nav.getWavePhase())
        assertTrue(nav.stepWaveProgress(16.67f))
        assertTrue(nav.getWaveAmplitude() < 1f)

        // 0f system scale (Remove Animations) MUST snap immediately
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f
        )
        nav.setActivePosition(4, animated = true)
        assertFalse("0f animator scale must snap without running glide", nav.isAnimatingForTesting())
        assertEquals(NeonWaveBottomNavView.WavePhase.IDLE, nav.getWavePhase())
        assertEquals(4f, nav.getAnimatedPosition(), 0.001f)
        assertEquals(1f, nav.getWaveAmplitude(), 0.001f)
    }

    @Test
    fun wave12_globalMotionEngineSkipsNeonWaveSubtree() {
        val root = LayoutInflater.from(themedCtx).inflate(R.layout.activity_main, null)
        val nav = root.findViewById<NeonWaveBottomNavView>(R.id.bottomNav)
        val homeTab = root.findViewById<android.view.View>(R.id.nav_home)

        // First attach custom touch listener marker via AnimationUtils
        var touchHit = false
        homeTab.setOnTouchListener { _, _ ->
            touchHit = true
            false
        }

        com.duorhythm.app.util.ViewAnimationExtensions.applySpringRecursively(root)

        val ev = android.view.MotionEvent.obtain(0L, 0L, android.view.MotionEvent.ACTION_DOWN, 10f, 10f, 0)
        homeTab.dispatchTouchEvent(ev)
        ev.recycle()

        assertTrue(
            "ViewAnimationExtensions.applySpringRecursively must skip NeonWaveBottomNavView subtree and not overwrite tab touch listener",
            touchHit
        )
        assertEquals(
            "TAG_SPRING_ATTACHED must not be set on bottomNav tabs",
            null,
            homeTab.getTag(0x7F0A8888)
        )
        assertTrue(nav.childCount == 5)
    }
}
