package com.angelfirela.brawlermaker.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angelfirela.brawlermaker.core.Brawler
import com.angelfirela.brawlermaker.core.BrawlerMakerException
import com.angelfirela.brawlermaker.core.CustomModel
import com.angelfirela.brawlermaker.core.Flight
import com.angelfirela.brawlermaker.core.GameData
import com.angelfirela.brawlermaker.core.Limits
import com.angelfirela.brawlermaker.core.ModelPack
import com.angelfirela.brawlermaker.core.Move
import com.angelfirela.brawlermaker.core.Rarity
import com.angelfirela.brawlermaker.core.Skill
import com.angelfirela.brawlermaker.core.SkillStyle
import com.angelfirela.brawlermaker.core.SkinOption
import com.angelfirela.brawlermaker.core.rangeInTiles
import com.angelfirela.brawlermaker.core.speedInTilesPerSecond
import com.angelfirela.brawlermaker.core.Ability
import com.angelfirela.brawlermaker.core.AreaKind
import com.angelfirela.brawlermaker.core.NumberUnit
import com.angelfirela.brawlermaker.core.flight
import androidx.compose.ui.unit.Dp
import com.angelfirela.brawlermaker.core.spreadDegrees
import com.angelfirela.brawlermaker.core.usesProjectileCount
import com.angelfirela.brawlermaker.ui.res.Res
import com.angelfirela.brawlermaker.ui.res.stat_attack
import com.angelfirela.brawlermaker.ui.res.stat_health
import com.angelfirela.brawlermaker.ui.res.stat_super
import com.angelfirela.brawlermaker.ui.res.stat_utility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal val smallPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

@Composable
fun EditorScreen(state: AppState) {
    val game = state.data ?: return
    val brawler = state.draft ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 860.dp
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            StepTabs(state)
            Row(
                Modifier.weight(1f).widthIn(max = 1120.dp).fillMaxWidth().padding(horizontal = if (wide) 16.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (wide) PreviewCard(state, brawler, game, Modifier.width(300.dp).padding(top = 8.dp))
                AnimatedContent(
                    state.step, Modifier.weight(1f).fillMaxHeight(),
                    transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(220)) { it / 8 * direction } + fadeIn(tween(180)))
                            .togetherWith(slideOutHorizontally(tween(220)) { -it / 8 * direction } + fadeOut(tween(110)))
                    },
                ) { step ->
                    // Each step has its own scroll position, so it always starts at the top.
                    val scroll = rememberScrollState()
                    Box(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 8.dp, bottom = 8.dp, end = scrollbarSpace),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            when (step) {
                                Step.BASICS -> Basics(state, brawler)
                                Step.LOOK -> Look(state, brawler, game)
                                Step.ATTACK -> SkillEditor(state, brawler.attack, false, brawler, game) { state.update { copy(attack = it) } }
                                Step.SUPER -> {
                                    SkillEditor(state, brawler.superSkill, true, brawler, game) { state.update { copy(superSkill = it) } }
                                    SuperCharge(state, brawler, game)
                                }
                                Step.POWERS -> Powers(state, brawler, game)
                                Step.REVIEW -> Review(state, brawler, game, showCard = !wide)
                            }
                        }
                        EdgeScrollbar(scroll)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Palette.panel).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            ) {
                BrawlButton(if (state.step == Step.BASICS) "Cancel" else "Back", state::back, color = Palette.grey)
                if (state.step != Step.REVIEW) BrawlButton("Next", { state.step = Step.entries[state.step.ordinal + 1] }, color = Palette.yellow)
                else BrawlButton("Save brawler", state::saveDraft, color = Palette.green, enabled = brawler.name.isNotBlank())
            }
        }
    }
}

@Composable
private fun StepTabs(state: AppState) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        for (step in Step.entries) {
            val active = step == state.step
            val shape = remember { Slanted(6.dp) }
            val feel = rememberFeel()
            val color by animateColorAsState(if (active) Palette.yellow else Palette.panelLight, tween(150))
            Box(
                feel.motion.clip(shape).background(if (feel.showRing) Color.White else Palette.ink).padding(2.5.dp).clip(shape)
                    .background(color).then(feel.glow)
                    .selectable(active, feel.interaction, null, role = Role.Tab) { state.step = step }
                    .padding(horizontal = 13.dp, vertical = 8.dp),
            ) { Title(step.label, size = 14.sp) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Basics(state: AppState, brawler: Brawler) {
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Who are they?")
        TextInput("Name", brawler.name, { state.update { copy(name = it) } }, "Time Master", Limits.NAME_LENGTH)
        TextInput("Class", brawler.title, { state.update { copy(title = it) } }, "Fighter, Sharpshooter, Support...", Limits.TITLE_LENGTH)
        TextInput("Description", brawler.description, { state.update { copy(description = it) } }, "What's their story?", Limits.TEXT_LENGTH, multiline = true)
    }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Rarity")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (rarity in Rarity.entries) {
                val active = rarity == brawler.rarity
                val shape = RoundedCornerShape(8.dp)
                val feel = rememberFeel()
                Box(
                    feel.motion.clip(shape).background(rarity.color).then(feel.glow).border(3.dp, feel.outline(if (active) Color.White else Palette.ink), shape)
                        .selectable(active, feel.interaction, null, role = Role.RadioButton) { state.update { copy(rarity = rarity) } }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                ) { Title(rarity.label, size = 16.sp) }
            }
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Stats")
        NumberInput(
            "Health", brawler.health, { state.update { copy(health = it) } }, 1000..10000, Limits.health, 100, icon = Res.drawable.stat_health,
        )
        NumberInput(
            "Speed", brawler.speed, { state.update { copy(speed = it) } }, 300..1500, Limits.speed, 10, icon = Res.drawable.stat_utility,
            hint = "${oneDecimal(speedInTilesPerSecond(brawler.speed))} tiles/s",
        )
        Body("Most brawlers have a speed of 720. Fast ones like Crow have 820.", size = 13.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Look(state: AppState, brawler: Brawler, game: GameData) {
    var picker by remember { mutableStateOf<String?>(null) }
    val model = game.skin(brawler.model)
    val mixed = brawler.customTexture != null || brawler.texture != brawler.model
    val imported by produceState<Result<CustomModel>?>(null, brawler.customModel) {
        value = null
        value = brawler.customModel?.let { name ->
            withContext(Dispatchers.Default) {
                runCatching { CustomModel.open(state.library.readTexture(name) ?: throw BrawlerMakerException("The imported model is missing. Import it again.")) }
            }
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("3D model")
        ModelPreview(state, brawler, imported?.getOrNull())
        val custom = brawler.customModel != null
        if (custom) ChoiceRow("Model", brawler.customModelName ?: "Imported model", null, null, brawler.rarity.color, { picker = "model" }) {
            LoadedPortrait(imported, 52.dp, brawler.rarity.color) { imported?.getOrNull()?.let { state.pictures?.load(it) } }
        }
        ChoiceRow(
            if (custom) "Sounds like" else "Skin", model?.label ?: brawler.model,
            model?.hero?.let { if (custom) "Voice, footsteps and effects" else "Moves and sounds like ${it.name}" },
            model?.hero?.icon, brawler.rarity.color, { picker = if (custom) "sounds" else "model" },
        ) { SkinPortrait(state.pictures, model, model, 52.dp, brawler.rarity.color) }
        NumberInput("Size", brawler.size, { state.update { copy(size = it) } }, 50..300, Limits.size, 2, hint = "${(brawler.size / 1.16f).roundToInt()}%")
    }
    ImportedModel(state, brawler, game, imported)
    if (brawler.customModel != null || model?.isProp == true) MoveSwitches(state, brawler)
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Portrait")
        val possible = remember(game) { game.takesCustomPortraits }
        val hero = game.hero(brawler.portrait)
        val own = brawler.customPortrait != null && possible
        ChoiceRow(
            "Icon in menus", if (own) "Your own portrait" else hero?.name ?: brawler.portrait, null, hero?.icon, brawler.rarity.color, { picker = "portrait" },
        ) { BrawlerPortrait(state, brawler, 52.dp) }
        if (possible) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BrawlButton("Import picture", state::importPortrait, size = 14.sp, padding = smallPadding)
            BrawlButton(
                "Use the 3D model", { state.portraitFromModel(imported?.getOrNull()) }, size = 14.sp, padding = smallPadding,
                enabled = brawler.customModel == null || imported?.isSuccess == true,
            )
            if (own) BrawlButton("Reset", { state.update { copy(customPortrait = null) } }, color = Palette.red, size = 14.sp, padding = smallPadding)
        }
        Body(
            if (possible) "Pictures with a clear background look the most like the game's own." else "Your own portraits need a full v29 game, not just its CSV files.",
            size = 13.sp,
        )
    }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Texture")
        Body(
            when {
                brawler.customTexture != null -> "Using your imported ${brawler.customTexture!!.substringAfterLast('.').uppercase()} file."
                brawler.customModel != null -> "Using the textures that came with your model."
                mixed -> "Using the texture of ${game.skin(brawler.texture)?.label ?: brawler.texture}."
                else -> "Using the skin's own texture. A different one only looks right if it was made for the same model."
            }, size = 14.sp,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // A skin's texture never fits a model from outside the game.
            if (brawler.customModel == null) BrawlButton("From another skin", { picker = "texture" }, size = 14.sp, padding = smallPadding)
            BrawlButton("Import file", state::importTexture, size = 14.sp, padding = smallPadding)
            if (brawler.customTexture != null || brawler.customModel == null && mixed) {
                BrawlButton("Reset", { state.update { copy(texture = this.model, customTexture = null) } }, color = Palette.red, size = 14.sp, padding = smallPadding)
            }
        }
    }
    when (picker) {
        "sounds" -> SkinPicker("Choose who they sound like", state.pictures, game, brawler.model, null, { picker = null }) {
            state.update { copy(model = it.id, texture = it.id) }
        }
        "model" -> ModelPicker(state, brawler, game, { picker = null }) { skin ->
            state.update {
                val hero = skin.hero
                val own = customModel != null
                copy(
                    model = skin.id, customModel = null, customModelName = null, stillMoves = emptySet(),
                    customTexture = if (own) null else customTexture,
                    // Newer brawlers come with a size of their own, which wouldn't fit a skin.
                    size = if (own) (hero ?: game.defaultHero).size else size,
                    texture = if (mixed && !own) texture else skin.id,
                    // Keep the portrait in step with the model until the user picks one of their own.
                    portrait = if (hero != null && portrait == model?.hero?.id) hero.id else portrait,
                )
            }
        }
        "texture" -> SkinPicker("Choose a texture", state.pictures, game, brawler.texture, model, { picker = null }) {
            state.update { copy(texture = it.id, customTexture = null) }
        }
        "portrait" -> PickerDialog(
            "Choose a portrait", remember(game) { game.heroes.map { Choice(it.id, it.name, null, it.icon) } }, brawler.portrait,
            { state.update { copy(portrait = it, customPortrait = null) }; picker = null }, { picker = null },
        )
    }
}

/** The skins of the game, and the newer brawlers when the game can use them. */
@Composable
private fun ModelPicker(state: AppState, brawler: Brawler, game: GameData, onDismiss: () -> Unit, onPick: (SkinOption) -> Unit) {
    val pack = state.pack
    val possible = remember(game) { game.takesCustomModels } && (pack != null || state.canDownloadPack)
    val own = skinChoices(game, state.pictures, null)
    val newer = remember(pack, state.pictures) {
        pack?.models.orEmpty().map { model ->
            Choice(PACK + model.id, model.name, "Newer brawler", null, { size -> LoadedPortrait(model, size) { state.pictures?.load(pack!!, model.id) } }, group = 1)
        }
    }
    val selected = if (brawler.customModel == null) brawler.model else newer.firstOrNull { it.label == brawler.customModelName }?.id
    PickerDialog(
        "Choose a model", if (possible) own + newer else own, selected,
        { id ->
            if (id.startsWith(PACK)) pack?.models?.firstOrNull { PACK + it.id == id }?.let(state::usePackModel) else game.skin(id)?.let(onPick)
            onDismiss()
        },
        onDismiss, groups = if (possible) listOf("From this game", "Newer brawlers") else emptyList(),
    ) { group, found -> if (possible && (group == 1 || group == -1 && !found)) NewerBrawlers(state, searching = group == -1) }
}

private const val PACK = "newer:"

/** Getting the optional download, or again when it has been updated. */
@Composable
private fun NewerBrawlers(state: AppState, searching: Boolean) {
    val progress = state.packProgress
    when {
        progress != null -> {
            Body("Downloading the newer brawlers", size = 14.sp)
            ProgressBar(progress.takeIf { it >= 0 })
            BrawlButton("Cancel", state::cancelPack, color = Palette.red, size = 14.sp, padding = smallPadding)
        }
        state.pack == null -> {
            Body(
                if (searching) "Brawlers that came after v29 are an optional download (${ModelPack.SIZE_LABEL})."
                else "Get the looks and animations of brawlers that came after v29. It's an optional download (${ModelPack.SIZE_LABEL}). They still use attacks and supers from this game.",
                size = 14.sp,
            )
            BrawlButton("Download", state::downloadPack, color = Palette.green, size = 14.sp, padding = smallPadding)
        }
        !searching && state.canDownloadPack -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Body("These are only looks. Their attacks still come from this game.", Modifier.weight(1f), size = 13.sp)
            BrawlButton("Update", state::downloadPack, color = Palette.grey, size = 13.sp, padding = smallPadding)
        }
    }
}

/** Bringing a `.glb`, and everything that's good to know about the one that was brought. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportedModel(state: AppState, brawler: Brawler, game: GameData, imported: Result<CustomModel>?) {
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Your own model")
        val possible = remember(game) { game.takesCustomModels }
        if (brawler.customModel == null) {
            Body(
                if (possible) "Use any .glb file, for example from Blender. Animations named Idle, Walk, Attack, Super, Win and Lose are used, and the app makes up the missing ones."
                else "This needs a full game, not just its CSV files.",
                size = 14.sp,
            )
        } else {
            Title(brawler.customModelName ?: "Imported model", size = 16.sp)
            if (!possible) Body("This game can't use it. Imported models need a full game, not just its CSV files.", color = Palette.warning, size = 14.sp)
            imported?.onSuccess { model ->
                val report = model.report
                Body("${report.triangles} triangles, ${report.bones} ${if (report.bones == 1) "bone" else "bones"}", size = 13.sp)
                val own = report.moves.filterValues { it != null }.keys
                Body(
                    if (own.isEmpty()) "It has no animations the app recognizes, so it moves as one piece."
                    else if (own.size == report.moves.size) "It has all the animations a brawler needs."
                    else "Its own animations: ${own.joinToString { it.label }}. The app makes up the rest.", size = 13.sp,
                )
                report.warnings.forEach { Body(it, color = Palette.warning, size = 14.sp) }
            }?.onFailure { Body(it.message ?: "The model can't be read. Import it again.", color = Palette.warning, size = 14.sp) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BrawlButton(
                when { state.importingModel -> "Reading..."; brawler.customModel == null -> "Import .glb"; else -> "Replace" },
                state::importModel, size = 14.sp, padding = smallPadding, enabled = possible && !state.importingModel,
            )
            if (brawler.customModel != null) {
                BrawlButton("Remove", { state.update { copy(customModel = null, customModelName = null, customTexture = null, stillMoves = emptySet()) } }, color = Palette.red, size = 14.sp, padding = smallPadding)
            }
        }
    }
}

/** Turning off moves that look wrong, like a walk that makes a tank waddle. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoveSwitches(state: AppState, brawler: Brawler) {
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Animations")
        Body("Turn off the ones that look wrong on this model. It keeps still instead.", size = 14.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (moves in Move.switches) {
                val label = moves.first().label
                Switch(label, moves.none { it in brawler.stillMoves }, { state.update { copy(stillMoves = if (it) stillMoves - moves else stillMoves + moves) } }, "$label off")
            }
        }
        if (brawler.stillMoves.isEmpty()) BrawlButton("All off", { state.update { copy(stillMoves = Move.entries.toSet()) } }, color = Palette.grey, size = 13.sp, padding = smallPadding)
        else BrawlButton("All on", { state.update { copy(stillMoves = emptySet()) } }, color = Palette.grey, size = 13.sp, padding = smallPadding)
    }
}

/** With [wornBy], every choice is shown on that model instead of its own. */
@Composable
private fun SkinPicker(
    title: String, pictures: Pictures?, game: GameData, selected: String, wornBy: SkinOption?, onDismiss: () -> Unit, onPick: (SkinOption) -> Unit,
) {
    PickerDialog(title, skinChoices(game, pictures, wornBy), selected, { id -> game.skin(id)?.let(onPick); onDismiss() }, onDismiss)
}

@Composable
private fun skinChoices(game: GameData, pictures: Pictures?, wornBy: SkinOption?): List<Choice> = remember(game, pictures, wornBy) {
    game.skins.sortedBy { skin -> game.heroes.indexOf(skin.hero).let { if (it < 0) Int.MAX_VALUE else it } }
        .map { skin -> Choice(skin.id, skin.label, skin.hero?.name ?: "Pets and others", skin.hero?.icon, { SkinPortrait(pictures, wornBy ?: skin, skin, it) }) }
}

@Composable
private fun SkillEditor(state: AppState, skill: Skill, isSuper: Boolean, brawler: Brawler, game: GameData, onChange: (Skill) -> Unit) {
    var picker by remember { mutableStateOf<String?>(null) }
    val style = game.style(skill.style)
    val word = if (isSuper) "super" else "attack"
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle(if (isSuper) "Super" else "Main attack")
        ChoiceRow("Works like", style?.label ?: skill.style, style?.summary, style?.hero?.icon, brawler.rarity.color, { picker = "style" }) {
            StylePortrait(state, game, style, 52.dp, brawler.rarity.color)
        }
        if (style?.firesProjectiles == true) {
            val projectile = game.projectile(skill.projectile ?: style.projectile)
            ChoiceRow(
                "Projectile", projectile?.label ?: skill.projectile.orEmpty(), if (skill.projectile == null) "The $word's own" else null,
                projectile?.hero?.icon, brawler.rarity.color, { picker = "projectile" },
            )
            AttackPreview(skill, style, skill.shot?.flight ?: projectile?.flight ?: Flight.DEFAULT, brawler.rarity.color) { BrawlerPortrait(state, brawler, 44.dp, it) }
        } else Body("This one doesn't fire normal projectiles, so there's less to change.", size = 13.sp)
    }
    if (style?.firesProjectiles == true) ShotMaker(skill, style, brawler, game, onChange)
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Name")
        TextInput("Name", skill.name, { onChange(skill.copy(name = it)) }, if (isSuper) "Infinite Bouncing" else "Time Disease", Limits.NAME_LENGTH)
        TextInput("Description", skill.description, { onChange(skill.copy(description = it)) }, "What does it do?", Limits.TEXT_LENGTH, multiline = true)
    }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Numbers")
        if (style?.onlyStuns == true) Body("${style.label} stuns enemies instead of hurting them.", size = 14.sp)
        else NumberInput(
            "Damage", skill.damage, { onChange(skill.copy(damage = it)) }, 0..5000, Limits.damage, 20,
            icon = if (isSuper) Res.drawable.stat_super else Res.drawable.stat_attack, hint = if (skill.damage == 0 && style?.damageForZero != null) "the usual ${style.damageForZero}" else if (style != null && (style.volleys > 1 || skill.projectiles > 1 && style.usesProjectileCount)) "per projectile" else null,
        )
        val area = style?.areaRadius
        if (area != null) NumberInput(
            "Area size", skill.areaRadius ?: area, { size -> onChange(skill.copy(areaRadius = size.takeIf { it != area })) }, 100..2500, AreaKind.sizes, 50,
            hint = NumberUnit.DISTANCE.explain(skill.areaRadius ?: area), help = "How far around the brawler it reaches. 300 is one tile.",
        )
        NumberInput("Range", skill.range, { onChange(skill.copy(range = it)) }, 1..60, Limits.range, 1, hint = "${oneDecimal(rangeInTiles(skill.range))} tiles")
        if (style?.firesProjectiles == true) {
            if (style.usesProjectileCount) NumberInput(
                "Projectiles", skill.projectiles, { onChange(skill.copy(projectiles = it)) }, Limits.projectiles, Limits.projectiles, 1,
                hint = if (style.volleys > 1) "in each of ${style.volleys} shots" else "at once",
            )
            else Body("${style.label} always fires ${style.volleys} projectiles, one after the other.", size = 13.sp)
            NumberInput("Spread", skill.spread, { onChange(skill.copy(spread = it)) }, 0..359, Limits.spread, 5, hint = "${spreadDegrees(skill.spread).roundToInt()}° to each side")
        }
        if (!isSuper) {
            NumberInput("Reload", skill.reloadMs, { onChange(skill.copy(reloadMs = it)) }, 100..4900, Limits.reloadMs, 50, hint = "${oneDecimal(skill.reloadMs / 1000f)} s per ammo")
            NumberInput("Ammo", skill.ammo, { onChange(skill.copy(ammo = it)) }, Limits.ammo, Limits.ammo, 1)
        }
    }
    when (picker) {
        "style" -> PickerDialog(
            "Choose how it works", remember(game, isSuper) {
                game.stylesFor(isSuper).map { Choice(it.id, it.label, it.summary, it.hero.icon, { size -> StylePortrait(state, game, it, size) }, group = if (it.isBoss) 1 else 0) }
            }, skill.style,
            { id ->
                // A projectile that was made here goes with the new style if it fires one.
                game.style(id)?.let { onChange(game.skillFrom(it, skill.name, skill.description).copy(shot = skill.shot.takeIf { _ -> it.firesProjectiles })) }
                picker = null
            },
            { picker = null }, groups = if (game.styles.any { it.isBoss }) listOf("Brawlers", "Bosses") else emptyList(),
        )
        "projectile" -> PickerDialog(
            "Choose a projectile", remember(game) { game.projectiles.map { Choice(it.id, it.label, it.hero?.name ?: "Other", it.hero?.icon) } },
            skill.projectile ?: style?.projectile,
            { id -> onChange(skill.copy(projectile = id.takeIf { it != style?.projectile })); picker = null }, { picker = null },
        )
    }
}

/** Who a style belongs to. The game has no icons for its bosses, so those are drawn from their model. */
@Composable
private fun StylePortrait(state: AppState, game: GameData, style: SkillStyle?, size: Dp, color: Color = Palette.panelLight) {
    if (style?.isBoss == true) game.skin(style.hero.defaultSkin).let { SkinPortrait(state.pictures, it, it, size, color) }
    else Portrait(style?.hero?.icon, size, color)
}

@Composable
private fun SuperCharge(state: AppState, brawler: Brawler, game: GameData) {
    val (attack, own) = game.usualCharge(brawler)
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Charging the super")
        NumberInput(
            "From the attack", brawler.attackCharge ?: attack, { value -> state.update { copy(attackCharge = value.takeIf { it != attack }) } }, 0..300, Limits.charge, 5, hint = "%",
            help = "How fast hits of the main attack charge the super. Most brawlers have about 100. The game never charges the super at all when this is 0.",
        )
        NumberInput(
            "From the super", brawler.superCharge ?: own, { value -> state.update { copy(superCharge = value.takeIf { it != own }) } }, 0..300, Limits.charge, 5, hint = "%",
            help = "How fast hits of the super charge the next one. Most brawlers have about 100. 0 means the super never recharges itself.",
        )
        if ((brawler.attackCharge ?: attack) == 0) Body("With 0 from the attack, this brawler never gets a super.", color = Palette.warning, size = 14.sp)
    }
}

@Composable
private fun Review(state: AppState, brawler: Brawler, game: GameData, showCard: Boolean) {
    if (showCard) PreviewCard(state, brawler, game, Modifier.fillMaxWidth())
    val problems = game.problems(brawler)
    if (problems.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Before you save")
        problems.forEach { Body(it, color = Palette.warning, size = 15.sp) }
    }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Summary")
        Line("Class", brawler.title.ifBlank { "Custom brawler" })
        Line("Description", brawler.description.ifBlank { "None" })
        Line("Model", if (brawler.customModel != null) brawler.customModelName ?: "Imported" else game.skin(brawler.model)?.label ?: brawler.model)
        fun names(abilities: List<Ability>) = abilities.joinToString { it.name.ifBlank { game.ability(it.source)?.label ?: it.source } }
        game.starPowersOf(brawler).takeIf { it.isNotEmpty() }?.let { Line("Star power", names(it)) }
        game.gadgetsOf(brawler).takeIf { it.isNotEmpty() }?.let { Line("Gadget", names(it)) }
    }
    for ((label, skill) in listOf("Attack" to brawler.attack, "Super" to brawler.superSkill)) Panel(Modifier.fillMaxWidth()) {
        SectionTitle(skill.name.ifBlank { label })
        val style = game.style(skill.style)
        Line("Works like", style?.label ?: skill.style)
        if (skill.projectile != null && style?.firesProjectiles == true) Line("Projectile", game.projectile(skill.projectile!!)?.label ?: skill.projectile!!)
        if (skill.shot != null && style?.firesProjectiles == true) Line("Changes", "Your own projectile")
        if (style?.onlyStuns != true) Line("Damage", style.hits(skill).let { hits -> if (hits > 1) "${skill.damage} × $hits" else "${skill.damage}" })
        Line("Range", "${oneDecimal(rangeInTiles(skill.range))} tiles")
        if (label == "Attack") Line("Reload", "${oneDecimal(skill.reloadMs / 1000f)} s, ${skill.ammo} ammo")
    }
}

/** How many projectiles one use fires in total. */
private fun SkillStyle?.hits(skill: Skill): Int = when {
    this == null || !firesProjectiles -> 1
    usesProjectileCount -> skill.projectiles * volleys
    else -> volleys
}

@Composable
internal fun Line(label: String, value: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Body(label, Modifier.width(96.dp), size = 14.sp)
    Body(value, Modifier.weight(1f), color = Color.White, size = 14.sp)
}

@Composable
fun PreviewCard(state: AppState, brawler: Brawler, game: GameData, modifier: Modifier = Modifier) {
    Panel(modifier) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BrawlerPortrait(state, brawler, 150.dp)
            Title(brawler.name.ifBlank { "New brawler" }, size = 26.sp, align = TextAlign.Center, maxLines = 2)
            Title(brawler.rarity.label, size = 16.sp, color = brawler.rarity.color)
            if (brawler.title.isNotBlank()) Body(brawler.title, align = TextAlign.Center)
        }
        Line("Health", "${brawler.health}")
        Line("Speed", "${oneDecimal(speedInTilesPerSecond(brawler.speed))} tiles/s")
        Line("Attack", game.style(brawler.attack.style)?.label.orEmpty())
        Line("Super", game.style(brawler.superSkill.style)?.label.orEmpty())
    }
}

internal fun oneDecimal(value: Float) = ((value * 10).roundToInt() / 10.0).toString()
