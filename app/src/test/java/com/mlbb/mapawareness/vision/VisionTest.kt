package com.mlbb.mapawareness.vision

import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO

class VisionTest {
    @Test
    fun syntheticMinimapChecks() {
        val failures = VisionSelfTest.runAll()
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }

    @Test
    fun realMinimapRegression() {
        val stream = javaClass.classLoader!!.getResourceAsStream("real_minimap_01.png")!!
        val img = ImageIO.read(stream)
        val px = IntArray(img.width * img.height)
        img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
        val failures = VisionSelfTest.runReal(px, img.width, img.height)
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }
}
