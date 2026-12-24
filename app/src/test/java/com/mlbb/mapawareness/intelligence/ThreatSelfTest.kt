package com.mlbb.mapawareness.intelligence

import com.mlbb.mapawareness.tracking.Region
import com.mlbb.mapawareness.tracking.TrackingManager
import com.mlbb.mapawareness.vision.Detection
import com.mlbb.mapawareness.vision.FrameAnalysis
import com.mlbb.mapawareness.vision.IndicatorType

/** Simulated fights for the threat engine. Plain Kotlin so it runs with or without JUnit. */
object ThreatSelfTest {

    private fun det(type: IndicatorType, x: Float, y: Float) = Detection(type, x, y, 0.04f, 0.9f, 0.9f, 100)

    private class Sim {
        val tracker = TrackingManager()
        val threat = ThreatAnalyzer()
        var t = 1000L
        var report: ThreatReport? = null
        val events = ArrayList<ThreatEvent>()
        fun step(enemies: List<Pair<Float, Float>>, allies: List<Pair<Float, Float>> = emptyList(), player: Pair<Float, Float>? = null, dtMs: Long = 100) {
            val f = FrameAnalysis(
                t, 344, 336,
                enemies.map { det(IndicatorType.ENEMY, it.first, it.second) },
                allies.map { det(IndicatorType.ALLY, it.first, it.second) },
                emptyList(), 1f, emptyList(),
                if (player != null) listOf(det(IndicatorType.SELF, player.first, player.second)) else emptyList()
            )
            val s = tracker.update(f)
            val r = threat.update(s)
            events.addAll(r.events)
            report = r
            t += dtMs
        }
    }

    private val PLAYER = 0.30f to 0.70f // mid lane, diagonal

    /** An enemy that walks along the straight line from [start] toward [target] at [speed]. */
    private fun towards(start: Pair<Float, Float>, target: Pair<Float, Float>, speed: Float, sec: Float): Pair<Float, Float> {
        val dx = target.first - start.first
        val dy = target.second - start.second
        val d = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val k = (speed * sec).coerceAtMost(d) / d
        return (start.first + dx * k) to (start.second + dy * k)
    }

    fun runAll(): List<String> {
        val fails = ArrayList<String>()
        fun check(ok: Boolean, msg: String) { if (!ok) fails.add(msg) }

        // 1. An enemy walking straight at the player: approach, MEDIUM, one WARNING, an ETA, no spam.
        run {
            val sim = Sim()
            val start = 0.55f to 0.45f
            for (k in 0..39) sim.step(listOf(towards(start, PLAYER, 0.06f, k * 0.1f)), player = PLAYER)
            val r = sim.report!!
            val a = r.approaches.firstOrNull()
            check(a != null && a.level == ApproachLevel.ENEMY_APPROACHING, "c1 approach level " + a?.level)
            check(a != null && a.secondsToReach != null && a.secondsToReach!! in 0.5f..5f, "c1 ETA " + a?.secondsToReach)
            check(a != null && a.confidence in 0.4f..1f, "c1 confidence " + a?.confidence)
            check(r.assessment.level == ThreatLevel.MEDIUM && r.assessment.headline == "ENEMY APPROACHING", "c1 assessment " + r.assessment.level + " " + r.assessment.headline)
            check(r.assessment.confidence != null, "c1 confidence missing")
            val warnings = sim.events.filter { it.priority == AlertPriority.WARNING }
            check(warnings.size == 1, "c1 expected exactly 1 WARNING, got " + warnings.size + ": " + sim.events.map { it.title })
        }

        // 2. Moving away, or standing nearby: never an approach (distance alone must not alert).
        run {
            val away = Sim()
            for (k in 0..39) away.step(listOf(towards(0.45f to 0.55f, 0.80f to 0.20f, 0.06f, k * 0.1f)), player = PLAYER)
            check(away.report!!.approaches.isEmpty(), "c2 moving away reported as approach")
            check(away.report!!.assessment.level == ThreatLevel.LOW, "c2 away level " + away.report!!.assessment.level)
            check(away.events.none { it.priority != AlertPriority.INFORMATION }, "c2 away raised an alert")

            val idle = Sim()
            for (k in 0..39) idle.step(listOf(0.45f to 0.55f), player = PLAYER)
            check(idle.report!!.approaches.isEmpty(), "c2 standing enemy reported as approach")
            check(idle.report!!.assessment.level == ThreatLevel.LOW && idle.report!!.assessment.headline == "ENEMY NEARBY", "c2 idle " + idle.report!!.assessment.headline)
            check(idle.events.isEmpty(), "c2 idle raised events")
        }

        // 3. Two enemies converging, nobody to help: HIGH, POSSIBLE GANK, a CRITICAL alert last.
        run {
            val sim = Sim()
            for (k in 0..49) {
                val e1 = towards(0.55f to 0.45f, PLAYER, 0.06f, k * 0.1f)
                val e2 = towards(0.60f to 0.70f, PLAYER, 0.06f, k * 0.1f)
                sim.step(listOf(e1, e2), player = PLAYER)
            }
            val r = sim.report!!
            check(r.assessment.level == ThreatLevel.HIGH && r.assessment.headline == "POSSIBLE GANK", "c3 " + r.assessment.level + " " + r.assessment.headline)
            check(sim.events.isNotEmpty() && sim.events.last().priority == AlertPriority.CRITICAL, "c3 last event " + sim.events.lastOrNull()?.priority)
            check(sim.events.size <= 3, "c3 too many events: " + sim.events.size)
            check(r.assessment.explanation.contains("Two visible enemy"), "c3 explanation: " + r.assessment.explanation)
        }

        // 4. The same two enemies, but the player has two allies right next to them: not HIGH, no CRITICAL.
        run {
            val sim = Sim()
            val allies = listOf(0.27f to 0.66f, 0.33f to 0.73f)
            for (k in 0..49) {
                val e1 = towards(0.55f to 0.45f, PLAYER, 0.06f, k * 0.1f)
                val e2 = towards(0.60f to 0.70f, PLAYER, 0.06f, k * 0.1f)
                sim.step(listOf(e1, e2), allies = allies, player = PLAYER)
            }
            val r = sim.report!!
            check(r.assessment.alliesNear == 2, "c4 allies near " + r.assessment.alliesNear)
            check(r.assessment.level == ThreatLevel.MEDIUM, "c4 level " + r.assessment.level)
            check(sim.events.none { it.priority == AlertPriority.CRITICAL }, "c4 CRITICAL despite allies")
        }

        // 5. An enemy near the player vanishes: INFORMATION only, never a threat, then 'visible again'.
        run {
            val sim = Sim()
            for (k in 0..14) sim.step(listOf(0.42f to 0.58f), player = PLAYER)
            for (k in 0..49) sim.step(emptyList(), player = PLAYER)
            val r = sim.report!!
            check(r.missing.size == 1 && r.missing[0].distanceToPlayer != null, "c5 missing list " + r.missing.size)
            check(r.assessment.level == ThreatLevel.LOW && r.assessment.headline == "ENEMIES MISSING NEARBY", "c5 " + r.assessment.level + " " + r.assessment.headline)
            check(r.approaches.isEmpty(), "c5 a missing enemy must never be an approach")
            check(r.assessment.explanation.contains("unknown"), "c5 explanation should say its location is unknown")
            val missingEvents = sim.events.filter { it.title == "ENEMY MISSING" }
            check(missingEvents.size == 1 && missingEvents[0].priority == AlertPriority.INFORMATION, "c5 missing events " + missingEvents.size)
            check(sim.events.none { it.priority == AlertPriority.WARNING || it.priority == AlertPriority.CRITICAL }, "c5 missing enemy raised a warning")
            for (k in 0..14) sim.step(listOf(0.42f to 0.58f), player = PLAYER)
            check(sim.events.count { it.title == "ENEMY VISIBLE" } == 1, "c5 reappearance events " + sim.events.count { it.title == "ENEMY VISIBLE" })
        }

        // 6. Missing enemies alone never reach MEDIUM, however many vanish.
        run {
            val sim = Sim()
            val spots = listOf(0.40f to 0.60f, 0.44f to 0.56f, 0.36f to 0.64f, 0.48f to 0.52f)
            for (k in 0..14) sim.step(spots, player = PLAYER)
            for (k in 0..49) sim.step(emptyList(), player = PLAYER)
            check(sim.report!!.assessment.level == ThreatLevel.LOW, "c6 four vanished enemies gave " + sim.report!!.assessment.level)
        }

        // 7. No reliable player icon: nothing is judged.
        run {
            val sim = Sim()
            for (k in 0..39) sim.step(listOf(towards(0.55f to 0.45f, PLAYER, 0.06f, k * 0.1f)))
            val r = sim.report!!
            check(r.player == null && r.assessment.level == null && r.approaches.isEmpty(), "c7 judged without a player fix")
            check(sim.events.none { it.priority != AlertPriority.INFORMATION }, "c7 raised an alert without a player fix")
        }

        // 8. Heading into the player's lane but not at the player: lane-level movement only.
        run {
            val sim = Sim()
            val p = 0.40f to 0.93f // gold lane
            for (k in 0..29) sim.step(listOf(0.80f to (0.60f + 0.05f * k * 0.1f)), player = p)
            val r = sim.report!!
            check(r.player != null && r.player!!.region == Region.GOLD, "c8 player region " + r.player?.region)
            check(r.approaches.size == 1 && r.approaches[0].level == ApproachLevel.TOWARD_YOUR_LANE, "c8 approaches " + r.approaches.map { it.level })
            check(r.assessment.headline == "MOVEMENT TOWARD YOUR LANE" && r.assessment.level == ThreatLevel.LOW, "c8 " + r.assessment.headline + " " + r.assessment.level)
        }

        // 9. A brief covering of the player's icon keeps the fix for a moment, then it is dropped.
        run {
            val sim = Sim()
            for (k in 0..14) sim.step(listOf(0.80f to 0.20f), player = PLAYER)
            sim.step(listOf(0.80f to 0.20f))
            check(sim.report!!.player != null, "c9 fix should survive a brief dropout")
            for (k in 0..14) sim.step(listOf(0.80f to 0.20f))
            check(sim.report!!.player == null, "c9 fix should be dropped after >1 s")
        }

        // 10. After the enemy stops, the approach is dropped (hold < 3 s with the filter's own delay).
        run {
            val sim = Sim()
            val start = 0.55f to 0.45f
            for (k in 0..24) sim.step(listOf(towards(start, PLAYER, 0.03f, k * 0.1f)), player = PLAYER)
            val stop = towards(start, PLAYER, 0.03f, 2.4f)
            check(sim.report!!.approaches.isNotEmpty(), "c10 should be approaching before the stop")
            for (k in 0..34) sim.step(listOf(stop), player = PLAYER)
            check(sim.report!!.approaches.isEmpty(), "c10 approach should clear after the enemy stands still")
        }
        // 11. An enemy charges you, then stands right beside you: ENGAGING (MEDIUM) for a few seconds, then back to NEARBY.
        run {
            val sim = Sim()
            val start = 0.55f to 0.45f
            for (k in 0..42) sim.step(listOf(towards(start, PLAYER, 0.06f, k * 0.1f)), player = PLAYER)
            val stop = towards(start, PLAYER, 0.06f, 4.2f)
            for (k in 0..29) sim.step(listOf(stop), player = PLAYER)
            val r = sim.report!!
            check(r.assessment.headline == "ENEMY ENGAGING" && r.assessment.level == ThreatLevel.MEDIUM, "c11 at +3 s: " + r.assessment.headline + " " + r.assessment.level)
            check(r.approaches.any { it.level == ApproachLevel.ENEMY_ENGAGING }, "c11 expected an engaging entry")
            for (k in 0..49) sim.step(listOf(stop), player = PLAYER)
            val r2 = sim.report!!
            check(r2.assessment.headline == "ENEMY NEARBY" && r2.assessment.level == ThreatLevel.LOW, "c11 at +8 s: " + r2.assessment.headline + " " + r2.assessment.level)
        }

        // 12. An enemy that was simply standing close to you the whole time is never "engaging" (distance alone).
        run {
            val sim = Sim()
            for (k in 0..79) sim.step(listOf(0.36f to 0.66f), player = PLAYER)
            check(sim.report!!.approaches.isEmpty() && sim.report!!.assessment.headline == "ENEMY NEARBY" && sim.report!!.assessment.level == ThreatLevel.LOW,
                "c12 " + sim.report!!.assessment.headline)
            check(sim.events.isEmpty(), "c12 raised events for a standing enemy")
        }
        return fails
    }
}
