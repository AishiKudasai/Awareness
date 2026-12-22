package com.mlbb.mapawareness.tracking

import kotlin.math.exp

/** Display-only easing, so the radar moves smoothly between analyses (no extra positions are invented). */
object Ease {
    /** Fraction of the remaining distance to cover this frame for a time constant tauMs. */
    fun factor(dtMs: Float, tauMs: Float): Float =
        (1f - exp(-dtMs / tauMs)).coerceIn(0f, 1f)

    /** Moves an angle (degrees) toward a target along the SHORT way round. */
    fun angle(current: Float, target: Float, f: Float): Float {
        val d = ((target - current + 540f) % 360f) - 180f
        return ((current + d * f) % 360f + 360f) % 360f
    }

    fun angleDiff(a: Float, b: Float): Float = Math.abs(((b - a + 540f) % 360f) - 180f)
}
