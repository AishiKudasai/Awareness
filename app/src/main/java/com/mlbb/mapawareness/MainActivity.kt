package com.mlbb.mapawareness

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mlbb.mapawareness.capture.CaptureSnapshot
import com.mlbb.mapawareness.capture.CaptureState
import com.mlbb.mapawareness.capture.CaptureStatus
import com.mlbb.mapawareness.capture.ScreenCaptureService
import com.mlbb.mapawareness.ui.CalibrationActivity
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var startButton: Button
    private lateinit var stopButton: Button

    private val overlaySettingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            render(CaptureState.state.value)
        }

    private val notificationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // Capture works without the notification permission; continue either way.
            requestProjection()
        }

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                ContextCompat.startForegroundService(
                    this, ScreenCaptureService.startIntent(this, result.resultCode, data)
                )
            } else {
                Toast.makeText(this, "Screen capture permission was not granted", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        statusText = findViewById(R.id.statusText)
        startButton = findViewById(R.id.startButton)
        stopButton = findViewById(R.id.stopButton)

        startButton.setOnClickListener { onStartClicked() }
        findViewById<Button>(R.id.calibrateButton).setOnClickListener {
            startActivity(Intent(this, CalibrationActivity::class.java))
        }
        stopButton.setOnClickListener { startService(ScreenCaptureService.stopIntent(this)) }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                CaptureState.state.collect { render(it) }
            }
        }
    }

    private fun onStartClicked() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow \"Display over other apps\", then press Start again", Toast.LENGTH_LONG).show()
            overlaySettingsLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName))
            )
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        requestProjection()
    }

    private fun requestProjection() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Ask for full-screen capture rather than a single app window.
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mpm.createScreenCaptureIntent()
        }
        projectionLauncher.launch(intent)
    }

    private fun render(s: CaptureSnapshot) {
        val overlayOk = Settings.canDrawOverlays(this)
        statusText.text = buildString {
            appendLine("Overlay permission: " + if (overlayOk) "granted" else "NOT granted")
            appendLine("Capture: " + s.status.name)
            if (s.status == CaptureStatus.RUNNING) {
                appendLine("Size: " + s.width + "x" + s.height)
                appendLine("Frames received: " + s.framesReceived)
            }
            if (s.message.isNotEmpty()) appendLine("Note: " + s.message)
        }.trimEnd()
        startButton.isEnabled = s.status != CaptureStatus.RUNNING
        stopButton.isEnabled = s.status == CaptureStatus.RUNNING
    }
}
