package com.angelfirela.brawlermaker.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.floor

/** What the app found in an imported model. */
class ModelReport(
    val triangles: Int, val bones: Int,
    /** The file's own animation for each move, or null where the app makes one up. */
    val moves: Map<Move, String?>,
    val warnings: List<String>,
)

/**
 * A `.glb` the user brought, turned into the game's own format: bones without a hierarchy, one texture for the
 * whole model, standing on the ground at the size of a brawler, and with every animation the game asks for.
 */
class CustomModel private constructor(glb: ByteArray, private val texturePng: ByteArray?, notes: List<String> = emptyList()) {
    private val file = Glb(glb)
    private val model = file.model()
    private val clips: Map<Move, Model3D.Clip>

    /** The bones that something is attached to. The others would only make the files bigger. */
    private val usedBones = BooleanArray(model.bones.size).also { used ->
        for (mesh in model.meshes) for (i in mesh.bones.indices) if (mesh.weights[i] > 0) used[mesh.bones[i]] = true
    }.let { used -> used.indices.filter { used[it] } }
    private val height: Double

    /** From the file's own space to a brawler's: the right size, centered and on the ground. */
    private val place: Matrix
    private val shrink: Matrix

    /** How much smaller the model gets, as every model is made to fit the same space. */
    internal val shrunk: Double
    private val box: Box
    private val sheet = Sheet(model.meshes.map { it.material }.distinct())

    val report: ModelReport

    init {
        val triangles = model.meshes.sumOf { it.triangles.size / 3 }
        val vertices = model.meshes.sumOf { it.vertices }
        if (triangles == 0) throw BrawlerMakerException("There's nothing to show in that .glb. Check that the model was included when it was exported.")
        if (vertices > MAX_VERTICES || usedBones.size + EXTRA_BONES.size > MAX_BONES) {
            throw BrawlerMakerException(
                if (vertices > MAX_VERTICES) "That model is too detailed for the game: it has ${thousands(vertices)} points and the limit is ${thousands(MAX_VERTICES)}. Simplify it first, for example with Blender's Decimate."
                else "That model has ${usedBones.size} bones and the limit is ${MAX_BONES - EXTRA_BONES.size}."
            )
        }
        if (sheet.materials.size > Sheet.MAX_PARTS) throw BrawlerMakerException("That model has ${sheet.materials.size} materials and the limit is ${Sheet.MAX_PARTS}. Join some of them first.")

        val left = model.clips.filter { it.seconds > 0 }.toMutableList()
        clips = LinkedHashMap<Move, Model3D.Clip>().apply {
            // "Win loop" also looks like "win", so the more precise ones choose first.
            for (move in listOf(Move.WIN_LOOP, Move.LOSE_LOOP) + Move.entries) {
                if (move !in this) left.firstOrNull { move.matches(it.name) }?.let { put(move, it); left -= it }
            }
            // A single pose is no movement, but still a better way to stand than the shape the model was built in.
            if (Move.IDLE !in this) model.clips.firstOrNull { it.seconds == 0.0 && Move.IDLE.matches(it.name) }?.let { put(Move.IDLE, it) }
        }

        val worlds = pose(clips[Move.IDLE], 0.0)
        box = bodyOf(model.meshes.map { model.posed(it, worlds).first to it.triangles })
        val low = box.low
        val high = box.high
        val size = DoubleArray(3) { high[it] - low[it] }
        if (size.any { !it.isFinite() } || size.max() < 1e-6) throw BrawlerMakerException("That model has no size, so it can't be shown.")
        val scale = minOf(if (size[1] > 0) MAX_HEIGHT / size[1] else Double.MAX_VALUE, MAX_WIDTH / maxOf(size[0], size[2]).coerceAtLeast(1e-9))
        height = size[1] * scale
        shrunk = scale
        shrink = Matrix.of(Quaternion.NONE, Vector.ZERO, Vector.ONE * scale)
        place = shrink * Matrix.translation(Vector(-(low[0] + high[0]) / 2, -low[1], -(low[2] + high[2]) / 2))

        val warnings = ArrayList(notes)
        if (triangles > HEAVIEST_BRAWLER) warnings += "It has ${thousands(triangles)} triangles. The game's most detailed brawler has ${thousands(HEAVIEST_BRAWLER)}, so this could slow down some phones" +
            (if (triangles > MOST_TRIANGLES) ", and very old ones may not show it at all." else ".")
        if (usedBones.size > MOST_BONES) warnings += "It has ${usedBones.size} bones. The game's own brawlers have up to $MOST_BONES, so this is untested."
        if (size[1] < maxOf(size[0], size[2]) * 0.35) warnings += "It's much wider than it is tall. If it's lying down in the picture, turn it upright and export it again."
        if (box.leftOut > 0) warnings += "Some parts are far away from the rest. They're kept, but not counted for the model's size."
        val pictures = file.images
        val missing = sheet.materials.filter { m -> m.texture != null && pictures.getOrNull(m.texture.toIntOrNull() ?: -1) == null }
        if (missing.isNotEmpty()) warnings += "Some textures aren't inside the .glb, so those parts use a plain color. Export with the textures included."
        if (sheet.materials.all { it.texture == null }) warnings += "It has no textures, only plain colors. You can add a texture below if the model was made for one."
        if (sheet.materials.size > 1 && model.meshes.any { it.material.texture != null && tiles(it) }) {
            warnings += "Some textures repeat over the model. That only works for models with a single material, so those parts may look stretched."
        }
        warnings += file.warnings
        for ((move, clip) in clips) if (clip.seconds > MAX_SECONDS) warnings += "The animation \"${clip.name}\" (${move.label}) is long. Only its first $MAX_SECONDS seconds are used."
        if (left.isNotEmpty()) {
            warnings += "Not used: ${left.take(4).joinToString { "\"${it.name}\"" }}${if (left.size > 4) " and ${left.size - 4} more" else ""}. " +
                "Name animations Idle, Walk, Attack, Super, Win, Lose or Pushed so the app knows what they're for."
        }
        report = ModelReport(triangles, usedBones.size, Move.entries.associateWith { clips[it]?.name }, warnings)
    }

    /** Files to add next to the game's own models, and the animations made from them. */
    internal class Built(val model: ByteArray, val texture: ByteArray, val clips: List<MoveClip>)

    /** The game crashes without one of the moves, so in the [still] ones the model just holds its pose. */
    internal fun build(still: Set<Move> = emptySet()): Built {
        val used = usedBones
        val number = used.withIndex().associate { (i, bone) -> bone to i }
        val joints = used.mapIndexed { i, bone -> Scw.Joint("part_${i + 1}", shrink * model.bones[bone].inverse) } +
            EXTRA_BONES.map { Scw.Joint(it, Matrix.translation(Vector(0.0, -height / 2, 0.0))) }
        val positions = DoubleArray(model.meshes.sumOf { it.positions.size })
        val normals = DoubleArray(positions.size)
        val uvs = DoubleArray(positions.size / 3 * 2)
        val weights = IntArray(positions.size / 3 * 8)
        val corners = ArrayList<Int>()
        var first = 0
        for (mesh in model.meshes) {
            mesh.positions.copyInto(positions, first * 3)
            mesh.normals.copyInto(normals, first * 3)
            sheet.place(mesh).copyInto(uvs, first * 2)
            for (v in 0 until mesh.vertices) {
                var rest = Scw.FULL_WEIGHT
                for (k in 0..3) {
                    val share = Math.round(mesh.weights[v * 4 + k] * Scw.FULL_WEIGHT).toInt().coerceIn(0, rest)
                    weights[(first + v) * 8 + k] = if (share > 0) number.getValue(mesh.bones[v * 4 + k]) else 0
                    weights[(first + v) * 8 + 4 + k] = share
                    rest -= share
                }
                // Rounding must not make a point lose weight, or it would drift towards the ground.
                val strongest = (0..3).maxBy { weights[(first + v) * 8 + 4 + it] }
                weights[(first + v) * 8 + 4 + strongest] += rest
            }
            mesh.triangles.mapTo(corners) { it + first }
            first += mesh.vertices
        }
        val body = Scw.Geometry(
            "body_mesh", "",
            listOf(
                Scw.source("POSITION", 0, 3, positions), Scw.source("NORMAL", 1, 3, normals), Scw.source("TEXCOORD", 2, 2, uvs),
            ),
            Matrix.IDENTITY, joints, weights, Scw.faces(MATERIAL, corners.toIntArray()),
        )
        val rest = pose(null, 0.0)
        val nodes = bonesAt({ rest }).map { (name, at) -> Scw.Node(name, "", emptyList(), listOf(at(0).toFrame(0, null))) } +
            Scw.Node("body", "", listOf(Scw.Instance("CONT", body.name, listOf(MATERIAL to MATERIAL))), emptyList())
        val bytes = Scw(listOf(
            Scw.Chunk("HEAD", Scw.head(0, MATERIALS_FILE)), Scw.Chunk("GEOM", Scw.geometryBytes(body)),
            Scw.Chunk("NODE", Scw.nodeBytes(nodes)), Scw.Chunk("WEND", ByteArray(0)),
        )).toBytes()
        return Built(bytes, texturePng ?: Picture.plain(-1, 64).toPng(), Move.entries.map { clip(it, it in still) })
    }

    private fun clip(move: Move, still: Boolean): MoveClip {
        if (still) {
            val pose = pose(clips[Move.IDLE], 0.0)
            return MoveClip.of(move, move.frames, bonesAt({ pose }))
        }
        val own = clips[move]
        if (own != null) {
            val length = Math.round(own.seconds.coerceAtMost(MAX_SECONDS.toDouble()) * FPS).toInt().coerceAtLeast(1)
            val poses = Array(length + 1) { pose(own, it / FPS) }
            return MoveClip.of(move, length, bonesAt({ poses[it] }))
        }
        // No animation for this one: hold the closest pose there is and move the model as a whole.
        val start = when (move) { Move.WIN_LOOP -> clips[Move.WIN]; Move.LOSE_LOOP -> clips[Move.LOSE]; else -> null }
        val from = start?.let { pose(it, it.seconds.coerceAtMost(MAX_SECONDS.toDouble())) } ?: pose(clips[Move.IDLE], 0.0)
        val held = start != null
        return MoveClip.of(move, move.frames, bonesAt({ from }) { step ->
            if (held && move == Move.LOSE_LOOP) Matrix.IDENTITY else move.motion(step.toDouble() / move.frames, height)
        })
    }

    private fun pose(clip: Model3D.Clip?, seconds: Double) = model.worlds(clip, seconds)

    private fun bonesAt(worlds: (Int) -> Array<Matrix>, motion: (Int) -> Matrix = { Matrix.IDENTITY }): List<Pair<String, (Int) -> Matrix>> {
        val back = shrink.inverse()
        return usedBones.mapIndexed { i, bone ->
            "part_${i + 1}" to { step: Int -> motion(step) * place * worlds(step)[model.bones[bone].node] * back }
        } + EXTRA_BONES.map { it to { step: Int -> motion(step) * Matrix.translation(Vector(0.0, height / 2, 0.0)) } }
    }


    private fun tiles(mesh: Model3D.Mesh) = mesh.triangles.any { t -> (0..1).any { mesh.uvs[t * 2 + it] !in -0.01..1.01 } }

    /** What the picture in the editor shows: the model as it stands in the game. */
    internal fun scene(texture: Picture?): Scene {
        val worlds = pose(clips[Move.IDLE], 0.0)
        return Scene(model.meshes.map { mesh ->
            val (positions, normals) = model.posed(mesh, worlds)
            val near = mesh.triangles.toList().chunked(3).filter { corners -> box.holds(positions, corners) }.flatten().toIntArray()
            Scene.Part(positions, normals, sheet.place(mesh), near, texture, -1)
        })
    }

    /** The space the body takes up, without the [leftOut] triangles that are far away from it. */
    private class Box(val low: DoubleArray, val high: DoubleArray, val leftOut: Int) {
        fun holds(positions: DoubleArray, corners: List<Int>) =
            corners.all { c -> (0..2).all { positions[c * 3 + it] in low[it] - 1e-6..high[it] + 1e-6 } }
    }

    /**
     * Finds the biggest part of the model and everything near it. Models from games often hide things far below
     * the floor until an animation needs them, and those must not make the brawler look tiny.
     */
    private fun bodyOf(meshes: List<Pair<DoubleArray, IntArray>>): Box {
        // Six numbers per triangle: from and to along x, y and z.
        var triangles = meshes.flatMap { (positions, corners) ->
            (corners.indices step 3).map { t ->
                DoubleArray(6) { i ->
                    val axis = i / 2
                    val values = (0..2).map { positions[corners[t + it] * 3 + axis] }
                    if (i % 2 == 0) values.min() else values.max()
                }
            }
        }
        val total = triangles.size
        // The longest side so far, because a flat sheet has no size of its own in the direction it faces.
        var longest = 0.0
        for (axis in intArrayOf(1, 0, 2)) {
            class Group(val from: Double, var to: Double, var count: Int)
            val groups = ArrayList<Group>()
            for (t in triangles.sortedBy { it[axis * 2] }) {
                val last = groups.lastOrNull()
                if (last != null && t[axis * 2] <= last.to) { last.to = maxOf(last.to, t[axis * 2 + 1]); last.count++ }
                else groups += Group(t[axis * 2], t[axis * 2 + 1], 1)
            }
            var first = groups.indices.maxBy { groups[it].count }
            var last = first
            while (true) {
                val reach = maxOf(longest, groups[last].to - groups[first].from) / 2
                // Height 0 is the floor for models that were made for a game.
                val underFloor = axis == 1 && first > 0 && groups[first - 1].to <= 0 && groups[first].from >= -reach / 25
                if (first > 0 && !underFloor && groups[first].from - groups[first - 1].to <= reach) first--
                else if (last < groups.lastIndex && groups[last + 1].from - groups[last].to <= reach) last++
                else break
            }
            longest = maxOf(longest, groups[last].to - groups[first].from)
            triangles = triangles.filter { it[axis * 2] >= groups[first].from && it[axis * 2 + 1] <= groups[last].to }
        }
        return Box(
            DoubleArray(3) { axis -> triangles.minOf { it[axis * 2] } }, DoubleArray(3) { axis -> triangles.maxOf { it[axis * 2 + 1] } },
            total - triangles.size,
        )
    }

    /** Puts every material of a model on one texture, because a skin only has room for one. */
    private class Sheet(val materials: List<Model3D.Material>) {
        private val side = generateSequence(1) { it * 2 }.first { it * it >= materials.size }

        fun draw(images: List<Picture?>): Picture {
            fun picture(material: Model3D.Material) = material.texture?.toIntOrNull()?.let(images::getOrNull)
            if (materials.size == 1) {
                val only = picture(materials[0]) ?: return Picture.plain(materials[0].color, 64)
                fun fit(length: Int) = generateSequence(MAX_SIZE) { it / 2 }.first { it <= length || it == 16 }
                return tinted(only.resized(fit(only.width), fit(only.height)), materials[0].color)
            }
            val size = if (materials.any { picture(it) != null }) MAX_SIZE else 256
            val cell = size / side
            val edge = (cell * EDGE).toInt()
            val out = IntArray(size * size) { -1 }
            materials.forEachIndexed { i, material ->
                val inner = cell - 2 * edge
                val image = picture(material)?.let { tinted(it.resized(inner, inner), material.color) }
                // The border repeats the last pixels, so neighbours never shine through from far away.
                for (y in 0 until cell) for (x in 0 until cell) {
                    val color = image?.get((x - edge).coerceIn(0, inner - 1), (y - edge).coerceIn(0, inner - 1)) ?: material.color
                    out[(i / side * cell + y) * size + i % side * cell + x] = color
                }
            }
            return Picture(size, size, out)
        }

        private fun tinted(picture: Picture, color: Int): Picture {
            if (color == -1) return picture
            return Picture(picture.width, picture.height, IntArray(picture.pixels.size) { i ->
                (0..2).fold(picture.pixels[i] and (0xFF shl 24)) { all, c ->
                    all or (((picture.pixels[i] ushr (c * 8) and 0xFF) * (color ushr (c * 8) and 0xFF) / 255) shl (c * 8))
                }
            })
        }

        /** The uvs of [mesh], moved to its material's place. */
        fun place(mesh: Model3D.Mesh): DoubleArray {
            if (materials.size == 1) return mesh.uvs
            val i = materials.indexOf(mesh.material)
            // Parts that are only shifted by whole tiles still fit; ones that repeat don't.
            val shiftX = floor(mesh.triangles.minOf { mesh.uvs[it * 2] } + 0.01)
            val shiftY = floor(mesh.triangles.minOf { mesh.uvs[it * 2 + 1] } + 0.01)
            return DoubleArray(mesh.uvs.size) { at ->
                val row = at % 2 == 1
                val inside = (mesh.uvs[at] - (if (row) shiftY else shiftX)).coerceIn(0.0, 1.0)
                ((if (row) i / side else i % side) + EDGE + inside * (1 - 2 * EDGE)) / side
            }
        }

        companion object {
            const val MAX_PARTS = 64
            const val MAX_SIZE = 1024
            const val EDGE = 0.0625
        }
    }

    companion object {
        const val EXTENSION = "bmmodel"
        private const val MATERIAL = "character_mat"
        internal const val MATERIALS_FILE = "sc3d/character_materials.scw"
        private const val MAX_HEIGHT = 11.0
        private const val MAX_WIDTH = 14.0
        private const val MAX_VERTICES = 65535
        private const val MAX_BONES = 255
        private const val MAX_SECONDS = 10
        private const val FPS = 30.0

        /** The biggest numbers among v29's own brawlers. */
        private const val HEAVIEST_BRAWLER = 15281
        private const val MOST_BONES = 86

        /** With more corners than fit in 16 bits the game needs a feature that the oldest phones don't have. */
        private const val MOST_TRIANGLES = 65535 / 3

        private fun thousands(number: Int) = number.toString().reversed().chunked(3).joinToString(",").reversed()

        /** Checks a `.glb` and packs it with its texture, ready to be kept in the library. [decode] reads PNG and JPEG. */
        fun import(glb: ByteArray, decode: (ByteArray) -> Picture?): Pair<ByteArray, ModelReport> {
            val model = CustomModel(glb, null)
            val images = model.file.images.map { bytes -> bytes?.let(decode) }
            val unreadable = model.file.images.indices.filter { model.file.images[it] != null && images[it] == null }
            val used = model.sheet.materials.mapNotNull { it.texture?.toIntOrNull() }
            val notes = if (unreadable.none { it in used }) "" else "Some textures couldn't be read, so those parts use a plain color. Export them as PNG or JPEG."
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                val files = listOf("model.glb" to glb, "texture.png" to model.sheet.draw(images).toPng(), "notes.txt" to notes.toByteArray())
                for ((name, bytes) in files) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            return out.toByteArray().let { it to open(it).report }
        }

        /** Opens what [import] packed. */
        fun open(packed: ByteArray): CustomModel {
            val files = HashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(packed)).use { zip ->
                generateSequence(zip::getNextEntry).forEach { files[it.name] = zip.readBytes() }
            }
            return CustomModel(
                files["model.glb"] ?: throw BrawlerMakerException("The imported model is damaged. Import it again."),
                files["texture.png"], files["notes.txt"]?.toString(Charsets.UTF_8).orEmpty().lines().filter(String::isNotBlank),
            )
        }
    }

    /** The model's texture, to show or edit. */
    val texture: ByteArray? get() = texturePng
}
