package com.bacon.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One UI style segmented control: a pill-shaped track with an animated white thumb
 * that slides between options on a spring. Used for launch style, speed and theme.
 */
class SegmentedControlView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onSelected(index: Int)
    }

    var listener: Listener? = null

    private var labels: List<String> = emptyList()
    private var selected = 0
    private var colors: AppColors = Palette.appColors(false)
    private var thumbFraction = 0f
    private var pressed = false

    private val spring = Spring(0f, 0f, stiffness = 520f, damping = 0.86f)
    private var running = false
    private var lastFrameNanos = 0L
    private val choreographer = Choreographer.getInstance()
    private val frameCallback: Choreographer.FrameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        val dt = if (lastFrameNanos == 0L) 1f / 60f else ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat()
        lastFrameNanos = frameTimeNanos
        if (spring.step(dt.coerceIn(0.001f, 0.05f), 0.0006f, 0.004f)) {
            thumbFraction = spring.value
            invalidate()
            choreographer.postFrameCallback(frameCallback)
        } else {
            thumbFraction = spring.target
            running = false
            lastFrameNanos = 0L
            invalidate()
        }
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
    }

    fun setItems(newLabels: List<String>, selectedIndex: Int, notify: Boolean = false) {
        labels = newLabels
        val clamped = selectedIndex.coerceIn(0, (newLabels.size - 1).coerceAtLeast(0))
        selected = clamped
        stopLoop()
        spring.snap(clamped.toFloat())
        thumbFraction = clamped.toFloat()
        updateContentDescription()
        invalidate()
        if (notify) listener?.onSelected(clamped)
    }

    fun setSelected(index: Int, animate: Boolean = true) {
        if (labels.isEmpty()) return
        val clamped = index.coerceIn(0, labels.size - 1)
        if (clamped == selected && (spring.target == clamped.toFloat())) return
        selected = clamped
        updateContentDescription()
        if (animate && isLaidOut) {
            spring.value = thumbFraction
            spring.target = clamped.toFloat()
            spring.velocity = 0f
            startLoop()
        } else {
            stopLoop()
            spring.snap(clamped.toFloat())
            thumbFraction = clamped.toFloat()
            invalidate()
        }
    }

    fun applyColors(colors: AppColors) {
        this.colors = colors
        textPaint.typeface = context.sans()
        invalidate()
    }

    private fun updateContentDescription() {
        contentDescription = if (selected in labels.indices) labels[selected] else null
    }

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

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.TabWidget"
        info.isScrollable = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredH = dp(46).toInt()
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) dp(300).toInt() else MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (labels.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val inside = event.x >= 0f && event.x <= width && event.y >= 0f && event.y <= height
                if (inside != pressed) {
                    pressed = inside
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                pressed = false
                invalidate()
                if (event.x >= 0f && event.x <= width && event.y >= 0f && event.y <= height) {
                    val index = ((event.x / width) * labels.size).toInt().coerceIn(0, labels.size - 1)
                    performClick()
                    if (index != selected) {
                        setSelected(index, animate = true)
                        listener?.onSelected(index)
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || labels.isEmpty()) return
        val d = resources.displayMetrics.density
        val count = labels.size
        val inset = 2f * d
        val radius = (h - inset * 2f) / 2f
        trackPaint.color = colors.segmentTrack
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, radius, radius, trackPaint)

        val segW = (w - inset * 2f) / count
        val thumbPad = 3f * d
        val f = thumbFraction.coerceIn(0f, (count - 1).toFloat())
        val thumbLeft = inset + f * segW + thumbPad
        val thumbRight = inset + (f + 1f) * segW - thumbPad
        val thumbTop = inset + thumbPad
        val thumbBottom = h - inset - thumbPad
        val thumbRadius = (thumbBottom - thumbTop) / 2f
        thumbShadowPaint.color = if (colors.dark) 0x33000000 else 0x16000000
        canvas.drawRoundRect(thumbLeft, thumbTop + d, thumbRight, thumbBottom + d, thumbRadius, thumbRadius, thumbShadowPaint)
        thumbPaint.color = if (pressed) blendColors(colors.segmentThumb, colors.textPrimary, 0.05f) else colors.segmentThumb
        canvas.drawRoundRect(thumbLeft, thumbTop, thumbRight, thumbBottom, thumbRadius, thumbRadius, thumbPaint)

        val fsize = if (count >= 3) 12.5f else 13.5f
        textPaint.textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, fsize, resources.displayMetrics)
        val fm = textPaint.fontMetrics
        val baseline = h / 2f - (fm.ascent + fm.descent) / 2f
        val nearest = f.roundToInt().coerceIn(0, count - 1)
        val regular = context.sans()
        val medium = context.sansMedium()
        for (i in 0 until count) {
            val isSelected = i == nearest
            textPaint.typeface = if (isSelected) medium else regular
            textPaint.color = if (isSelected) colors.textPrimary else colors.textSecondary
            val label = labels[i]
            val avail = segW - dp(8).toFloat()
            val size = textPaint.textSize
            val measured = textPaint.measureText(label)
            if (measured > avail) {
                textPaint.textSize = size * (avail / measured) * 0.98f
            } else {
                textPaint.textSize = size
            }
            val cx = inset + (i + 0.5f) * segW
            canvas.drawText(label, cx - textPaint.measureText(label) / 2f, baseline, textPaint)
        }
    }

    private fun dp(value: Int): Float = context.dp(value).toFloat()
}
