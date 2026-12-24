package com.mlbb.mapawareness.intelligence

import com.mlbb.mapawareness.tracking.TrackSnapshot
import com.mlbb.mapawareness.tracking.Visibility
import com.mlbb.mapawareness.vision.IndicatorType
import kotlin.math.hypot
import kotlin.math.min

/**
 * Turns approach information, nearby visible enemies, recently vanished enemies and visible allies
 * into one explained threat level. Rules it keeps:
 *  - nothing is judged without a reliable position for the player;
 *  - an enemy that vanished is NEVER counted as approaching: it can only add a small amount of
 *    caution and can never raise the level to MEDIUM by itself;
 *  - a quiet minimap is never called safe: LOW says so explicitly.
 */
class GankDetector(private val cfg: ThreatConfig) {

    fun assess(
        player: PlayerFix?,
        tracks: List<TrackSnapshot>,
        approaches: List<ApproachInfo>,
        missing: List<MissingEnemy>
    ): ThreatAssessment {
        if (player == null) {
            return ThreatAssessment(
                null, "THREAT UNAVAILABLE",
                "Your own icon is not visible (you may be dead, or it is covered), so enemy distances to you cannot be judged.",
                null, 0, 0, 0, 0, 0f, emptyList()
            )
        }
        val enemies = tracks.filter { it.type == IndicatorType.ENEMY && it.visibility == Visibility.VISIBLE }
        val near = enemies.filter { hypot(it.smoothedX - player.x, it.smoothedY - player.y) <= cfg.nearRadius }
        val strong = approaches.filter { it.level == ApproachLevel.ENEMY_APPROACHING }
        val possible = approaches.filter { it.level == ApproachLevel.POSSIBLE_APPROACH }
        val lane = approaches.filter { it.level == ApproachLevel.TOWARD_YOUR_LANE }
        val engaged = approaches.filter { it.level == ApproachLevel.ENEMY_ENGAGING }
        val hard = strong.size + engaged.size
        val core = (near.map { it.id } + strong.map { it.trackId } + possible.map { it.trackId } + engaged.map { it.trackId }).distinct()
        val alliesNear = tracks.count {
            it.type == IndicatorType.ALLY && it.visibility == Visibility.VISIBLE &&
                hypot(it.smoothedX - player.x, it.smoothedY - player.y) <= cfg.allyRadius
        }
        val missingNear = missing.filter {
            val d = it.distanceToPlayer
            d != null && d <= cfg.missingRadius && it.unobservedForMs <= cfg.missingRecentMs
        }
        val nearIdle = near.count { n -> approaches.none { it.trackId == n.id } }

        val score = 2f * hard + 1f * (possible.size + lane.size) + 0.5f * nearIdle +
            0.4f * min(missingNear.size, 3) - 0.8f * min(alliesNear, 3)
        val threatening = core.size
        val outnumbered = threatening > alliesNear + 1 // you plus the allies next to you

        val level = when {
            hard >= 2 && outnumbered -> ThreatLevel.HIGH
            threatening >= 3 && alliesNear == 0 && (hard + possible.size) >= 1 -> ThreatLevel.HIGH
            score >= 3.5f && outnumbered -> ThreatLevel.HIGH
            score >= 1.5f || hard >= 1 || (possible.size + lane.size) >= 2 -> ThreatLevel.MEDIUM
            else -> ThreatLevel.LOW
        }

        val headline = when {
            hard >= 1 && (hard + possible.size) >= 2 -> "POSSIBLE GANK"
            engaged.isNotEmpty() -> "ENEMY ENGAGING"
            strong.isNotEmpty() -> "ENEMY APPROACHING"
            possible.isNotEmpty() -> "POSSIBLE APPROACH"
            lane.isNotEmpty() -> "MOVEMENT TOWARD YOUR LANE"
            missingNear.isNotEmpty() -> "ENEMIES MISSING NEARBY"
            near.isNotEmpty() -> "ENEMY NEARBY"
            else -> "NO VISIBLE THREAT"
        }

        val parts = ArrayList<String>()
        val moving = strong + possible
        val movers = moving + engaged
        if (movers.isNotEmpty()) {
            val names = movers.joinToString(", ") { "E" + it.trackId + (it.role?.let { r -> " " + r.name } ?: "") }
            val what = when {
                engaged.isEmpty() -> "moving toward you"
                moving.isEmpty() -> "right next to you after heading toward you"
                else -> "moving toward you or already next to you"
            }
            parts.add(words(movers.size).replaceFirstChar { it.uppercase() } + " visible enemy indicator" +
                (if (movers.size == 1) " is " else "s are ") + what + " (" + names + ").")
        }
        if (lane.isNotEmpty()) {
            parts.add(lane.joinToString(" ") { it.text + "." })
        }
        if (moving.isEmpty() && lane.isEmpty() && engaged.isEmpty() && near.isNotEmpty()) {
            val names = near.joinToString(", ") { "E" + it.id + (it.role?.let { r -> " " + r.name } ?: "") }
            parts.add(names + (if (near.size == 1) " is" else " are") + " visible nearby but not moving toward you.")
        }
        if (moving.isNotEmpty() || lane.isNotEmpty() || engaged.isNotEmpty()) {
            parts.add(
                when {
                    alliesNear == 1 -> "One ally nearby."
                    alliesNear > 1 -> alliesNear.toString() + " allies nearby."
                    else -> "No allies nearby."
                }
            )
        }
        if (missingNear.isNotEmpty()) {
            parts.add(words(missingNear.size).replaceFirstChar { it.uppercase() } + " enemy indicator" +
                (if (missingNear.size == 1) " was" else "s were") +
                " last seen near you and is out of sight; where " + (if (missingNear.size == 1) "it" else "they") +
                " went is unknown.")
        }
        if (parts.isEmpty()) {
            parts.add("No visible enemy is moving toward you. Enemies you cannot see are not counted, so this does not mean you are safe.")
        }

        val evidence = approaches.map { it.confidence }
        val confidence = if (evidence.isEmpty()) null else (evidence.average().toFloat() * player.confidence).coerceIn(0f, 1f)

        return ThreatAssessment(
            level, headline, parts.joinToString(" "), confidence,
            near.size, strong.size + possible.size + engaged.size, alliesNear, missingNear.size, score,
            (core + lane.map { it.trackId }).distinct()
        )
    }

    private fun words(n: Int) = when (n) {
        1 -> "one"; 2 -> "two"; 3 -> "three"; 4 -> "four"; 5 -> "five"; else -> n.toString()
    }
}
