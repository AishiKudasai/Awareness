package com.mlbb.mapawareness.vision

/** Red-bordered hero indicators (hue wraps around 0). Hue range is a starting guess: tune on-device. */
class EnemyDetector : IndicatorDetector(IndicatorType.ENEMY, hueMin = 345f, hueMax = 15f)
