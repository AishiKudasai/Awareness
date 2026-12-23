package com.mlbb.mapawareness.intelligence

import com.mlbb.mapawareness.tracking.TrackingSnapshot
import com.mlbb.mapawareness.tracking.Visibility
import com.mlbb.mapawareness.vision.IndicatorType

/**
 * The player's position, ONLY when the player's own icon (green rim) is reliably seen:
 * visible now, or lost for no longer than [maxAgeMs] (e.g. briefly covered by another icon),
 * and observed enough times to have a position confidence. Otherwise there is no fix, and every
 * distance-based judgement is skipped rather than guessed.
 */
object PlayerLocator {
    fun locate(s: TrackingSnapshot, maxAgeMs: Long = 1000L): PlayerFix? {
        val t = s.tracks.firstOrNull { it.type == IndicatorType.SELF } ?: return null
        val conf = t.positionConfidence ?: return null
        val age = if (t.visibility == Visibility.VISIBLE) 0L else t.unobservedForMs
        if (age > maxAgeMs) return null
        val ageFactor = 1f - (age.toFloat() / (2f * maxAgeMs)).coerceIn(0f, 0.5f)
        val x = if (age == 0L) t.smoothedX else t.lastObserved.x
        val y = if (age == 0L) t.smoothedY else t.lastObserved.y
        return PlayerFix(x, y, t.region, age, conf * ageFactor)
    }
}
