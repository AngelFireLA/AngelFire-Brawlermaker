package com.angelfirela.brawlermaker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Star powers, gadgets, boss attacks and custom projectiles, checked against the tables of the real v29. */
class AbilityTest {
    private val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())
    @Before fun needsTheGame() = assumeTrue("no test APK given", apk.isFile)
    private val game by lazy { GameData.load(ApkGameFiles(apk)) }

    private fun brawler(name: String, edit: Brawler.() -> Brawler) = game.newBrawler().copy(name = name).edit()
    private fun Map<String, ByteArray>.table(name: String) = CsvTable(this[if ('/' in name) name else "csv_logic/$name.csv"] ?: ApkGameFiles(apk).read(if ('/' in name) name else "csv_logic/$name.csv")!!)
    private fun CsvTable.row(name: String) = rows.single { it.name == name }
    private fun build(vararg brawlers: Brawler) = ModBuilder(game) { null }.build(brawlers.toList())

    /** Every name that a row points to must exist, or the game crashes when it's used. */
    private fun checkReferences(changes: Map<String, ByteArray>) {
        fun names(table: String) = changes.table(table).rows.mapTo(HashSet()) { it.name }
        val projectiles = names("projectiles"); val areas = names("area_effects"); val gadgets = names("accessories"); val skills = names("skills")
        fun check(table: String, column: String, known: Set<String>) {
            for (row in changes.table(table).rows) assertTrue("$table ${row.name} $column ${row[column]}", row[column].isEmpty() || row[column] in known)
        }
        check("skills", "Projectile", projectiles); check("skills", "AreaEffectObject", areas)
        check("projectiles", "ChainBullet", projectiles); check("projectiles", "SpawnAreaEffectObject", areas); check("projectiles", "SpawnAreaEffectObject2", areas)
        check("area_effects", "BulletExplosionBullet", projectiles)
        check("accessories", "AreaEffect", areas); check("accessories", "PetAreaEffect", areas)
        check("cards", "Skill", skills + gadgets)
        // The gadget button of a match finds its card by the name of the gadget, so v29 always gives both the same one.
        val gadgetCards = changes.table("cards").rows.filter { it["MetaType"] == "5" }
        for (card in gadgetCards) assertEquals("the card of a gadget needs its name", card["Skill"], card.name)
        assertEquals("every gadget needs a card", gadgets, gadgetCards.mapTo(HashSet()) { it.name })
        for (name in listOf("projectiles", "area_effects", "accessories", "cards", "skills")) {
            val rows = changes.table(name).rows
            assertEquals("$name has two rows with the same name", rows.size, rows.map { it.name }.toSet().size)
            assertTrue("$name has ragged rows", rows.all { it.cells.size == changes.table(name).columns.size })
        }
    }

    @Test fun `knows every star power and gadget of v29`() {
        assertEquals(39, game.starPowers.map { it.hero }.distinct().size)
        assertEquals(39, game.gadgets.map { it.hero }.distinct().size)
        for (option in game.starPowers + game.gadgets) {
            assertTrue(option.id, option.label.isNotBlank() && option.describe(null, "Max").isNotBlank())
            assertFalse(option.id + option.numbers.map { it.label }, option.numbers.any { it.label.startsWith("Value") })
            assertEquals("${option.id} has the same number twice", option.numbers.size, option.numbers.map { it.key }.toSet().size)
            assertEquals("${option.id} has the same label twice", option.numbers.size, option.numbers.map { it.label }.toSet().size)
            for (number in option.numbers) assertTrue("${option.id} ${number.label} ${number.default} ${number.slider} ${number.limits}",
                number.default in number.limits && number.default in number.slider && number.slider.first >= number.limits.first && number.slider.last <= number.limits.last)
            println("${option.id}: ${option.label} | ${option.describe(null, "Zed")} | ${option.numbers.joinToString { "${it.label} ${it.default} ${it.unit.explain(it.default).orEmpty()}" }} | ${option.note.orEmpty()}")
        }
        val icons = IconSheet.names(ApkGameFiles(apk))!!
        for (option in game.starPowers + game.gadgets) if (option.icon !in icons) println("no icon: ${option.id} ${option.icon}")
    }

    @Test fun `every ability can be used by a new brawler with any numbers`() {
        val sets = maxOf(game.starPowers.size, game.gadgets.size)
        val brawlers = (0 until sets).map { i ->
            fun changed(option: AbilityOption) = Ability(option.id, numbers = option.numbers.associate { it.key to it.limits.last })
            brawler("Power $i") { copy(starPowers = listOf(changed(game.starPowers[i % game.starPowers.size])), gadgets = listOf(changed(game.gadgets[i % game.gadgets.size]))) }
        }
        val changes = build(*brawlers.toTypedArray())
        checkReferences(changes)
        val cards = changes.table("cards"); val gadgets = changes.table("accessories"); val areas = changes.table("area_effects")
        for (i in 0 until sets) {
            val option = game.gadgets[i % game.gadgets.size]
            val card = cards.rows.single { it["Target"] == "Power$i" && it["MetaType"] == "5" }
            val gadget = gadgets.row(card["Skill"])
            for (number in option.numbers) for (column in number.columns) {
                val (part, name) = column.split('.')
                val row = when (part) { "gadget" -> gadget; "area" -> areas.row(gadget["AreaEffect"]); "pet" -> areas.row(gadget["PetAreaEffect"]); else -> areas.row(gadget["CustomObject"]) }
                assertEquals("${option.id} $column", "${number.limits.last}", row[name])
            }
        }
        val icons = IconSheet.names(ApkGameFiles(apk))!!
        for (card in cards.rows.filter { Regex("Power\\d+").matches(it["Target"]) && it["MetaType"] in setOf("4", "5") }) assertTrue(card.name + card["IconExportName"], card["IconExportName"] in icons)
    }

    /** Numbers that the game divides by. A 0 stops it with SIGFPE, for the star powers as soon as the match starts. */
    @Test fun `numbers the game divides by are never 0`() {
        val every = game.starPowers.filter { it.card["Type"] in setOf("running_charges_ulti", "running_charges_weapon") } +
            game.gadgets.filter { it.parts.getValue("gadget")["Type"] in setOf("spin_shoot", "repeat_area", "repeat_shot", "turret_barrage") }
        assertEquals(10, every.size)
        val brawlers = every.mapIndexed { i, option ->
            val zero = Ability(option.id, numbers = option.numbers.associate { it.key to 0 })
            brawler("Zero $i") { if (option.isGadget) copy(gadgets = listOf(zero)) else copy(starPowers = listOf(zero)) }
        }
        val changes = build(*brawlers.toTypedArray())
        val cards = changes.table("cards")
        for ((i, option) in every.withIndex()) {
            val card = cards.rows.single { it["Target"] == "Zero$i" && it["MetaType"] == if (option.isGadget) "5" else "4" }
            val divisor = if (option.isGadget) changes.table("accessories").row(card["Skill"]).int("CustomValue1") else card.int("Value")
            assertTrue("${option.id} $divisor", divisor > 0)
        }
        val max = every.first { it.card["Type"] == "running_charges_ulti" }
        assertEquals("a 0 saved by 3.3.0 goes back to the game's own", 7, max.value(Ability(max.id, numbers = mapOf("card.Value" to 0)), max.numbers.single()))

        val surge = game.stylesFor(true).single { it.label == "SURGE super" }
        val dash = brawler("Zed") { copy(superSkill = game.skillFrom(surge, "", ""), starPowers = listOf(Ability("Undertaker_unique_2"))) }
        assertEquals("1", build(dash).table("skills").row("ZedUlti")["CastingRange"])
    }

    @Test fun `gadgets for the next attack always end`() {
        fun ticks(gadget: String, edit: (Skill) -> Skill = { it }, attack: String): Pair<String, String?> {
            val zed = brawler("Zed") { copy(attack = edit(game.skillFrom(game.styles.single { it.label == attack }, "", "")), gadgets = listOf(Ability(gadget))) }
            return build(zed).table("accessories").row("Zed_gadget")["ActiveTicks"] to game.gadgetWarning(game.ability(gadget)!!, zed)
        }
        val untouched = "100000" to null
        for (gadget in listOf("ShotgunGirl_Focus", "TntDude_Stun")) {
            assertEquals(untouched, ticks(gadget, attack = "SHELLY attack"))
            for ((attack, edit) in listOf<Pair<String, (Skill) -> Skill>>(
                "SHELLY attack" to { it.copy(projectiles = 1) }, "COLT attack" to { it }, "PAM attack" to { it.copy(projectiles = 3) }, "MORTIS attack" to { it }, "EL PRIMO attack" to { it },
            )) ticks(gadget, edit, attack).let { (ticks, warning) ->
                assertEquals("$gadget $attack", "100", ticks)
                assertTrue("$gadget $attack $warning", warning!!.endsWith("5 seconds."))
            }
        }
        for (gadget in listOf("Sniper_Seeker", "Percenter_StaticDamage")) {
            assertEquals(untouched, ticks(gadget, attack = "COLT attack"))
            assertEquals("100", ticks(gadget, attack = "MORTIS attack").first)
        }
        assertEquals(4, game.gadgets.count { it.parts.getValue("gadget")["Type"] == "next_attack_change" })
        assertNull(game.gadgetWarning(game.ability("ShotgunGirl_Dash")!!, brawler("Zed") { this }))
    }

    @Test fun `texts talk about the new brawler in every language`() {
        val changes = build(brawler("Zed") {
            copy(starPowers = listOf(Ability("ShotgunGirl_unique_2"), Ability("Shaman_unique")), gadgets = listOf(Ability("ShotgunGirl_Dash", name = "Zoom", description = "Goes \"fast\"")))
        })
        val english = changes.table("localization/texts.csv").rows.associate { it.name to it.cells[1] }
        assertEquals("BAND-AID", english["TID_ZED_SP1"])
        assertTrue(english["TID_ZED_SP1_DESC"], "When Zed falls below" in english["TID_ZED_SP1_DESC"]!! && "<VALUE1>" in english["TID_ZED_SP1_DESC"]!!)
        assertTrue(english["TID_ZED_SP2_DESC"], english["TID_ZED_SP2_DESC"]!!.startsWith("Zed recovers"))
        assertEquals("Zoom", english["TID_ZED_GADGET1"])
        assertEquals("Goes 'fast'", english["TID_ZED_GADGET1_DESC"])
        val french = changes.table("localization/fr.csv").rows.associate { it.name to it.cells[1] }
        assertNotEquals(english["TID_ZED_SP1_DESC"], french["TID_ZED_SP1_DESC"])
        assertTrue(french["TID_ZED_SP1_DESC"], "Zed" in french["TID_ZED_SP1_DESC"]!! && "Shelly" !in french["TID_ZED_SP1_DESC"]!!)
        val cards = changes.table("cards").rows.filter { it["Target"] == "Zed" }
        assertEquals(listOf("4", "4", "5"), cards.map { it["MetaType"] }.filter { it in setOf("4", "5") })
    }

    @Test fun `bosses lend their attacks`() {
        val bosses = game.styles.filter { it.isBoss }
        assertEquals(bosses.map { it.label }.toString(), 14, bosses.size)
        println(bosses.joinToString("\n") { "${it.label}: ${it.summary}, damage ${it.damage}, range ${it.range}, ${it.volleys} volleys" })
        assertEquals(listOf("Mega Monster stomp"), game.styles.filter { it.onlyStuns }.map { it.label })
        val attacks = bosses.filter { !it.isSuper }; val supers = game.stylesFor(true).filter { it.isBoss }
        val changes = build(*bosses.mapIndexed { i, _ ->
            brawler("Boss $i") { copy(attack = game.skillFrom(attacks[i % attacks.size], "", ""), superSkill = game.skillFrom(supers[i % supers.size], "", "")) }
        }.toTypedArray())
        checkReferences(changes)
        for (row in changes.table("characters").rows.filter { it.name.startsWith("Boss") && it["Type"] == "Hero" }) {
            assertTrue("the super must charge", row.int("UltiChargeMul") > 0 && row.int("UltiChargeUltiMul") > 0)
            assertEquals("", changes.table("skills").row(row["WeaponSkill"])["SkillCanChange"])
        }
    }

    @Test fun `the super can stop charging itself and area attacks use the chosen damage`() {
        val jacky = game.styles.single { it.label == "JACKY attack" }
        assertEquals(1200, jacky.damage)
        val changes = build(brawler("Zed") { copy(superCharge = 0, attack = game.skillFrom(jacky, "", "").copy(damage = 700, areaRadius = 2000)) })
        val zed = changes.table("characters").row("Zed")
        assertEquals("0", zed["UltiChargeUltiMul"])
        assertEquals("84", zed["UltiChargeMul"])
        val skill = changes.table("skills").row("ZedWeapon")
        assertEquals("", skill["Damage"])
        val area = changes.table("area_effects").row(skill["AreaEffectObject"])
        assertEquals("700" to "2000", area["Damage"] to area["Radius"])
        val old = build(brawler("Old") { copy(attack = game.skillFrom(jacky, "", "").copy(damage = 0)) }).table("skills").row("OldWeapon")
        assertEquals("brawlers from older versions keep Jacky's damage", "DrillerDamageArea" to "", old["AreaEffectObject"] to old["Damage"])
    }

    @Test fun `every projectile can be customized`() {
        val shelly = game.styles.first { it.firesProjectiles }
        for (batch in game.projectiles.chunked(40)) {
            val changes = build(*batch.mapIndexed { i, look ->
                val shot = game.customShot(look.id)
                assertEquals("coerced", shot, shot.coerced())
                brawler("Shot $i") { copy(attack = game.skillFrom(shelly, "", "").copy(projectile = look.id, shot = shot)) }
            }.toTypedArray())
            checkReferences(changes)
            val rows = changes.table("projectiles")
            for ((i, look) in batch.withIndex()) {
                val row = rows.row("Shot${i}WeaponShot")
                assertEquals("", row["ParentProjectileForSkin"])
                assertTrue(look.id, row.int("Speed") > 0 && row["Scale"].isNotEmpty())
                assertEquals(look.id, game.customShot(look.id).thrown, row["Indirect"] == "true")
                if (row["Indirect"] == "true") assertTrue(look.id, row["SpawnAreaEffectObject"].isNotEmpty() && row.int("Gravity") > 0)
            }
        }
    }

    @Test fun `custom projectiles do what was chosen`() {
        assertEquals(AreaKind.entries.toList(), game.areaKinds)
        val shot = game.customShot("ShotgunGirlProjectile").copy(speed = 1234, radius = 222, slow = 300, slowMs = 1500, stunMs = 500, poison = true, homing = 6, chains = 2, damageFar = 200)
        val base = game.skillFrom(game.styles.first { it.firesProjectiles }, "", "")
        val kinds = AreaKind.entries.map { kind ->
            brawler("Area ${kind.name}") { copy(attack = base.copy(shot = shot.copy(thrown = true, impact = game.newArea(kind), leaves = game.newArea(AreaKind.SLOW)))) }
        }
        val changes = build(
            brawler("Zed") { copy(attack = base.copy(shot = shot), superSkill = base.copy(shot = shot.copy(returns = true, chains = 0, impact = game.newArea(AreaKind.STUN)))) }, *kinds.toTypedArray(),
        )
        checkReferences(changes)
        val rows = changes.table("projectiles")
        val first = rows.row("ZedWeaponShot")
        assertEquals(listOf("1234", "222", "300", "1500", "500", "100", "4", "6", "100", "200"), listOf(
            "Speed", "Radius", "FreezeStrength", "FreezeDurationMS", "StunLengthMS", "PoisonDamagePercent", "TravelType", "SteerStrength", "DamagePercentStart", "DamagePercentEnd",
        ).map { first[it] })
        assertEquals("ZedWeaponShot3", rows.row(first["ChainBullet"])["ChainBullet"])
        assertEquals("" to "", rows.row("ZedWeaponShot3").let { it["ChainBullet"] to it["ChainsToEnemies"] })
        val back = rows.row(rows.row("ZedUltiShot")["ChainBullet"])
        assertEquals(listOf("true", "true", "", ""), listOf(back["IsBoomerang"], back["PassesEnvironment"], back["ChainBullet"], back["SpawnAreaEffectObject"]))
        val areas = changes.table("area_effects")
        for (kind in AreaKind.entries) {
            val id = "Area" + kind.name.split('_').joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
            val area = areas.row(id + "WeaponImpact")
            assertEquals(kind.type, area["Type"])
            assertTrue(kind.name, area.int("Radius") > 0 && area.int("TimeMs") > 0 && area.int("Scale") > 0 && area["FileName"].isNotEmpty())
        }
        assertEquals("-150", areas.row("AreaPULLWeaponImpact")["PushbackStrength"])
    }

    @Test fun `too many custom projectiles are refused instead of breaking the game`() {
        val shot = game.customShot("ShotgunGirlProjectile").copy(chains = 5)
        val base = game.skillFrom(game.styles.first { it.firesProjectiles }, "", "").copy(shot = shot)
        build(*Array(20) { i -> brawler("Many $i") { copy(attack = base, superSkill = base) } })
        val error = runCatching { build(*Array(21) { i -> brawler("Many $i") { copy(attack = base, superSkill = base) } }) }.exceptionOrNull()
        assertTrue("$error", error is BrawlerMakerException && "too many" in error.message!!)
        assertNull(game.problems(brawler("Fine") { copy(attack = base) }).firstOrNull())
        assertEquals(1, game.problems(brawler("Bad") { copy(attack = base.copy(shot = shot.copy(thrown = true, impact = null))) }).size)
    }
}
