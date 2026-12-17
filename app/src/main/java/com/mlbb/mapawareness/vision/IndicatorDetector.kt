package com.mlbb.mapawareness.vision

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Tunable thresholds. All size limits are fractions of the minimap width. */
data class DetectionConfig(
    val minSaturation: Float,
    val minValue: Float,
    val minRecognition: Float,
    val minDiameterFrac: Float = 0.055f,
    val maxDiameterFrac: Float = 0.17f,
    val minAspect: Float = 0.6f,
    val minRingCoverage: Float = 0.6f,
    val sectors: Int = 12
) {
    companion object {
        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

        /** sensitivity 0 = strict, 1 = permissive. */
        fun forSensitivity(sensitivity: Float): DetectionConfig {
            val s = sensitivity.coerceIn(0f, 1f)
            return DetectionConfig(
                minSaturation = lerp(0.65f, 0.40f, s),
                minValue = lerp(0.55f, 0.35f, s),
                minRecognition = lerp(0.72f, 0.50f, s)
            )
        }
    }
}

/**
 * Finds hero-indicator-like shapes of one team colour.
 * A red or blue pixel alone is never accepted: a blob must be roughly round,
 * in the expected size range, and its border must cover most of a circle
 * (a ring) or fill it (a disc). Lines, specks and map decorations fail this.
 */
open class IndicatorDetector(
    private val type: IndicatorType,
    private val hueMin: Float,
    private val hueMax: Float
) {
    fun profile(config: DetectionConfig) =
        ColorProfile(hueMin, hueMax, config.minSaturation, config.minValue)

    fun detect(hsv: HsvImage, config: DetectionConfig): List<Detection> {
        val w = hsv.width
        val h = hsv.height
        val mask = ImageAnalyzer.buildMask(hsv, profile(config))
        val blobs = ImageAnalyzer.findBlobs(mask, w, h)
        val minD = max(6f, config.minDiameterFrac * w)
        val maxD = config.maxDiameterFrac * w
        val found = ArrayList<Detection>()

        for (b in blobs) {
            val bw = b.width
            val bh = b.height
            val diameter = (bw + bh) / 2f
            if (diameter < minD || diameter > maxD) continue
            val aspect = min(bw, bh).toFloat() / max(bw, bh).toFloat()
            if (aspect < config.minAspect) continue

            val cx = (b.minX + b.maxX) / 2f
            val cy = (b.minY + b.maxY) / 2f
            val radius = max(bw, bh) / 2f
            val bins = IntArray(config.sectors)
            var satSum = 0f
            for (idx in b.pixels) {
                satSum += hsv.s[idx]
                val dx = (idx % w) - cx
                val dy = (idx / w) - cy
                val d = sqrt(dx * dx + dy * dy)
                if (d >= 0.55f * radius) {
                    val a = (atan2(dy, dx) + PI.toFloat()) / (2f * PI.toFloat())
                    bins[(a * config.sectors).toInt().coerceIn(0, config.sectors - 1)]++
                }
            }
            val coverage = bins.count { it >= 2 }.toFloat() / config.sectors
            if (coverage < config.minRingCoverage) continue

            val mid = (minD + maxD) / 2f
            val half = (maxD - minD) / 2f
            val sizeScore = (1f - 0.6f * abs(diameter - mid) / half).coerceIn(0.4f, 1f)
            val recognition = 0.5f * coverage + 0.3f * aspect + 0.2f * sizeScore
            if (recognition < config.minRecognition) continue

            found.add(
                Detection(
                    type = type,
                    x = (cx + 0.5f) / w,
                    y = (cy + 0.5f) / h,
                    radius = radius / w,
                    recognitionConfidence = recognition.coerceIn(0f, 1f),
                    colorConfidence = (satSum / b.count).coerceIn(0f, 1f),
                    pixelCount = b.count
                )
            )
        }
        return removeOverlaps(found)
    }

    /** Keeps the more confident of two detections that sit on top of each other. */
    private fun removeOverlaps(list: List<Detection>): List<Detection> {
        val sorted = list.sortedByDescending { it.recognitionConfidence }
        val kept = ArrayList<Detection>()
        for (d in sorted) {
            val dup = kept.any {
                val dx = it.x - d.x
                val dy = it.y - d.y
                sqrt(dx * dx + dy * dy) < 0.5f * max(it.radius, d.radius)
            }
            if (!dup) kept.add(d)
        }
        return kept
    }
}
