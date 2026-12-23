package com.angelfirela.brawlermaker.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads `.glb` files: the 3D format Blender and most sites export, and that some of the game's own skins use. */
internal class Glb(bytes: ByteArray) {
    private val json: JsonObject
    private val binary: ByteBuffer

    /** Things that were left out or changed on the way in, worded for the user. */
    val warnings = LinkedHashSet<String>()

    init {
        val file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 20 || file.getInt(0) != MAGIC) {
            throw BrawlerMakerException(
                if (bytes.take(200).any { it == '{'.code.toByte() }) "That's a .gltf file, which is split over several files. Export it as a single .glb instead."
                else "That isn't a .glb model. Blender and most 3D sites can save as .glb."
            )
        }
        if (file.getInt(4) != 2) throw BrawlerMakerException("That .glb uses an old version of the format. Open it in Blender and export it again.")
        var text: String? = null
        var data = ByteArray(0)
        var at = 12
        while (at + 8 <= bytes.size) {
            val size = file.getInt(at)
            val kind = file.getInt(at + 4)
            if (size < 0 || at + 8L + size > bytes.size) throw BrawlerMakerException("That .glb is cut off or damaged. Download or export it again.")
            when (kind) {
                JSON -> text = String(bytes, at + 8, size, Charsets.UTF_8)
                BINARY -> data = bytes.copyOfRange(at + 8, at + 8 + size)
                PACKED -> throw BrawlerMakerException(
                    "That model comes from a newer version of Brawl Stars, which packs its models in its own way. It has to be converted to a normal .glb first."
                )
            }
            at += 8 + size
        }
        json = try {
            Json.parseToJsonElement(text?.trimEnd('\u0000', ' ') ?: "") as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: throw BrawlerMakerException("That .glb is damaged. Download or export it again.")
        binary = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        for (extension in json.list("extensionsRequired").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }) when (extension) {
            "KHR_draco_mesh_compression", "EXT_meshopt_compression" ->
                throw BrawlerMakerException("That model is compressed. Open it in Blender and export it again with Compression turned off.")
            "KHR_texture_basisu", "EXT_texture_webp", "EXT_texture_avif" -> warnings += "Its textures use a format the app can't read. Export them as PNG or JPEG."
        }
    }

    // Looked up for every piece of data, so only taken apart once.
    private val accessors = json.objects("accessors")
    private val views = json.objects("bufferViews")

    private class NodeData(val translation: Vector, val rotation: Quaternion, val scale: Vector, val matrix: Matrix?) {
        fun toMatrix() = matrix ?: Matrix.of(rotation, translation, scale)
    }

    private val nodeData = json.objects("nodes").map { node ->
        fun numbers(key: String) = node.list(key).map { it.double() }
        val matrix = numbers("matrix").takeIf { it.size == 16 }?.let { m -> Matrix(DoubleArray(16) { m[it % 4 * 4 + it / 4] }) }
        NodeData(
            numbers("translation").toVector(Vector.ZERO),
            numbers("rotation").takeIf { it.size == 4 }?.let { Quaternion(it[0], it[1], it[2], it[3]) } ?: Quaternion.NONE,
            numbers("scale").toVector(Vector.ONE), matrix,
        )
    }

    /** The pictures inside the file, or null for ones that aren't there. */
    val images: List<ByteArray?> by lazy {
        json.objects("images").map { image ->
            val view = image.int("bufferView")
            val uri = image.text("uri")
            when {
                view != null -> views.getOrNull(view)?.let { v ->
                    val start = v.int("byteOffset") ?: 0
                    val size = v.int("byteLength") ?: 0
                    if (start >= 0 && size > 0 && start + size <= binary.capacity()) binary.array().copyOfRange(start, start + size) else null
                }
                uri?.startsWith("data:") == true ->
                    runCatching { java.util.Base64.getMimeDecoder().decode(uri.substringAfter(',')) }.getOrNull()
                else -> null
            }
        }
    }

    fun model(): Model3D = try {
        read()
    } catch (e: IndexOutOfBoundsException) {
        throw BrawlerMakerException("That .glb is damaged. Download or export it again.", e)
    }

    private fun read(): Model3D {
        val nodes = json.objects("nodes")
        val parents = IntArray(nodes.size) { -1 }
        nodes.forEachIndexed { i, node -> node.list("children").forEach { child -> child.int()?.let { parents[it] = i } } }
        for (i in nodes.indices) {
            var steps = 0
            var up = i
            while (up >= 0) { up = parents[up]; if (++steps > nodes.size) throw BrawlerMakerException("That .glb is damaged: its parts are attached in a circle.") }
        }
        val names = HashSet<String>()
        val tree = nodes.mapIndexed { i, node ->
            val name = node.text("name").orEmpty().ifEmpty { "node" }
            Model3D.Node(if (names.add(name)) name else "$name#$i".also(names::add), parents[i], nodeData[i].toMatrix())
        }
        // Only what the file's scene shows, so hidden leftovers don't end up in the game.
        val roots = json.objects("scenes").getOrNull(json.int("scene") ?: 0)?.list("nodes")?.mapNotNull { it.int() }?.toSet()
        fun shown(i: Int): Boolean { var at = i; while (parents[at] >= 0) at = parents[at]; return roots.isNullOrEmpty() || at in roots }

        val bones = ArrayList<Model3D.Bone>()
        val skins = json.objects("skins").map { skin ->
            val first = bones.size
            val joints = skin.list("joints").mapNotNull { it.int() }
            val inverses = skin.int("inverseBindMatrices")?.let(::numbers)
            joints.forEachIndexed { i, joint ->
                bones += Model3D.Bone(joint, inverses?.let { m -> Matrix(DoubleArray(16) { m[i * 16 + it % 4 * 4 + it / 4] }) } ?: Matrix.IDENTITY)
            }
            first
        }
        val materials = json.objects("materials").map(::material)
        val meshes = ArrayList<Model3D.Mesh>()
        nodes.forEachIndexed { i, node ->
            val mesh = node.int("mesh")?.let { json.objects("meshes").getOrNull(it) } ?: return@forEachIndexed
            if (!shown(i)) return@forEachIndexed
            val skin = node.int("skin")?.let(skins::getOrNull)
            val rigid = if (skin == null) bones.size.also { bones += Model3D.Bone(i, Matrix.IDENTITY) } else 0
            for (part in mesh.objects("primitives")) primitive(part, skin, rigid, materials)?.let(meshes::add)
        }
        return Model3D(tree, bones, meshes, json.objects("animations").mapIndexed { i, it -> clip(it, i, tree) })
    }

    private fun primitive(part: JsonObject, skin: Int?, rigid: Int, materials: List<Model3D.Material>): Model3D.Mesh? {
        val attributes = part["attributes"] as? JsonObject ?: return null
        if ((part.int("mode") ?: TRIANGLES) != TRIANGLES) {
            warnings += "Some parts are made of lines or points. Those were left out."
            return null
        }
        val positions = attributes.int("POSITION")?.let(::numbers) ?: return null
        val count = positions.size / 3
        val triangles = part.int("indices")?.let { index -> numbers(index).let { all -> IntArray(all.size - all.size % 3) { all[it].toInt() } } }
            ?: IntArray(count - count % 3) { it }
        if (triangles.isEmpty()) return null
        if (triangles.any { it !in 0 until count }) throw BrawlerMakerException("That .glb is damaged. Download or export it again.")
        if (part.list("targets").isNotEmpty()) warnings += "Shape keys (morphs, often used for faces) can't be used. The model keeps its normal shape."
        if ("COLOR_0" in attributes) warnings += "Colors painted on the model (vertex colors) can't be used. Only textures and plain colors are."
        val normals = attributes.int("NORMAL")?.let(::numbers)?.takeIf { it.size == positions.size } ?: normalsOf(positions, triangles)
        val uvs = attributes.int("TEXCOORD_0")?.let(::numbers)?.takeIf { it.size == count * 2 } ?: DoubleArray(count * 2)
        val vertexBones = IntArray(count * 4)
        val weights = DoubleArray(count * 4)
        val joints = attributes.int("JOINTS_0")?.let(::numbers)
        val shares = attributes.int("WEIGHTS_0")?.let(::numbers)
        if ("JOINTS_1" in attributes) warnings += "Some points follow more than 4 bones. Only the first 4 are kept, so joints may bend a little differently."
        for (v in 0 until count) {
            val sum = if (skin != null && joints != null && shares != null) (0..3).sumOf { shares[v * 4 + it] } else 0.0
            if (sum > 1e-6) for (k in 0..3) {
                vertexBones[v * 4 + k] = skin!! + joints!![v * 4 + k].toInt()
                weights[v * 4 + k] = shares!![v * 4 + k] / sum
            } else { vertexBones[v * 4] = skin ?: rigid; weights[v * 4] = 1.0 }
        }
        return Model3D.Mesh(positions, normals, uvs, vertexBones, weights, triangles, part.int("material")?.let(materials::getOrNull) ?: Model3D.Material(null))
    }

    private fun material(material: JsonObject): Model3D.Material {
        val game = (material["extensions"] as? JsonObject)?.get("SC_shader") as? JsonObject
        val basic = material["pbrMetallicRoughness"] as? JsonObject
        val reference = if (game != null) (game["variables"] as? JsonObject)?.get("diffuseTex2D") else basic?.get("baseColorTexture")
        if (material.text("alphaMode") == "BLEND") warnings += "See-through parts will look solid in the game."
        val factor = basic?.list("baseColorFactor")?.map { it.double() }?.takeIf { it.size >= 3 } ?: listOf(1.0, 1.0, 1.0)
        // Colors are stored as light amounts; screens want them brightened.
        val color = factor.take(3).fold(0xFF) { all, part -> all shl 8 or Math.round(Math.pow(part.coerceIn(0.0, 1.0), 1 / 2.2) * 255).toInt() }
        val image = (reference as? JsonObject)?.int("index")?.let { json.objects("textures").getOrNull(it)?.int("source") }
        val uri = image?.let { json.objects("images").getOrNull(it)?.text("uri") }
        return Model3D.Material(if (game != null) uri?.substringAfterLast('/') else image?.toString(), color)
    }

    private fun clip(animation: JsonObject, number: Int, tree: List<Model3D.Node>): Model3D.Clip {
        class Track(val times: DoubleArray, val values: DoubleArray, val size: Int, val mode: String?) {
            fun at(seconds: Double): DoubleArray {
                // Smooth curves store their slopes around each value; the values alone are close enough.
                val stride = if (mode == "CUBICSPLINE") size * 3 else size
                fun value(i: Int) = DoubleArray(size) { values[i * stride + (if (stride > size) size else 0) + it] }
                val after = times.binarySearch(seconds).let { if (it >= 0) it else -it - 1 }
                if (after == 0 || times.size == 1) return value(0)
                if (after >= times.size) return value(times.size - 1)
                val a = value(after - 1)
                if (mode == "STEP" && times[after] > seconds) return a
                val b = value(after)
                val t = (seconds - times[after - 1]) / (times[after] - times[after - 1]).coerceAtLeast(1e-9)
                val flip = if (size == 4 && (0..3).sumOf { a[it] * b[it] } < 0) -1 else 1
                return DoubleArray(size) { a[it] + (b[it] * flip - a[it]) * t }
            }
        }
        val samplers = animation.objects("samplers")
        val tracks = HashMap<Int, HashMap<String, Track>>()
        var seconds = 0.0
        for (channel in animation.objects("channels")) {
            val target = channel["target"] as? JsonObject ?: continue
            val node = target.int("node") ?: continue
            val path = target.text("path") ?: continue
            if (path == "weights") continue
            val sampler = samplers.getOrNull(channel.int("sampler") ?: -1) ?: continue
            val times = numbers(sampler.int("input") ?: continue)
            if (times.isEmpty()) continue
            seconds = maxOf(seconds, times.last())
            tracks.getOrPut(node) { HashMap() }[path] = Track(times, numbers(sampler.int("output") ?: continue), if (path == "rotation") 4 else 3, sampler.text("interpolation"))
        }
        return Model3D.Clip(animation.text("name").orEmpty().ifEmpty { "Animation ${number + 1}" }, seconds, tracks.entries.associate { (node, paths) ->
            val rest = nodeData[node]
            tree[node].name to { at: Double ->
                Matrix.of(
                    paths["rotation"]?.at(at)?.let { Quaternion(it[0], it[1], it[2], it[3]) } ?: rest.rotation,
                    paths["translation"]?.at(at)?.toList().orEmpty().toVector(rest.translation),
                    paths["scale"]?.at(at)?.toList().orEmpty().toVector(rest.scale),
                )
            }
        })
    }

    /** All values of an accessor, one after the other. */
    private fun numbers(index: Int): DoubleArray {
        val accessor = accessors[index]
        val type = accessor.int("componentType") ?: FLOAT
        val parts = PARTS[accessor.text("type")] ?: 1
        val count = accessor.int("count") ?: 0
        if (count < 0 || count > MAX_VALUES) throw BrawlerMakerException("That .glb is damaged. Download or export it again.")
        val out = DoubleArray(count * parts)
        val size = when (type) { 5120, 5121 -> 1; 5122, 5123 -> 2; else -> 4 }
        val scale = if ((accessor["normalized"] as? JsonPrimitive)?.contentOrNull == "true") when (type) { 5120 -> 127.0; 5121 -> 255.0; 5122 -> 32767.0; 5123 -> 65535.0; else -> 1.0 } else 1.0
        fun value(at: Int, kind: Int): Double = when (kind) {
            5120 -> binary.get(at).toDouble()
            5121 -> (binary.get(at).toInt() and 0xFF).toDouble()
            5122 -> binary.getShort(at).toDouble()
            5123 -> (binary.getShort(at).toInt() and 0xFFFF).toDouble()
            5125 -> (binary.getInt(at).toLong() and 0xFFFFFFFFL).toDouble()
            else -> binary.getFloat(at).toDouble()
        }
        fun start(source: JsonObject) = (source.int("byteOffset") ?: 0) + (views[source.int("bufferView")!!].int("byteOffset") ?: 0)
        accessor.int("bufferView")?.let { view ->
            val stride = views[view].int("byteStride")?.takeIf { it > 0 } ?: (size * parts)
            val first = start(accessor)
            for (i in 0 until count) for (p in 0 until parts) out[i * parts + p] = value(first + i * stride + p * size, type) / scale
        }
        (accessor["sparse"] as? JsonObject)?.let { sparse ->
            val indices = sparse["indices"] as JsonObject
            val values = sparse["values"] as JsonObject
            val kind = indices.int("componentType")!!
            val step = when (kind) { 5121 -> 1; 5123 -> 2; else -> 4 }
            for (i in 0 until (sparse.int("count") ?: 0)) {
                val at = value(start(indices) + i * step, kind).toInt()
                for (p in 0 until parts) out[at * parts + p] = value(start(values) + (i * parts + p) * size, type) / scale
            }
        }
        return out
    }

    private companion object {
        const val MAGIC = 0x46546C67
        const val JSON = 0x4E4F534A
        const val BINARY = 0x004E4942
        const val PACKED = 0x32414C46
        const val TRIANGLES = 4
        const val FLOAT = 5126
        const val MAX_VALUES = 5_000_000
        val PARTS = mapOf("SCALAR" to 1, "VEC2" to 2, "VEC3" to 3, "VEC4" to 4, "MAT4" to 16)

        fun JsonObject.list(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()
        fun JsonObject.objects(key: String): List<JsonObject> = list(key).map { it as? JsonObject ?: JsonObject(emptyMap()) }
        fun JsonElement.int(): Int? = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
        fun JsonElement.double(): Double = (this as? JsonPrimitive)?.doubleOrNull ?: 0.0
        fun JsonObject.int(key: String): Int? = this[key]?.int()
        fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
        fun List<Double>.toVector(other: Vector) = if (size >= 3) Vector(this[0], this[1], this[2]) else other
    }
}
