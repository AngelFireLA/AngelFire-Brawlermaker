package com.angelfirela.brawlermaker.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Adds icons to the game's menus. The game asks `ui.sc` for `<icon>_small` and `<icon>_big`: clips that show a
 * shape, which is cut out of a texture in `ui_tex.sc`. New ones go after everything that's already there.
 */
internal object IconSheet {
    private const val MAIN = "sc/ui.sc"
    private const val TEXTURE = "sc/ui_tex.sc"

    /** Where the game's own icons are, around the point they're placed by. */
    private class Kind(val suffix: String, val left: Int, val framesPerSecond: Int) {
        val width = RIGHT - left
        val pixelWidth = (width * DENSITY).roundToInt()
    }
    private val KINDS = listOf(Kind("_small", -134, 60), Kind("_big", -201, 60))
    private const val RIGHT = 114
    private const val TOP = -134
    private const val BOTTOM = 133

    /** The game's icons have three pixels for every two units. */
    private const val DENSITY = 1.5
    private val ROW = ((BOTTOM - TOP) * DENSITY).roundToInt()

    /** Clear pixels between icons, so neighbours never shine through. */
    private const val GAP = 4
    private val SHEET_WIDTH = KINDS.sumOf { it.pixelWidth + GAP }

    /** Rows on one texture, which keeps it below 2048 pixels. */
    private const val MAX_ROWS = 5

    fun fits(files: GameFiles, icon: String): Boolean = try {
        val main = files.read(MAIN)
        // The texture file is big, so only its presence is checked.
        main != null && TEXTURE in files.list("sc") && Contents(ScFile.unpack(main)).let { found ->
            found.lastTexture != null && KINDS.all { icon + it.suffix in found.names }
        }
    } catch (_: RuntimeException) {
        false
    } catch (_: java.io.IOException) {
        false
    }

    /** Every picture in the menus' sheet, or null when there's no such file to read. */
    fun names(files: GameFiles): Set<String>? = try {
        files.read(MAIN)?.let { Contents(ScFile.unpack(it)).names }
    } catch (_: RuntimeException) {
        null
    } catch (_: java.io.IOException) {
        null
    }

    /** The changed files for a game that also has [icons], by name. */
    fun add(files: GameFiles, icons: Map<String, Picture>): Map<String, ByteArray> = try {
        val sheets = icons.values.chunked(MAX_ROWS).map(::sheet)
        val main = withIcons(ScFile.unpack(files.read(MAIN)!!), icons.keys.toList(), sheets)
        mapOf(MAIN to ScFile.pack(main.size) { it.write(main) }, TEXTURE to withSheets(files.read(TEXTURE)!!, sheets))
    } catch (e: RuntimeException) {
        throw BrawlerMakerException(FAILED, e)
    } catch (e: java.io.IOException) {
        throw BrawlerMakerException(FAILED, e)
    }
    private const val FAILED = "The portraits can't be added to this version of the game. Use the game's own icons instead."

    /** What has to be known about `ui.sc` to add something to it. */
    private class Contents(data: ByteBuffer) {
        val names = HashSet<String>()
        /** Where the names' numbers, the names, and the chunks end. */
        val idsEnd: Int
        val namesEnd: Int
        val end: Int
        /** Start of the last texture, which has no pixels here because they're in the other file. */
        var lastTexture: Int? = null
        var maxId = 0

        init {
            data.position(COUNTS)
            val ids = List(data.getShort().toInt() and 0xFFFF) { data.getShort().toInt() and 0xFFFF }
            maxId = ids.maxOrNull() ?: 0
            idsEnd = data.position()
            repeat(ids.size) {
                val length = data.get().toInt() and 0xFF
                if (length < 0xFF) names += ByteArray(length).also(data::get).toString(Charsets.UTF_8)
            }
            namesEnd = data.position()
            while (true) {
                val at = data.position()
                val tag = data.get().toInt() and 0xFF
                val size = data.getInt()
                if (tag == 0) { end = at; break }
                if (tag in ScFile.TEXTURES) lastTexture = at.takeIf { size == PLACEHOLDER }
                // Everything that can be shown starts with its number. Matrices and colors don't.
                else if (tag != 8 && tag != 9 && size >= 2) maxId = max(maxId, data.getShort(data.position()).toInt() and 0xFFFF)
                data.position(at + 5 + size)
            }
        }
    }
    private const val COUNTS = 17
    private const val PLACEHOLDER = 5

    private fun withIcons(data: ByteBuffer, icons: List<String>, sheets: List<Picture>): ByteArray {
        val found = Contents(data)
        val old = data.array()
        val texturesEnd = requireNotNull(found.lastTexture) { "no separate textures" } + 5 + PLACEHOLDER
        val clips = icons.flatMap { icon -> KINDS.map { icon + it.suffix } }
        val firstShape = found.maxId + 1
        val firstClip = firstShape + clips.size
        require(firstClip + clips.size < 0xFFFF) { "too many shapes" }
        val textures = data.getShort(4).toInt() and 0xFFFF
        require(textures + sheets.size <= 0xFF) { "too many textures" }

        val counts = ByteBuffer.wrap(old.copyOf(COUNTS)).order(ByteOrder.LITTLE_ENDIAN)
        listOf(0 to clips.size, 2 to clips.size, 4 to sheets.size).forEach { (at, more) -> counts.putShort(at, (counts.getShort(at) + more).toShort()) }

        val out = ByteArrayOutputStream(old.size + clips.size * 200)
        fun copy(from: Int, to: Int) = out.write(old, from, to - from)
        out.write(counts.array())
        out.write(bytes(2) { putShort((data.getShort(COUNTS) + clips.size).toShort()) })
        copy(COUNTS + 2, found.idsEnd)
        clips.indices.forEach { out.write(bytes(2) { putShort((firstClip + it).toShort()) }) }
        copy(found.idsEnd, found.namesEnd)
        for (name in clips) name.toByteArray().let { require(it.size < 0xFF); out.write(it.size); out.write(it) }
        copy(found.namesEnd, texturesEnd)
        for (sheet in sheets) out.write(chunk(old[found.lastTexture!!].toInt(), PLACEHOLDER) { size(sheet) })
        copy(texturesEnd, found.end)
        clips.indices.forEach { i ->
            val kind = KINDS[i % KINDS.size]
            val icon = i / KINDS.size
            out.write(shape(firstShape + i, textures + icon / MAX_ROWS, kind, icon % MAX_ROWS, sheets[icon / MAX_ROWS]))
        }
        clips.indices.forEach { out.write(clip(firstClip + it, firstShape + it, KINDS[it % KINDS.size])) }
        copy(found.end, found.end + 5)
        return out.toByteArray()
    }

    /** A rectangle that shows [kind]'s place in [row]. */
    private fun shape(id: Int, texture: Int, kind: Kind, row: Int, sheet: Picture): ByteArray {
        val x = KINDS.takeWhile { it != kind }.sumOf { it.pixelWidth + GAP }
        val us = listOf(x + 0.5, x + kind.pixelWidth - 0.5).map { it / sheet.width }
        val vs = (row * (ROW + GAP)).let { listOf(it + 0.5, it + ROW - 0.5) }.map { it / sheet.height }
        val corners = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1)
        val piece = chunk(22, 2 + corners.size * 12) {
            put(texture.toByte()).put(corners.size.toByte())
            for ((h, v) in corners) putInt((if (h == 0) kind.left else RIGHT) * 20).putInt((if (v == 0) TOP else BOTTOM) * 20)
            for ((h, v) in corners) putShort((us[h] * 65535).roundToInt().toShort()).putShort((vs[v] * 65535).roundToInt().toShort())
        }
        return chunk(18, 6 + piece.size + 5) {
            putShort(id.toShort()).putShort(1).putShort(corners.size.toShort()).put(piece).put(END)
        }
    }

    /** A clip of one frame, just like the ones of the game's own icons. */
    private fun clip(id: Int, shape: Int, kind: Kind) = chunk(12, 34) {
        putShort(id.toShort()).put(kind.framesPerSecond.toByte()).putShort(1)
        putInt(1).putShort(0).putShort(-1).putShort(-1) // The shape as it is, without a matrix or color.
        putShort(1).putShort(shape.toShort()).put(0).put(-1)
        put(11).putInt(3).putShort(1).put(-1).put(END)
    }

    /** The texture file with [sheets] at the end. It holds over 100 MB of pixels, so it's never all in memory. */
    private fun withSheets(packed: ByteArray, sheets: List<Picture>): ByteArray {
        val (input, size) = ScFile.open(packed)
        input.use {
            val first = input.read()
            val tag = if (first in ScFile.TILED) first else 1
            val more = sheets.sumOf { 5 + PLACEHOLDER + it.pixels.size * 4 }
            return ScFile.pack(size + more) { out ->
                out.write(first)
                val buffer = ByteArray(1 shl 16)
                var left = size - 1 - END.size
                while (left > 0) {
                    val count = input.read(buffer, 0, min(left, buffer.size))
                    require(count > 0) { "cut off" }
                    out.write(buffer, 0, count)
                    left -= count
                }
                require(input.readBytes().contentEquals(END)) { "no end" }
                for (sheet in sheets) out.write(chunk(tag, PLACEHOLDER + sheet.pixels.size * 4) { size(sheet); pixels(sheet, tag in ScFile.TILED) })
                out.write(END)
            }
        }
    }

    private fun ByteBuffer.size(sheet: Picture) { put(0).putShort(sheet.width.toShort()).putShort(sheet.height.toShort()) }

    private fun ByteBuffer.pixels(sheet: Picture, tiled: Boolean) {
        val tile = if (tiled) ScFile.TILE else max(sheet.width, sheet.height)
        for (top in 0 until sheet.height step tile) for (left in 0 until sheet.width step tile) {
            for (y in top until min(top + tile, sheet.height)) for (x in left until min(left + tile, sheet.width)) {
                val color = sheet[x, y]
                putInt(color and 0xFF00FF00.toInt() or (color and 0xFF shl 16) or (color ushr 16 and 0xFF))
            }
        }
    }

    /** All sizes of up to [MAX_ROWS] icons, one below the other. */
    private fun sheet(icons: List<Picture>): Picture {
        val out = IntArray(SHEET_WIDTH * (ROW + GAP) * icons.size)
        icons.forEachIndexed { row, icon ->
            var left = 0
            for (kind in KINDS) {
                val fitted = fit(icon, kind.pixelWidth, ROW)
                for (y in 0 until ROW) fitted.pixels.copyInto(out, (row * (ROW + GAP) + y) * SHEET_WIDTH + left, y * kind.pixelWidth, (y + 1) * kind.pixelWidth)
                left += kind.pixelWidth + GAP
            }
        }
        return Picture(SHEET_WIDTH, (ROW + GAP) * icons.size, out)
    }

    /**
     * [icon] in a space of [width] by [height]. A cut-out stays whole and stands on the bottom, like the game's own
     * portraits. A full picture covers everything instead, because empty edges would look broken.
     */
    fun fit(icon: Picture, width: Int, height: Int): Picture {
        val scales = listOf(width.toDouble() / icon.width, height.toDouble() / icon.height)
        val cutOut = icon.pixels.any { it ushr 24 < 128 }
        val scale = if (cutOut) scales.min() else scales.max()
        val scaled = icon.premultiplied().resized(max(1, (icon.width * scale).roundToInt()), max(1, (icon.height * scale).roundToInt()))
        val left = (width - scaled.width) / 2
        val top = if (cutOut) height - scaled.height else (height - scaled.height) / 2
        return Picture(width, height, IntArray(width * height) { i ->
            val x = i % width - left
            val y = i / width - top
            if (x in 0 until scaled.width && y in 0 until scaled.height) scaled[x, y] else 0
        })
    }

    private val END = ByteArray(5)
    private fun bytes(size: Int, write: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(write).also { check(!it.hasRemaining()) }.array()
    private fun chunk(tag: Int, size: Int, write: ByteBuffer.() -> Unit) = bytes(5 + size) { put(tag.toByte()).putInt(size); write() }
}
