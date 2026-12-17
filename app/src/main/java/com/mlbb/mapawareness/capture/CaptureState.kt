package com.mlbb.mapawareness.capture

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class CaptureStatus { STOPPED, RUNNING, ERROR }

data class CaptureSnapshot(
    val status: CaptureStatus = CaptureStatus.STOPPED,
    val width: Int = 0,
    val height: Int = 0,
    val framesReceived: Long = 0,
    val message: String = ""
)

/** Process-wide capture state shared by the service, overlay and dashboard. */
object CaptureState {
    private val _state = MutableStateFlow(CaptureSnapshot())
    val state: StateFlow<CaptureSnapshot> = _state.asStateFlow()

    fun update(transform: (CaptureSnapshot) -> CaptureSnapshot) {
        _state.update(transform)
    }
}
