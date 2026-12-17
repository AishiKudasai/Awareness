package com.mlbb.mapawareness.capture

import android.media.Image
import com.mlbb.mapawareness.vision.PixelRect

/** Copies only the needed region of an RGBA_8888 Image into reusable arrays (no Bitmap copies). */
object FrameCropper {

    fun crop(image: Image, rect: PixelRect, pixels: IntArray, rowBuf: ByteArray): Boolean {
        val plane = image.planes[0]
        if (plane.pixelStride != 4) return false
        if (rect.left + rect.width > image.width || rect.top + rect.height > image.height) return false
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val rowBytes = rect.width * 4
        for (y in 0 until rect.height) {
            buf.position((rect.top + y) * rowStride + rect.left * 4)
            buf.get(rowBuf, 0, rowBytes)
            var o = y * rect.width
            var i = 0
            for (x in 0 until rect.width) {
                val r = rowBuf[i].toInt() and 0xFF
                val g = rowBuf[i + 1].toInt() and 0xFF
                val b = rowBuf[i + 2].toInt() and 0xFF
                pixels[o++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                i += 4
            }
        }
        return true
    }

    /** Nearest-neighbour downscale of the whole frame, for the calibration screen only. */
    fun snapshot(image: Image, targetWidth: Int): SnapshotImage? {
        val plane = image.planes[0]
        if (plane.pixelStride != 4) return null
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val w = targetWidth.coerceAtMost(image.width)
        val h = (w.toLong() * image.height / image.width).toInt().coerceAtLeast(1)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val sy = (y.toLong() * image.height / h).toInt().coerceAtMost(image.height - 1)
            for (x in 0 until w) {
                val sx = (x.toLong() * image.width / w).toInt().coerceAtMost(image.width - 1)
                val idx = sy * rowStride + sx * 4
                val r = buf.get(idx).toInt() and 0xFF
                val g = buf.get(idx + 1).toInt() and 0xFF
                val b = buf.get(idx + 2).toInt() and 0xFF
                out[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return SnapshotImage(w, h, out)
    }
}
