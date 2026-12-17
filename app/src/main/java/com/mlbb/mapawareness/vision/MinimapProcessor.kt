package com.mlbb.mapawareness.vision

/** Runs the whole recognition pipeline on one cropped minimap. Pure Kotlin, no Android types. */
class MinimapProcessor(
    private val enemyDetector: EnemyDetector = EnemyDetector(),
    private val allyDetector: AllyDetector = AllyDetector(),
    private val objectiveDetector: ObjectiveDetector = ObjectiveDetector()
) {
    private var hsv: HsvImage? = null

    fun process(frame: PixelFrame, calibration: MinimapCalibration, timestampMs: Long): FrameAnalysis {
        val start = System.nanoTime()
        var img = hsv
        if (img == null || img.width != frame.width || img.height != frame.height) {
            img = HsvImage(frame.width, frame.height)
            hsv = img
        }
        ImageAnalyzer.toHsv(frame, img)

        val config = DetectionConfig.forSensitivity(calibration.sensitivity)
        val enemies = enemyDetector.detect(img, config)
        val allies = allyDetector.detect(img, config)
        val objectives = objectiveDetector.read(calibration, enemies, allies)
        val ms = (System.nanoTime() - start) / 1_000_000f
        return FrameAnalysis(timestampMs, frame.width, frame.height, enemies, allies, objectives, ms)
    }
}
