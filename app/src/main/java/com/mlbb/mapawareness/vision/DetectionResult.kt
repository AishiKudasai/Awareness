package com.mlbb.mapawareness.vision

/**
 * ENEMY: pink-red rim. ALLY: blue rim. SELF: green rim (the player's own icon, measured on real
 * screenshots: the green-ringed icon sat at the player's fountain). UNKNOWN: a hero icon whose
 * rim colour matches none of these, so no team is claimed.
 */
enum class IndicatorType { ENEMY, ALLY, SELF, UNKNOWN }

/**
 * One recognized indicator on the minimap.
 * Coordinates are normalized to the minimap crop (0..1, origin top-left).
 *
 * Two confidences are kept separate on purpose:
 *  - recognitionConfidence: how well the shape/size matches a hero indicator.
 *  - colorConfidence: how clean the colour (team classification) is.
 */
data class Detection(
    val type: IndicatorType,
    val x: Float,
    val y: Float,
    val radius: Float,
    val recognitionConfidence: Float,
    val colorConfidence: Float,
    val pixelCount: Int,
    /** Portrait look (see [Appearance]); null if the icon is cut by the map edge. */
    val appearance: FloatArray? = null
)

/** What is visible inside an objective region. Evidence only, no claims about intent. */
data class ObjectiveReading(
    val id: ObjectiveId,
    val region: NormRect,
    val visibleEnemies: Int,
    val visibleAllies: Int,
    val visibleUnclassified: Int = 0
)

data class FrameAnalysis(
    val timestampMs: Long,
    val minimapWidth: Int,
    val minimapHeight: Int,
    val enemies: List<Detection>,
    val allies: List<Detection>,
    val objectives: List<ObjectiveReading>,
    val processingMs: Float,
    /** Hero icons found but not classified as enemy or ally. */
    val unclassified: List<Detection> = emptyList(),
    /** The icon with the player's own rim colour. Empty if it is not visible. */
    val self: List<Detection> = emptyList()
)
