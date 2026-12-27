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
import kotlin.math.pow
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
        val emojiRatio: Int,
        val emojiMinDp: Float,
        val emojiMaxDp: Float,
        val maxAlpha: Int,
        val fadeStart: Float,
        val defaultEmojis: List<String>,
        val palette: IntArray
    ) {
        MONEY_IN(
            isCelebratory = true,
            isMuted = false,
            particleCount = 34,
            durationMs = 1900L,
            emojiRatio = 2,
            emojiMinDp = 22f,
            emojiMaxDp = 28f,
            maxAlpha = 255,
            fadeStart = 0.65f,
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
            particleCount = 18,
            durationMs = 1400L,
            emojiRatio = 2,
            emojiMinDp = 21f,
            emojiMaxDp = 27f,
            maxAlpha = 235,
            fadeStart = 0.60f,
            defaultEmojis = listOf("💸", "🪙"),
            palette = intArrayOf(
                Color.parseColor("#D97706"),
                Color.parseColor("#94A3B8"),
                Color.parseColor("#CBD5E1")
            )
        ),
        TRANSFER(
            isCelebratory = false,
            isMuted = false,
            particleCount = 16,
            durationMs = 1350L,
            emojiRatio = 2,
            emojiMinDp = 21f,
            emojiMaxDp = 27f,
            maxAlpha = 240,
            fadeStart = 0.60f,
            defaultEmojis = listOf("🔁", "➡️"),
            palette = intArrayOf(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#14B8A6")
            )
        ),
        ITEM_CREATED(
            isCelebratory = false,
            isMuted = false,
            particleCount = 18,
            durationMs = 1350L,
            emojiRatio = 2,
            emojiMinDp = 21f,
            emojiMaxDp = 27f,
            maxAlpha = 245,
            fadeStart = 0.60f,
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
            particleCount = 38,
            durationMs = 2000L,
            emojiRatio = 2,
            emojiMinDp = 22f,
            emojiMaxDp = 28f,
            maxAlpha = 255,
            fadeStart = 0.65f,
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
            particleCount = 14,
            durationMs = 1200L,
            emojiRatio = 2,
            emojiMinDp = 22f,
            emojiMaxDp = 28f,
            maxAlpha = 225,
            fadeStart = 0.58f,
            defaultEmojis = listOf("🗑️"),
            palette = intArrayOf(
                Color.parseColor("#CBD5E1"),
                Color.parseColor("#94A3B8")
            )
        ),
        WARNING(
            isCelebratory = false,
            isMuted = true,
            particleCount = 14,
            durationMs = 1250L,
            emojiRatio = 2,
            emojiMinDp = 22f,
            emojiMaxDp = 28f,
            maxAlpha = 235,
            fadeStart = 0.58f,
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
        val emojiSizePx: Float,
        val maxAlpha: Int
    )

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 24f * density
    }
    private val particles = mutableListOf<Particle>()
    private var animator: ValueAnimator? = null
    private var currentAlpha = 255
    private var activeType: EffectType = EffectType.ITEM_COMPLETED
    private var lastFrameNs = 0L

    var effectType: EffectType = EffectType.ITEM_COMPLETED
        private set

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
        effectType = type
        particles.clear()
        val count = type.particleCount
        val emojiChoices = if (!emojiOverride.isNullOrBlank()) {
            listOf(emojiOverride) + type.defaultEmojis
        } else {
            type.defaultEmojis
        }
        val emojiRatio = type.emojiRatio
        val gravity = when (type) {
            EffectType.MONEY_IN, EffectType.ITEM_COMPLETED -> 0.14f * density
            EffectType.MONEY_OUT -> 0.06f * density
            EffectType.TRANSFER -> 0.0f
            EffectType.ITEM_CREATED -> 0.07f * density
            EffectType.ITEM_REMOVED -> 0.03f * density
            EffectType.WARNING -> 0.01f * density
        }
        val drag = when (type) {
            EffectType.TRANSFER -> 0.975f
            EffectType.ITEM_REMOVED, EffectType.WARNING -> 0.965f
            else -> 0.985f
        }

        for (i in 0 until count) {
            var vx: Float
            var vy: Float
            var startX = originX
            var startY = originY
            val maxAlpha = type.maxAlpha
            var size = Random.nextFloat() * (3.6f * density) + (3.4f * density)

            when (type) {
                EffectType.MONEY_IN, EffectType.ITEM_COMPLETED -> {
                    val angle = Random.nextDouble(-Math.PI * 0.88, -Math.PI * 0.12)
                    val speed = Random.nextFloat() * (4.6f * density) + (3.0f * density)
                    startX += Random.nextFloat() * (36f * density) - (18f * density)
                    startY += (18f * density)
                    vx = (cos(angle) * speed).toFloat()
                    vy = (sin(angle) * speed).toFloat()
                }
                EffectType.MONEY_OUT -> {
                    val spreadX = Random.nextFloat() * (56f * density) - (28f * density)
                    startX += spreadX
                    startY -= (26f * density)
                    vx = Random.nextFloat() * (2.2f * density) - (1.1f * density)
                    vy = Random.nextFloat() * (1.8f * density) + (1.2f * density)
                    size = Random.nextFloat() * (3.0f * density) + (3.0f * density)
                }
                EffectType.TRANSFER -> {
                    startX -= (68f * density)
                    startY += Random.nextFloat() * (44f * density) - (22f * density)
                    vx = Random.nextFloat() * (2.0f * density) + (2.4f * density)
                    vy = Random.nextFloat() * (0.9f * density) - (0.45f * density)
                    size = Random.nextFloat() * (3.0f * density) + (2.8f * density)
                }
                EffectType.ITEM_CREATED -> {
                    val angle = Random.nextDouble(-Math.PI, Math.PI)
                    val speed = Random.nextFloat() * (3.0f * density) + (1.8f * density)
                    vx = (cos(angle) * speed).toFloat()
                    vy = (sin(angle) * speed).toFloat() - (0.7f * density)
                    size = Random.nextFloat() * (3.2f * density) + (3.0f * density)
                }
                EffectType.ITEM_REMOVED -> {
                    startX += Random.nextFloat() * (72f * density) - (36f * density)
                    startY -= (18f * density)
                    vx = Random.nextFloat() * (1.4f * density) - (0.7f * density)
                    vy = Random.nextFloat() * (1.1f * density) + (0.65f * density)
                    size = Random.nextFloat() * (2.8f * density) + (3.0f * density)
                }
                EffectType.WARNING -> {
                    val angle = Random.nextDouble(-Math.PI, Math.PI)
                    val speed = Random.nextFloat() * (1.7f * density) + (0.9f * density)
                    vx = (cos(angle) * speed).toFloat()
                    vy = (sin(angle) * speed).toFloat()
                    size = Random.nextFloat() * (2.8f * density) + (3.0f * density)
                }
            }

            val isEmoji = emojiRatio > 0 && (i % emojiRatio == 0)
            val chosenEmoji = if (isEmoji) {
                if (!emojiOverride.isNullOrBlank() && i == 0) emojiOverride
                else emojiChoices[i % emojiChoices.size]
            } else {
                null
            }
            val emojiDp = type.emojiMinDp + Random.nextFloat() * (type.emojiMaxDp - type.emojiMinDp)

            particles.add(
                Particle(
                    x = startX,
                    y = startY,
                    vx = vx,
                    vy = vy,
                    size = size,
                    color = type.palette[i % type.palette.size],
                    rotation = Random.nextFloat() * 360f,
                    vRot = if (type.isMuted) 0f else Random.nextFloat() * 8f - 4f,
                    isCircle = type.isMuted || type == EffectType.MONEY_OUT || (i % 2 == 0),
                    emoji = chosenEmoji,
                    emojiSizePx = emojiDp * density,
                    maxAlpha = maxAlpha
                )
            )
        }

        val fadeStart = type.fadeStart
        lastFrameNs = System.nanoTime()
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = type.durationMs
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val nowNs = System.nanoTime()
                val dtScale = computeDtScale(nowNs - lastFrameNs)
                lastFrameNs = nowNs

                val frac = anim.animatedFraction
                currentAlpha = if (frac > fadeStart) {
                    (((1f - frac) / (1f - fadeStart)) * 255f).toInt().coerceIn(0, 255)
                } else {
                    255
                }
                val dragFactor = drag.toDouble().pow(dtScale.toDouble()).toFloat()
                for (p in particles) {
                    p.x += p.vx * dtScale
                    p.y += p.vy * dtScale
                    p.vy += gravity * dtScale
                    p.vx *= dragFactor
                    p.rotation += p.vRot * dtScale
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
                textPaint.textSize = p.emojiSizePx
                canvas.save()
                canvas.translate(p.x, p.y)
                if (!activeType.isMuted && activeType != EffectType.TRANSFER) {
                    canvas.rotate(p.rotation * 0.18f)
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
        private const val MAX_CONCURRENT_OVERLAYS = 3
        private const val PENDING_EXPIRY_MS = 5000L
        private const val KEY_PENDING_TYPE = "pending_fx_type"
        private const val KEY_PENDING_EMOJI = "pending_fx_emoji"
        private const val KEY_PENDING_TIME = "pending_fx_time_ms"
        private const val REFERENCE_FRAME_NS = 16_666_667f

        private val lastEmitByType = ConcurrentHashMap<EffectType, Long>()
        @Volatile
        private var lastBurstTime = 0L

        internal fun resetDebounceTimerForTesting() {
            lastBurstTime = 0L
            lastEmitByType.clear()
        }

        internal fun getLastBurstTimeForTesting(): Long = lastBurstTime

        internal fun computeDtScale(elapsedNs: Long): Float {
            return (elapsedNs / REFERENCE_FRAME_NS).coerceIn(0.25f, 3.0f)
        }

        fun schedulePending(
            context: Context?,
            type: EffectType,
            emojiOverride: String? = null,
            nowMs: Long = System.currentTimeMillis()
        ) {
            val ctx = context?.applicationContext ?: context ?: return
            try {
                ctx.getSharedPreferences(AppSettings.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PENDING_TYPE, type.name)
                    .putString(KEY_PENDING_EMOJI, emojiOverride)
                    .putLong(KEY_PENDING_TIME, nowMs)
                    .commit()
            } catch (_: Throwable) {
            }
        }

        internal fun takePendingForTesting(
            context: Context,
            nowMs: Long = System.currentTimeMillis()
        ): Pair<EffectType, String?>? {
            val prefs = context.getSharedPreferences(AppSettings.PREFS_NAME, Context.MODE_PRIVATE)
            val typeName = prefs.getString(KEY_PENDING_TYPE, null) ?: return null
            val emoji = prefs.getString(KEY_PENDING_EMOJI, null)
            val timeMs = prefs.getLong(KEY_PENDING_TIME, 0L)
            prefs.edit()
                .remove(KEY_PENDING_TYPE)
                .remove(KEY_PENDING_EMOJI)
                .remove(KEY_PENDING_TIME)
                .commit()
            if (nowMs - timeMs > PENDING_EXPIRY_MS || nowMs < timeMs) return null
            val type = try {
                EffectType.valueOf(typeName)
            } catch (_: Exception) {
                return null
            }
            return type to emoji
        }

        fun consumePending(activity: Activity?): Boolean {
            val act = activity ?: return false
            if (act.isFinishing || act.isDestroyed) return false
            val pending = try {
                takePendingForTesting(act)
            } catch (_: Throwable) {
                null
            } ?: return false
            return emit(act, pending.first, pending.second, targetWindow = null)
        }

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
                    // Only replace prior overlays of the SAME effectType so distinct rapid effects layer cleanly
                    for (i in decor.childCount - 1 downTo 0) {
                        val child = decor.getChildAt(i)
                        if (child is ConfettiOverlayView && child.effectType == type) {
                            decor.removeViewAt(i)
                        }
                    }
                    // Cap total concurrent overlays at MAX_CONCURRENT_OVERLAYS (drop oldest)
                    val existingOverlays = mutableListOf<ConfettiOverlayView>()
                    for (i in 0 until decor.childCount) {
                        val child = decor.getChildAt(i)
                        if (child is ConfettiOverlayView) existingOverlays.add(child)
                    }
                    while (existingOverlays.size >= MAX_CONCURRENT_OVERLAYS) {
                        val oldest = existingOverlays.removeAt(0)
                        decor.removeView(oldest)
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
