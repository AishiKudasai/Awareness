package com.mlbb.mapawareness.vision

/** A rectangle in normalized (0..1) coordinates. */
data class NormRect(val left: Float, val top: Float, val width: Float, val height: Float) {

    fun clamped(): NormRect {
        val w = width.coerceIn(0.02f, 1f)
        val h = height.coerceIn(0.02f, 1f)
        return NormRect(left.coerceIn(0f, 1f - w), top.coerceIn(0f, 1f - h), w, h)
    }

    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= left + width && y >= top && y <= top + height

    /** Converts to a pixel rectangle inside a frame, or null if it would be empty. */
    fun toPixelRect(frameWidth: Int, frameHeight: Int): PixelRect? {
        val r = clamped()
        val l = (r.left * frameWidth).toInt().coerceIn(0, frameWidth - 1)
        val t = (r.top * frameHeight).toInt().coerceIn(0, frameHeight - 1)
        val w = (r.width * frameWidth).toInt().coerceAtMost(frameWidth - l)
        val h = (r.height * frameHeight).toInt().coerceAtMost(frameHeight - t)
        return if (w < 16 || h < 16) null else PixelRect(l, t, w, h)
    }
}

data class PixelRect(val left: Int, val top: Int, val width: Int, val height: Int)

enum class ObjectiveId { TURTLE, LORD }

/**
 * Everything the user can calibrate. Minimap is in FRAME-normalized coordinates;
 * objective regions are in MINIMAP-normalized coordinates.
 * Normalized values make the setup independent of screen resolution.
 */
data class MinimapCalibration(
    val minimap: NormRect = DEFAULT_MINIMAP,
    val turtle: NormRect = DEFAULT_TURTLE,
    val lord: NormRect = DEFAULT_LORD,
    /** 0 = strict (fewer false positives), 1 = sensitive (more detections). */
    val sensitivity: Float = 0.5f,
    /** Minimum time between analysed frames. */
    val intervalMs: Int = 200
) {
    fun objectiveRegions(): List<Pair<ObjectiveId, NormRect>> =
        listOf(ObjectiveId.TURTLE to turtle, ObjectiveId.LORD to lord)

    companion object {
        /** From the user's 1536x694 reference screenshot: x=28, y=4, 220x216 px. */
        val DEFAULT_MINIMAP = NormRect(28f / 1536f, 4f / 694f, 220f / 1536f, 216f / 694f)

        /**
         * UNVERIFIED estimates; they must be checked against the real map on the
         * calibration screen. The radar draws them so the user can see and fix them.
         */
        val DEFAULT_TURTLE = NormRect(0.27f, 0.22f, 0.20f, 0.20f)
        val DEFAULT_LORD = NormRect(0.53f, 0.58f, 0.20f, 0.20f)
    }
}
