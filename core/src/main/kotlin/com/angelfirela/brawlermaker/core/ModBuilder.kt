package com.angelfirela.brawlermaker.core

import java.text.Normalizer

/**
 * Turns brawlers into changed game files. Nothing touches the disk here: the result maps paths
 * (relative to `assets/`) to new contents, so a failure can never leave a half-made game behind.
 */
class ModBuilder(private val game: GameData, private val readTexture: (String) -> ByteArray?) {
    private val tables = GameData.tables(game.files) - "projectiles"
    /** Tables that are only changed when a brawler needs it. */
    private val extra = LinkedHashMap<String, CsvTable>()
    private val texts = game.files.list("localization")
        .filter { it.endsWith(".csv") }
        .associateWith { CsvTable(game.files.read(it) ?: ByteArray(0)) }
    /** Files the game doesn't have yet: imported textures and rebuilt models. */
    private val added = LinkedHashMap<String, ByteArray>()
    private val props = HashMap<Pair<String, Set<Move>>, Prop>()
    private val icons = LinkedHashMap<String, Picture>()
    private var animations: CsvTable? = null
    private val taken = game.takenNames.toHashSet()
    private var sortOrder = game.nextSortOrder

    fun build(brawlers: List<Brawler>): Map<String, ByteArray> {
        if (brawlers.isEmpty()) throw BrawlerMakerException("There are no brawlers to add.")
        for (brawler in brawlers) {
            game.problems(brawler).firstOrNull()?.let {
                throw BrawlerMakerException("${brawler.name.ifBlank { "Unnamed brawler" }}: $it")
            }
            add(brawler.coerced())
        }
        return buildMap {
            tables.forEach { (name, table) -> put("csv_logic/$name.csv", table.toBytes()) }
            extra.forEach { (name, table) -> put("csv_logic/$name.csv", table.toBytes()) }
            texts.forEach { (path, table) -> put(path, table.toBytes()) }
            animations?.let { put(GameData.ANIMATIONS, it.toBytes()) }
            putAll(added)
            if (icons.isNotEmpty()) putAll(IconSheet.add(game.files, icons))
        }
    }

    private fun add(brawler: Brawler) {
        val id = uniqueId(brawler.name)
        val tid = "TID_" + id.uppercase()
        addTexts(tid, brawler)
        addCards(id, tid, brawler)
        addCharacter(id, tid, brawler)
        addSkin(id, brawler)
        addSkill(id + "Weapon", brawler, brawler.attack, isSuper = false)
        addSkill(id + "Ulti", brawler, brawler.superSkill, isSuper = true)
        game.starPowersOf(brawler).forEachIndexed { i, ability -> addAbility(id, brawler, ability, i, "unique", "_SP") }
        game.gadgetsOf(brawler).forEachIndexed { i, ability -> addAbility(id, brawler, ability, i, "gadget", "_GADGET") }
    }

    /** Adds [row] to a table that most brawlers don't touch, and returns the name of the new row. */
    private fun addRow(table: String, template: CsvRow?, row: Map<String, String>): String {
        val target = extra.getOrPut(table) { CsvTable(game.files.read("csv_logic/$table.csv") ?: error("$table was read before")) }
        target.append(template, row)
        // The game sends the number of a row with 9 bits.
        if (target.size > MAX_ROWS) throw BrawlerMakerException("These brawlers have too many custom projectiles or areas for one game. Leave some of them out.")
        return row.getValue("Name")
    }

    /** The game looks rows up by name, so the id must be plain ASCII and clash with nothing. */
    private fun uniqueId(name: String): String {
        val base = Normalizer.normalize(name, Normalizer.Form.NFD)
            .split(Regex("[^A-Za-z0-9]+"))
            .joinToString("") { word -> word.replaceFirstChar(Char::uppercaseChar) }
            .filter { it.code < 128 }
            .ifEmpty { "CustomBrawler" }
        return generateSequence(1) { it + 1 }
            .map { if (it == 1) base else "$base$it" }
            .first { candidate ->
                val names = listOf("", "Weapon", "Ulti", "Default", "_unlock").map { (candidate + it).lowercase() }
                names.none(taken::contains).also { free -> if (free) taken += names }
            }
    }

    private fun addTexts(tid: String, brawler: Brawler) {
        val entries = listOf(
            tid to brawler.name,
            "${tid}_DESC" to brawler.description,
            "${tid}_SHORT_DESC" to brawler.title.ifBlank { "Custom brawler" },
            "${tid}_WEAPON" to brawler.attack.name.ifBlank { "Attack" },
            "${tid}_WEAPON_DESC" to brawler.attack.description,
            "${tid}_ULTI" to brawler.superSkill.name.ifBlank { "Super" },
            "${tid}_ULTI_DESC" to brawler.superSkill.description,
        )
        // Language files have a single text column; texts_patch.csv has one per language.
        for (table in texts.values) for ((key, text) in entries) {
            table.appendCells(listOf(key) + List(table.columns.size - 1) { gameText(text) })
        }
    }

    private fun addCards(id: String, tid: String, brawler: Brawler) {
        val cards = tables.getValue("cards")
        val reference = game.defaultHero
        fun card(suffix: String) = cards.rows.firstOrNull { it.name == "${reference.id}_$suffix" }
        fun skillCard(style: String, suffix: String) =
            cards.rows.firstOrNull { it["Type"] == "skill" && it["Skill"] == style } ?: card(suffix)

        val own = mapOf("Target" to id, "LockedForChronos" to "", "DynamicRarityStartSeason" to "")
        cards.append(card("unlock"), own + mapOf(
            "Name" to "${id}_unlock", "MetaType" to "0", "Type" to "unlock",
            "Rarity" to brawler.rarity.gameValue, "SortOrder" to "${sortOrder++}",
        ))
        cards.append(card("hp"), own + mapOf("Name" to "${id}_hp"))
        cards.append(skillCard(brawler.attack.style, "abi"), own + mapOf(
            "Name" to "${id}_abi", "MetaType" to "2", "IconExportName" to "attack_icon",
            "Skill" to "${id}Weapon", "TID" to "${tid}_WEAPON",
        ))
        cards.append(skillCard(brawler.superSkill.style, "ulti"), own + mapOf(
            "Name" to "${id}_ulti", "MetaType" to "3", "IconExportName" to "ulti_icon",
            "Skill" to "${id}Ulti", "TID" to "${tid}_ULTI",
        ))
    }

    private fun addAbility(id: String, brawler: Brawler, ability: Ability, index: Int, kind: String, textSuffix: String) {
        val option = game.ability(ability.source) ?: error("checked by problems()")
        val number = if (index == 0) "" else "_${index + 1}"
        val tid = "TID_" + id.uppercase() + textSuffix + (index + 1)
        val values = LinkedHashMap<String, LinkedHashMap<String, String>>()
        for (it in option.numbers) {
            val value = option.value(ability, it)
            if (value != it.default) for (column in it.columns) {
                values.getOrPut(column.substringBefore('.')) { LinkedHashMap() }[column.substringAfter('.')] = "$value"
            }
        }
        val card = linkedMapOf(
            "Name" to "${id}_$kind$number", "Target" to id, "LockedForChronos" to "", "DynamicRarityStartSeason" to "", "TID" to tid,
        )
        if (!game.oldLayout) card["IconExportName"] = menuIcon(option.icon)
        card += values["card"].orEmpty()
        if (option.isGadget) {
            // In a match the game looks for the card with the name of the gadget, and crashes when there is none.
            val name = card.getValue("Name")
            val gadget = linkedMapOf("Name" to name)
            gadget += values["gadget"].orEmpty()
            if (game.neverEnds(option, brawler.attack)) gadget["ActiveTicks"] = "${GameData.NEXT_ATTACK_TICKS}"
            for ((part, column) in listOf("area" to "AreaEffect", "pet" to "PetAreaEffect", "object" to "CustomObject")) values[part]?.let { changed ->
                val area = option.parts.getValue(part)
                changed["Radius"]?.toIntOrNull()?.let { radius ->
                    if (area.int("Radius") > 0) changed["Scale"] = "${(area.int("Scale", 100).toLong() * radius / area.int("Radius")).coerceIn(1, 2000)}"
                }
                gadget[column] = addRow("area_effects", area, mapOf("Name" to "${name}_$part") + changed)
            }
            card["Skill"] = addRow("accessories", option.parts.getValue("gadget"), gadget)
        }
        tables.getValue("cards").append(option.card, card)

        // Every language keeps its own text, unless the user wrote one.
        val source = option.card["TID"]
        for ((path, table) in texts) for ((key, suffix, own) in listOf(Triple(tid, "", ability.name), Triple("${tid}_DESC", "_DESC", ability.description))) {
            val row = textRow(path, source + suffix)
            if (own.isNotBlank()) table.appendCells(listOf(key) + List(table.columns.size - 1) { gameText(own) })
            else if (row != null) {
                val hero = textRow(path, option.hero.row["TID"])
                table.appendCells(listOf(key) + List(table.columns.size - 1) { i ->
                    val old = hero?.cells?.getOrNull(i + 1) ?: option.hero.name
                    AbilityOption.retell(row.cells.getOrElse(i + 1) { "" }, old, gameText(brawler.name))
                })
            }
        }
    }

    private val menuIcons by lazy { IconSheet.names(game.files) }

    /** Star powers that never came out have no picture of their own, so they borrow the first one of that brawler. */
    private fun menuIcon(name: String) = if (menuIcons?.contains(name) != false) name else name.substringBeforeLast('_') + "_1"

    private val textRows = HashMap<String, Map<String, CsvRow>>()
    private fun textRow(path: String, id: String) = textRows.getOrPut(path) { texts.getValue(path).rows.associateBy { it.name } }[id]

    private fun addCharacter(id: String, tid: String, brawler: Brawler) {
        val modelHero = game.skin(brawler.model)?.hero ?: game.defaultHero
        // A boss is far bigger than a brawler, so where its shots come from wouldn't fit.
        val attackHero = game.style(brawler.attack.style)?.takeUnless { it.isBoss }?.hero ?: game.defaultHero
        val (attackCharge, superCharge) = game.usualCharge(brawler)
        val values = LinkedHashMap<String, String>()
        MODEL_COLUMNS.associateWithTo(values) { modelHero.row[it] }
        ATTACK_COLUMNS.associateWithTo(values) { attackHero.row[it] }
        values += mapOf(
            "Name" to id,
            "WeaponSkill" to "${id}Weapon",
            "UltimateSkill" to "${id}Ulti",
            "Speed" to "${brawler.speed}",
            "Hitpoints" to "${brawler.health}",
            "UltiChargeMul" to "${brawler.attackCharge ?: attackCharge}",
            "UltiChargeUltiMul" to "${brawler.superCharge ?: superCharge}",
            "DefaultSkin" to "${id}Default",
            "Scale" to "${brawler.size}",
            "TID" to tid,
            "IconSWF" to "sc/ui.sc",
            "IconExportName" to (icon(id, brawler) ?: (game.hero(brawler.portrait) ?: game.defaultHero).icon),
        )
        tables.getValue("characters").append(game.defaultHero.row, values)
    }

    /** The name of the brawler's own icon, or null when it uses one of the game's. */
    private fun icon(id: String, brawler: Brawler): String? {
        val fileName = brawler.customPortrait?.takeIf { game.takesCustomPortraits } ?: return null
        val picture = readTexture(fileName)?.let(Picture::fromPng)
            ?: throw BrawlerMakerException("${brawler.name}: the imported portrait is missing. Import it again.")
        return "hero_icon_bm_${id.lowercase()}".also { icons[it] = picture }
    }

    private fun addSkin(id: String, brawler: Brawler) {
        val model = game.skin(brawler.model) ?: error("checked by problems()")
        val texture = game.skin(brawler.texture)
        val custom = brawler.customTexture?.let { fileName ->
            val bytes = readTexture(fileName)
                ?: throw BrawlerMakerException("${brawler.name}: the imported texture is missing. Import it again.")
            val gameName = "bm_${id.lowercase()}.${fileName.substringAfterLast('.', "png").lowercase()}"
            added["sc3d/$gameName"] = bytes
            gameName
        }
        val look = LinkedHashMap<String, String>()
        val propTexture = texture?.takeIf { it.isProp }?.let { prop(it, brawler.stillMoves).texture }.orEmpty()
        val own = brawler.customModel?.let { customModel(id, brawler, it) }
        for (column in TEXTURE_COLUMNS) {
            look[column] = custom ?: own?.texture ?: texture?.row?.get(column).orEmpty().ifEmpty { if (column.endsWith("Texture")) propTexture else "" }
        }
        if (custom == null && own == null) look["MaterialsFile"] = texture?.row?.get("MaterialsFile").orEmpty()
        // Projectile overrides on the skin would win over the ones chosen for the skills.
        val conf = PROJECTILE_COLUMNS.associateWith { "" } + (own?.columns ?: movesOf(model, brawler.stillMoves)) + mapOf("Name" to "${id}Default", "Character" to id)

        val skins = tables.getValue("skins")
        if (own != null) {
            // Faces, effects and extra animations of the skin belong to bones an imported model doesn't have.
            val cameras = CAMERA_COLUMNS.associateWith { model.conf[it] }
            if (game.oldLayout) skins.append(null, cameras + look + conf) else {
                skins.append(null, look + mapOf("Name" to "${id}Default", "Conf" to "${id}Default"))
                tables.getValue("skin_confs").append(null, cameras + conf)
            }
        } else if (game.oldLayout) {
            skins.append(model.row, SHOP_COLUMNS.associateWith { "" } + look + conf)
        } else {
            skins.append(null, look + mapOf("Name" to "${id}Default", "Conf" to "${id}Default"))
            tables.getValue("skin_confs").append(model.conf, conf)
        }
    }

    /**
     * What to change in a skin so a brawler can use its model. The game crashes when an animation it wants
     * to show is missing, so every one that Shelly has must be there.
     */
    private fun movesOf(model: SkinOption, still: Set<Move>): Map<String, String> {
        val changes = if (model.isProp) prop(model, still).columns else emptyMap()
        val idle = changes["IdleAnim"] ?: model.conf["IdleAnim"]
        val needed = game.skin(game.defaultHero.defaultSkin)?.conf ?: return changes
        val filled = needed.columns.filter { it.endsWith("Anim") && needed[it].isNotEmpty() && model.conf[it].isEmpty() }
        return filled.associateWith { idle } + changes
    }

    private class Prop(val columns: Map<String, String>, val texture: String?)

    /** Adds the brawler version of a piece of scenery to the game, once for every way it's used. */
    private fun prop(skin: SkinOption, still: Set<Move>): Prop = props.getOrPut(skin.modelPath to still) {
        val variant = if (still.isEmpty()) "" else "_" + Move.entries.joinToString("") { if (it in still) "0" else "1" }
        val name = skin.modelPath.substringAfterLast('/').removeSuffix(".scw") + variant
        val model = try {
            PropModel(game.files.read(skin.modelPath) ?: ByteArray(0))
        } catch (e: RuntimeException) {
            throw BrawlerMakerException("The ${skin.label} model can't be used in this version of the game.", e)
        }
        Prop(addModel("prop_$name", model.model(), model.clips(still)), model.texture)
    }

    private fun customModel(id: String, brawler: Brawler, fileName: String): Prop {
        val packed = readTexture(fileName)
            ?: throw BrawlerMakerException("${brawler.name}: the imported model is missing. Import it again.")
        val built = CustomModel.open(packed).build(brawler.stillMoves)
        val name = "model_${id.lowercase()}"
        added["sc3d/bm_$name.png"] = built.texture
        val columns = addModel(name, built.model, built.clips)
        val idle = columns.getValue("IdleAnim")
        val needed = game.skin(game.defaultHero.defaultSkin)?.conf
        val rest = needed?.columns.orEmpty().filter { it.endsWith("Anim") && needed!![it].isNotEmpty() && it !in columns }
        return Prop(columns + rest.associateWith { idle }, "bm_$name.png")
    }

    /** Adds a model and its animations to the game, and returns the skin columns that make a skin use them. */
    private fun addModel(name: String, model: ByteArray, clips: List<MoveClip>): Map<String, String> {
        val table = animations ?: CsvTable(
            game.files.read(GameData.ANIMATIONS) ?: throw BrawlerMakerException("That model needs ${GameData.ANIMATIONS}, which this game doesn't have.")
        ).also { animations = it }
        added["sc3d/bm_$name.scw"] = model
        val columns = LinkedHashMap<String, String>()
        columns["Model"] = "bm_$name.scw"
        columns["ModelCNOverride"] = ""
        for (clip in clips) {
            val file = "bm_${name}_${clip.move.id.lowercase()}.scw"
            val animation = "Bm_${name}_${clip.move.id}"
            added["sc3d/$file"] = clip.bytes
            table.append(null, mapOf(
                "Name" to animation, "FileName" to file, "StartFrame" to "1", "EndFrame" to "${clip.last}",
                "TransitionInMs" to "100", "TransitionOutMs" to "100", "AutoFadeMs" to (clip.move.fadeMs.takeIf { it > 0 }?.toString() ?: ""),
                "Looping" to if (clip.move.loops) "true" else "", "Priority" to clip.move.priority,
            ))
            clip.move.columns.associateWithTo(columns) { animation }
        }
        return columns
    }

    private fun addSkill(id: String, brawler: Brawler, skill: Skill, isSuper: Boolean) {
        val style = game.style(skill.style) ?: error("checked by problems()")
        val values = linkedMapOf(
            "Name" to id,
            "Damage" to "${skill.damage}",
            "CastingRange" to "${skill.range}",
        )
        // Mortis's longer dash is divided by the range of the dash, and Surge's super has none.
        if (skill.range == 0 && style.row["BehaviorType"] == "Charge" && game.starPowersOf(brawler).any { game.ability(it.source)?.card?.get("Type") == "longer_dash" }) {
            values["CastingRange"] = "1"
        }
        // Attacks reload by themselves; supers are charged by dealing damage.
        if (!isSuper) {
            values["RechargeTime"] = "${skill.reloadMs}"
            values["MaxCharge"] = "${skill.ammo}"
        } else if (!style.isSuper) {
            values["RechargeTime"] = ""
            values["MaxCharge"] = ""
        }
        if (style.isBoss) {
            // Bosses switch skills when they get angry, and don't have to aim for themselves.
            values["SkillCanChange"] = ""
            if (!isSuper) values["CanAutoShoot"] = "true"
        }
        style.area?.let { area ->
            // The game takes the damage from the area, so changing only the skill would do nothing.
            val radius = skill.areaRadius ?: area.int("Radius")
            val changed = buildMap {
                // Brawlers saved before 3.3 have 0 here, because the app didn't know about the area yet.
                if (skill.damage != 0 && skill.damage != area.int("Damage") && area["Damage"].isNotEmpty()) put("Damage", "${skill.damage}")
                if (radius != area.int("Radius")) {
                    put("Radius", "$radius")
                    put("Scale", "${(area.int("Scale", 100).toLong() * radius / area.int("Radius").coerceAtLeast(1)).coerceIn(1, 2000)}")
                }
            }
            if (changed.isNotEmpty()) values["AreaEffectObject"] = addRow("area_effects", area, mapOf("Name" to id + "Area") + changed)
            if (style.row["Damage"].isEmpty()) values["Damage"] = ""
        }
        if (style.firesProjectiles) {
            values["Spread"] = "${skill.spread}"
            values["NumBulletsInOneAttack"] = "${skill.projectiles}"
            if (skill.projectile != null && skill.projectile != style.projectile) {
                values["Projectile"] = skill.projectile
                // Take the muzzle flash and sound that belong to the new projectile when we know them.
                game.styles.firstOrNull { it.projectile == skill.projectile }?.let {
                    values["AttackEffect"] = it.row["AttackEffect"]
                    values["ButtonExportName"] = it.row["ButtonExportName"]
                }
            }
            skill.shot?.let { values["Projectile"] = addShot(id, it, skill.projectile ?: style.projectile) }
        }
        tables.getValue("skills").append(style.row, values)
    }

    /** Adds a projectile with its areas and the ones that follow it, and returns the name of the first. */
    private fun addShot(id: String, shot: CustomShot, look: String): String {
        val rows = game.shots
        val template = game.projectileRow(look)
        fun area(area: CustomArea?, name: String) = area?.let { addRow("area_effects", null, rows.area(it, id + name)) }.orEmpty()
        val impact = area(shot.impact, "Impact")
        val leaves = area(shot.leaves, "Leaves")
        fun add(name: String, shot: CustomShot, next: String, areas: Boolean = true) =
            addRow("projectiles", template, rows.projectile(shot, look, id + name, if (areas) impact else "", if (areas) leaves else "", next))
        if (shot.thrown) return add("Shot", shot, "")
        if (shot.returns) return add("Shot", shot, add("ShotBack", shot.copy(passesWalls = true, homing = 0), "", areas = false))
        // Each one names the next, so the last one comes first.
        return (shot.chains downTo 0).fold("") { next, i -> add(if (i == 0) "Shot" else "Shot${i + 1}", shot, next) }
    }

    private fun gameText(text: String) = text.trim()
        .replace("\r\n", "\n").replace("\n", "\\n")
        .replace('"', '\'')
        .filter { it >= ' ' }

    private companion object {
        const val MAX_ROWS = 512
        val TEXTURE_COLUMNS = listOf("BlueTexture", "RedTexture", "BlueSpecular", "RedSpecular")
        val PROJECTILE_COLUMNS = listOf(
            "MainAttackProjectile", "SecondaryProjectile", "UltiProjectile", "AutoAttackProjectile",
            "ProjectileForShockyStarPower", "IncendiaryStarPowerAreaEffect",
        )

        val CAMERA_COLUMNS = listOf("PortraitCameraFile", "IntroCameraFile")

        /** What a skin costs, is called and changes about pets. A brawler's default skin has none of that. */
        val SHOP_COLUMNS = listOf("ObtainType", "PetSkin", "CostGems", "Priority", "TID")

        /** Camera framing, voice and effects that have to match the 3D model. */
        val MODEL_COLUMNS = listOf(
            "ItemName", "TakeDamageEffect", "DeathEffect", "MoveEffect",
            "KillCelebrationSoundVO", "InLeadCelebrationSoundVO", "StartSoundVO", "UseUltiSoundVO",
            "TakeDamageSoundVO", "DeathSoundVO", "AttackSoundVO",
            "HeroScreenScale", "FitToBoxScale", "EndScreenScale", "GatchaScreenScale", "HomeScreenScale",
            "HeroScreenXOffset", "HeroScreenZOffset", "HeroScreenEmoteX", "HeroScreenEmoteY",
            "Homeworld", "FootstepClip", "DifferentFootstepOffset", "FootstepIntervalMS",
        )

        /** How the character behaves when shooting. */
        val ATTACK_COLUMNS = listOf(
            "ReloadEffect", "OutOfAmmoEffect", "DryFireEffect",
            "AttackStartEffectOffset", "TwoWeaponAttackEffectOffset", "ProjectileStartZ",
            "StopMovementAfterMS", "WaitMS", "ForceAttackAnimationToEnd", "RecoilAmount",
        )
    }
}
