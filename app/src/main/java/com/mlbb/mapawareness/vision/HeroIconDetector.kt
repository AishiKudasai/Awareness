package com.mlbb.mapawareness.vision

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A circle that passed geometric checks, before team classification. */
class CircleCandidate(
    val cx: Float,
    val cy: Float,
    val r: Float,
    val voteScore: Float,
    val coverage: Float,
    val interiorStd: Float
)

/**
 * Finds hero portraits on the minimap.
 *
 * Why geometry instead of colour: hero icons are circular portraits, while towers, bases,
 * jungle markers and the objective pits are other shapes or flat discs. A red or blue pixel
 * is therefore never enough. Steps:
 *  1. Sobel edges on luminance.
 *  2. Circular Hough voting along edge gradients, over the expected hero radius range.
 *  3. Verification: the edge must run around most of the circumference and the inside must
 *     have portrait-like detail (flat discs are rejected).
 *  4. The team is classified afterwards from the rim colour. If the rim is not clearly red or
 *     blue the icon stays UNKNOWN: it is a hero icon, but no team is claimed.
 */
class HeroIconDetector {
    private var lum = FloatArray(0)
    private var ex = FloatArray(0)
    private var ey = FloatArray(0)
    private var edge = BooleanArray(0)
    private var acc = IntArray(0)

    /** Diagnostics from the last search (for tests and tuning). */
    var lastEdgeCount = 0
        private set
    var lastPeakCount = 0
        private set
    var lastBestScore = 0f
        private set

    fun detect(frame: PixelFrame, config: DetectionConfig): List<Detection> {
        val out = ArrayList<Detection>()
        for (c in candidates(frame, config)) {
            val strong = c.voteScore >= config.minVoteScore
            val rimRoute = !strong && c.voteScore >= config.minRimScore
            val fullRimRoute = !strong && !rimRoute && c.voteScore >= config.minFullRimScore && c.coverage >= 0.95f
            if (!strong && !rimRoute && !fullRimRoute) continue
            if (c.coverage < config.minCoverage) continue
            if (c.interiorStd < config.minInteriorStd) continue
            val recognition = 0.5f * c.coverage +
                0.3f * min(1f, c.voteScore / 4f) +
                0.2f * min(1f, c.interiorStd / 60f)
            if (recognition < config.minRecognition) continue
            val cls = classify(frame, c, config)
            if (rimRoute && (cls.first == IndicatorType.UNKNOWN || cls.second < config.minRimConfidence)) continue
            if (fullRimRoute && (cls.first == IndicatorType.UNKNOWN || cls.second < config.minFullRimConfidence)) continue
            out.add(
                Detection(
                    type = cls.first,
                    x = (c.cx + 0.5f) / frame.width,
                    y = (c.cy + 0.5f) / frame.height,
                    radius = c.r / frame.width,
                    recognitionConfidence = recognition.coerceIn(0f, 1f),
                    colorConfidence = cls.second,
                    pixelCount = (PI * c.r * c.r).toInt(),
                    appearance = Appearance.describe(frame, c.cx, c.cy, c.r)
                )
            )
        }
        return out
    }

    /** All circles passing the geometric search, with their measurements (also used by tests). */
    fun candidates(frame: PixelFrame, config: DetectionConfig): List<CircleCandidate> {
        val w = frame.width
        val h = frame.height
        val n = w * h
        if (lum.size != n) {
            lum = FloatArray(n)
            ex = FloatArray(n)
            ey = FloatArray(n)
            edge = BooleanArray(n)
        }
        for (i in 0 until n) {
            val c = frame.pixels[i]
            lum[i] = 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
        }

        val rMin = max(6, (config.minRadiusFrac * w).roundToInt())
        val rMax = max(rMin + 1, (config.maxRadiusFrac * w).roundToInt())
        val nr = rMax - rMin + 1
        if (acc.size != nr * n) acc = IntArray(nr * n) else acc.fill(0)

        // 1 + 2: edges and votes
        var edgeCount = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val gx = (lum[i - w + 1] + 2 * lum[i + 1] + lum[i + w + 1]) -
                    (lum[i - w - 1] + 2 * lum[i - 1] + lum[i + w - 1])
                val gy = (lum[i + w - 1] + 2 * lum[i + w] + lum[i + w + 1]) -
                    (lum[i - w - 1] + 2 * lum[i - w] + lum[i - w + 1])
                val mag = sqrt(gx * gx + gy * gy)
                if (mag < config.edgeThreshold) {
                    edge[i] = false
                    continue
                }
                edge[i] = true
                edgeCount++
                val ux = gx / mag
                val uy = gy / mag
                ex[i] = ux
                ey[i] = uy
                for (ri in 0 until nr) {
                    val r = (rMin + ri).toFloat()
                    val ox = ux * r
                    val oy = uy * r
                    var cx = (x + ox).roundToInt()
                    var cy = (y + oy).roundToInt()
                    if (cx in 0 until w && cy in 0 until h) acc[ri * n + cy * w + cx]++
                    cx = (x - ox).roundToInt()
                    cy = (y - oy).roundToInt()
                    if (cx in 0 until w && cy in 0 until h) acc[ri * n + cy * w + cx]++
                }
            }
        }
        lastEdgeCount = edgeCount
        if (edgeCount == 0) return emptyList()

        // peaks: radius and 3x3 spatial smoothing tolerate small gradient noise
        // Only peaks that could still reach the final vote threshold are worth keeping.
        val minPeak = min(0.7f * config.minVoteScore, config.minFullRimScore)
        class Peak(val x: Int, val y: Int, val r: Int, val score: Float)
        val peaks = ArrayList<Peak>()
        for (ri in 0 until nr) {
            val r = rMin + ri
            val circ = (2.0 * PI * r).toFloat()
            val low = max(3, (0.03f * circ).toInt())
            for (y in 1 until h - 1) {
                for (x in 1 until w - 1) {
                    if (acc[ri * n + y * w + x] < low) continue
                    var sum = 0
                    for (dr in -1..1) {
                        val rr = ri + dr
                        if (rr < 0 || rr >= nr) continue
                        for (dy in -1..1) for (dx in -1..1) sum += acc[rr * n + (y + dy) * w + (x + dx)]
                    }
                    val sc = sum / circ
                    if (sc >= minPeak) peaks.add(Peak(x, y, r, sc))
                }
            }
        }
        peaks.sortByDescending { it.score }
        lastPeakCount = peaks.size
        lastBestScore = if (peaks.isEmpty()) 0f else peaks[0].score

        // non-maximum suppression, then verification
        val kept = ArrayList<Peak>()
        for (p in peaks) {
            if (kept.size >= 12) break
            if (kept.any { hypot((it.x - p.x).toFloat(), (it.y - p.y).toFloat()) < 1.4f * max(it.r, p.r) }) continue
            kept.add(p)
        }
        val result = ArrayList<CircleCandidate>()
        for (p in kept) {
            val cov = coverage(p.x.toFloat(), p.y.toFloat(), p.r.toFloat(), w, h)
            val std = interiorStd(p.x, p.y, p.r, w, h)
            result.add(CircleCandidate(p.x.toFloat(), p.y.toFloat(), p.r.toFloat(), p.score, cov, std))
        }
        return result
    }

    private fun coverage(cx: Float, cy: Float, r: Float, w: Int, h: Int): Float {
        val steps = 48
        var covered = 0
        for (k in 0 until steps) {
            val a = 2.0 * PI * k / steps
            val dxn = cos(a).toFloat()
            val dyn = sin(a).toFloat()
            var hit = false
            var d = -2.5f
            while (d <= 2.5f && !hit) {
                val px = (cx + (r + d) * dxn).roundToInt()
                val py = (cy + (r + d) * dyn).roundToInt()
                if (px in 1 until w - 1 && py in 1 until h - 1) {
                    val i = py * w + px
                    if (edge[i] && Math.abs(ex[i] * dxn + ey[i] * dyn) >= 0.6f) hit = true
                }
                d += 1f
            }
            if (hit) covered++
        }
        return covered.toFloat() / steps
    }

    private fun interiorStd(cx: Int, cy: Int, r: Int, w: Int, h: Int): Float {
        val rr = 0.75f * r
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in max(0, cy - r)..min(h - 1, cy + r)) {
            for (x in max(0, cx - r)..min(w - 1, cx + r)) {
                if (hypot((x - cx).toFloat(), (y - cy).toFloat()) > rr) continue
                val v = lum[y * w + x].toDouble()
                sum += v
                sumSq += v * v
                count++
            }
        }
        if (count < 10) return 0f
        val mean = sum / count
        return sqrt(max(0.0, sumSq / count - mean * mean)).toFloat()
    }

    /** Diagnostics/tests: classify one candidate with the given config. */
    fun classifyCandidate(frame: PixelFrame, c: CircleCandidate, config: DetectionConfig): Pair<IndicatorType, Float> =
        classify(frame, c, config)

    /**
     * Team from rim colour, measured on real icons: enemy = pink-red, ally = blue,
     * self = green. The rim may sit just inside or outside the dark outline, so a band is
     * scanned, and the colour must wrap around the icon: it has to cover at least a set share
     * of the sectors that are actually inside the frame (icons at the minimap edge are cut).
     * Reddish skin tones therefore do not count. Returns the type and a colour confidence
     * (0 when UNKNOWN: no team is claimed).
     */
    private fun classify(frame: PixelFrame, c: CircleCandidate, config: DetectionConfig): Pair<IndicatorType, Float> {
        val w = frame.width
        val h = frame.height
        val hv = FloatArray(3)
        val inner = 0.7f * c.r
        val outer = 1.3f * c.r
        var band = 0
        val counts = IntArray(3) // 0 enemy, 1 ally, 2 self
        val sectors = Array(3) { IntArray(12) }
        val x0 = max(0, (c.cx - outer).toInt())
        val x1 = min(w - 1, (c.cx + outer).toInt())
        val y0 = max(0, (c.cy - outer).toInt())
        val y1 = min(h - 1, (c.cy + outer).toInt())
        for (y in y0..y1) {
            for (x in x0..x1) {
                val d = hypot(x - c.cx, y - c.cy)
                if (d < inner || d > outer) continue
                band++
                val i = y * w + x
                ImageAnalyzer.pixelHsv(frame.pixels[i], hv)
                if (hv[1] < config.minSaturation || hv[2] < config.minValue) continue
                val hue = hv[0]
                val k = when {
                    hue >= 325f || hue <= 12f -> 0
                    hue in 192f..218f -> 1
                    hue in 95f..170f -> 2
                    else -> -1
                }
                if (k < 0) continue
                val a = (kotlin.math.atan2((y - c.cy).toDouble(), (x - c.cx).toDouble()) + PI) / (2.0 * PI)
                counts[k]++
                sectors[k][(a * 12).toInt().coerceIn(0, 11)]++
            }
        }
        if (band == 0) return Pair(IndicatorType.UNKNOWN, 0f)

        var inFrame = 0
        for (k in 0 until 12) {
            val ang = (k + 0.5) / 12.0 * 2.0 * PI - PI
            val px = c.cx + c.r * cos(ang)
            val py = c.cy + c.r * sin(ang)
            if (px >= 0 && px <= w - 1 && py >= 0 && py <= h - 1) inFrame++
        }
        val need = max(3, Math.ceil((config.classifySectorFraction * inFrame).toDouble()).toInt())
        val types = arrayOf(IndicatorType.ENEMY, IndicatorType.ALLY, IndicatorType.SELF)
        var best = -1
        var bestScore = 0f
        for (k in 0..2) {
            val secs = sectors[k].count { it >= 2 }
            val frac = counts[k].toFloat() / band
            if (secs < need || frac < config.classifyMinFraction) continue
            val others = max(counts[(k + 1) % 3], counts[(k + 2) % 3])
            if (counts[k] < 1.5f * others) continue
            val score = secs + frac
            if (score > bestScore) {
                bestScore = score
                best = k
            }
        }
        if (best < 0) return Pair(IndicatorType.UNKNOWN, 0f)
        val covered = sectors[best].count { it >= 2 }.toFloat() / max(1, inFrame)
        return Pair(types[best], min(1f, covered))
    }
}
