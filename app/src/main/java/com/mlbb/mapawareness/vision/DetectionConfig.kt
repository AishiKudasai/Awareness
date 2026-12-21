package com.mlbb.mapawareness.vision

/**
 * Thresholds for hero-icon recognition, set from two real minimap screenshots analysed at
 * half resolution: all 7 real hero icons scored 3.34 or higher; every decoy (towers, bases,
 * jungle markers, Lord/Turtle markers, map pits) scored 2.46 or lower.
 * Radii are fractions of the minimap width
 * (measured on a real MLBB minimap: a hero portrait is about 0.12 of the width across,
 * i.e. radius about 0.06; towers are about 0.07 across and are NOT circles).
 */
data class DetectionConfig(
    val minRadiusFrac: Float = 0.045f,
    val maxRadiusFrac: Float = 0.085f,
    /** Sobel magnitude (0..~1000) above which a pixel counts as an edge. */
    val edgeThreshold: Float = 90f,
    /** Circle-vote score per circumference. */
    val minVoteScore: Float = 2.85f,
    /** Fraction of the circumference with a radial edge. */
    val minCoverage: Float = 0.75f,
    /** A portrait has detail inside; flat circles (map pits) do not. Luminance std dev, 0..255. */
    val minInteriorStd: Float = 21f,
    val minRecognition: Float = 0.62f,
    /**
     * Second route for icons partly covered by neighbours (lower vote score): accepted only if the
     * rim has a definite team colour wrapping round it. Measured: covered real heroes ~2.6, decoys
     * with a definite rim colour (blue-looking pits) <= 1.75, other decoys have no definite rim.
     */
    val minRimScore: Float = 2.2f,
    val minRimConfidence: Float = 0.8f,
    /**
     * Third route, for icons whose outline is mostly covered by another icon: very low vote score,
     * but a clean rim of ONE definite colour all the way round (every visible sector) and full
     * circle coverage. Measured: covered real hero 1.49; decoys that look like a rim <= 0.83 confidence.
     */
    val minFullRimScore: Float = 1.4f,
    val minFullRimConfidence: Float = 0.95f,
    /** Rim colours (hue, degrees), measured on real icons: enemy 330-360, ally 190-210, self 120-160. */
    val minSaturation: Float = 0.5f,
    val minValue: Float = 0.45f,
    /** Share of the scanned band that must be rim-coloured, and the share of visible sectors it must wrap. */
    val classifyMinFraction: Float = 0.10f,
    val classifySectorFraction: Float = 0.5f,
    /** Analyse at 1/downscale size. 2 is about 8x cheaper than 1 (measured: 143 ms on the phone at 1). */
    val downscale: Int = 2
) {
    companion object {
        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

        /** sensitivity 0 = strict, 1 = permissive. */
        fun forSensitivity(sensitivity: Float): DetectionConfig {
            val s = sensitivity.coerceIn(0f, 1f)
            return DetectionConfig(
                minVoteScore = lerp(3.1f, 2.6f, s),
                minCoverage = lerp(0.8f, 0.65f, s),
                minInteriorStd = lerp(26f, 16f, s),
                minRecognition = lerp(0.7f, 0.55f, s),
                minRimScore = lerp(2.4f, 2.0f, s),
                minRimConfidence = lerp(0.9f, 0.75f, s),
                minFullRimScore = lerp(1.5f, 1.2f, s),
                minFullRimConfidence = lerp(0.98f, 0.9f, s),
                classifyMinFraction = lerp(0.14f, 0.07f, s),
                classifySectorFraction = lerp(0.67f, 0.4f, s)
            )
        }
    }
}
