package com.mlbb.mapawareness.tracking

/** Bounded list of actual observations for one track. Holds sightings only, never estimates. */
class ObservationHistory(private val retentionMs: Long, private val maxPoints: Int) {
    private val items = ArrayDeque<Observation>()

    val size: Int get() = items.size

    fun add(o: Observation) {
        items.addLast(o)
        while (items.size > maxPoints) items.removeFirst()
    }

    fun prune(nowMs: Long) {
        while (items.isNotEmpty() && nowMs - items.first().timestampMs > retentionMs) {
            items.removeFirst()
        }
    }

    fun all(): List<Observation> = items.toList()

    /** Observations no older than [windowMs] before [endMs]. */
    fun window(endMs: Long, windowMs: Long): List<Observation> =
        items.filter { endMs - it.timestampMs <= windowMs }
}
