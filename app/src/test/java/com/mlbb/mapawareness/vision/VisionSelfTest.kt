package com.mlbb.mapawareness.vision

import java.util.Random
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.cos

/** Synthetic and real-minimap checks. Plain Kotlin so they run with or without JUnit. */
object VisionSelfTest {
    const val W = 344
    const val H = 336
    private const val BG = 0xFF35606A.toInt()      // teal-grey map floor
    private const val OUTLINE = 0xFF0C1014.toInt() // dark portrait outline
    const val RED_RIM = 0xFFE23A3A.toInt()         // hue ~0
    const val BLUE_RIM = 0xFF3A96E2.toInt()        // hue ~205
    const val GREEN = 0xFF20C040.toInt()
    const val ORANGE = 0xFFFFA000.toInt()

    fun blank(): IntArray = IntArray(W * H) { BG }

    /** Portrait-like icon: dark outline, coloured rim, textured interior. */
    fun hero(p: IntArray, cx: Int, cy: Int, r: Int, rim: Int) {
        for (y in 0 until H) for (x in 0 until W) {
            val d = hypot((x - cx).toFloat(), (y - cy).toFloat())
            if (d > r) continue
            p[y * W + x] = when {
                d > r - 2f -> OUTLINE
                d > r - 5f -> rim
                else -> {
                    val v = 140 + (70 * sin(x * 0.55) * cos(y * 0.43)).toInt() + ((x * 7 + y * 13) % 23) - 11
                    val c = v.coerceIn(0, 255)
                    (0xFF shl 24) or (c shl 16) or ((c * 0.8).toInt() shl 8) or (c * 0.7).toInt()
                }
            }
        }
    }

    /** Tower-like pagoda glyph: filled, notched, not a circle. */
    fun tower(p: IntArray, cx: Int, cy: Int, color: Int) {
        fun rect(x0: Int, y0: Int, w: Int, h: Int) {
            for (y in y0 until y0 + h) for (x in x0 until x0 + w) if (x in 0 until W && y in 0 until H) p[y * W + x] = color
        }
        rect(cx - 11, cy - 14, 22, 5)
        rect(cx - 7, cy - 9, 14, 4)
        rect(cx - 4, cy - 5, 8, 14)
        rect(cx - 9, cy + 9, 18, 4)
    }

    fun flatDisc(p: IntArray, cx: Int, cy: Int, r: Int, color: Int) {
        for (y in 0 until H) for (x in 0 until W) if (hypot((x - cx).toFloat(), (y - cy).toFloat()) <= r) p[y * W + x] = color
    }

    fun noise(p: IntArray, count: Int, color: Int, seed: Long) {
        val rnd = Random(seed)
        repeat(count) { p[rnd.nextInt(W * H)] = color }
    }

    fun analyze(p: IntArray, sensitivity: Float = 0.5f): FrameAnalysis =
        MinimapProcessor().process(PixelFrame(W, H, p), MinimapCalibration(sensitivity = sensitivity), 0L)

    fun runAll(): List<String> {
        val fails = ArrayList<String>()
        fun check(ok: Boolean, msg: String) { if (!ok) fails.add(msg) }

        // 1. Red-rim, blue-rim and no-team-rim heroes among decoys.
        run {
            val p = blank()
            hero(p, 70, 80, 21, RED_RIM)
            hero(p, 260, 240, 21, BLUE_RIM)
            hero(p, 150, 190, 21, ORANGE)
            tower(p, 200, 60, 0xFFE23A3A.toInt())
            tower(p, 40, 200, 0xFF3A96E2.toInt())
            flatDisc(p, 290, 60, 21, 0xFF3A96E2.toInt())   // flat pit-like disc: no portrait detail
            noise(p, 300, RED_RIM, 1)
            noise(p, 300, BLUE_RIM, 2)
            val a = analyze(p)
            check(a.enemies.size == 1, "case1 enemies expected 1 got " + a.enemies.size)
            check(a.allies.size == 1, "case1 allies expected 1 got " + a.allies.size)
            check(a.unclassified.size == 1, "case1 unclassified expected 1 got " + a.unclassified.size)
            val e = a.enemies.firstOrNull()
            check(e != null && Math.abs(e.x * W - 70f) < 4f && Math.abs(e.y * H - 80f) < 4f, "case1 enemy position " + e?.x + "," + e?.y)
        }

        // 2. Decoys only: towers, flat discs, noise.
        run {
            val p = blank()
            for (i in 0..5) tower(p, 40 + i * 50, 60 + (i % 2) * 150, if (i % 2 == 0) 0xFFE23A3A.toInt() else 0xFF3A96E2.toInt())
            flatDisc(p, 100, 250, 22, 0xFFE23A3A.toInt())
            flatDisc(p, 250, 150, 22, 0xFF3A96E2.toInt())
            noise(p, 500, RED_RIM, 3)
            val a = analyze(p)
            check(a.enemies.isEmpty() && a.allies.isEmpty() && a.unclassified.isEmpty(),
                "case2 decoys detected: " + a.enemies.size + "/" + a.allies.size + "/" + a.unclassified.size)
        }

        // 3. Orange or green rim is never an enemy or an ally.
        run {
            val p = blank()
            hero(p, 100, 100, 21, ORANGE)
            hero(p, 220, 220, 21, GREEN)
            val a = analyze(p)
            check(a.enemies.isEmpty() && a.allies.isEmpty(), "case3 wrong team claimed")
            check(a.unclassified.size == 2, "case3 expected 2 unclassified got " + a.unclassified.size)
        }

        // 4. Objective regions count only heroes actually inside.
        run {
            val p = blank()
            val t = MinimapCalibration.DEFAULT_TURTLE
            hero(p, ((t.left + t.width / 2) * W).toInt(), ((t.top + t.height / 2) * H).toInt(), 21, RED_RIM)
            val a = analyze(p)
            val turtle = a.objectives.first { it.id == ObjectiveId.TURTLE }
            val lord = a.objectives.first { it.id == ObjectiveId.LORD }
            check(turtle.visibleEnemies == 1, "case4 turtle expected 1 got " + turtle.visibleEnemies)
            check(lord.visibleEnemies == 0, "case4 lord expected 0 got " + lord.visibleEnemies)
        }

        // 5. Strict sensitivity never finds MORE than permissive.
        run {
            val p = blank()
            hero(p, 80, 80, 21, RED_RIM)
            hero(p, 220, 200, 17, BLUE_RIM)
            val strict = analyze(p, 0f)
            val loose = analyze(p, 1f)
            check(strict.enemies.size + strict.allies.size + strict.unclassified.size <=
                loose.enemies.size + loose.allies.size + loose.unclassified.size, "case5 strict found more than loose")
        }

        // 6. Calibration maps the measured minimap onto several resolutions.
        run {
            val dev = MinimapCalibration.DEFAULT_MINIMAP.toPixelRect(2392, 1080)
            check(dev != null && Math.abs(dev.left - 45) <= 1 && Math.abs(dev.top - 8) <= 1 &&
                Math.abs(dev.width - 340) <= 2 && Math.abs(dev.height - 341) <= 2, "case6 device rect " + dev)
            val ref = MinimapCalibration.DEFAULT_MINIMAP.toPixelRect(1536, 694)
            check(ref != null && Math.abs(ref.width - ref.height) <= 3, "case6 reference rect should stay square " + ref)
        }

        // 7. Blank frame is flagged unusable.
        check(!MinimapRegionDetector.looksUsable(PixelFrame(W, H, IntArray(W * H))), "case7 blank frame")

        return fails
    }

    /**
     * Regression on a REAL minimap crop (MLBB, 01:04, practice match): only the player's own
     * hero is on the map. Towers, bases, jungle markers, the Lord/Turtle markers and the
     * teal pits must not be reported; no enemy or ally may be claimed.
     */
    fun runReal(pixels: IntArray, w: Int, h: Int): List<String> {
        val fails = ArrayList<String>()
        for (s in floatArrayOf(0f, 0.5f)) {
            val a = MinimapProcessor().process(PixelFrame(w, h, pixels), MinimapCalibration(sensitivity = s), 0L)
            if (a.enemies.isNotEmpty() || a.allies.isNotEmpty()) fails.add("real s=" + s + " claimed a team: " + a.enemies.size + "/" + a.allies.size)
            if (a.unclassified.size != 1) fails.add("real s=" + s + " expected exactly 1 hero icon got " + a.unclassified.size)
            val u = a.unclassified.firstOrNull()
            if (u != null && (Math.abs(u.x - 0.476f) > 0.06f || Math.abs(u.y - 0.494f) > 0.06f)) {
                fails.add("real s=" + s + " hero at " + u.x + "," + u.y + ", expected near 0.476,0.494")
            }
        }
        return fails
    }
}
