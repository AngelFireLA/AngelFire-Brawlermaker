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
    val summary: String,
    internal val row: CsvRow,
)

class SkinOption(val id: String, val label: String, val hero: Hero?, internal val row: CsvRow, internal val conf: CsvRow) {
    /** Scenery like the football has no animations, and has to be rebuilt before a brawler can use it. */
    val isProp: Boolean get() = conf["IdleAnim"].isEmpty()
    internal val modelPath get() = "sc3d/" + conf["Model"].substringBefore(':')
}

class ProjectileOption(val id: String, val label: String, val hero: Hero?, val flight: Flight)

class StarPower(val id: String, val label: String, val hero: Hero, internal val row: CsvRow)

/** Everything the editor offers, read from the base game itself so it always matches it. */
class GameData private constructor(
    val heroes: List<Hero>,
    val styles: List<SkillStyle>,
    val skins: List<SkinOption>,
    val projectiles: List<ProjectileOption>,
    /** Only filled for [oldLayout] games, where every brawler must have one. */
    val starPowers: List<StarPower>,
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
    private val starPowerById = starPowers.associateBy { it.id }

    /** Imported models borrow the game's own material, so its 3D files must be there. */
    val takesCustomModels: Boolean by lazy { files.read(CustomModel.MATERIALS_FILE) != null && files.read(ANIMATIONS) != null }

    /** Whether brawlers can have an icon that isn't in the game yet. */
    val takesCustomPortraits: Boolean by lazy { IconSheet.fits(files, defaultHero.icon) }

    fun hero(id: String) = heroById[id]
    fun style(id: String) = styleById[id]
    fun skin(id: String) = skinById[id]
    fun projectile(id: String) = projectileById[id]

    /** The star power [brawler] gets, or null when this game doesn't need one. */
    fun starPowerFor(brawler: Brawler): StarPower? {
        brawler.starPower?.let { id -> starPowerById[id]?.let { return it } }
        val hero = style(brawler.attack.style)?.hero
        return starPowers.firstOrNull { it.hero == hero } ?: starPowers.firstOrNull()
    }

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
        if (oldLayout && brawler.starPower != null && brawler.starPower !in starPowerById) {
            add("The chosen star power isn't in this base game.")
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

            val styles = heroes.flatMap { hero ->
                listOf(hero.weapon to false, hero.ulti to true).mapNotNull { (id, isSuper) ->
                    skills[id]?.let { style(it, hero, isSuper) }
                }
            }.distinctBy { it.id }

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
            val areas = files.read("csv_logic/area_effects.csv")?.let(::CsvTable)?.rows?.associateBy { it.name }.orEmpty()
            fun projectile(id: String, label: String, hero: Hero?) = ProjectileOption(id, label, hero, flight(projectileRows[id], areas))
            val owner = HashMap<String, ProjectileOption>()
            for (style in styles) if (style.projectile.isNotEmpty()) {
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
                owner[it.name] ?: projectile(it.name, humanize(it.name.removeSuffix("Projectile")), null)
            }.sortedBy { option -> heroes.indexOf(option.hero).let { if (it < 0) Int.MAX_VALUE else it } }

            val starPowers = if (!oldLayout) emptyList() else tables.getValue("cards").rows.filter { it["MetaType"] == "4" }.mapNotNull { row ->
                heroById[row["Target"]]?.let { StarPower(row.name, texts[row["TID"]]?.takeIf(String::isNotBlank) ?: humanize(row["Type"]), it, row) }
            }

            val taken = tables.values.flatMapTo(HashSet()) { t -> t.rows.map { it.name.lowercase() } }
            val lastSort = tables.getValue("cards").rows.maxOfOrNull { it.int("SortOrder") } ?: 0
            return GameData(heroes, styles, skins, projectiles, starPowers, oldLayout, files, taken, lastSort + 1)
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

        private fun style(row: CsvRow, hero: Hero, isSuper: Boolean): SkillStyle {
            val projectile = row["Projectile"]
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
                label = "${hero.name} ${if (isSuper) "super" else "attack"}",
                hero = hero,
                isSuper = isSuper,
                projectile = projectile,
                damage = row.int("Damage"),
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
                summary = summary,
                row = row,
            )
        }

        /** `Shelly002UltiProjectile` -> `Shelly 002 Ulti Projectile`. */
        internal fun humanize(id: String) = id
            .replace('_', ' ')
            .replace(Regex("(?<=[a-z])(?=[A-Z0-9])|(?<=[0-9])(?=[A-Z])"), " ")
    }
}
