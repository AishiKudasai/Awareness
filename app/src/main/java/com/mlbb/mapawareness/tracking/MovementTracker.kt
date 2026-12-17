package com.mlbb.mapawareness.tracking

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * Estimates movement from a short window of real observations using a least-squares
 * line fit of position over time. Needs several observations spread over time;
 * otherwise it returns null instead of guessing.
 */
class MovementTracker(private val config: TrackingConfig) {

    fun estimate(obs: List<Observation>): MovementEstimate? {
        val n = obs.size
        if (n < config.minDirectionSamples) return null
        val spanMs = obs.last().timestampMs - obs.first().timestampMs
        if (spanMs < config.minDirectionSpanMs) return null

        val t0 = obs.first().timestampMs
        val ts = DoubleArray(n) { (obs[it].timestampMs - t0) / 1000.0 }
        val mt = ts.average()
        val mx = obs.map { it.x.toDouble() }.average()
        val my = obs.map { it.y.toDouble() }.average()
        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for (i in 0 until n) {
            val dt = ts[i] - mt
            sxx += dt * dt
            sxy += dt * (obs[i].x - mx)
            syy += dt * (obs[i].y - my)
        }
        if (sxx <= 1e-9) return null
        val vx = (sxy / sxx).toFloat()
        val vy = (syy / sxx).toFloat()
        val speed = hypot(vx, vy)
        val netDisp = speed * (spanMs / 1000f)

        if (netDisp < config.stationaryDisp) {
            return MovementEstimate(true, null, null, speed, vx, vy, n, 0f)
        }

        var path = 0f
        for (i in 1 until n) path += hypot(obs[i].x - obs[i - 1].x, obs[i].y - obs[i - 1].y)
        val straightness = if (path <= 1e-6f) 0f else min(1f, netDisp / path)
        val sampleFactor = min(1f, n / (2f * config.minDirectionSamples))
        val dispFactor = min(1f, netDisp / (3f * config.stationaryDisp))
        val confidence = straightness * sampleFactor * dispFactor

        var angle = Math.toDegrees(atan2(vy.toDouble(), vx.toDouble())).toFloat()
        if (angle < 0f) angle += 360f
        val heading = (angle + 90f) % 360f // clockwise from "up"
        val compass = Compass8.values()[((heading + 22.5f) / 45f).toInt() % 8]
        return MovementEstimate(false, angle, compass, speed, vx, vy, n, confidence)
    }
}
