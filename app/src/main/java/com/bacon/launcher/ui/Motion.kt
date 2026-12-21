package com.bacon.launcher.ui

import android.content.Context
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import com.bacon.launcher.Prefs

/**
 * Reads the system's animator and transition scales. Accessibility and developer
 * settings (including "Remove animations" / scale 0) must always win over ours.
 */
object Motion {
    data class Scales(val animator: Float, val transition: Float) {
        val reduced: Boolean get() = animator == 0f || transition == 0f || animator < 0.05f
    }

    fun scales(context: Context): Scales {
        val resolver = context.contentResolver
        val animator = try {
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        } catch (_: Throwable) {
            1f
        }
        val transition = try {
            Settings.Global.getFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
        } catch (_: Throwable) {
            1f
        }
        return Scales(animator.coerceAtLeast(0f), transition.coerceAtLeast(0f))
    }

    fun speedFactor(speedPref: Int): Float = when (speedPref) {
        Prefs.SPEED_SNAPPY -> 0.74f
        Prefs.SPEED_GENTLE -> 1.28f
        else -> 1.0f
    }

    fun haptic(view: View?, enabled: Boolean, type: Int): Boolean {
        if (!enabled || view == null) return false
        return try {
            view.performHapticFeedback(type)
        } catch (_: Throwable) {
            false
        }
    }

    const val HAPTIC_TICK: Int = HapticFeedbackConstants.CLOCK_TICK
    const val HAPTIC_KEY: Int = HapticFeedbackConstants.VIRTUAL_KEY
    const val HAPTIC_LONG: Int = HapticFeedbackConstants.LONG_PRESS
}
