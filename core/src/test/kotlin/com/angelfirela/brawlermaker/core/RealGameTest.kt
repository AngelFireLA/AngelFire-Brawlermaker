package com.angelfirela.brawlermaker.core

import com.android.apksig.ApkVerifier
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

/** Runs against the real base game: `gradlew :core:test -PtestApk=path/to/v29.apk`. */
class RealGameTest {
    @get:Rule val temp = TemporaryFolder()
    private val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())

    @Before fun needsTheGame() = assumeTrue("no test APK given", apk.isFile)

    private val game by lazy { GameData.load(ApkGameFiles(apk)) }

    private fun brawler(name: String, edit: Brawler.() -> Brawler = { this }) = game.newBrawler().copy(name = name).edit()

    @Test fun `the catalogue matches v29`() {
        assertEquals(39, game.heroes.size)
        assertEquals("SHELLY", game.defaultHero.name)
        assertEquals("hero_icon_barrelbot", game.heroes.single { it.name == "DARRYL" }.icon)
        assertEquals("HookUltiProjectile", game.styles.single { it.label == "GENE super" }.projectile)
        assertTrue(game.styles.size > 70)
        assertTrue(game.styles.all { it.projectile.isEmpty() || game.projectile(it.projectile) != null })
        assertEquals("ROCKSTAR COLT", game.skin("GunSlingerRockstar")!!.label)
        println(game.styles.joinToString { "${it.label}: ${it.summary}" })
    }

    @Test fun `every style, skin and projectile builds consistent tables`() {
        val brawlers = game.styles.mapIndexed { i, style ->
            val skin = game.skins[i * 3 % game.skins.size]
            brawler("Test $i") {
                copy(
                    attack = game.skillFrom(style, "A", "B").copy(projectile = game.projectiles[i * 3 % game.projectiles.size].id),
                    superSkill = game.skillFrom(game.styles[(i * 7) % game.styles.size], "C", "D"),
                    model = skin.id, texture = skin.id,
                )
            }
        } + game.skins.map { brawler("Skin") { copy(model = it.id, texture = it.id) } }
        val changes = ModBuilder(game) { null }.build(brawlers)
        fun table(name: String) = CsvTable(changes.getValue("csv_logic/$name.csv"))
        val original = ApkGameFiles(apk)
        for ((path, bytes) in changes) {
            // Rebuilt scenery is new; everything else must already exist.
            val before = original.read(path) ?: continue.also { assertTrue(path, path.startsWith("sc3d/bm_prop_")) }
            assertArrayEquals("$path must only grow", before, bytes.copyOf(before.size))
            val table = CsvTable(bytes)
            assertTrue("$path has ragged rows", table.rows.all { it.cells.size == table.columns.size })
            val names = table.rows.map { it.name }
            val old = CsvTable(before).rows.size
            assertEquals("$path has clashing names", names.size - old, names.drop(old).toSet().minus(names.take(old).toSet()).size)
        }
        val skills = table("skills").rows.associateBy { it.name }
        val skins = table("skins").rows.associateBy { it.name }
        val confs = table("skin_confs").rows.associateBy { it.name }
        val cards = table("cards").rows
        val texts = CsvTable(changes.getValue("localization/jp.csv")).rows.mapTo(HashSet()) { it.name }
        val projectiles = game.projectiles.mapTo(HashSet()) { it.id }
        val added = table("characters").rows.takeLast(brawlers.size)
        for (row in added) {
            assertEquals(row.name, confs.getValue(skins.getValue(row["DefaultSkin"])["Conf"])["Character"])
            for (column in listOf("WeaponSkill", "UltimateSkill")) {
                val projectile = skills.getValue(row[column])["Projectile"]
                assertTrue(projectile, projectile.isEmpty() || projectile in projectiles)
            }
            val own = cards.filter { it["Target"] == row.name }
            assertEquals(listOf("unlock", "hp", "skill", "skill"), own.map { it["Type"] })
            assertTrue(own.map { it["Skill"] }.filter(String::isNotEmpty).all(skills::containsKey))
            assertTrue(listOf("", "_DESC", "_SHORT_DESC", "_WEAPON", "_WEAPON_DESC", "_ULTI", "_ULTI_DESC").all { row["TID"] + it in texts })
        }
        val sort = cards.filter { it["Type"] == "unlock" }.map { it["SortOrder"] }.filter(String::isNotEmpty)
        val (oldSort, newSort) = sort.dropLast(brawlers.size) to sort.takeLast(brawlers.size)
        assertEquals("sort orders must be new and unique", brawlers.size, (newSort.toSet() - oldSort.toSet()).size)
    }

    @Test fun `default skins are called like their brawler`() {
        for (hero in game.heroes) assertEquals(hero.name, game.skin(hero.defaultSkin)?.label)
        assertEquals(1, game.skins.count { it.label.equals("Red Nose Nita", ignoreCase = true) })
    }

    @Test fun `awkward names stay safe`() {
        val names = listOf("Crow", "Crow", "Zoé & \"Max\", Jr.", "日本", "💥")
        val rows = CsvTable(ModBuilder(game) { null }.build(names.map { brawler(it) }).getValue("csv_logic/characters.csv")).rows
        assertEquals(listOf("Crow2", "Crow3", "ZoeMaxJr", "CustomBrawler", "CustomBrawler2"), rows.takeLast(5).map { it.name })
    }

    @Test fun `exports a signed apk that only differs where expected`() {
        val output = File(temp.root, "out.apk")
        val start = System.nanoTime()
        val stages = LinkedHashMap<ExportStage, Long>()
        val textured = brawler("Time Master") { copy(customTexture = "x.png", description = "Ticks, tocks\nand \"rocks\" é 日本") }
        Exporter.exportApk(apk, listOf(textured, brawler("Second")), { byteArrayOf(1, 2, 3) }, output) { stage, _ ->
            stages.putIfAbsent(stage, (System.nanoTime() - start) / 1_000_000)
        }
        System.getenv("BRAWLERMAKER_KEEP_EXPORT")?.let { output.copyTo(File(it), overwrite = true) }
        println("export ${(System.nanoTime() - start) / 1_000_000} ms, stages started at $stages, ${output.length()} bytes")
        assertEquals(listOf(output), temp.root.listFiles()!!.toList())

        val result = ApkVerifier.Builder(output).setMinCheckedPlatformVersion(19).build().verify()
        assertTrue(result.errors.toString(), result.isVerified)
        assertTrue(result.isVerifiedUsingV1Scheme && result.isVerifiedUsingV2Scheme && result.isVerifiedUsingV3Scheme)

        ZipFile(apk).use { before ->
            ZipFile(output).use { after ->
                val old = before.entries().toList().filterNot { it.name.startsWith("META-INF/") }.associateBy { it.name }
                val new = after.entries().toList().filterNot { it.name.startsWith("META-INF/") }.associateBy { it.name }
                assertEquals(setOf("assets/sc3d/bm_timemaster.png", "classes3.dex"), new.keys - old.keys)
                assertTrue((old.keys - new.keys).isEmpty())
                val changed = old.keys.filter { old.getValue(it).crc != new.getValue(it).crc }
                assertTrue(changed.toString(), changed.all { it.startsWith("assets/csv_logic/") || it.startsWith("assets/localization/") || it == "AndroidManifest.xml" })
                assertEquals(28, changed.size)
                assertTrue(old.keys.all { old.getValue(it).method == new.getValue(it).method })
            }
        }
        val exported = GameData.load(ApkGameFiles(output))
        assertEquals(41, exported.heroes.size)
        assertEquals("Time Master", exported.heroes[39].name)
        val texts = CsvTable(ApkGameFiles(output).read("localization/jp.csv")!!).rows.associateBy { it.name }
        assertEquals("Ticks, tocks\\nand 'rocks' é 日本", texts.getValue("TID_TIMEMASTER_DESC").cells[1])
    }

    @Test fun `the crash log is added once and leaves the rest of the manifest alone`() {
        val before = ZipFile(apk).use { zip -> zip.getInputStream(zip.getEntry("AndroidManifest.xml")).use { it.readBytes() } }
        val added = Exporter.crashLog(apk)
        assertEquals(setOf("AndroidManifest.xml", "classes3.dex"), added.keys)
        val after = added.getValue("AndroidManifest.xml")
        val manifest = BinaryManifest(after)
        assertEquals("com.fridacat.v29", manifest.packageName)
        assertTrue("com.angelfirela.brawlermaker.game.CrashLog" in manifest)
        assertTrue(before.size < after.size)
        assertArrayEquals(after, BinaryManifest(after).toBytes())

        val again = File(temp.root, "again.apk")
        java.util.zip.ZipOutputStream(again.outputStream()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("AndroidManifest.xml")); zip.write(after); zip.closeEntry()
        }
        assertEquals(emptyMap<String, ByteArray>(), Exporter.crashLog(again))
    }

    @Test fun `a failed export leaves nothing behind`() {
        val output = File(temp.root, "out.apk")
        val broken = brawler("Broken") { copy(customTexture = "gone.png") }
        val error = runCatching { Exporter.exportApk(apk, listOf(broken), { null }, output) }.exceptionOrNull()
        assertTrue(error is BrawlerMakerException)
        assertFalse(output.exists())
    }
}
