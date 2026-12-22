package com.angelfirela.brawlermaker.core

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Copies a ZIP while replacing or adding a few entries.
 *
 * Untouched entries are copied without being decompressed, which is what makes this quick enough for
 * phones, and keeps each entry's compression method (Android needs some of them left uncompressed).
 */
internal object ZipPatcher {
    private const val LOCAL_HEADER = 0x04034b50
    private const val CENTRAL_HEADER = 0x02014b50
    private const val END_OF_CENTRAL = 0x06054b50
    private const val STORED = 0
    private const val DEFLATED = 8
    private const val DOS_DATE_1980 = 0x0021

    private class Entry(
        val name: String, val nameBytes: ByteArray, val flags: Int, val method: Int, val time: Int, val date: Int,
        val crc: Int, val compressedSize: Long, val size: Long, val externalAttributes: Int, val headerOffset: Long,
    )

    fun patch(
        source: File,
        target: File,
        changes: Map<String, ByteArray>,
        drop: (String) -> Boolean,
        onProgress: (Float) -> Unit,
    ) {
        RandomAccessFile(source, "r").use { input ->
            val entries = readEntries(input).filterNot { drop(it.name) }
            val existing = entries.mapTo(HashSet()) { it.name }
            val added = changes.keys - existing
            val written = ArrayList<Entry>(entries.size + added.size)
            val total = entries.sumOf { it.compressedSize }.coerceAtLeast(1)
            var done = 0L

            CountingOutput(BufferedOutputStream(FileOutputStream(target), 1 shl 16)).use { out ->
                val buffer = ByteArray(1 shl 16)
                for (entry in entries) {
                    val change = changes[entry.name]
                    if (change != null) {
                        written += writeNew(out, entry.name, change, entry.method)
                    } else {
                        written += copy(input, out, entry, buffer)
                    }
                    done += entry.compressedSize
                    onProgress(done.toFloat() / total)
                }
                for (name in added) {
                    // Follow what the game does for its neighbours in the same directory.
                    val directory = name.substringBeforeLast('/') + "/"
                    val method = entries.firstOrNull { it.name.startsWith(directory) }?.method ?: DEFLATED
                    written += writeNew(out, name, changes.getValue(name), method)
                }
                writeCentralDirectory(out, written)
            }
        }
    }

    private fun readEntries(input: RandomAccessFile): List<Entry> {
        val tailSize = minOf(input.length(), 65557L).toInt()
        val tail = ByteArray(tailSize)
        input.seek(input.length() - tailSize)
        input.readFully(tail)
        val end = littleEndian(tail)
        val position = (tailSize - 22 downTo 0).firstOrNull { end.getInt(it) == END_OF_CENTRAL }
            ?: throw BrawlerMakerException("This file isn't a valid APK. It may be incomplete; try downloading it again.")
        val count = end.getShort(position + 10).toInt() and 0xFFFF
        val size = end.getInt(position + 12)
        val offset = end.getInt(position + 16).toLong() and 0xFFFFFFFFL
        if (count == 0xFFFF || offset == 0xFFFFFFFFL) throw BrawlerMakerException("ZIP64 APKs aren't supported.")

        val directory = ByteArray(size)
        input.seek(offset)
        input.readFully(directory)
        val data = littleEndian(directory)
        return buildList(count) {
            repeat(count) {
                if (data.getInt() != CENTRAL_HEADER) throw BrawlerMakerException("This APK is damaged.")
                data.position(data.position() + 4) // versions
                val flags = data.u16()
                val method = data.u16()
                val time = data.u16()
                val date = data.u16()
                val crc = data.getInt()
                val compressed = data.u32()
                val uncompressed = data.u32()
                val nameLength = data.u16()
                val extraLength = data.u16()
                val commentLength = data.u16()
                data.position(data.position() + 4) // disk number, internal attributes
                val attributes = data.getInt()
                val headerOffset = data.u32()
                val name = ByteArray(nameLength).also(data::get)
                data.position(data.position() + extraLength + commentLength)
                add(Entry(name.toString(Charsets.UTF_8), name, flags, method, time, date, crc, compressed, uncompressed, attributes, headerOffset))
            }
        }
    }

    private fun copy(input: RandomAccessFile, out: CountingOutput, entry: Entry, buffer: ByteArray): Entry {
        val header = ByteArray(30)
        input.seek(entry.headerOffset)
        input.readFully(header)
        val local = littleEndian(header)
        if (local.getInt(0) != LOCAL_HEADER) throw BrawlerMakerException("This APK is damaged.")
        val nameLength = local.getShort(26).toInt() and 0xFFFF
        val extraLength = local.getShort(28).toInt() and 0xFFFF
        input.seek(entry.headerOffset + 30 + nameLength + extraLength)

        // Sizes always go in the header, so the "sizes come later" flag has to be cleared.
        val result = Entry(
            entry.name, entry.nameBytes, entry.flags and 0x0008.inv(), entry.method, entry.time, entry.date,
            entry.crc, entry.compressedSize, entry.size, entry.externalAttributes, out.count,
        )
        writeLocalHeader(out, result)
        var remaining = entry.compressedSize
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
            if (read < 0) throw EOFException("Unexpected end of APK")
            out.write(buffer, 0, read)
            remaining -= read
        }
        return result
    }

    private fun writeNew(out: CountingOutput, name: String, content: ByteArray, method: Int): Entry {
        val data = if (method == STORED) content else ByteArrayOutputStream().also { bytes ->
            val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
            DeflaterOutputStream(bytes, deflater).use { it.write(content) }
            deflater.end()
        }.toByteArray()
        val entry = Entry(
            name, name.toByteArray(Charsets.UTF_8), 0x0800, if (method == STORED) STORED else DEFLATED, 0, DOS_DATE_1980,
            CRC32().apply { update(content) }.value.toInt(), data.size.toLong(), content.size.toLong(), 0, out.count,
        )
        writeLocalHeader(out, entry)
        out.write(data)
        return entry
    }

    private fun writeLocalHeader(out: OutputStream, entry: Entry) {
        val header = littleEndian(ByteArray(30))
        header.putInt(LOCAL_HEADER).putShort(20)
        putCommonFields(header, entry)
        header.putShort(0) // extra length
        out.write(header.array())
        out.write(entry.nameBytes)
    }

    private fun writeCentralDirectory(out: CountingOutput, entries: List<Entry>) {
        val start = out.count
        for (entry in entries) {
            val header = littleEndian(ByteArray(46))
            header.putInt(CENTRAL_HEADER).putShort(20).putShort(20)
            putCommonFields(header, entry)
            header.putShort(0).putShort(0).putShort(0).putShort(0) // extra, comment, disk, internal attributes
            header.putInt(entry.externalAttributes).putInt(entry.headerOffset.toInt())
            out.write(header.array())
            out.write(entry.nameBytes)
        }
        val size = out.count - start
        val end = littleEndian(ByteArray(22))
        end.putInt(END_OF_CENTRAL).putShort(0).putShort(0)
        end.putShort(entries.size.toShort()).putShort(entries.size.toShort())
        end.putInt(size.toInt()).putInt(start.toInt()).putShort(0)
        out.write(end.array())
    }

    private fun putCommonFields(header: ByteBuffer, entry: Entry) {
        header.putShort(entry.flags.toShort()).putShort(entry.method.toShort())
        header.putShort(entry.time.toShort()).putShort(entry.date.toShort())
        header.putInt(entry.crc).putInt(entry.compressedSize.toInt()).putInt(entry.size.toInt())
        header.putShort(entry.nameBytes.size.toShort())
    }

    private fun littleEndian(bytes: ByteArray) = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    private fun ByteBuffer.u16() = getShort().toInt() and 0xFFFF
    private fun ByteBuffer.u32() = getInt().toLong() and 0xFFFFFFFFL

    private class CountingOutput(private val out: OutputStream) : OutputStream() {
        var count = 0L
            private set

        override fun write(b: Int) { out.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); count += len }
        override fun flush() = out.flush()
        override fun close() = out.close()
    }
}
