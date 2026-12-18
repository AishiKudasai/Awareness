package com.mlbb.mapawareness.vision

/**
 * Phase 2 objective awareness is REGION-based: it reports how many visible enemy/ally
 * indicators currently sit inside the calibrated Turtle and Lord regions.
 * It does not recognise objective icons and never claims an objective is being attacked.
 */
class ObjectiveDetector {
    fun read(
        calibration: MinimapCalibration,
        enemies: List<Detection>,
        allies: List<Detection>,
        unclassified: List<Detection> = emptyList()
    ): List<ObjectiveReading> =
        calibration.objectiveRegions().map { (id, region) ->
            ObjectiveReading(
                id = id,
                region = region,
                visibleEnemies = enemies.count { region.contains(it.x, it.y) },
                visibleAllies = allies.count { region.contains(it.x, it.y) },
                visibleUnclassified = unclassified.count { region.contains(it.x, it.y) }
            )
        }
}
