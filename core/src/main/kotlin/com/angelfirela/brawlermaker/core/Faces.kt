package com.angelfirela.brawlermaker.core

import org.tukaani.xz.LZMAInputStream
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * The eyes and mouths of brawlers. They aren't part of the 3D model or its texture: the game plays a 2D clip
 * from an `.sc` file and paints it over the lower left quarter of the texture.
 */
internal class Faces(private val files: GameFiles) {
    private val rows by lazy { files.read("csv_client/faces.csv")?.let(::CsvTable)?.rows?.associateBy { it.name }.orEmpty() }
    private val clips by lazy {
        val main = files.read("sc/$FILE.sc")
        val texture = files.read("sc/${FILE}_tex.sc")
        if (main == null || texture == null) null else ScClips(main, texture)
    }

    /** [texture] with the face called [name] on it, if there is one. */
    fun paint(texture: Picture, name: String): Picture {
        val row = rows[name] ?: return texture
        // The others are placeholders that show nothing.
        if (row["FileName"] != "$FILE.sc") return texture
        val face = clips?.draw(row["ExportName"], SPACE) ?: return texture
        val width = texture.width / 2
        val height = texture.height / 2
        if (width == 0 || height == 0) return texture
        val fitted = face.resized(width, height)
        val pixels = texture.pixels.copyOf()
        for (y in 0 until height) for (x in 0 until width) {
            val at = (y + texture.height - height) * texture.width + x
            pixels[at] = over(fitted[x, y], pixels[at])
        }
        return Picture(texture.width, texture.height, pixels)
    }

    private companion object {
        const val FILE = "characters"

        /** Faces are drawn for a texture of twice this size. */
        const val SPACE = 512
    }
}

/** [top], whose colors are already multiplied by its opacity, on [below]. */
private fun over(top: Int, below: Int): Int {
    val rest = 255 - (top ushr 24)
    return (0..3).fold(0) { all, c ->
        val shift = c * 8
        all or (min(255, (top ushr shift and 0xFF) + (below ushr shift and 0xFF) * rest / 255) shl shift)
    }
}

/** Reads the first frame of clips in the game's 2D files, in the version v29 and older use. */
private class ScClips(main: ByteArray, texture: ByteArray) {
    private class Piece(val points: DoubleArray, val uvs: DoubleArray)
    private class Clip(val children: IntArray, val elements: IntArray)

    private val exports = HashMap<String, Int>()
    private val shapes = HashMap<Int, List<Piece>>()
    private val clips = HashMap<Int, Clip>()
    private val matrices = ArrayList<DoubleArray>()
    private val colors = ArrayList<IntArray>()
    private val sheet: Picture

    init {
        with(unpack(main)) {
            position(position() + 17)
            val ids = IntArray(short()) { 0 }
            for (i in ids.indices) ids[i] = short()
            for (id in ids) text()?.let { exports[it] = id }
            tags { tag ->
                when (tag) {
                    2, 18 -> readShape(tag)
                    3, 10, 12, 14, 35 -> readClip(tag)
                    8 -> matrices += DoubleArray(6) { getInt() / if (it < 4) 1024.0 else 20.0 }
                    9 -> colors += IntArray(7) { byte() }
                }
            }
        }
        var found: Picture? = null
        with(unpack(texture)) { tags { tag -> if (found == null && tag in TEXTURES) found = readSheet(tag) } }
        sheet = found ?: throw IllegalArgumentException("no texture")
    }

    /** The clip called [export] on a square of [size] units that has its origin at the lower left. */
    fun draw(export: String, size: Int): Picture? {
        val id = exports[export] ?: return null
        val out = Picture(size, size, IntArray(size * size))
        draw(id, doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, size.toDouble()), null, out, 0)
        return out
    }

    private fun draw(id: Int, matrix: DoubleArray, color: IntArray?, out: Picture, depth: Int) {
        shapes[id]?.forEach { piece ->
            for (i in 1 until piece.points.size / 2 - 1) triangle(piece, intArrayOf(0, i, i + 1), matrix, color, out)
        }
        val clip = clips[id] ?: return
        if (depth > 16) return
        for (e in clip.elements.indices step 3) {
            val child = clip.children.getOrNull(clip.elements[e]) ?: continue
            val own = matrices.getOrNull(clip.elements[e + 1])
            draw(child, if (own == null) matrix else multiply(matrix, own), colors.getOrNull(clip.elements[e + 2]) ?: color, out, depth + 1)
        }
    }

    private fun triangle(piece: Piece, corners: IntArray, m: DoubleArray, color: IntArray?, out: Picture) {
        val x = DoubleArray(3) { m[0] * piece.points[corners[it] * 2] + m[2] * piece.points[corners[it] * 2 + 1] + m[4] }
        val y = DoubleArray(3) { m[1] * piece.points[corners[it] * 2] + m[3] * piece.points[corners[it] * 2 + 1] + m[5] }
        val area = (y[1] - y[2]) * (x[0] - x[2]) + (x[2] - x[1]) * (y[0] - y[2])
        if (area == 0.0) return
        for (py in max(0, y.min().toInt())..min(out.height - 1, y.max().toInt())) for (px in max(0, x.min().toInt())..min(out.width - 1, x.max().toInt())) {
            val u = ((y[1] - y[2]) * (px + 0.5 - x[2]) + (x[2] - x[1]) * (py + 0.5 - y[2])) / area
            val v = ((y[2] - y[0]) * (px + 0.5 - x[2]) + (x[0] - x[2]) * (py + 0.5 - y[2])) / area
            val w = 1 - u - v
            // Pixels on a shared edge must belong to one side only, or see-through parts would get a line.
            if (u < 0 || v < 0 || w <= 0) continue
            fun at(axis: Int, count: Int) =
                ((u * piece.uvs[corners[0] * 2 + axis] + v * piece.uvs[corners[1] * 2 + axis] + w * piece.uvs[corners[2] * 2 + axis]) * count).toInt().coerceIn(0, count - 1)
            val top = tinted(sheet[at(0, sheet.width), at(1, sheet.height)], color)
            val spot = py * out.width + px
            if (top ushr 24 != 0) out.pixels[spot] = over(top, out.pixels[spot])
        }
    }

    /** Red, green and blue to add, then alpha, red, green and blue to multiply with. */
    private fun tinted(pixel: Int, color: IntArray?): Int {
        if (color == null) return pixel
        val alpha = (pixel ushr 24) * color[3] / 255
        return (0..2).fold(alpha shl 24) { all, c ->
            val shift = 16 - c * 8
            all or (min(alpha, (pixel ushr shift and 0xFF) * color[4 + c] / 255 * color[3] / 255 + color[c] * alpha / 255) shl shift)
        }
    }

    private fun multiply(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[0] * b[0] + a[2] * b[1], a[1] * b[0] + a[3] * b[1], a[0] * b[2] + a[2] * b[3], a[1] * b[2] + a[3] * b[3],
        a[0] * b[4] + a[2] * b[5] + a[4], a[1] * b[4] + a[3] * b[5] + a[5],
    )

    private fun ByteBuffer.readShape(tag: Int) {
        val id = short()
        short()
        if (tag == 18) short()
        val pieces = ArrayList<Piece>()
        tags { kind ->
            if (kind != 22) return@tags
            byte()
            val count = byte()
            pieces += Piece(DoubleArray(count * 2) { getInt() / 20.0 }, DoubleArray(count * 2) { short() / 65535.0 })
        }
        shapes[id] = pieces
    }

    private fun ByteBuffer.readClip(tag: Int) {
        val id = short()
        byte()
        short()
        val elements = IntArray(getInt() * 3) { 0 }
        for (i in elements.indices) elements[i] = short()
        val children = IntArray(short()) { 0 }
        for (i in children.indices) children[i] = short()
        if (tag == 12 || tag == 35) position(position() + children.size)
        repeat(children.size) { text() }
        var first = -1
        tags { kind -> if (kind == 11 && first < 0) first = short() }
        clips[id] = Clip(children, elements.copyOf(first.coerceAtLeast(0) * 3))
    }

    private fun ByteBuffer.readSheet(tag: Int): Picture {
        val type = byte()
        val width = short()
        val height = short()
        require(type == 0) { "texture type $type" }
        val pixels = IntArray(width * height)
        fun pixel(): Int { val value = getInt(); return value and 0xFF00FF00.toInt() or (value and 0xFF shl 16) or (value ushr 16 and 0xFF) }
        // Newer files store the picture in tiles.
        val tile = if (tag in TILED) 32 else max(width, height)
        for (top in 0 until height step tile) for (left in 0 until width step tile) {
            for (y in top until min(top + tile, height)) for (x in left until min(left + tile, width)) pixels[y * width + x] = pixel()
        }
        return Picture(width, height, pixels)
    }

    private inline fun ByteBuffer.tags(read: (Int) -> Unit) {
        while (remaining() >= 5) {
            val tag = byte()
            val size = getInt()
            if (tag == 0) return
            val next = position() + size
            read(tag)
            position(next)
        }
    }

    private fun ByteBuffer.byte() = get().toInt() and 0xFF
    private fun ByteBuffer.short() = getShort().toInt() and 0xFFFF
    private fun ByteBuffer.text(): String? {
        val size = byte()
        if (size == 0xFF) return null
        return ByteArray(size).also(::get).toString(Charsets.UTF_8)
    }

    private companion object {
        val TEXTURES = setOf(1, 16, 19, 24, 27, 28, 29)
        val TILED = setOf(27, 28, 29)

        /** After "SC", a version and a checksum comes LZMA data, with a size that's shorter than usual. */
        fun unpack(bytes: ByteArray): ByteBuffer {
            val header = ByteBuffer.wrap(bytes)
            require(header.getShort().toInt() == 0x5343 && header.getInt() == 1) { "not an old .sc file" }
            val start = 10 + header.getInt()
            header.order(ByteOrder.LITTLE_ENDIAN)
            val size = header.getInt(start + 5)
            val input = ByteArrayInputStream(bytes, start + 9, bytes.size - start - 9)
            val data = LZMAInputStream(input, size.toLong(), bytes[start], header.getInt(start + 1)).use { it.readBytes() }
            return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        }
    }
}
