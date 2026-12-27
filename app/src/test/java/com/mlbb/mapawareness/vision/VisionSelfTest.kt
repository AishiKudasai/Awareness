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
    const val PINK_RIM = 0xFFE03C82.toInt()        // hue ~335, the real enemy rim colour
    const val GREEN = 0xFF20C040.toInt()
    const val ORANGE = 0xFFFFA000.toInt()

    /** Minimap-like background: blue ally-base zone bottom-left, red enemy-base zone top-right. */
    fun blank(): IntArray {
        val p = IntArray(W * H) { BG }
        for (y in 0 until H) for (x in 0 until W) {
            if (hypot(x.toFloat(), (H - 1 - y).toFloat()) < 100f) p[y * W + x] = 0xFF225C81.toInt()
            if (hypot((W - 1 - x).toFloat(), y.toFloat()) < 100f) p[y * W + x] = 0xFF653035.toInt()
        }
        return p
    }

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

        // 3. Orange rim: no team claimed. Green rim: the player's own icon. Pink rim: enemy.
        run {
            val p = blank()
            hero(p, 100, 100, 21, ORANGE)
            hero(p, 220, 220, 21, GREEN)
            hero(p, 250, 90, 21, PINK_RIM)
            val a = analyze(p)
            check(a.unclassified.size == 1, "case3 orange expected 1 unclassified got " + a.unclassified.size)
            check(a.self.size == 1, "case3 green expected 1 self got " + a.self.size)
            check(a.enemies.size == 1 && a.allies.isEmpty(), "case3 pink expected 1 enemy got " + a.enemies.size + ", allies " + a.allies.size)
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

        // 7. Blank frames, detailed non-minimap frames and minimap-like frames.
        check(!MinimapRegionDetector.looksUsable(PixelFrame(W, H, IntArray(W * H))), "case7 blank frame")
        run {
            val rnd = Random(9)
            val world = IntArray(W * H) { (0xFF shl 24) or (rnd.nextInt(80) shl 16) or ((60 + rnd.nextInt(120)) shl 8) or rnd.nextInt(80) }
            check(!MinimapRegionDetector.looksUsable(PixelFrame(W, H, world)), "case7 detailed non-minimap frame accepted")
            check(MinimapRegionDetector.looksUsable(PixelFrame(W, H, blank().also { hero(it, 150, 150, 21, RED_RIM) })), "case7 minimap-like frame rejected")
        }

        return fails
    }

    private fun near(list: List<Detection>, x: Float, y: Float, tol: Float = 0.06f) =
        list.any { Math.hypot((it.x - x).toDouble(), (it.y - y).toDouble()) <= tol }

    /**
     * REAL crop 1 (MLBB, 01:04): a single enemy-bot hero icon at the map centre. Towers, bases,
     * jungle markers, the Lord/Turtle markers and the teal pits must not be reported.
     */
    fun runReal01(pixels: IntArray, w: Int, h: Int): List<String> {
        val fails = ArrayList<String>()
        if (!MinimapRegionDetector.looksUsable(PixelFrame(w, h, pixels))) fails.add("real01 not recognised as a minimap")
        for (s in floatArrayOf(0f, 0.5f, 1f)) {
            val a = MinimapProcessor().process(PixelFrame(w, h, pixels), MinimapCalibration(sensitivity = s), 0L)
            val all = a.enemies + a.allies + a.self + a.unclassified
            if (all.size != 1) fails.add("real01 s=" + s + " expected exactly 1 hero icon got " + all.size)
            if (!near(all, 0.49f, 0.48f)) fails.add("real01 s=" + s + " hero not at the map centre")
            if (a.allies.isNotEmpty() || a.self.isNotEmpty()) fails.add("real01 s=" + s + " wrongly claimed ally/self")
        }
        return fails
    }

    /**
     * REAL crop 2 (MLBB, 01:09), heroes labelled from the screenshot: pink-red rims = enemies at
     * (0.20,0.42) (0.22,0.62) (0.43,0.56); blue rims = allies at (0.34,0.47) (0.11,0.55);
     * green rim cut by the map edge = the player at (0.04,0.68). No other detection may appear.
     */
    fun runReal02(pixels: IntArray, w: Int, h: Int): List<String> {
        val fails = ArrayList<String>()
        if (!MinimapRegionDetector.looksUsable(PixelFrame(w, h, pixels))) fails.add("real02 not recognised as a minimap")
        val truth = listOf(0.196f to 0.421f, 0.219f to 0.620f, 0.428f to 0.556f, 0.343f to 0.471f, 0.110f to 0.544f, 0.046f to 0.679f)
        for (s in floatArrayOf(0f, 0.5f, 1f)) {
            val a = MinimapProcessor().process(PixelFrame(w, h, pixels), MinimapCalibration(sensitivity = s), 0L)
            val all = a.enemies + a.allies + a.self + a.unclassified
            for (d in all) {
                if (truth.none { Math.hypot((it.first - d.x).toDouble(), (it.second - d.y).toDouble()) <= 0.06 }) {
                    fails.add("real02 s=" + s + " false detection at " + d.x + "," + d.y + " type " + d.type)
                }
            }
            if (s == 0.5f) {
                if (a.enemies.size != 3) fails.add("real02 expected 3 enemies got " + a.enemies.size)
                if (a.allies.size != 2) fails.add("real02 expected 2 allies got " + a.allies.size)
                if (a.self.size != 1) fails.add("real02 expected 1 self got " + a.self.size)
                if (a.unclassified.isNotEmpty()) fails.add("real02 unexpected unclassified " + a.unclassified.size)
                for ((x, y) in truth.take(3)) if (!near(a.enemies, x, y)) fails.add("real02 enemy missing near " + x + "," + y)
                for ((x, y) in truth.subList(3, 5)) if (!near(a.allies, x, y)) fails.add("real02 ally missing near " + x + "," + y)
                if (!near(a.self, 0.046f, 0.679f)) fails.add("real02 self missing")
            }
        }
        return fails
    }

    /**
     * REAL crop 3 (MLBB, 02:10): three enemy heroes with pink rims are fully visible at
     * (0.41,0.56) (0.30,0.45) (0.37,0.33). A fourth icon, probably the player's, is mostly
     * covered by two of them: that is a KNOWN MISS and is deliberately not required here.
     * Nothing else (towers, pits, jungle markers) may be reported at any sensitivity.
     */
    fun runReal03(pixels: IntArray, w: Int, h: Int): List<String> {
        val fails = ArrayList<String>()
        if (!MinimapRegionDetector.looksUsable(PixelFrame(w, h, pixels))) fails.add("real03 not recognised as a minimap")
        val truth = listOf(0.415f to 0.562f, 0.303f to 0.450f, 0.374f to 0.332f)
        for (s in floatArrayOf(0f, 0.5f, 1f)) {
            val a = MinimapProcessor().process(PixelFrame(w, h, pixels), MinimapCalibration(sensitivity = s), 0L)
            val all = a.enemies + a.allies + a.self + a.unclassified
            for (d in all) {
                if (truth.none { Math.hypot((it.first - d.x).toDouble(), (it.second - d.y).toDouble()) <= 0.06 }) {
                    fails.add("real03 s=" + s + " false detection at " + d.x + "," + d.y + " type " + d.type)
                }
            }
            if (a.allies.isNotEmpty()) fails.add("real03 s=" + s + " wrongly claimed an ally")
            if (s >= 0.5f) {
                if (a.enemies.size != 3) fails.add("real03 s=" + s + " expected 3 enemies got " + a.enemies.size)
                for ((x, y) in truth) if (!near(a.enemies, x, y)) fails.add("real03 s=" + s + " enemy missing near " + x + "," + y)
            }
        }
        return fails
    }

    /**
     * REAL crop 4 (MLBB, 02:02): the player (green rim) and two enemies (pink rim) side by side,
     * the player's and the blonde enemy's icons overlapping. The blonde enemy's outline is partly
     * covered, so this exercises the second (rim-colour) acceptance route. Nothing else may appear.
     */
    fun runReal04(pixels: IntArray, w: Int, h: Int): List<String> {
        val fails = ArrayList<String>()
        if (!MinimapRegionDetector.looksUsable(PixelFrame(w, h, pixels))) fails.add("real04 not recognised as a minimap")
        val truth = listOf(0.197f to 0.456f, 0.479f to 0.456f, 0.315f to 0.444f)
        for (s in floatArrayOf(0f, 0.5f, 1f)) {
            val a = MinimapProcessor().process(PixelFrame(w, h, pixels), MinimapCalibration(sensitivity = s), 0L)
            val all = a.enemies + a.allies + a.self + a.unclassified
            for (d in all) {
                if (truth.none { Math.hypot((it.first - d.x).toDouble(), (it.second - d.y).toDouble()) <= 0.06 }) {
                    fails.add("real04 s=" + s + " false detection at " + d.x + "," + d.y + " type " + d.type)
                }
            }
            if (a.allies.isNotEmpty()) fails.add("real04 s=" + s + " wrongly claimed an ally")
            if (!near(a.self, 0.197f, 0.456f)) fails.add("real04 s=" + s + " player missing")
            if (!near(a.enemies, 0.479f, 0.456f)) fails.add("real04 s=" + s + " dark-haired enemy missing")
            if (!near(a.enemies, 0.315f, 0.444f)) fails.add("real04 s=" + s + " overlapped blonde enemy missing")
        }
        return fails
    }

    /**
     * REAL crop 5 (MLBB, 00:26): the player (green rim) overlaps a blonde enemy, whose outline is
     * mostly covered (vote score 1.49), plus a dark-haired enemy near the centre. Minion-wave dots,
     * towers, pits and jungle markers must not be reported.
     */
    fun runReal05(pixels: IntArray, w: Int, h: Int): List<String> {
        val fails = ArrayList<String>()
        if (!MinimapRegionDetector.looksUsable(PixelFrame(w, h, pixels))) fails.add("real05 not recognised as a minimap")
        val truth = listOf(0.191f to 0.679f, 0.615f to 0.379f, 0.203f to 0.603f)
        for (s in floatArrayOf(0f, 0.5f, 1f)) {
            val a = MinimapProcessor().process(PixelFrame(w, h, pixels), MinimapCalibration(sensitivity = s), 0L)
            val all = a.enemies + a.allies + a.self + a.unclassified
            for (d in all) {
                if (truth.none { Math.hypot((it.first - d.x).toDouble(), (it.second - d.y).toDouble()) <= 0.05 }) {
                    fails.add("real05 s=" + s + " false detection at " + d.x + "," + d.y + " type " + d.type)
                }
            }
            if (a.allies.isNotEmpty()) fails.add("real05 s=" + s + " wrongly claimed an ally")
            if (s >= 0.5f) {
                if (!near(a.self, 0.191f, 0.679f, 0.05f)) fails.add("real05 s=" + s + " player missing")
                if (!near(a.enemies, 0.615f, 0.379f, 0.05f)) fails.add("real05 s=" + s + " dark-haired enemy missing")
                if (!near(a.enemies, 0.203f, 0.603f, 0.05f)) fails.add("real05 s=" + s + " covered blonde enemy missing")
            }
        }
        return fails
    }

    private fun checkReal(
        name: String, pixels: IntArray, w: Int, h: Int,
        truth: List<Triple<Float, Float, IndicatorType>>,
        tolerated: List<Pair<Float, Float>> = emptyList()
    ): List<String> {
        val fails = ArrayList<String>()
        if (!MinimapRegionDetector.looksUsable(PixelFrame(w, h, pixels))) fails.add(name + " not recognised as a minimap")
        for (s in floatArrayOf(0f, 0.5f, 1f)) {
            val a = MinimapProcessor().process(PixelFrame(w, h, pixels), MinimapCalibration(sensitivity = s), 0L)
            val all = a.enemies + a.allies + a.self + a.unclassified
            for (d in all) {
                val ok = truth.any { Math.hypot((it.first - d.x).toDouble(), (it.second - d.y).toDouble()) <= 0.05 } ||
                    tolerated.any { Math.hypot((it.first - d.x).toDouble(), (it.second - d.y).toDouble()) <= 0.05 }
                if (!ok) {
                    fails.add(name + " s=" + s + " false detection at " + d.x + "," + d.y + " type " + d.type)
                }
            }
            if (s >= 0.5f) {
                for ((x, y, type) in truth) {
                    val list = when (type) {
                        IndicatorType.ENEMY -> a.enemies
                        IndicatorType.ALLY -> a.allies
                        IndicatorType.SELF -> a.self
                        IndicatorType.UNKNOWN -> a.unclassified
                    }
                    if (!near(list, x, y, 0.05f)) fails.add(name + " s=" + s + " missing " + type + " near " + x + "," + y)
                }
            }
        }
        return fails
    }

    /** Real frame, you are dead: only the enemy that killed you is on the map. */
    fun runReal06(p: IntArray, w: Int, h: Int) =
        checkReal("real06(death)", p, w, h, listOf(Triple(0.503f, 0.485f, IndicatorType.ENEMY)))

    /**
     * Real frame right after your kill: YOUR icon has lost its coloured ring (dark outline, tiny status
     * marks). It must still be found as a hero icon, and must NOT be claimed as an enemy or an ally.
     */
    fun runReal07(p: IntArray, w: Int, h: Int) =
        checkReal("real07(kill)", p, w, h, listOf(Triple(0.274f, 0.562f, IndicatorType.UNKNOWN)))

    /** Real frame, an enemy right next to you (overlapping icons, you at full health with a green ring). */
    fun runReal08(p: IntArray, w: Int, h: Int) =
        checkReal("real08(near)", p, w, h, listOf(Triple(0.403f, 0.450f, IndicatorType.SELF), Triple(0.479f, 0.503f, IndicatorType.ENEMY)))

    /** Real frame 00:52: only you (green ring) are on the map. */
    fun runReal09(p: IntArray, w: Int, h: Int) =
        checkReal("real09(0:52)", p, w, h, listOf(Triple(0.415f, 0.462f, IndicatorType.SELF)))

    /**
     * Real frame 02:48, a crowded fight at the Turtle: four enemies packed together, an enemy near the blue base
     * and a visible ally; the other allies are mostly covered. (0.756,0.691) is a covered icon that may or may
     * not be found: it must never be claimed as an enemy, but is tolerated.
     */
    fun runReal10(p: IntArray, w: Int, h: Int) =
        checkReal(
            "real10(2:48 fight)", p, w, h,
            listOf(
                Triple(0.303f, 0.709f, IndicatorType.ENEMY), Triple(0.574f, 0.632f, IndicatorType.ENEMY),
                Triple(0.574f, 0.738f, IndicatorType.ENEMY), Triple(0.697f, 0.774f, IndicatorType.ENEMY),
                Triple(0.668f, 0.621f, IndicatorType.ENEMY), Triple(0.726f, 0.562f, IndicatorType.ALLY)
            ),
            listOf(0.756f to 0.691f)
        )

    /** Real frame 03:16, the same fight a little later. */
    fun runReal11(p: IntArray, w: Int, h: Int) =
        checkReal(
            "real11(3:16 fight)", p, w, h,
            listOf(
                Triple(0.268f, 0.721f, IndicatorType.ENEMY), Triple(0.574f, 0.632f, IndicatorType.ENEMY),
                Triple(0.574f, 0.744f, IndicatorType.ENEMY), Triple(0.697f, 0.774f, IndicatorType.ENEMY),
                Triple(0.674f, 0.621f, IndicatorType.ENEMY), Triple(0.732f, 0.562f, IndicatorType.ALLY)
            ),
            listOf(0.756f to 0.691f)
        )
}
