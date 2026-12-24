package com.angelfirela.brawlermaker.core

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

/** A star power or gadget. [source] is the game card it works like. */
@Serializable
data class Ability(
    val source: String,
    /** Blank to keep the game's own text, with the brawler's name in it. */
    val name: String = "",
    val description: String = "",
    /** The numbers that were changed, by [AbilityNumber.key]. */
    val numbers: Map<String, Int> = emptyMap(),
)

/** What a number in the game's tables stands for. */
enum class NumberUnit {
    PLAIN, PERCENT,
    /** 20 a second. */
    TICKS,
    MILLIS,
    /** Movement speed, 300 is one tile per second. */
    SPEED,
    /** 300 to a tile. */
    DISTANCE,
    /** Like the range of attacks, 3 to a tile. */
    RANGE,
    /** Knockback. The game moves things six units for each. */
    PUSH,
    /** 100 is one full ammo. */
    AMMO,
    DEGREES;

    /** What [value] means to a player, or null when the number says it all. */
    fun explain(value: Int): String? = when (this) {
        PLAIN -> null
        PERCENT -> "$value%"
        TICKS -> "${short(value / 20f)} s"
        MILLIS -> "${short(value / 1000f)} s"
        SPEED -> "${short(value / 300f)} tiles/s"
        DISTANCE -> tiles(value / 300f)
        RANGE -> tiles(value / 3f)
        PUSH -> tiles(value * 6 / 300f)
        AMMO -> "${short(value / 100f)} ammo"
        DEGREES -> "$value°"
    }

    /** The number as the game writes it in a description, where percentages of speed and range are relative to Shelly's. */
    internal fun inText(value: Int, percent: Boolean): String = when (this) {
        TICKS -> short(value / 20f)
        MILLIS -> if (percent) "${value / 20}" else short(value / 1000f)
        SPEED -> if (percent) "${(value / 7.2f).roundToInt()}" else "$value"
        RANGE -> if (percent) "${(value * 100 / 27f).roundToInt()}" else short(value / 3f)
        AMMO -> short(value / 100f)
        else -> "${abs(value)}"
    }

    private fun tiles(value: Float) = short(value).let { if (it == "1") "1 tile" else "$it tiles" }
    private fun short(value: Float) = ((value * 100).roundToInt() / 100f).toString().removeSuffix(".0")
}

/** A number of a star power or gadget that can be changed. */
class AbilityNumber(
    val label: String,
    val help: String,
    val unit: NumberUnit,
    val default: Int,
    /** Table and column, like `gadget.CustomValue1`. All of them get the same value. */
    internal val columns: List<String>,
    val limits: IntRange,
    val slider: IntRange,
    val step: Int,
) {
    val key: String get() = columns.first()

    /** Something the gadget doesn't have by itself, but can get. */
    val isExtra: Boolean get() = default == 0 && columns.first().substringAfter('.') in EXTRAS

    private companion object {
        val EXTRAS = setOf("ShieldPercent", "ShieldTicks", "SpeedBoost", "SpeedBoostTicks")
    }
}

class AbilityOption(
    val id: String,
    val label: String,
    val hero: Hero,
    val isGadget: Boolean,
    private val description: String,
    val numbers: List<AbilityNumber>,
    /** What the brawler needs for this to do anything, or null. */
    val note: String?,
    /** Which number goes into each `<VALUE>` of the description. */
    private val shown: List<String?>,
    internal val card: CsvRow,
    internal val icon: String,
    /** Rows that belong to it, by the table part of [AbilityNumber.columns]: `gadget`, `area`, `pet` and `object`. */
    internal val parts: Map<String, CsvRow>,
) {
    /** A number that isn't allowed, like a 0 saved by 3.3.0 that crashes the game, becomes the game's own again. */
    fun value(ability: Ability?, number: AbilityNumber) = ability?.numbers?.get(number.key)?.takeIf { it in number.limits } ?: number.default

    /** The game's description with the numbers of [ability], said about [name]. */
    fun describe(ability: Ability?, name: String): String {
        var text = PLAIN_TEXT.replace(description, "")
        shown.forEachIndexed { i, key ->
            val number = numbers.firstOrNull { key != null && key in it.columns }
            text = Regex("<VALUE${i + 1}>(%?)").replace(text) { found ->
                val percent = found.groupValues[1]
                if (number == null) "some" else number.unit.inText(value(ability, number), percent.isNotEmpty()) + percent
            }
        }
        return retell(text.replace(Regex("<VALUE\\d>%?"), "some"), hero.name, name)
    }

    internal companion object {
        private val PLAIN_TEXT = Regex("</?c[0-9a-fA-F]*>")

        /** [text] about the brawler called [new] instead of [old]. */
        fun retell(text: String, old: String, new: String): String {
            if (old.isBlank() || new.isBlank()) return text
            // Spikes and "max range" aren't Spike and Max, but other languages put a letter or two behind names.
            val name = Regex.escape(old.take(1).uppercase()) + "(?i:${Regex.escape(old.drop(1))})"
            return Regex("(?<!\\p{L})$name(?!s(?!\\p{L}))(?!\\p{L}{3})").replace(text) { new }
        }
    }
}

/** Knows what the numbers of the game's star powers and gadgets do, which the tables themselves don't say. */
internal object Abilities {
    private class Spec(val label: String, val help: String, val unit: NumberUnit = NumberUnit.PLAIN)
    private class Power(val note: String?, val values: List<Spec?>)

    private fun power(vararg values: Spec?, note: String? = null) = Power(note, values.toList())
    private fun health(help: String) = Spec("Healing", help)
    private fun damage(help: String) = Spec("Damage", help)
    private fun below(what: String = "When it starts") = Spec(what, "How low their health has to be, in percent of full health.", NumberUnit.PERCENT)
    private fun shield(help: String = "How much of the damage is blocked. 100 blocks everything.") = Spec("Shield", help, NumberUnit.PERCENT)
    private fun lasts(help: String = "How long it lasts. 20 is one second.") = Spec("Lasts", help, NumberUnit.TICKS)
    private fun faster(help: String = "Added to the brawler's speed. Most brawlers have 720.") = Spec("Extra speed", help, NumberUnit.SPEED)
    private fun slow() = Spec("Slow", "Taken off the enemy's speed. Most brawlers have 720, and the game uses 350.", NumberUnit.SPEED)

    private const val PET = "Only does something if the attack or super puts a turret or pet on the map."
    private const val INVISIBLE = "Made for a super that turns invisible, like Leon's."
    private const val DASH = "Only does something with a dash or jump, like Darryl's or Mortis's."
    private const val SUPER_AREA = "Only does something with a super that leaves an area behind."
    private const val POISON = "Only does something if the attacks poison enemies."
    private fun only(whose: String) = "Made for $whose. It may do nothing with another one."

    /** By the `Type` of the card. */
    private val POWERS: Map<String, Power> = mapOf(
        "freeze" to power(lasts("How long the super slows enemies. 20 is one second."), slow()),
        "speed" to power(faster()),
        "berserker" to power(below()),
        "main_attack_burn" to power(damage("Damage each second to enemies in the fire."), note = "Only does something with an attack that explodes or lands somewhere."),
        "bounced_bullets_stronger" to power(damage("Added after the first bounce."), note = "Only does something with projectiles that bounce."),
        "cactus_heal" to power(health("Health each second while standing in the super's area."), note = SUPER_AREA),
        "heal_self_main_attack" to power(health("Health for each attack.")),
        "repair_turret" to power(health("Health the turret gets back for each hit."), note = PET),
        "pet_lifesteal" to power(health("Health the brawler gets when the pet hits."), Spec("Pet healing", "Health the pet gets when the brawler hits."), note = PET),
        "pushback_self" to power(note = "Only does something with an attack that explodes."),
        "fire_dot_ulti" to power(damage("Total burn damage over 4 seconds.")),
        "steal_souls" to power(health("Health for each defeated brawler.")),
        "cripple" to power(Spec("Weaker", "How much less damage poisoned enemies deal.", NumberUnit.PERCENT), note = POISON),
        "heal_main_attack" to power(health("Health for teammates the attack hits.")),
        "spot" to power(Spec("Extra sight", "How much further into bushes they see.", NumberUnit.RANGE)),
        "ambush" to power(damage("Added at full range when attacking from a bush.")),
        "heal_others_main_attack" to power(health("Health for them and nearby teammates, for each hit.")),
        "black_hole_monster" to power(note = only("Tara's super")),
        "black_hole_healer" to power(note = only("Tara's super")),
        "barrel_defense" to power(lasts(), shield(), note = DASH),
        "self_destruct" to power(damage("Damage of each bomb."), note = only("Penny's super")),
        "steal_souls2" to power(Spec("Extra damage", "How much stronger they get.", NumberUnit.PERCENT), Spec("Seconds", "How long it lasts, in seconds.")),
        "aoe_regenerate" to power(health("Health each second for nearby teammates.")),
        "repair_self" to power(Spec("Sooner", "How much earlier healing starts after a fight. 20 is one second.", NumberUnit.TICKS)),
        "speed_invisible" to power(faster("Added while invisible. Most brawlers have a speed of 720."), note = INVISIBLE),
        "heal_invisible" to power(health("Health each second while invisible."), note = INVISIBLE),
        "heal_forest" to power(health("Health each second inside a bush.")),
        "projectile_speed" to power(Spec("Extra speed", "Added to the projectile's speed. Carl's pickaxe has 2700.", NumberUnit.SPEED), note = only("Carl's attack")),
        "speed_full_ammo" to power(faster("Added while the bar is full."), note = only("Bibi's attack")),
        "shield_homerun" to power(shield("How much damage is blocked while the bar is full."), note = only("Bibi's attack")),
        "medikit" to power(below(), health("Health they get at once."), Spec("Recharge", "Time until it can happen again. 1000 is one second.", NumberUnit.MILLIS)),
        "pet_attack_speed" to power(Spec("Faster attacks", "How much shorter the pet waits between attacks.", NumberUnit.PERCENT), note = PET),
        "low_health_shield" to power(below(), shield()),
        "attack_range" to power(Spec("Extra range", "Added to the attack's range. 3 is one tile.", NumberUnit.RANGE)),
        "aoe_dot" to power(damage("Damage each second in the super's area. Below 0 it heals teammates instead."), note = "Made for areas like Sandy's super or Pam's turret."),
        "speed_after_ulti" to power(faster("Added after using the super. Most brawlers have a speed of 720."), lasts()),
        "ulti_burn" to power(damage("Damage each second in the fire."), note = only("Penny's super")),
        "prey_on_the_weak" to power(below("Enemy health"), damage("Added against weakened enemies.")),
        "damage_super" to power(damage("Damage of the super against enemies."), note = only("Poco's super")),
        "ulti_defense" to power(lasts(), shield(), note = only("Carl's super")),
        "damage_buff_super" to power(damage("Added to attacks while the super is active."), note = only("Rosa's super")),
        "stun_trap" to power(lasts("How long the mines stun. 20 is one second."), note = only("Bo's super")),
        "turret_electricity" to power(note = only("Jessie's super")),
        "extra_bullet" to power(Spec("Extra ammo", "More shots before reloading.")),
        "curve_ball" to power(note = only("Spike's attack")),
        "reload_on_hit" to power(Spec("Ammo back", "Reloaded for each hit. 100 is one full ammo.", NumberUnit.AMMO)),
        "gain_health" to power(Spec("Extra health", "Added to the brawler's health.")),
        "longer_dash" to power(
            Spec("Extra range", "Added to the dash when the bar is full. 3 is one tile.", NumberUnit.RANGE), null,
            Spec("Charge time", "How long the bar takes. 1000 is one second.", NumberUnit.MILLIS), note = only("Mortis's attack"),
        ),
        "gain_damage_super" to power(damage("Added to the super.")),
        "speed_low_health" to power(faster(), below()),
        "super_reload" to power(lasts("How long they reload twice as fast. 20 is one second.")),
        "damage_main_attack" to power(damage("Added to the attack.")),
        "damage_ulti" to power(damage("Added to attacks while the super is ready.")),
        "recharge" to power(Spec("Faster reload", "Taken off the time to reload one ammo. 1000 is one second.", NumberUnit.MILLIS)),
        "super_range" to power(Spec("Extra range", "Added to the super's range. 3 is one tile.", NumberUnit.RANGE), Spec("Less spread", "Taken off the super's spread.")),
        "immune_to_cc" to power(),
        "cure_debuffs" to power(),
        "super_destroy_walls" to power(Spec("Size", "How far around them walls break. 300 is one tile.", NumberUnit.DISTANCE), note = only("Carl's super")),
        "larger_area_ulti" to power(note = only("8-Bit's super")),
        "grow_from_damage" to power(Spec("Extra health", "Added each time the bar fills up."), Spec("Bar size", "How much damage fills the bar.")),
        "armor" to power(Spec("Armor", "Damage the vest takes before health goes down.")),
        "walking_turret" to power(Spec("Turret speed", "How fast the turret follows. Most brawlers have 720.", NumberUnit.SPEED), note = only("Jessie's super")),
        "shield_ulti" to power(shield("How much damage is blocked while the super is ready.")),
        "pet" to power(),
        "spot_from_air" to power(Spec("Sight", "How far they see from the air.", NumberUnit.RANGE), note = "Only does something with a super that jumps."),
        "spikes_low_health" to power(below(), damage("Damage of each spike."), null),
        "plugged_in" to power(faster("Added near the turret. Most brawlers have a speed of 720."), note = only("8-Bit's super")),
        "instant_charged_shot" to power(note = only("Bea's attack")),
        "ignore_lethal_damage" to power(lasts("How long the shield lasts. 20 is one second."), shield()),
        "increase_dmg_consecutive_dot" to power(Spec("Extra damage", "How much stronger each hit in a row gets.", NumberUnit.PERCENT), note = only("Emz's attack")),
        "ulti_heals_self" to power(health("Health each second for every enemy in the super's area."), note = SUPER_AREA),
        "always_bounce_shot" to power(note = only("Mr. P's attack")),
        "spawn_speed" to power(Spec("Seconds", "How much sooner porters come back, in seconds."), note = only("Mr. P's super")),
        // The game divides the distance by these, so 0 crashes it as soon as the match starts.
        "running_charges_ulti" to power(Spec("Every", "How far they run for each bit of super charge. A lower number charges it faster.", NumberUnit.DISTANCE)),
        "running_charges_weapon" to power(Spec("Every", "How far they run for each bit of ammo. A lower number reloads faster.", NumberUnit.DISTANCE)),
        "reflect_damage_aoe" to power(Spec("Sent back", "How much of the damage they take is dealt back around them.", NumberUnit.PERCENT)),
        "reduce_all_damage" to power(shield()),
        "stun_wall_push" to power(lasts("How long the stun lasts. 20 is one second."), note = "Only does something with a super that pushes enemies."),
        "basic_freeze" to power(lasts("How long the attack slows enemies. 20 is one second."), slow()),
        "increase_missile_dmg_over_distance" to power(damage("The most that can be added, for the longest flight."), note = only("Nani's super")),
        "shield_while_ulti" to power(shield("How much damage is blocked while steering."), note = only("Nani's super")),
        "increased_explosion" to power(Spec("Every", "Time between the bigger explosions. 1000 is one second.", NumberUnit.MILLIS), note = only("Sprout's attack")),
        "bush_shield" to power(shield(), lasts("How long it stays after leaving the bush. 20 is one second.")),
        "split_also_wall_hit" to power(note = only("Surge's attack")),
        "decrease_level_loss" to power(note = only("Surge's super")),
        "push_charge" to power(note = only("Colette's super")),
        "shield_charge" to power(shield(), lasts(), note = only("Colette's super")),
    )

    fun starPower(card: CsvRow, hero: Hero, text: (String) -> String?, icon: String): AbilityOption {
        val columns = listOf("Value", "Value2", "Value3")
        val known = POWERS[card["Type"]]
        val numbers = columns.mapIndexedNotNull { i, column ->
            val spec = (if (known == null) unknown(i) else known.values.getOrNull(i)) ?: return@mapIndexedNotNull null
            card[column].toIntOrNull()?.let { number(spec, it, "card.$column") }
        }
        return AbilityOption(
            card.name, title(card, text), hero, isGadget = false, text(card["TID"] + "_DESC").orEmpty(), numbers, known?.note,
            columns.map { "card.$it" }, card, icon, emptyMap(),
        )
    }

    fun gadget(card: CsvRow, hero: Hero, text: (String) -> String?, gadget: CsvRow, areas: Map<String, CsvRow>): AbilityOption {
        val type = gadget["Type"]
        val parts = buildMap {
            put("gadget", gadget)
            areas[gadget["AreaEffect"]]?.let { put("area", it) }
            areas[gadget["PetAreaEffect"]]?.let { put("pet", it) }
            if (type == "trail") areas[gadget["CustomObject"]]?.let { put("object", it) }
        }
        val numbers = ArrayList<AbilityNumber>()
        fun add(column: String, spec: Spec, vararg also: String) {
            val value = gadget[column].toIntOrNull() ?: 0
            numbers += number(spec, value, "gadget.$column", *also.map { "gadget.$it" }.toTypedArray())
        }
        add("ChargeCount", Spec("Uses", "How often it can be used in a match."))
        add("Cooldown", Spec("Cooldown", "Wait before it can be used again. 20 is one second.", NumberUnit.TICKS))
        when (type) {
            "jump" -> add("CustomValue1", Spec("Jump", "How far they jump. 50 is one tile.", NumberUnit.PUSH))
            "dash" -> {
                add("CustomValue1", Spec("Distance", "How far they dash. 300 is one tile.", NumberUnit.DISTANCE))
                add("CustomValue2", Spec("Dash speed", "How fast they dash. 300 is one tile each second.", NumberUnit.SPEED))
            }
            "teleport_forward" -> add("CustomValue1", Spec("Distance", "How far they teleport. 300 is one tile.", NumberUnit.DISTANCE))
            "cc_immunity" -> add("CustomValue1", lasts(), "ActiveTicks")
            "reload_speed" -> add("CustomValue1", lasts("How long they reload faster. 20 is one second."), "ActiveTicks")
            "vision" -> add("ActiveTicks", lasts())
            "trail" -> add("ActiveTicks", lasts("How long they drop it. 20 is one second."))
            "pet_attack_speed" -> add("ActiveTicks", lasts())
            "consume_bush" -> add("CustomValue1", health("Health for eating the bush."))
            "reload" -> add("CustomValue1", Spec("Ammo", "How much is reloaded. 100 is one full ammo.", NumberUnit.AMMO))
            "throw_opponent" -> add("CustomValue1", Spec("Throw", "How far the enemy flies. 50 is one tile.", NumberUnit.PUSH))
            "heal" -> {
                if (gadget["SubType"] == "2") {
                    add("CustomValue1", health("Health each second."))
                    add("ActiveTicks", lasts())
                } else add("CustomValue1", health("Health they get at once. 0 heals everything."))
                if (gadget["ActivationDelay"].isNotEmpty()) add("ActivationDelay", Spec("Wind-up", "Wait before it works. 20 is one second.", NumberUnit.TICKS))
            }
            "poison_trigger" -> {
                add("CustomValue1", slow())
                add("CustomValue2", lasts())
            }
            "promote_minion" -> {
                add("CustomValue1", damage("Added to the porter's damage."))
                add("CustomValue2", Spec("Health", "Added to the porter's health."))
            }
            "repeat_area" -> {
                add("ActiveTicks", lasts())
                add("CustomValue1", Spec("Every", "Time between waves. 20 is one second.", NumberUnit.TICKS))
            }
            "repeat_shot" -> {
                add("CustomValue2", damage("Damage of each shot. Below 0 it heals instead."))
                add("ActiveTicks", lasts())
                add("CustomValue1", Spec("Every", "Time between shots. 20 is one second.", NumberUnit.TICKS))
            }
            "spin_shoot" -> if (gadget["CustomObject"].isNotEmpty()) {
                add("CustomValue3", damage("Damage of each shot."))
                add("ActiveTicks", lasts())
                add("CustomValue1", Spec("Every", "Time between shots. 20 is one second.", NumberUnit.TICKS))
                add("CustomValue2", Spec("Turn", "How far they turn between shots.", NumberUnit.DEGREES))
                add("CustomValue4", Spec("Distance", "How far the shots go. 300 is one tile.", NumberUnit.DISTANCE))
            }
            "turret_barrage" -> add("ActiveTicks", lasts())
            "spawn" -> if (gadget["SubType"] == "4") add("CustomValue1", damage("Damage of what falls down."))
            "next_attack_change" -> when (gadget["SubType"]) {
                "3" -> add("CustomValue1", Spec("Stun", "How long enemies are stunned. 20 is one second.", NumberUnit.TICKS))
                "4" -> add("CustomValue1", Spec("Damage", "How much of the enemy's health the next hit takes.", NumberUnit.PERCENT))
            }
        }
        for ((part, prefix) in listOf("area" to "", "pet" to "Pet: ", "object" to "")) parts[part]?.let { row ->
            fun area(column: String, spec: Spec) = row[column].toIntOrNull()?.let {
                numbers += number(Spec(if (prefix.isEmpty()) spec.label else prefix + spec.label.lowercase(), spec.help, spec.unit), it, "$part.$column")
            }
            if (row.int("Damage") < 0) area("Damage", Spec("Healing", "Below 0 it heals, so -400 heals 400."))
            else if (row["Type"] != "WallSpawn") area("Damage", damage("Damage to every enemy it reaches."))
            area("Radius", Spec("Size", "How far it reaches in every direction. 300 is one tile.", NumberUnit.DISTANCE))
            when (row["Type"]) {
                "Dot", "Hot", "Slow" -> area("TimeMs", Spec("Stays", "How long the area stays. 1000 is one second.", NumberUnit.MILLIS))
                "Stun" -> area("CustomValue", Spec("Stun", "How long enemies are stunned. 20 is one second.", NumberUnit.TICKS))
                "HealRegen" -> area("CustomValue", lasts("How long they keep healing. 20 is one second."))
                "BulletExplosion" -> if (row["BulletExplosionBullet"].isNotEmpty()) area("CustomValue", Spec("Projectiles", "How many fly out at once."))
            }
            if (row["Type"] == "Slow") area("FreezeStrength", slow())
            if (row.int("PushbackStrength") != 0) area("PushbackStrength", Spec("Push", "How far enemies are pushed. 50 is one tile, and below 0 pulls them in.", NumberUnit.PUSH))
        }
        // The game gives these to whoever uses a gadget, whatever the gadget does.
        add("ShieldPercent", Spec("Shield", "How much damage is blocked after using it. 0 is no shield, 100 blocks everything.", NumberUnit.PERCENT))
        add("ShieldTicks", Spec("Shield lasts", "How long that shield lasts. 20 is one second.", NumberUnit.TICKS))
        add("SpeedBoost", Spec("Extra speed", "Added to their speed after using it. Most brawlers have 720.", NumberUnit.SPEED))
        add("SpeedBoostTicks", Spec("Speed lasts", "How long that speed lasts. 20 is one second.", NumberUnit.TICKS))
        return AbilityOption(
            card.name, title(card, text), hero, isGadget = true, text(card["TID"] + "_DESC").orEmpty(), numbers, gadgetNote(gadget),
            SHOWN[card["Value"].toIntOrNull()].orEmpty(), card, card["IconExportName"], parts,
        )
    }

    private fun gadgetNote(gadget: CsvRow): String? = when (gadget["Type"]) {
        "poison_trigger" -> POISON
        "mine_trigger" -> only("Bo's super")
        "kill_projectile" -> only("Nani's super")
        "promote_minion" -> only("Mr. P's super")
        "turret_barrage" -> only("Penny's super")
        else -> PET.takeIf { gadget.int("RequirePetDistance") > 0 || gadget["PetAreaEffect"].isNotEmpty() }
    }

    /** Which numbers a gadget's description shows. The game decides that by the `Value` of the card. */
    private val SHOWN: Map<Int?, List<String?>> = mapOf(
        1 to listOf("gadget.CustomValue1", "gadget.CustomValue2"),
        2 to listOf("gadget.ShieldPercent", "gadget.ShieldTicks"),
        3 to listOf("area.Damage", "area.CustomValue"),
        4 to listOf(null, "area.Damage"),
        5 to listOf("gadget.CustomValue1", "gadget.ActiveTicks"),
        6 to listOf("gadget.SpeedBoost", "gadget.SpeedBoostTicks"),
        7 to listOf("gadget.CustomValue3"),
        8 to listOf("object.Damage"),
        9 to listOf("gadget.ActiveTicks"),
        10 to listOf(null, "gadget.CustomValue2"),
        11 to listOf("gadget.CustomValue1"),
        12 to listOf("pet.Damage"),
        13 to listOf("gadget.ActivationDelay"),
        14 to listOf("gadget.CustomValue3", null),
        15 to listOf("gadget.CustomValue2"),
        16 to listOf("gadget.CustomValue2"),
        17 to listOf("gadget.CustomValue1"),
    )

    private fun title(card: CsvRow, text: (String) -> String?) = text(card["TID"])?.takeIf(String::isNotBlank) ?: GameData.humanize(card["Type"])

    private fun unknown(i: Int) = Spec("Value ${i + 1}", "The app doesn't know what this one does. Change it at your own risk.")

    private fun number(spec: Spec, value: Int, vararg columns: String): AbilityNumber {
        val column = columns.first().substringAfter('.')
        val limits = when {
            column == "ChargeCount" -> 1..10
            column == "Radius" -> 50..3000
            // The game divides by these, so they can't be 0.
            spec.label == "Every" -> when (spec.unit) { NumberUnit.TICKS -> 1..200; NumberUnit.MILLIS -> 100..60000; else -> 1..3000 }
            spec.label == "Bar size" -> 100..10000
            spec.label == "Charge time" -> 100..60000
            spec.label.endsWith("Projectiles", true) -> 1..20
            column == "TimeMs" -> 100..60000
            spec.unit == NumberUnit.PERCENT -> 0..100
            spec.unit == NumberUnit.TICKS -> 0..1200
            spec.unit == NumberUnit.MILLIS -> 0..60000
            spec.unit == NumberUnit.SPEED -> 0..5000
            spec.unit == NumberUnit.DISTANCE -> 0..6000
            spec.unit == NumberUnit.RANGE -> 0..50
            spec.unit == NumberUnit.PUSH -> -1000..1000
            spec.unit == NumberUnit.AMMO -> 0..400
            spec.unit == NumberUnit.DEGREES -> 0..360
            spec.label == "Extra ammo" -> 0..3
            spec.label == "Seconds" -> 0..60
            else -> -10000..10000
        }
        val most = if (spec.label == "Every" && spec.unit == NumberUnit.DISTANCE) value * 10 else maxOf(value * 3, when (spec.unit) {
            NumberUnit.PERCENT -> 100
            NumberUnit.TICKS -> 200
            NumberUnit.SPEED -> 600
            NumberUnit.DISTANCE -> 1500
            NumberUnit.RANGE -> 12
            NumberUnit.PUSH -> 400
            NumberUnit.AMMO -> 300
            NumberUnit.DEGREES -> 180
            NumberUnit.MILLIS -> 3000
            NumberUnit.PLAIN -> if (limits.last <= 60) limits.last else 1000
        }).coerceAtMost(limits.last)
        val least = (if (value < 0) value * 3 else 0).coerceIn(limits)
        val step = if (most - least > 5000) 100 else if (most - least > 1000) 20 else if (most - least > 300) 10 else if (most - least > 100) 5 else 1
        return AbilityNumber(spec.label, spec.help, spec.unit, value.coerceIn(limits), columns.toList(), limits, least..most, step)
    }
}
