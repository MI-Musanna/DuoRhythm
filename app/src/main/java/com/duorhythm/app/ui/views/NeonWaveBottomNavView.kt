package com.duorhythm.app.ui.views

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.provider.Settings
import android.util.AttributeSet
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.duorhythm.app.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Custom hardware-accelerated Neon Wave bottom navigation capsule (minSdk 24 safe).
 * Uses a crisp 2-phase vertical ocean-wave transition on tab switches:
 *   SINKING (flatten crest to 0 at old tab) -> jump invisibly while flat -> RISING (0 -> 1 at new tab).
 * Zero BlurMaskFilter, zero concave Outline, and zero per-frame shader allocations via Matrix translation.
 */
class NeonWaveBottomNavView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class WavePhase {
        IDLE,
        SINKING,
        RISING
    }

    private val density = resources.displayMetrics.density
    private val waveHeadroomPx = 16f * density
    private val cornerRadiusPx = 24f * density
    private val waveHeightPx = 12.0f * density
    private val waveHalfWidthPx = 28f * density
    private val strokeInsetPx = 3.0f * density

    private val capsuleFillColor = ContextCompat.getColor(context, R.color.surface_card)
    private val quietBorderColor = ContextCompat.getColor(context, R.color.border_glass_stroke)
    private var accentColor = ContextCompat.getColor(context, R.color.accent_cyan_primary)

    private var activePosition = 2
    private var hasNotifiedInitialLayout = false

    // 2-phase vertical ocean-wave state (zero per-frame allocations via postOnAnimation)
    private var phase = WavePhase.IDLE
    private var crestPosition = 2f
    private var waveAmplitude = 1f
    private var targetTabPos = 2
    private var phaseStartAmplitude = 1f
    private var phaseElapsedMs = 0f
    private var phaseDurationMs = SINK_DURATION_MS.toLong()
    private var isWaveAnimating = false
    private var lastWaveFrameNs = 0L
    private val waveFrameRunnable = Runnable { onWaveFrameTick() }

    private var colorAnimator: ValueAnimator? = null
    private val argbEvaluator = ArgbEvaluator()

    var onPositionChangedListener: ((animatedPosition: Float) -> Unit)? = null
    var onWaveStateChangedListener: ((crestPosition: Float, waveAmplitude: Float) -> Unit)? = null
    var onAccentColorChangedListener: ((accentColor: Int) -> Unit)? = null

    // Pre-allocated drawing primitives (zero allocations per frame in onDraw)
    private val wavePath = Path()
    private val apexPath = Path()
    private val shaderMatrix = Matrix()
    private var outerHaloShader: LinearGradient? = null
    private var midHaloShader: LinearGradient? = null
    private var borderShader: LinearGradient? = null
    private var apexShader: LinearGradient? = null
    private var sheenShader: RadialGradient? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = capsuleFillColor
    }
    private val baseHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val baseBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.45f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val outerHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val midHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.45f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val apexHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.65f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // Shader cache invalidation keys (accent/dimensions only — never peakX!)
    private var lastShaderWidth = -1
    private var lastShaderHeight = -1
    private var lastShaderAccent = 0

    init {
        orientation = HORIZONTAL
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
    }

    fun getActivePosition(): Int = activePosition

    fun getAnimatedPosition(): Float = crestPosition

    fun getWaveAmplitude(): Float = waveAmplitude

    fun getWavePhase(): WavePhase = phase

    fun getAccentColor(): Int = accentColor

    internal fun getAnimatedPositionForTesting(): Float = crestPosition

    internal fun isAnimatingForTesting(): Boolean =
        isWaveAnimating || (colorAnimator?.isRunning == true)

    private fun notifyWaveState() {
        onPositionChangedListener?.invoke(crestPosition)
        onWaveStateChangedListener?.invoke(crestPosition, waveAmplitude)
    }

    fun setActivePosition(position: Int, animated: Boolean = true) {
        val maxIdx = (childCount - 1).coerceAtLeast(0)
        val target = position.coerceIn(0, maxIdx)
        activePosition = target

        for (i in 0 until childCount) {
            getChildAt(i).isSelected = (i == target)
        }

        if (!animated || !isAnimatorScalePositive() || width <= 0) {
            removeCallbacks(waveFrameRunnable)
            isWaveAnimating = false
            phase = WavePhase.IDLE
            crestPosition = target.toFloat()
            targetTabPos = target
            waveAmplitude = 1f
            notifyWaveState()
            invalidate()
            return
        }

        val currentCrestTab = crestPosition.roundToInt()

        if (phase == WavePhase.IDLE && target == currentCrestTab) {
            if (waveAmplitude < 0.999f) {
                waveAmplitude = 1f
                notifyWaveState()
                invalidate()
            }
            return
        }

        if ((phase == WavePhase.SINKING || phase == WavePhase.RISING) && target == currentCrestTab) {
            // Smoothly reverse or continue rising back to 1f at current tab
            phase = WavePhase.RISING
            targetTabPos = target
            phaseStartAmplitude = waveAmplitude
            phaseElapsedMs = 0f
            phaseDurationMs = (RISE_DURATION_MS * (1f - waveAmplitude)).roundToLong().coerceAtLeast(60L)
            if (!isWaveAnimating) {
                lastWaveFrameNs = 0L
                isWaveAnimating = true
                postOnAnimation(waveFrameRunnable)
            }
            return
        }

        if (phase == WavePhase.SINKING) {
            // Already flattening — redirect flat destination without interrupting sink
            targetTabPos = target
            return
        }

        // Start SINKING from current amplitude (IDLE=1f or partial RISING)
        phase = WavePhase.SINKING
        targetTabPos = target
        phaseStartAmplitude = waveAmplitude
        phaseElapsedMs = 0f
        phaseDurationMs = (SINK_DURATION_MS * waveAmplitude).roundToLong().coerceAtLeast(60L)
        lastWaveFrameNs = 0L
        removeCallbacks(waveFrameRunnable)
        isWaveAnimating = true
        postOnAnimation(waveFrameRunnable)
    }

    private fun onWaveFrameTick() {
        if (!isWaveAnimating) return
        val nowNs = System.nanoTime()
        if (lastWaveFrameNs == 0L) {
            lastWaveFrameNs = nowNs
            // Gentle immediate launch step so frame #1 visibly starts sinking/rising
            if (stepWaveProgress(10f)) {
                postOnAnimation(waveFrameRunnable)
            }
            return
        }
        val rawDtMs = (nowNs - lastWaveFrameNs) / 1_000_000f
        lastWaveFrameNs = nowNs
        if (stepWaveProgress(rawDtMs)) {
            postOnAnimation(waveFrameRunnable)
        }
    }

    internal fun stepWaveProgress(rawDtMs: Float): Boolean {
        if (!isWaveAnimating || phase == WavePhase.IDLE) return false
        phaseElapsedMs += clampFrameDtMs(rawDtMs)
        val durationF = phaseDurationMs.toFloat().coerceAtLeast(1f)
        val p = (phaseElapsedMs / durationF).coerceIn(0f, 1f)

        when (phase) {
            WavePhase.SINKING -> {
                if (p >= 1f) {
                    waveAmplitude = 0f
                    crestPosition = targetTabPos.toFloat()
                    phase = WavePhase.RISING
                    phaseStartAmplitude = 0f
                    phaseElapsedMs = 0f
                    phaseDurationMs = RISE_DURATION_MS.toLong()
                    notifyWaveState()
                    invalidate()
                    return true
                }
                waveAmplitude = (phaseStartAmplitude * (1f - easeInOutSine(p))).coerceIn(0f, 1f)
                notifyWaveState()
                invalidate()
                return true
            }
            WavePhase.RISING -> {
                if (p >= 1f) {
                    waveAmplitude = 1f
                    phase = WavePhase.IDLE
                    isWaveAnimating = false
                    notifyWaveState()
                    invalidate()
                    return false
                }
                waveAmplitude = (phaseStartAmplitude + (1f - phaseStartAmplitude) * easeOutCubic(p)).coerceIn(0f, 1f)
                notifyWaveState()
                invalidate()
                return true
            }
            WavePhase.IDLE -> return false
        }
    }

    fun setSwipePosition(fractionalPosition: Float) {
        val maxIdx = (childCount - 1).coerceAtLeast(0).toFloat()
        removeCallbacks(waveFrameRunnable)
        isWaveAnimating = false
        phase = WavePhase.IDLE
        waveAmplitude = 1f
        crestPosition = fractionalPosition.coerceIn(0f, maxIdx)
        notifyWaveState()
        invalidate()
    }

    fun setAccentColor(colorInt: Int, animated: Boolean = false) {
        if (colorInt == accentColor && colorAnimator?.isRunning != true) {
            return
        }
        colorAnimator?.cancel()
        colorAnimator = null

        if (!animated || !isAnimatorScalePositive()) {
            accentColor = colorInt
            onAccentColorChangedListener?.invoke(accentColor)
            invalidate()
            return
        }

        val startColor = accentColor
        colorAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 240L
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { anim ->
                val frac = anim.animatedFraction
                accentColor = argbEvaluator.evaluate(frac, startColor, colorInt) as Int
                onAccentColorChangedListener?.invoke(accentColor)
                invalidate()
            }
            start()
        }
    }

    private fun isAnimatorScalePositive(): Boolean {
        return try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) > 0f
        } catch (_: Throwable) {
            true
        }
    }

    private fun resolvePeakX(w: Float): Float {
        if (childCount <= 0) return w * 0.5f
        val maxIdx = childCount - 1
        val clampedPos = crestPosition.coerceIn(0f, maxIdx.toFloat())
        val lowIdx = floor(clampedPos.toDouble()).toInt().coerceIn(0, maxIdx)
        val highIdx = (lowIdx + 1).coerceIn(0, maxIdx)
        val frac = clampedPos - lowIdx

        val lowChild = getChildAt(lowIdx)
        val highChild = getChildAt(highIdx)
        val rawPeak = if (lowChild.width > 0 && highChild.width > 0) {
            val lowCenter = lowChild.x + lowChild.width * 0.5f
            val highCenter = highChild.x + highChild.width * 0.5f
            lowCenter + (highCenter - lowCenter) * frac
        } else {
            val innerLeft = paddingStart.toFloat()
            val innerRight = (w - paddingEnd.toFloat()).coerceAtLeast(innerLeft + 1f)
            val slotW = (innerRight - innerLeft) / childCount.toFloat()
            innerLeft + (clampedPos + 0.5f) * slotW
        }

        val leftBound = strokeInsetPx + cornerRadiusPx * 0.5f
        val rightBound = (w - strokeInsetPx - cornerRadiusPx * 0.5f).coerceAtLeast(leftBound)
        return rawPeak.coerceIn(leftBound, rightBound)
    }

    private fun ensureShaders(w: Int, h: Int, color: Int) {
        if (w == lastShaderWidth && h == lastShaderHeight && color == lastShaderAccent) {
            return
        }
        lastShaderWidth = w
        lastShaderHeight = h
        lastShaderAccent = color

        // Uniform base wireframe perimeter (stays crisp even when flat at amplitude == 0)
        baseHaloPaint.color = withAlpha(color, 28)
        baseBorderPaint.color = withAlpha(blendColors(quietBorderColor, color, 0.52f), 255)

        val spanWide = 64f * density
        val spanMid = 44f * density
        val spanCore = 60f * density
        val apexSpan = 20f * density

        // Crest-localized overlays scaled smoothly by waveAmplitude
        outerHaloShader = LinearGradient(
            -spanWide, 0f, spanWide, 0f,
            intArrayOf(
                withAlpha(color, 0),
                withAlpha(color, 36),
                withAlpha(color, 0)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        outerHaloPaint.shader = outerHaloShader

        midHaloShader = LinearGradient(
            -spanMid, 0f, spanMid, 0f,
            intArrayOf(
                withAlpha(color, 0),
                withAlpha(color, 84),
                withAlpha(color, 0)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        midHaloPaint.shader = midHaloShader

        borderShader = LinearGradient(
            -spanCore, 0f, spanCore, 0f,
            intArrayOf(
                withAlpha(color, 0),
                withAlpha(color, 255),
                withAlpha(color, 0)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        borderPaint.shader = borderShader

        val isNight = com.duorhythm.app.data.local.pref.ThemeManager.isNightActive(context)
        val apexBlend = if (isNight) blendColors(color, Color.WHITE, 0.35f) else blendColors(color, Color.BLACK, 0.12f) // theme-ignore: Day/Night wave apex contrast math
        apexShader = LinearGradient(
            -apexSpan, 0f, apexSpan, 0f,
            intArrayOf(
                Color.TRANSPARENT,
                withAlpha(apexBlend, 235),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        apexHighlightPaint.shader = apexShader

        // Whisper-subtle crest rim depth only (no heavy spotlight fog)
        sheenShader = RadialGradient(
            0f,
            waveHeadroomPx,
            24f * density,
            intArrayOf(
                withAlpha(color, 18),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        sheenPaint.shader = sheenShader
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        lastShaderWidth = -1
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (changed) {
            lastShaderWidth = -1
            invalidate()
        }
        if (!hasNotifiedInitialLayout && width > 0) {
            hasNotifiedInitialLayout = true
            notifyWaveState()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!isWaveAnimating && (phase != WavePhase.IDLE || waveAmplitude < 0.999f)) {
            phase = WavePhase.IDLE
            crestPosition = activePosition.toFloat()
            waveAmplitude = 1f
            notifyWaveState()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val amp = waveAmplitude.coerceIn(0f, 1f)
        val peakX = resolvePeakX(w.toFloat())
        ensureShaders(w, h, accentColor)

        populateWavePath(
            target = wavePath,
            apexTarget = apexPath,
            widthPx = w.toFloat(),
            heightPx = h.toFloat(),
            peakX = peakX,
            cornerRadiusPx = cornerRadiusPx,
            bodyTopPx = waveHeadroomPx,
            waveHeightPx = waveHeightPx * amp,
            waveHalfWidthPx = waveHalfWidthPx,
            strokeInsetPx = strokeInsetPx,
            density = density
        )

        // 1. Uniform outer halo + solid dark capsule fill
        canvas.drawPath(wavePath, baseHaloPaint)
        canvas.drawPath(wavePath, fillPaint)

        // 2. Amplitude-scaled crest glow & whisper rim depth
        if (amp > 0.01f) {
            val ampAlpha = (255f * amp).toInt().coerceIn(0, 255)
            shaderMatrix.setTranslate(peakX, 0f)
            outerHaloShader?.setLocalMatrix(shaderMatrix)
            midHaloShader?.setLocalMatrix(shaderMatrix)
            borderShader?.setLocalMatrix(shaderMatrix)
            apexShader?.setLocalMatrix(shaderMatrix)
            sheenShader?.setLocalMatrix(shaderMatrix)

            outerHaloPaint.alpha = ampAlpha
            midHaloPaint.alpha = ampAlpha
            borderPaint.alpha = ampAlpha
            apexHighlightPaint.alpha = ampAlpha
            sheenPaint.alpha = ampAlpha

            canvas.drawPath(wavePath, outerHaloPaint)
            canvas.drawPath(wavePath, midHaloPaint)

            canvas.save()
            canvas.clipPath(wavePath)
            canvas.drawCircle(peakX, waveHeadroomPx, 24f * density, sheenPaint)
            canvas.restore()
        }

        // 3. Uniform quiet-accent perimeter wireframe border
        canvas.drawPath(wavePath, baseBorderPaint)

        // 4. Crest highlight + specular apex line (invisible when flat)
        if (amp > 0.01f) {
            canvas.drawPath(wavePath, borderPaint)
            if (!apexPath.isEmpty) {
                canvas.drawPath(apexPath, apexHighlightPaint)
            }
        }

        super.onDraw(canvas)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(waveFrameRunnable)
        isWaveAnimating = false
        colorAnimator?.cancel()
        colorAnimator = null
        super.onDetachedFromWindow()
    }

    companion object {
        internal const val SINK_DURATION_MS = 155f
        internal const val RISE_DURATION_MS = 225f
        private val tempArcRect = RectF()

        internal fun clampFrameDtMs(rawDtMs: Float): Float = rawDtMs.coerceIn(4f, 32f)

        internal fun easeInOutSine(t: Float): Float {
            val c = t.coerceIn(0f, 1f)
            return ((1.0 - cos(Math.PI * c)) * 0.5).toFloat()
        }

        internal fun easeOutCubic(t: Float): Float {
            val c = t.coerceIn(0f, 1f)
            val inv = 1f - c
            return 1f - inv * inv * inv
        }

        internal fun computeTabActivation(
            tabIndex: Int,
            crestPosition: Float,
            waveAmplitude: Float
        ): Float {
            return if (tabIndex == crestPosition.roundToInt()) {
                waveAmplitude.coerceIn(0f, 1f)
            } else {
                0f
            }
        }

        internal fun computeTabProximity(tabPosition: Int, animatedPosition: Float): Float {
            return (1f - abs(tabPosition - animatedPosition)).coerceIn(0f, 1f)
        }

        internal fun computeEdgeCornerRadiusPx(
            widthPx: Float,
            peakX: Float,
            cornerRadiusPx: Float,
            waveHalfWidthPx: Float,
            strokeInsetPx: Float,
            isLeft: Boolean,
            density: Float = 1f,
            waveHeightPx: Float = 12f * density
        ): Float {
            val left = strokeInsetPx.coerceAtLeast(0f)
            val right = (widthPx - strokeInsetPx).coerceAtLeast(left + 2f)
            val maxR = minOf(cornerRadiusPx, (right - left) * 0.25f).coerceAtLeast(2f)
            if (waveHeightPx <= 0.01f) {
                return maxR
            }
            val minTopCorner = minOf(maxR, 12f * density.coerceAtLeast(1f))
            val minShoulder = 4f * density.coerceAtLeast(1f)
            val clampedPeak = peakX.coerceIn(left + maxR * 0.55f, right - maxR * 0.55f)
            val leftAvail = (clampedPeak - (left + minTopCorner)).coerceAtLeast(minShoulder)
            val rightAvail = ((right - minTopCorner) - clampedPeak).coerceAtLeast(minShoulder)
            val leftHalf = minOf(waveHalfWidthPx, leftAvail, rightAvail * 1.15f)
            val rightHalf = minOf(waveHalfWidthPx, rightAvail, leftAvail * 1.15f)
            val waveStart = (clampedPeak - leftHalf).coerceAtLeast(left + 2f)
            val waveEnd = (clampedPeak + rightHalf).coerceAtMost(right - 2f)
            return if (isLeft) {
                minOf(maxR, (waveStart - left).coerceAtLeast(0f))
            } else {
                minOf(maxR, (right - waveEnd).coerceAtLeast(0f))
            }
        }

        private fun withAlpha(color: Int, alpha: Int): Int {
            return Color.argb(
                alpha.coerceIn(0, 255),
                Color.red(color),
                Color.green(color),
                Color.blue(color)
            )
        }

        private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
            val t = ratio.coerceIn(0f, 1f)
            val inv = 1f - t
            val r = (Color.red(c1) * inv + Color.red(c2) * t).toInt().coerceIn(0, 255)
            val g = (Color.green(c1) * inv + Color.green(c2) * t).toInt().coerceIn(0, 255)
            val b = (Color.blue(c1) * inv + Color.blue(c2) * t).toInt().coerceIn(0, 255)
            return Color.rgb(r, g, b)
        }

        /**
         * Pure testable helper returning a closed rounded capsule contour.
         * Renders a perfectly flat rounded rectangle when [waveHeightPx] <= 0.01f.
         */
        internal fun buildWavePath(
            widthPx: Float,
            heightPx: Float,
            peakX: Float,
            cornerRadiusPx: Float,
            bodyTopPx: Float,
            waveHeightPx: Float,
            waveHalfWidthPx: Float,
            strokeInsetPx: Float,
            density: Float = 1f
        ): Path {
            val path = Path()
            populateWavePath(
                target = path,
                apexTarget = null,
                widthPx = widthPx,
                heightPx = heightPx,
                peakX = peakX,
                cornerRadiusPx = cornerRadiusPx,
                bodyTopPx = bodyTopPx,
                waveHeightPx = waveHeightPx,
                waveHalfWidthPx = waveHalfWidthPx,
                strokeInsetPx = strokeInsetPx,
                density = density
            )
            return path
        }

        private fun populateWavePath(
            target: Path,
            apexTarget: Path?,
            widthPx: Float,
            heightPx: Float,
            peakX: Float,
            cornerRadiusPx: Float,
            bodyTopPx: Float,
            waveHeightPx: Float,
            waveHalfWidthPx: Float,
            strokeInsetPx: Float,
            density: Float
        ) {
            target.reset()
            apexTarget?.reset()

            val left = strokeInsetPx.coerceAtLeast(0f)
            val right = (widthPx - strokeInsetPx).coerceAtLeast(left + 2f)
            val top = bodyTopPx.coerceIn(strokeInsetPx, (heightPx - strokeInsetPx - 2f).coerceAtLeast(strokeInsetPx))
            val bottom = (heightPx - strokeInsetPx).coerceAtLeast(top + 2f)

            val maxR = minOf(cornerRadiusPx, (bottom - top) * 0.5f, (right - left) * 0.25f).coerceAtLeast(2f)

            if (waveHeightPx <= 0.01f) {
                target.addRoundRect(left, top, right, bottom, maxR, maxR, Path.Direction.CW)
                return
            }

            val minTopCorner = minOf(maxR, 12f * density.coerceAtLeast(1f))
            val minShoulder = 4f * density.coerceAtLeast(1f)
            val clampedPeak = peakX.coerceIn(left + maxR * 0.55f, right - maxR * 0.55f)
            val leftAvail = (clampedPeak - (left + minTopCorner)).coerceAtLeast(minShoulder)
            val rightAvail = ((right - minTopCorner) - clampedPeak).coerceAtLeast(minShoulder)
            val leftHalf = minOf(waveHalfWidthPx, leftAvail, rightAvail * 1.15f)
            val rightHalf = minOf(waveHalfWidthPx, rightAvail, leftAvail * 1.15f)
            val waveStart = (clampedPeak - leftHalf).coerceAtLeast(left + 2f)
            val waveEnd = (clampedPeak + rightHalf).coerceAtMost(right - 2f)
            val peakY = (top - waveHeightPx).coerceAtLeast(strokeInsetPx + 0.5f)

            val topLeftR = minOf(maxR, (waveStart - left).coerceAtLeast(2f))
            val topRightR = minOf(maxR, (right - waveEnd).coerceAtLeast(2f))

            // Top-left corner arc -> top straight -> wave crest -> top straight -> top-right corner arc
            target.moveTo(left, top + topLeftR)
            tempArcRect.set(left, top, left + topLeftR * 2f, top + topLeftR * 2f)
            target.arcTo(tempArcRect, 180f, 90f, false)

            target.lineTo(waveStart, top)

            val c1x = waveStart + leftHalf * 0.48f
            val c2x = clampedPeak - leftHalf * 0.48f
            val c3x = clampedPeak + rightHalf * 0.48f
            val c4x = waveEnd - rightHalf * 0.48f

            target.cubicTo(c1x, top, c2x, peakY, clampedPeak, peakY)
            target.cubicTo(c3x, peakY, c4x, top, waveEnd, top)

            target.lineTo(right - topRightR, top)
            tempArcRect.set(right - topRightR * 2f, top, right, top + topRightR * 2f)
            target.arcTo(tempArcRect, 270f, 90f, false)

            // Right edge -> bottom-right arc -> bottom edge -> bottom-left arc -> close
            target.lineTo(right, bottom - maxR)
            tempArcRect.set(right - maxR * 2f, bottom - maxR * 2f, right, bottom)
            target.arcTo(tempArcRect, 0f, 90f, false)

            target.lineTo(left + maxR, bottom)
            tempArcRect.set(left, bottom - maxR * 2f, left + maxR * 2f, bottom)
            target.arcTo(tempArcRect, 90f, 90f, false)

            target.close()

            if (apexTarget != null) {
                apexTarget.moveTo(waveStart, top)
                apexTarget.cubicTo(c1x, top, c2x, peakY, clampedPeak, peakY)
                apexTarget.cubicTo(c3x, peakY, c4x, top, waveEnd, top)
            }
        }
    }
}
