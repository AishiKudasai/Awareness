package com.mlbb.mapawareness.tracking

import com.mlbb.mapawareness.vision.IndicatorType

/**
 * VISIBLE       : observed in the most recent analysed frame.
 * RECENTLY_LOST : not observed for a short time; probably a recognition dropout or overlap.
 *                 The position shown is the LAST OBSERVED one, not a current position.
 * UNOBSERVED    : not observed beyond the grace period. Where it went is unknown.
 */
enum class Visibility { VISIBLE, RECENTLY_LOST, UNOBSERVED }

enum class Compass8 { N, NE, E, SE, S, SW, W, NW }

/** An actual sighting. Coordinates are normalized to the minimap (0..1). */
data class Observation(
    val timestampMs: Long,
    val x: Float,
    val y: Float,
    val recognitionConfidence: Float,
    val colorConfidence: Float
)

/**
 * Estimate derived from past OBSERVATIONS only.
 * angleDeg: direction of travel in screen coordinates (0 = right, 90 = down).
 * compass: minimap-up is treated as N. directionConfidence rates only the direction
 * estimate; it says nothing about recognition quality or about future movement.
 */
data class MovementEstimate(
    val stationary: Boolean,
    val angleDeg: Float?,
    val compass: Compass8?,
    val speed: Float,
    val vx: Float,
    val vy: Float,
    val samples: Int,
    val directionConfidence: Float
)

/**
 * One tracked indicator. A track is an indicator trail, NOT a hero identity:
 * after a gap, a reappearing indicator may or may not be the same hero.
 */
data class TrackSnapshot(
    val id: Int,
    val type: IndicatorType,
    val visibility: Visibility,
    val lastObserved: Observation,
    val previousObserved: Observation?,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val unobservedForMs: Long,
    val observationCount: Int,
    /** Smoothed OBSERVED positions. Never extrapolated beyond the last observation. */
    val smoothedX: Float,
    val smoothedY: Float,
    /** Null until enough observations exist. */
    val movement: MovementEstimate?,
    /** Null until enough observations exist. Independent of direction confidence. */
    val positionConfidence: Float?,
    /** How clean the team-colour classification has been. */
    val classificationConfidence: Float,
    val possiblyOccluded: Boolean,
    /** True if this track has been re-matched after being UNOBSERVED (identity is uncertain). */
    val reacquired: Boolean,
    /** Actual observed positions within the trail window, oldest first. Never estimates. */
    val trail: List<Observation> = emptyList(),
    /** Region of the last OBSERVED position. */
    val region: Region = Region.JUNGLE,
    /** Estimated role from where this indicator has been seen. Null until enough observations. */
    val role: Role? = null,
    val roleConfidence: Float? = null
)

data class TrackingSnapshot(
    val timestampMs: Long,
    val tracks: List<TrackSnapshot>
) {
    fun of(type: IndicatorType): List<TrackSnapshot> = tracks.filter { it.type == type }
    fun visible(type: IndicatorType): List<TrackSnapshot> =
        tracks.filter { it.type == type && it.visibility == Visibility.VISIBLE }
}

/** Positions are in minimap-normalized units; speeds in minimap-widths per second. */
data class TrackingConfig(
    val confirmHits: Int = 2,
    val graceMs: Long = 600,
    val occlusionGraceMs: Long = 1500,
    val reacquireWindowMs: Long = 15_000,
    val expireMs: Long = 90_000,
    val trailMs: Long = 20_000,
    /** Unobserved allies / player / unclassified icons are forgotten quickly: they are not worth a ghost. */
    val nonEnemyExpireMs: Long = 3_000,
    val swapLaneSides: Boolean = false,
    /**
     * How far an indicator may move between two analyses and still be the SAME one:
     * gateBase + maxSpeed * dt. Generous on purpose: dashes and blinks cover ~0.1 of the map in
     * one or two frames, and a gate that is too tight turns every dash into a "new hero".
     * Nearest-first matching, class and portrait checks keep close heroes apart.
     */
    val gateBase: Float = 0.10f,
    val maxSpeed: Float = 0.35f,
    val reacquireMaxDist: Float = 0.30f,
    val overlapRadius: Float = 0.07f,
    val maxTracksPerType: Int = 5,
    /** Portrait distance above which two icons are different heroes (measured: same <= 0.053, different >= 0.063). */
    val appearanceReject: Float = 0.09f,
    /** How strongly a portrait difference counts against a match, on top of the map distance. */
    val appearanceWeight: Float = 1.5f,
    val appearanceBlend: Float = 0.15f,
    val minDirectionSamples: Int = 3,
    val minDirectionSpanMs: Long = 400,
    /** Jitter of the detected icon centre, in minimap-widths (about 2 px of a 340 px minimap). */
    val measurementSigma: Float = 0.006f,
    /**
     * How quickly a hero can change velocity (minimap-widths per second squared). Chosen by simulation
     * (noisy tracks at 5 and 10 analyses/s): 0.25 was far too jumpy; 0.04 gives ~6-8 degrees error at the
     * 90th percentile, follows a reversal in ~0.6-0.7 s and shows almost no arrows on stationary heroes.
     */
    val accelSigma: Float = 0.04f,
    /** Below this speed (minimap-widths per second) an indicator counts as stationary. */
    val minSpeed: Float = 0.012f,
    /** Angular uncertainty (radians) at which direction confidence reaches 0. */
    val directionSigmaLimit: Float = 0.7f,
    val historyRetentionMs: Long = 60_000,
    val historyMaxPoints: Int = 300
)
