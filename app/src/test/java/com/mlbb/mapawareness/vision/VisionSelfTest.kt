package com.mlbb.mapawareness.vision

import java.util.Random
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

/** Synthetic-minimap checks. Plain Kotlin so they can run with or without JUnit. */
object VisionSelfTest {
    const val W = 344
    const val H = 336
    const val RED = 0xFFE02020.toInt()
    const val BLUE = 0xFF2080FF.toInt()
    const val GREEN = 0xFF20C040.toInt()
    const val ORANGE = 0xFFFFA000.toInt()

    fun blank(): IntArray = IntArray(W * H) { 0xFF101820.toInt() }

    fun ring(p: IntArray, cx: Int, cy: Int, r: Int, thick: Int, color: Int, gapStartDeg: Int = -1, gapDeg: Int = 0) {
        for (y in 0 until H) for (x in 0 until W) {
            val dx = (x - cx).toFloat()
            val dy = (y - cy).toFloat()
            val d = sqrt(dx * dx + dy * dy)
            if (d <= r && d >= r - thick) {
                if (gapStartDeg >= 0) {
                    var a = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
                    if (a < 0) a += 360f
                    val rel = (a - gapStartDeg + 360f) % 360f
                    if (rel < gapDeg) continue
                }
                p[y * W + x] = color
            }
        }
    }

    fun disc(p: IntArray, cx: Int, cy: Int, r: Int, color: Int) = ring(p, cx, cy, r, r, color)

    fun line(p: IntArray, x0: Int, y: Int, len: Int, thick: Int, color: Int) {
        for (x in x0 until x0 + len) for (t in 0 until thick) p[(y + t) * W + x] = color
    }

    fun noise(p: IntArray, count: Int, color: Int, seed: Long) {
        val rnd = Random(seed)
        repeat(count) { p[rnd.nextInt(W * H)] = color }
    }

    fun analyze(p: IntArray, sensitivity: Float = 0.5f): FrameAnalysis =
        MinimapProcessor().process(PixelFrame(W, H, p), MinimapCalibration(sensitivity = sensitivity), 0L)

    /** Returns a list of failure messages (empty = all passed). */
    fun runAll(): List<String> {
        val fails = ArrayList<String>()
        fun check(ok: Boolean, msg: String) { if (!ok) fails.add(msg) }

        // 1. Two enemy rings + one ally ring among decoys.
        run {
            val p = blank()
            ring(p, 60, 80, 14, 3, RED)
            ring(p, 250, 240, 14, 3, RED)
            ring(p, 120, 200, 14, 3, BLUE)
            noise(p, 300, RED, 1)
            noise(p, 300, BLUE, 2)
            line(p, 20, 150, 140, 2, RED)
            disc(p, 300, 40, 12, GREEN)
            disc(p, 200, 60, 3, RED)          // tiny dot (minion/tower-sized)
            val a = analyze(p)
            check(a.enemies.size == 2, "case1 enemies expected 2 got " + a.enemies.size)
            check(a.allies.size == 1, "case1 allies expected 1 got " + a.allies.size)
            val e = a.enemies.minByOrNull { it.x }
            check(e != null && Math.abs(e.x * W - 60f) < 3f && Math.abs(e.y * H - 80f) < 3f, "case1 position off")
            check(a.enemies.all { it.recognitionConfidence in 0.5f..1f }, "case1 confidence range")
        }

        // 2. Only decoys: no detections.
        run {
            val p = blank()
            noise(p, 500, RED, 3)
            noise(p, 500, BLUE, 4)
            line(p, 30, 100, 150, 3, RED)
            line(p, 30, 200, 150, 3, BLUE)
            disc(p, 100, 100, 3, RED)
            disc(p, 250, 250, 70, RED)        // oversized blob
            val a = analyze(p)
            check(a.enemies.isEmpty(), "case2 enemies expected 0 got " + a.enemies.size)
            check(a.allies.isEmpty(), "case2 allies expected 0 got " + a.allies.size)
        }

        // 3. Wrong colour (orange) is not an enemy or ally.
        run {
            val p = blank()
            ring(p, 100, 100, 14, 3, ORANGE)
            val a = analyze(p)
            check(a.enemies.isEmpty() && a.allies.isEmpty(), "case3 orange ring misclassified")
        }

        // 4. Ring with a small gap is still found.
        run {
            val p = blank()
            ring(p, 150, 150, 14, 3, RED, gapStartDeg = 40, gapDeg = 40)
            val a = analyze(p)
            check(a.enemies.size == 1, "case4 gapped ring expected 1 got " + a.enemies.size)
        }

        // 5. Objective region counts only indicators actually inside.
        run {
            val p = blank()
            val tx = (MinimapCalibration.DEFAULT_TURTLE.left + 0.1f) * W
            val ty = (MinimapCalibration.DEFAULT_TURTLE.top + 0.1f) * H
            ring(p, tx.toInt(), ty.toInt(), 14, 3, RED)
            val a = analyze(p)
            val turtle = a.objectives.first { it.id == ObjectiveId.TURTLE }
            val lord = a.objectives.first { it.id == ObjectiveId.LORD }
            check(turtle.visibleEnemies == 1, "case5 turtle expected 1 got " + turtle.visibleEnemies)
            check(lord.visibleEnemies == 0, "case5 lord expected 0 got " + lord.visibleEnemies)
        }

        // 6. Strict sensitivity never finds MORE than permissive.
        run {
            val p = blank()
            ring(p, 80, 80, 14, 3, RED)
            ring(p, 200, 200, 14, 2, RED)
            val strict = analyze(p, 0f).enemies.size
            val loose = analyze(p, 1f).enemies.size
            check(strict <= loose, "case6 strict " + strict + " > loose " + loose)
        }

        // 7. Calibration maps the reference region onto both resolutions.
        run {
            val ref = MinimapCalibration.DEFAULT_MINIMAP.toPixelRect(1536, 694)
            check(ref != null && Math.abs(ref.left - 28) <= 1 && Math.abs(ref.width - 220) <= 2, "case7 reference rect")
            val dev = MinimapCalibration.DEFAULT_MINIMAP.toPixelRect(2400, 1080)
            check(dev != null && dev.left in 42..45 && dev.width in 342..345 && dev.height in 334..338, "case7 device rect " + dev)
        }

        // 8. Blank frame is flagged unusable.
        check(!MinimapRegionDetector.looksUsable(PixelFrame(W, H, IntArray(W * H))), "case8 blank frame")

        return fails
    }
}
