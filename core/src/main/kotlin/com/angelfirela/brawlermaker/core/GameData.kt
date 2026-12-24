package com.angelfirela.brawlermaker.core

/** A playable character found in the base game. */
class Hero(
    val id: String,
    val name: String,
    /** e.g. `hero_icon_shelly`. */
    val icon: String,
    val weapon: String,
    val ulti: String,
    val defaultSkin: String,
    internal val row: CsvRow,
) {
    val size: Int get() = row.int("Scale", 116)
}

/** An existing attack or super that a new one can be modelled on. */
class SkillStyle(
    val id: String,
    val label: String,
    val hero: Hero,
    val isSuper: Boolean,
    val projectile: String,
    val damage: Int,
    val range: Int,
    val spread: Int,
    val projectiles: Int,
    val reloadMs: Int,
    val ammo: Int,
    /** True for plain shots. Dashes, shields, summons and so on ignore projectile settings. */
    val firesProjectiles: Boolean,
    /** Shots fired one after another by a single press, and the delay between them. */
    val volleys: Int,
    val volleyDelayMs: Int,
    /** The game's number for how the shots are spread out, 0 for a plain fan. See [shotsOf]. */
    val pattern: Int,
    /** How far each gun is from the middle when shots alternate between two, or 0. */
    val twoGunsOffset: Int,
    /** The area it hits in when it has one instead of projectiles, like Jacky's attack. */
    internal val area: CsvRow?,
    /** Whether a boss uses it and not a brawler. */
    val isBoss: Boolean,
    val summary: String,
    internal val row: CsvRow,
) {
    /** Size of its area, 300 to a tile, or null without one. */
    val areaRadius: Int? get() = area?.int("Radius")?.takeIf { it > 0 }

    /** What 0 damage means for a style with an area, or null when it really is 0. */
    val damageForZero: Int? get() = area?.int("Damage")?.takeIf { it > 0 }

    /** The game doesn't deal damage with this kind of area, whatever its table says. */
    val onlyStuns: Boolean get() = area?.get("Type") == "Stun"
}

class SkinOption(val id: String, val label: String, val hero: Hero?, internal val row: CsvRow, internal val conf: CsvRow) {
    /** Scenery like the football has no animations, and has to be rebuilt before a brawler can use it. */
    val isProp: Boolean get() = conf["IdleAnim"].isEmpty()
    internal val modelPath get() = "sc3d/" + conf["Model"].substringBefore(':')
}

class ProjectileOption(val id: String, val label: String, val hero: Hero?, val flight: Flight)

/** Everything the editor offers, read from the base game itself so it always matches it. */
class GameData private constructor(
    val heroes: List<Hero>,
    val styles: List<SkillStyle>,
    val skins: List<SkinOption>,
    val projectiles: List<ProjectileOption>,
    val starPowers: List<AbilityOption>,
    val gadgets: List<AbilityOption>,
    internal val shots: ShotRows,
    /** Older versions such as v14 describe skins entirely in skins.csv, without skin_confs.csv. */
    val oldLayout: Boolean,
    internal val files: GameFiles,
    internal val takenNames: Set<String>,
    internal val nextSortOrder: Int,
) {
    private val heroById = heroes.associateBy { it.id }
    private val styleById = styles.associateBy { it.id }
    private val skinById = skins.associateBy { it.id }
    private val projectileById = projectiles.associateBy { it.id }
    private val abilityById = (starPowers + gadgets).associateBy { it.id }

    /** How many star powers a brawler can have. Older versions need exactly one. */
    val maxStarPowers: Int get() = if (starPowers.isEmpty()) 0 else if (oldLayout) 1 else Limits.ABILITIES
    val maxGadgets: Int get() = if (gadgets.isEmpty()) 0 else Limits.ABILITIES

    /** What custom areas can do in this game. Empty when it can't have custom projectiles. */
    val areaKinds: List<AreaKind> get() = shots.kinds
    val areaLooks: List<AreaLook> by lazy { shots.looks.map { AreaLook(it, playerName(it, heroes)) } }
    fun newArea(kind: AreaKind): CustomArea? = shots.area(kind)

    // Things a projectile can't do in older versions.
    val projectilesHome: Boolean get() = shots.has("SteerStrength")
    val projectilesReturn: Boolean get() = shots.has("IsBoomerang")
    val projectilesBlockCharge: Boolean get() = shots.has("BlockUltiCharge")

    internal fun projectileRow(id: String): CsvRow = shots.row(id)

    /** The numbers of a projectile, ready to be changed. */
    fun customShot(projectile: String): CustomShot = shots.from(projectile)

    /** Imported models borrow the game's own material, so its 3D files must be there. */
    val takesCustomModels: Boolean by lazy { files.read(CustomModel.MATERIALS_FILE) != null && files.read(ANIMATIONS) != null }

    /** Whether brawlers can have an icon that isn't in the game yet. */
    val takesCustomPortraits: Boolean by lazy { IconSheet.fits(files, defaultHero.icon) }

    fun hero(id: String) = heroById[id]
    fun style(id: String) = styleById[id]
    fun skin(id: String) = skinById[id]
    fun projectile(id: String) = projectileById[id]

    fun ability(id: String): AbilityOption? = abilityById[id]

    /** The star powers [brawler] gets. Games that need one fall back to the one that belongs to the attack. */
    fun starPowersOf(brawler: Brawler): List<Ability> {
        val chosen = brawler.starPowers.ifEmpty { listOfNotNull(brawler.starPower?.takeIf { oldLayout }?.let { Ability(it) }) }
        if (chosen.isNotEmpty() || !oldLayout) return chosen.take(maxStarPowers)
        val hero = style(brawler.attack.style)?.hero
        return listOfNotNull(starPowers.firstOrNull { it.hero == hero } ?: starPowers.firstOrNull()).map { Ability(it.id) }
    }

    /** The gadgets [brawler] gets, which is none in games from before there were any. */
    fun gadgetsOf(brawler: Brawler): List<Ability> = brawler.gadgets.take(maxGadgets)

    /**
     * Whether a gadget for the next attack would stay on for the whole match. The game only switches those off while
     * it fires projectiles, and for Shelly's and Dynamike's only when several are fired at once.
     */
    internal fun neverEnds(gadget: AbilityOption, attack: Skill): Boolean {
        val row = gadget.parts["gadget"]?.takeIf { it["Type"] == "next_attack_change" } ?: return false
        val style = style(attack.style) ?: return false
        if (style.row["BehaviorType"] != "Attack" || style.projectile.isEmpty()) return true
        return row["SubType"] in NEEDS_SEVERAL && !firesSeveral(style, attack)
    }

    private fun firesSeveral(style: SkillStyle, attack: Skill) =
        style.projectile.isNotEmpty() && style.pattern !in ONE_AT_A_TIME && (if (style.firesProjectiles) attack.projectiles else style.projectiles) > 1

    /** What to know about [gadget] with the attack that [brawler] has, or null. */
    fun gadgetWarning(gadget: AbilityOption, brawler: Brawler): String? {
        if (!neverEnds(gadget, brawler.attack)) return null
        val seconds = "It turns off after ${NEXT_ATTACK_TICKS / 20} seconds."
        return when (gadget.parts.getValue("gadget")["SubType"]) {
            "1" -> "Made for attacks that fire several projectiles at once. With this one it only adds range. $seconds"
            "3" -> "Only stuns with attacks that fire several projectiles at once, so it does nothing with this one. $seconds"
            else -> "Made for attacks that fire projectiles, so it may do nothing with this one. $seconds"
        }
    }

    /** How fast the attack and the super of [brawler] charge the super when nothing is chosen, in percent. */
    fun usualCharge(brawler: Brawler): Pair<Int, Int> = charge(brawler.attack, "UltiChargeMul") to charge(brawler.superSkill, "UltiChargeUltiMul")
    // Bosses don't have a super to charge.
    private fun charge(skill: Skill, column: String) = style(skill.style)?.hero?.row?.get(column)?.toIntOrNull()?.takeIf { it > 0 } ?: 100

    /**
     * Styles that make sense in a slot. Plain shots work as either; dashes, summons, shields and so on
     * stay in the slot the game made them for.
     */
    fun stylesFor(isSuper: Boolean) = styles.filter { it.isSuper == isSuper || it.firesProjectiles }

    val defaultHero: Hero get() = heroById["ShotgunGirl"] ?: heroes.first()

    fun skillFrom(style: SkillStyle, name: String, description: String) = Skill(
        name = name,
        description = description,
        style = style.id,
        damage = style.damage,
        range = style.range,
        spread = style.spread,
        projectiles = style.projectiles,
        reloadMs = style.reloadMs,
        ammo = style.ammo,
    ).coerced()

    fun newBrawler(): Brawler {
        val hero = defaultHero
        return Brawler(
            name = "",
            description = "",
            title = "",
            rarity = Rarity.RARE,
            portrait = hero.id,
            health = hero.row.int("Hitpoints", 4000),
            speed = hero.row.int("Speed", 720),
            size = hero.size,
            model = hero.defaultSkin,
            texture = hero.defaultSkin,
            attack = skillFrom(style(hero.weapon) ?: styles.first { !it.isSuper }, "", ""),
            superSkill = skillFrom(style(hero.ulti) ?: styles.first { it.isSuper }, "", ""),
        )
    }

    /** Problems that would make the brawler unusable with this base game. Empty means ready to export. */
    fun problems(brawler: Brawler): List<String> = buildList {
        if (brawler.name.isBlank()) add("Give your brawler a name.")
        if (hero(brawler.portrait) == null) add("The chosen portrait isn't in this base game.")
        if (skin(brawler.model) == null) add("The chosen model isn't in this base game.")
        if (brawler.customTexture == null && skin(brawler.texture) == null) add("The chosen texture isn't in this base game.")
        for ((label, skill) in listOf("attack" to brawler.attack, "super" to brawler.superSkill)) {
            if (style(skill.style) == null) add("The chosen $label style isn't in this base game.")
            if (skill.projectile != null && projectile(skill.projectile) == null) {
                add("The chosen $label projectile isn't in this base game.")
            }
        }
        if (brawler.customModel != null && !takesCustomModels) add("Imported models need a full game, not just its CSV files.")
        for (ability in starPowersOf(brawler)) if (starPowers.none { it.id == ability.source }) add("A chosen star power isn't in this base game.")
        for (ability in gadgetsOf(brawler)) if (gadgets.none { it.id == ability.source }) add("A chosen gadget isn't in this base game.")
        for ((label, skill) in listOf("attack" to brawler.attack, "super" to brawler.superSkill)) {
            val shot = skill.shot?.takeIf { style(skill.style)?.firesProjectiles == true } ?: continue
            val areas = listOfNotNull(shot.impact, shot.leaves)
            if (shot.thrown && areas.isEmpty()) add("The $label throws its projectile over everything, so give it something that happens where it lands.")
            areas.firstOrNull { it.kind !in areaKinds }?.let { add("This base game doesn't have \"${it.kind.label}\" areas, which the $label uses.") }
        }
    }

    companion object {
        internal const val ANIMATIONS = "csv_client/animations.csv"
        private val REQUIRED = mapOf(
            "characters" to listOf("Name", "Type", "WeaponSkill", "UltimateSkill", "DefaultSkin", "TID", "IconExportName"),
            "skills" to listOf("Name", "BehaviorType", "Damage", "Projectile"),
            "cards" to listOf("Name", "Target", "Type", "Skill", "Rarity", "TID", "SortOrder"),
            "skins" to listOf("Name", "Conf", "BlueTexture", "RedTexture"),
            "skin_confs" to listOf("Name", "Character", "Model"),
            "projectiles" to listOf("Name"),
        )
        private val REQUIRED_OLD = REQUIRED - "skin_confs" + ("skins" to listOf("Name", "Character", "Model", "BlueTexture", "RedTexture"))

        /** Freshly parsed copies of every table the app works with. */
        internal fun tables(files: GameFiles): Map<String, CsvTable> =
            (if (hasOldLayout(files)) REQUIRED_OLD else REQUIRED).mapValues { (name, columns) -> table(files, name, columns) }

        private fun hasOldLayout(files: GameFiles) = files.read("csv_logic/skin_confs.csv") == null &&
            files.read("csv_logic/skins.csv")?.let { CsvTable(it).has("Character") } == true

        fun load(files: GameFiles): GameData {
            val tables = tables(files)
            val oldLayout = "skin_confs" !in tables
            val characters = tables.getValue("characters")
            val skills = tables.getValue("skills").rows.associateBy { it.name }
            val confs = tables[if (oldLayout) "skins" else "skin_confs"]!!.rows.associateBy { it.name }
            val texts = files.read("localization/texts.csv")?.let(::CsvTable)?.rows
                ?.associate { it.name to it.cells.getOrElse(1) { "" } }.orEmpty()

            val heroes = characters.rows
                .filter { it["Type"] == "Hero" && !it["Disabled"].equals("true", ignoreCase = true) }
                .map {
                    Hero(
                        id = it.name,
                        name = texts[it["TID"]]?.takeIf(String::isNotBlank) ?: humanize(it.name),
                        icon = it["IconExportName"],
                        weapon = it["WeaponSkill"],
                        ulti = it["UltimateSkill"],
                        defaultSkin = it["DefaultSkin"],
                        row = it,
                    )
                }
            if (heroes.isEmpty()) throw BrawlerMakerException("No brawlers were found in this game's characters.csv.")

            val areaRows = files.read("csv_logic/area_effects.csv")?.let(::CsvTable)?.rows?.associateBy { it.name }.orEmpty()
            val styles = heroes.flatMap { hero ->
                listOf(hero.weapon to false, hero.ulti to true).mapNotNull { (id, isSuper) ->
                    skills[id]?.let { style(it, hero, isSuper, areaRows) }
                }
            }.distinctBy { it.id }

            val bosses = characters.rows.filter { it["Type"].startsWith("Npc_Boss") }.associate { row ->
                row.name to Hero(row.name, BOSSES[row.name] ?: humanize(row.name), "", row["WeaponSkill"], row["UltimateSkill"], row["DefaultSkin"], row)
            }
            val bossStyles = BOSS_SKILLS.mapNotNull { (id, boss) ->
                skills[id]?.let { row -> bosses[boss.first]?.let { style(row, it, isSuper = row["BehaviorType"] != "Attack", areaRows, "${it.name} ${boss.second}") } }
            }

            val heroById = heroes.associateBy { it.id }
            val models = files.list("sc3d").toHashSet()
            val skins = tables.getValue("skins").rows.mapNotNull { row ->
                val conf = confs[row["Conf"].ifEmpty { row.name }] ?: return@mapNotNull null
                val hero = heroById[conf["Character"]]
                // Some default skins still carry the name of a skin they were copied from.
                val label = hero?.name?.takeIf { hero.defaultSkin == row.name }
                    ?: texts[row["TID"]]?.takeIf(String::isNotBlank)
                    ?: humanize(row.name)
                // Rebuilding scenery takes its 3D file, which a ZIP of only CSV files doesn't have. Scenery also has
                // its textures in that file; the few rows that name one are loose pieces of other models.
                SkinOption(row.name, label, hero, row, conf)
                    .takeUnless { it.isProp && (it.modelPath !in models || row["BlueTexture"].isNotEmpty()) }
            }

            val projectileRows = tables.getValue("projectiles").rows.associateBy { it.name }
            fun projectile(id: String, label: String, hero: Hero?): ProjectileOption {
                // The projectiles of skins only say what they look like.
                val row = projectileRows[id]
                return ProjectileOption(id, label, hero, flight(row?.let { projectileRows[it["ParentProjectileForSkin"]] } ?: row, areaRows))
            }
            val owner = HashMap<String, ProjectileOption>()
            for (style in styles + bossStyles) if (style.projectile.isNotEmpty()) {
                owner.getOrPut(style.projectile) { projectile(style.projectile, style.label, style.hero) }
            }
            // Skins can swap the projectile, which is a nice source of recoloured variants.
            for (skin in skins) if (skin.hero != null) {
                for ((column, kind) in listOf("MainAttackProjectile" to "attack", "UltiProjectile" to "super")) {
                    val id = skin.conf[column]
                    if (id.isNotEmpty()) owner.getOrPut(id) { projectile(id, "${skin.label} $kind", skin.hero) }
                }
            }
            val projectiles = tables.getValue("projectiles").rows.map {
                owner[it.name] ?: projectile(it.name, playerName(it.name.removeSuffix("Projectile"), heroes), null)
            }.sortedBy { option -> heroes.indexOf(option.hero).let { if (it < 0) Int.MAX_VALUE else it } }

            val patches = files.read("localization/texts_patch.csv")?.let(::CsvTable)?.let { table ->
                table.rows.associate { it.name to it["EN"] }
            }.orEmpty()
            fun text(id: String) = patches[id]?.takeIf(String::isNotBlank) ?: texts[id]?.takeIf(String::isNotBlank)
            val cards = tables.getValue("cards").rows
            val starPowers = heroes.flatMap { hero ->
                cards.filter { it["MetaType"] == "4" && it["Target"] == hero.id }.mapIndexed { i, card ->
                    Abilities.starPower(card, hero, ::text, card["IconExportName"].ifEmpty { "icon_sp_${hero.row["ItemName"]}_${i + 1}" })
                }
            }
            val gadgetRows = files.read("csv_logic/accessories.csv")?.let(::CsvTable)?.rows?.associateBy { it.name }.orEmpty()
            val gadgets = heroes.flatMap { hero ->
                cards.filter { it["MetaType"] == "5" && it["Target"] == hero.id }.mapNotNull { card ->
                    gadgetRows[card["Skill"]]?.let { Abilities.gadget(card, hero, ::text, it, areaRows) }
                }
            }

            val taken = tables.values.flatMapTo(HashSet()) { t -> t.rows.map { it.name.lowercase() } }
            (gadgetRows.keys + areaRows.keys).mapTo(taken) { it.lowercase() }
            val lastSort = tables.getValue("cards").rows.maxOfOrNull { it.int("SortOrder") } ?: 0
            return GameData(
                heroes, styles + bossStyles, skins, projectiles, starPowers, gadgets, ShotRows(projectileRows, areaRows), oldLayout, files, taken, lastSort + 1,
            )
        }

        private fun table(files: GameFiles, name: String, required: List<String>): CsvTable {
            val bytes = files.read("csv_logic/$name.csv")
                ?: throw BrawlerMakerException("This doesn't look like a Brawl Stars game: csv_logic/$name.csv is missing.")
            val table = CsvTable(bytes)
            val missing = required.filterNot(table::has)
            if (missing.size == required.size) {
                throw BrawlerMakerException(
                    "The game's CSV files are compressed or encrypted. Use a modded/offline APK, not the official one."
                )
            }
            if (missing.isNotEmpty()) {
                throw BrawlerMakerException("This game version isn't supported: $name.csv has no ${missing.joinToString()} column.")
            }
            return table
        }

        private fun flight(row: CsvRow?, areas: Map<String, CsvRow>): Flight {
            if (row == null) return Flight.DEFAULT
            fun flag(column: String) = row[column].equals("true", ignoreCase = true)
            return Flight(
                speed = row.int("Speed", Flight.DEFAULT.speed).coerceAtLeast(1),
                radius = row.int("Radius"),
                thrown = flag("Indirect"),
                constantFlyTime = flag("ConstantFlyTime"),
                minSpreadDistance = row.int("MinDistanceForSpread"),
                areaRadius = areas[row["SpawnAreaEffectObject"]]?.int("Radius") ?: 0,
            )
        }

        private fun style(row: CsvRow, hero: Hero, isSuper: Boolean, areas: Map<String, CsvRow>, bossLabel: String? = null): SkillStyle {
            val projectile = row["Projectile"]
            val area = areas[row["AreaEffectObject"]]
            val plainShot = row["BehaviorType"] == "Attack" && projectile.isNotEmpty() &&
                row["SummonedCharacter"].isEmpty() && row["SpawnedItem"].isEmpty()
            val volleys = row.int("MsBetweenAttacks").let { if (it > 0) row.int("ActiveTime") / it else 1 }.coerceAtLeast(1)
            val summary = when {
                row["SummonedCharacter"].isNotEmpty() -> "Summon"
                row["SpawnedItem"].isNotEmpty() -> "Drops items"
                row["BehaviorType"] == "Charge" -> "Dash or jump"
                row["BehaviorType"] == "Invisibility" -> "Invisibility"
                row["BehaviorType"] == "Shield" -> "Shield"
                row["BehaviorType"] == "AreaBuff" || row["AreaEffectObject"].isNotEmpty() -> "Area effect"
                row["BehaviorType"] == "Ww" -> "Spin"
                projectile.isEmpty() -> "Melee"
                volleys > 1 -> "Burst of $volleys"
                row.int("NumBulletsInOneAttack", 1) > 1 -> "${row["NumBulletsInOneAttack"]} at once"
                else -> "Single shot"
            }
            return SkillStyle(
                id = row.name,
                label = bossLabel ?: "${hero.name} ${if (isSuper) "super" else "attack"}",
                hero = hero,
                isSuper = isSuper,
                projectile = projectile,
                damage = row["Damage"].toIntOrNull() ?: area?.int("Damage") ?: 0,
                range = row.int("CastingRange"),
                spread = row.int("Spread"),
                projectiles = row.int("NumBulletsInOneAttack", 1).coerceAtLeast(1),
                reloadMs = row.int("RechargeTime", 1500),
                ammo = row.int("MaxCharge", 3).coerceAtLeast(1),
                firesProjectiles = plainShot,
                volleys = volleys,
                volleyDelayMs = row.int("MsBetweenAttacks", 100),
                pattern = row.int("AttackPattern"),
                twoGunsOffset = if (row["TwoGuns"].equals("true", ignoreCase = true)) hero.row.int("TwoWeaponAttackEffectOffset") else 0,
                area = area.takeIf { projectile.isEmpty() },
                isBoss = bossLabel != null,
                summary = summary,
                row = row,
            )
        }

        /** `TntDudeUltiExplosion` -> `DYNAMIKE Super Explosion`, because players don't know what the game calls its brawlers inside. */
        private fun playerName(id: String, heroes: List<Hero>): String {
            val hero = heroes.filter { id.startsWith(it.id) }.maxByOrNull { it.id.length }
            val rest = humanize(if (hero == null) id else id.removePrefix(hero.id)).trim().replace(Regex("(?i)\\bulti\\b"), "Super")
            return listOfNotNull(hero?.name, rest.ifEmpty { null }).joinToString(" ")
        }

        /** How long gadgets for the next attack last when the attack can't end them. */
        internal const val NEXT_ATTACK_TICKS = 100
        /** Kinds of `next_attack_change` that the game only handles when several projectiles are fired at once: Shelly's and Dynamike's. */
        private val NEEDS_SEVERAL = setOf("1", "3")
        /** Attack patterns that fire projectiles one by one, however many are set. */
        private val ONE_AT_A_TIME = setOf(1, 2, 3, 6)

        /** What players call the bosses. The game has no names for them. */
        private val BOSSES = mapOf(
            "CoopBoss1" to "Robo Rumble boss", "RaidBoss" to "Boss Bot", "BossRaceBoss" to "Takedown boss", "RaidBoss_TownCrush" to "Mega Monster",
        )

        /** Skills of the bosses, who has them and what to call them. The robots get new ones when they're angry. */
        private val BOSS_SKILLS = linkedMapOf(
            "RaidBossRapidFire" to ("RaidBoss" to "lasers"),
            "RaidBossRapidFire2" to ("RaidBoss" to "angry lasers"),
            "RaidBossRapidFire3" to ("RaidBoss" to "furious lasers"),
            "RaidBossRapidFire4" to ("RaidBoss" to "golden lasers"),
            "RaidBossCharge" to ("RaidBoss" to "dash"),
            "RaidBossCharge4" to ("RaidBoss" to "enraged dash"),
            "BossTownCrushAoE" to ("RaidBoss_TownCrush" to "stomp"),
            "BossTownCrushCharge" to ("RaidBoss_TownCrush" to "jump"),
            "BossRaceBossRapidFire" to ("BossRaceBoss" to "lasers"),
            "BossRaceBossChainLightning" to ("BossRaceBoss" to "lightning"),
            "BossRaceBossRockets" to ("BossRaceBoss" to "rockets"),
            "BossRaceBossCharge" to ("BossRaceBoss" to "dash"),
            "BossRapidFire" to ("CoopBoss1" to "shots"),
            "BossCharge" to ("CoopBoss1" to "dash"),
        )

        /** `Shelly002UltiProjectile` -> `Shelly 002 Ulti Projectile`. */
        internal fun humanize(id: String) = id
            .replace('_', ' ')
            .replace(Regex("(?<=[a-z])(?=[A-Z0-9])|(?<=[0-9])(?=[A-Z])"), " ")
    }
}
