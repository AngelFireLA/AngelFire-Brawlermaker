package com.angelfirela.brawlermaker.core

import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.LZMAInputStream
import org.tukaani.xz.LZMAOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.DigestOutputStream
import java.security.MessageDigest

/**
 * The wrapping of the game's 2D files, in the version v29 and older use: "SC", a version, a checksum and then
 * LZMA data with a size that's shorter than usual. Inside are tagged chunks.
 */
internal object ScFile {
    val TEXTURES = setOf(1, 16, 19, 24, 27, 28, 29)

    /** Textures whose pixels are stored in squares of [TILE]. */
    val TILED = setOf(27, 28, 29)
    const val TILE = 32

    private const val HASH_SIZE = 16

    /** Small enough for any phone, and what the game's own files use. */
    private const val DICTIONARY = 1 shl 18

    fun unpack(bytes: ByteArray): ByteBuffer = ByteBuffer.wrap(open(bytes).first.use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)

    /** The contents and their size, for files that are too big to unpack in memory. */
    fun open(bytes: ByteArray): Pair<InputStream, Int> {
        val header = ByteBuffer.wrap(bytes)
        require(header.getShort().toInt() == 0x5343 && header.getInt() == 1) { "not an old .sc file" }
        val start = 10 + header.getInt()
        header.order(ByteOrder.LITTLE_ENDIAN)
        val size = header.getInt(start + 5)
        val input = ByteArrayInputStream(bytes, start + 9, bytes.size - start - 9)
        return LZMAInputStream(input, size.toLong(), bytes[start], header.getInt(start + 1)) to size
    }

    /** Packs the [size] bytes that [write] produces. */
    fun pack(size: Int, write: (OutputStream) -> Unit): ByteArray {
        val options = LZMA2Options(1).apply { dictSize = DICTIONARY }
        val packed = ByteArrayOutputStream(size / 8)
        val hash = MessageDigest.getInstance("MD5")
        val lzma = LZMAOutputStream(packed, options, false)
        write(DigestOutputStream(lzma, hash))
        lzma.finish() // Closing would flush it first, which it refuses to do.
        check(lzma.uncompressedSize == size.toLong()) { "wrong size" }
        val header = ByteBuffer.allocate(10 + HASH_SIZE + 9)
        header.putShort(0x5343).putInt(1).putInt(HASH_SIZE).put(hash.digest())
        header.order(ByteOrder.LITTLE_ENDIAN).put(lzma.props.toByte()).putInt(DICTIONARY).putInt(size)
        return header.array() + packed.toByteArray()
    }
}
