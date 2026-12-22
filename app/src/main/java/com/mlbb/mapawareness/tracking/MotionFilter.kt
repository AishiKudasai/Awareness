package com.mlbb.mapawareness.tracking

import kotlin.math.sqrt

/**
 * Constant-velocity Kalman filter for one indicator (positions in minimap-widths, time in ms).
 *
 * Why not just average the last few seconds: an average keeps pointing the old way for a while
 * after the enemy turns. The filter weighs each new observation by how uncertain the current
 * velocity is, so it follows turns quickly yet ignores jitter, and its covariance says how
 * trustworthy the direction is. It only ever uses real observations; it is NOT used to place
 * an indicator anywhere it was not seen.
 *
 * Both axes share the same dynamics and noise, so they share one covariance.
 */
class MotionFilter {
    private var px = 0.0
    private var py = 0.0
    private var vx = 0.0
    private var vy = 0.0
    private var p00 = 0.0
    private var p01 = 0.0
    private var p11 = 0.0

    var startMs = 0L
        private set
    var lastMs = 0L
        private set
    var samples = 0
        private set

    /** Filtered position at the last observation. */
    val x: Float get() = px.toFloat()
    val y: Float get() = py.toFloat()
    val vxPerSec: Float get() = vx.toFloat()
    val vyPerSec: Float get() = vy.toFloat()
    /** One-sigma uncertainty of each velocity component (minimap-widths per second). */
    val velocitySigma: Float get() = sqrt(p11).toFloat()

    /**
     * @param measurementSigma jitter of the detected centre (minimap-widths)
     * @param accelSigma how quickly a hero can change velocity (minimap-widths / s^2)
     * @param maxGapMs after a longer gap the old velocity is meaningless: start over
     */
    fun update(
        nowMs: Long, zx: Float, zy: Float,
        measurementSigma: Float, accelSigma: Float, maxGapMs: Long = 1500L
    ) {
        val r = measurementSigma.toDouble() * measurementSigma
        if (samples == 0 || nowMs - lastMs > maxGapMs || nowMs < lastMs) {
            px = zx.toDouble(); py = zy.toDouble(); vx = 0.0; vy = 0.0
            p00 = r; p01 = 0.0; p11 = PRIOR_VELOCITY_SIGMA * PRIOR_VELOCITY_SIGMA
            startMs = nowMs; lastMs = nowMs; samples = 1
            return
        }
        val dt = ((nowMs - lastMs) / 1000.0).coerceAtLeast(0.01)
        val q = accelSigma.toDouble() * accelSigma

        px += vx * dt
        py += vy * dt
        val n00 = p00 + 2 * dt * p01 + dt * dt * p11 + q * dt * dt * dt * dt / 4
        val n01 = p01 + dt * p11 + q * dt * dt * dt / 2
        val n11 = p11 + q * dt * dt

        val s = n00 + r
        val k0 = n00 / s
        val k1 = n01 / s
        val ex = zx - px
        val ey = zy - py
        px += k0 * ex
        vx += k1 * ex
        py += k0 * ey
        vy += k1 * ey
        p00 = (1 - k0) * n00
        p01 = (1 - k0) * n01
        p11 = n11 - k1 * n01
        samples++
        lastMs = nowMs
    }

    private companion object {
        const val PRIOR_VELOCITY_SIGMA = 0.15
    }
}
