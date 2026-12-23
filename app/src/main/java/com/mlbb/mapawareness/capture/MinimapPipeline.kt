package com.mlbb.mapawareness.capture

import android.media.Image
import com.mlbb.mapawareness.data.CalibrationStore
import com.mlbb.mapawareness.intelligence.ThreatAnalyzer
import com.mlbb.mapawareness.intelligence.ThreatConfig
import com.mlbb.mapawareness.tracking.TrackingConfig
import com.mlbb.mapawareness.tracking.TrackingManager
import com.mlbb.mapawareness.vision.MinimapProcessor
import com.mlbb.mapawareness.vision.NormRect
import com.mlbb.mapawareness.vision.MinimapRegionDetector
import com.mlbb.mapawareness.vision.PixelFrame

/**
 * Glue between captured frames and the pure-Kotlin vision core.
 * Runs on the capture thread. Frames arriving faster than the configured
 * interval are skipped without being read.
 */
class MinimapPipeline(private val store: CalibrationStore) {
    private var calibration = store.load()
    private var lastReloadMs = 0L
    private var lastProcessMs = 0L
    private val processor = MinimapProcessor()
    private val tracker = TrackingManager()
    private var threat = ThreatAnalyzer()
    private var threatSwap = false
    private var lastMinimapRect: NormRect? = null
    private var pixels = IntArray(0)
    private var rowBuf = ByteArray(0)
    private var framesProcessed = 0L
    private var lastUsableMs = 0L
    @Volatile private var snapshotRequested = false

    fun requestSnapshot() {
        snapshotRequested = true
    }

    /** Returns true if the frame was analysed. The caller still owns (and closes) the image. */
    fun onImage(image: Image, nowMs: Long): Boolean {
        if (nowMs - lastReloadMs > 1000) {
            calibration = store.load()
            lastReloadMs = nowMs
            if (calibration.swapLaneSides != threatSwap) {
                threatSwap = calibration.swapLaneSides
                threat = ThreatAnalyzer(ThreatConfig(swapLaneSides = threatSwap))
            }
            tracker.updateConfig(
                TrackingConfig(
                    expireMs = calibration.missingExpirySec * 1000L,
                    trailMs = calibration.trailSec * 1000L,
                    swapLaneSides = calibration.swapLaneSides
                )
            )
            if (calibration.minimap != lastMinimapRect) {
                // Coordinates change meaning when the minimap box moves: old tracks are invalid.
                tracker.reset()
                threat.reset()
                lastMinimapRect = calibration.minimap
            }
        }
        if (snapshotRequested) {
            snapshotRequested = false
            AnalysisState.publishSnapshot(FrameCropper.snapshot(image, 640))
        }
        if (nowMs - lastProcessMs < calibration.intervalMs) return false
        lastProcessMs = nowMs

        val rect = calibration.minimap.toPixelRect(image.width, image.height) ?: return false
        val n = rect.width * rect.height
        if (pixels.size != n) pixels = IntArray(n)
        if (rowBuf.size < rect.width * 4) rowBuf = ByteArray(rect.width * 4)
        if (!FrameCropper.crop(image, rect, pixels, rowBuf)) return false

        val frame = PixelFrame(rect.width, rect.height, pixels)
        val usable = MinimapRegionDetector.looksUsable(frame)
        if (usable) {
            // After a long stretch without a readable minimap (loading screen, menu, previous game)
            // old tracks are meaningless: start clean instead of showing ghosts.
            if (lastUsableMs != 0L && nowMs - lastUsableMs > 5000) {
                tracker.reset()
                threat.reset()
            }
            lastUsableMs = nowMs
        }
        val analysis = if (usable) processor.process(frame, calibration, nowMs) else null
        // An unreadable crop carries no information: tracks are left untouched, not marked missing.
        val tracking = tracker.update(analysis)
        val threatReport = if (analysis != null) threat.update(tracking) else null

        val pw = 120
        val ph = (pw.toLong() * rect.height / rect.width).toInt().coerceAtLeast(1)
        val preview = IntArray(pw * ph)
        for (y in 0 until ph) {
            val sy = y * rect.height / ph
            for (x in 0 until pw) {
                preview[y * pw + x] = pixels[sy * rect.width + x * rect.width / pw]
            }
        }
        framesProcessed++
        AnalysisState.publish(AnalysisSnapshot(analysis, pw, ph, preview, usable, framesProcessed, if (analysis != null) tracking else null, threatReport))
        return true
    }
}
