package com.mlbb.mapawareness.intelligence

import com.mlbb.mapawareness.tracking.LaneMap
import com.mlbb.mapawareness.tracking.Region
import com.mlbb.mapawareness.tracking.TrackSnapshot
import com.mlbb.mapawareness.tracking.Visibility
import com.mlbb.mapawareness.vision.IndicatorType
import kotlin.math.hypot

/**
 * Decides whether a VISIBLE enemy is moving toward the player, from its observed movement only.
 * Distance alone never triggers anything: the enemy must be moving, its direction must be reasonably
 * certain, and its heading must point at the player (or, for the weakest level, into the player's
 * lane). A candidate must persist for [ThreatConfig.confirmMs] before it is reported, and is kept
 * [ThreatConfig.holdMs] after it stops, so the display does not flicker.
 */
class ApproachDetector(private val cfg: ThreatConfig) {

    private class State(var level: ApproachLevel?, var sinceMs: Long, var reported: ApproachInfo?, var lastTrueMs: Long) {
        var lastApproachMs = -1L
        var lastApproachConf = 0f
    }

    private val states = HashMap<Int, State>()

    fun reset() = states.clear()

    fun update(tracks: List<TrackSnapshot>, player: PlayerFix?, nowMs: Long): List<ApproachInfo> {
        if (player == null) {
            states.clear()
            return emptyList()
        }
        val out = ArrayList<ApproachInfo>()
        val live = HashSet<Int>()
        for (t in tracks) {
            if (t.type != IndicatorType.ENEMY || t.visibility != Visibility.VISIBLE) continue
            live.add(t.id)
            val cand = evaluate(t, player)
            val st = states.getOrPut(t.id) { State(null, nowMs, null, 0L) }
            if (cand != null) {
                if (st.level != cand.level) {
                    st.level = cand.level
                    st.sinceMs = nowMs
                }
                st.lastTrueMs = nowMs
                if (nowMs - st.sinceMs >= cfg.confirmMs) st.reported = cand
            } else {
                st.level = null
                if (st.reported != null && nowMs - st.lastTrueMs > cfg.holdMs) st.reported = null
            }
            // remember genuine approaches, so "reached you" always rests on visible movement toward you
            val rep = st.reported
            if (rep != null && (rep.level == ApproachLevel.ENEMY_APPROACHING || rep.level == ApproachLevel.POSSIBLE_APPROACH)) {
                st.lastApproachMs = nowMs
                st.lastApproachConf = rep.confidence
            }
            if (cand == null && st.lastApproachMs >= 0 && nowMs - st.lastApproachMs <= cfg.engageWindowMs) {
                val dist = hypot(player.x - t.smoothedX, player.y - t.smoothedY)
                if (dist <= cfg.closeRadius) {
                    val label = "E" + t.id + (t.role?.let { " " + it.name } ?: "")
                    st.reported = ApproachInfo(
                        t.id, t.role, ApproachLevel.ENEMY_ENGAGING, dist, 0f, null, t.movement?.compass,
                        st.lastApproachConf * 0.8f, t.lastObserved.timestampMs,
                        label + " is right next to you after heading toward you"
                    )
                }
            }
            st.reported?.let { out.add(it) }
        }
        states.keys.retainAll(live)
        return out.sortedBy { it.distance }
    }

    private fun evaluate(t: TrackSnapshot, p: PlayerFix): ApproachInfo? {
        val mv = t.movement ?: return null
        if (mv.stationary || mv.directionConfidence < cfg.minDirectionConfidence) return null
        val dx = p.x - t.smoothedX
        val dy = p.y - t.smoothedY
        val dist = hypot(dx, dy)
        if (dist < 0.03f) return null // on top of the player: not an approach any more
        val speed = hypot(mv.vx, mv.vy)
        if (speed < 1e-4f) return null
        val closing = (mv.vx * dx + mv.vy * dy) / dist
        val cosA = closing / speed

        val level: ApproachLevel? = when {
            cosA >= cfg.strongCos && closing >= cfg.strongClosing && dist <= cfg.strongRange &&
                mv.directionConfidence >= cfg.strongDirConfidence -> ApproachLevel.ENEMY_APPROACHING
            cosA >= cfg.possibleCos && closing >= cfg.possibleClosing && dist <= cfg.possibleRange ->
                ApproachLevel.POSSIBLE_APPROACH
            entersPlayerLane(t, p, mv.vx, mv.vy, speed) -> ApproachLevel.TOWARD_YOUR_LANE
            else -> null
        }
        if (level == null) return null

        val align = 0.6f + 0.4f * ((cosA - cfg.possibleCos) / (1f - cfg.possibleCos)).coerceIn(0f, 1f)
        val label = "E" + t.id + (t.role?.let { " " + it.name } ?: "")
        return when (level) {
            ApproachLevel.TOWARD_YOUR_LANE -> ApproachInfo(
                t.id, t.role, level, dist, closing.coerceAtLeast(0f), null, mv.compass,
                mv.directionConfidence * 0.6f, t.lastObserved.timestampMs,
                label + " is moving toward your lane (" + p.region.name + ")"
            )
            else -> {
                val ttc = if (closing > 0.005f) (dist / closing).coerceAtMost(30f) else null
                val eta = if (ttc != null) " (about " + Math.round(ttc) + " s away)" else ""
                ApproachInfo(
                    t.id, t.role, level, dist, closing, ttc, mv.compass,
                    mv.directionConfidence * align, t.lastObserved.timestampMs,
                    if (level == ApproachLevel.ENEMY_APPROACHING) label + " is heading toward you" + eta
                    else label + " may be heading toward you" + eta
                )
            }
        }
    }

    /** Extends the enemy's CURRENT heading a few seconds and checks whether it reaches the player's region. */
    private fun entersPlayerLane(t: TrackSnapshot, p: PlayerFix, vx: Float, vy: Float, speed: Float): Boolean {
        if (speed < cfg.laneMinSpeed) return false
        val pr = p.region
        if (pr == Region.ALLY_BASE || pr == Region.ENEMY_BASE) return false
        if (t.region == pr) return false
        for (sec in 1..cfg.laneHorizonSec) {
            val x = (t.smoothedX + vx * sec).coerceIn(0f, 1f)
            val y = (t.smoothedY + vy * sec).coerceIn(0f, 1f)
            if (LaneMap.regionAt(x, y, cfg.swapLaneSides) == pr) return true
        }
        return false
    }
}
