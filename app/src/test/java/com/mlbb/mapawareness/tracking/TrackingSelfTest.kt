package com.mlbb.mapawareness.tracking

import com.mlbb.mapawareness.vision.Detection
import com.mlbb.mapawareness.vision.FrameAnalysis
import com.mlbb.mapawareness.vision.IndicatorType

/** Simulated-detection checks for the tracker. Plain Kotlin so it runs with or without JUnit. */
object TrackingSelfTest {

    private fun det(type: IndicatorType, x: Float, y: Float, rec: Float = 0.9f, col: Float = 0.9f) =
        Detection(type, x, y, 0.04f, rec, col, 100)

    private fun enemy(x: Float, y: Float) = det(IndicatorType.ENEMY, x, y)
    private fun ally(x: Float, y: Float) = det(IndicatorType.ALLY, x, y)

    private fun frame(
        t: Long,
        enemies: List<Detection> = emptyList(),
        allies: List<Detection> = emptyList(),
        unclassified: List<Detection> = emptyList()
    ) = FrameAnalysis(t, 344, 336, enemies, allies, emptyList(), 1f, unclassified)

    private fun near(a: Float, b: Float, tol: Float = 0.005f) = Math.abs(a - b) <= tol

    fun runAll(): List<String> {
        val fails = ArrayList<String>()
        fun check(ok: Boolean, msg: String) { if (!ok) fails.add(msg) }

        // 1. Steady movement to the right: stable id, east, ~0.1/s, high direction confidence.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..7) s = m.update(frame(1000L + 200L * k, listOf(enemy(0.30f + 0.02f * k, 0.5f))))
            val e = s.of(IndicatorType.ENEMY)
            check(e.size == 1, "t1 expected 1 track got " + e.size)
            val t = e.firstOrNull()
            if (t != null) {
                check(t.id == 1 && t.visibility == Visibility.VISIBLE, "t1 id/visibility")
                check(t.observationCount == 8, "t1 obs count " + t.observationCount)
                check(near(t.previousObserved?.x ?: -1f, 0.42f), "t1 previous position")
                val mv = t.movement
                check(mv != null && !mv.stationary && mv.compass == Compass8.E, "t1 compass " + mv?.compass)
                check(mv != null && mv.speed in 0.08f..0.12f, "t1 speed " + mv?.speed)
                check(mv != null && mv.directionConfidence >= 0.7f, "t1 dir confidence " + mv?.directionConfidence)
            }
        }

        // 2. Two enemies passing each other keep their own ids.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..9) {
                s = m.update(frame(1000L + 200L * k, listOf(enemy(0.20f + 0.02f * k, 0.30f), enemy(0.60f - 0.02f * k, 0.40f))))
            }
            val e = s.of(IndicatorType.ENEMY)
            check(e.size == 2, "t2 expected 2 got " + e.size)
            val a = e.firstOrNull { it.id == 1 }
            val b = e.firstOrNull { it.id == 2 }
            check(a != null && near(a.lastObserved.y, 0.30f) && near(a.lastObserved.x, 0.38f), "t2 track 1 swapped")
            check(b != null && near(b.lastObserved.y, 0.40f) && near(b.lastObserved.x, 0.42f), "t2 track 2 swapped")
        }

        // 3. A one-frame detection never becomes a track and consumes no id.
        run {
            val m = TrackingManager()
            m.update(frame(1000, listOf(enemy(0.5f, 0.5f))))
            var s = m.update(frame(1200))
            check(s.tracks.isEmpty(), "t3 false positive reported")
            m.update(frame(1400, listOf(enemy(0.2f, 0.2f))))
            s = m.update(frame(1600, listOf(enemy(0.2f, 0.2f))))
            check(s.tracks.size == 1 && s.tracks[0].id == 1, "t3 id should be 1 got " + s.tracks.firstOrNull()?.id)
        }

        // 4. One missed frame is a dropout, not a disappearance.
        run {
            val m = TrackingManager()
            for (k in 0..2) m.update(frame(1000L + 200L * k, listOf(enemy(0.5f, 0.5f))))
            var s = m.update(frame(1600))
            check(s.tracks.size == 1 && s.tracks[0].visibility == Visibility.RECENTLY_LOST, "t4 expected RECENTLY_LOST")
            s = m.update(frame(1800, listOf(enemy(0.5f, 0.5f))))
            check(s.tracks.size == 1 && s.tracks[0].visibility == Visibility.VISIBLE && s.tracks[0].id == 1, "t4 should recover same id")
            check(!s.tracks[0].reacquired, "t4 should not be flagged reacquired")
        }

        // 5. Disappearance: last observed kept, nothing invented, then expiry.
        run {
            val m = TrackingManager()
            for (k in 0..2) m.update(frame(1000L + 200L * k, listOf(enemy(0.30f + 0.02f * k, 0.5f))))
            var s = m.update(frame(1600))
            for (t in longArrayOf(1800, 2000, 2200)) s = m.update(frame(t))
            val tr = s.tracks.firstOrNull()
            check(tr != null && tr.visibility == Visibility.UNOBSERVED, "t5 expected UNOBSERVED")
            check(tr != null && near(tr.lastObserved.x, 0.34f) && tr.lastObserved.timestampMs == 1400L, "t5 last observed changed")
            check(tr != null && tr.unobservedForMs == 800L, "t5 unobservedFor " + tr?.unobservedForMs)
            s = m.update(frame(1400L + 90_500L))
            check(s.tracks.isEmpty(), "t5 should expire")
        }

        // 6. Reappearance: near = same track (flagged), far = new track.
        run {
            fun unobservedManager(): TrackingManager {
                val m = TrackingManager()
                for (k in 0..2) m.update(frame(1000L + 200L * k, listOf(enemy(0.5f, 0.5f))))
                for (t in longArrayOf(1600, 1800, 2000, 2200)) m.update(frame(t))
                return m
            }
            val m1 = unobservedManager()
            val s1 = m1.update(frame(3000, listOf(enemy(0.53f, 0.5f))))
            check(s1.tracks.size == 1 && s1.tracks[0].id == 1 && s1.tracks[0].reacquired, "t6 near reappearance")

            val m2 = unobservedManager()
            m2.update(frame(3000, listOf(enemy(0.95f, 0.1f))))
            val s2 = m2.update(frame(3200, listOf(enemy(0.95f, 0.1f))))
            val old = s2.tracks.firstOrNull { it.id == 1 }
            val fresh = s2.tracks.firstOrNull { it.id == 2 }
            check(s2.tracks.size == 2, "t6 far expected 2 tracks got " + s2.tracks.size)
            check(old != null && old.visibility == Visibility.UNOBSERVED, "t6 old track should stay unobserved")
            check(fresh != null && fresh.visibility == Visibility.VISIBLE, "t6 new track visible")
        }

        // 7. Overlap: two indicators merge into one blob; the other is not declared missing too early.
        run {
            val m = TrackingManager()
            for (k in 0..2) m.update(frame(1000L + 200L * k, listOf(enemy(0.50f, 0.5f), enemy(0.56f, 0.5f))))
            var s = m.update(null)
            for (k in 0..6) s = m.update(frame(1600L + 200L * k, listOf(enemy(0.53f, 0.5f))))
            check(s.tracks.size == 2, "t7 expected 2 tracks during overlap got " + s.tracks.size)
            val lost = s.tracks.filter { it.visibility != Visibility.VISIBLE }
            check(lost.size == 1 && lost[0].visibility == Visibility.RECENTLY_LOST && lost[0].possiblyOccluded, "t7 occluded track state")
            s = m.update(frame(3000, listOf(enemy(0.48f, 0.5f), enemy(0.58f, 0.5f))))
            check(s.tracks.size == 2 && s.tracks.all { it.visibility == Visibility.VISIBLE }, "t7 should resume both")
        }

        // 8. Stationary indicator: no direction.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..7) s = m.update(frame(1000L + 200L * k, listOf(enemy(0.5f + (if (k % 2 == 0) 0.001f else -0.001f), 0.5f))))
            val mv = s.tracks.firstOrNull()?.movement
            check(mv != null && mv.stationary && mv.angleDeg == null && mv.compass == null, "t8 stationary")
        }

        // 9. Unreadable minimap (null analysis) changes nothing.
        run {
            val m = TrackingManager()
            for (k in 0..2) m.update(frame(1000L + 200L * k, listOf(enemy(0.5f, 0.5f))))
            val before = m.update(null)
            val after = m.update(null)
            check(before.tracks.size == 1 && after.tracks.size == 1, "t9 track count")
            check(after.tracks[0].visibility == Visibility.VISIBLE && after.timestampMs == 1400L, "t9 state changed by null frame")
        }

        // 10. At most 5 indicators per team.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..3) {
                val list = (0..5).map { enemy(0.1f + 0.15f * it, 0.5f) }
                s = m.update(frame(1000L + 200L * k, list))
            }
            check(s.of(IndicatorType.ENEMY).size == 5, "t10 expected 5 got " + s.of(IndicatorType.ENEMY).size)
        }

        // 11. Confidence/movement only with enough observations.
        run {
            val m = TrackingManager()
            m.update(frame(1000, listOf(enemy(0.30f, 0.5f))))
            var s = m.update(frame(1200, listOf(enemy(0.32f, 0.5f))))
            check(s.tracks.size == 1 && s.tracks[0].movement == null && s.tracks[0].positionConfidence == null, "t11 should be insufficient at 2 obs")
            s = m.update(frame(1400, listOf(enemy(0.34f, 0.5f))))
            check(s.tracks[0].positionConfidence != null && s.tracks[0].movement != null, "t11 should be available at 3 obs")
        }

        // 12. History retention and size limit.
        run {
            val h = ObservationHistory(1000, 5)
            for (k in 0..7) h.add(Observation(100L * k, 0.5f, 0.5f, 0.9f, 0.9f))
            check(h.size == 5, "t12 max points " + h.size)
            h.prune(1650)
            check(h.size == 1 && h.all()[0].timestampMs == 700L, "t12 retention " + h.size)
        }

        // 13. Allies are tracked separately; upward motion = N.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..7) s = m.update(frame(1000L + 200L * k, listOf(enemy(0.8f, 0.8f)), listOf(ally(0.3f, 0.7f - 0.02f * k))))
            val a = s.of(IndicatorType.ALLY).firstOrNull()
            check(s.of(IndicatorType.ENEMY).size == 1 && a != null, "t13 separate teams")
            check(a != null && a.movement?.compass == Compass8.N, "t13 ally compass " + a?.movement?.compass)
        }
        // 14. Trail holds only real observations inside the trail window.
        run {
            val m = TrackingManager(TrackingConfig(trailMs = 1000))
            var s = m.update(null)
            val xs = ArrayList<Float>()
            for (k in 0..11) {
                val x = 0.20f + 0.02f * k
                xs.add(x)
                s = m.update(frame(1000L + 200L * k, listOf(enemy(x, 0.5f))))
            }
            val tr = s.tracks.firstOrNull()?.trail ?: emptyList()
            check(tr.size in 5..6, "t14 trail size " + tr.size)
            check(tr.all { o -> xs.any { near(it, o.x) } && o.timestampMs >= 1000L + 200L * 11 - 1000L }, "t14 trail has non-observed points")
            check(tr.zipWithNext().all { (a, b) -> a.timestampMs < b.timestampMs }, "t14 trail order")
        }

        // 15. A lost track keeps its trail and last position; shorter expiry removes it sooner.
        run {
            val m = TrackingManager(TrackingConfig(expireMs = 2000))
            for (k in 0..4) m.update(frame(1000L + 200L * k, listOf(enemy(0.30f + 0.02f * k, 0.5f))))
            var s = m.update(frame(2000))
            for (t in longArrayOf(2200, 2400, 2600, 2800)) s = m.update(frame(t))
            val tr = s.tracks.firstOrNull()
            check(tr != null && tr.visibility == Visibility.UNOBSERVED && tr.trail.size == 5, "t15 lost track trail " + tr?.trail?.size)
            check(tr != null && near(tr.lastObserved.x, 0.38f), "t15 last position moved")
            s = m.update(frame(3700))
            check(s.tracks.size == 1, "t15 should still exist 1.9 s after last sighting")
            s = m.update(frame(4000))
            check(s.tracks.isEmpty(), "t15 should have expired after 2 s")
        }

        // 16. Changing expiry on the fly applies without losing tracks.
        run {
            val m = TrackingManager(TrackingConfig(expireMs = 90_000))
            for (k in 0..2) m.update(frame(1000L + 200L * k, listOf(enemy(0.5f, 0.5f))))
            m.update(frame(5000))
            m.updateConfig(TrackingConfig(expireMs = 3000))
            val s = m.update(frame(9000))
            check(s.tracks.isEmpty(), "t16 new expiry not applied")
        }
        // 17. Rim colour briefly unreadable (UNKNOWN): same track, class kept, no extra track.
        run {
            val m = TrackingManager()
            for (k in 0..2) m.update(frame(1000L + 200L * k, listOf(enemy(0.5f, 0.5f))))
            var s = m.update(null)
            for (k in 3..6) s = m.update(frame(1000L + 200L * k, unclassified = listOf(det(IndicatorType.UNKNOWN, 0.5f, 0.5f))))
            check(s.tracks.size == 1, "t17 expected 1 track got " + s.tracks.size)
            val t = s.tracks.firstOrNull()
            check(t != null && t.type == IndicatorType.ENEMY && t.id == 1 && t.visibility == Visibility.VISIBLE, "t17 class/id lost: " + t?.type)
            check(t != null && t.observationCount == 7, "t17 observations " + t?.observationCount)
        }

        // 18. An UNKNOWN track is upgraded when a definite class is seen (same id).
        run {
            val m = TrackingManager()
            for (k in 0..2) m.update(frame(1000L + 200L * k, unclassified = listOf(det(IndicatorType.UNKNOWN, 0.5f, 0.5f))))
            val s = m.update(frame(1600, listOf(enemy(0.5f, 0.5f))))
            check(s.tracks.size == 1 && s.tracks[0].type == IndicatorType.ENEMY && s.tracks[0].id == 1, "t18 upgrade failed")
        }

        // 19. An enemy and an ally close together are never merged.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..4) s = m.update(frame(1000L + 200L * k, listOf(enemy(0.50f, 0.5f)), listOf(ally(0.54f, 0.5f))))
            check(s.of(IndicatorType.ENEMY).size == 1 && s.of(IndicatorType.ALLY).size == 1 && s.tracks.size == 2, "t19 enemy/ally merged")
        }

        // 20. An icon of ANOTHER class covering a lost indicator counts as possible overlap.
        run {
            val m = TrackingManager()
            for (k in 0..2) m.update(frame(1000L + 200L * k, listOf(enemy(0.50f, 0.5f))))
            var s = m.update(null)
            for (k in 3..6) s = m.update(frame(1000L + 200L * k, allies = listOf(ally(0.52f, 0.5f))))
            val e = s.of(IndicatorType.ENEMY).firstOrNull()
            check(e != null && e.visibility == Visibility.RECENTLY_LOST && e.possiblyOccluded, "t20 occlusion by ally not recognised: " + e?.visibility)
        }
        // 21. Lane geometry and the swap option.
        run {
            fun reg(x: Float, y: Float, swap: Boolean = false) = LaneMap.regionAt(x, y, swap)
            check(reg(0.05f, 0.50f) == Region.EXP && reg(0.50f, 0.05f) == Region.EXP, "t21 top-left lane should be EXP")
            check(reg(0.50f, 0.95f) == Region.GOLD && reg(0.95f, 0.50f) == Region.GOLD, "t21 bottom-right lane should be GOLD")
            check(reg(0.50f, 0.50f) == Region.MID && reg(0.62f, 0.38f) == Region.MID, "t21 centre/diagonal should be MID")
            check(reg(0.20f, 0.42f) == Region.JUNGLE && reg(0.72f, 0.62f) == Region.JUNGLE, "t21 interior should be JUNGLE")
            check(reg(0.08f, 0.92f) == Region.ALLY_BASE && reg(0.92f, 0.08f) == Region.ENEMY_BASE, "t21 bases")
            check(reg(0.05f, 0.50f, true) == Region.GOLD && reg(0.50f, 0.95f, true) == Region.EXP, "t21 swap sides")
        }

        // 22. Role from where an enemy is seen: stays in the gold lane for 4 s => GOLD (needs ~3 s first).
        run {
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..39) s = m.update(frame(1000L + 100L * k, listOf(enemy(0.50f, 0.95f))))
            val t = s.tracks.firstOrNull()
            check(t != null && t.role == Role.GOLD && t.region == Region.GOLD, "t22 role " + t?.role + " region " + t?.region)
            check(t != null && (t.roleConfidence ?: 0f) >= 0.9f, "t22 role confidence " + t?.roleConfidence)
            val m2 = TrackingManager()
            var s2 = m2.update(null)
            for (k in 0..14) s2 = m2.update(frame(1000L + 100L * k, listOf(enemy(0.50f, 0.95f))))
            check(s2.tracks.firstOrNull()?.role == null, "t22 role should wait for enough observations")
        }

        // 23. The enemy team is assigned roles AS A WHOLE: one of each, contested roles are flagged.
        run {
            fun c(vararg v: Float) = floatArrayOf(*v)
            val one = RoleAssigner.assign(mapOf(1 to c(40f, 0f, 2f, 0f)))
            check(one[1]?.role == Role.EXP, "t23 exp")
            val two = RoleAssigner.assign(mapOf(1 to c(0f, 0f, 0f, 40f), 2 to c(0f, 0f, 0f, 34f)))
            check(two[1]?.role == Role.JUNGLE && two[2] == null, "t23 only ONE jungler: " + two.mapValues { it.value.role })
            check((two[1]?.confidence ?: 1f) < 0.8f, "t23 a contested role must be flagged: " + two[1]?.confidence)
            val team = RoleAssigner.assign(mapOf(1 to c(40f, 0f, 0f, 0f), 2 to c(0f, 40f, 0f, 0f), 3 to c(0f, 0f, 40f, 0f), 4 to c(0f, 0f, 0f, 40f), 5 to c(10f, 10f, 10f, 10f)))
            check(team.size == 5 && team.values.map { it.role }.toSet().size == 5, "t23 a full team gets five different roles: " + team.mapValues { it.value.role })
            check(team[5]?.role == Role.ROAM, "t23 spread out => ROAM")
            check(RoleAssigner.assign(mapOf(1 to c(1f, 1f, 1f, 1f))).isEmpty(), "t23 too few observations")
            check(RoleAssigner.assign(mapOf(1 to c(20f, 20f, 0f, 0f))).let { it[1]?.role == Role.EXP || it[1]?.role == Role.GOLD }.not(), "t23 two regions of 50% should not both pass as a clear role")
        }

        // 24. Unobserved allies and unclassified icons are forgotten after seconds, enemies are kept.
        run {
            val m = TrackingManager()
            for (k in 0..2) m.update(frame(1000L + 200L * k, listOf(enemy(0.8f, 0.8f)), listOf(ally(0.2f, 0.2f))))
            var s = m.update(frame(1400 + 2000))
            check(s.tracks.size == 2, "t24 both should still exist after 2 s: " + s.tracks.size)
            s = m.update(frame(1400 + 3500))
            check(s.of(IndicatorType.ALLY).isEmpty() && s.of(IndicatorType.ENEMY).size == 1, "t24 ally should be gone, enemy kept")
        }
        // 25. Direction accuracy under realistic jitter: 45 degrees down-right at 0.06/s, 5 analyses/s.
        run {
            val rnd = java.util.Random(7)
            val errors = ArrayList<Double>()
            for (trial in 0 until 200) {
                val m = TrackingManager()
                var s = m.update(null)
                for (k in 0..14) {
                    val x = 0.30f + 0.06f * 0.7071f * 0.2f * k + (rnd.nextGaussian() * 0.005).toFloat()
                    val y = 0.30f + 0.06f * 0.7071f * 0.2f * k + (rnd.nextGaussian() * 0.005).toFloat()
                    s = m.update(frame(1000L + 200L * k, listOf(enemy(x, y))))
                }
                val mv = s.tracks.firstOrNull()?.movement
                val ang = mv?.angleDeg
                if (mv == null || mv.stationary || ang == null) errors.add(180.0)
                else errors.add(Math.abs(((ang - 45.0 + 540.0) % 360.0) - 180.0))
            }
            errors.sort()
            val p90 = errors[(errors.size * 0.9).toInt()]
            check(p90 < 20.0, "t25 direction error p90 = " + p90 + " deg (median " + errors[100] + ")")
        }

        // 26. A turn is followed quickly: after a reversal the arrow must not keep pointing the old way.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            var x = 0.30f
            for (k in 0..11) { x += 0.02f; s = m.update(frame(1000L + 200L * k, listOf(enemy(x, 0.5f)))) }
            check(s.tracks[0].movement?.compass == Compass8.E, "t26 should be heading E before the turn")
            val wrongWay = ArrayList<Int>()
            for (k in 12..19) {
                x -= 0.02f
                s = m.update(frame(1000L + 200L * k, listOf(enemy(x, 0.5f))))
                val mv = s.tracks[0].movement
                val confidentEast = mv != null && !mv.stationary && (mv.vx > 0f) && mv.directionConfidence >= 0.35f
                if (confidentEast) wrongWay.add(k - 11)
            }
            check(wrongWay.none { it >= 3 }, "t26 still confidently pointing the old way after 3 frames: " + wrongWay)
            val mvEnd = s.tracks[0].movement
            check(mvEnd != null && mvEnd.vx < 0f && mvEnd.directionConfidence >= 0.5f, "t26 should point back W with confidence: " + mvEnd?.compass + " " + mvEnd?.directionConfidence)
        }

        // 27. A stationary indicator with jitter must not get a direction arrow.
        run {
            val rnd = java.util.Random(11)
            var arrows = 0
            for (trial in 0 until 200) {
                val m = TrackingManager()
                var s = m.update(null)
                for (k in 0..14) {
                    s = m.update(frame(1000L + 200L * k, listOf(enemy(0.5f + (rnd.nextGaussian() * 0.005).toFloat(), 0.5f + (rnd.nextGaussian() * 0.005).toFloat()))))
                }
                val mv = s.tracks.firstOrNull()?.movement
                if (mv != null && !mv.stationary && mv.directionConfidence >= 0.35f) arrows++
            }
            check(arrows <= 6, "t27 false arrows on stationary indicators: " + arrows + " of 200")
        }

        // 28. After a long gap the old velocity is discarded (no stale arrow).
        run {
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..9) s = m.update(frame(1000L + 200L * k, listOf(enemy(0.30f + 0.02f * k, 0.5f))))
            check(s.tracks[0].movement?.compass == Compass8.E, "t28 heading before the gap")
            // a gap shorter than 1.5 s keeps the estimate; a longer one discards it
            s = m.update(frame(2800 + 1200, listOf(enemy(0.50f, 0.50f))))
            check(s.tracks[0].movement != null, "t28 short gap should keep the estimate")
            s = m.update(frame(4000 + 2200, listOf(enemy(0.70f, 0.50f))))
            check(s.tracks[0].movement == null, "t28 movement should restart after a long gap: " + s.tracks[0].movement)
        }

        // 29. Display easing: converges, never overshoots, takes the short way round for angles.
        run {
            val f = Ease.factor(16f, 70f)
            check(f > 0f && f < 1f && Ease.factor(160f, 70f) > f, "t29 factor monotonic")
            var v = 0f
            for (i in 0 until 60) v += (1f - v) * f
            check(v > 0.99f && v <= 1f, "t29 convergence " + v)
            val a = Ease.angle(350f, 10f, 0.5f)
            check(Ease.angleDiff(a, 0f) < 1f, "t29 angle wrap " + a)
            check(Ease.angleDiff(10f, 350f) == 20f, "t29 angleDiff")
        }
        // 30. Arrows: enemies only. Moving enemy yes; standing, lost, player, ally, unclassified no.
        run {
            fun arrowFor(type: IndicatorType, moving: Boolean): Boolean {
                val m = TrackingManager()
                var s = m.update(null)
                for (k in 0..14) {
                    val x = if (moving) 0.30f + 0.02f * k else 0.5f
                    val d = det(type, x, 0.5f)
                    val f = when (type) {
                        IndicatorType.ENEMY -> frame(1000L + 200L * k, listOf(d))
                        IndicatorType.ALLY -> frame(1000L + 200L * k, allies = listOf(d))
                        IndicatorType.SELF -> FrameAnalysis(1000L + 200L * k, 344, 336, emptyList(), emptyList(), emptyList(), 1f, emptyList(), listOf(d))
                        IndicatorType.UNKNOWN -> frame(1000L + 200L * k, unclassified = listOf(d))
                    }
                    s = m.update(f)
                }
                val t = s.tracks.firstOrNull() ?: return false
                return ArrowPolicy.shouldShow(t)
            }
            check(arrowFor(IndicatorType.ENEMY, true), "t30 moving enemy should get an arrow")
            check(!arrowFor(IndicatorType.ENEMY, false), "t30 standing enemy must have no arrow")
            check(!arrowFor(IndicatorType.SELF, true), "t30 the player must never get an arrow")
            check(!arrowFor(IndicatorType.ALLY, true), "t30 allies must never get an arrow")
            check(!arrowFor(IndicatorType.UNKNOWN, true), "t30 unclassified icons must never get an arrow")
            // a lost enemy gets none either
            val m = TrackingManager()
            for (k in 0..9) m.update(frame(1000L + 200L * k, listOf(enemy(0.30f + 0.02f * k, 0.5f))))
            var s = m.update(frame(3500))
            check(s.tracks.firstOrNull()?.let { ArrowPolicy.shouldShow(it) } == false, "t30 lost enemy must have no arrow")
        }
        // 31. A ring-less icon with a DIFFERENT portrait must not be absorbed by a nearby enemy track.
        run {
            val lookEnemy = FloatArray(27) { (it * 37 % 100) / 100f }
            val lookPlayer = FloatArray(27) { ((it * 53 + 17) % 100) / 100f }
            check(com.mlbb.mapawareness.vision.Appearance.distance(lookEnemy, lookPlayer) > 0.2f, "t31 test portraits too similar")
            fun d(type: IndicatorType, x: Float, y: Float, look: FloatArray) = Detection(type, x, y, 0.04f, 0.9f, 0.9f, 100, look)
            val m = TrackingManager()
            for (k in 0..4) m.update(frame(1000L + 100L * k, listOf(d(IndicatorType.ENEMY, 0.30f, 0.50f, lookEnemy))))
            var s = m.update(null)
            // the enemy is gone; only the player's ring-less icon (UNKNOWN class, other portrait) is there
            for (k in 5..14) s = m.update(frame(1000L + 100L * k, unclassified = listOf(d(IndicatorType.UNKNOWN, 0.31f, 0.50f, lookPlayer))))
            val enemy = s.of(IndicatorType.ENEMY).firstOrNull()
            check(enemy != null && enemy.visibility != Visibility.VISIBLE, "t31 enemy track was taken over by another hero's icon")
            check(enemy != null && Math.abs(enemy.lastObserved.x - 0.30f) < 0.001f && enemy.observationCount == 5, "t31 enemy history polluted: " + enemy?.observationCount)
            check(s.visible(IndicatorType.UNKNOWN).size == 1, "t31 the ring-less icon should be its own track")
        }

        // 32. Your own icon loses its ring: the same portrait keeps your SELF track, even with an enemy closer.
        run {
            val lookEnemy = FloatArray(27) { (it * 37 % 100) / 100f }
            val lookPlayer = FloatArray(27) { ((it * 53 + 17) % 100) / 100f }
            fun d(type: IndicatorType, x: Float, y: Float, look: FloatArray) = Detection(type, x, y, 0.04f, 0.9f, 0.9f, 100, look)
            fun self(t: Long, x: Float, y: Float) = FrameAnalysis(t, 344, 336, emptyList(), emptyList(), emptyList(), 1f, emptyList(), listOf(d(IndicatorType.SELF, x, y, lookPlayer)))
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..4) s = m.update(FrameAnalysis(1000L + 100L * k, 344, 336, listOf(d(IndicatorType.ENEMY, 0.325f, 0.51f, lookEnemy)), emptyList(), emptyList(), 1f, emptyList(),
                listOf(d(IndicatorType.SELF, 0.30f, 0.50f, lookPlayer))))
            val selfId = s.of(IndicatorType.SELF).first().id
            // enemy out of sight, your ring gone: only an UNKNOWN icon with YOUR portrait, nearer to the enemy's last spot
            for (k in 5..14) s = m.update(frame(1000L + 100L * k, unclassified = listOf(d(IndicatorType.UNKNOWN, 0.33f, 0.51f, lookPlayer))))
            val me = s.of(IndicatorType.SELF).firstOrNull()
            check(me != null && me.id == selfId && me.visibility == Visibility.VISIBLE, "t32 player track lost when the ring vanished")
            check(s.of(IndicatorType.ENEMY).none { it.visibility == Visibility.VISIBLE }, "t32 an enemy was shown at the player's icon")
        }
        // 33. A dash or blink (about 0.1 of the map in one frame) is the SAME hero, not a new one.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            for (k in 0..9) s = m.update(frame(1000L + 100L * k, listOf(enemy(0.50f, 0.50f))))
            val id = s.tracks[0].id
            for (k in 10..19) s = m.update(frame(1000L + 100L * k, listOf(enemy(0.60f, 0.50f))))
            check(s.of(IndicatorType.ENEMY).size == 1 && s.tracks[0].id == id && s.tracks[0].visibility == Visibility.VISIBLE,
                "t33 a dash created a new hero: " + s.tracks.map { it.id })
            // two heroes 0.1 apart that both move keep their own ids
            val m2 = TrackingManager()
            var s2 = m2.update(null)
            for (k in 0..14) s2 = m2.update(frame(1000L + 100L * k, listOf(enemy(0.40f + 0.01f * k, 0.50f), enemy(0.55f - 0.01f * k, 0.60f))))
            check(s2.tracks.size == 2 && s2.tracks.map { it.id }.toSet() == setOf(1, 2), "t33 close heroes swapped/split: " + s2.tracks.map { it.id })
        }

        // 34. Team size: never more than five enemy tracks, even when icons first seen without a colour become enemies.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            val spots = (0..6).map { 0.08f + 0.13f * it to 0.30f }
            for (k in 0..4) s = m.update(frame(1000L + 100L * k, unclassified = spots.map { det(IndicatorType.UNKNOWN, it.first, it.second) }))
            for (k in 5..14) s = m.update(frame(1000L + 100L * k, enemies = spots.map { enemy(it.first, it.second) }))
            check(s.of(IndicatorType.ENEMY).size <= 5, "t34 more than five enemies: " + s.of(IndicatorType.ENEMY).size)
        }

        // 35. In a crowd (three or more icons close together) sightings do not count toward the role guess.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            val crowd = listOf(0.60f to 0.60f, 0.64f to 0.62f, 0.58f to 0.64f, 0.63f to 0.58f)
            for (k in 0..59) s = m.update(frame(1000L + 100L * k, crowd.map { enemy(it.first, it.second) }))
            check(s.tracks.all { it.role == null }, "t35 roles were guessed from a fight: " + s.tracks.map { it.role })
        }
        // 36. A 2v2 in the gold lane is NOT a crowd for role purposes: lane sightings keep counting.
        run {
            val m = TrackingManager()
            var s = m.update(null)
            val enemies = listOf(0.50f to 0.95f, 0.60f to 0.93f)
            val allies = listOf(0.52f to 0.94f, 0.56f to 0.95f)
            for (k in 0..59) s = m.update(frame(1000L + 100L * k, enemies.map { enemy(it.first, it.second) }, allies.map { ally(it.first, it.second) }))
            check(s.of(IndicatorType.ENEMY).any { it.role == Role.GOLD }, "t36 laning enemies should get GOLD: " + s.of(IndicatorType.ENEMY).map { it.role })
        }
        return fails
    }
}
