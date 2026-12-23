package com.mlbb.mapawareness.tracking

import com.mlbb.mapawareness.vision.IndicatorType

/**
 * The single rule for when a movement arrow (and the compass glyph in a label) is shown:
 * only for an ENEMY that is visible right now, is actually moving (not stationary) and whose
 * direction is reasonably certain. Never for the player, allies or unclassified icons.
 */
object ArrowPolicy {
    const val MIN_CONFIDENCE = 0.4f

    fun shouldShow(t: TrackSnapshot): Boolean {
        if (t.type != IndicatorType.ENEMY || t.visibility != Visibility.VISIBLE) return false
        val mv = t.movement ?: return false
        return !mv.stationary && mv.angleDeg != null && mv.directionConfidence >= MIN_CONFIDENCE
    }
}
