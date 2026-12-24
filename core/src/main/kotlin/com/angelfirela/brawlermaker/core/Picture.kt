package com.angelfirela.brawlermaker.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/** Pixels as 0xAARRGGBB, top row first. */
class Picture(val width: Int, val height: Int, val pixels: IntArray) {
    init { require(width > 0 && height > 0 && pixels.size == width * height) }

    operator fun get(x: Int, y: Int) = pixels[y * width + x]

    /** Averages when shrinking and blends when growing, so textures keep looking smooth. */
    fun resized(newWidth: Int, newHeight: Int): Picture {
        if (newWidth == width && newHeight == height) return this
        val out = IntArray(newWidth * newHeight)
        val stepX = width.toDouble() / newWidth
        val stepY = height.toDouble() / newHeight
        val samplesX = Math.ceil(stepX).toInt().coerceIn(1, 8)
        val samplesY = Math.ceil(stepY).toInt().coerceIn(1, 8)
        for (y in 0 until newHeight) for (x in 0 until newWidth) {
            val sum = IntArray(4)
            for (sy in 0 until samplesY) for (sx in 0 until samplesX) {
                val color = this[
                    ((x + (sx + 0.5) / samplesX) * stepX).toInt().coerceIn(0, width - 1),
                    ((y + (sy + 0.5) / samplesY) * stepY).toInt().coerceIn(0, height - 1),
                ]
                for (c in 0..3) sum[c] += color ushr (c * 8) and 0xFF
            }
            val count = samplesX * samplesY
            out[y * newWidth + x] = (0..3).fold(0) { color, c -> color or (((sum[c] + count / 2) / count) shl (c * 8)) }
        }
        return Picture(newWidth, newHeight, out)
    }

    /** This picture as a square portrait, placed the way the game will show it. */
    fun asPortrait(size: Int): Picture = IconSheet.fit(this, size, size).unmultiplied()

    /** A part of this picture, clear where it goes over the edge. */
    internal fun cut(left: Int, top: Int, newWidth: Int, newHeight: Int) = Picture(newWidth, newHeight, IntArray(newWidth * newHeight) { i ->
        val x = left + i % newWidth
        val y = top + i / newWidth
        if (x in 0 until width && y in 0 until height) this[x, y] else 0
    })

    /** This picture, made smaller if one of its sides is longer than [longest]. */
    fun within(longest: Int): Picture {
        val scale = longest.toDouble() / maxOf(width, height)
        if (scale >= 1) return this
        fun fit(side: Int) = Math.round(side * scale).toInt().coerceAtLeast(1)
        // Clear pixels have a color too, and it must not leak into the edges.
        return premultiplied().resized(fit(width), fit(height)).unmultiplied()
    }

    /** With colors multiplied by their opacity, which is how the game stores them. */
    internal fun premultiplied() = mapped { channel, alpha -> (channel * alpha + 127) / 255 }
    private fun unmultiplied() = mapped { channel, alpha -> if (alpha == 0) 0 else (channel * 255 / alpha).coerceAtMost(255) }

    private inline fun mapped(change: (Int, Int) -> Int) = Picture(width, height, IntArray(pixels.size) { i ->
        val alpha = pixels[i] ushr 24
        (0..2).fold(alpha shl 24) { all, c -> all or (change(pixels[i] ushr (c * 8) and 0xFF, alpha) shl (c * 8)) }
    })

    fun toPng(): ByteArray {
        val raw = ByteArray((width * 4 + 1) * height)
        var at = 0
        for (y in 0 until height) {
            raw[at++] = 0
            for (x in 0 until width) {
                val color = this[x, y]
                raw[at++] = (color shr 16).toByte(); raw[at++] = (color shr 8).toByte()
                raw[at++] = color.toByte(); raw[at++] = (color ushr 24).toByte()
            }
        }
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        fun chunk(tag: String, bytes: ByteArray) {
            data.writeInt(bytes.size)
            data.write(tag.toByteArray())
            data.write(bytes)
            data.writeInt(CRC32().apply { update(tag.toByteArray()); update(bytes) }.value.toInt())
        }
        data.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        chunk("IHDR", ByteBuffer.allocate(13).putInt(width).putInt(height).put(byteArrayOf(8, 6, 0, 0, 0)).array())
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val packed = ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (!deflater.finished()) packed.write(buffer, 0, deflater.deflate(buffer))
        deflater.end()
        chunk("IDAT", packed.toByteArray())
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    companion object {
        fun plain(color: Int, size: Int = 4) = Picture(size, size, IntArray(size * size) { color })

        /** Reads back what [toPng] made, which is all this app keeps. Other files give null. */
        fun fromPng(bytes: ByteArray): Picture? = try {
            val data = ByteBuffer.wrap(bytes)
            require(data.getLong() == PNG && data.getInt() == 13 && data.getInt() == 0x49484452)
            val width = data.getInt()
            val height = data.getInt()
            require(width in 1..4096 && height in 1..4096 && data.getInt() == 0x08060000 && data.get().toInt() == 0)
            data.getInt()
            val packed = data.getInt()
            require(data.getInt() == 0x49444154)
            val raw = ByteArray((width * 4 + 1) * height)
            val inflater = Inflater()
            try {
                inflater.setInput(bytes, data.position(), packed)
                var done = 0
                while (done < raw.size) done += inflater.inflate(raw, done, raw.size - done).also { require(it > 0) }
            } finally {
                inflater.end()
            }
            val rows = ByteBuffer.wrap(raw)
            Picture(width, height, IntArray(width * height) { i ->
                if (i % width == 0) require(rows.get().toInt() == 0)
                Integer.rotateRight(rows.getInt(), 8) // From RGBA to ARGB.
            })
        } catch (_: RuntimeException) {
            null
        } catch (_: DataFormatException) {
            null
        }

        private const val PNG = -0x76afb1b8f2f5e5f6L

        /** Reads one of the game's `.ktx` textures, taking the smallest version that is still [wanted] pixels wide. */
        fun fromKtx(bytes: ByteArray, wanted: Int): Picture? {
            if (bytes.size < 68) return null
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (data.getInt(28) != ETC1) return null
            var width = data.getInt(36)
            var height = data.getInt(40)
            var at = 64 + data.getInt(60)
            repeat(data.getInt(56).coerceAtLeast(1) - 1) {
                if (width / 2 < wanted || width <= 4 || height <= 4) return@repeat
                at += 4 + data.getInt(at)
                width /= 2; height /= 2
            }
            return etc1(bytes, at + 4, width, height)
        }

        private const val ETC1 = 0x8D64
        private val ETC1_STEPS = arrayOf(2 to 8, 5 to 17, 9 to 29, 13 to 42, 18 to 60, 24 to 80, 33 to 106, 47 to 183)

        private fun etc1(bytes: ByteArray, start: Int, width: Int, height: Int): Picture {
            val pixels = IntArray(width * height)
            val data = ByteBuffer.wrap(bytes)
            var at = start
            for (blockY in 0 until (height + 3) / 4) for (blockX in 0 until (width + 3) / 4) {
                val high = data.getInt(at)
                val low = data.getInt(at + 4)
                at += 8
                val base = Array(2) { IntArray(3) }
                for (c in 0..2) {
                    if (high and 2 != 0) {
                        val first = high ushr (27 - c * 8) and 31
                        val change = (high ushr (24 - c * 8) and 7).let { if (it > 3) it - 8 else it }
                        val second = first + change and 31
                        base[0][c] = first shl 3 or (first shr 2)
                        base[1][c] = second shl 3 or (second shr 2)
                    } else {
                        base[0][c] = (high ushr (28 - c * 8) and 15) * 17
                        base[1][c] = (high ushr (24 - c * 8) and 15) * 17
                    }
                }
                for (x in 0..3) for (y in 0..3) {
                    val px = blockX * 4 + x
                    val py = blockY * 4 + y
                    if (px >= width || py >= height) continue
                    val half = if (high and 1 != 0) y / 2 else x / 2
                    val (small, big) = ETC1_STEPS[high ushr (if (half == 0) 5 else 2) and 7]
                    val bit = x * 4 + y
                    val step = if (low ushr bit and 1 != 0) big else small
                    val change = if (low ushr (bit + 16) and 1 != 0) -step else step
                    fun channel(c: Int) = (base[half][c] + change).coerceIn(0, 255)
                    pixels[py * width + px] = (0xFF shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
                }
            }
            return Picture(width, height, pixels)
        }
    }
}
