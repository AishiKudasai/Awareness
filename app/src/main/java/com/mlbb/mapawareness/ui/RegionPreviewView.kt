package com.mlbb.mapawareness.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.mlbb.mapawareness.vision.MinimapCalibration

/** Shows a screen snapshot with the minimap rectangle and the Turtle/Lord regions on top. */
class RegionPreviewView(context: Context) : View(context) {
    private var bitmap: Bitmap? = null
    private var calibration = MinimapCalibration()
    private val density = resources.displayMetrics.density

    private val minimapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3DDC84")
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val regionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF9800")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * density
    }
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#16243F")
    }

    fun setData(b: Bitmap?, c: MinimapCalibration) {
        bitmap = b
        calibration = c
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val b = bitmap
        val aspect = if (b != null) b.height.toFloat() / b.width else 9f / 16f
        setMeasuredDimension(w, (w * aspect).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val b = bitmap
        if (b == null) {
            canvas.drawRect(0f, 0f, w, h, empty)
            canvas.drawText("No snapshot loaded", 12f * density, 24f * density, textPaint)
            return
        }
        canvas.drawBitmap(b, null, RectF(0f, 0f, w, h), null)
        val m = calibration.minimap
        val mx = m.left * w
        val my = m.top * h
        val mw = m.width * w
        val mh = m.height * h
        canvas.drawRect(mx, my, mx + mw, my + mh, minimapPaint)
        for ((id, r) in calibration.objectiveRegions()) {
            val l = mx + r.left * mw
            val t = my + r.top * mh
            canvas.drawRect(l, t, l + r.width * mw, t + r.height * mh, regionPaint)
            canvas.drawText(id.name.substring(0, 1), l + 3f * density, t + 13f * density, textPaint)
        }
    }
}
