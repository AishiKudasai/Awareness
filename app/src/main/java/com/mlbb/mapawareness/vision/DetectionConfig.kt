package com.mlbb.mapawareness.vision

/**
 * Thresholds for hero-icon recognition. Score/coverage defaults were set from one real
 * minimap: the player hero scored ~1.95 (coverage 0.90-0.96); towers, bases, the Lord and
 * Turtle markers and map pits scored 1.21 or lower.
 * Radii are fractions of the minimap width
 * (measured on a real MLBB minimap: a hero portrait is about 0.12 of the width across,
 * i.e. radius about 0.06; towers are about 0.07 across and are NOT circles).
 */
data class DetectionConfig(
    val minRadiusFrac: Float = 0.045f,
    val maxRadiusFrac: Float = 0.085f,
    /** Sobel magnitude (0..~1000) above which a pixel counts as an edge. */
    val edgeThreshold: Float = 110f,
    /** Circle-vote score per circumference. */
    val minVoteScore: Float = 1.5f,
    /** Fraction of the circumference with a radial edge. */
    val minCoverage: Float = 0.72f,
    /** A portrait has detail inside; flat circles (map pits) do not. Luminance std dev, 0..255. */
    val minInteriorStd: Float = 22f,
    val minRecognition: Float = 0.6f,
    /** Rim colour classification (hue in degrees). Measured: red ~351..3, blue ~192..206. */
    val minSaturation: Float = 0.5f,
    val minValue: Float = 0.45f,
    /** Share of the scanned band that must be team-coloured, and in how many of 12 sectors. */
    val classifyMinFraction: Float = 0.10f,
    val classifyMinSectors: Int = 6
) {
    companion object {
        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

        /** sensitivity 0 = strict, 1 = permissive. */
        fun forSensitivity(sensitivity: Float): DetectionConfig {
            val s = sensitivity.coerceIn(0f, 1f)
            return DetectionConfig(
                minVoteScore = lerp(1.8f, 1.2f, s),
                minCoverage = lerp(0.85f, 0.6f, s),
                minInteriorStd = lerp(30f, 15f, s),
                minRecognition = lerp(0.7f, 0.5f, s),
                classifyMinFraction = lerp(0.14f, 0.07f, s),
                classifyMinSectors = lerp(8f, 5f, s).toInt()
            )
        }
    }
}
