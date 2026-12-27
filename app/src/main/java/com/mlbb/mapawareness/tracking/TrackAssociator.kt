package com.mlbb.mapawareness.tracking

import com.mlbb.mapawareness.vision.Appearance
import com.mlbb.mapawareness.vision.Detection
import kotlin.math.hypot
import kotlin.math.min

/** Mutable per-indicator state. Internal to the tracking package. */
internal class MutableTrack(
    /** Can be upgraded from UNKNOWN to a definite class; a definite class is never downgraded. */
    var type: com.mlbb.mapawareness.vision.IndicatorType,
    val firstSeenMs: Long,
    config: TrackingConfig
) {
    var id = 0 // assigned on confirmation, so discarded false positives never consume IDs
    var confirmed = false
    var drop = false
    var visibility = Visibility.VISIBLE
    var lastObserved: Observation? = null
    var previousObserved: Observation? = null
    var lastSeenMs = firstSeenMs
    var observationCount = 0
    var consecutiveHits = 0
    var smoothedX = 0f
    var smoothedY = 0f
    var classificationConfidence = 0f
    var possiblyOccluded = false
    var reacquired = false
    /** Time-decayed counts of where this indicator was seen: EXP, GOLD, MID, JUNGLE. */
    val laneCounts = FloatArray(4)
    val motion = MotionFilter()
    /** Learned look of this hero, so heroes can be told apart and a ring-less icon recognised. */
    var appearance: FloatArray? = null
    val history = ObservationHistory(config.historyRetentionMs, config.historyMaxPoints)

    fun observe(d: Detection, now: Long, config: TrackingConfig) {
        val wasUnobserved = visibility == Visibility.UNOBSERVED
        val o = Observation(now, d.x, d.y, d.recognitionConfidence, d.colorConfidence)
        history.add(o)
        previousObserved = lastObserved
        lastObserved = o
        lastSeenMs = now
        motion.update(now, d.x, d.y, config.measurementSigma, config.accelSigma)
        val look = d.appearance
        if (look != null) {
            val mine = appearance
            if (mine == null) appearance = look.copyOf() else Appearance.blend(mine, look, config.appearanceBlend)
        }
        smoothedX = motion.x
        smoothedY = motion.y
        classificationConfidence =
            if (observationCount == 0) d.colorConfidence
            else 0.7f * classificationConfidence + 0.3f * d.colorConfidence
        observationCount++
        consecutiveHits++
        if (!confirmed && consecutiveHits >= config.confirmHits) confirmed = true
        visibility = Visibility.VISIBLE
        possiblyOccluded = false
        if (wasUnobserved) reacquired = true
    }

    /**
     * Remembers where this indicator was seen (for the role guess). Called only when it is NOT in a
     * crowd: in a fight or at an objective everybody stands in the same place, which says nothing about role.
     * Long memory (about 2 minutes at 10 analyses/s) so the laning phase keeps counting.
     */
    fun recordLane(x: Float, y: Float, config: TrackingConfig) {
        val idx = RoleEstimator.index(LaneMap.regionAt(x, y, config.swapLaneSides))
        for (k in laneCounts.indices) laneCounts[k] *= 0.9995f
        if (idx >= 0) laneCounts[idx] += 1f
    }

    fun markMissed(now: Long, currentDetections: List<Detection>, config: TrackingConfig) {
        consecutiveHits = 0
        if (!confirmed) {
            drop = true // never confirmed: treat as a one-off recognition error
            return
        }
        val last = lastObserved ?: return
        possiblyOccluded = currentDetections.any {
            hypot(it.x - last.x, it.y - last.y) < config.overlapRadius
        }
        val grace = if (possiblyOccluded) config.occlusionGraceMs else config.graceMs
        visibility = if (now - lastSeenMs <= grace) Visibility.RECENTLY_LOST else Visibility.UNOBSERVED
    }
}

private class Candidate(val track: Int, val det: Int, val cost: Float)

/**
 * An icon whose rim colour is briefly unreadable (UNKNOWN) may still be the same indicator as a
 * classified track, but an ENEMY can never be matched to an ALLY or to the player.
 */
private fun compatible(t: MutableTrack, d: Detection) =
    t.type == d.type ||
        d.type == com.mlbb.mapawareness.vision.IndicatorType.UNKNOWN ||
        t.type == com.mlbb.mapawareness.vision.IndicatorType.UNKNOWN

/** Greedy nearest-first assignment with distance gating. */
internal object TrackAssociator {

    /** Returns, for each track, the index of its matched detection or -1. */
    fun match(tracks: List<MutableTrack>, dets: List<Detection>, now: Long, cfg: TrackingConfig): IntArray {
        val result = IntArray(tracks.size) { -1 }
        val candidates = ArrayList<Candidate>()
        for (i in tracks.indices) {
            val t = tracks[i]
            val last = t.lastObserved ?: continue
            val dtMs = now - t.lastSeenMs
            if (t.visibility == Visibility.UNOBSERVED && dtMs > cfg.reacquireWindowMs) continue
            val gate = min(cfg.gateBase + cfg.maxSpeed * (dtMs / 1000f), cfg.reacquireMaxDist)
            val penalty = if (t.visibility == Visibility.UNOBSERVED) 0.02f else 0f
            for (j in dets.indices) {
                if (!compatible(t, dets[j])) continue
                // a clearly different portrait is a different hero, whatever the map distance
                val mine = t.appearance
                val theirs = dets[j].appearance
                val look = if (mine != null && theirs != null) Appearance.distance(mine, theirs) else null
                if (look != null && look > cfg.appearanceReject) continue
                val dist = hypot(dets[j].x - last.x, dets[j].y - last.y)
                // prefer a same-class match when two are possible
                val classPenalty = if (t.type != dets[j].type) 0.03f else 0f
                if (dist <= gate) candidates.add(Candidate(i, j, dist + penalty + classPenalty + (look ?: 0f) * cfg.appearanceWeight))
            }
        }
        candidates.sortBy { it.cost }
        val detTaken = BooleanArray(dets.size)
        for (c in candidates) {
            if (result[c.track] != -1 || detTaken[c.det]) continue
            result[c.track] = c.det
            detTaken[c.det] = true
        }
        return result
    }
}
