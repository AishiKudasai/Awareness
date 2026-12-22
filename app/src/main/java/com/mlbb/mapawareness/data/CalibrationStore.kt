package com.mlbb.mapawareness.data

import android.content.Context
import com.mlbb.mapawareness.vision.MinimapCalibration
import com.mlbb.mapawareness.vision.NormRect

/** Persists calibration as normalized values, so it survives resolution changes. */
class CalibrationStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("calibration", Context.MODE_PRIVATE)

    fun load(): MinimapCalibration {
        val d = MinimapCalibration()
        return MinimapCalibration(
            minimap = readRect("minimap", d.minimap),
            turtle = readRect("turtle", d.turtle),
            lord = readRect("lord", d.lord),
            sensitivity = prefs.getFloat("sensitivity", d.sensitivity).coerceIn(0f, 1f),
            intervalMs = prefs.getInt("analysisIntervalMs", d.intervalMs).coerceIn(50, 2000),
            missingExpirySec = prefs.getInt("missingExpirySec", d.missingExpirySec).coerceIn(10, 180),
            trailSec = prefs.getInt("trailSec", d.trailSec).coerceIn(5, 60),
            swapLaneSides = prefs.getBoolean("swapLaneSides", d.swapLaneSides)
        )
    }

    fun save(c: MinimapCalibration) {
        val e = prefs.edit()
        writeRect(e, "minimap", c.minimap)
        writeRect(e, "turtle", c.turtle)
        writeRect(e, "lord", c.lord)
        e.putFloat("sensitivity", c.sensitivity)
        e.putInt("analysisIntervalMs", c.intervalMs)
        e.putInt("missingExpirySec", c.missingExpirySec)
        e.putInt("trailSec", c.trailSec)
        e.putBoolean("swapLaneSides", c.swapLaneSides)
        e.apply()
    }

    fun reset() {
        prefs.edit().clear().apply()
    }

    private fun readRect(key: String, def: NormRect): NormRect = NormRect(
        prefs.getFloat(key + "_l", def.left),
        prefs.getFloat(key + "_t", def.top),
        prefs.getFloat(key + "_w", def.width),
        prefs.getFloat(key + "_h", def.height)
    ).clamped()

    private fun writeRect(e: android.content.SharedPreferences.Editor, key: String, r: NormRect) {
        e.putFloat(key + "_l", r.left)
        e.putFloat(key + "_t", r.top)
        e.putFloat(key + "_w", r.width)
        e.putFloat(key + "_h", r.height)
    }
}
