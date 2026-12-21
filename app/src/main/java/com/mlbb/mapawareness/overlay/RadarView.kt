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
import com.mlbb.mapawareness.tracking.Observation
import com.mlbb.mapawareness.tracking.Role
import com.mlbb.mapawareness.tracking.TrackSnapshot
import com.mlbb.mapawareness.tracking.Visibility
import com.mlbb.mapawareness.vision.Detection
import com.mlbb.mapawareness.vision.IndicatorType
import com.mlbb.mapawareness.vision.ObjectiveId
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Radar canvas.
 *  - Rings mark indicators visible NOW. Faint circles are raw per-frame detections (for tuning).
 *  - Trails are drawn for ENEMIES only, coloured by their ESTIMATED role (from where they have
 *    been seen: gold, mid, EXP, jungle, roam). Lines connect only consecutive observations;
 *    gaps are never bridged.
 *  - An enemy that is not visible stays as a dashed ring at its LAST OBSERVED position with the
 *    time since it was seen. Allies, the player and unclassified icons leave no ghosts.
 *  - Yellow arrows are movement ESTIMATES. Labels are drawn last so nothing covers them.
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

    private fun dashed(color: String) = stroke(color, 2f, 160).apply {
        pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
    }

    private val textColor = Color.parseColor("#C8D6EE")
    private val bg = Paint().apply { color = Color.parseColor("#0B1426") }
    private val bitmapPaint = Paint().apply { isFilterBitmap = false }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textSize = 11f * density
        typeface = Typeface.MONOSPACE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10f * density
        typeface = Typeface.DEFAULT_BOLD
    }
    private val labelBack = Paint().apply { color = Color.parseColor("#0B1426"); alpha = 190 }

    private val rawEnemy = stroke("#FF4D4D", 1f, 110)
    private val rawAlly = stroke("#3D8BFF", 1f, 110)
    private val rawUnknown = stroke("#FFFFFF", 1f, 110)
    private val rawSelf = stroke("#3DDC84", 1f, 110)
    private val ringEnemy = stroke("#FF4D4D", 2.5f)
    private val ringAlly = stroke("#3D8BFF", 2.5f)
    private val ringSelf = stroke("#3DDC84", 2.5f)
    private val ringUnknown = stroke("#FFFFFF", 2.5f)
    private val lostEnemy = dashed("#FF4D4D")
    private val estimate = stroke("#FFD54F", 2f)
    private val regionPaint = stroke("#FF9800", 1.5f).apply {
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }
    private val trailPaint = stroke("#FFFFFF", 2.5f)
    private val trailOutline = stroke("#000000", 4.5f, 150)
    private val trailDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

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

    private fun roleColor(role: Role?): Int = when (role) {
        Role.GOLD -> Color.parseColor("#FFD54F")
        Role.MID -> Color.parseColor("#C77DFF")
        Role.EXP -> Color.parseColor("#FF9A3D")
        Role.JUNGLE -> Color.parseColor("#4CD964")
        Role.ROAM -> Color.parseColor("#22D3EE")
        null -> Color.parseColor("#FF8585")
    }

    private fun roleTag(role: Role): String = when (role) {
        Role.GOLD -> "GLD"
        Role.MID -> "MID"
        Role.EXP -> "EXP"
        Role.JUNGLE -> "JGL"
        Role.ROAM -> "ROM"
    }

    /** "E11 GLD" ; a trailing ? means the role guess is not firm. */
    private fun roleSuffix(t: TrackSnapshot): String {
        val r = t.role ?: return ""
        return " " + roleTag(r) + (if ((t.roleConfidence ?: 0f) < 0.75f) "?" else "")
    }

    private class Line(val segments: List<Pair<String, Int>>)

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
                        left + r.left * mapW + 3f * density, r.top * mapH + 12f * density, text.also { it.color = textColor }
                    )
                }
                a.enemies.forEach { rawCircle(canvas, it, rawEnemy, left, mapW, mapH) }
                a.allies.forEach { rawCircle(canvas, it, rawAlly, left, mapW, mapH) }
                a.unclassified.forEach { rawCircle(canvas, it, rawUnknown, left, mapW, mapH) }
                a.self.forEach { rawCircle(canvas, it, rawSelf, left, mapW, mapH) }
            }

            val tracks = s.tracking?.tracks ?: emptyList()
            val ringR = 11f * density
            // 1) rings: visible now, or the dashed last-known ring of a missing ENEMY only
            for (t in tracks) {
                val cx = left + t.lastObserved.x * mapW
                val cy = t.lastObserved.y * mapH
                if (t.visibility == Visibility.VISIBLE) {
                    canvas.drawCircle(cx, cy, ringR, ringFor(t.type))
                    drawArrow(canvas, t, cx, cy)
                } else if (t.type == IndicatorType.ENEMY) {
                    canvas.drawCircle(cx, cy, ringR, lostEnemy)
                }
            }
            // 2) trails: enemies only, on top of rings, never across gaps
            for (t in tracks) if (t.type == IndicatorType.ENEMY) drawTrail(canvas, t, left, mapW, mapH)
            // 3) labels last, on a dark backing, nudged so they do not overlap
            val placed = ArrayList<RectF>()
            for (t in tracks) {
                if (t.visibility != Visibility.VISIBLE && t.type != IndicatorType.ENEMY) continue
                drawLabel(canvas, t, left + t.lastObserved.x * mapW, t.lastObserved.y * mapH, ringR, mapW, mapH, left, placed)
            }
        } else {
            canvas.drawText("No minimap frame yet", 8f * density, 20f * density, text.also { it.color = textColor })
        }

        // footer
        val lines = ArrayList<Line>()
        fun plain(t: String) = lines.add(Line(listOf(t to textColor)))
        statusLines.forEach { plain(it) }
        val a = snapshot?.analysis
        if (snapshot != null && a == null) {
            plain("Minimap not detected")
            plain("Open a match / check calibration")
        } else if (a != null) {
            plain("Seen: E " + a.enemies.size + "  A " + a.allies.size + "  YOU " + a.self.size + "  H? " + a.unclassified.size)
            val tr = snapshot?.tracking
            if (tr != null) {
                val unseen = tr.tracks
                    .filter { it.type == IndicatorType.ENEMY && it.visibility != Visibility.VISIBLE }
                    .sortedBy { it.unobservedForMs }
                    .take(3)
                if (unseen.isNotEmpty()) {
                    val segs = ArrayList<Pair<String, Int>>()
                    segs.add("Unseen: " to textColor)
                    for (t in unseen) segs.add(("E" + t.id + roleSuffix(t) + " " + (t.unobservedForMs / 1000) + "s  ") to roleColor(t.role))
                    lines.add(Line(segs))
                }
            }
            plain("Analysis " + String.format("%.1f", a.processingMs) + " ms")
        }
        var y = height - footerH + 14f * density
        for (line in lines) {
            var x = 8f * density
            for ((t, color) in line.segments) {
                text.color = color
                canvas.drawText(t, x, y, text)
                x += text.measureText(t)
            }
            y += 14f * density
        }
        text.color = textColor
    }

    private fun ringFor(t: IndicatorType) = when (t) {
        IndicatorType.ENEMY -> ringEnemy
        IndicatorType.ALLY -> ringAlly
        IndicatorType.SELF -> ringSelf
        IndicatorType.UNKNOWN -> ringUnknown
    }

    private fun rawCircle(c: Canvas, d: Detection, p: Paint, left: Float, mapW: Float, mapH: Float) {
        c.drawCircle(left + d.x * mapW, d.y * mapH, max(d.radius * mapW, 6f * density), p)
    }

    /** Movement ESTIMATE (yellow), only when direction is reasonably supported by observations. */
    private fun drawArrow(c: Canvas, t: TrackSnapshot, cx: Float, cy: Float) {
        val mv = t.movement ?: return
        val angle = mv.angleDeg ?: return
        if (mv.stationary || mv.directionConfidence < 0.35f) return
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

    /** Two consecutive observations are joined only if they are close in time and space. */
    private fun connected(a: Observation, b: Observation) =
        b.timestampMs - a.timestampMs <= 1500 && hypot(b.x - a.x, b.y - a.y) <= 0.2f

    private fun drawTrail(c: Canvas, t: TrackSnapshot, left: Float, mapW: Float, mapH: Float) {
        val pts = t.trail
        if (pts.size < 2) return
        val dim = if (t.visibility == Visibility.VISIBLE) 1f else 0.55f
        val color = roleColor(t.role)
        var runStart = 0
        for (i in 1 until pts.size) if (!connected(pts[i - 1], pts[i])) runStart = i
        for (i in 1 until pts.size) {
            if (!connected(pts[i - 1], pts[i])) continue
            val a = pts[i - 1]
            val b = pts[i]
            c.drawLine(left + a.x * mapW, a.y * mapH, left + b.x * mapW, b.y * mapH, trailOutline)
        }
        for (i in 1 until pts.size) {
            if (!connected(pts[i - 1], pts[i])) continue
            val a = pts[i - 1]
            val b = pts[i]
            val frac = i.toFloat() / (pts.size - 1)
            trailPaint.color = color
            trailPaint.alpha = ((120 + 135 * frac) * dim).toInt()
            c.drawLine(left + a.x * mapW, a.y * mapH, left + b.x * mapW, b.y * mapH, trailPaint)
        }
        if (runStart < pts.size - 1) {
            val first = pts[runStart]
            trailDot.color = color
            trailDot.alpha = (210 * dim).toInt()
            c.drawCircle(left + first.x * mapW, first.y * mapH, 3f * density, trailDot)
        }
    }

    private fun drawLabel(
        c: Canvas, t: TrackSnapshot, cx: Float, cy: Float, r: Float,
        mapW: Float, mapH: Float, mapLeft: Float, placed: MutableList<RectF>
    ) {
        val label = when (t.type) {
            IndicatorType.ENEMY ->
                "E" + t.id + roleSuffix(t) + (if (t.visibility == Visibility.VISIBLE) "" else " " + (t.unobservedForMs / 1000) + "s")
            IndicatorType.ALLY -> "A" + t.id
            IndicatorType.SELF -> "YOU"
            IndicatorType.UNKNOWN -> "H?"
        }
        val color = when (t.type) {
            IndicatorType.ENEMY -> roleColor(t.role)
            IndicatorType.ALLY -> Color.parseColor("#85B8FF")
            IndicatorType.SELF -> Color.parseColor("#7DFFB0")
            IndicatorType.UNKNOWN -> Color.WHITE
        }
        val w = labelPaint.measureText(label) + 6f * density
        val h = 13f * density
        val candidates = listOf(
            RectF(cx + r, cy - r - h, cx + r + w, cy - r),            // top-right
            RectF(cx + r, cy + r * 0.2f, cx + r + w, cy + r * 0.2f + h), // bottom-right
            RectF(cx - r - w, cy - r - h, cx - r, cy - r),            // top-left
            RectF(cx - r - w, cy + r * 0.2f, cx - r, cy + r * 0.2f + h)  // bottom-left
        )
        val inside = { q: RectF -> q.left >= mapLeft && q.right <= mapLeft + mapW && q.top >= 0f && q.bottom <= mapH }
        val chosen = candidates.firstOrNull { q -> inside(q) && placed.none { RectF.intersects(it, q) } }
            ?: candidates.firstOrNull { inside(it) } ?: candidates[0]
        placed.add(chosen)
        val alpha = if (t.visibility == Visibility.VISIBLE) 255 else 190
        c.drawRect(chosen, labelBack)
        labelPaint.color = color
        labelPaint.alpha = alpha
        c.drawText(label, chosen.left + 3f * density, chosen.bottom - 3f * density, labelPaint)
    }
}
