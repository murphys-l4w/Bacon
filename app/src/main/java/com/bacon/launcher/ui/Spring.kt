package com.bacon.launcher.ui

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A small, allocation-free damped spring used by every motion in Bacon.
 *
 * [value] and [target] share units with [velocity] (per second). [stiffness] is the
 * angular frequency squared and [damping] is the damping ratio: 1 = critically
 * damped, below 1 = a gentle overshoot, above 1 = crisp with no bounce.
 *
 * Integration uses tiny semi-implicit Euler substeps, which stays stable even when
 * a frame arrives late, and produces the same motion on 60 Hz and 120 Hz panels.
 */
class Spring(
    var value: Float,
    var target: Float = value,
    var stiffness: Float = 420f,
    var damping: Float = 0.86f,
    var velocity: Float = 0f,
) {
    fun snap(newValue: Float) {
        value = newValue
        target = newValue
        velocity = 0f
    }

    fun isSettled(valueEps: Float, velocityEps: Float): Boolean =
        abs(value - target) <= valueEps && abs(velocity) <= velocityEps

    /**
     * Advances the spring. Returns true while it is still moving, false once it has
     * snapped onto [target].
     */
    fun step(dtSeconds: Float, valueEps: Float, velocityEps: Float): Boolean {
        if (dtSeconds <= 0f) return !isSettled(valueEps, velocityEps)
        val c = 2f * damping * sqrt(stiffness)
        var remaining = min(dtSeconds, 0.05f)
        while (remaining > 0f) {
            val h = min(remaining, 0.006f)
            val accel = -stiffness * (value - target) - c * velocity
            velocity += accel * h
            value += velocity * h
            remaining -= h
        }
        if (isSettled(valueEps, velocityEps)) {
            value = target
            velocity = 0f
            return false
        }
        return true
    }
}

fun lerp(from: Float, to: Float, fraction: Float): Float = from + (to - from) * fraction

fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0 + 1e-7f)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Fast start, long soft landing. Feels like One UI's emphasized deceleration. */
fun emphasizeOut(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return 1f - (1f - x).pow(3.2f)
}

/** Restrained ease used for fades and quick UI accents. */
fun easeOutCubic(t: Float): Float {
    val x = 1f - t.coerceIn(0f, 1f)
    return 1f - x * x * x
}

fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
}

/**
 * A tiny critically-damped spring step used for closed-form values where we only
 * need a "settle to target" curve that starts at zero with zero velocity.
 */
fun springSettle(t: Float, stiffness: Float): Float {
    val x = t.coerceIn(0f, 1f)
    val w = sqrt(stiffness)
    return 1f - (1f + w * x) * kotlin.math.exp(-w * x)
}
