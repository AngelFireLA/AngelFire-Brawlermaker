package com.angelfirela.brawlermaker.core

import java.text.Normalizer

/**
 * Turns brawlers into changed game files. Nothing touches the disk here: the result maps paths
 * (relative to `assets/`) to new contents, so a failure can never leave a half-made game behind.
 */
class ModBuilder(private val game: GameData, private val readTexture: (String) -> ByteArray?) {
    private val tables = GameData.tables(game.files) - "projectiles"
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
        addSkill(id + "Weapon", brawler.attack, isSuper = false)
        addSkill(id + "Ulti", brawler.superSkill, isSuper = true)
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
        game.starPowerFor(brawler)?.let { cards.append(it.row, own + mapOf("Name" to "${id}_unique")) }
    }

    private fun addCharacter(id: String, tid: String, brawler: Brawler) {
        val modelHero = game.skin(brawler.model)?.hero ?: game.defaultHero
        val attackHero = game.style(brawler.attack.style)?.hero ?: game.defaultHero
        val superHero = game.style(brawler.superSkill.style)?.hero ?: game.defaultHero
        val values = LinkedHashMap<String, String>()
        MODEL_COLUMNS.associateWithTo(values) { modelHero.row[it] }
        ATTACK_COLUMNS.associateWithTo(values) { attackHero.row[it] }
        values += mapOf(
            "Name" to id,
            "WeaponSkill" to "${id}Weapon",
            "UltimateSkill" to "${id}Ulti",
            "Speed" to "${brawler.speed}",
            "Hitpoints" to "${brawler.health}",
            "UltiChargeUltiMul" to superHero.row["UltiChargeUltiMul"],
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

    private fun addSkill(id: String, skill: Skill, isSuper: Boolean) {
        val style = game.style(skill.style) ?: error("checked by problems()")
        val values = linkedMapOf(
            "Name" to id,
            "Damage" to "${skill.damage}",
            "CastingRange" to "${skill.range}",
        )
        // Attacks reload by themselves; supers are charged by dealing damage.
        if (!isSuper) {
            values["RechargeTime"] = "${skill.reloadMs}"
            values["MaxCharge"] = "${skill.ammo}"
        } else if (!style.isSuper) {
            values["RechargeTime"] = ""
            values["MaxCharge"] = ""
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
        }
        tables.getValue("skills").append(style.row, values)
    }

    private fun gameText(text: String) = text.trim()
        .replace("\r\n", "\n").replace("\n", "\\n")
        .replace('"', '\'')
        .filter { it >= ' ' }

    private companion object {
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
            "UltiChargeMul", "ReloadEffect", "OutOfAmmoEffect", "DryFireEffect",
            "AttackStartEffectOffset", "TwoWeaponAttackEffectOffset", "ProjectileStartZ",
            "StopMovementAfterMS", "WaitMS", "ForceAttackAnimationToEnd", "RecoilAmount",
        )
    }
}
