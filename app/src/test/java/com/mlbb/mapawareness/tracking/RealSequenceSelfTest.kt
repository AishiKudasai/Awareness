package com.mlbb.mapawareness.tracking

import com.mlbb.mapawareness.intelligence.ThreatAnalyzer
import com.mlbb.mapawareness.intelligence.ThreatReport
import com.mlbb.mapawareness.vision.IndicatorType
import com.mlbb.mapawareness.vision.MinimapCalibration
import com.mlbb.mapawareness.vision.MinimapProcessor
import com.mlbb.mapawareness.vision.PixelFrame

/**
 * Feeds REAL minimap frames (from three real screenshots) through detection, tracking and the
 * threat analysis, in the order that exposed a real bug: a hero icon whose coloured ring has
 * vanished (here: the player's own icon right after a kill) was merged into a nearby enemy track,
 * so the radar drew a red enemy ring and "E5 MID" on the player.
 */
object RealSequenceSelfTest {
    class Img(val px: IntArray, val w: Int, val h: Int)

    private class Run(val config: TrackingConfig = TrackingConfig()) {
        val proc = MinimapProcessor()
        val tracker = TrackingManager(config)
        val threat = ThreatAnalyzer()
        var t = 1000L
        var snap: TrackingSnapshot? = null
        var report: ThreatReport? = null
        fun feed(img: Img, frames: Int, dtMs: Long = 100) {
            repeat(frames) {
                val a = proc.process(PixelFrame(img.w, img.h, img.px), MinimapCalibration(sensitivity = 0.5f), t)
                snap = tracker.update(a)
                report = threat.update(snap!!)
                t += dtMs
            }
        }
        fun gap(ms: Long) { t += ms }
    }

    fun run(death: Img, near: Img, kill: Img): List<String> {
        val fails = ArrayList<String>()

        // A. you are dead (only the enemy is visible), later a ring-less hero icon appears elsewhere
        run {
            val r = Run()
            r.feed(death, 15)
            val enemy = r.snap!!.of(IndicatorType.ENEMY).firstOrNull()
            if (enemy == null || enemy.visibility != Visibility.VISIBLE) fails.add("seqA enemy not tracked in the death frame")
            r.gap(2000)
            r.feed(kill, 15)
            val s = r.snap!!
            val e2 = s.of(IndicatorType.ENEMY).firstOrNull { it.id == enemy?.id }
            if (e2 != null && e2.visibility == Visibility.VISIBLE) fails.add("seqA the ring-less icon was absorbed by the enemy track")
            val visible = s.tracks.filter { it.visibility == Visibility.VISIBLE }
            if (visible.size != 1 || visible[0].type != IndicatorType.UNKNOWN) {
                fails.add("seqA expected one visible unclassified icon, got " + visible.map { it.type })
            }
        }

        // B. full health with a green ring, then the ring vanishes: it must stay YOU, not become an enemy
        run {
            val r = Run()
            r.feed(near, 15)
            val me = r.snap!!.of(IndicatorType.SELF).firstOrNull()
            val enemy = r.snap!!.of(IndicatorType.ENEMY).firstOrNull()
            if (me == null || enemy == null) {
                fails.add("seqB player/enemy not tracked in the near frame")
            } else {
                r.gap(1500)
                r.feed(kill, 15)
                val s = r.snap!!
                val me2 = s.of(IndicatorType.SELF).firstOrNull { it.id == me.id }
                if (me2 == null || me2.visibility != Visibility.VISIBLE) fails.add("seqB your track was lost when the ring vanished")
                if (me2 != null && (Math.abs(me2.lastObserved.x - 0.274f) > 0.05f || Math.abs(me2.lastObserved.y - 0.562f) > 0.05f)) fails.add("seqB your track is not at your icon")
                if (s.of(IndicatorType.ENEMY).any { it.visibility == Visibility.VISIBLE }) fails.add("seqB an enemy is shown although none is visible")
                if (r.report!!.player == null) fails.add("seqB no player fix although your icon is visible")
            }
        }
        return fails
    }

    /**
     * A crowded Turtle fight (real frames 02:48 and 03:16, same blonde portrait on many heroes) tracked for
     * about 9 s: the enemy team must never exceed five tracks, ids must stay stable, nobody in the crowd gets
     * a role (everyone stands in the same place), at most one hero is called JUNGLE, and the lone enemy
     * near the mid lane is the only one that may get a role.
     */
    fun runFight(a: Img, b: Img): List<String> {
        val fails = ArrayList<String>()
        val r = Run()
        var maxEnemies = 0
        var maxId = 0
        for (round in 0..2) {
            r.feed(if (round % 2 == 0) a else b, 30)
            val s = r.snap!!
            maxEnemies = Math.max(maxEnemies, s.of(IndicatorType.ENEMY).size)
            maxId = Math.max(maxId, s.tracks.maxOfOrNull { it.id } ?: 0)
        }
        val s = r.snap!!
        if (maxEnemies > 5) fails.add("fight: more than five enemy tracks (" + maxEnemies + ")")
        if (maxId > 8) fails.add("fight: track ids churned up to " + maxId)
        val enemies = s.of(IndicatorType.ENEMY)
        if (enemies.count { it.visibility == Visibility.VISIBLE } < 4) fails.add("fight: expected at least 4 enemies visible, got " + enemies.count { it.visibility == Visibility.VISIBLE })
        if (enemies.count { it.role == Role.JUNGLE } > 1) fails.add("fight: several heroes called JUNGLE")
        val crowd = enemies.filter { it.lastObserved.x > 0.45f }
        if (crowd.any { it.role != null }) fails.add("fight: crowd heroes got roles " + crowd.map { it.role })
        val loner = enemies.firstOrNull { it.lastObserved.x < 0.4f }
        if (loner == null || loner.role != Role.MID) fails.add("fight: the lone enemy on the mid lane should be MID, got " + loner?.role)
        return fails
    }

    /** Control: with the portrait check switched off the bug does happen (proves the test is meaningful). */
    fun controlBugReproducesWithoutPortraitCheck(death: Img, kill: Img): Boolean {
        val r = Run(TrackingConfig(appearanceReject = 10f, appearanceWeight = 0f))
        r.feed(death, 15)
        r.gap(2000)
        r.feed(kill, 15)
        return r.snap!!.of(IndicatorType.ENEMY).any { it.visibility == Visibility.VISIBLE }
    }
}
