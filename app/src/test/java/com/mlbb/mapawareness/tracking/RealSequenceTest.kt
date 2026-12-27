package com.mlbb.mapawareness.tracking

import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO

class RealSequenceTest {
    private fun load(name: String): RealSequenceSelfTest.Img {
        val img = ImageIO.read(javaClass.classLoader!!.getResourceAsStream(name)!!)
        val px = IntArray(img.width * img.height)
        img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
        return RealSequenceSelfTest.Img(px, img.width, img.height)
    }

    @Test
    fun ringlessPlayerIsNotAbsorbedByAnEnemy() {
        val f = RealSequenceSelfTest.run(load("real_minimap_06_death.png"), load("real_minimap_08_near.png"), load("real_minimap_07_kill.png"))
        assertTrue(f.joinToString("; "), f.isEmpty())
    }

    @Test
    fun crowdedFightKeepsIdsStableAndRolesSane() {
        val f = RealSequenceSelfTest.runFight(load("real_minimap_10_0248_fight.png"), load("real_minimap_11_0316_fight.png"))
        assertTrue(f.joinToString("; "), f.isEmpty())
    }
}
