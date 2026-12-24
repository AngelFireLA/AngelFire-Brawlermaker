package com.angelfirela.brawlermaker.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteOrder

class PortraitTest {
    @get:Rule val folder = TemporaryFolder()
    private val red = 0xFFFF0000.toInt()

    /** A red circle on a clear background, whose clear pixels are secretly green. */
    private fun circle(size: Int) = Picture(size, size, IntArray(size * size) { i ->
        val x = i % size - size / 2; val y = i / size - size / 2
        if (x * x + y * y < size * size / 5) red else 0x0000FF00
    })

    @Test fun `pictures survive being kept`() {
        val picture = Picture(3, 2, intArrayOf(red, 0x80FF8040.toInt(), 0, -1, 0x01020304, 0xFF123456.toInt()))
        assertArrayEquals(picture.pixels, Picture.fromPng(picture.toPng())!!.pixels)
        assertNull(Picture.fromPng(byteArrayOf(1, 2, 3)))
        assertNull("cut off", Picture.fromPng(circle(64).toPng().copyOf(90)))
    }

    @Test fun `shrinking a cut-out keeps its edges clean`() {
        val small = circle(1500).within(300)
        assertEquals(300, small.width)
        assertTrue("green leaked in", small.pixels.none { it ushr 24 > 8 && it and 0xFF00 != 0 })
        assertEquals(red, small[150, 150])
    }

    @Test fun `cut-outs stay whole and full pictures cover everything`() {
        val cutOut = IconSheet.fit(Picture(100, 50, IntArray(5000) { if (it < 100) 0 else red }), 200, 300)
        assertEquals("empty above", 0, cutOut[100, 150])
        assertEquals("stands on the bottom", red, cutOut[100, 299])
        val full = IconSheet.fit(Picture.plain(red, 50), 200, 300)
        assertTrue(full.pixels.all { it == red })
    }

    @Test fun `sharing a brawler keeps its portrait`() {
        val from = Library(folder.newFolder()); val to = Library(folder.newFolder())
        val skill = Skill("a", "", "", damage = 1, range = 1, spread = 0, projectiles = 1)
        val brawler = Brawler(
            name = "A", description = "", title = "", rarity = Rarity.RARE, health = 1, speed = 1, size = 100, model = "a", texture = "a", portrait = "a",
            attack = skill, superSkill = skill, customPortrait = from.savePortrait(circle(50)), stillMoves = setOf(Move.WALK),
        )
        val received = to.importShared(from.toShareFile(brawler))
        assertEquals(setOf(Move.WALK), received.stillMoves)
        assertArrayEquals(from.readTexture(brawler.customPortrait!!), to.readTexture(received.customPortrait!!))
        assertEquals(received, to.load().single())
    }

    @Test fun `the game gets the new icons and keeps its own`() {
        val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())
        assumeTrue("no test APK given", apk.isFile)
        val files = ApkGameFiles(apk)
        val game = GameData.load(files)
        assertTrue(game.takesCustomPortraits)
        val pictures = mapOf("circle" to circle(400).toPng(), "full" to Picture(300, 200, IntArray(60000) { if (it % 300 < 150) red else -1 }).toPng())
        val brawlers = List(6) { game.newBrawler().copy(name = "P$it", customPortrait = if (it % 2 == 0) "circle" else "full") } + game.newBrawler().copy(name = "Plain")
        val start = System.nanoTime()
        val changes = ModBuilder(game, pictures::get).build(brawlers)
        println("portraits took ${(System.nanoTime() - start) / 1_000_000} ms, ui_tex.sc is ${changes.getValue("sc/ui_tex.sc").size} bytes")
        val icons = CsvTable(changes.getValue("csv_logic/characters.csv")).rows.takeLast(7).map { it["IconExportName"] }
        assertEquals(List(6) { "hero_icon_bm_p$it" } + game.defaultHero.icon, icons)

        val old = ScFile.unpack(files.read("sc/ui.sc")!!); val new = ScFile.unpack(changes.getValue("sc/ui.sc"))
        assertEquals(listOf(12, 12, 2, 0, 0, 0), List(6) { new.getShort(it * 2) - old.getShort(it * 2) })
        // Two textures, because only five portraits fit on one.
        val (before, size) = ScFile.open(files.read("sc/ui_tex.sc")!!)
        val (after, newSize) = ScFile.open(changes.getValue("sc/ui_tex.sc"))
        var left = size - 5
        val a = ByteArray(1 shl 16); val b = ByteArray(1 shl 16)
        while (left > 0) {
            val count = minOf(left, a.size)
            assertEquals(count, before.readNBytes(a, 0, count)); assertEquals(count, after.readNBytes(b, 0, count))
            assertTrue("the game's own textures changed", a.contentEquals(b))
            left -= count
        }
        val rest = java.nio.ByteBuffer.wrap(after.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(newSize - size + 5, rest.remaining())
        assertEquals(28, rest.get().toInt())
        // For looking at with another program.
        System.getenv("BRAWLERMAKER_KEEP_PORTRAITS")?.let { out ->
            for (name in listOf("ui.sc", "ui_tex.sc")) File(out, name).writeBytes(changes.getValue("sc/$name"))
        }
        assertFalse("sc/ui.sc" in ModBuilder(game) { null }.build(listOf(game.newBrawler().copy(name = "Plain"))))
    }
}
