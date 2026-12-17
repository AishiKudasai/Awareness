package com.mlbb.mapawareness.capture

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.min

/**
 * Owns the VirtualDisplay and ImageReader for one MediaProjection session.
 * Phase 1: frames are received and immediately released (counted only).
 * Later phases hook frame processing in at [onFrameAvailable].
 */
class CaptureManager(
    private val context: Context,
    private val projection: MediaProjection,
    private val pipeline: MinimapPipeline,
    private val onProjectionStopped: () -> Unit
) {
    private var thread: HandlerThread? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    @Volatile private var stopped = false
    private var frames = 0L
    private var lastPublishMs = 0L
    private var width = 0
    private var height = 0

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (!stopped) onProjectionStopped()
        }
    }

    fun start() {
        val metrics = readDisplayMetrics()
        // MLBB is played in landscape; force landscape dimensions even if the
        // dashboard is currently in portrait.
        width = max(metrics.widthPixels, metrics.heightPixels)
        height = min(metrics.widthPixels, metrics.heightPixels)

        val t = HandlerThread("mlbb-capture").also { it.start() }
        thread = t
        val handler = Handler(t.looper)

        // Android 14+ requires a callback to be registered before createVirtualDisplay.
        projection.registerCallback(projectionCallback, handler)

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r ->
            val image = try {
                r.acquireLatestImage()
            } catch (e: Exception) {
                null
            }
            if (image != null) {
                try {
                    pipeline.onImage(image, SystemClock.elapsedRealtime())
                } catch (e: Exception) {
                    Log.e("CaptureManager", "frame analysis failed", e)
                } finally {
                    image.close() // always release the buffer
                }
                onFrameAvailable()
            }
        }, handler)
        imageReader = reader

        virtualDisplay = projection.createVirtualDisplay(
            "MLBBMapAwarenessCapture",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )

        CaptureState.update {
            CaptureSnapshot(CaptureStatus.RUNNING, width, height, 0, "Capturing")
        }
    }

    private fun onFrameAvailable() {
        frames++
        val now = SystemClock.elapsedRealtime()
        if (now - lastPublishMs >= 500) {
            lastPublishMs = now
            val count = frames
            CaptureState.update { it.copy(framesReceived = count) }
        }
    }

    fun requestSnapshot() = pipeline.requestSnapshot()

    /** Idempotent. Releases everything in the correct order. */
    fun stop() {
        if (stopped) return
        stopped = true
        imageReader?.setOnImageAvailableListener(null, null)
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        try {
            projection.unregisterCallback(projectionCallback)
            projection.stop()
        } catch (_: Exception) {
        }
        thread?.quitSafely()
        thread = null
    }

    private fun readDisplayMetrics(): DisplayMetrics {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val m = DisplayMetrics()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            m.widthPixels = bounds.width()
            m.heightPixels = bounds.height()
            m.densityDpi = context.resources.configuration.densityDpi
        } else {
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
        }
        return m
    }
}
