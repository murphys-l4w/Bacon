package com.bacon.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import com.bacon.launcher.Prefs
import com.bacon.launcher.model.IconCache
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * The signature opening animation, drawn with plain Canvas primitives in a single
 * Choreographer loop:
 *
 *  1. Lift   – the squircle icon springs up and grows while the home dims.
 *  2. Bloom  – a colour-matched sheet grows out of the icon's exact bounds,
 *              morphing its squircle corners away into a full-screen gradient.
 *  3. Sheen  – a soft light band sweeps across the sheet and a few specks drift out.
 *  4. Hold   – the sheet stays painted while the real app window scales up above it
 *              (or, in Cinematic mode, until the overlay is ready to fade away).
 *
 * The same view runs inside the launcher window (One UI Bloom) and inside a
 * SYSTEM_ALERT_WINDOW overlay (Cinematic overlay).
 */
class BloomView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    interface Listener {
        /** Start the target activity now; the sheet is mostly covering the screen. */
        fun onBloomTrigger()

        /** The sheet now covers the whole view. */
        fun onBloomExpanded()
    }

    var listener: Listener? = null

    private enum class Phase { IDLE, EXPANDING, HOLDING, FADING }

    private var phase = Phase.IDLE
    private val choreographer = Choreographer.getInstance()
    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos -> doFrame(frameTimeNanos) }
    private var loopScheduled = false

    private var startNanos = 0L
    private var fadeStartNanos = 0L
    private var elapsedMs = 0f
    private var fadeAlpha = 1f
    private var fadeDurationMs = 200f
    private var onFadeEnd: (() -> Unit)? = null

    // Timeline (already multiplied by speed + system animator scale).
    private var liftMs = 125f
    private var delayMs = 60f
    private var bloomMs = 360f
    private var holdFadeMs = 200f
    private var triggerAtMs = 340f
    private var totalExpandMs = 545f
    private var triggerFraction = 0.58f
    private var particleCount = 10
    private var animatorScale = 1f

    private var bloomT = 0f
    private var bloomEase = 0f
    private var triggered = false
    private var expanded = false

    private var icon: Bitmap? = null
    private var palette = ColorUtil.palette(0xFF4C8DFF.toInt())
    private var origin = RectF()
    private var originCenterX = 0f
    private var originCenterY = 0f
    private var iconSide = 1f

    // Reusable drawing objects – no allocations in onDraw.
    private val sheetPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val scrimPaint = Paint()
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheetPath = Path()
    private val sheetRect = RectF()
    private val iconDst = RectF()
    private val shadowRect = RectF()
    private val sheenMatrix = Matrix()
    private var sheenShader: LinearGradient? = null
    private var shaderW = 0
    private var shaderH = 0
    private var shaderAnchorKey = 0

    private val particleAngle = FloatArray(16)
    private val particleDistance = FloatArray(16)
    private val particleRadius = FloatArray(16)

    val isActive: Boolean get() = phase != Phase.IDLE
    val isExpanded: Boolean get() = expanded

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /**
     * @param icon cached icon (raw squircle bitmap + palette)
     * @param iconRect visual icon bounds in this view's coordinate space
     * @param style Prefs.LAUNCH_*
     * @param speedFactor Motion.speedFactor(...)
     * @param animatorScale system animator duration scale (non-zero)
     */
    fun start(
        icon: IconCache.Icon,
        iconRect: RectF,
        style: Int,
        speedFactor: Float,
        animatorScale: Float,
    ) {
        this.icon = icon.icon
        this.palette = icon.palette
        this.origin.set(iconRect)
        this.originCenterX = iconRect.centerX()
        this.originCenterY = iconRect.centerY()
        this.iconSide = iconRect.width().coerceAtLeast(1f)
        this.animatorScale = animatorScale.coerceAtLeast(0.05f)
        val scale = speedFactor * this.animatorScale

        var baseLift = 125f
        var baseDelay = 60f
        var baseBloom = 360f
        var baseFade = 200f
        var particles = 10
        var trig = 0.58f
        when (style) {
            Prefs.LAUNCH_QUICK -> {
                baseLift = 70f; baseDelay = 18f; baseBloom = 215f; baseFade = 120f; particles = 0; trig = 0.55f
            }
            Prefs.LAUNCH_CINEMATIC -> {
                baseLift = 135f; baseDelay = 65f; baseBloom = 420f; baseFade = 250f; particles = 12; trig = 0.58f
            }
        }
        liftMs = baseLift * scale
        delayMs = baseDelay * scale
        bloomMs = baseBloom * scale
        holdFadeMs = baseFade
        triggerFraction = trig
        totalExpandMs = liftMs + delayMs + bloomMs
        triggerAtMs = liftMs + delayMs + bloomMs * trig
        particleCount = particles.coerceAtMost(16)

        for (i in 0 until particleCount) {
            val h = frac((sin(i * 12.9898 + 4.1) * 43758.5453).toFloat())
            val h2 = frac((sin(i * 7.233 + 1.7) * 24634.6345).toFloat())
            val h3 = frac((sin(i * 3.117 + 9.2) * 15731.743).toFloat())
            particleAngle[i] = (i.toFloat() / particleCount) * (2f * PI.toFloat()) + (h - 0.5f) * 0.7f
            particleDistance[i] = iconSide * (1.15f + h2 * 1.55f)
            particleRadius[i] = iconSide * (0.016f + h3 * 0.026f)
        }

        triggerAtMs = liftMs + delayMs + bloomMs * trig
        triggered = false
        expanded = false
        bloomT = 0f
        bloomEase = 0f
        fadeAlpha = 1f
        onFadeEnd = null
        phase = Phase.EXPANDING
        startNanos = System.nanoTime()
        elapsedMs = 0f
        shaderAnchorKey = 0
        ensureLoop()
        invalidate()
    }

    /** Fades whatever is on screen and calls [onEnd] once completely transparent. */
    fun fadeOut(baseDurationMs: Float = 200f, onEnd: (() -> Unit)? = null) {
        if (phase == Phase.IDLE) {
            onEnd?.invoke()
            return
        }
        if (phase == Phase.FADING) {
            if (onEnd != null) {
                val previous = onFadeEnd
                onFadeEnd = { previous?.invoke(); onEnd() }
            }
            return
        }
        fadeDurationMs = (baseDurationMs * animatorScale).coerceAtLeast(1f)
        fadeStartNanos = System.nanoTime()
        onFadeEnd = onEnd
        phase = Phase.FADING
        ensureLoop()
    }

    fun reset() {
        if (loopScheduled) {
            choreographer.removeFrameCallback(frameCallback)
            loopScheduled = false
        }
        phase = Phase.IDLE
        triggered = false
        expanded = false
        fadeAlpha = 0f
        onFadeEnd = null
        invalidate()
    }

    private fun ensureLoop() {
        if (!loopScheduled) {
            loopScheduled = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun doFrame(frameTimeNanos: Long) {
        loopScheduled = false
        if (phase == Phase.IDLE) return

        when (phase) {
            Phase.EXPANDING, Phase.HOLDING -> {
                elapsedMs = ((frameTimeNanos - startNanos) / 1_000_000.0).toFloat().coerceAtLeast(0f)
                val raw = ((elapsedMs - liftMs - delayMs) / bloomMs).coerceIn(0f, 1f)
                bloomT = raw
                bloomEase = emphasizeOut(raw)
                if (!triggered && elapsedMs >= triggerAtMs) {
                    triggered = true
                    listener?.onBloomTrigger()
                    // The listener may have cancelled the animation (launch failure).
                    if (phase == Phase.IDLE) return
                }
                if (raw >= 1f) {
                    if (!expanded) {
                        expanded = true
                        phase = Phase.HOLDING
                        ensureLoop()
                        invalidate()
                        listener?.onBloomExpanded()
                        if (phase == Phase.EXPANDING || phase == Phase.HOLDING) {
                            invalidate()
                        }
                    }
                    return
                }
                ensureLoop()
                invalidate()
            }
            Phase.FADING -> {
                val t = ((frameTimeNanos - fadeStartNanos) / 1_000_000.0 / fadeDurationMs).toFloat().coerceIn(0f, 1f)
                fadeAlpha = 1f - easeOutCubic(t)
                if (t >= 1f) {
                    phase = Phase.IDLE
                    fadeAlpha = 0f
                    invalidate()
                    val end = onFadeEnd
                    onFadeEnd = null
                    end?.invoke()
                    return
                }
                ensureLoop()
                invalidate()
            }
            Phase.IDLE -> Unit
        }
    }

    override fun onDetachedFromWindow() {
        if (loopScheduled) {
            choreographer.removeFrameCallback(frameCallback)
            loopScheduled = false
        }
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = isActive

    private fun ensureShaders(w: Int, h: Int) {
        val anchor = (originCenterX * 31f + originCenterY * 17f + palette.base * 1f).toInt()
        if (shaderW == w && shaderH == h && shaderAnchorKey == anchor && sheenShader != null) return
        shaderW = w
        shaderH = h
        shaderAnchorKey = anchor
        val wf = w.toFloat().coerceAtLeast(1f)
        val hf = h.toFloat().coerceAtLeast(1f)
        sheetPaint.shader = LinearGradient(
            0f, 0f, wf, hf,
            intArrayOf(palette.light, palette.base, palette.deep),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        val bigR = max(wf, hf) * 0.9f
        glowPaint.shader = RadialGradient(
            originCenterX, originCenterY, bigR,
            intArrayOf(Color.argb(128, 255, 255, 255), Color.argb(36, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP,
        )
        haloPaint.shader = RadialGradient(
            originCenterX, originCenterY, iconSide * 2.2f,
            intArrayOf(Color.argb(150, 255, 255, 255), Color.argb(44, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        shadowPaint.shader = RadialGradient(
            originCenterX, originCenterY + iconSide * 0.10f, iconSide * 0.95f,
            intArrayOf(Color.argb(90, 0, 0, 0), Color.argb(20, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        val sheen = LinearGradient(
            0f, 0f, max(wf * 0.36f, 220f), 0f,
            intArrayOf(Color.TRANSPARENT, Color.argb(78, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        sheenShader = sheen
        sheenPaint.shader = sheen
    }

    override fun onDraw(canvas: Canvas) {
        if (phase == Phase.IDLE) return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        valueOf(Unit)
        ensureShaders(w, h)

        // Recompute elapsed at draw time so the very first frame is never stale.
        elapsedMs = ((System.nanoTime() - startNanos) / 1_000_000.0).toFloat().coerceAtLeast(0f)
        if (phase == Phase.FADING) {
            val t = ((System.nanoTime() - fadeStartNanos) / 1_000_000.0 / fadeDurationMs).toFloat().coerceIn(0f, 1f)
            fadeAlpha = 1f - easeOutCubic(t)
        } else if (phase == Phase.EXPANDING) {
            val raw = ((elapsedMs - liftMs - delayMs) / bloomMs).coerceIn(0f, 1f)
            bloomT = raw
            bloomEase = emphasizeOut(raw)
        }

        val wf = w.toFloat()
        val hf = h.toFloat()
        val p = bloomEase
        val alpha = fadeAlpha.coerceIn(0f, 1f)
        if (alpha <= 0f) return

        // 1. Dim whatever is behind while the icon lifts.
        val dim = 0.46f * smoothStep(0f, 0.16f, p) * (1f - 0.45f * p)
        if (dim > 0.004f) {
            scrimPaint.color = Color.argb((dim * alpha * 255f).toInt().coerceIn(0, 255), 6, 10, 18)
            canvas.drawRect(0f, 0f, wf, hf, scrimPaint)
        }

        val liftT = (elapsedMs / liftMs).coerceIn(0f, 1f)
        val lift = 1f + 0.16f * easeOutBack(liftT) + 0.10f * p
        val driftY = -iconSide * 0.045f * easeOutCubic(liftT)

        // 2. Halo behind the lifted icon.
        val haloAlpha = (0.55f * smoothStep(0f, 0.25f, liftT) * (1f - smoothStep(0.25f, 0.7f, p)) * alpha * 255f).toInt()
        if (haloAlpha > 1) {
            haloPaint.alpha = haloAlpha.coerceIn(0, 255)
            canvas.drawCircle(originCenterX, originCenterY + driftY, iconSide * 2.2f * lift, haloPaint)
        }

        // 3. The bloom sheet, morphing from the icon bounds into the full screen.
        if (p > 0.002f) {
            val currentHalf = iconSide * lift * 0.5f
            val curL = originCenterX - currentHalf
            val curT = originCenterY + driftY - currentHalf
            val curR = originCenterX + currentHalf
            val curB = originCenterY + driftY + currentHalf
            sheetRect.set(
                lerp(curL, 0f, p),
                lerp(curT, 0f, p),
                lerp(curR, wf, p),
                lerp(curB, hf, p),
            )
            val corner = lerp(iconSide * lift * 0.26f, 0f, smoothStep(0f, 1f, p).coerceAtMost(1f) * 0.96f + p * 0.04f)
            sheetPath.rewind()
            sheetPath.addRoundRect(sheetRect, corner, corner, Path.Direction.CW)

            sheetPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawPath(sheetPath, sheetPaint)

            // Inner light bloom that marks where the app icon became the sheet.
            canvas.save()
            canvas.clipPath(sheetPath)
            glowPaint.alpha = ((0.30f + 0.35f * p) * alpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawCircle(originCenterX, originCenterY + driftY, max(wf, hf) * 0.9f, glowPaint)

            // A soft diagonal sheen sweeps once across the sheet.
            val sheenT = ((p - 0.10f) / 0.72f).coerceIn(0f, 1f)
            val sheenAlpha = smoothStep(0f, 0.18f, sheenT) * (1f - smoothStep(0.72f, 1f, sheenT))
            if (sheenAlpha > 0.01f && sheenShader != null) {
                val travel = lerp(-wf * 0.55f, wf * 1.15f, sheenT)
                sheenMatrix.reset()
                sheenMatrix.setTranslate(travel, 0f)
                sheenMatrix.postRotate(-24f, wf * 0.5f, hf * 0.5f)
                sheenShader?.setLocalMatrix(sheenMatrix)
                sheenPaint.alpha = (sheenAlpha * alpha * 255f).toInt().coerceIn(0, 255)
                canvas.drawRect(-wf, -hf, wf * 2f, hf * 2f, sheenPaint)
            }
            canvas.restore()

            // Living squircle edge while the sheet is still rounded.
            if (corner > 1.5f) {
                edgePaint.color = Color.argb((0.34f * alpha * 255f).toInt().coerceIn(0, 255), 255, 255, 255)
                edgePaint.strokeWidth = 2f * resources.displayMetrics.density
                canvas.drawPath(sheetPath, edgePaint)
            }
        }

        // 4. The original icon lifts, grows and hands over to the sheet.
        val iconAlpha = (1f - smoothStep(0.04f, 0.40f, p)) * alpha
        val bmp = icon
        if (bmp != null && iconAlpha > 0.01f) {
            val half = iconSide * lift * 0.5f
            // Soft contact shadow underneath so the icon feels raised off the home screen.
            canvas.drawOval(
                originCenterX - half * 1.02f,
                originCenterY + driftY - half * 0.86f,
                originCenterX + half * 1.02f,
                originCenterY + driftY + half * 1.16f,
                shadowPaint.apply { this.alpha = (iconAlpha * 255f).toInt().coerceIn(0, 255) },
            )
            iconDst.set(
                originCenterX - half,
                originCenterY + driftY - half,
                originCenterX + half,
                originCenterY + driftY + half,
            )
            iconPaint.alpha = (iconAlpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawBitmap(bmp, null, iconDst, iconPaint)
        }

        // 5. A handful of deterministic sparkles drift out as the sheet opens.
        if (particleCount > 0 && p > 0.03f && alpha > 0.01f) {
            val pt = ((elapsedMs - (liftMs + delayMs + bloomMs * 0.10f)) / (bloomMs * 0.72f)).coerceIn(0f, 1f)
            if (pt > 0f && pt < 1f) {
                val fadeOut = (1f - pt) * (1f - pt)
                val ease = easeOutCubic(pt)
                for (i in 0 until particleCount) {
                    val angle = particleAngle[i]
                    val dist = iconSide * 0.55f + particleDistance[i] * ease
                    val px = originCenterX + cos(angle) * dist
                    val py = originCenterY + driftY + sin(angle) * dist * 0.92f
                    val r = particleRadius[i] * (1f - 0.55f * pt)
                    particlePaint.color = Color.argb((0.78f * fadeOut * alpha * 255f).toInt().coerceIn(0, 255), 255, 255, 255)
                    canvas.drawCircle(px, py, r, particlePaint)
                }
            }
        }
    }

    private fun frac(x: Float): Float = x - kotlin.math.floor(x)

    /** Gentle overshoot for the lift; settles exactly at 1. */
    private fun easeOutBack(t: Float): Float {
        val c1 = 1.35f
        val c3 = c1 + 1f
        val x = t.coerceIn(0f, 1f)
        val xm = x - 1f
        return 1f + c3 * xm * xm * xm + c1 * xm * xm
    }

    private fun valueOf(unit: Unit) {
        // Keeps the draw path explicit about allocations; intentionally empty.
    }
}
