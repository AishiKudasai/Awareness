package com.mlbb.mapawareness.vision

import kotlin.math.abs

/**
 * A compact look of a hero portrait: mean colour in a 3x3 grid inside the portrait disc (27 numbers,
 * 0..1). Measured on real minimap icons: the same hero is at most 0.053 apart (typically < 0.034),
 * different heroes at least 0.063 (typically > 0.076), and a hero without its coloured ring is 0.018 from
 * itself with the ring. It lets the tracker keep heroes apart and recognise your own icon when its rim
 * disappears. It is not a hero database: two very similar portraits can still be confused.
 */
object Appearance {
    const val CELLS = 9

    fun describe(frame: PixelFrame, cx: Float, cy: Float, r: Float): FloatArray? {
        val d = FloatArray(CELLS * 3)
        val n = IntArray(CELLS)
        val rr = 0.62f * r
        val y0 = (cy - rr).toInt()
        val y1 = (cy + rr).toInt()
        val x0 = (cx - rr).toInt()
        val x1 = (cx + rr).toInt()
        for (y in y0..y1) {
            for (x in x0..x1) {
                if (x < 0 || y < 0 || x >= frame.width || y >= frame.height) continue
                val dx = x - cx
                val dy = y - cy
                if (dx * dx + dy * dy > rr * rr) continue
                val gx = ((dx + rr) / (2 * rr) * 3).toInt().coerceIn(0, 2)
                val gy = ((dy + rr) / (2 * rr) * 3).toInt().coerceIn(0, 2)
                val k = gy * 3 + gx
                val c = frame.pixels[y * frame.width + x]
                d[k * 3] += ((c shr 16) and 0xFF) / 255f
                d[k * 3 + 1] += ((c shr 8) and 0xFF) / 255f
                d[k * 3 + 2] += (c and 0xFF) / 255f
                n[k]++
            }
        }
        // an icon cut by the edge of the minimap may lack cells: then it is not described
        if (n.any { it < 3 }) return null
        for (k in 0 until CELLS) for (j in 0..2) d[k * 3 + j] /= n[k]
        return d
    }

    private fun cellDiff(a: FloatArray, b: FloatArray, k: Int) =
        (abs(a[k * 3] - b[k * 3]) + abs(a[k * 3 + 1] - b[k * 3 + 1]) + abs(a[k * 3 + 2] - b[k * 3 + 2])) / 3f

    /** Mean of the 6 smallest cell differences, so a neighbouring icon covering a few cells does not matter. */
    fun distance(a: FloatArray, b: FloatArray): Float {
        val diffs = FloatArray(CELLS) { cellDiff(a, b, it) }
        diffs.sort()
        var s = 0f
        for (i in 0 until 6) s += diffs[i]
        return s / 6f
    }

    /** Slowly adapts [into] toward [from], cell by cell, ignoring cells that differ a lot (probably covered). */
    fun blend(into: FloatArray, from: FloatArray, weight: Float) {
        for (k in 0 until CELLS) {
            if (cellDiff(into, from, k) > 0.10f) continue
            for (j in 0..2) into[k * 3 + j] += (from[k * 3 + j] - into[k * 3 + j]) * weight
        }
    }
}
