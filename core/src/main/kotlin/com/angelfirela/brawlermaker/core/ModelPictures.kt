package com.angelfirela.brawlermaker.core

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A model ready to be drawn from any side. */
class Scene internal constructor(private val parts: List<Part>) {
    internal class Part(val positions: DoubleArray, val normals: DoubleArray, val uvs: DoubleArray, val triangles: IntArray, val texture: Picture?, val color: Int)

    /** The head and shoulders, or all of something that isn't built like a person. */
    fun portrait(): Picture {
        val whole = draw(PORTRAIT_SIZE, 20.0)
        fun solid(x: Int, y: Int) = whole[x, y] ushr 24 > 128
        val side = 0 until PORTRAIT_SIZE
        val rows = side.filter { y -> side.any { x -> solid(x, y) } }
        val columns = side.filter { x -> side.any { y -> solid(x, y) } }
        if (rows.isEmpty()) return whole
        val height = rows.last() - rows.first() + 1
        val width = columns.last() - columns.first() + 1
        if (height < width * 1.15) return whole.cut(columns.first(), rows.first(), width, height)
        val size = (height * 0.6).toInt().coerceAtLeast(1)
        // Around the head, because a big weapon can move the middle of the model away from it.
        val head = (rows.first() until rows.first() + height / 3).flatMap { y -> side.filter { x -> solid(x, y) } }
        return whole.cut((head.average() - size / 2.0).toInt(), rows.first(), size, size)
    }

    /** Draws everything from slightly above, turned by [degrees], filling a square with a clear background. */
    fun draw(size: Int, degrees: Double): Picture {
        val big = size * 2 // Drawn twice as large and shrunk, for smooth edges.
        val yaw = Math.toRadians(degrees); val pitch = Math.toRadians(12.0)
        val turn = Matrix(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, cos(pitch), -sin(pitch), 0.0, 0.0, sin(pitch), cos(pitch), 0.0, 0.0, 0.0, 0.0, 1.0)) *
            Matrix(doubleArrayOf(cos(yaw), 0.0, sin(yaw), 0.0, 0.0, 1.0, 0.0, 0.0, -sin(yaw), 0.0, cos(yaw), 0.0, 0.0, 0.0, 0.0, 1.0))
        val c = turn.cells
        val seen = parts.map { part ->
            DoubleArray(part.positions.size) { i ->
                val v = i / 3 * 3
                val r = i % 3 * 4
                c[r] * part.positions[v] + c[r + 1] * part.positions[v + 1] + c[r + 2] * part.positions[v + 2]
            }
        }
        val low = DoubleArray(2) { Double.MAX_VALUE }
        val high = DoubleArray(2) { -Double.MAX_VALUE }
        parts.forEachIndexed { p, part -> for (t in part.triangles) for (k in 0..1) { low[k] = min(low[k], seen[p][t * 3 + k]); high[k] = max(high[k], seen[p][t * 3 + k]) } }
        val zoom = big * 0.94 / max(high[0] - low[0], high[1] - low[1]).coerceAtLeast(1e-9)
        val midX = (low[0] + high[0]) / 2; val midY = (low[1] + high[1]) / 2

        val pixels = IntArray(big * big)
        val depth = DoubleArray(big * big) { -Double.MAX_VALUE }
        parts.forEachIndexed { p, part ->
            val at = seen[p]
            for (t in part.triangles.indices step 3) {
                val a = part.triangles[t]; val b = part.triangles[t + 1]; val d = part.triangles[t + 2]
                val ax = (at[a * 3] - midX) * zoom + big / 2.0; val ay = big / 2.0 - (at[a * 3 + 1] - midY) * zoom
                val bx = (at[b * 3] - midX) * zoom + big / 2.0; val by = big / 2.0 - (at[b * 3 + 1] - midY) * zoom
                val dx = (at[d * 3] - midX) * zoom + big / 2.0; val dy = big / 2.0 - (at[d * 3 + 1] - midY) * zoom
                val area = (by - dy) * (ax - dx) + (dx - bx) * (ay - dy)
                if (area > -1e-9 && area < 1e-9) continue
                for (y in max(0, min(ay, min(by, dy)).toInt())..min(big - 1, max(ay, max(by, dy)).toInt())) {
                    for (x in max(0, min(ax, min(bx, dx)).toInt())..min(big - 1, max(ax, max(bx, dx)).toInt())) {
                        val u = ((by - dy) * (x - dx) + (dx - bx) * (y - dy)) / area
                        val v = ((dy - ay) * (x - dx) + (ax - dx) * (y - dy)) / area
                        val w = 1 - u - v
                        if (u < 0 || v < 0 || w < 0) continue
                        val z = u * at[a * 3 + 2] + v * at[b * 3 + 2] + w * at[d * 3 + 2]
                        val spot = y * big + x
                        if (z <= depth[spot]) continue
                        depth[spot] = z
                        fun normal(k: Int) = u * part.normals[a * 3 + k] + v * part.normals[b * 3 + k] + w * part.normals[d * 3 + k]
                        val nx = normal(0); val ny = normal(1); val nz = normal(2)
                        val length = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-9)
                        // Light from the upper left, fixed to the viewer.
                        fun facing(r: Int) = (c[r] * nx + c[r + 1] * ny + c[r + 2] * nz) / length
                        val light = 0.62 + 0.38 * (-0.35 * facing(0) + 0.6 * facing(4) + 0.72 * facing(8)).coerceIn(-0.4, 1.0)
                        val color = part.texture?.let { image ->
                            fun wrapped(value: Double, count: Int) = ((value - Math.floor(value)) * count).toInt().coerceIn(0, count - 1)
                            image[
                                wrapped(u * part.uvs[a * 2] + v * part.uvs[b * 2] + w * part.uvs[d * 2], image.width),
                                wrapped(u * part.uvs[a * 2 + 1] + v * part.uvs[b * 2 + 1] + w * part.uvs[d * 2 + 1], image.height),
                            ]
                        } ?: part.color
                        pixels[spot] = (0..2).fold(0xFF shl 24) { all, k -> all or (((color ushr (k * 8) and 0xFF) * light).toInt().coerceIn(0, 255) shl (k * 8)) }
                    }
                }
            }
        }
        // Empty pixels take their neighbour's color, or the edges would get a dark outline.
        for (y in 0 until big) for (x in 0 until big) if (pixels[y * big + x] == 0) {
            val near = pixels[(y xor 1) * big + x].takeIf { it != 0 } ?: pixels[y * big + (x xor 1)].takeIf { it != 0 } ?: pixels[(y xor 1) * big + (x xor 1)]
            if (near ushr 24 != 0) pixels[y * big + x] = near and 0xFFFFFF
        }
        return Picture(big, big, pixels).resized(size, size)
    }

    private companion object { const val PORTRAIT_SIZE = 640 }
}

/** Draws the skins of a game from its own 3D files. [decode] reads PNG and JPEG. Safe to use from several threads. */
class ModelPictures(private val game: GameData, private val decode: (ByteArray) -> Picture?) {
    private val animations by lazy {
        game.files.read("csv_client/animations.csv")?.let(::CsvTable)?.rows?.associateBy { it.name }.orEmpty()
    }

    /** The same as [skin], but to draw more than once. */
    fun sceneOf(model: SkinOption, texture: SkinOption = model, customTexture: ByteArray? = null, size: Int): Scene? =
        attempt { scene(model, texture, customTexture, size) }

    fun sceneOf(model: CustomModel, customTexture: ByteArray? = null): Scene? =
        attempt { model.scene((customTexture ?: model.texture)?.let(::image)) }

    private fun image(bytes: ByteArray) = decode(bytes) ?: Picture.fromKtx(bytes, 1024)

    private val faces = Faces(game.files)

    /** [model] wearing [texture] or [customTexture], or null when it can't be drawn. */
    fun skin(model: SkinOption, texture: SkinOption = model, customTexture: ByteArray? = null, size: Int, degrees: Double = 25.0): Picture? =
        attempt { scene(model, texture, customTexture, size)?.draw(size, degrees) }

    /** A picture is only a nicety, so an odd file must never get in the way. */
    private fun <T> attempt(draw: () -> T?): T? = try { draw() } catch (_: RuntimeException) { null } catch (_: java.io.IOException) { null } catch (_: OutOfMemoryError) { null }

    private fun scene(model: SkinOption, texture: SkinOption, customTexture: ByteArray?, size: Int): Scene? {
        val animation = animations[model.conf["HeroScreenIdleAnim"].ifEmpty { model.conf["IdleAnim"] }]
        val motion = animation?.get("FileName")?.takeIf(String::isNotEmpty)?.let { "sc3d/$it" }
        val named = texture.row["BlueTexture"].substringBefore('+')
        val files = game.files.readAll(listOfNotNull(model.modelPath, motion) + texturePaths(named))
        val bytes = files[model.modelPath] ?: return null
        val visible = model.conf["Model"].substringAfter(':', "").split('+').filter(String::isNotEmpty).toSet().ifEmpty { null }
        val shape = when {
            model.isProp -> Model3D.of(Scw.read(PropModel(bytes).model()))
            model.modelPath.endsWith(".glb") -> Glb(bytes).model()
            else -> Model3D.of(Scw.read(bytes), visible)
        }
        val moving = motion?.let(files::get)
        val pose = when {
            moving == null || model.isProp -> null
            motion.endsWith(".glb") -> Glb(moving).model().clips.firstOrNull()
            else -> Model3D.poseOf(Scw.read(moving), animation.int("StartFrame", 1).coerceAtLeast(1))
        }
        val worlds = shape.worlds(pose, 0.0)
        val wanted = (size * 2).coerceIn(128, 1024)
        val face = model.conf["HeroScreenIdleFace"].ifEmpty { model.conf["IdleFace"] }
        val whole = (customTexture?.let(::image) ?: read(files, named, wanted))?.let { withFace(it, face) }
        val own = HashMap<String, Picture?>()
        return Scene(withoutSpares(shape.meshes.map { mesh ->
            val (positions, normals) = shape.posed(mesh, worlds)
            val picture = whole ?: mesh.material.texture?.let { name -> own.getOrPut(name) { read(game.files.readAll(texturePaths(name)), name, wanted) } }
            Scene.Part(positions, normals, mesh.uvs, mesh.triangles, picture, if (mesh.material.texture == null) 0x9A6CC8 or (0xFF shl 24) else GREY)
        }))
    }

    /** A model without its eyes is still worth showing. */
    private fun withFace(texture: Picture, face: String) = if (face.isEmpty()) texture else attempt { faces.paint(texture, face) } ?: texture

    /** Leaves out small things parked next to a brawler until an animation needs them, like Crow's daggers. */
    private fun withoutSpares(parts: List<Scene.Part>): List<Scene.Part> {
        val solid = parts.filter { it.triangles.isNotEmpty() }
        val total = solid.sumOf { it.triangles.size }
        // From and to along x, y and z.
        val boxes = solid.associateWith { part ->
            DoubleArray(6) { i -> part.triangles.let { t -> if (i % 2 == 0) t.minOf { part.positions[it * 3 + i / 2] } else t.maxOf { part.positions[it * 3 + i / 2] } } }
        }
        val near = (boxes.values.maxOfOrNull { it[3] - it[2] } ?: 0.0) / 6 // Some parts float a little.
        fun touches(a: Scene.Part, b: Scene.Part): Boolean {
            val (p, q) = boxes.getValue(a) to boxes.getValue(b)
            return (0..4 step 2).all { p[it] <= q[it + 1] + near && q[it] <= p[it + 1] + near }
        }
        // Everything that (almost) touches the body, directly or through something else, belongs to it.
        val (body, others) = solid.partition { it.triangles.size > total / 10 }
        val kept = body.toHashSet()
        while (kept.addAll(others.filter { other -> other !in kept && kept.any { touches(it, other) } })) Unit
        return if (body.isEmpty()) solid else solid.filter { it in kept }
    }

    /** The CSV files say `.pvr`, but Android versions of the game have `.ktx` files instead. */
    private fun texturePaths(name: String) = if (name.isEmpty()) emptyList()
    else listOf("sc3d/" + name.substringBeforeLast('.') + ".ktx", "sc3d/$name").distinct()

    private fun read(files: Map<String, ByteArray>, name: String, wanted: Int): Picture? = texturePaths(name).firstNotNullOfOrNull { path ->
        files[path]?.let { if (path.endsWith(".ktx")) Picture.fromKtx(it, wanted) else decode(it) }
    }

    private companion object { const val GREY = 0xFF9AA0AA.toInt() }
}
