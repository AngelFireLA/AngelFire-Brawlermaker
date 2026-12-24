package com.angelfirela.brawlermaker.core

import com.android.apksig.ApkVerifier
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

/** Runs against v14's own files: `gradlew :core:test -PtestV14=path/to/V14.zip` (a ZIP of csv_logic and localization). */
class OldGameTest {
    @get:Rule val temp = TemporaryFolder()
    private val zip = File(System.getenv("BRAWLERMAKER_TEST_V14").orEmpty())
    private val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())

    @Before fun needsTheFiles() = assumeTrue("no v14 files given", zip.isFile)

    private val files by lazy { ApkGameFiles(zip) }
    private val game by lazy { GameData.load(files) }

    private fun brawler(name: String, edit: Brawler.() -> Brawler = { this }) = game.newBrawler().copy(name = name).edit()

    @Test fun `the catalogue matches v14`() {
        assertTrue(game.oldLayout)
        assertFalse(files.isApk)
        assertEquals(22, game.heroes.size)
        assertEquals("SHELLY", game.defaultHero.name)
        assertEquals(44, game.styles.count { !it.isBoss })
        assertEquals(emptyList<AbilityOption>(), game.gadgets)
        println("areas in v14: ${game.areaKinds}, bosses: ${game.styles.filter { it.isBoss }.map { it.label }}")
        assertEquals(22, game.starPowers.size)
        assertEquals("Shell Shock", game.starPowers.first().label)
        assertEquals("shelly_geo.scw", game.skin("BanditGirlDefault")!!.conf["Model"])
        assertTrue(game.styles.all { it.projectile.isEmpty() || game.projectile(it.projectile) != null })
    }

    @Test fun `every style, skin, projectile and star power builds rows like the game's own`() {
        val brawlers = game.styles.mapIndexed { i, style ->
            brawler("Test $i") {
                copy(
                    attack = game.skillFrom(style, "A", "B").copy(projectile = game.projectiles[i].id),
                    superSkill = game.skillFrom(game.styles[(i * 7) % game.styles.size], "C", "D"),
                    starPower = game.starPowers[i % game.starPowers.size].id,
                )
            }
        } + game.skins.map { brawler("Skin") { copy(model = it.id, texture = it.id) } }
        val changes = ModBuilder(game) { null }.build(brawlers)
        assertFalse("csv_logic/skin_confs.csv" in changes)
        assertEquals(setOf("characters", "skills", "cards", "skins"), changes.keys.filter { it.startsWith("csv_logic/") }.map { it.substringAfter('/').removeSuffix(".csv") }.toSet())
        for ((path, bytes) in changes) {
            val before = files.read(path)!!
            assertArrayEquals("$path must only grow", before, bytes.copyOf(before.size))
            val table = CsvTable(bytes)
            assertTrue("$path has ragged rows", table.rows.all { it.cells.size == table.columns.size })
            assertEquals("$path has clashing names", table.rows.size, table.rows.map { it.name }.toSet().size)
            // v14 quotes all text and no numbers, and so must the new rows.
            val types = parseCsv(bytes.decodeToString())[1]
            val added = bytes.decodeToString(before.size, bytes.size).trimEnd().split("\r\n", "\n")
            for (row in added) if ("\"\"" !in row) {
                val raw = Regex("\"[^\"]*\"|[^,]+|(?<=,)(?=,|$)|^(?=,)").findAll(row).map { it.value }.toList()
                assertEquals(path, types.size, raw.size)
                raw.zip(types).forEach { (cell, type) ->
                    if (cell.isNotEmpty()) assertEquals("$path: $cell as $type", !type.equals("int", true), cell.startsWith('"'))
                }
            }
        }
        fun table(name: String) = CsvTable(changes.getValue("csv_logic/$name.csv")).rows
        val skins = table("skins").associateBy { it.name }
        val skills = table("skills").associateBy { it.name }
        val cards = table("cards").groupBy { it["Target"] }
        table("characters").takeLast(brawlers.size).zip(brawlers).forEach { (row, brawler) ->
            val skin = skins.getValue(row["DefaultSkin"])
            assertEquals(row.name, skin["Character"])
            assertEquals(game.skin(brawler.model)!!.row["Model"], skin["Model"])
            assertEquals(game.skin(brawler.model)!!.row["IdleAnim"], skin["IdleAnim"])
            assertEquals(listOf("", "", "", "", ""), listOf("CostGems", "ObtainType", "TID", "MainAttackProjectile", "UltiProjectile").map { skin[it] })
            val own = cards.getValue(row.name)
            assertEquals(listOf("0", "1", "2", "3", "4"), own.map { it["MetaType"] })
            assertEquals(game.powerOf(brawler)!!.card["Type"], own.last()["Type"])
            assertTrue(own.map { it["Skill"] }.filter(String::isNotEmpty).all(skills::containsKey))
        }
    }

    @Test fun `the star power follows the attack until one is chosen`() {
        val brock = game.style("RocketGirlWeapon")!!
        val auto = brawler("A") { copy(attack = game.skillFrom(brock, "", "")) }
        assertEquals("Incendiary", game.powerOf(auto)!!.label)
        assertEquals("Shell Shock", game.powerOf(auto.copy(starPower = "ShotgunGirl_unique"))!!.label)
        assertEquals(1, game.problems(auto.copy(starPower = "Nope")).size)
    }

    @Test fun `loose files are only accepted as another version`() {
        val target = File(temp.root, "game")
        val error = assertThrows(BrawlerMakerException::class.java) { zip.inputStream().use { BaseGame.import(it, zip.length(), target) {} } }
        assertTrue(error.message, "Advanced" in error.message!!)
        assertFalse(target.exists())
        zip.inputStream().use { BaseGame.import(it, zip.length(), target, anyVersion = true) {} }
        assertTrue(target.isFile)
    }

    /** There's no v14 APK to test with, so this puts v14's tables in the v29 one. It wouldn't run, but building it is the same. */
    @Test fun `builds a signed apk from v14 tables`() {
        assumeTrue("no test APK given", apk.isFile)
        val base = File(temp.root, "v14.apk")
        val tables = ZipFile(zip).use { z -> z.entries().toList().filterNot { it.isDirectory }.associate { "assets/${it.name}" to z.getInputStream(it).use { s -> s.readBytes() } } }
        ZipPatcher.patch(apk, base, tables, { it == "assets/csv_logic/skin_confs.csv" }) {}
        assertTrue(ApkGameFiles(base).isApk && ApkGameFiles(base).is32BitOnly)

        val output = File(temp.root, "out.apk")
        Exporter.exportApk(base, listOf(brawler("Time Master") { copy(customTexture = "x.png") }), { byteArrayOf(1) }, output)
        assertTrue(ApkVerifier.Builder(output).setMinCheckedPlatformVersion(28).build().verify().isVerified)
        val made = GameData.load(ApkGameFiles(output))
        assertEquals("Time Master", made.heroes.last().name)
        assertEquals("bm_timemaster.png", made.skin("TimeMasterDefault")!!.row["BlueTexture"])
        assertEquals(23, made.starPowers.size)
    }

    @Test fun `v29 brawlers can go without a star power`() {
        assumeTrue("no test APK given", apk.isFile)
        val current = GameData.load(ApkGameFiles(apk))
        assertFalse(current.oldLayout)
        assertNull(current.powerOf(current.newBrawler()))
        // A brawler from one version either works in the other or says what's missing.
        val surge = current.styles.first { style -> game.style(style.id) == null }
        val moved = current.newBrawler().copy(name = "X", attack = current.skillFrom(surge, "", ""))
        assertEquals(listOf("The chosen attack style isn't in this base game."), game.problems(moved))
        assertEquals(emptyList<String>(), game.problems(current.newBrawler().copy(name = "X")))
    }

    private fun GameData.powerOf(brawler: Brawler) = starPowersOf(brawler).firstOrNull()?.let { ability(it.source) }
}
