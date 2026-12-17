package com.mlbb.mapawareness.vision

/** Blue-bordered hero indicators. Hue range is a starting guess: tune on-device. */
class AllyDetector : IndicatorDetector(IndicatorType.ALLY, hueMin = 190f, hueMax = 250f)
