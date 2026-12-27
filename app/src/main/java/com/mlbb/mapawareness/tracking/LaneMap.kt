package com.mlbb.mapawareness.tracking

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

enum class Region { EXP, GOLD, MID, JUNGLE, ALLY_BASE, ENEMY_BASE }

/** Roles are ESTIMATED from where an enemy has been seen, never read from the hero icon. */
enum class Role { GOLD, MID, EXP, JUNGLE, ROAM }

/**
 * Splits the minimap into lanes, jungle and bases. Coordinates are minimap-normalized with the
 * ally base bottom-left and the enemy base top-right (as on every measured screenshot).
 * The EXP lane is the outer lane on the top-left side, the gold lane the outer lane on the
 * bottom-right side; [swapSides] flips that if your map is the other way round.
 * Boundaries are measured approximations (outer lanes ~0.13 wide, bases ~0.30 radius).
 */
object LaneMap {
    private const val BASE_RADIUS = 0.30f
    private const val LANE_WIDTH = 0.13f
    private const val MID_HALF_WIDTH = 0.09f

    fun regionAt(x: Float, y: Float, swapSides: Boolean = false): Region {
        if (hypot(x, 1f - y) < BASE_RADIUS) return Region.ALLY_BASE
        if (hypot(1f - x, y) < BASE_RADIUS) return Region.ENEMY_BASE
        val side = x + y - 1f // < 0: top-left half, > 0: bottom-right half
        val edge = min(min(x, y), min(1f - x, 1f - y))
        if (edge < LANE_WIDTH) {
            val topLeft = side < 0f
            return if (topLeft != swapSides) Region.EXP else Region.GOLD
        }
        if (abs(side) / 1.4142135f < MID_HALF_WIDTH) return Region.MID
        return Region.JUNGLE
    }
}

/** Region helper for the lane counters (0 EXP, 1 GOLD, 2 MID, 3 JUNGLE; bases are not counted). */
object RoleEstimator {
    fun index(region: Region): Int = when (region) {
        Region.EXP -> 0
        Region.GOLD -> 1
        Region.MID -> 2
        Region.JUNGLE -> 3
        else -> -1
    }
}

/**
 * Assigns roles to the enemy team AS A WHOLE, because a team has one of each: at most one GOLD, MID, EXP,
 * JUNGLE and ROAM. Per hero, a lane or jungle role needs clearly more than half (55%) of its (crowd-free) sightings there and
 * about 3 s of sightings; ROAM needs sightings spread over three or more areas. Candidates are taken from the
 * strongest down, and a hero that loses a contested role gets no role instead of a wrong one. A contested
 * assignment gets a lower confidence (shown as "?").
 */
object RoleAssigner {
    class Result(val role: Role, val confidence: Float)

    private val ROLES = arrayOf(Role.EXP, Role.GOLD, Role.MID, Role.JUNGLE)
    private class Cand(val id: Int, val role: Role, val score: Float, val total: Float)

    fun assign(counts: Map<Int, FloatArray>, minTotal: Float = 30f): Map<Int, Result> {
        val cands = ArrayList<Cand>()
        for ((id, c) in counts) {
            val total = c.sum()
            if (total < minTotal) continue
            var best = 0f
            var spread = 0
            for (i in 0..3) {
                val share = c[i] / total
                if (share > best) best = share
                if (share >= 0.15f) spread++
                if (share >= 0.55f) cands.add(Cand(id, ROLES[i], share, total))
            }
            if (spread >= 3 && best < 0.55f) cands.add(Cand(id, Role.ROAM, 1f - best, total))
        }
        cands.sortWith(compareByDescending<Cand> { it.score }.thenByDescending { it.total })
        val takenRoles = HashSet<Role>()
        val doneIds = HashSet<Int>()
        val out = HashMap<Int, Result>()
        for (c in cands) {
            if (c.role in takenRoles || c.id in doneIds) continue
            takenRoles.add(c.role)
            doneIds.add(c.id)
            val contested = cands.any { it.role == c.role && it.id != c.id && it.score >= c.score - 0.15f }
            out[c.id] = Result(c.role, if (contested) c.score * 0.75f else c.score)
        }
        return out
    }
}
