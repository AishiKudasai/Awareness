package com.mlbb.mapawareness.intelligence

import com.mlbb.mapawareness.tracking.TrackSnapshot
import com.mlbb.mapawareness.tracking.TrackingSnapshot

/**
 * Runs the whole threat pipeline on each tracking snapshot and decides which events are NEW.
 * Duplicate prevention: an event key (level + headline, or the missing enemy) is only repeated
 * after its cooldown, a threat event needs the level to hold for a moment, and a level that
 * does not rise is rate-limited. A rise in level always gets through.
 */
class ThreatAnalyzer(private val cfg: ThreatConfig = ThreatConfig()) {
    private val approach = ApproachDetector(cfg)
    private val missingMonitor = MissingEnemyMonitor()
    private val gank = GankDetector(cfg)

    private val lastEmit = HashMap<String, Long>()
    private var stableLevel: ThreatLevel? = null
    private var stableSince = 0L
    private var lowSince: Long? = null
    private var lastThreatEmitMs = -1_000_000L
    private var lastThreatLevelOrdinal = -1

    fun reset() {
        approach.reset()
        missingMonitor.reset()
        lastEmit.clear()
        stableLevel = null
        stableSince = 0L
        lowSince = null
        lastThreatEmitMs = -1_000_000L
        lastThreatLevelOrdinal = -1
    }

    fun update(s: TrackingSnapshot): ThreatReport {
        val now = s.timestampMs
        val player = PlayerLocator.locate(s, cfg.playerMaxAgeMs)
        val approaches = approach.update(s.tracks, player, now)
        val (missing, transitions) = missingMonitor.update(s.tracks, player)
        val assessment = gank.assess(player, s.tracks, approaches, missing)

        val events = ArrayList<ThreatEvent>()
        threatEvent(assessment, now)?.let { events.add(it) }
        for (t in transitions.wentMissing) {
            val key = "MISSING:" + t.id
            if (allow(key, now, cfg.missingCooldownMs)) {
                events.add(ThreatEvent(now, AlertPriority.INFORMATION, key, "ENEMY MISSING",
                    label(t) + " is out of sight (last seen in the " + t.region.name + " area). Where it went is unknown."))
            }
        }
        for (t in transitions.cameBack) {
            val key = "BACK:" + t.id
            if (allow(key, now, cfg.backCooldownMs)) {
                events.add(ThreatEvent(now, AlertPriority.INFORMATION, key, "ENEMY VISIBLE", label(t) + " is visible again."))
            }
        }
        return ThreatReport(now, player, approaches, missing, assessment, events)
    }

    private fun label(t: TrackSnapshot) = "E" + t.id + (t.role?.let { " " + it.name } ?: "")

    private fun allow(key: String, now: Long, cooldownMs: Long): Boolean {
        val last = lastEmit[key]
        if (last != null && now - last < cooldownMs) return false
        lastEmit[key] = now
        return true
    }

    private fun threatEvent(a: ThreatAssessment, now: Long): ThreatEvent? {
        val level = a.level
        if (level != stableLevel) {
            stableLevel = level
            stableSince = now
        }
        if (level == null || level == ThreatLevel.LOW) {
            val ls = lowSince ?: now.also { lowSince = it }
            // after a quiet spell the same situation may alert again
            if (now - ls > 3000) {
                lastEmit.keys.removeAll { it.startsWith("THREAT:") }
                lastThreatLevelOrdinal = -1
            }
            return null
        }
        lowSince = null
        if (now - stableSince < cfg.confirmMs) return null

        val rises = level.ordinal > lastThreatLevelOrdinal
        if (!rises && now - lastThreatEmitMs < 2500) return null // anti-chatter between similar situations
        val key = "THREAT:" + level.name + ":" + a.headline
        val cooldown = if (level == ThreatLevel.HIGH) cfg.criticalCooldownMs else cfg.threatCooldownMs
        if (!allow(key, now, cooldown)) return null

        lastThreatEmitMs = now
        lastThreatLevelOrdinal = level.ordinal
        val multiple = a.enemiesApproaching >= 2 || a.enemiesNear >= 2
        val priority = if (level == ThreatLevel.HIGH && multiple) AlertPriority.CRITICAL else AlertPriority.WARNING
        return ThreatEvent(now, priority, key, a.headline, a.explanation)
    }
}
