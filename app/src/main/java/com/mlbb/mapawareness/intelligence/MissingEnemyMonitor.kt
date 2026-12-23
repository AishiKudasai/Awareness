package com.mlbb.mapawareness.intelligence

import com.mlbb.mapawareness.tracking.TrackSnapshot
import com.mlbb.mapawareness.tracking.Visibility
import com.mlbb.mapawareness.vision.IndicatorType
import kotlin.math.hypot

/**
 * Lists enemies that have dropped out of sight and raises INFORMATION events when one goes missing
 * or comes back. A missing enemy is NOT a threat estimate: only its last observed position is known.
 */
class MissingEnemyMonitor {
    private val wasMissing = HashMap<Int, Boolean>()

    class Transitions(val wentMissing: List<TrackSnapshot>, val cameBack: List<TrackSnapshot>)

    fun reset() = wasMissing.clear()

    fun update(tracks: List<TrackSnapshot>, player: PlayerFix?): Pair<List<MissingEnemy>, Transitions> {
        val missing = ArrayList<MissingEnemy>()
        val went = ArrayList<TrackSnapshot>()
        val back = ArrayList<TrackSnapshot>()
        val live = HashSet<Int>()
        for (t in tracks) {
            if (t.type != IndicatorType.ENEMY) continue
            live.add(t.id)
            // RECENTLY_LOST is a probable recognition dropout; only UNOBSERVED counts as missing
            val isMissing = t.visibility == Visibility.UNOBSERVED
            val was = wasMissing[t.id] ?: false
            if (isMissing && !was) went.add(t)
            if (!isMissing && was && t.visibility == Visibility.VISIBLE) back.add(t)
            wasMissing[t.id] = isMissing || (was && t.visibility != Visibility.VISIBLE)
            if (isMissing) {
                val d = player?.let { hypot(it.x - t.lastObserved.x, it.y - t.lastObserved.y) }
                missing.add(MissingEnemy(t.id, t.role, t.region, t.unobservedForMs, t.lastObserved.x, t.lastObserved.y, d))
            }
        }
        wasMissing.keys.retainAll(live)
        return Pair(missing.sortedBy { it.unobservedForMs }, Transitions(went, back))
    }
}
