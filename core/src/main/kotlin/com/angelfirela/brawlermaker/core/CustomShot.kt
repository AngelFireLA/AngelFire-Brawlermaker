package com.angelfirela.brawlermaker.core

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** A projectile with numbers of its own. What it looks like is the projectile that the [Skill] uses. */
@Serializable
data class CustomShot(
    /** 300 is one tile each second. */
    val speed: Int,
    /** How far from its middle it hits, 300 is one tile. */
    val radius: Int,
    /** Size of the picture, in percent. */
    val scale: Int,
    val thrown: Boolean = false,
    val pierces: Boolean = false,
    val breaksWalls: Boolean = false,
    val passesWalls: Boolean = false,
    val bounces: Boolean = false,
    val returns: Boolean = false,
    /** How many more enemies it jumps to. */
    val chains: Int = 0,
    /** Degrees it can turn towards an enemy in each twentieth of a second, or 0. */
    val homing: Int = 0,
    /** Percent of the damage at the start and at the end of its flight. */
    val damageNear: Int = 100,
    val damageFar: Int = 100,
    val slow: Int = 0,
    val slowMs: Int = 2000,
    val stunMs: Int = 0,
    val poison: Boolean = false,
    val lifeSteal: Int = 0,
    /** Below 0 pulls. */
    val push: Int = 0,
    val chargesSuper: Boolean = true,
    /** Where it lands. This takes the place of the direct hit. */
    val impact: CustomArea? = null,
    /** On top of the direct hit or the [impact]. */
    val leaves: CustomArea? = null,
)

/** An area on the ground. The damaging ones deal the damage of the attack that made them. */
@Serializable
data class CustomArea(
    val kind: AreaKind,
    /** Game area it looks like. */
    val look: String,
    val radius: Int,
    val durationMs: Int,
    /** Depends on the [kind]. */
    val strength: Int,
    val breaksWalls: Boolean = false,
)

/** What an area does. */
enum class AreaKind(
    val label: String,
    val help: String,
    internal val type: String,
    /** Whether it stays for a time that can be chosen. */
    val lasts: Boolean,
    /** What [CustomArea.strength] is called here, or null when there is nothing to choose. */
    val strengthLabel: String? = null,
    val strengthHelp: String = "",
    val unit: NumberUnit = NumberUnit.PLAIN,
    val strengths: IntRange = 0..0,
    val step: Int = 10,
    internal val usual: Int = 0,
    internal val usualMs: Int = 700,
    internal val usualRadius: Int = 600,
    /** Game areas it usually looks like. The first one the game has is used. */
    internal val looks: List<String>,
) {
    EXPLOSION(
        "Explosion", "Deals the attack's damage to everyone it reaches.", "Damage", false,
        "Push", "How far enemies are pushed. 50 is one tile.", NumberUnit.PUSH, 0..400, looks = listOf("TntDudeUltiExplosion", "RocketGirlUltiExplosion"),
    ),
    BURN(
        "Burning ground", "Deals the attack's damage every second to enemies inside.", "Dot", true,
        "Slow", "Taken off the speed of enemies inside. Most brawlers have 720.", NumberUnit.SPEED, 0..700, usualMs = 3900, looks = listOf("BurnUlti", "BarkeepUltiExplosion"),
    ),
    HEAL(
        "Healing ground", "Heals teammates inside every second. Set the damage below 0: -400 heals 400.", "Hot", true,
        usualMs = 4500, usualRadius = 800, looks = listOf("BarkeepHealingArea", "EventHealing", "HealingStationHeal"),
    ),
    SLOW(
        "Slowing puddle", "Slows enemies inside.", "Slow", true,
        "Slow", "Taken off the speed of enemies inside. Most brawlers have 720.", NumberUnit.SPEED, 50..700, usual = 350, usualMs = 4000, usualRadius = 1000,
        looks = listOf("BarkeepSlowPuddle"),
    ),
    STUN(
        "Stun", "Stuns everyone it reaches, without damage.", "Stun", false,
        "Stun", "How long the stun lasts. 20 is one second.", NumberUnit.TICKS, 1..100, 1, usual = 20, looks = listOf("ShamanBearSlam", "BossTownCrushAoEArea"),
    ),
    PUSH(
        "Push away", "Pushes enemies away, without damage.", "Pushback", false,
        "Push", "How far enemies fly. 50 is one tile.", NumberUnit.PUSH, 10..400, usual = 150, usualRadius = 1200, looks = listOf("HookDudePushback", "BlackHoleUltiSuck"),
    ),
    PULL(
        "Pull in", "Pulls enemies to the middle, without damage.", "Pushback", false,
        "Pull", "How far enemies are pulled. 50 is one tile.", NumberUnit.PUSH, 10..400, usual = 150, usualRadius = 1200, looks = listOf("BlackHoleUltiSuck"),
    ),
    SPIKES(
        "Burst of spikes", "Shoots spikes in all directions, each with the attack's damage.", "BulletExplosion", false,
        "Spikes", "How many fly out at once.", NumberUnit.PLAIN, 1..20, 1, usual = 6, usualRadius = 300, looks = listOf("CactusSpikeExplosion"),
    ),
    TIME_BOMB(
        "Time bomb", "Explodes after a while with the attack's damage.", "DelayedDamage", true,
        "Push", "How far enemies are pushed. 50 is one tile.", NumberUnit.PUSH, 0..400, usual = 50, usualMs = 700, usualRadius = 450, looks = listOf("BlackHoleUltiExplosion"),
    ),
    SMOKE(
        "Hiding cloud", "Teammates inside are invisible, like in Sandy's sandstorm.", "SmokeScreen", true,
        usualMs = 9000, usualRadius = 2000, looks = listOf("Sandy_def_ulti"),
    ),
    SPEED(
        "Speed boost", "Teammates inside are faster.", "SpeedBuff", true,
        "Extra speed", "Added to the speed of teammates inside. Most brawlers have 720.", NumberUnit.SPEED, 50..1000, usual = 300, usualMs = 4000, usualRadius = 1200,
        looks = listOf("SpeedyUltiArea"),
    ),
    SHIELD(
        "Shield", "Teammates inside take less damage.", "ShieldBuff", true,
        "Shield", "How much damage is blocked. 100 blocks everything.", NumberUnit.PERCENT, 5..100, 5, usual = 50, usualMs = 4000, usualRadius = 1000,
        looks = listOf("SpeedyUltiArea", "DrillerUltiShield"),
    ),
    SUPER_CHARGE(
        "Super charger", "Charges the super of teammates inside.", "ChargeSuper", true,
        "Charge", "How fast supers charge. Bo's totem has 200.", NumberUnit.PLAIN, 10..1000, usual = 200, usualMs = 4000, usualRadius = 800, looks = listOf("BowDudeSuperChargeArea"),
    ),
    DAMAGE_BOOST(
        "Damage boost", "Teammates inside deal more damage. It's always as strong as 8-Bit's turret.", "DamageBoost", true,
        usualMs = 5000, usualRadius = 1000, looks = listOf("DamageBoost"),
    ),
    BUSHES("Bushes", "Grows bushes on free ground.", "WallSpawn", false, usualMs = 500, usualRadius = 600, looks = listOf("BushGrowArea")),
    HEDGE("Wall", "Grows Sprout's hedge on free ground.", "WallSpawn", false, usualMs = 500, usualRadius = 400, looks = listOf("WallyUltiArea"));

    val canBreakWalls: Boolean get() = this == EXPLOSION || this == BURN || this == TIME_BOMB

    companion object {
        val sizes = 50..3000
        val times = 100..30000
    }
}

/** An area whose looks can be used for a [CustomArea]. */
class AreaLook(val id: String, val label: String)

object ShotLimits {
    val speed = 100..9000
    val radius = 0..600
    val scale = 10..500
    val homing = 0..20
    val chains = 0..5
    val percent = 0..500
    val slow = 0..700
    val times = 0..10000
    val lifeSteal = 0..200
    val push = -500..500
}

fun CustomArea.coerced() = copy(
    radius = radius.coerceIn(AreaKind.sizes), durationMs = durationMs.coerceIn(AreaKind.times), strength = strength.coerceIn(kind.strengths),
)

fun CustomShot.coerced() = copy(
    speed = speed.coerceIn(ShotLimits.speed), radius = radius.coerceIn(ShotLimits.radius), scale = scale.coerceIn(ShotLimits.scale),
    homing = homing.coerceIn(ShotLimits.homing), chains = chains.coerceIn(ShotLimits.chains),
    damageNear = damageNear.coerceIn(ShotLimits.percent), damageFar = damageFar.coerceIn(ShotLimits.percent),
    slow = slow.coerceIn(ShotLimits.slow), slowMs = slowMs.coerceIn(ShotLimits.times), stunMs = stunMs.coerceIn(ShotLimits.times),
    lifeSteal = lifeSteal.coerceIn(ShotLimits.lifeSteal), push = push.coerceIn(ShotLimits.push),
    impact = impact?.coerced(), leaves = leaves?.coerced(),
)

/** How it flies, for the preview. */
val CustomShot.flight: Flight
    get() = Flight(speed, if (thrown) 0 else radius, thrown, false, 0, listOfNotNull(impact, leaves).maxOfOrNull { it.radius } ?: 0)

/** Turns [CustomShot]s into rows of the game's tables. */
internal class ShotRows(private val projectiles: Map<String, CsvRow>, private val areas: Map<String, CsvRow>) {
    fun row(id: String): CsvRow = projectiles.getValue(id)

    fun has(column: String) = projectiles.values.firstOrNull()?.columns?.contains(column) == true

    /** The numbers of an existing projectile, to start from. */
    fun from(id: String): CustomShot {
        val row = whole(projectiles[id], PARENT_PROJECTILE, PROJECTILE_LOOKS)
        fun flag(column: String) = row[column].equals("true", ignoreCase = true)
        fun int(column: String, default: Int = 0) = row[column]?.toIntOrNull() ?: default
        val thrown = flag("Indirect")
        val first = row["SpawnAreaEffectObject"].orEmpty()
        val second = row["SpawnAreaEffectObject2"].orEmpty()
        return CustomShot(
            speed = int("Speed", 3000), radius = int("Radius", 100), scale = int("Scale", 100), thrown = thrown,
            pierces = flag("PiercesCharacters"), breaksWalls = flag("PiercesEnvironment"), passesWalls = flag("PassesEnvironment"),
            bounces = flag("IsBouncing") && !thrown, returns = flag("IsBoomerang"), chains = if (int("ChainsToEnemies") > 0) 2 else 0,
            homing = if (int("TravelType") == HOMING.toInt()) int("SteerStrength") else 0,
            damageNear = int("DamagePercentStart", 100), damageFar = int("DamagePercentEnd", 100),
            slow = int("FreezeStrength"), slowMs = int("FreezeDurationMS", 2000), stunMs = int("StunLengthMS"),
            poison = int("PoisonDamagePercent") > 0, lifeSteal = int("LifeStealPercent"), push = int("PushbackStrength"),
            chargesSuper = !flag("BlockUltiCharge"),
            impact = area(first) ?: if (thrown) area(AreaKind.EXPLOSION) else null,
            leaves = area(second),
        ).coerced()
    }

    /** An existing area as a custom one, or null when it does something that can't be chosen. */
    private fun area(id: String): CustomArea? {
        val row = whole(areas[id], PARENT_AREA, AREA_LOOKS).ifEmpty { return null }
        fun int(column: String) = row[column]?.toIntOrNull() ?: 0
        val kind = when (row["Type"]) {
            "Pushback" -> if (int("PushbackStrength") < 0) AreaKind.PULL else AreaKind.PUSH
            "WallSpawn" -> if (int("SkinnedCustomValue") == BUSH_TILE) AreaKind.BUSHES else AreaKind.HEDGE
            else -> AreaKind.entries.firstOrNull { it.type == row["Type"] } ?: return null
        }
        val strength = when (kind) {
            AreaKind.EXPLOSION, AreaKind.TIME_BOMB, AreaKind.PUSH -> int("PushbackStrength")
            AreaKind.PULL -> -int("PushbackStrength")
            AreaKind.BURN, AreaKind.SLOW -> int("FreezeStrength")
            AreaKind.STUN, AreaKind.SPIKES, AreaKind.SUPER_CHARGE -> int("CustomValue")
            AreaKind.SPEED, AreaKind.SHIELD -> int("Damage")
            else -> 0
        }
        val time = if (kind == AreaKind.TIME_BOMB) int("CustomValue") else int("TimeMs")
        return CustomArea(kind, id, int("Radius"), time, strength, row["DestroysEnvironment"].equals("true", ignoreCase = true)).coerced()
    }

    /** What this game's areas can do. */
    val kinds: List<AreaKind> = AreaKind.entries.filter { kind -> kind.looks.any(areas::containsKey) }

    fun area(kind: AreaKind): CustomArea? = kind.looks.firstOrNull(areas::containsKey)?.let { look ->
        CustomArea(kind, look, kind.usualRadius, kind.usualMs, kind.usual)
    }

    /** Areas that can be seen. Skins often change only one part of an area, so those are kept too. */
    val looks: List<String> = areas.values.filter { row -> AREA_PICTURES.any { row[it].isNotEmpty() } }.map { it.name }

    fun projectile(shot: CustomShot, look: String, name: String, impact: String, leaves: String, next: String): Map<String, String> {
        val row = LinkedHashMap(whole(projectiles.getValue(look), PARENT_PROJECTILE, PROJECTILE_LOOKS))
        // Everything special about the original goes, or it would do things that the editor doesn't show.
        SPECIAL.associateWithTo(row) { "" }
        val straight = !shot.thrown
        val wasThrown = projectiles[projectiles.getValue(look)[PARENT_PROJECTILE].ifEmpty { look }]?.get("Indirect").equals("true", ignoreCase = true)
        row += mapOf(
            "Name" to name,
            "Speed" to "${shot.speed}",
            "Radius" to if (straight) "${shot.radius}" else "0",
            "Scale" to "${shot.scale}",
            "Indirect" to flag(shot.thrown),
            "Gravity" to if (straight) "0" else row["Gravity"].takeIf { wasThrown && (it?.toIntOrNull() ?: 0) > 0 }.orEmpty().ifEmpty { "300" },
            "PiercesCharacters" to flag(straight && shot.pierces),
            "PiercesEnvironment" to flag(straight && shot.breaksWalls),
            "PiercesEnvironmentLikeButter" to flag(straight && shot.breaksWalls),
            "PassesEnvironment" to flag(straight && shot.passesWalls),
            "IsBouncing" to flag(straight && shot.bounces),
            "DistanceAddFromBounce" to if (straight && shot.bounces) "500" else "",
            "DamagePercentStart" to percent(shot.damageNear, shot.damageFar),
            "DamagePercentEnd" to percent(shot.damageFar, shot.damageNear),
            "BlockUltiCharge" to flag(!shot.chargesSuper),
            "SpawnAreaEffectObject" to impact,
            "SpawnAreaEffectObject2" to leaves,
        )
        if (shot.slow > 0) row += mapOf("FreezeStrength" to "${shot.slow}", "FreezeDurationMS" to "${shot.slowMs}")
        if (shot.stunMs > 0) row["StunLengthMS"] = "${shot.stunMs}"
        if (shot.poison) row += mapOf("PoisonDamagePercent" to "100", "PoisonType" to "1")
        if (shot.lifeSteal > 0) row["LifeStealPercent"] = "${shot.lifeSteal}"
        if (shot.push != 0) row["PushbackStrength"] = "${shot.push}"
        if (straight && shot.homing > 0) {
            row += mapOf("TravelType" to HOMING, "SteerStrength" to "${shot.homing}", "SteerIgnoreTicks" to "2", "HomeDistance" to "8", "SteerLifeTime" to "200")
        }
        if (straight && shot.returns) row += mapOf("IsBoomerang" to "true", "ChainBullet" to next)
        else if (straight && next.isNotEmpty()) row += mapOf("ChainsToEnemies" to "1", "ChainTravelDistance" to "20", "ChainBullet" to next)
        return row
    }

    fun area(area: CustomArea, name: String): Map<String, String> {
        val look = areas[area.look] ?: areas.getValue(area.kind.looks.first(areas::containsKey))
        val row = LinkedHashMap(whole(look, PARENT_AREA, AREA_LOOKS))
        val lookRadius = row["Radius"]?.toIntOrNull()?.takeIf { it > 0 } ?: area.radius
        val scale = (row["Scale"]?.toIntOrNull() ?: 100).toFloat() * area.radius / lookRadius
        for (column in look.columns) if (column !in AREA_LOOKS) row[column] = ""
        row += mapOf(
            "Name" to name, "Type" to area.kind.type, "Radius" to "${area.radius}", "Scale" to "${scale.roundToInt().coerceIn(1, 2000)}",
            "TimeMs" to "${if (area.kind.lasts) area.durationMs else area.kind.usualMs}",
        )
        val strength = "${area.strength}"
        row += when (area.kind) {
            // PushbackStrengthSelf is what Dynamike's jump star power needs.
            AreaKind.EXPLOSION -> mapOf("PushbackStrength" to strength, "PushbackStrengthSelf" to "250")
            // The game explodes it after CustomValue, and has to keep it a bit longer than that.
            AreaKind.TIME_BOMB -> mapOf("PushbackStrength" to strength, "CustomValue" to "${area.durationMs}", "TimeMs" to "${area.durationMs + 700}")
            AreaKind.BURN, AreaKind.SLOW -> if (area.strength > 0) mapOf("FreezeStrength" to strength, "FreezeTicks" to "21") else emptyMap()
            AreaKind.PUSH -> mapOf("PushbackStrength" to strength)
            AreaKind.PULL -> mapOf("PushbackStrength" to "-$strength")
            AreaKind.STUN, AreaKind.SUPER_CHARGE -> mapOf("CustomValue" to strength)
            AreaKind.SPIKES -> spikes(area.look).let { mapOf("CustomValue" to strength, "BulletExplosionBullet" to it["BulletExplosionBullet"], "BulletExplosionBulletDistance" to it["BulletExplosionBulletDistance"]) }
            AreaKind.SPEED, AreaKind.SHIELD -> mapOf("Damage" to strength, "CustomValue" to "20")
            AreaKind.BUSHES -> mapOf("SkinnedCustomValue" to "$BUSH_TILE")
            AreaKind.HEDGE -> mapOf("SkinnedCustomValue" to "1")
            AreaKind.HEAL, AreaKind.SMOKE, AreaKind.DAMAGE_BOOST -> emptyMap()
        }
        if (area.breaksWalls && area.kind.canBreakWalls) row["DestroysEnvironment"] = "true"
        return row
    }

    private fun spikes(look: String): CsvRow =
        areas[look]?.takeIf { it["BulletExplosionBullet"].isNotEmpty() && it["BulletExplosionBulletDistance"].isNotEmpty() } ?: areas.getValue("CactusSpikeExplosion")

    /** A row with the numbers it would get from the row it's a skin of. The result stands on its own. */
    private fun whole(row: CsvRow?, parentColumn: String, looks: Set<String>): Map<String, String> {
        if (row == null) return emptyMap()
        val parent = (if (parentColumn == PARENT_PROJECTILE) projectiles else areas)[row[parentColumn]]
        return row.columns.associateWith { if (it == parentColumn) "" else if (parent == null || it in looks) row[it] else parent[it].ifEmpty { row[it] } }
    }

    private fun flag(on: Boolean) = if (on) "true" else ""
    private fun percent(value: Int, other: Int) = if (value == 100 && other == 100) "" else "$value"

    private companion object {
        const val PARENT_PROJECTILE = "ParentProjectileForSkin"
        const val PARENT_AREA = "ParentAreaEffectForSkin"
        const val HOMING = "4"
        const val BUSH_TILE = 3

        val PROJECTILE_LOOKS = setOf(
            "Name", "FileName", "BlueSCW", "RedSCW", "BlueExportName", "RedExportName", "ShadowExportName", "BlueGroundGlowExportName", "RedGroundGlowExportName",
            "PreExplosionBlueExportName", "PreExplosionRedExportName", "HitEffectEnv", "HitEffectChar", "MaxRangeReachedEffect", "CancelEffect", "Scale",
            "RandomStartFrame", "TrailEffect", "Rendering", "UseColorMod", "RedAdd", "GreenAdd", "BlueAdd", "RedMul", "GreenMul", "BlueMul",
        )
        val SPECIAL = listOf(
            "ConstantFlyTime", "TriggerWithDelayMs", "BouncePercent", "PreExplosionTimeMs", "SpawnCharacter", "SpawnItem", "VariablePushback", "DirectionAlignedPushback",
            "ChainsToEnemies", "ChainBullets", "ChainSpread", "ChainTravelDistance", "ChainBullet", "ExecuteChainSpecialCase", "DamagesConstantlyTickDelay",
            "FreezeStrength", "FreezeDurationMS", "StunLengthMS", "AttractsPet", "LifeStealPercent", "PoisonDamagePercent", "PoisonType", "DamageOnlyWithOneProj",
            "HealOwnPercent", "GrapplesEnemy", "KickBack", "MinDistanceForSpread", "IsFriendlyHomingMissile", "IsBoomerang", "CanHitAgainAfterBounce", "IsHomingMissile",
            "TravelType", "SteerStrength", "SteerIgnoreTicks", "HomeDistance", "SteerLifeTime", "PushbackStrength",
        )
        val AREA_PICTURES = listOf("OwnExportName", "BlueExportName", "Effect", "LoopingEffect")
        val AREA_LOOKS = setOf(
            "Name", "FileName", "OwnExportName", "BlueExportName", "RedExportName", "NeutralExportName", "Layer", "ExportNameTop", "ExportNameTopRed", "ExportNameObject",
            "Effect", "LoopingEffect", "AllowEffectInterrupt", "ServerControlsFrame", "Scale",
        )
    }
}
