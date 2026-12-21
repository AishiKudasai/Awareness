package com.mlbb.mapawareness.vision

import kotlin.math.min

/**
 * Automatic minimap location is intentionally NOT guessed from pixels: without a verified
 * reference, any automatic result could be wrong and would silently produce bad detections.
 * The reliable starting point is the preset taken from the user's reference screenshot,
 * refined by manual calibration. This class only validates that a crop looks usable.
 */
object MinimapRegionDetector {
    fun defaultRegion(): NormRect = MinimapCalibration.DEFAULT_MINIMAP

    /**
     * Is this crop plausibly the MLBB minimap? It must have detail AND the two base zones: one
     * corner clearly blue and the opposite corner clearly red (measured on five real minimaps:
     * bottom-left blue, top-right red; zero of 37 random non-minimap screen patches passed).
     * Loading screens, hero select and menus fail, so they never create tracks.
     */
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
        if (variance <= 40.0) return false
        return hasBaseZones(frame)
    }

    private fun cornerMean(frame: PixelFrame, left: Boolean, top: Boolean): IntArray {
        val s = (0.16f * min(frame.width, frame.height)).toInt().coerceAtLeast(2)
        val x0 = if (left) 0 else frame.width - s
        val y0 = if (top) 0 else frame.height - s
        var r = 0L
        var g = 0L
        var b = 0L
        for (y in y0 until y0 + s) for (x in x0 until x0 + s) {
            val c = frame.pixels[y * frame.width + x]
            r += (c shr 16) and 0xFF
            g += (c shr 8) and 0xFF
            b += c and 0xFF
        }
        val k = s * s
        return intArrayOf((r / k).toInt(), (g / k).toInt(), (b / k).toInt())
    }

    private fun isBlue(c: IntArray) = c[2] - c[0] >= 35 && c[2] > c[1]
    private fun isRed(c: IntArray) = c[0] - c[2] >= 12 && c[0] > c[1] + 8

    private fun hasBaseZones(frame: PixelFrame): Boolean {
        val bl = cornerMean(frame, left = true, top = false)
        val tr = cornerMean(frame, left = false, top = true)
        return (isBlue(bl) && isRed(tr)) || (isBlue(tr) && isRed(bl))
    }
}
