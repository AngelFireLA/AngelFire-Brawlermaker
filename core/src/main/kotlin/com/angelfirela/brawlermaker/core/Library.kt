package com.angelfirela.brawlermaker.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Base64
import java.util.UUID

/** The user's saved brawlers and textures, plus the base game, under one folder. */
class Library(val root: File) {
    val baseApk = File(root, "base.apk")

    /** A game of another version that the user brought, kept next to the normal one. */
    val otherGame = File(root, "other-game.apk")
    private val otherGameMarker = File(root, "use-other-game")

    /** The optional [ModelPack], once downloaded. */
    val modelPack = File(root, "newer-brawlers.zip")

    /** Whether [otherGame] is the one to open. Remembered between launches. */
    var usesOtherGame: Boolean
        get() = otherGameMarker.isFile && otherGame.isFile
        set(value) { if (value) otherGameMarker.writeText("") else otherGameMarker.delete() }
    val exports = File(root, "exports")
    private val brawlers = File(root, "brawlers")
    private val textures = File(root, "textures")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    /** Saved brawlers, oldest first. Unreadable files are left alone and skipped. */
    fun load(): List<Brawler> {
        val files = brawlers.listFiles { file -> file.extension == "json" }.orEmpty().sortedBy { it.lastModifiedOrCreated() }
        val found = files.mapNotNull { file -> runCatching { json.decodeFromString<Saved>(file.readText()).brawler }.getOrNull() }
        if (found.size == files.size) forgetModels(except = found.mapNotNull { it.customModel }.toSet())
        return found
    }

    /** Removes imported models that no brawler uses anymore, because they can be several megabytes each. */
    private fun forgetModels(except: Set<String>) {
        textures.listFiles { file -> file.extension == CustomModel.EXTENSION && file.name !in except }.orEmpty().forEach { it.delete() }
    }

    fun save(brawler: Brawler) {
        brawlers.mkdirs()
        val file = file(brawler)
        val created = runCatching { json.decodeFromString<Saved>(file.readText()).created }
            .getOrDefault(System.currentTimeMillis())
        val part = File(brawlers, "${brawler.id}.part")
        part.writeText(json.encodeToString(Saved.serializer(), Saved(created, brawler)))
        file.delete()
        check(part.renameTo(file)) { "Couldn't save ${brawler.name}" }
    }

    fun delete(brawler: Brawler) {
        file(brawler).delete()
    }

    /** Reads an imported texture or model. */
    fun readTexture(name: String): ByteArray? = File(textures, File(name).name).takeIf(File::isFile)?.readBytes()

    /** Stores an imported texture and returns the name to put in [Brawler.customTexture]. */
    fun importTexture(originalName: String, bytes: ByteArray): String {
        val extension = originalName.substringAfterLast('.', "").lowercase()
        if (extension !in TEXTURE_TYPES) {
            throw BrawlerMakerException("Textures must be ${TEXTURE_TYPES.joinToString { ".$it" }} files.")
        }
        if (bytes.isEmpty()) throw BrawlerMakerException("That texture file is empty.")
        textures.mkdirs()
        val name = "${UUID.randomUUID()}.$extension"
        File(textures, name).writeBytes(bytes)
        return name
    }

    /** Stores what [CustomModel.import] made and returns the name to put in [Brawler.customModel]. */
    fun saveModel(packed: ByteArray): String {
        textures.mkdirs()
        return "${UUID.randomUUID()}.${CustomModel.EXTENSION}".also { File(textures, it).writeBytes(packed) }
    }

    /** Stores [picture] small enough for an icon and returns the name to put in [Brawler.customPortrait]. */
    fun savePortrait(picture: Picture): String {
        textures.mkdirs()
        return "${UUID.randomUUID()}.png".also { File(textures, it).writeBytes(picture.within(PORTRAIT_SIZE).toPng()) }
    }

    /** A single file holding the brawler and everything that was imported for it, for sharing. */
    fun toShareFile(brawler: Brawler): ByteArray {
        fun packed(name: String?) = name?.let(::readTexture)?.let { Base64.getEncoder().encodeToString(it) }
        // Versions before models can still open the brawlers that don't use one.
        val format = if (brawler.customModel != null) FORMAT else FORMAT_WITHOUT_MODELS
        return json.encodeToString(Shared.serializer(), Shared(format, brawler, packed(brawler.customTexture), packed(brawler.customModel), packed(brawler.customPortrait))).toByteArray()
    }

    fun importShared(bytes: ByteArray): Brawler {
        val shared = try {
            json.decodeFromString(Shared.serializer(), bytes.toString(Charsets.UTF_8))
        } catch (e: SerializationException) {
            throw BrawlerMakerException("That isn't a Brawler Maker file.", e)
        } catch (e: IllegalArgumentException) {
            throw BrawlerMakerException("That isn't a Brawler Maker file.", e)
        }
        if (shared.format > FORMAT) throw BrawlerMakerException("That brawler was made with a newer version. Update the app first.")
        fun unpacked(text: String?, what: String) = text?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
            ?: throw BrawlerMakerException("That brawler's $what is missing from the file.")
        val model = shared.brawler.customModel?.let {
            val packed = unpacked(shared.model, "model")
            CustomModel.open(packed) // Someone else made this file, so make sure it can be used before keeping it.
            saveModel(packed)
        }
        val texture = shared.brawler.customTexture?.let { importTexture(it, unpacked(shared.texture, "texture")) }
        val portrait = shared.brawler.customPortrait?.let {
            savePortrait(Picture.fromPng(unpacked(shared.portrait, "portrait")) ?: throw BrawlerMakerException("That brawler's portrait is damaged."))
        }
        // A fresh id, so importing never overwrites one of the user's own brawlers.
        return shared.brawler.coerced().copy(id = UUID.randomUUID().toString(), customTexture = texture, customModel = model, customPortrait = portrait, includeInExport = true)
            .also(::save)
    }

    private fun file(brawler: Brawler) = File(brawlers, "${brawler.id}.json")
    private fun File.lastModifiedOrCreated() =
        runCatching { json.decodeFromString<Saved>(readText()).created }.getOrDefault(lastModified())

    @Serializable
    private data class Saved(val created: Long, val brawler: Brawler)

    @Serializable
    private data class Shared(val format: Int, val brawler: Brawler, val texture: String? = null, val model: String? = null, val portrait: String? = null)

    companion object {
        const val SHARE_EXTENSION = "brawler"
        val TEXTURE_TYPES = listOf("png", "ktx", "pvr")
        private const val PORTRAIT_SIZE = 640
        private const val FORMAT = 2
        private const val FORMAT_WITHOUT_MODELS = 1
    }
}
