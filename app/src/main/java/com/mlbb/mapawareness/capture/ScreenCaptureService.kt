package com.mlbb.mapawareness.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.mlbb.mapawareness.MainActivity
import com.mlbb.mapawareness.R
import com.mlbb.mapawareness.data.CalibrationStore
import com.mlbb.mapawareness.overlay.RadarOverlayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service hosting the MediaProjection session and the floating radar.
 * (The radar is owned by this service so one foreground notification covers both;
 * this is a deliberate simplification of the suggested RadarOverlayService.)
 */
class ScreenCaptureService : Service() {

    private var captureManager: CaptureManager? = null
    private var overlay: RadarOverlayManager? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var shuttingDown = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val action: String? = intent.action
        if (action == ACTION_START) {
            startCapture(intent)
        } else if (action == ACTION_STOP) {
            shutdown(null)
        } else {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        // Must promote to foreground first, before anything can fail.
        createChannel()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        )

        if (captureManager != null) return // already running

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data = readResultData(intent)
        if (resultCode != Activity.RESULT_OK || data == null) {
            shutdown("Screen capture permission missing")
            return
        }

        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mpm.getMediaProjection(resultCode, data) ?: throw IllegalStateException("Screen capture permission was not accepted")
            val manager = CaptureManager(applicationContext, projection, MinimapPipeline(CalibrationStore(applicationContext))) { shutdown("Capture was stopped by the system") }
            manager.start()
            captureManager = manager

            val radar = RadarOverlayManager(
                this,
                onStopRequested = { shutdown(null) },
                onSnapshotRequested = { captureManager?.requestSnapshot() }
            )
            radar.show()
            overlay = radar
        } catch (e: Exception) {
            shutdown("Could not start: " + (e.message ?: e.javaClass.simpleName))
            return
        }

        scope.launch {
            CaptureState.state.collect { s ->
                overlay?.updateStatus(
                    listOf("Capture " + s.status.name + " " + s.width + "x" + s.height)
                )
            }
        }
        scope.launch {
            AnalysisState.state.collect { a -> overlay?.updateAnalysis(a) }
        }
    }

    /** Releases everything. Safe to call more than once. */
    private fun cleanup() {
        scope.cancel()
        captureManager?.stop()
        captureManager = null
        overlay?.hide()
        overlay = null
        AnalysisState.clear()
    }

    private fun shutdown(error: String?) {
        if (shuttingDown) return
        shuttingDown = true
        cleanup()
        CaptureState.update {
            CaptureSnapshot(
                status = if (error == null) CaptureStatus.STOPPED else CaptureStatus.ERROR,
                message = error ?: "Stopped"
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Screen capture", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, stopIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_radar)
            .setContentTitle("MLBB Map Awareness active")
            .setContentText("Reading the visible screen. Tap Stop to end.")
            .setContentIntent(openApp)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
    }

    @Suppress("DEPRECATION")
    private fun readResultData(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        else intent.getParcelableExtra(EXTRA_RESULT_DATA)

    companion object {
        private const val CHANNEL_ID = "capture"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.mlbb.mapawareness.START"
        const val ACTION_STOP = "com.mlbb.mapawareness.STOP"
        private const val EXTRA_RESULT_CODE = "resultCode"
        private const val EXTRA_RESULT_DATA = "resultData"

        fun startIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }

        fun stopIntent(context: Context): Intent =
            Intent(context, ScreenCaptureService::class.java).apply { action = ACTION_STOP }
    }
}
