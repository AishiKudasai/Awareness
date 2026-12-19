package com.mlbb.mapawareness.vision

import kotlin.math.max
import kotlin.math.min

/** ARGB pixels of a cropped minimap. */
class PixelFrame(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0 && pixels.size >= width * height) { "bad frame size" }
    }
}

/** HSV planes computed ONCE per frame and shared by every detector. h: 0..360, s/v: 0..1. */
class HsvImage(val width: Int, val height: Int) {
    val h = FloatArray(width * height)
    val s = FloatArray(width * height)
    val v = FloatArray(width * height)
}

class ColorProfile(val hueMin: Float, val hueMax: Float, val minSat: Float, val minVal: Float) {
    fun matches(h: Float, s: Float, v: Float): Boolean {
        if (s < minSat || v < minVal) return false
        return if (hueMin <= hueMax) h in hueMin..hueMax else (h >= hueMin || h <= hueMax)
    }
}

/** A connected group of mask pixels. */
class Blob(
    val pixels: IntArray,
    val minX: Int,
    val maxX: Int,
    val minY: Int,
    val maxY: Int
) {
    val count: Int get() = pixels.size
    val width: Int get() = maxX - minX + 1
    val height: Int get() = maxY - minY + 1
}

object ImageAnalyzer {

    /** Box-filter downscale by an integer factor (cheaper analysis; positions stay normalized). */
    fun downscale(src: PixelFrame, factor: Int, reuse: IntArray): PixelFrame {
        val w = src.width / factor
        val h = src.height / factor
        val buf = if (reuse.size >= w * h) reuse else IntArray(w * h)
        val area = factor * factor
        for (y in 0 until h) {
            for (x in 0 until w) {
                var r = 0
                var g = 0
                var b = 0
                for (dy in 0 until factor) {
                    val row = (y * factor + dy) * src.width + x * factor
                    for (dx in 0 until factor) {
                        val c = src.pixels[row + dx]
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                    }
                }
                buf[y * w + x] = (0xFF shl 24) or ((r / area) shl 16) or ((g / area) shl 8) or (b / area)
            }
        }
        return PixelFrame(w, h, buf)
    }

    /** HSV of one ARGB pixel into out[0]=hue(0..360), out[1]=sat, out[2]=value. */
    fun pixelHsv(c: Int, out: FloatArray) {
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        var h = 0f
        if (d > 0f) {
            h = when (mx) {
                r -> 60f * (((g - b) / d) % 6f)
                g -> 60f * (((b - r) / d) + 2f)
                else -> 60f * (((r - g) / d) + 4f)
            }
            if (h < 0f) h += 360f
        }
        out[0] = h
        out[1] = if (mx == 0f) 0f else d / mx
        out[2] = mx
    }

    fun toHsv(frame: PixelFrame, out: HsvImage) {
        val tmp = FloatArray(3)
        val n = frame.width * frame.height
        for (i in 0 until n) {
            pixelHsv(frame.pixels[i], tmp)
            out.h[i] = tmp[0]
            out.s[i] = tmp[1]
            out.v[i] = tmp[2]
        }
    }

    fun buildMask(hsv: HsvImage, profile: ColorProfile): BooleanArray {
        val n = hsv.width * hsv.height
        val mask = BooleanArray(n)
        for (i in 0 until n) mask[i] = profile.matches(hsv.h[i], hsv.s[i], hsv.v[i])
        return mask
    }

    /** 3x3 dilation, used only to bridge small gaps in rings during labelling. */
    fun dilate(mask: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(mask.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (!mask[y * w + x]) continue
                for (dy in -1..1) {
                    val yy = y + dy
                    if (yy < 0 || yy >= h) continue
                    for (dx in -1..1) {
                        val xx = x + dx
                        if (xx < 0 || xx >= w) continue
                        out[yy * w + xx] = true
                    }
                }
            }
        }
        return out
    }

    /** 8-connected components on the dilated mask; blob pixels come from the ORIGINAL mask. */
    fun findBlobs(mask: BooleanArray, w: Int, h: Int): List<Blob> {
        val dilated = dilate(mask, w, h)
        val visited = BooleanArray(mask.size)
        val stack = IntArray(mask.size)
        val blobs = ArrayList<Blob>()
        var members = IntArray(256)

        for (start in mask.indices) {
            if (!dilated[start] || visited[start]) continue
            var sp = 0
            var n = 0
            var minX = Int.MAX_VALUE
            var maxX = -1
            var minY = Int.MAX_VALUE
            var maxY = -1
            stack[sp++] = start
            visited[start] = true
            while (sp > 0) {
                val idx = stack[--sp]
                val x = idx % w
                val y = idx / w
                if (mask[idx]) {
                    if (n == members.size) members = members.copyOf(n * 2)
                    members[n++] = idx
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                for (dy in -1..1) {
                    val yy = y + dy
                    if (yy < 0 || yy >= h) continue
                    for (dx in -1..1) {
                        val xx = x + dx
                        if (xx < 0 || xx >= w) continue
                        val ni = yy * w + xx
                        if (dilated[ni] && !visited[ni]) {
                            visited[ni] = true
                            stack[sp++] = ni
                        }
                    }
                }
            }
            if (n > 0) blobs.add(Blob(members.copyOf(n), minX, maxX, minY, maxY))
        }
        return blobs
    }
}
