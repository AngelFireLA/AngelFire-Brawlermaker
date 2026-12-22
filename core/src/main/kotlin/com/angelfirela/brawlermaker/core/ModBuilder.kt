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
    private val textures = LinkedHashMap<String, ByteArray>()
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
            putAll(textures)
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
            "IconExportName" to (game.hero(brawler.portrait) ?: game.defaultHero).icon,
        )
        tables.getValue("characters").append(game.defaultHero.row, values)
    }

    private fun addSkin(id: String, brawler: Brawler) {
        val model = game.skin(brawler.model) ?: error("checked by problems()")
        val texture = game.skin(brawler.texture)
        val custom = brawler.customTexture?.let { fileName ->
            val bytes = readTexture(fileName)
                ?: throw BrawlerMakerException("${brawler.name}: the imported texture is missing. Import it again.")
            val gameName = "bm_${id.lowercase()}.${fileName.substringAfterLast('.', "png").lowercase()}"
            textures["sc3d/$gameName"] = bytes
            gameName
        }
        val look = LinkedHashMap<String, String>()
        for (column in TEXTURE_COLUMNS) look[column] = custom ?: texture?.row?.get(column).orEmpty()
        if (custom == null) look["MaterialsFile"] = texture?.row?.get("MaterialsFile").orEmpty()
        // Projectile overrides on the skin would win over the ones chosen for the skills.
        val conf = PROJECTILE_COLUMNS.associateWith { "" } + mapOf("Name" to "${id}Default", "Character" to id)

        val skins = tables.getValue("skins")
        if (game.oldLayout) {
            skins.append(model.row, SHOP_COLUMNS.associateWith { "" } + look + conf)
        } else {
            skins.append(null, look + mapOf("Name" to "${id}Default", "Conf" to "${id}Default"))
            tables.getValue("skin_confs").append(model.conf, conf)
        }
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
