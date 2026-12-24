package com.angelfirela.brawlermaker.core

import kotlinx.serialization.Serializable
import java.util.UUID

enum class Rarity(val gameValue: String, val label: String) {
    COMMON("common", "Common"),
    RARE("rare", "Rare"),
    SUPER_RARE("super_rare", "Super Rare"),
    EPIC("epic", "Epic"),
    MYTHIC("mega_epic", "Mythic"),
    LEGENDARY("legendary", "Legendary"),
}

/** An attack or a super. [style] is the game skill it is modelled on; the numbers replace that skill's own. */
@Serializable
data class Skill(
    val name: String,
    val description: String,
    val style: String,
    /** Projectile to fire instead of the style's own, or null to keep it. */
    val projectile: String? = null,
    val damage: Int,
    val range: Int,
    val spread: Int,
    val projectiles: Int,
    val reloadMs: Int = 1500,
    val ammo: Int = 3,
    /** Replaces the projectile's own numbers, or null to keep them. */
    val shot: CustomShot? = null,
    /** Radius of the area that attacks like Jacky's hit in, 300 to a tile, or null for the style's own. */
    val areaRadius: Int? = null,
)

@Serializable
data class Brawler(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String,
    val title: String,
    val rarity: Rarity,
    /** Game character whose portrait is used. */
    val portrait: String,
    val health: Int,
    val speed: Int,
    val size: Int,
    /** Skin that provides the 3D model and its animations. */
    val model: String,
    /** Skin that provides the texture. Same as [model] unless the user mixes them. */
    val texture: String,
    /** File name of an imported 3D model, which wins over [model]. The skin still decides the voice and sounds. */
    val customModel: String? = null,
    /** What the imported model was called, to show in the editor. */
    val customModelName: String? = null,
    /** File name of an imported texture, which wins over [texture]. */
    val customTexture: String? = null,
    /** File name of an imported picture, which wins over [portrait] in games that can show it. */
    val customPortrait: String? = null,
    /** Moves in which an imported model or scenery stands still instead. */
    val stillMoves: Set<Move> = emptySet(),
    val attack: Skill,
    val superSkill: Skill,
    /** Star power that brawlers saved before 3.3 have in games that need one. [starPowers] wins. */
    val starPower: String? = null,
    val starPowers: List<Ability> = emptyList(),
    val gadgets: List<Ability> = emptyList(),
    /** How fast hits of the attack and the super charge the super, in percent, or null for what their styles have. */
    val attackCharge: Int? = null,
    val superCharge: Int? = null,
    val includeInExport: Boolean = true,
)

/** Hard limits, mostly inherited from v2 where going past them was found to break the game. */
object Limits {
    const val NAME_LENGTH = 24
    const val TITLE_LENGTH = 24
    const val TEXT_LENGTH = 300
    val health = 1..30000
    val speed = 0..10000
    val size = 10..580
    val damage = -10000..10000
    val range = 0..150
    val spread = 0..359
    val projectiles = 1..20
    val reloadMs = 0..4999
    val ammo = 1..4
    val charge = 0..1000
    const val ABILITIES = 2
}

/** Distances are stored in thirds of a tile and speeds in 1/300 tile per second. */
fun rangeInTiles(range: Int) = range / 3f
fun speedInTilesPerSecond(speed: Int) = speed / 300f

fun Skill.coerced() = copy(
    damage = damage.coerceIn(Limits.damage),
    range = range.coerceIn(Limits.range),
    spread = spread.coerceIn(Limits.spread),
    projectiles = projectiles.coerceIn(Limits.projectiles),
    reloadMs = reloadMs.coerceIn(Limits.reloadMs),
    ammo = ammo.coerceIn(Limits.ammo),
    shot = shot?.coerced(),
    areaRadius = areaRadius?.coerceIn(AreaKind.sizes),
)

fun Brawler.coerced() = copy(
    health = health.coerceIn(Limits.health),
    speed = speed.coerceIn(Limits.speed),
    size = size.coerceIn(Limits.size),
    attack = attack.coerced(),
    superSkill = superSkill.coerced(),
    attackCharge = attackCharge?.coerceIn(Limits.charge),
    superCharge = superCharge?.coerceIn(Limits.charge),
)
