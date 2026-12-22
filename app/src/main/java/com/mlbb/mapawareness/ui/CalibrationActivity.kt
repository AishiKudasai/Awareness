package com.mlbb.mapawareness.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.mlbb.mapawareness.capture.AnalysisState
import com.mlbb.mapawareness.data.CalibrationStore
import com.mlbb.mapawareness.vision.MinimapCalibration
import com.mlbb.mapawareness.vision.NormRect

/**
 * Manual calibration. Workflow:
 * 1. Start capture, open MLBB, tap SNAP on the radar.
 * 2. Come back here and tap "Load snapshot".
 * 3. Pick Minimap / Turtle / Lord and adjust the sliders until the outline fits.
 * Every change is saved immediately and picked up by a running capture within about a second.
 * Objective regions are positioned relative to the minimap rectangle.
 */
class CalibrationActivity : AppCompatActivity() {

    private lateinit var store: CalibrationStore
    private lateinit var cal: MinimapCalibration
    private lateinit var preview: RegionPreviewView
    private lateinit var seekX: SeekBar
    private lateinit var seekY: SeekBar
    private lateinit var seekW: SeekBar
    private lateinit var seekH: SeekBar
    private lateinit var seekSens: SeekBar
    private lateinit var seekInterval: SeekBar
    private lateinit var labelX: TextView
    private lateinit var labelY: TextView
    private lateinit var labelW: TextView
    private lateinit var labelH: TextView
    private lateinit var labelSens: TextView
    private lateinit var labelInterval: TextView
    private lateinit var seekExpiry: SeekBar
    private lateinit var seekTrail: SeekBar
    private lateinit var labelExpiry: TextView
    private lateinit var labelTrail: TextView
    private lateinit var swapBox: CheckBox
    private var bitmap: Bitmap? = null
    private var target = 0 // 0 = minimap, 1 = turtle, 2 = lord
    private var updating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = CalibrationStore(this)
        cal = store.load()
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }

        fun label(t: String, size: Float = 13f) = TextView(this).apply {
            text = t
            setTextColor(Color.WHITE)
            textSize = size
            setPadding(0, dp(8), 0, 0)
        }

        fun seek(max: Int): SeekBar = SeekBar(this).apply {
            this.max = max
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) onSliderChanged()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        root.addView(label("MINIMAP CALIBRATION", 20f))
        root.addView(
            label(
                "1) Start capture, open MLBB, tap SNAP on the radar.\n" +
                    "2) Return here and tap Load snapshot.\n" +
                    "3) Adjust until the green box matches the minimap.\n" +
                    "Orange boxes are Turtle/Lord regions (unverified starting estimates)."
            )
        )

        val load = Button(this).apply {
            text = "Load snapshot"
            setOnClickListener { loadSnapshot() }
        }
        root.addView(load)

        preview = RegionPreviewView(this)
        root.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val names = listOf("Minimap", "Turtle", "Lord")
        names.forEachIndexed { i, n ->
            group.addView(RadioButton(this).apply {
                text = n
                id = View.generateViewId()
                setTextColor(Color.WHITE)
                isChecked = i == 0
                setOnClickListener {
                    target = i
                    syncSliders()
                }
            })
        }
        root.addView(group)

        labelX = label(""); seekX = seek(1000); root.addView(labelX); root.addView(seekX)
        labelY = label(""); seekY = seek(1000); root.addView(labelY); root.addView(seekY)
        labelW = label(""); seekW = seek(1000); root.addView(labelW); root.addView(seekW)
        labelH = label(""); seekH = seek(1000); root.addView(labelH); root.addView(seekH)

        root.addView(label("DETECTION", 16f))
        labelSens = label(""); seekSens = seek(100); root.addView(labelSens); root.addView(seekSens)
        labelInterval = label(""); seekInterval = seek(950); root.addView(labelInterval); root.addView(seekInterval)

        root.addView(label("HISTORY", 16f))
        labelExpiry = label(""); seekExpiry = seek(170); root.addView(labelExpiry); root.addView(seekExpiry)
        labelTrail = label(""); seekTrail = seek(55); root.addView(labelTrail); root.addView(seekTrail)

        root.addView(label("LANES", 16f))
        root.addView(label("Roles are estimated from where each enemy is seen. EXP = top-left lane, Gold = bottom-right lane. Tick the box if your map is the other way round."))
        swapBox = CheckBox(this).apply {
            text = "Swap EXP / Gold lane sides"
            setTextColor(Color.WHITE)
            isChecked = cal.swapLaneSides
            setOnCheckedChangeListener { _, checked ->
                if (!updating) {
                    cal = cal.copy(swapLaneSides = checked)
                    store.save(cal)
                }
            }
        }
        root.addView(swapBox)

        val reset = Button(this).apply {
            text = "Reset all calibration"
            setOnClickListener {
                store.reset()
                cal = store.load()
                syncSliders()
                Toast.makeText(this@CalibrationActivity, "Calibration reset", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(reset)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1426"))
            addView(root)
        })

        loadSnapshot(silent = true)
        syncSliders()
    }

    private fun loadSnapshot(silent: Boolean = false) {
        val s = AnalysisState.snapshot.value
        if (s == null) {
            if (!silent) {
                Toast.makeText(this, "No snapshot yet: tap SNAP on the radar while MLBB is open", Toast.LENGTH_LONG).show()
            }
            return
        }
        bitmap = Bitmap.createBitmap(s.pixels, s.width, s.height, Bitmap.Config.ARGB_8888)
        preview.setData(bitmap, cal)
    }

    private fun currentRect(): NormRect = when (target) {
        0 -> cal.minimap
        1 -> cal.turtle
        else -> cal.lord
    }

    /** Push current values into the sliders without triggering saves. */
    private fun syncSliders() {
        updating = true
        val r = currentRect()
        seekX.progress = (r.left * 1000).toInt()
        seekY.progress = (r.top * 1000).toInt()
        seekW.progress = (r.width * 1000).toInt()
        seekH.progress = (r.height * 1000).toInt()
        seekSens.progress = (cal.sensitivity * 100).toInt()
        seekInterval.progress = cal.intervalMs - 50
        seekExpiry.progress = cal.missingExpirySec - 10
        seekTrail.progress = cal.trailSec - 5
        swapBox.isChecked = cal.swapLaneSides
        updating = false
        refreshLabels()
        preview.setData(bitmap, cal)
    }

    private fun onSliderChanged() {
        if (updating) return
        val rect = NormRect(
            seekX.progress / 1000f, seekY.progress / 1000f,
            seekW.progress / 1000f, seekH.progress / 1000f
        ).clamped()
        cal = when (target) {
            0 -> cal.copy(minimap = rect)
            1 -> cal.copy(turtle = rect)
            else -> cal.copy(lord = rect)
        }.copy(
            sensitivity = seekSens.progress / 100f,
            intervalMs = 50 + seekInterval.progress,
            missingExpirySec = 10 + seekExpiry.progress,
            trailSec = 5 + seekTrail.progress
        )
        store.save(cal)
        refreshLabels()
        preview.setData(bitmap, cal)
    }

    private fun pct(v: Int) = (v / 10f).toString() + "%"

    private fun refreshLabels() {
        val scope = if (target == 0) "of screen" else "of minimap"
        labelX.text = "Left: " + pct(seekX.progress) + " " + scope
        labelY.text = "Top: " + pct(seekY.progress) + " " + scope
        labelW.text = "Width: " + pct(seekW.progress) + " " + scope
        labelH.text = "Height: " + pct(seekH.progress) + " " + scope
        labelSens.text = "Detection sensitivity: " + seekSens.progress + "%  (higher = more detections, more false positives)"
        labelInterval.text = "Analyse every: " + (50 + seekInterval.progress) + " ms  (lower = smoother, uses more battery)"
        labelExpiry.text = "Forget unobserved indicators after: " + (10 + seekExpiry.progress) + " s"
        labelTrail.text = "Movement trail length: " + (5 + seekTrail.progress) + " s"
    }
}
