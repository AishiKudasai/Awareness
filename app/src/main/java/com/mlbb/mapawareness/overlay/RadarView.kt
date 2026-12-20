package com.mlbb.mapawareness.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import com.mlbb.mapawareness.capture.AnalysisSnapshot
import com.mlbb.mapawareness.tracking.TrackSnapshot
import com.mlbb.mapawareness.tracking.Visibility
import com.mlbb.mapawareness.vision.Detection
import com.mlbb.mapawareness.vision.IndicatorType
import com.mlbb.mapawareness.vision.ObjectiveId
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Radar canvas. Shows the analysed minimap crop, the Turtle/Lord regions, faint circles for
 * raw per-frame detections, and bold labelled rings for confirmed tracks that are VISIBLE now.
 * Yellow arrows are movement ESTIMATES from past observations. Tracks that are not visible
 * are not drawn here; their handling is added in Phase 4.
 */
class RadarView(context: Context) : View(context) {

    private var statusLines: List<String> = listOf("Waiting for capture...")
    private var snapshot: AnalysisSnapshot? = null
    private var bitmap: Bitmap? = null
    private val density = resources.displayMetrics.density

    private fun stroke(color: String, widthDp: Float, alpha: Int = 255) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.parseColor(color)
            this.alpha = alpha
            style = Paint.Style.STROKE
            strokeWidth = widthDp * density
        }

    private val bg = Paint().apply { color = Color.parseColor("#0B1426") }
    private val bitmapPaint = Paint().apply { isFilterBitmap = false }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C8D6EE")
        textSize = 11f * density
        typeface = Typeface.MONOSPACE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 10f * density
        typeface = Typeface.DEFAULT_BOLD
    }
    private val rawEnemy = stroke("#FF4D4D", 1f, 110)
    private val rawAlly = stroke("#3D8BFF", 1f, 110)
    private val trackEnemy = stroke("#FF4D4D", 2.5f)
    private val trackAlly = stroke("#3D8BFF", 2.5f)
    private val rawUnknown = stroke("#FFFFFF", 1f, 110)
    private val rawSelf = stroke("#3DDC84", 1f, 110)
    private val trackSelf = stroke("#3DDC84", 2.5f)
    private val trailPaint = stroke("#FFFFFF", 2.5f)
    private val trailOutline = stroke("#000000", 4.5f, 150)
    private val trailDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private fun dashed(color: String) = stroke(color, 2f, 150).apply {
        pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
    }
    private val lostEnemy = dashed("#FF4D4D")
    private val lostAlly = dashed("#3D8BFF")
    private val lostSelf = dashed("#3DDC84")
    private val lostUnknown = dashed("#FFFFFF")
    private val colEnemy = Color.parseColor("#FF8585")
    private val colAlly = Color.parseColor("#85B8FF")
    private val colSelf = Color.parseColor("#7DFFB0")
    private val colUnknown = Color.WHITE
    private val trackUnknown = stroke("#FFFFFF", 2.5f)
    private val estimate = stroke("#FFD54F", 2f)
    private val regionPaint = stroke("#FF9800", 1.5f).apply {
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }

    fun setStatus(lines: List<String>) {
        statusLines = lines
        invalidate()
    }

    fun setAnalysis(s: AnalysisSnapshot?) {
        snapshot = s
        if (s != null) {
            var b = bitmap
            if (b == null || b.width != s.previewWidth || b.height != s.previewHeight) {
                b = Bitmap.createBitmap(s.previewWidth, s.previewHeight, Bitmap.Config.ARGB_8888)
                bitmap = b
            }
            b.setPixels(s.preview, 0, s.previewWidth, 0, 0, s.previewWidth, s.previewHeight)
        } else {
            bitmap = null
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        val footerH = 80f * density
        val availH = height - footerH
        val s = snapshot
        val b = bitmap

        if (s != null && b != null) {
            val aspect = s.previewHeight.toFloat() / s.previewWidth
            val mapW = min(width.toFloat(), availH / aspect)
            val mapH = mapW * aspect
            val left = (width - mapW) / 2f
            canvas.drawBitmap(b, null, RectF(left, 0f, left + mapW, mapH), bitmapPaint)

            val a = s.analysis
            if (a != null) {
                for (o in a.objectives) {
                    val r = o.region
                    canvas.drawRect(
                        left + r.left * mapW, r.top * mapH,
                        left + (r.left + r.width) * mapW, (r.top + r.height) * mapH, regionPaint
                    )
                    canvas.drawText(
                        if (o.id == ObjectiveId.TURTLE) "T" else "L",
                        left + r.left * mapW + 3f * density, r.top * mapH + 12f * density, text
                    )
                }
                a.enemies.forEach { rawCircle(canvas, it, rawEnemy, left, mapW, mapH) }
                a.allies.forEach { rawCircle(canvas, it, rawAlly, left, mapW, mapH) }
                a.unclassified.forEach { rawCircle(canvas, it, rawUnknown, left, mapW, mapH) }
                a.self.forEach { rawCircle(canvas, it, rawSelf, left, mapW, mapH) }
            }
            val tracks = s.tracking?.tracks ?: emptyList()
            tracks.forEach {
                if (it.visibility == Visibility.VISIBLE) drawTrack(canvas, it, left, mapW, mapH)
                else drawLastKnown(canvas, it, left, mapW, mapH)
            }
            // Trails go on top of the rings, with a dark outline, so short movements stay visible.
            tracks.forEach { drawTrail(canvas, it, left, mapW, mapH) }
        } else {
            canvas.drawText("No minimap frame yet", 8f * density, 20f * density, text)
        }

        val lines = ArrayList<String>(statusLines)
        val a = snapshot?.analysis
        if (snapshot != null && a == null) {
            lines.add("Crop is not a usable minimap")
            lines.add("Check calibration")
        } else if (a != null) {
            lines.add("Seen: E " + a.enemies.size + "  A " + a.allies.size + "  YOU " + a.self.size + "  H? " + a.unclassified.size)
            val tr = snapshot?.tracking
            if (tr != null) {
                lines.add(
                    "Tracks vis: E " + tr.visible(IndicatorType.ENEMY).size +
                        "  A " + tr.visible(IndicatorType.ALLY).size +
                        "  YOU " + tr.visible(IndicatorType.SELF).size +
                        "  H? " + tr.visible(IndicatorType.UNKNOWN).size
                )
                val unseen = tr.tracks
                    .filter { it.type == IndicatorType.ENEMY && it.visibility != Visibility.VISIBLE }
                    .sortedBy { it.unobservedForMs }
                    .take(3)
                if (unseen.isNotEmpty()) {
                    lines.add("Unseen: " + unseen.joinToString("  ") { "E" + it.id + " " + (it.unobservedForMs / 1000) + "s" })
                }
            }
            lines.add("Analysis " + String.format("%.1f", a.processingMs) + " ms")
        }
        var y = height - footerH + 14f * density
        for (line in lines) {
            canvas.drawText(line, 8f * density, y, text)
            y += 14f * density
        }
    }

    private fun rawCircle(c: Canvas, d: Detection, p: Paint, left: Float, mapW: Float, mapH: Float) {
        c.drawCircle(left + d.x * mapW, d.y * mapH, max(d.radius * mapW, 6f * density), p)
    }

    private fun teamColor(t: IndicatorType) = when (t) {
        IndicatorType.ENEMY -> colEnemy
        IndicatorType.ALLY -> colAlly
        IndicatorType.SELF -> colSelf
        IndicatorType.UNKNOWN -> colUnknown
    }

    /**
     * Line through ACTUAL observed positions, fading toward the past, with a dark outline for
     * contrast and a dot where the trail starts.
     */
    private fun drawTrail(c: Canvas, t: TrackSnapshot, left: Float, mapW: Float, mapH: Float) {
        val pts = t.trail
        if (pts.size < 2) return
        val dim = if (t.visibility == Visibility.VISIBLE) 1f else 0.55f
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            c.drawLine(left + a.x * mapW, a.y * mapH, left + b.x * mapW, b.y * mapH, trailOutline)
        }
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            val frac = i.toFloat() / (pts.size - 1)
            trailPaint.color = teamColor(t.type)
            trailPaint.alpha = ((120 + 135 * frac) * dim).toInt()
            c.drawLine(left + a.x * mapW, a.y * mapH, left + b.x * mapW, b.y * mapH, trailPaint)
        }
        val first = pts[0]
        trailDot.color = teamColor(t.type)
        trailDot.alpha = (200 * dim).toInt()
        c.drawCircle(left + first.x * mapW, first.y * mapH, 3f * density, trailDot)
    }

    /**
     * Not visible now: a dashed ring at the LAST OBSERVED position with the time since it was
     * seen. This is where it was, not where it is; no position is extrapolated.
     */
    private fun drawLastKnown(c: Canvas, t: TrackSnapshot, left: Float, mapW: Float, mapH: Float) {
        val cx = left + t.lastObserved.x * mapW
        val cy = t.lastObserved.y * mapH
        val r = 11f * density
        val paint = when (t.type) {
            IndicatorType.ENEMY -> lostEnemy
            IndicatorType.ALLY -> lostAlly
            IndicatorType.SELF -> lostSelf
            IndicatorType.UNKNOWN -> lostUnknown
        }
        c.drawCircle(cx, cy, r, paint)
        val tag = when (t.type) {
            IndicatorType.ENEMY -> "E"
            IndicatorType.ALLY -> "A"
            IndicatorType.SELF -> "YOU"
            IndicatorType.UNKNOWN -> "H?"
        }
        labelPaint.alpha = 170
        c.drawText(tag + t.id + " " + (t.unobservedForMs / 1000) + "s", cx + r, cy - r / 2f, labelPaint)
        labelPaint.alpha = 255
    }

    private fun drawTrack(c: Canvas, t: TrackSnapshot, left: Float, mapW: Float, mapH: Float) {
        val cx = left + t.lastObserved.x * mapW
        val cy = t.lastObserved.y * mapH
        val r = 11f * density
        val paint = when (t.type) {
            IndicatorType.ENEMY -> trackEnemy
            IndicatorType.ALLY -> trackAlly
            IndicatorType.SELF -> trackSelf
            IndicatorType.UNKNOWN -> trackUnknown
        }
        val tag = when (t.type) {
            IndicatorType.ENEMY -> "E"
            IndicatorType.ALLY -> "A"
            IndicatorType.SELF -> "YOU"
            IndicatorType.UNKNOWN -> "H?"
        }
        c.drawCircle(cx, cy, r, paint)
        c.drawText(tag + t.id, cx + r, cy - r / 2f, labelPaint)

        // Movement ESTIMATE (yellow), only when direction is reasonably supported by observations.
        val mv = t.movement
        val angle = mv?.angleDeg
        if (mv != null && !mv.stationary && angle != null && mv.directionConfidence >= 0.35f) {
            val rad = Math.toRadians(angle.toDouble())
            val len = 18f * density
            val ex = cx + (cos(rad) * len).toFloat()
            val ey = cy + (sin(rad) * len).toFloat()
            c.drawLine(cx, cy, ex, ey, estimate)
            for (side in intArrayOf(-1, 1)) {
                val back = rad + Math.PI + side * 0.5
                c.drawLine(ex, ey, ex + (cos(back) * 6f * density).toFloat(), ey + (sin(back) * 6f * density).toFloat(), estimate)
            }
        }
    }
}
