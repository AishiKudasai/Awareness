package com.mlbb.mapawareness.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.mlbb.mapawareness.capture.AnalysisSnapshot
import kotlin.math.max

/** Adds, moves and removes the floating radar window. Requires the overlay permission. */
class RadarOverlayManager(
    private val context: Context,
    private val onStopRequested: () -> Unit,
    private val onSnapshotRequested: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private var radarView: RadarView? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var minimized = false

    fun show() {
        if (root != null) return
        val dm = context.resources.displayMetrics
        fun dp(v: Int) = (v * dm.density).toInt()

        val radar = RadarView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(220), dp(284))
        }

        val title = TextView(context).apply {
            text = "MLBB RADAR"
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
        }
        fun headerButton(label: String, action: () -> Unit) = TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(36))
            setOnClickListener { action() }
        }
        val snapButton = headerButton("SNAP") { onSnapshotRequested() }.apply {
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(36))
        }
        val minimizeButton = headerButton("\u2013") { toggleMinimized() }
        val closeButton = headerButton("\u2715") { onStopRequested() }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#16243F"))
            addView(title)
            addView(snapButton)
            addView(minimizeButton)
            addView(closeButton)
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(dp(220), dp(36)))
            addView(radar)
        }

        val screenW = max(dm.widthPixels, dm.heightPixels)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenW - dp(220) - dp(24) // right side: MLBB's minimap is top-left
            y = dp(48)
        }

        // Drag by the title area.
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        title.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = e.rawX
                    touchY = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (e.rawX - touchX).toInt()
                    params.y = startY + (e.rawY - touchY).toInt()
                    root?.let { windowManager.updateViewLayout(it, params) }
                }
            }
            true
        }

        windowManager.addView(container, params)
        root = container
        radarView = radar
        windowParams = params
    }

    fun updateStatus(lines: List<String>) {
        radarView?.setStatus(lines)
    }

    fun updateAnalysis(snapshot: AnalysisSnapshot?) {
        radarView?.setAnalysis(snapshot)
    }

    private fun toggleMinimized() {
        minimized = !minimized
        radarView?.visibility = if (minimized) android.view.View.GONE else android.view.View.VISIBLE
        val r = root
        val p = windowParams
        if (r != null && p != null) windowManager.updateViewLayout(r, p)
    }

    /** Idempotent. */
    fun hide() {
        root?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        root = null
        radarView = null
        windowParams = null
    }
}
