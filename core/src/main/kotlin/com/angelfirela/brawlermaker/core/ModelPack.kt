package com.angelfirela.brawlermaker.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/** A model from the pack. [size] is the brawler size that makes it as big as in its own game. */
@Serializable
data class PackModel(val id: String, val name: String, val size: Int)

/**
 * Brawlers that are newer than v29, as an optional download: a ZIP with `index.json`, `models/<id>.glb` and
 * `pictures/<id>.png`. New ones only need a new file behind the same link, not a new version of the app.
 */
class ModelPack private constructor(private val file: File, val models: List<PackModel>) {
    fun model(id: String): ByteArray = read("models/$id.glb") ?: throw BrawlerMakerException("That model is missing. Download the newer brawlers again.")

    fun picture(id: String): ByteArray? = read("pictures/$id.png")

    private fun read(path: String): ByteArray? = ZipFile(file).use { zip -> zip.getEntry(path)?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } } }

    @Serializable
    private data class Index(val format: Int, val models: List<PackModel>)

    companion object {
        /** The file's id in its Google Drive link. The download is hidden while there is none. */
        const val DRIVE_ID = "1J9UqmxnuhfLXhGYCF0_qPzBIjEy1sUPi"
        val LINK = if (DRIVE_ID.isEmpty()) "" else "https://drive.usercontent.google.com/download?id=$DRIVE_ID&export=download&confirm=t"
        const val SIZE_LABEL = "60 MB"
        private const val FORMAT = 1
        private val json = Json { ignoreUnknownKeys = true }

        /** Downloads the pack to [target]. [onProgress] gets a fraction, and may throw to cancel. */
        fun download(target: File, link: String = LINK, onProgress: (Float) -> Unit): ModelPack {
            target.absoluteFile.parentFile.mkdirs()
            val part = File(target.path + ".part").apply { delete() }
            try {
                // Drive answers with a page when a file was downloaded too often that day.
                BaseGame.fetch(link, part, "Google Drive didn't send the models. It may have had too many downloads today, so try again tomorrow.", onProgress)
                open(part) // A bad file must never replace a good one.
                target.delete()
                if (!part.renameTo(target)) throw BrawlerMakerException("Couldn't save the newer brawlers.")
            } finally {
                part.delete()
            }
            return open(target)
        }

        fun open(file: File): ModelPack {
            val index = try {
                val text = ZipFile(file).use { zip -> zip.getEntry("index.json")?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } } }
                json.decodeFromString<Index>(text?.toString(Charsets.UTF_8) ?: throw IOException("no index"))
            } catch (e: IOException) {
                throw BrawlerMakerException("The newer brawlers are damaged. Download them again.", e)
            } catch (e: SerializationException) {
                throw BrawlerMakerException("The newer brawlers are damaged. Download them again.", e)
            }
            if (index.format > FORMAT) throw BrawlerMakerException("The newer brawlers need a newer version of the app.")
            return ModelPack(file, index.models.filter { model -> model.id.all { it.isLetterOrDigit() || it == '_' || it == '-' } })
        }
    }
}
