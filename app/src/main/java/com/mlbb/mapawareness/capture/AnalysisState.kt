package com.mlbb.mapawareness.capture

import com.mlbb.mapawareness.intelligence.ThreatReport
import com.mlbb.mapawareness.tracking.TrackingSnapshot
import com.mlbb.mapawareness.vision.FrameAnalysis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A downscaled full-screen image used only on the calibration screen. */
class SnapshotImage(val width: Int, val height: Int, val pixels: IntArray)

/**
 * Latest analysis. [analysis] is null when the crop did not look like a usable
 * minimap: in that case nothing is reported rather than guessing.
 */
class AnalysisSnapshot(
    val analysis: FrameAnalysis?,
    val previewWidth: Int,
    val previewHeight: Int,
    val preview: IntArray,
    val minimapUsable: Boolean,
    val framesProcessed: Long,
    val tracking: TrackingSnapshot?,
    val threat: ThreatReport? = null
)

object AnalysisState {
    private val _state = MutableStateFlow<AnalysisSnapshot?>(null)
    val state: StateFlow<AnalysisSnapshot?> = _state.asStateFlow()

    private val _snapshot = MutableStateFlow<SnapshotImage?>(null)
    val snapshot: StateFlow<SnapshotImage?> = _snapshot.asStateFlow()

    fun publish(s: AnalysisSnapshot) {
        _state.value = s
    }

    fun publishSnapshot(s: SnapshotImage?) {
        if (s != null) _snapshot.value = s
    }

    fun clear() {
        _state.value = null
    }
}
