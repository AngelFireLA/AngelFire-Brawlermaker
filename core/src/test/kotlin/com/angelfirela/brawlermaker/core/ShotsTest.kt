package com.angelfirela.brawlermaker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Checks the attack previews against what the brawlers of v29 are known to do. */
class ShotsTest {
    private val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())
    private val game by lazy { GameData.load(ApkGameFiles(apk)) }

    @Before fun needsTheGame() = assumeTrue("no test APK given", apk.isFile)

    private fun style(name: String) = game.styles.first { it.label == name }
    private fun shots(name: String, change: Skill.() -> Skill = { this }): List<Shot> {
        val style = style(name)
        return shotsOf(game.skillFrom(style, "", "").change(), style, game.projectile(style.projectile)!!.flight)
    }

    @Test fun `Shelly fires a fan and Pam weaves`() {
        val shelly = shots("SHELLY attack")
        assertEquals(1, shelly.map { it.delayMs }.distinct().size)
        assertEquals("spreads evenly", shelly.map { it.endY }.sorted(), shelly.map { it.endY })
        val pam = shots("PAM attack")
        assertEquals("one by one", pam.size, pam.map { it.delayMs }.distinct().size)
        val turns = pam.map { it.endY }.zipWithNext { a, b -> b - a }.zipWithNext().count { (a, b) -> a * b < 0 }
        assertTrue("goes back and forth: $turns", turns >= 3)
    }

    @Test fun `Leon sweeps from one side to the other`() {
        val ends = shots("LEON attack").map { it.endY }
        assertEquals(ends.sorted(), ends)
        assertEquals(0f, ends.first() + ends.last(), 0.1f)
    }

    @Test fun `more projectiles only matter where the game looks at them`() {
        for (name in listOf("PAM attack", "LEON attack", "8-BIT attack", "RICO attack")) {
            assertFalse(name, style(name).usesProjectileCount)
            assertEquals(name, shots(name).size, shots(name) { copy(projectiles = 9) }.size)
        }
        assertTrue(style("SHELLY attack").usesProjectileCount)
        assertEquals(9, shots("SHELLY attack") { copy(projectiles = 9) }.size)
    }

    @Test fun `Gale's snowballs fly side by side and Barley's bottles scatter`() {
        shots("GALE attack").let { gale ->
            assertTrue(gale.size > 1 && gale.all { it.startY == it.endY })
            assertEquals(gale.size, gale.map { it.endY }.distinct().size)
        }
        val barley = shots("BARLEY super")
        assertTrue(barley.all { it.thrown && it.areaRadius > 0 })
        assertEquals("a cross with a middle", barley.size, barley.map { it.endX to it.endY }.distinct().size)
    }

    @Test fun `every attack can be shown`() {
        for (style in game.styles) if (style.firesProjectiles) {
            val shown = shots(style.label)
            assertTrue(style.label, shown.isNotEmpty())
            for (shot in shown) assertTrue(style.label, listOf(shot.endX, shot.endY, shot.flightMs, shot.startY).all(Float::isFinite) && shot.flightMs < 10_000)
        }
    }
}
