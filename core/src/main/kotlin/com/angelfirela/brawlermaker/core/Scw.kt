package com.angelfirela.brawlermaker.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32

/** One of the game's `.scw` 3D files: tagged chunks holding materials, meshes and a tree of animated nodes. */
internal class Scw(val chunks: List<Chunk>) {
    class Chunk(val tag: String, val data: ByteArray)

    /** Vertex data, stored as 16-bit integers that [scale] turns back into real sizes. */
    class Source(val kind: String, val index: Int, val set: Int, val stride: Int, val scale: Float, val values: ShortArray)

    /** A bone the mesh follows. [inverse] takes a vertex from the model into the bone's own space. */
    class Joint(val name: String, val inverse: Matrix)

    /** [weights] has 4 joint numbers and 4 weights per position. [faces] is kept as it was. */
    class Geometry(
        val name: String, val group: String, val sources: List<Source>, val bind: Matrix?,
        val joints: List<Joint>, val weights: IntArray, val faces: ByteArray,
    ) {
        /** The triangles, grouped by material. Every corner has [Faces.inputs] numbers, one per kind of vertex data. */
        fun faceGroups(): List<Faces> = with(ByteBuffer.wrap(faces)) {
            List(byte()) {
                val material = text()
                val triangles = getInt()
                val inputs = byte()
                val size = byte()
                Faces(material, inputs, IntArray(triangles * 3 * inputs) { when (size) { 1 -> byte(); 2 -> short(); else -> getInt() } })
            }
        }
    }

    class Faces(val material: String, val inputs: Int, val corners: IntArray)

    class Instance(val kind: String, val target: String, val bindings: List<Pair<String, String>>)
    class Frame(val number: Int, val rotation: Quaternion, val position: Vector, val scale: Vector) {
        fun matrix() = Matrix.of(rotation, position, scale)
    }
    class Node(val name: String, val parent: String, val instances: List<Instance>, val frames: List<Frame>)

    val geometries: List<Geometry> get() = chunks.filter { it.tag == "GEOM" }.map { readGeometry(it.data) }
    val nodes: List<Node> get() = chunks.filter { it.tag == "NODE" }.flatMap { readNodes(it.data) }

    fun toBytes(): ByteArray = write {
        write(MAGIC)
        for (chunk in chunks) {
            val tag = chunk.tag.toByteArray(Charsets.ISO_8859_1)
            writeInt(chunk.data.size)
            write(tag)
            write(chunk.data)
            writeInt(CRC32().apply { update(tag); update(chunk.data) }.value.toInt())
        }
    }

    companion object {
        private val MAGIC = "SC3D".toByteArray()
        private const val UNIT = 32512f
        private const val ALL_CHANGE = 127
        const val FULL_WEIGHT = 65535

        fun read(bytes: ByteArray): Scw {
            val buffer = ByteBuffer.wrap(bytes)
            require(bytes.size > 4 && ByteArray(4).also(buffer::get).contentEquals(MAGIC)) { "Not a 3D model" }
            return Scw(buildList {
                while (buffer.hasRemaining()) {
                    val size = buffer.getInt()
                    val tag = ByteArray(4).also(buffer::get).toString(Charsets.ISO_8859_1)
                    add(Chunk(tag, ByteArray(size).also(buffer::get)))
                    buffer.getInt()
                }
            })
        }

        /** An animation: nothing but how each node moves. */
        fun animation(nodes: List<Node>): Scw {
            return Scw(listOf(Chunk("HEAD", head(nodes.maxOf { it.frames.last().number }, "")), Chunk("NODE", nodeBytes(nodes)), Chunk("WEND", ByteArray(0))))
        }

        /** The first chunk: 30 frames a second up to [lastFrame], with materials from the file [materials]. */
        fun head(lastFrame: Int, materials: String) = write {
            writeShort(2); writeShort(30); writeShort(0); writeShort(lastFrame); text(materials); writeByte(0)
        }

        /** Triangles that all use [material], with one number per corner for position, normal and uv alike. */
        fun faces(material: String, corners: IntArray) = write {
            writeByte(1)
            text(material)
            writeInt(corners.size / 3)
            writeByte(3)
            writeByte(2)
            for (corner in corners) repeat(3) { writeShort(corner) }
        }

        fun source(kind: String, index: Int, stride: Int, values: DoubleArray) =
            source(Source(kind, index, 0, stride, 1f, ShortArray(0)), values)

        private fun readGeometry(data: ByteArray): Geometry = with(ByteBuffer.wrap(data)) {
            val name = text()
            val group = text()
            val sources = List(byte()) {
                val kind = text()
                val index = byte(); val set = byte(); val stride = byte()
                val scale = getFloat()
                Source(kind, index, set, stride, scale, ShortArray(getInt() * stride) { getShort() })
            }
            val bind = if (byte() != 0) matrix() else null
            val joints = List(byte()) { Joint(text(), matrix()) }
            val weights = IntArray(getInt() * 8).also { all ->
                for (i in all.indices step 8) {
                    for (k in 0..3) all[i + k] = byte()
                    for (k in 4..7) all[i + k] = short()
                }
            }
            Geometry(name, group, sources, bind, joints, weights, ByteArray(remaining()).also(::get))
        }

        fun geometryBytes(geometry: Geometry) = write {
            text(geometry.name)
            text(geometry.group)
            writeByte(geometry.sources.size)
            for (source in geometry.sources) {
                text(source.kind)
                writeByte(source.index); writeByte(source.set); writeByte(source.stride)
                writeFloat(source.scale)
                writeInt(source.values.size / source.stride)
                source.values.forEach { writeShort(it.toInt()) }
            }
            writeByte(if (geometry.bind != null) 1 else 0)
            geometry.bind?.let { matrix(it) }
            writeByte(geometry.joints.size)
            for (joint in geometry.joints) { text(joint.name); matrix(joint.inverse) }
            writeInt(geometry.weights.size / 8)
            geometry.weights.forEachIndexed { i, value -> if (i % 8 < 4) writeByte(value) else writeShort(value) }
            write(geometry.faces)
        }

        private fun readNodes(data: ByteArray): List<Node> = with(ByteBuffer.wrap(data)) {
            List(short()) {
                val name = text()
                val parent = text()
                val instances = List(short()) {
                    val kind = ByteArray(4).also(::get).toString(Charsets.ISO_8859_1)
                    val target = text()
                    Instance(kind, target, when (kind) {
                        "GEOM", "CONT" -> List(short()) { text() to text() }
                        "CAME" -> listOf(text() to "")
                        else -> emptyList()
                    })
                }
                val count = short()
                val flags = if (count > 0) byte() else 0
                val frames = ArrayList<Frame>(count)
                repeat(count) {
                    val number = short()
                    val first = frames.firstOrNull()
                    fun changes(bit: Int) = first == null || flags and bit != 0
                    fun float(bit: Int, old: Double?) = if (changes(bit)) getFloat().toDouble() else old!!
                    val rotation = if (changes(1)) {
                        fun part() = (getShort() / UNIT).toDouble()
                        Quaternion(part(), part(), part(), part())
                    } else first!!.rotation
                    val position = Vector(float(2, first?.position?.x), float(4, first?.position?.y), float(8, first?.position?.z))
                    val scale = Vector(float(16, first?.scale?.x), float(32, first?.scale?.y), float(64, first?.scale?.z))
                    frames += Frame(number, rotation, position, scale)
                }
                Node(name, parent, instances, frames)
            }
        }

        fun nodeBytes(nodes: List<Node>) = write {
            writeShort(nodes.size)
            for (node in nodes) {
                text(node.name)
                text(node.parent)
                writeShort(node.instances.size)
                for (instance in node.instances) {
                    write(instance.kind.toByteArray(Charsets.ISO_8859_1))
                    text(instance.target)
                    writeShort(instance.bindings.size)
                    for ((symbol, material) in instance.bindings) { text(symbol); text(material) }
                }
                writeShort(node.frames.size)
                if (node.frames.isNotEmpty()) writeByte(if (node.frames.size > 1) ALL_CHANGE else 0)
                for (frame in node.frames) {
                    writeShort(frame.number)
                    with(frame.rotation) { for (part in listOf(x, y, z, w)) writeShort(Math.round(part * UNIT).toInt()) }
                    for (vector in listOf(frame.position, frame.scale)) with(vector) { for (part in listOf(x, y, z)) writeFloat(part.toFloat()) }
                }
            }
        }

        fun source(old: Source, values: DoubleArray): Source {
            val scale = values.maxOf { Math.abs(it) }.toFloat().coerceAtLeast(1e-6f)
            return Source(old.kind, old.index, old.set, old.stride, scale, ShortArray(values.size) { Math.round(values[it] / scale * UNIT).toInt().toShort() })
        }

        fun values(source: Source) = DoubleArray(source.values.size) { source.values[it] * (source.scale / UNIT).toDouble() }

        internal fun ByteBuffer.byte() = get().toInt() and 0xFF
        internal fun ByteBuffer.short() = getShort().toInt() and 0xFFFF
        internal fun ByteBuffer.text() = ByteArray(short()).also(::get).toString(Charsets.UTF_8)
        private fun ByteBuffer.matrix() = Matrix(DoubleArray(16) { getFloat().toDouble() })
        private fun write(block: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).block() }.toByteArray()
        private fun DataOutputStream.text(value: String) = value.toByteArray().let { writeShort(it.size); write(it) }
        private fun DataOutputStream.matrix(value: Matrix) = value.cells.forEach { writeFloat(it.toFloat()) }
    }
}

internal data class Vector(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vector) = Vector(x + o.x, y + o.y, z + o.z)
    operator fun times(k: Double) = Vector(x * k, y * k, z * k)

    companion object {
        val ZERO = Vector(0.0, 0.0, 0.0)
        val ONE = Vector(1.0, 1.0, 1.0)
    }
}

internal data class Quaternion(val x: Double, val y: Double, val z: Double, val w: Double) {
    companion object { val NONE = Quaternion(0.0, 0.0, 0.0, 1.0) }

    /** The same rotation, written the way that is closest to [other]. */
    fun near(other: Quaternion?) =
        if (other != null && x * other.x + y * other.y + z * other.z + w * other.w < 0) Quaternion(-x, -y, -z, -w) else this
}

/** Rows first, applied to column vectors, like the game's files. */
internal class Matrix(val cells: DoubleArray) {
    private operator fun get(row: Int, column: Int) = cells[row * 4 + column]

    operator fun times(o: Matrix) = Matrix(DoubleArray(16) { i -> (0..3).sumOf { this[i / 4, it] * o[it, i % 4] } })
    operator fun times(v: Vector) = turn(v) + Vector(this[0, 3], this[1, 3], this[2, 3])

    /** For directions: ignores where the matrix moves things. */
    fun turn(v: Vector) = Vector(
        this[0, 0] * v.x + this[0, 1] * v.y + this[0, 2] * v.z,
        this[1, 0] * v.x + this[1, 1] * v.y + this[1, 2] * v.z,
        this[2, 0] * v.x + this[2, 1] * v.y + this[2, 2] * v.z,
    )

    fun inverse(): Matrix {
        fun minor(r: Int, c: Int): Double {
            val rows = (0..2).filter { it != r }
            val columns = (0..2).filter { it != c }
            return this[rows[0], columns[0]] * this[rows[1], columns[1]] - this[rows[0], columns[1]] * this[rows[1], columns[0]]
        }
        val determinant = this[0, 0] * minor(0, 0) - this[0, 1] * minor(0, 1) + this[0, 2] * minor(0, 2)
        val turned = Matrix(DoubleArray(16) { i ->
            val r = i / 4; val c = i % 4
            if (r == 3 || c == 3) (if (r == c) 1.0 else 0.0) else minor(c, r) * (if ((r + c) % 2 == 0) 1 else -1) / determinant
        })
        val back = turned.turn(Vector(this[0, 3], this[1, 3], this[2, 3]))
        return translation(back * -1.0) * turned
    }

    /** Splits into the parts a frame stores. */
    fun toFrame(number: Int, previous: Quaternion?): Scw.Frame {
        fun length(c: Int) = Math.sqrt((0..2).sumOf { this[it, c] * this[it, c] })
        val scale = Vector(length(0), length(1), length(2))
        val divide = doubleArrayOf(scale.x, scale.y, scale.z)
        fun m(r: Int, c: Int) = this[r, c] / divide[c]
        fun root(value: Double) = Math.sqrt(value.coerceAtLeast(0.0)) / 2
        val x = root(1 + m(0, 0) - m(1, 1) - m(2, 2))
        val y = root(1 - m(0, 0) + m(1, 1) - m(2, 2))
        val z = root(1 - m(0, 0) - m(1, 1) + m(2, 2))
        val w = root(1 + m(0, 0) + m(1, 1) + m(2, 2))
        // Divide by the biggest part, which is never close to zero.
        val rotation = when (maxOf(x, y, z, w)) {
            w -> Quaternion((m(2, 1) - m(1, 2)) / (4 * w), (m(0, 2) - m(2, 0)) / (4 * w), (m(1, 0) - m(0, 1)) / (4 * w), w)
            x -> Quaternion(x, (m(0, 1) + m(1, 0)) / (4 * x), (m(0, 2) + m(2, 0)) / (4 * x), (m(2, 1) - m(1, 2)) / (4 * x))
            y -> Quaternion((m(0, 1) + m(1, 0)) / (4 * y), y, (m(1, 2) + m(2, 1)) / (4 * y), (m(0, 2) - m(2, 0)) / (4 * y))
            else -> Quaternion((m(0, 2) + m(2, 0)) / (4 * z), (m(1, 2) + m(2, 1)) / (4 * z), z, (m(1, 0) - m(0, 1)) / (4 * z))
        }
        return Scw.Frame(number, rotation.near(previous), Vector(this[0, 3], this[1, 3], this[2, 3]), scale)
    }

    companion object {
        fun translation(v: Vector) = Matrix(doubleArrayOf(1.0, 0.0, 0.0, v.x, 0.0, 1.0, 0.0, v.y, 0.0, 0.0, 1.0, v.z, 0.0, 0.0, 0.0, 1.0))
        val IDENTITY = translation(Vector.ZERO)

        fun of(rotation: Quaternion, position: Vector, scale: Vector): Matrix {
            val size = with(rotation) { Math.sqrt(x * x + y * y + z * z + w * w) }.takeIf { it > 0 } ?: 1.0
            val (x, y, z, w) = with(rotation) { Quaternion(x / size, y / size, z / size, w / size) }
            return Matrix(doubleArrayOf(
                (1 - 2 * (y * y + z * z)) * scale.x, 2 * (x * y - z * w) * scale.y, 2 * (x * z + y * w) * scale.z, position.x,
                2 * (x * y + z * w) * scale.x, (1 - 2 * (x * x + z * z)) * scale.y, 2 * (y * z - x * w) * scale.z, position.y,
                2 * (x * z - y * w) * scale.x, 2 * (y * z + x * w) * scale.y, (1 - 2 * (x * x + y * y)) * scale.z, position.z,
                0.0, 0.0, 0.0, 1.0,
            ))
        }

        /** Turns by [degrees] around the x (pitch) or y (turn on the spot) axis. */
        fun pitch(degrees: Double) = of(Quaternion(Math.sin(Math.toRadians(degrees / 2)), 0.0, 0.0, Math.cos(Math.toRadians(degrees / 2))), Vector.ZERO, Vector.ONE)
        fun spin(degrees: Double) = of(Quaternion(0.0, Math.sin(Math.toRadians(degrees / 2)), 0.0, Math.cos(Math.toRadians(degrees / 2))), Vector.ZERO, Vector.ONE)
        fun roll(degrees: Double) = of(Quaternion(0.0, 0.0, Math.sin(Math.toRadians(degrees / 2)), Math.cos(Math.toRadians(degrees / 2))), Vector.ZERO, Vector.ONE)
    }
}
