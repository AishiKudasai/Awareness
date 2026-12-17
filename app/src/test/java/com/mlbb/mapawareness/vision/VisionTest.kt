package com.mlbb.mapawareness.vision

import org.junit.Assert.assertTrue
import org.junit.Test

class VisionTest {
    @Test
    fun syntheticMinimapChecks() {
        val failures = VisionSelfTest.runAll()
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }
}
