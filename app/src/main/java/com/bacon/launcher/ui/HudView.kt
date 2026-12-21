package com.bacon.launcher.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Optional performance HUD: measures the launcher's own choreographer callbacks and
 * reports frames per second plus "janky" frames (frames that arrived more than 1.6×
 * the display's refresh interval apart). It never allocates inside the frame loop
 * and stops completely when disabled or detached.
 */
class HudView(context: Context) : TextView(context) {
    private val choreographer = Choreographer.getInstance()
    private var enabled = false
    private var running = false
    private var attached = false

    private var refreshIntervalNanos = 16_666_667L
    private var lastFrameNanos = 0L
    private var windowStartNanos = 0L
    private var frames = 0
    private var jank = 0
    private var lastText = ""

    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos -> onFrame(frameTimeNanos) }

    init {
        typeface = Typeface.create("monospace", Typeface.NORMAL)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        gravity = Gravity.CENTER
        includeFontPadding = false
        setPadding(dp(10), dp(5), dp(10), dp(5))
        visibility = View.GONE
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 0.92f
    }

    fun setHudEnabled(enabled: Boolean) {
        if (this.enabled == enabled) return
        this.enabled = enabled
        if (enabled) {
            visibility = View.VISIBLE
            refreshRate()
            resetCounters()
            start()
        } else {
            stop()
            visibility = View.GONE
        }
    }

    fun applyColors(colors: AppColors) {
        setTextColor(colors.textPrimary)
        val stroke = (resources.displayMetrics.density * 0.75f).roundToInt().coerceAtLeast(1)
        background = roundedDrawable(withAlpha(colors.surface, 0.86f), dp(13).toFloat(), stroke, colors.separator)
    }

    private fun refreshRate() {
        val hz = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display?.refreshRate ?: 60f
            } else {
                @Suppress("DEPRECATION")
                (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.refreshRate ?: 60f
            }
        } catch (_: Throwable) {
            60f
        }
        val safeHz = if (hz.isFinite() && hz >= 20f && hz <= 240f) hz else 60f
        refreshIntervalNanos = (1_000_000_000.0 / safeHz).toLong()
    }

    private fun resetCounters() {
        frames = 0
        jank = 0
        lastFrameNanos = 0L
        windowStartNanos = 0L
    }

    private fun start() {
        if (!enabled || !attached || running) return
        running = true
        resetCounters()
        choreographer.postFrameCallback(frameCallback)
    }

    private fun stop() {
        if (running) {
            choreographer.removeFrameCallback(frameCallback)
            running = false
        }
        lastFrameNanos = 0L
        windowStartNanos = 0L
    }

    private fun onFrame(frameTimeNanos: Long) {
        if (!enabled || !attached) {
            running = false
            return
        }
        if (lastFrameNanos != 0L) {
            val delta = frameTimeNanos - lastFrameNanos
            if (delta > refreshIntervalNanos * 1.6) jank++
            frames++
        }
        lastFrameNanos = frameTimeNanos
        if (windowStartNanos == 0L) {
            windowStartNanos = frameTimeNanos
        } else {
            val elapsed = frameTimeNanos - windowStartNanos
            if (elapsed >= 500_000_000L) {
                val fps = frames * 1_000_000_000.0 / elapsed
                // Locale-stable formatting once every 500 ms; no work on the other frames.
                val text = String.format(Locale.US, "%d fps · %d jank", max(0, fps.roundToInt()), jank)
                if (text != lastText) {
                    lastText = text
                    this.text = text
                }
                frames = 0
                jank = 0
                windowStartNanos = frameTimeNanos
            }
        }
        choreographer.postFrameCallback(frameCallback)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        start()
    }

    override fun onDetachedFromWindow() {
        attached = false
        stop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == View.VISIBLE) start() else stop()
    }
}
