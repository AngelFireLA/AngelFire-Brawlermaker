package com.angelfirela.brawlermaker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.angelfirela.brawlermaker.core.Ability
import com.angelfirela.brawlermaker.core.AbilityNumber
import com.angelfirela.brawlermaker.core.AbilityOption
import com.angelfirela.brawlermaker.core.Brawler
import com.angelfirela.brawlermaker.core.GameData
import com.angelfirela.brawlermaker.core.Limits

/** Star powers and gadgets. */
@Composable
internal fun Powers(state: AppState, brawler: Brawler, game: GameData) {
    if (game.starPowers.isNotEmpty()) AbilityPanel(
        "Star power", "Star powers", brawler, game.starPowersOf(brawler), game.starPowers, game.maxStarPowers, required = game.oldLayout,
        if (game.oldLayout) "This version of the game needs one." else "They're always active. A brawler can have two, and you pick one of them in the game.",
    ) { state.update { copy(starPowers = it, starPower = null) } }
    if (game.gadgets.isNotEmpty()) AbilityPanel(
        "Gadget", "Gadgets", brawler, game.gadgetsOf(brawler), game.gadgets, game.maxGadgets, required = false,
        "They're used with a button in the match. A brawler can have two, and you pick one of them in the game.",
        warning = { game.gadgetWarning(it, brawler) },
    ) { state.update { copy(gadgets = it) } }
    else Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Gadgets")
        Body("This version of the game doesn't have them.", size = 14.sp)
    }
}

@Composable
private fun AbilityPanel(
    word: String, title: String, brawler: Brawler, chosen: List<Ability>, options: List<AbilityOption>, most: Int, required: Boolean, about: String,
    warning: (AbilityOption) -> String? = { null }, onChange: (List<Ability>) -> Unit,
) {
    // The place that is being chosen, where the size of the list means a new one.
    var picking by remember { mutableStateOf<Int?>(null) }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle(title)
        Body(about, size = 14.sp)
        if (chosen.size < most) BrawlButton(if (chosen.isEmpty()) "Add ${word.lowercase()}" else "Add another", { picking = chosen.size }, color = Palette.green, size = 14.sp, padding = smallPadding)
    }
    chosen.forEachIndexed { i, ability ->
        val option = options.firstOrNull { it.id == ability.source }
        AbilityEditor(
            if (most > 1) "$word ${i + 1}" else word, brawler, ability, option, option?.let(warning), { picking = i }, { changed -> onChange(chosen.toMutableList().also { it[i] = changed }) },
            onRemove = if (required) null else ({ onChange(chosen.filterIndexed { at, _ -> at != i }) }),
        )
    }
    picking?.let { place ->
        PickerDialog(
            "Choose a ${word.lowercase()}", remember(options) { options.map { Choice(it.id, it.label, it.hero.name, it.hero.icon) } }, chosen.getOrNull(place)?.source,
            { id ->
                if (chosen.getOrNull(place)?.source != id) onChange(if (place < chosen.size) chosen.toMutableList().also { it[place] = Ability(id) } else chosen + Ability(id))
                picking = null
            },
            { picking = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AbilityEditor(
    title: String, brawler: Brawler, ability: Ability, option: AbilityOption?, warning: String?, onPick: () -> Unit, onChange: (Ability) -> Unit, onRemove: (() -> Unit)?,
) {
    var writing by remember(ability.source) { mutableStateOf(ability.name.isNotBlank() || ability.description.isNotBlank()) }
    var extras by remember(ability.source) { mutableStateOf(option?.numbers.orEmpty().any { it.isExtra && it.key in ability.numbers }) }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle(ability.name.ifBlank { title })
        ChoiceRow("Works like", option?.label ?: ability.source, option?.let { "${it.hero.name}'s" }, option?.hero?.icon, brawler.rarity.color, onPick)
        if (option == null) Body("This base game doesn't have it. Choose another one.", color = Palette.warning, size = 14.sp)
        else {
            Body(option.describe(ability, brawler.name.ifBlank { "The brawler" }), size = 14.sp)
            option.note?.let { Body(it, color = Palette.warning, size = 14.sp) }
            warning?.let { Body(it, color = Palette.warning, size = 14.sp) }
            Numbers(option, ability, option.numbers.filterNot { it.isExtra }, onChange)
            val more = option.numbers.filter { it.isExtra }
            if (extras) Numbers(option, ability, more, onChange)
            if (writing) {
                TextInput("Name", ability.name, { onChange(ability.copy(name = it)) }, option.label, Limits.NAME_LENGTH)
                TextInput("Description", ability.description, { onChange(ability.copy(description = it)) }, "Leave it empty to keep the game's text", Limits.TEXT_LENGTH, multiline = true)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!writing) BrawlButton("Rename", { writing = true }, size = 14.sp, padding = smallPadding)
                if (more.isNotEmpty() && !extras) BrawlButton(
                    if (more.size > 2) "Add shield or speed" else if ("Shield" in more.first().label) "Add shield" else "Add speed", { extras = true }, size = 14.sp, padding = smallPadding,
                )
                if (ability.numbers.isNotEmpty()) BrawlButton("Reset numbers", { onChange(ability.copy(numbers = emptyMap())) }, color = Palette.grey, size = 14.sp, padding = smallPadding)
                if (onRemove != null) BrawlButton("Remove", onRemove, color = Palette.red, size = 14.sp, padding = smallPadding)
            }
        }
    }
}

@Composable
private fun Numbers(option: AbilityOption, ability: Ability, numbers: List<AbilityNumber>, onChange: (Ability) -> Unit) {
    if (numbers.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (number in numbers) {
            val value = option.value(ability, number)
            NumberInput(
                number.label, value, { new -> onChange(ability.copy(numbers = if (new == number.default) ability.numbers - number.key else ability.numbers + (number.key to new))) },
                number.slider, number.limits, number.step, hint = number.unit.explain(value), help = number.help,
            )
        }
    }
}
