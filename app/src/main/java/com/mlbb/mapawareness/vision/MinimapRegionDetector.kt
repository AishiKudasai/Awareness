package com.mlbb.mapawareness.vision

/**
 * Automatic minimap location is intentionally NOT guessed from pixels: without a verified
 * reference, any automatic result could be wrong and would silently produce bad detections.
 * The reliable starting point is the preset taken from the user's reference screenshot,
 * refined by manual calibration. This class only validates that a crop looks usable.
 */
object MinimapRegionDetector {
    fun defaultRegion(): NormRect = MinimapCalibration.DEFAULT_MINIMAP

    /** A crop that is almost uniformly black or white is probably not the minimap. */
    fun looksUsable(frame: PixelFrame): Boolean {
        var sum = 0L
        var sumSq = 0L
        val n = frame.width * frame.height
        for (i in 0 until n step 7) {
            val c = frame.pixels[i]
            val lum = (((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)) / 3
            sum += lum
            sumSq += lum.toLong() * lum
        }
        val count = (n + 6) / 7
        val mean = sum.toDouble() / count
        val variance = sumSq.toDouble() / count - mean * mean
        return variance > 40.0
    }
}
