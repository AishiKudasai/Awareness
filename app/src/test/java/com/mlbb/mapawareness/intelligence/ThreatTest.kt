package com.mlbb.mapawareness.intelligence

import org.junit.Assert.assertTrue
import org.junit.Test

class ThreatTest {
    @Test
    fun simulatedFights() {
        val failures = ThreatSelfTest.runAll()
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }
}
