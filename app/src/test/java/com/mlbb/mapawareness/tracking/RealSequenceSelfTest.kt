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

    /** Control: with the portrait check switched off the bug does happen (proves the test is meaningful). */
    fun controlBugReproducesWithoutPortraitCheck(death: Img, kill: Img): Boolean {
        val r = Run(TrackingConfig(appearanceReject = 10f, appearanceWeight = 0f))
        r.feed(death, 15)
        r.gap(2000)
        r.feed(kill, 15)
        return r.snap!!.of(IndicatorType.ENEMY).any { it.visibility == Visibility.VISIBLE }
    }
}
