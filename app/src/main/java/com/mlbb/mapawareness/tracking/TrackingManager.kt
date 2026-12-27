package com.mlbb.mapawareness.tracking

import com.mlbb.mapawareness.vision.Detection
import com.mlbb.mapawareness.vision.FrameAnalysis
import com.mlbb.mapawareness.vision.IndicatorType

/**
 * Turns per-frame detections into tracks with history. Independent of the UI.
 *
 * Rules that keep it honest:
 *  - A new indicator must be seen in [TrackingConfig.confirmHits] consecutive analyses
 *    before it is reported (removes one-frame recognition errors).
 *  - When an indicator is not seen, its LAST OBSERVED position is kept and marked as such.
 *    No position is ever invented for a track that is not visible.
 *  - A frame with no usable minimap (analysis == null) carries no information, so it
 *    changes nothing: tracks are not marked missing just because the screen was unreadable.
 */
class TrackingManager(initialConfig: TrackingConfig = TrackingConfig()) {
    private var config = initialConfig
    private var movement = MovementTracker(config)
    private val tracks = ArrayList<MutableTrack>()
    private var nextId = 1
    private var lastTs = 0L

    /** Applies new retention settings (e.g. from the calibration screen) without losing tracks. */
    fun updateConfig(c: TrackingConfig) {
        if (c == config) return
        config = c
        movement = MovementTracker(c)
    }

    fun reset() {
        tracks.clear()
        lastTs = 0L
    }

    fun update(analysis: FrameAnalysis?): TrackingSnapshot {
        if (analysis == null) return snapshot(lastTs)
        val now = analysis.timestampMs
        if (now < lastTs) reset() // clock went backwards: old state is meaningless
        lastTs = now
        stepAll(analysis.enemies + analysis.allies + analysis.self + analysis.unclassified, now)
        return snapshot(now)
    }

    /** Actual past observations of a track, oldest first (for movement trails). */
    fun history(trackId: Int): List<Observation> =
        tracks.firstOrNull { it.id == trackId }?.history?.all() ?: emptyList()

    /**
     * One association over ALL classes. A track keeps its class when the rim colour is briefly
     * unreadable, and is upgraded from UNKNOWN when a definite class is seen.
     */
    private fun stepAll(dets: List<Detection>, now: Long) {
        val existing = ArrayList(tracks)
        val match = TrackAssociator.match(existing, dets, now, config)
        val used = BooleanArray(dets.size)

        for (i in existing.indices) {
            val d = match[i]
            if (d < 0) continue
            used[d] = true
            val t = existing[i]
            t.observe(dets[d], now, config)
            if (t.type == IndicatorType.UNKNOWN && dets[d].type != IndicatorType.UNKNOWN) t.type = dets[d].type
            // Three or more icons within 0.2 in the jungle or mid area = a fight or an objective: everybody stands
            // there, which says nothing about role. In the outer lanes a crowd is the normal 2v2 and still counts.
            val crowd = dets.count { it !== dets[d] && Math.hypot((it.x - dets[d].x).toDouble(), (it.y - dets[d].y).toDouble()) <= 0.20 }
            val region = LaneMap.regionAt(dets[d].x, dets[d].y, config.swapLaneSides)
            val fightArea = region == Region.JUNGLE || region == Region.MID
            if (!(crowd >= 2 && fightArea)) t.recordLane(dets[d].x, dets[d].y, config)
            confirmIfNeeded(t)
        }
        for (j in dets.indices) {
            if (!used[j]) spawn(dets[j].type, dets[j], now)
        }
        for (i in existing.indices) {
            if (match[i] < 0) existing[i].markMissed(now, dets, config)
        }
        tracks.removeAll {
            it.drop || now - it.lastSeenMs >
                (if (it.type == IndicatorType.ENEMY) config.expireMs else config.nonEnemyExpireMs)
        }
        enforceTeamCaps()
        for (t in tracks) t.history.prune(now)
    }

    /**
     * A team has five heroes. Indicators first seen without a team colour and later recognised as enemies
     * can push the count past that, so the limit is enforced after every step: the least valuable
     * tracks go first (out of sight longest, then recently lost, and only then the visible one with the
     * fewest sightings).
     */
    private fun enforceTeamCaps() {
        for (type in IndicatorType.values()) {
            val cap = if (type == IndicatorType.SELF) 1 else config.maxTracksPerType
            val same = tracks.filter { it.type == type }
            val excess = same.size - cap
            if (excess <= 0) continue
            val order = same.sortedWith(
                compareBy<MutableTrack>(
                    { when (it.visibility) { Visibility.UNOBSERVED -> 0; Visibility.RECENTLY_LOST -> 1; else -> 2 } },
                    { if (it.visibility == Visibility.VISIBLE) it.observationCount.toLong() else it.lastSeenMs }
                )
            )
            tracks.removeAll(order.take(excess).toSet())
        }
    }

    private fun spawn(type: IndicatorType, d: Detection, now: Long) {
        val sameType = tracks.filter { it.type == type }
        val cap = if (type == IndicatorType.SELF) 1 else config.maxTracksPerType
        if (sameType.size >= cap) {
            // A team has a fixed number of heroes. Make room only by retiring the
            // longest-unobserved track; otherwise ignore the extra indicator.
            val victim = sameType
                .filter { it.visibility == Visibility.UNOBSERVED }
                .minByOrNull { it.lastSeenMs } ?: return
            tracks.remove(victim)
        }
        val t = MutableTrack(type, now, config)
        t.observe(d, now, config)
        confirmIfNeeded(t)
        tracks.add(t)
    }

    private fun confirmIfNeeded(t: MutableTrack) {
        if (t.confirmed && t.id == 0) t.id = nextId++
    }

    private fun snapshot(now: Long): TrackingSnapshot {
        val out = ArrayList<TrackSnapshot>()
        val roles = RoleAssigner.assign(
            tracks.filter { it.type == IndicatorType.ENEMY && it.confirmed && it.id != 0 }.associate { it.id to it.laneCounts }
        )
        for (t in tracks) {
            if (!t.confirmed || t.id == 0) continue
            val last = t.lastObserved ?: continue
            val est = movement.estimate(t.motion)
            val role = roles[t.id]
            val recent = t.history.all().takeLast(5)
            val posConf = if (t.observationCount >= config.minDirectionSamples && recent.isNotEmpty()) {
                recent.map { it.recognitionConfidence }.average().toFloat()
            } else null
            out.add(
                TrackSnapshot(
                    id = t.id,
                    type = t.type,
                    visibility = t.visibility,
                    lastObserved = last,
                    previousObserved = t.previousObserved,
                    firstSeenMs = t.firstSeenMs,
                    lastSeenMs = t.lastSeenMs,
                    unobservedForMs = if (t.visibility == Visibility.VISIBLE) 0L else now - t.lastSeenMs,
                    observationCount = t.observationCount,
                    smoothedX = t.smoothedX,
                    smoothedY = t.smoothedY,
                    movement = est,
                    positionConfidence = posConf,
                    classificationConfidence = t.classificationConfidence,
                    possiblyOccluded = t.possiblyOccluded,
                    reacquired = t.reacquired,
                    trail = t.history.window(t.lastSeenMs, config.trailMs),
                    region = LaneMap.regionAt(last.x, last.y, config.swapLaneSides),
                    role = role?.role,
                    roleConfidence = role?.confidence
                )
            )
        }
        out.sortBy { it.id }
        return TrackingSnapshot(now, out)
    }
}
