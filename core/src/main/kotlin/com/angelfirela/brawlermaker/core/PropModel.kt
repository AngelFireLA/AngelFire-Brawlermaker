package com.angelfirela.brawlermaker.core

import kotlin.math.abs

/**
 * Turns scenery such as the football, the mine cart or the safe into a model a brawler can use.
 *
 * Brawlers need bones and animations: the menus read the length of the current animation without checking
 * there is one, so a model without any crashes the game. Scenery has neither. It is also about ten times
 * smaller than a brawler, and lies on its back because the game stands animated models up by itself.
 */
internal class PropModel(bytes: ByteArray) {
    private class Part(val name: String, val node: Scw.Node, val instance: Scw.Instance, val geometry: Scw.Geometry, val pivot: Vector)

    private val source = Scw.read(bytes)
    private val nodes = source.nodes.associateBy { it.name }
    private val lastFrame = nodes.values.maxOf { node -> node.frames.lastOrNull()?.number ?: 0 }

    /** From the prop's own space to a brawler's: standing up, facing forward, on the ground and big enough. */
    private val place: Matrix
    private val parts: List<Part>
    private val isBall: Boolean
    private val height: Double

    init {
        val geometries = source.geometries.associateBy { it.name }
        val used = nodes.values.flatMap { node -> node.instances.filter { it.kind == "GEOM" }.map { node to it } }
        require(used.isNotEmpty()) { "Nothing to show in this model" }

        val points = used.flatMap { (node, instance) ->
            val matrix = STAND * world(node, 0)
            positions(geometries.getValue(instance.target)).map { matrix * it }
        }
        fun range(axis: (Vector) -> Double) = points.minOf(axis) to points.maxOf(axis)
        val (left, right) = range(Vector::x)
        val (bottom, top) = range(Vector::y)
        val (back, front) = range(Vector::z)
        val sides = listOf(right - left, top - bottom, front - back)
        isBall = sides.max() - sides.min() < sides.max() * 0.05 && abs(top + bottom) < sides.max() * 0.05
        val size = if (isBall) BALL_SIZE / sides.max() else minOf(MAX_HEIGHT / sides[1], MAX_WIDTH / sides[0], MAX_LENGTH / sides[2])
        height = sides[1] * size
        val resize = Matrix.of(Quaternion.NONE, Vector.ZERO, Vector.ONE * size)
        place = resize * Matrix.translation(Vector(-(left + right) / 2, -bottom, -(front + back) / 2)) * STAND

        parts = used.mapIndexed { i, (node, instance) ->
            Part("part_${i + 1}", node, instance, geometries.getValue(instance.target), place * world(node, 0) * Vector.ZERO)
        }
    }

    /** The one texture this model uses, or null when it has several or none. */
    val texture: String? = source.chunks.filter { it.tag == "MATE" }
        .flatMap { chunk -> Model3D.MODEL_TEXTURE.findAll(chunk.data.toString(Charsets.ISO_8859_1)).map { it.groupValues[1] } }
        .distinct().singleOrNull()

    fun model(): ByteArray {
        val rest = parts.map { it.name to it.pivot } + EXTRA_BONES.map { it to center }
        val joints = rest.map { (name, pivot) -> Scw.Joint(name, Matrix.translation(pivot * -1.0)) }
        val meshes = parts.mapIndexed { i, part ->
            val matrix = place * world(part.node, 0)
            val sources = part.geometry.sources.map { source ->
                when (source.kind) {
                    "POSITION", "VERTEX" -> Scw.source(source, move(source) { matrix * it })
                    "NORMAL" -> Scw.source(source, move(source) { v ->
                        val turned = matrix.turn(v)
                        turned * (1 / Math.sqrt(turned.x * turned.x + turned.y * turned.y + turned.z * turned.z).coerceAtLeast(1e-9))
                    })
                    else -> source
                }
            }
            val count = positions(part.geometry).size
            val weights = IntArray(count * 8) { if (it % 8 == 0) i else if (it % 8 == 4) Scw.FULL_WEIGHT else 0 }
            Scw.Geometry(part.name + "_mesh", "", sources, Matrix.IDENTITY, joints, weights, part.geometry.faces)
        }
        val tree = rest.map { (name, pivot) -> Scw.Node(name, "", emptyList(), listOf(Matrix.translation(pivot).toFrame(0, null))) } +
            parts.zip(meshes) { part, mesh -> Scw.Node(mesh.name, "", listOf(Scw.Instance("CONT", mesh.name, part.instance.bindings)), emptyList()) }
        val before = source.chunks.takeWhile { it.tag != "GEOM" }
        return Scw(
            before + meshes.map { Scw.Chunk("GEOM", Scw.geometryBytes(it)) } +
                Scw.Chunk("NODE", Scw.nodeBytes(tree)) + Scw.Chunk("WEND", ByteArray(0))
        ).toBytes()
    }

    /** In the [still] moves it doesn't do anything. */
    fun clips(still: Set<Move> = emptySet()): List<MoveClip> = Move.entries.map { move ->
        val moves = move !in still
        // The mine cart comes with turning wheels, and the safe with a door that opens.
        val ownWalk = moves && move == Move.WALK && lastFrame >= LONG_ANIMATION
        val length = if (ownWalk) lastFrame - 1 else move.frames
        fun own(step: Int) = when {
            !moves -> 0
            ownWalk -> step + 1
            move == Move.WIN -> 1 + (lastFrame - 1).coerceAtLeast(0) * step / length
            move == Move.WIN_LOOP -> lastFrame
            else -> 0
        }
        fun motion(step: Int) = if (ownWalk || !moves) Matrix.IDENTITY else move.motion(step.toDouble() / length, height, isBall)
        MoveClip.of(move, length, parts.map { part ->
            part.name to { step: Int ->
                motion(step) * place * world(part.node, own(step)) * world(part.node, 0).inverse() * place.inverse() * Matrix.translation(part.pivot)
            }
        } + EXTRA_BONES.map { name -> name to { step: Int -> motion(step) * Matrix.translation(center) } })
    }

    private val center get() = Vector(0.0, height / 2, 0.0)

    private fun world(node: Scw.Node, frame: Int): Matrix {
        var matrix = Matrix.IDENTITY
        var current: Scw.Node? = node
        while (current != null) {
            val frames = current.frames
            if (frames.isNotEmpty()) matrix = at(frames, frame) * matrix
            current = nodes[current.parent]
        }
        return matrix
    }

    /** The pose at [number], halfway between the frames around it when it isn't one of them. */
    private fun at(frames: List<Scw.Frame>, number: Int): Matrix {
        val after = frames.indexOfFirst { it.number >= number }
        if (after <= 0) return (if (after == 0) frames.first() else frames.last()).matrix()
        val (a, b) = frames[after - 1] to frames[after]
        val t = (number - a.number).toDouble() / (b.number - a.number)
        val end = b.rotation.near(a.rotation)
        fun mix(from: Double, to: Double) = from + (to - from) * t
        fun mix(from: Vector, to: Vector) = Vector(mix(from.x, to.x), mix(from.y, to.y), mix(from.z, to.z))
        return Matrix.of(
            Quaternion(mix(a.rotation.x, end.x), mix(a.rotation.y, end.y), mix(a.rotation.z, end.z), mix(a.rotation.w, end.w)),
            mix(a.position, b.position), mix(a.scale, b.scale),
        )
    }

    private fun positions(geometry: Scw.Geometry): List<Vector> {
        val values = Scw.values(geometry.sources.first { it.kind == "POSITION" || it.kind == "VERTEX" })
        return List(values.size / 3) { Vector(values[it * 3], values[it * 3 + 1], values[it * 3 + 2]) }
    }

    private fun move(source: Scw.Source, change: (Vector) -> Vector): DoubleArray {
        val values = Scw.values(source)
        for (i in values.indices step 3) change(Vector(values[i], values[i + 1], values[i + 2])).let { values[i] = it.x; values[i + 1] = it.y; values[i + 2] = it.z }
        return values
    }

    private companion object {
        const val BALL_SIZE = 7.0
        const val MAX_HEIGHT = 10.0
        const val MAX_WIDTH = 6.5
        const val MAX_LENGTH = 9.0
        /** Longer than this, a prop's own animation is a moving one and not just two poses. */
        const val LONG_ANIMATION = 90

        /** Scenery has z pointing up and faces -y; brawlers have y pointing up and face z. */
        val STAND = Matrix(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0))
    }
}
