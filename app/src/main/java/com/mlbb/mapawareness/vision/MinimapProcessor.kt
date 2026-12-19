package com.mlbb.mapawareness.vision

/** Runs the whole recognition pipeline on one cropped minimap. Pure Kotlin, no Android types. */
class MinimapProcessor(
    private val heroDetector: HeroIconDetector = HeroIconDetector(),
    private val objectiveDetector: ObjectiveDetector = ObjectiveDetector()
) {
    private var scaledBuf = IntArray(0)

    fun process(frame: PixelFrame, calibration: MinimapCalibration, timestampMs: Long): FrameAnalysis {
        val start = System.nanoTime()
        val config = DetectionConfig.forSensitivity(calibration.sensitivity)

        // Analyse a smaller copy: all positions are normalized, so results are unaffected.
        val work = if (config.downscale > 1) {
            val f = ImageAnalyzer.downscale(frame, config.downscale, scaledBuf)
            scaledBuf = f.pixels
            f
        } else frame

        val heroes = heroDetector.detect(work, config)
        val enemies = heroes.filter { it.type == IndicatorType.ENEMY }
        val allies = heroes.filter { it.type == IndicatorType.ALLY }
        val self = heroes.filter { it.type == IndicatorType.SELF }
        val unclassified = heroes.filter { it.type == IndicatorType.UNKNOWN }
        val objectives = objectiveDetector.read(calibration, enemies, allies, unclassified)
        val ms = (System.nanoTime() - start) / 1_000_000f
        return FrameAnalysis(timestampMs, frame.width, frame.height, enemies, allies, objectives, ms, unclassified, self)
    }
}
