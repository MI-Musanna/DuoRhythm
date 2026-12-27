package com.duorhythm.app.ui.views

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.LinearInterpolator
import com.duorhythm.app.data.local.pref.AppSettings
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Lightweight, non-blocking pure-Canvas event-driven emoji & particle micro-animation engine.
 * Auto-detaches from the host decorView upon completion to guarantee zero memory leaks.
 * Never invoke from BroadcastReceiver, NotificationHelper, WorkManager, or AppWidgetProvider.
 */
class ConfettiOverlayView(context: Context) : View(context) {

    enum class EffectType(
        val isCelebratory: Boolean,
        val isMuted: Boolean,
        val particleCount: Int,
        val durationMs: Long,
        val defaultEmojis: List<String>,
        val palette: IntArray
    ) {
        MONEY_IN(
            isCelebratory = true,
            isMuted = false,
            particleCount = 32,
            durationMs = 1100L,
            defaultEmojis = listOf("💰", "💵", "✨"),
            palette = intArrayOf(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#10B981"),
                Color.parseColor("#F59E0B")
            )
        ),
        MONEY_OUT(
            isCelebratory = false,
            isMuted = false,
            particleCount = 14,
            durationMs = 750L,
            defaultEmojis = listOf("💸", "🪙"),
            palette = intArrayOf(
                Color.parseColor("#D97706"),
                Color.parseColor("#64748B"),
                Color.parseColor("#94A3B8")
            )
        ),
        TRANSFER(
            isCelebratory = false,
            isMuted = false,
            particleCount = 12,
            durationMs = 650L,
            defaultEmojis = listOf("🔁", "➡️"),
            palette = intArrayOf(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#14B8A6")
            )
        ),
        ITEM_CREATED(
            isCelebratory = false,
            isMuted = false,
            particleCount = 14,
            durationMs = 700L,
            defaultEmojis = listOf("✨", "📌"),
            palette = intArrayOf(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#818CF8"),
                Color.parseColor("#10B981")
            )
        ),
        ITEM_COMPLETED(
            isCelebratory = true,
            isMuted = false,
            particleCount = 36,
            durationMs = 1200L,
            defaultEmojis = listOf("🎉", "✅", "⭐"),
            palette = intArrayOf(
                Color.parseColor("#10B981"),
                Color.parseColor("#38BDF8"),
                Color.parseColor("#F59E0B"),
                Color.parseColor("#A855F7")
            )
        ),
        ITEM_REMOVED(
            isCelebratory = false,
            isMuted = true,
            particleCount = 10,
            durationMs = 500L,
            defaultEmojis = listOf("🗑️"),
            palette = intArrayOf(
                Color.parseColor("#94A3B8"),
                Color.parseColor("#64748B")
            )
        ),
        WARNING(
            isCelebratory = false,
            isMuted = true,
            particleCount = 10,
            durationMs = 480L,
            defaultEmojis = listOf("⚠️"),
            palette = intArrayOf(
                Color.parseColor("#F59E0B"),
                Color.parseColor("#F87171")
            )
        )
    }

    private data class Particle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        val size: Float,
        val color: Int,
        var rotation: Float,
        val vRot: Float,
        val isCircle: Boolean,
        val emoji: String?,
        val emojiScale: Float,
        val maxAlpha: Int
    )

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 18f * density
    }
    private val particles = mutableListOf<Particle>()
    private var animator: ValueAnimator? = null
    private var currentAlpha = 255
    private var activeType: EffectType = EffectType.ITEM_COMPLETED

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun startBurst(
        originX: Float,
        originY: Float,
        type: EffectType = EffectType.ITEM_COMPLETED,
        emojiOverride: String? = null
    ) {
        activeType = type
        particles.clear()
        val count = type.particleCount
        val emojiChoices = if (!emojiOverride.isNullOrBlank()) {
            listOf(emojiOverride) + type.defaultEmojis
        } else {
            type.defaultEmojis
        }
        val emojiRatio = when (type) {
            EffectType.ITEM_REMOVED -> 0
            EffectType.WARNING -> 0
            EffectType.MONEY_IN, EffectType.ITEM_COMPLETED -> 4
            else -> 3
        }
        val gravity = when (type) {
            EffectType.MONEY_IN, EffectType.ITEM_COMPLETED -> 0.38f * density
            EffectType.MONEY_OUT -> 0.16f * density
            EffectType.TRANSFER -> 0.0f
            EffectType.ITEM_CREATED -> 0.20f * density
            EffectType.ITEM_REMOVED -> 0.12f * density
            EffectType.WARNING -> 0.05f * density
        }
        val drag = when (type) {
            EffectType.TRANSFER -> 0.965f
            EffectType.ITEM_REMOVED, EffectType.WARNING -> 0.94f
            else -> 0.985f
        }

        for (i in 0 until count) {
            var vx: Float
            var vy: Float
            var startX = originX
            var startY = originY
            var maxAlpha = 255
            var size = Random.nextFloat() * (4f * density) + (3.5f * density)

            when (type) {
                EffectType.MONEY_IN, EffectType.ITEM_COMPLETED -> {
                    val angle = Random.nextDouble(-Math.PI * 0.90, -Math.PI * 0.10)
                    val speed = Random.nextFloat() * (10.5f * density) + (5.2f * density)
                    startX += Random.nextFloat() * (28f * density) - (14f * density)
                    vx = (cos(angle) * speed).toFloat()
                    vy = (sin(angle) * speed).toFloat()
                }
                EffectType.MONEY_OUT -> {
                    val spreadX = Random.nextFloat() * (44f * density) - (22f * density)
                    startX += spreadX
                    startY -= (18f * density)
                    vx = Random.nextFloat() * (3.2f * density) - (1.6f * density)
                    vy = Random.nextFloat() * (3.0f * density) + (2.0f * density)
                    maxAlpha = 215
                    size = Random.nextFloat() * (3.0f * density) + (2.8f * density)
                }
                EffectType.TRANSFER -> {
                    startX -= (48f * density)
                    startY += Random.nextFloat() * (28f * density) - (14f * density)
                    vx = Random.nextFloat() * (5.0f * density) + (5.2f * density)
                    vy = Random.nextFloat() * (1.8f * density) - (0.9f * density)
                    maxAlpha = 230
                    size = Random.nextFloat() * (3.0f * density) + (2.6f * density)
                }
                EffectType.ITEM_CREATED -> {
                    val angle = Random.nextDouble(-Math.PI, Math.PI)
                    val speed = Random.nextFloat() * (5.8f * density) + (2.8f * density)
                    vx = (cos(angle) * speed).toFloat()
                    vy = (sin(angle) * speed).toFloat() - (1.5f * density)
                    maxAlpha = 235
                    size = Random.nextFloat() * (3.2f * density) + (2.8f * density)
                }
                EffectType.ITEM_REMOVED -> {
                    startX += Random.nextFloat() * (36f * density) - (18f * density)
                    vx = Random.nextFloat() * (1.8f * density) - (0.9f * density)
                    vy = Random.nextFloat() * (1.8f * density) + (1.0f * density)
                    maxAlpha = 140
                    size = Random.nextFloat() * (2.6f * density) + (2.2f * density)
                }
                EffectType.WARNING -> {
                    val angle = Random.nextDouble(-Math.PI, Math.PI)
                    val speed = Random.nextFloat() * (2.6f * density) + (1.4f * density)
                    vx = (cos(angle) * speed).toFloat()
                    vy = (sin(angle) * speed).toFloat()
                    maxAlpha = 175
                    size = Random.nextFloat() * (2.8f * density) + (2.4f * density)
                }
            }

            val isEmoji = emojiRatio > 0 && (i % emojiRatio == 0)
            val chosenEmoji = if (isEmoji) {
                if (!emojiOverride.isNullOrBlank() && i == 0) emojiOverride
                else emojiChoices[i % emojiChoices.size]
            } else {
                null
            }

            particles.add(
                Particle(
                    x = startX,
                    y = startY,
                    vx = vx,
                    vy = vy,
                    size = size,
                    color = type.palette[i % type.palette.size],
                    rotation = Random.nextFloat() * 360f,
                    vRot = if (type.isMuted) 0f else Random.nextFloat() * 12f - 6f,
                    isCircle = type.isMuted || type == EffectType.MONEY_OUT || (i % 2 == 0),
                    emoji = chosenEmoji,
                    emojiScale = 0.85f + Random.nextFloat() * 0.35f,
                    maxAlpha = maxAlpha
                )
            )
        }

        val fadeStart = if (type.isMuted) 0.35f else 0.65f
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = type.durationMs
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val frac = anim.animatedFraction
                currentAlpha = if (frac > fadeStart) {
                    (((1f - frac) / (1f - fadeStart)) * 255f).toInt().coerceIn(0, 255)
                } else {
                    255
                }
                for (p in particles) {
                    p.x += p.vx
                    p.y += p.vy
                    p.vy += gravity
                    p.vx *= drag
                    p.rotation += p.vRot
                }
                invalidate()
                if (frac >= 1f) {
                    (parent as? ViewGroup)?.removeView(this@ConfettiOverlayView)
                }
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val alphaRatio = currentAlpha / 255f
        for (p in particles) {
            val effectiveAlpha = (p.maxAlpha * alphaRatio).toInt().coerceIn(0, 255)
            if (effectiveAlpha <= 0) continue

            if (p.emoji != null) {
                textPaint.alpha = effectiveAlpha
                textPaint.textSize = (18f * density) * p.emojiScale
                canvas.save()
                canvas.translate(p.x, p.y)
                if (!activeType.isMuted && activeType != EffectType.TRANSFER) {
                    canvas.rotate(p.rotation * 0.25f)
                }
                try {
                    canvas.drawText(p.emoji, 0f, textPaint.textSize * 0.35f, textPaint)
                } catch (_: Throwable) {
                    paint.color = p.color
                    paint.alpha = effectiveAlpha
                    canvas.drawCircle(0f, 0f, p.size * 0.6f, paint)
                }
                canvas.restore()
            } else {
                paint.color = p.color
                paint.alpha = effectiveAlpha
                canvas.save()
                canvas.translate(p.x, p.y)
                canvas.rotate(p.rotation)
                if (p.isCircle) {
                    canvas.drawCircle(0f, 0f, p.size * 0.55f, paint)
                } else {
                    canvas.drawRect(-p.size * 0.6f, -p.size * 0.35f, p.size * 0.6f, p.size * 0.35f, paint)
                }
                canvas.restore()
            }
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    companion object {
        private const val DEBOUNCE_MS = 300L
        private val lastEmitByType = ConcurrentHashMap<EffectType, Long>()
        @Volatile
        private var lastBurstTime = 0L

        internal fun resetDebounceTimerForTesting() {
            lastBurstTime = 0L
            lastEmitByType.clear()
        }

        internal fun getLastBurstTimeForTesting(): Long = lastBurstTime

        fun shouldEmit(context: Context?): Boolean {
            val ctx = context ?: return false
            return try {
                if (!AppSettings.isVisualEffectsEnabled(ctx)) return false
                val scale = Settings.Global.getFloat(
                    ctx.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                )
                scale > 0f
            } catch (_: Throwable) {
                false
            }
        }

        private fun resolveActivity(context: Context?): Activity? {
            var ctx = context
            while (ctx is ContextWrapper) {
                if (ctx is Activity) return ctx
                ctx = ctx.baseContext
            }
            return ctx as? Activity
        }

        @JvmStatic
        @JvmOverloads
        fun emit(
            activity: Activity?,
            type: EffectType,
            emojiOverride: String? = null,
            targetWindow: Window? = null
        ): Boolean {
            val act = activity ?: return false
            if (act.isFinishing || act.isDestroyed) return false
            if (!shouldEmit(act)) return false

            val decor = (targetWindow?.decorView ?: act.window?.decorView) as? ViewGroup ?: return false
            val now = System.currentTimeMillis()
            val prev = lastEmitByType[type] ?: 0L
            if (now - prev < DEBOUNCE_MS) return false
            lastEmitByType[type] = now
            lastBurstTime = now

            act.runOnUiThread {
                try {
                    if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                    for (i in decor.childCount - 1 downTo 0) {
                        val child = decor.getChildAt(i)
                        if (child is ConfettiOverlayView) {
                            decor.removeViewAt(i)
                        }
                    }
                    val overlay = ConfettiOverlayView(act).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        elevation = 40f * act.resources.displayMetrics.density
                    }
                    decor.addView(overlay)
                    val cx = (decor.width.takeIf { it > 0 } ?: act.resources.displayMetrics.widthPixels) * 0.5f
                    val cy = (decor.height.takeIf { it > 0 } ?: act.resources.displayMetrics.heightPixels) * 0.42f
                    overlay.startBurst(cx, cy, type, emojiOverride)
                } catch (_: Throwable) {
                }
            }
            return true
        }

        @JvmStatic
        @JvmOverloads
        fun emit(
            anchorView: View?,
            type: EffectType,
            emojiOverride: String? = null,
            targetWindow: Window? = null
        ): Boolean {
            val view = anchorView ?: return false
            val act = resolveActivity(view.context) ?: return false
            return emit(act, type, emojiOverride, targetWindow)
        }

        @JvmStatic
        @JvmOverloads
        fun emit(
            context: Context?,
            type: EffectType,
            emojiOverride: String? = null,
            targetWindow: Window? = null
        ): Boolean {
            val act = resolveActivity(context) ?: return false
            return emit(act, type, emojiOverride, targetWindow)
        }

        // Backward-compatible legacy signatures delegating to emit(...)
        fun burst(context: Context?) {
            emit(context, EffectType.ITEM_COMPLETED)
        }

        fun burst(activity: Activity?) {
            emit(activity, EffectType.ITEM_COMPLETED)
        }
    }
}
