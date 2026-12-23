package com.bacon.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import com.bacon.launcher.model.AppEntry
import com.bacon.launcher.model.IconCache
import com.bacon.launcher.ui.BloomView
import com.bacon.launcher.ui.Motion
import kotlin.math.roundToInt

/**
 * Owns every app launch and the animation around it.
 *
 *  - One UI Bloom: [BloomView] lives inside the Home window. When the bloom sheet
 *    has grown most of the way, the real activity is started with a scale-up
 *    animation from the icon bounds so the app window appears to grow out of the
 *    sheet. Returning to Home fades the held sheet away.
 *  - Cinematic overlay: the same [BloomView] is added as a TYPE_APPLICATION_OVERLAY
 *    window, which draws above the opening app. Home dims the sheet once it pauses
 *    (the app is now on top and fully drawn) and removes the overlay.
 *  - Quick fade: shorter BloomView timeline with no particles.
 *  - Reduced motion (system animator scale 0): no animation at all; launch straight away.
 */
class LaunchController(
    private val activity: Activity,
    private val root: View,
    private val bloom: BloomView,
    private val icons: IconCache,
    private val prefs: Prefs,
) {
    private val appContext = activity.applicationContext
    private val launcherApps: LauncherApps? = appContext.getSystemService(LauncherApps::class.java)
    private val windowManager: WindowManager? = appContext.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private var overlayView: BloomView? = null
    private var usingOverlay = false
    private var hostPaused = false
    private var fadeScheduled = false
    private var generation = 0

    private var beforeStart: (() -> Unit)? = null
    private var currentEntry: AppEntry? = null

    /** Called by HomeActivity.onResume. Fades any held in-activity sheet so Home appears smoothly. */
    fun onHostResumed() {
        hostPaused = false
        if (usingOverlay) {
            val view = overlayView
            if (view != null && view.isActive) {
                val gen = generation
                view.fadeOut(120f) {
                    if (gen == generation) removeOverlay()
                }
            }
        } else if (bloom.isActive) {
            // Home was pressed while the opening animation was still running: play the
            // closing animation (reverse bloom) instead of letting it finish behind the app.
            if (bloom.isExpanded) bloom.fadeOut(120f) else bloom.closeOut(170f)
        }
    }

    /** Called by HomeActivity.onPause. For the overlay, reveals the app once it is fully expanded. */
    fun onHostPaused() {
        hostPaused = true
        if (usingOverlay) {
            val view = overlayView
            if (view != null && view.isExpanded) {
                scheduleOverlayFade(generation, 40L)
            }
        }
    }

    fun launch(entry: AppEntry, iconRectInWindow: RectF, onBeforeStart: (() -> Unit)? = null) {
        val icon = icons.iconFor(entry)
        val scales = Motion.scales(activity)
        val style = prefs.launchStyle
        val speed = Motion.speedFactor(prefs.speed)

        cancelInternal()

        // Geometry conversion: iconRectInWindow is in window coordinates.
        val rootInWindow = IntArray(2)
        val rootOnScreen = IntArray(2)
        root.getLocationInWindow(rootInWindow)
        root.getLocationOnScreen(rootOnScreen)
        val rootRect = RectF(
            iconRectInWindow.left - rootInWindow[0],
            iconRectInWindow.top - rootInWindow[1],
            iconRectInWindow.right - rootInWindow[0],
            iconRectInWindow.bottom - rootInWindow[1],
        )
        if (rootRect.width() < 1f || rootRect.height() < 1f) {
            rootRect.set(0f, 0f, 1f, 1f)
        }
        val screenRect = Rect(
            (rootRect.left + rootOnScreen[0]).roundToInt(),
            (rootRect.top + rootOnScreen[1]).roundToInt(),
            (rootRect.right + rootOnScreen[0]).roundToInt(),
            (rootRect.bottom + rootOnScreen[1]).roundToInt(),
        )

        if (scales.reduced) {
            onBeforeStart?.invoke()
            startApp(entry, screenRect, withHint = false)
            return
        }

        val wantOverlay = style == Prefs.LAUNCH_CINEMATIC && hasOverlayPermission()
        if (wantOverlay && launchWithOverlay(entry, icon, rootRect, screenRect, style, speed, scales.animator, onBeforeStart)) {
            return
        }

        launchInActivity(entry, icon, rootRect, screenRect, style, speed, scales.animator, onBeforeStart)
    }

    private fun launchInActivity(
        entry: AppEntry,
        icon: IconCache.Icon,
        rootRect: RectF,
        screenRect: Rect,
        style: Int,
        speed: Float,
        animatorScale: Float,
        onBeforeStart: (() -> Unit)?,
    ) {
        val gen = ++generation
        usingOverlay = false
        hostPaused = false
        beforeStart = onBeforeStart
        currentEntry = entry
        bloom.listener = object : BloomView.Listener {
            override fun onBloomTrigger() {
                if (gen != generation) return
                val action = beforeStart
                beforeStart = null
                action?.invoke()
                val started = startApp(entry, screenRect, withHint = true)
                if (!started) {
                    cancelInternal()
                    return
                }
                // Once the app is on its way, let the sheet fade out quickly instead of
                // sitting static while the app window comes in over it (which reads as the
                // block sliding sideways). If Home is pressed meanwhile, closeOut wins.
                handler.postDelayed({
                    if (gen == generation && !usingOverlay && bloom.isActive) {
                        bloom.fadeOut(200f)
                    }
                }, 180L)
            }

            override fun onBloomExpanded() = Unit
        }
        bloom.start(icon, rootRect, style, speed, animatorScale)
    }

    private fun launchWithOverlay(
        entry: AppEntry,
        icon: IconCache.Icon,
        rootRect: RectF,
        screenRect: Rect,
        style: Int,
        speed: Float,
        animatorScale: Float,
        onBeforeStart: (() -> Unit)?,
    ): Boolean {
        val wm = windowManager ?: return false
        val view = BloomView(activity)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
            }
            title = "BaconBloom"
        }
        try {
            wm.addView(view, params)
        } catch (t: Throwable) {
            Log.w(TAG, "Overlay window was rejected", t)
            return false
        }

        overlayView = view
        usingOverlay = true
        hostPaused = false
        fadeScheduled = false
        beforeStart = onBeforeStart
        currentEntry = entry
        val gen = ++generation

        view.listener = object : BloomView.Listener {
            override fun onBloomTrigger() {
                if (gen != generation) return
                val action = beforeStart
                beforeStart = null
                action?.invoke()
                val started = startApp(entry, screenRect, withHint = true)
                if (!started) cancelInternal()
            }

            override fun onBloomExpanded() {
                if (gen != generation) return
                // If Home already paused, the app is on top: fade quickly. Otherwise wait a
                // short beat for the pause, but never leave the overlay stuck.
                scheduleOverlayFade(gen, if (hostPaused) 50L else 380L)
            }
        }
        view.start(icon, RectF(screenRect), style, speed, animatorScale)
        return true
    }

    private fun scheduleOverlayFade(gen: Int, delayMs: Long) {
        if (fadeScheduled) return
        fadeScheduled = true
        handler.postDelayed({
            if (gen != generation || !usingOverlay) return@postDelayed
            val view = overlayView ?: return@postDelayed
            view.fadeOut(160f) {
                if (gen == generation) removeOverlay()
            }
        }, delayMs)
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        overlayView = null
        usingOverlay = false
        fadeScheduled = false
        beforeStart = null
        view.listener = null
        handler.post {
            try {
                windowManager?.removeViewImmediate(view)
            } catch (t: Throwable) {
                Log.w(TAG, "Could not remove overlay", t)
            }
            view.reset()
        }
    }

    /** Aborts any in-flight launch animation. Called before a new launch and on teardown. */
    fun cancelInternal() {
        generation++
        beforeStart = null
        handler.removeCallbacksAndMessages(null)
        if (usingOverlay || overlayView != null) {
            val view = overlayView
            overlayView = null
            usingOverlay = false
            fadeScheduled = false
            if (view != null) {
                view.listener = null
                try {
                    windowManager?.removeViewImmediate(view)
                } catch (t: Throwable) {
                    Log.w(TAG, "Could not remove overlay while cancelling", t)
                }
                view.reset()
            }
        }
        if (bloom.isActive) bloom.reset()
    }

    fun dispose() {
        cancelInternal()
        handler.removeCallbacksAndMessages(null)
    }

    private fun hasOverlayPermission(): Boolean = try {
        Settings.canDrawOverlays(activity)
    } catch (_: Throwable) {
        false
    }

    /**
     * Starts the target activity. Returns false only when both LauncherApps and the
     * Intent fallback refused to launch it.
     */
    private fun startApp(entry: AppEntry, screenRect: Rect, withHint: Boolean): Boolean {
        val component = ComponentName(entry.packageName, entry.activityName)
        // Explicit fast zoom-fade window animations instead of the legacy scale-up. The
        // scale-up stretched the window from the icon's corner (and OEMs often replace it
        // with a horizontal slide), which read as "the app comes in from the side". These
        // animations have no horizontal travel and are honoured as plain window animations.
        val options: Bundle? = if (withHint) {
            try {
                ActivityOptions.makeCustomAnimation(
                    activity,
                    R.anim.app_open_enter,
                    R.anim.app_open_exit,
                ).toBundle()
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }

        if (launcherApps != null) {
            try {
                launcherApps.startMainActivity(component, entry.user, screenRect, options)
                return true
            } catch (t: Throwable) {
                Log.w(TAG, "LauncherApps launch failed for ${entry.key}", t)
            }
        }
        return try {
            val intent = Intent.makeMainActivity(component).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            activity.startActivity(intent, options)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Fallback launch failed for ${entry.key}", t)
            Toast.makeText(activity, R.string.toast_app_missing, Toast.LENGTH_SHORT).show()
            false
        }
    }

    private companion object {
        const val TAG = "BaconLaunch"
    }
}
