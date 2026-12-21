package com.bacon.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

/**
 * One UI style switch drawn by hand: a rounded track whose colour eases between
 * off and on, with a white thumb that slides on a light spring. 52×44dp touch
 * target, 48×28dp visual track.
 */
class ToggleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onCheckedChanged(view: ToggleView, checked: Boolean)
    }

    var listener: Listener? = null

    private var checked = false
    private var fraction = 0f
    private val spring = Spring(0f, 0f, stiffness = 620f, damping = 0.84f)
    private var running = false
    private var lastFrameNanos = 0L
    private val choreographer = Choreographer.getInstance()
    private val frameCallback: Choreographer.FrameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        val dt = if (lastFrameNanos == 0L) 1f / 60f else ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat()
        lastFrameNanos = frameTimeNanos
        if (spring.step(dt.coerceIn(0.001f, 0.05f), 0.0008f, 0.004f)) {
            fraction = spring.value.coerceIn(0f, 1f)
            invalidate()
            choreographer.postFrameCallback(frameCallback)
        } else {
            fraction = spring.target.coerceIn(0f, 1f)
            running = false
            lastFrameNanos = 0L
            invalidate()
        }
    }

    private var trackOn = 0xFF2F6BFF.toInt()
    private var trackOff = 0xFFC9CED8.toInt()
    private var thumbColor = 0xFFFFFFFF.toInt()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
    }

    fun applyColors(colors: AppColors) {
        trackOn = colors.switchTrackOn
        trackOff = colors.switchTrackOff
        thumbColor = colors.switchThumbOn
        invalidate()
    }

    fun setChecked(value: Boolean, animate: Boolean = false) {
        if (checked == value && (animate || fraction == (if (value) 1f else 0f))) {
            checked = value
            return
        }
        checked = value
        val target = if (value) 1f else 0f
        if (!animate || !isLaidOut) {
            stopLoop()
            spring.snap(target)
            fraction = target
            invalidate()
        } else {
            spring.value = fraction
            spring.target = target
            spring.velocity = 0f
            startLoop()
        }
    }

    fun isChecked(): Boolean = checked

    private fun startLoop() {
        if (!running) {
            running = true
            lastFrameNanos = 0L
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun stopLoop() {
        if (running) {
            choreographer.removeFrameCallback(frameCallback)
            running = false
        }
        lastFrameNanos = 0L
    }

    override fun performClick(): Boolean {
        super.performClick()
        setChecked(!checked, animate = true)
        listener?.onCheckedChanged(this, checked)
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = resources.displayMetrics.density
        val desiredW = (52f * d + 0.5f).toInt()
        val desiredH = (44f * d + 0.5f).toInt()
        setMeasuredDimension(resolveSize(desiredW, widthMeasureSpec), resolveSize(desiredH, heightMeasureSpec))
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = checked
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val trackW = 48f * d
        val trackH = 28f * d
        val left = (w - trackW) / 2f
        val top = (h - trackH) / 2f
        val right = left + trackW
        val bottom = top + trackH
        val radius = trackH / 2f

        val f = fraction.coerceIn(0f, 1f)
        trackPaint.color = blendColors(trackOff, trackOn, f)
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, trackPaint)

        val thumbR = 11f * d
        val inset = 3f * d
        val minX = left + inset + thumbR
        val maxX = right - inset - thumbR
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val visual = if (rtl) 1f - f else f
        val cx = lerp(minX, maxX, visual)
        val cy = top + trackH / 2f

        thumbShadowPaint.color = 0x30000000
        canvas.drawCircle(cx, cy + 0.8f * d, thumbR + 0.4f * d, thumbShadowPaint)
        thumbPaint.color = thumbColor
        canvas.drawCircle(cx, cy, thumbR, thumbPaint)
    }
}
