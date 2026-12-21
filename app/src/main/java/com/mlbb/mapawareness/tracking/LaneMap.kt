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

/**
 * Guesses a role from the share of time an indicator was seen in each region (bases ignored):
 * one region >= 60% gives that role, three or more regions with >= 15% each gives ROAM,
 * otherwise unknown. Needs enough observations first.
 */
object RoleEstimator {
    /** counts index: 0 EXP, 1 GOLD, 2 MID, 3 JUNGLE. Returns role and confidence (the share). */
    fun estimate(counts: FloatArray, minTotal: Float = 8f): Pair<Role?, Float> {
        val total = counts.sum()
        if (total < minTotal) return Pair(null, 0f)
        var best = 0
        for (i in 1 until counts.size) if (counts[i] > counts[best]) best = i
        val share = counts[best] / total
        if (share >= 0.6f) {
            val role = when (best) {
                0 -> Role.EXP
                1 -> Role.GOLD
                2 -> Role.MID
                else -> Role.JUNGLE
            }
            return Pair(role, share)
        }
        val spread = counts.count { it / total >= 0.15f }
        return if (spread >= 3) Pair(Role.ROAM, 1f - share) else Pair(null, 0f)
    }

    fun index(region: Region): Int = when (region) {
        Region.EXP -> 0
        Region.GOLD -> 1
        Region.MID -> 2
        Region.JUNGLE -> 3
        else -> -1
    }
}
