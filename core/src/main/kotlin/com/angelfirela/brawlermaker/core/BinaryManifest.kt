package com.angelfirela.brawlermaker.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** An `AndroidManifest.xml` as it is inside an APK. Only knows enough to add a content provider to it. */
internal class BinaryManifest(bytes: ByteArray) {
    private class Chunk(val type: Int, val data: ByteBuffer)

    private val strings: MutableList<String>
    /** What the first strings mean to Android: they are the names of its own attributes. */
    private val attributeIds: MutableList<Int>
    private val chunks = ArrayList<Chunk>()

    init {
        val file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size > 8 && file.getShort(0).toInt() == XML) { "Not a binary manifest" }
        var pool: MutableList<String>? = null
        var ids: MutableList<Int> = ArrayList()
        var at = 8
        while (at + 8 <= bytes.size) {
            val type = file.getShort(at).toInt() and 0xFFFF
            val size = file.getInt(at + 4)
            require(size >= 8 && at + size <= bytes.size) { "Damaged manifest" }
            val data = ByteBuffer.wrap(bytes.copyOfRange(at, at + size)).order(ByteOrder.LITTLE_ENDIAN)
            when (type) {
                STRINGS -> pool = readStrings(data)
                ATTRIBUTE_IDS -> ids = MutableList(size / 4 - 2) { data.getInt(8 + it * 4) }
                in NAMESPACE_START..TEXT -> chunks += Chunk(type, data)
                else -> throw IllegalArgumentException("Unknown part $type in the manifest")
            }
            at += size
        }
        strings = requireNotNull(pool) { "No strings in the manifest" }
        attributeIds = ids
    }

    /** The app's id, such as `com.fridacat.v29`. */
    val packageName: String = run {
        val manifest = chunks.first { it.type == ELEMENT_START }.data
        val spot = attributes(manifest).first { strings[manifest.getInt(it + 4)] == "package" }
        strings[manifest.getInt(spot + 8)]
    }

    operator fun contains(text: String) = text in strings

    /** Adds a provider that only the app itself can use. */
    fun addProvider(className: String, authority: String) {
        // In the order Android expects them: by id.
        val attributes = listOf("name" to NAME, "exported" to EXPORTED, "authorities" to AUTHORITIES)
        attributes.forEach { (name, id) -> if (id !in attributeIds) addAttributeName(name, id) }
        val android = string(ANDROID)
        val provider = string("provider")
        val values = listOf(string(className), -1, string(authority))
        val start = chunk(ELEMENT_START, 36 + 20 * attributes.size) {
            putInt(-1).putInt(provider)
            putShort(20).putShort(20).putShort(attributes.size.toShort()).putShort(0).putShort(0).putShort(0)
            attributes.forEachIndexed { i, (_, id) ->
                val text = values[i]
                putInt(android).putInt(attributeIds.indexOf(id)).putInt(text)
                putShort(8).put(0).put(if (text >= 0) TYPE_STRING else TYPE_BOOLEAN).putInt(if (text >= 0) text else 0)
            }
        }
        val end = chunk(ELEMENT_END, 24) { putInt(-1).putInt(provider) }
        val application = chunks.indexOfLast { it.type == ELEMENT_END && strings[it.data.getInt(20)] == "application" }
        require(application >= 0) { "No application in the manifest" }
        chunks.addAll(application, listOf(start, end))
    }

    fun toBytes(): ByteArray {
        val pool = writeStrings()
        val ids = ByteBuffer.allocate(8 + attributeIds.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        ids.putShort(ATTRIBUTE_IDS.toShort()).putShort(8).putInt(ids.capacity())
        attributeIds.forEach(ids::putInt)
        val size = 8 + pool.size + ids.capacity() + chunks.sumOf { it.data.capacity() }
        val out = ByteArrayOutputStream(size)
        out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putShort(XML.toShort()).putShort(8).putInt(size).array())
        out.write(pool)
        out.write(ids.array())
        chunks.forEach { out.write(it.data.array()) }
        return out.toByteArray()
    }

    private fun chunk(type: Int, size: Int, fill: ByteBuffer.() -> Unit): Chunk {
        val data = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        data.putShort(type.toShort()).putShort(16).putInt(size).putInt(0).putInt(-1) // line and comment
        data.fill()
        return Chunk(type, data)
    }

    private fun string(text: String): Int = strings.indexOf(text).takeIf { it >= 0 } ?: strings.size.also { strings += text }

    /** Names of Android's attributes must come before all other strings, so the others move up one. */
    private fun addAttributeName(name: String, id: Int) {
        val spot = attributeIds.size
        attributeIds += id
        strings.add(spot, name)
        for (chunk in chunks) {
            val data = chunk.data
            fun shift(at: Int) { if (data.getInt(at) >= spot) data.putInt(at, data.getInt(at) + 1) }
            shift(12) // comment
            shift(16)
            when (chunk.type) {
                TEXT -> if (data.get(23) == TYPE_STRING) shift(24)
                else -> shift(20)
            }
            if (chunk.type == ELEMENT_START) for (at in attributes(data)) {
                shift(at); shift(at + 4); shift(at + 8)
                if (data.get(at + 15) == TYPE_STRING) shift(at + 16)
            }
        }
    }

    /** Where each attribute of an element starts. */
    private fun attributes(element: ByteBuffer): List<Int> {
        val start = 16 + (element.getShort(24).toInt() and 0xFFFF)
        val size = element.getShort(26).toInt() and 0xFFFF
        return List(element.getShort(28).toInt() and 0xFFFF) { start + it * size }
    }

    private fun readStrings(data: ByteBuffer): MutableList<String> {
        val count = data.getInt(8)
        require(data.getInt(12) == 0) { "Styled text in the manifest" }
        val utf8 = data.getInt(16) and UTF8 != 0
        val start = data.getInt(20)
        return MutableList(count) { i ->
            var at = start + data.getInt(28 + i * 4)
            if (utf8) {
                fun length(): Int { // One or two bytes
                    val first = data.get(at++).toInt() and 0xFF
                    return if (first and 0x80 == 0) first else (first and 0x7F shl 8) or (data.get(at++).toInt() and 0xFF)
                }
                length() // In characters
                val size = length()
                String(data.array(), at, size, Charsets.UTF_8)
            } else {
                val first = data.getShort(at).toInt() and 0xFFFF
                at += 2
                val size = if (first and 0x8000 == 0) first else ((first and 0x7FFF shl 16) or (data.getShort(at).toInt() and 0xFFFF)).also { at += 2 }
                String(data.array(), at, size * 2, Charsets.UTF_16LE)
            }
        }
    }

    private fun writeStrings(): ByteArray {
        val text = ByteArrayOutputStream()
        val starts = strings.map { string ->
            require(string.length < 0x8000) { "Text in the manifest is too long" }
            text.size().also {
                text.write(string.length and 0xFF); text.write(string.length shr 8)
                text.write(string.toByteArray(Charsets.UTF_16LE))
                text.write(0); text.write(0)
            }
        }
        while (text.size() % 4 != 0) text.write(0)
        val start = 28 + strings.size * 4
        val out = ByteBuffer.allocate(start + text.size()).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(STRINGS.toShort()).putShort(28).putInt(out.capacity())
        out.putInt(strings.size).putInt(0).putInt(0).putInt(start).putInt(0)
        starts.forEach(out::putInt)
        return out.put(text.toByteArray()).array()
    }

    private companion object {
        const val XML = 0x0003
        const val STRINGS = 0x0001
        const val ATTRIBUTE_IDS = 0x0180
        const val NAMESPACE_START = 0x0100
        const val ELEMENT_START = 0x0102
        const val ELEMENT_END = 0x0103
        const val TEXT = 0x0104
        const val UTF8 = 0x100
        const val TYPE_STRING: Byte = 0x03
        const val TYPE_BOOLEAN: Byte = 0x12
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        const val NAME = 0x01010003
        const val EXPORTED = 0x01010010
        const val AUTHORITIES = 0x01010018
    }
}
