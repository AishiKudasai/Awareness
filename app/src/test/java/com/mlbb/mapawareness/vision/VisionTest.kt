package com.mlbb.mapawareness.vision

import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO

class VisionTest {
    private fun load(name: String): Triple<IntArray, Int, Int> {
        val img = ImageIO.read(javaClass.classLoader!!.getResourceAsStream(name)!!)
        val px = IntArray(img.width * img.height)
        img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
        return Triple(px, img.width, img.height)
    }

    @Test
    fun syntheticMinimapChecks() {
        val failures = VisionSelfTest.runAll()
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }

    @Test
    fun realMinimapOne() {
        val (px, w, h) = load("real_minimap_01.png")
        val failures = VisionSelfTest.runReal01(px, w, h)
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }

    @Test
    fun realMinimapTwoWithAlliesEnemiesAndSelf() {
        val (px, w, h) = load("real_minimap_02.png")
        val failures = VisionSelfTest.runReal02(px, w, h)
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }

    @Test
    fun realMinimapThreeOccludedPlayerIsKnownMiss() {
        val (px, w, h) = load("real_minimap_03.png")
        val failures = VisionSelfTest.runReal03(px, w, h)
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }

    @Test
    fun realMinimapFourOverlappingHeroes() {
        val (px, w, h) = load("real_minimap_04.png")
        val failures = VisionSelfTest.runReal04(px, w, h)
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }

    @Test
    fun realMinimapFiveCoveredEnemy() {
        val (px, w, h) = load("real_minimap_05.png")
        val failures = VisionSelfTest.runReal05(px, w, h)
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }

    @Test
    fun realMinimapSixDeath() {
        val (px, w, h) = load("real_minimap_06_death.png")
        val f = VisionSelfTest.runReal06(px, w, h)
        assertTrue(f.joinToString("; "), f.isEmpty())
    }

    @Test
    fun realMinimapSevenRinglessPlayer() {
        val (px, w, h) = load("real_minimap_07_kill.png")
        val f = VisionSelfTest.runReal07(px, w, h)
        assertTrue(f.joinToString("; "), f.isEmpty())
    }

    @Test
    fun realMinimapEightEnemyNextToYou() {
        val (px, w, h) = load("real_minimap_08_near.png")
        val f = VisionSelfTest.runReal08(px, w, h)
        assertTrue(f.joinToString("; "), f.isEmpty())
    }

    @Test
    fun realMinimapNineYouAlone() {
        val (px, w, h) = load("real_minimap_09_0052.png")
        val f = VisionSelfTest.runReal09(px, w, h)
        assertTrue(f.joinToString("; "), f.isEmpty())
    }

    @Test
    fun realMinimapTenCrowdedFight() {
        val (px, w, h) = load("real_minimap_10_0248_fight.png")
        val f = VisionSelfTest.runReal10(px, w, h)
        assertTrue(f.joinToString("; "), f.isEmpty())
    }

    @Test
    fun realMinimapElevenCrowdedFight() {
        val (px, w, h) = load("real_minimap_11_0316_fight.png")
        val f = VisionSelfTest.runReal11(px, w, h)
        assertTrue(f.joinToString("; "), f.isEmpty())
    }
}
