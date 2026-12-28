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
import kotlin.math.roundToLong

/**
 * Custom hardware-accelerated Neon Wave bottom navigation capsule (minSdk 24 safe).
 * Draws a continuous dark rounded capsule whose top edge rises into a smooth glowing
 * cubic-Bezier wave crest over the active tab, with zero BlurMaskFilter, zero concave
 * Outline, and zero per-frame shader allocations via Matrix translation.
 */
class NeonWaveBottomNavView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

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
    private var animatedPosition = 2f
    private var hasNotifiedInitialLayout = false

    // Zero-allocation frame-stepped glide state (clamped dt via postOnAnimation)
    private var isWaveAnimating = false
    private var waveStartPos = 0f
    private var waveTargetPos = 0f
    private var waveElapsedMs = 0f
    private var waveDurationMs = 360L
    private var lastWaveFrameNs = 0L
    private val waveFrameRunnable = Runnable { onWaveFrameTick() }

    private var colorAnimator: ValueAnimator? = null
    private val argbEvaluator = ArgbEvaluator()

    var onPositionChangedListener: ((animatedPosition: Float) -> Unit)? = null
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

    fun getAnimatedPosition(): Float = animatedPosition

    fun getAccentColor(): Int = accentColor

    internal fun getAnimatedPositionForTesting(): Float = animatedPosition

    internal fun isAnimatingForTesting(): Boolean =
        isWaveAnimating || (colorAnimator?.isRunning == true)

    internal fun getWaveElapsedMsForTesting(): Float = waveElapsedMs

    internal fun getWaveDurationMsForTesting(): Long = waveDurationMs

    fun setActivePosition(position: Int, animated: Boolean = true) {
        val maxIdx = (childCount - 1).coerceAtLeast(0)
        val target = position.coerceIn(0, maxIdx)
        activePosition = target

        for (i in 0 until childCount) {
            getChildAt(i).isSelected = (i == target)
        }

        val targetF = target.toFloat()
        removeCallbacks(waveFrameRunnable)
        isWaveAnimating = false

        if (!animated || !isAnimatorScalePositive() || width <= 0 || abs(animatedPosition - targetF) < 0.001f) {
            animatedPosition = targetF
            onPositionChangedListener?.invoke(animatedPosition)
            invalidate()
            return
        }

        // Smoothly redirect from current visual position; wait for first real frame after page draw
        waveStartPos = animatedPosition
        waveTargetPos = targetF
        waveElapsedMs = 0f
        waveDurationMs = computeTravelDurationMs(targetF - waveStartPos)
        lastWaveFrameNs = 0L
        isWaveAnimating = true
        postOnAnimation(waveFrameRunnable)
    }

    private fun onWaveFrameTick() {
        if (!isWaveAnimating) return
        val nowNs = System.nanoTime()
        if (lastWaveFrameNs == 0L) {
            lastWaveFrameNs = nowNs
            // Gentle immediate launch step so frame #1 visibly starts the wave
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
        if (!isWaveAnimating) return false
        waveElapsedMs += clampFrameDtMs(rawDtMs)
        val durationF = waveDurationMs.toFloat().coerceAtLeast(1f)
        val progress = (waveElapsedMs / durationF).coerceIn(0f, 1f)
        val eased = easeInOutSine(progress)
        animatedPosition = waveStartPos + (waveTargetPos - waveStartPos) * eased

        if (progress >= 1f) {
            animatedPosition = waveTargetPos
            isWaveAnimating = false
            onPositionChangedListener?.invoke(animatedPosition)
            invalidate()
            return false
        }

        onPositionChangedListener?.invoke(animatedPosition)
        invalidate()
        return true
    }

    fun setSwipePosition(fractionalPosition: Float) {
        val maxIdx = (childCount - 1).coerceAtLeast(0).toFloat()
        removeCallbacks(waveFrameRunnable)
        isWaveAnimating = false
        animatedPosition = fractionalPosition.coerceIn(0f, maxIdx)
        onPositionChangedListener?.invoke(animatedPosition)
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
        val clampedPos = animatedPosition.coerceIn(0f, maxIdx.toFloat())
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

        val spanWide = 64f * density
        val spanMid = 44f * density
        val spanCore = 60f * density
        val apexSpan = 20f * density

        outerHaloShader = LinearGradient(
            -spanWide, 0f, spanWide, 0f,
            intArrayOf(
                withAlpha(color, 28),
                withAlpha(color, 64),
                withAlpha(color, 28)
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

        val litPerimeter = withAlpha(blendColors(quietBorderColor, color, 0.52f), 255)
        borderShader = LinearGradient(
            -spanCore, 0f, spanCore, 0f,
            intArrayOf(
                litPerimeter,
                withAlpha(color, 255),
                litPerimeter
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        borderPaint.shader = borderShader

        val apexBlend = blendColors(color, Color.WHITE, 0.35f)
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

        // Whisper-subtle crest rim depth only (no heavy moving spotlight fog)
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
            onPositionChangedListener?.invoke(animatedPosition)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val peakX = resolvePeakX(w.toFloat())
        ensureShaders(w, h, accentColor)

        // Zero-allocation horizontal translation of all cached shaders
        shaderMatrix.setTranslate(peakX, 0f)
        outerHaloShader?.setLocalMatrix(shaderMatrix)
        midHaloShader?.setLocalMatrix(shaderMatrix)
        borderShader?.setLocalMatrix(shaderMatrix)
        apexShader?.setLocalMatrix(shaderMatrix)
        sheenShader?.setLocalMatrix(shaderMatrix)

        populateWavePath(
            target = wavePath,
            apexTarget = apexPath,
            widthPx = w.toFloat(),
            heightPx = h.toFloat(),
            peakX = peakX,
            cornerRadiusPx = cornerRadiusPx,
            bodyTopPx = waveHeadroomPx,
            waveHeightPx = waveHeightPx,
            waveHalfWidthPx = waveHalfWidthPx,
            strokeInsetPx = strokeInsetPx,
            density = density
        )

        // 1. Wide outer halo
        canvas.drawPath(wavePath, outerHaloPaint)
        // 2. Mid outer halo
        canvas.drawPath(wavePath, midHaloPaint)
        // 3. Solid dark capsule fill
        canvas.drawPath(wavePath, fillPaint)
        // 4. Whisper-subtle crest rim depth clipped strictly inside the wave capsule
        canvas.save()
        canvas.clipPath(wavePath)
        canvas.drawCircle(peakX, waveHeadroomPx, 24f * density, sheenPaint)
        canvas.restore()
        // 5. Crisp perimeter outline + subtle white-mixed crest apex specular highlight
        canvas.drawPath(wavePath, borderPaint)
        canvas.drawPath(apexPath, apexHighlightPaint)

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
        private val tempArcRect = RectF()

        internal fun clampFrameDtMs(rawDtMs: Float): Float = rawDtMs.coerceIn(4f, 24f)

        internal fun easeInOutSine(t: Float): Float {
            val c = t.coerceIn(0f, 1f)
            return ((1.0 - cos(Math.PI * c)) * 0.5).toFloat()
        }

        internal fun computeTravelDurationMs(deltaTabs: Float): Long {
            val delta = abs(deltaTabs)
            if (delta < 0.001f) return 0L
            return (260f + 85f * delta).roundToLong().coerceIn(340L, 600L)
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
            density: Float = 1f
        ): Float {
            val left = strokeInsetPx.coerceAtLeast(0f)
            val right = (widthPx - strokeInsetPx).coerceAtLeast(left + 2f)
            val maxR = minOf(cornerRadiusPx, (right - left) * 0.25f).coerceAtLeast(2f)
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
         * Pure testable helper returning a closed rounded capsule contour with a smooth
         * cubic-Bezier bell crest centered at [peakX].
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
