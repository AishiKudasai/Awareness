package com.mlbb.mapawareness.tracking

import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingTest {
    @Test
    fun simulatedTrackingChecks() {
        val failures = TrackingSelfTest.runAll()
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }
}
