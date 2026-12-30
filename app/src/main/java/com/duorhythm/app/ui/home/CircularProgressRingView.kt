package com.duorhythm.app.ui.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * A minimal circular progress ring with electric cyan glow and cool silver typography.
 */
class CircularProgressRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#162238")
        style = Paint.Style.FILL
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2D3E66")
        strokeWidth = 7f
        style = Paint.Style.STROKE
    }

    private val progressGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4D00F2FE")
        strokeWidth = 14f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = androidx.core.content.ContextCompat.getColor(context, com.duorhythm.app.R.color.accent_cyan_primary)
        strokeWidth = 7f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = androidx.core.content.ContextCompat.getColor(context, com.duorhythm.app.R.color.text_primary_white)
        textSize = 26f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = androidx.core.content.ContextCompat.getColor(context, com.duorhythm.app.R.color.text_secondary_slate)
        textSize = 14f
        textAlign = Paint.Align.CENTER
    }

    private val arcBounds = RectF()
    private var progressFraction = 0.65f
    private var centerPrimaryText = "65%"
    private var centerSecondaryText = "DONE"

    fun setProgress(fraction: Float, primaryText: String = "${(fraction * 100).toInt()}%", secondaryText: String = "DONE") {
        progressFraction = fraction.coerceIn(0f, 1f)
        centerPrimaryText = primaryText
        centerSecondaryText = secondaryText
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val padding = 12f
        val diameter = minOf(width, height) - padding * 2
        val left = (width - diameter) / 2f
        val top = (height - diameter) / 2f
        arcBounds.set(left, top, left + diameter, top + diameter)

        // Draw elevated background fill and track ring
        canvas.drawOval(arcBounds, fillPaint)
        canvas.drawOval(arcBounds, trackPaint)

        // Draw progress arc with electric cyan glow
        val sweepAngle = progressFraction * 360f
        if (sweepAngle > 0f) {
            canvas.drawArc(arcBounds, -90f, sweepAngle, false, progressGlowPaint)
            canvas.drawArc(arcBounds, -90f, sweepAngle, false, progressPaint)
        }

        // Center typography
        val centerX = width / 2f
        val centerY = height / 2f
        val textY = centerY - ((textPaint.descent() + textPaint.ascent()) / 2f) - 4f
        canvas.drawText(centerPrimaryText, centerX, textY, textPaint)

        val subTextY = textY + 20f
        canvas.drawText(centerSecondaryText, centerX, subTextY, subTextPaint)
    }
}
