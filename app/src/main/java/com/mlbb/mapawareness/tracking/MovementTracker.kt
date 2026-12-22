package com.mlbb.mapawareness.tracking

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * Turns the motion filter into a movement estimate. Returns null until enough observations
 * exist. "Stationary" means the speed is too small to tell from jitter. The direction
 * confidence is derived from the filter's own velocity uncertainty (the angular error it
 * implies), not a fixed number, and says nothing about recognition quality or future movement.
 */
class MovementTracker(private val config: TrackingConfig) {

    fun estimate(m: MotionFilter): MovementEstimate? {
        if (m.samples < config.minDirectionSamples) return null
        if (m.lastMs - m.startMs < config.minDirectionSpanMs) return null

        val vx = m.vxPerSec
        val vy = m.vyPerSec
        val speed = hypot(vx, vy)
        val sigma = m.velocitySigma

        if (speed < config.minSpeed || speed < 2f * sigma) {
            return MovementEstimate(true, null, null, speed, vx, vy, m.samples, 0f)
        }
        // angular uncertainty (radians) implied by the velocity uncertainty
        val angleSigma = atan2(sigma, speed)
        val confidence = (1f - angleSigma / config.directionSigmaLimit).coerceIn(0f, 1f)

        var angle = Math.toDegrees(atan2(vy.toDouble(), vx.toDouble())).toFloat()
        if (angle < 0f) angle += 360f
        val heading = (angle + 90f) % 360f // clockwise from "up"
        val compass = Compass8.values()[((heading + 22.5f) / 45f).toInt() % 8]
        return MovementEstimate(false, angle, compass, speed, vx, vy, m.samples, min(1f, confidence))
    }
}
