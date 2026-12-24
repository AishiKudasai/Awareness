package com.mlbb.mapawareness.intelligence

import com.mlbb.mapawareness.tracking.Compass8
import com.mlbb.mapawareness.tracking.Region
import com.mlbb.mapawareness.tracking.Role

enum class ThreatLevel { LOW, MEDIUM, HIGH }

/** ENEMY_ENGAGING: an enemy that was heading at you a moment ago and is now right beside you. */
enum class ApproachLevel { ENEMY_APPROACHING, POSSIBLE_APPROACH, TOWARD_YOUR_LANE, ENEMY_ENGAGING }

/** Alert categories from the spec: CRITICAL, WARNING, INFORMATION (OBJECTIVE comes with Phase 6/7). */
enum class AlertPriority { CRITICAL, WARNING, INFORMATION }

enum class ConfidenceBand {
    LOW, MEDIUM, HIGH;

    companion object {
        fun of(v: Float): ConfidenceBand = when {
            v < 0.4f -> LOW
            v < 0.7f -> MEDIUM
            else -> HIGH
        }
    }
}

/** Where the player is, from the player's OWN icon. Only produced when that icon is reliably seen. */
data class PlayerFix(
    val x: Float,
    val y: Float,
    val region: Region,
    val ageMs: Long,
    val confidence: Float
)

/** An enemy whose visible movement points at the player (or the player's lane). All values are estimates. */
data class ApproachInfo(
    val trackId: Int,
    val role: Role?,
    val level: ApproachLevel,
    val distance: Float,
    /** Speed along the line to the player (minimap-widths per second). */
    val closingSpeed: Float,
    /** Rough time to reach the player if nothing changes. Null for lane-level movement. */
    val secondsToReach: Float?,
    val heading: Compass8?,
    val confidence: Float,
    val lastObservedMs: Long,
    val text: String
)

/** An enemy indicator not visible any more. Only its LAST OBSERVED position is known. */
data class MissingEnemy(
    val trackId: Int,
    val role: Role?,
    val lastRegion: Region,
    val unobservedForMs: Long,
    val lastX: Float,
    val lastY: Float,
    val distanceToPlayer: Float?
)

data class ThreatAssessment(
    /** Null when it cannot be assessed (player icon not reliably visible). */
    val level: ThreatLevel?,
    val headline: String,
    val explanation: String,
    /** Null when there is no evidence to rate. Separate from recognition and direction confidence. */
    val confidence: Float?,
    val enemiesNear: Int,
    val enemiesApproaching: Int,
    val alliesNear: Int,
    val missingNear: Int,
    val score: Float,
    val involvedTracks: List<Int>
)

data class ThreatEvent(
    val timestampMs: Long,
    val priority: AlertPriority,
    /** Used for duplicate prevention. */
    val key: String,
    val title: String,
    val message: String
)

data class ThreatReport(
    val timestampMs: Long,
    val player: PlayerFix?,
    val approaches: List<ApproachInfo>,
    val missing: List<MissingEnemy>,
    val assessment: ThreatAssessment,
    /** Events that are NEW in this update (after cooldown and duplicate filtering). */
    val events: List<ThreatEvent>
)

/** All thresholds in one place. Distances are minimap-widths, speeds are minimap-widths per second. */
data class ThreatConfig(
    val swapLaneSides: Boolean = false,
    val minDirectionConfidence: Float = 0.4f,

    // approach: heading within 25 / 40 degrees of the line to the player
    val strongCos: Float = 0.906f,
    val possibleCos: Float = 0.766f,
    val strongClosing: Float = 0.03f,
    val possibleClosing: Float = 0.015f,
    val strongRange: Float = 0.35f,
    val possibleRange: Float = 0.50f,
    val strongDirConfidence: Float = 0.6f,
    val laneMinSpeed: Float = 0.02f,
    val laneHorizonSec: Int = 8,
    /** Within this distance, an enemy that approached in the last [engageWindowMs] counts as engaging. */
    val closeRadius: Float = 0.12f,
    val engageWindowMs: Long = 5_000,
    /** A candidate must hold this long before it is reported, and is kept this long after it stops. */
    val confirmMs: Long = 300,
    val holdMs: Long = 1000,

    // gank assessment
    val nearRadius: Float = 0.30f,
    val allyRadius: Float = 0.25f,
    val missingRadius: Float = 0.35f,
    val missingRecentMs: Long = 20_000,

    // player fix
    val playerMaxAgeMs: Long = 1000,

    // events
    val threatCooldownMs: Long = 10_000,
    val criticalCooldownMs: Long = 6_000,
    val missingCooldownMs: Long = 30_000,
    val backCooldownMs: Long = 10_000
)
