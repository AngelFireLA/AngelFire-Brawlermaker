package com.angelfirela.brawlermaker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angelfirela.brawlermaker.core.AreaKind
import com.angelfirela.brawlermaker.core.Brawler
import com.angelfirela.brawlermaker.core.CustomArea
import com.angelfirela.brawlermaker.core.CustomShot
import com.angelfirela.brawlermaker.core.GameData
import com.angelfirela.brawlermaker.core.NumberUnit
import com.angelfirela.brawlermaker.core.ShotLimits
import com.angelfirela.brawlermaker.core.Skill
import com.angelfirela.brawlermaker.core.SkillStyle

/** Changing how a projectile flies, what it does to who it hits, and what happens where it lands. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShotMaker(skill: Skill, style: SkillStyle, brawler: Brawler, game: GameData, onChange: (Skill) -> Unit) {
    val shot = skill.shot
    val original = remember(game, skill.projectile, style) { game.customShot(skill.projectile ?: style.projectile) }
    fun change(edit: CustomShot.() -> CustomShot) = onChange(skill.copy(shot = (shot ?: original).edit()))
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Projectile maker")
        if (shot == null) {
            Body("Experimental: change how the projectile flies and what it does. It keeps the look of the one you chose above.", size = 14.sp)
            BrawlButton("Customize", { change { this } }, color = Palette.green, size = 14.sp, padding = smallPadding)
            return@Panel
        }
        Body("Experimental: some mixes may look or work strangely in the game, so try yours out.", size = 14.sp)
        NumberInput(
            "Flight speed", shot.speed, { change { copy(speed = it) } }, 500..6000, ShotLimits.speed, 50,
            hint = NumberUnit.SPEED.explain(shot.speed), help = "How fast it flies. 300 is one tile each second, and Shelly's has ${game.customShot(game.style(game.defaultHero.weapon)?.projectile ?: style.projectile).speed}.",
        )
        if (!shot.thrown) NumberInput(
            "Hit size", shot.radius, { change { copy(radius = it) } }, 0..400, ShotLimits.radius, 10,
            hint = NumberUnit.DISTANCE.explain(shot.radius), help = "How far from its middle it hits. 300 is one tile. This doesn't change the picture.",
        )
        NumberInput("Picture size", shot.scale, { change { copy(scale = it) } }, 20..400, ShotLimits.scale, 5, hint = "${shot.scale}%", help = "How big it looks. This doesn't change what it hits.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch("Thrown", shot.thrown, { on -> change { copy(thrown = on, impact = if (on && impact == null && leaves == null) game.newArea(AreaKind.EXPLOSION) else impact) } })
            if (!shot.thrown) {
                Switch("Through enemies", shot.pierces, { change { copy(pierces = it) } })
                Switch("Breaks walls", shot.breaksWalls, { change { copy(breaksWalls = it) } })
                Switch("Over walls", shot.passesWalls, { change { copy(passesWalls = it) } })
                Switch("Bounces off walls", shot.bounces, { change { copy(bounces = it) } })
                if (game.projectilesReturn) Switch("Comes back", shot.returns, { change { copy(returns = it, chains = if (it) 0 else chains) } })
            }
            if (game.projectilesBlockCharge) Switch("Charges the super", shot.chargesSuper, { change { copy(chargesSuper = it) } })
        }
        if (shot.thrown) Body("It flies over walls and enemies, so only what happens where it lands does something.", size = 13.sp)
        else {
            if (game.projectilesHome) NumberInput(
                "Homing", shot.homing, { change { copy(homing = it) } }, 0..10, ShotLimits.homing, 1,
                hint = if (shot.homing == 0) "Off" else "${shot.homing}° at a time", help = "How sharply it turns towards enemies. 0 flies straight. Piper's homing gadget uses 3.",
            )
            if (!shot.returns) NumberInput(
                "Jumps to enemies", shot.chains, { change { copy(chains = it) } }, ShotLimits.chains, ShotLimits.chains, 1,
                hint = if (shot.chains == 0) "Off" else null, help = "How many more enemies it jumps to after a hit, like Jessie's.",
            ) else Body("You get one ammo back when it returns, like with Carl.", size = 13.sp)
        }
        BrawlButton("Reset", { onChange(skill.copy(shot = null)) }, color = Palette.red, size = 14.sp, padding = smallPadding)
    }
    if (shot == null) return
    if (!shot.thrown) Panel(Modifier.fillMaxWidth()) {
        SectionTitle("When it hits")
        val direct = shot.impact == null
        if (!direct) Body("What happens where it lands takes the place of the hit, so there's no slow, poison or healing from the hit itself.", size = 14.sp)
        NumberInput(
            "Stun", shot.stunMs, { change { copy(stunMs = it) } }, 0..4000, ShotLimits.times, 100, hint = NumberUnit.MILLIS.explain(shot.stunMs), help = "How long the enemy can't do anything. 1000 is one second.",
        )
        NumberInput(
            "Knockback", shot.push, { change { copy(push = it) } }, -300..300, ShotLimits.push, 10, hint = NumberUnit.PUSH.explain(shot.push), help = "How far the enemy flies. 50 is one tile, and below 0 pulls them closer.",
        )
        if (direct) {
            NumberInput(
                "Slow", shot.slow, { change { copy(slow = it) } }, ShotLimits.slow, ShotLimits.slow, 10,
                hint = NumberUnit.SPEED.explain(shot.slow), help = "Taken off the enemy's speed. Most brawlers have 720, and the game uses 350.",
            )
            if (shot.slow > 0) NumberInput("Slow lasts", shot.slowMs, { change { copy(slowMs = it) } }, 0..6000, ShotLimits.times, 100, hint = NumberUnit.MILLIS.explain(shot.slowMs), help = "1000 is one second.")
            NumberInput(
                "Life steal", shot.lifeSteal, { change { copy(lifeSteal = it) } }, 0..100, ShotLimits.lifeSteal, 5, hint = "${shot.lifeSteal}%", help = "How much of the damage the brawler gets back as health.",
            )
            NumberInput(
                "Damage up close", shot.damageNear, { change { copy(damageNear = it) } }, 0..200, ShotLimits.percent, 5,
                hint = "${shot.damageNear * skill.damage / 100}", help = "Percent of the damage at the start of its flight. Piper's starts at 10 and Leon's at 100.",
            )
            NumberInput(
                "Damage far away", shot.damageFar, { change { copy(damageFar = it) } }, 0..200, ShotLimits.percent, 5,
                hint = "${shot.damageFar * skill.damage / 100}", help = "Percent of the damage at the end of its flight. Piper's ends at 100 and Leon's at 30.",
            )
            Switch("Poison", shot.poison, { change { copy(poison = it) } })
            if (shot.poison) Body("It poisons like Crow's daggers.", size = 13.sp)
        }
    }
    AreaMaker(
        "Where it lands", "Happens where the projectile ends${if (shot.thrown) "" else ", instead of the hit"}.", shot.impact, skill, brawler, game,
    ) { change { copy(impact = it) } }
    AreaMaker("Leaves behind", "Happens in the same place, on top of the rest.", shot.leaves, skill, brawler, game) { change { copy(leaves = it) } }
}

/** Choosing what an area on the ground does. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AreaMaker(title: String, about: String, area: CustomArea?, skill: Skill, brawler: Brawler, game: GameData, onChange: (CustomArea?) -> Unit) {
    var picker by remember { mutableStateOf<String?>(null) }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle(title)
        Body(about, size = 14.sp)
        if (area == null) {
            BrawlButton("Add", { picker = "kind" }, color = Palette.green, size = 14.sp, padding = smallPadding)
            return@Panel
        }
        val kind = area.kind
        ChoiceRow("What it does", kind.label, null, null, brawler.rarity.color, { picker = "kind" }) {}
        Body(kind.help, size = 14.sp)
        if (kind == AreaKind.HEAL && skill.damage >= 0) Body("This only heals when the damage below is under 0.", color = Palette.warning, size = 14.sp)
        val look = remember(game, area.look) { game.areaLooks.firstOrNull { it.id == area.look } }
        ChoiceRow("Looks like", look?.label ?: if (kind == AreaKind.SPIKES) "Just the spikes" else area.look, null, null, brawler.rarity.color, { picker = "look" }) {}
        if (kind != AreaKind.SPIKES) NumberInput(
            "Size", area.radius, { onChange(area.copy(radius = it)) }, 100..2500, AreaKind.sizes, 50, hint = NumberUnit.DISTANCE.explain(area.radius), help = "How far it reaches in every direction. 300 is one tile.",
        )
        if (kind.lasts) NumberInput(
            if (kind == AreaKind.TIME_BOMB) "Explodes after" else "Stays", area.durationMs, { onChange(area.copy(durationMs = it)) }, 100..15000, AreaKind.times, 100,
            hint = NumberUnit.MILLIS.explain(area.durationMs), help = "1000 is one second.",
        )
        kind.strengthLabel?.let { label ->
            NumberInput(label, area.strength, { onChange(area.copy(strength = it)) }, kind.strengths, kind.strengths, kind.step, hint = kind.unit.explain(area.strength), help = kind.strengthHelp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (kind.canBreakWalls) Switch("Breaks walls", area.breaksWalls, { onChange(area.copy(breaksWalls = it)) })
            BrawlButton("Remove", { onChange(null) }, color = Palette.red, size = 14.sp, padding = smallPadding)
        }
    }
    when (picker) {
        "kind" -> PickerDialog(
            "Choose what it does", remember(game) { game.areaKinds.map { Choice(it.name, it.label, it.help, null, {}) } }, area?.kind?.name,
            { id -> if (area?.kind?.name != id) onChange(game.newArea(AreaKind.valueOf(id))); picker = null }, { picker = null }, detailLines = 4,
        )
        "look" -> PickerDialog(
            "Choose how it looks", remember(game) { game.areaLooks.map { Choice(it.id, it.label, null, null, {}) } }, area?.look,
            { id -> area?.let { onChange(it.copy(look = id)) }; picker = null }, { picker = null },
        )
    }
}
