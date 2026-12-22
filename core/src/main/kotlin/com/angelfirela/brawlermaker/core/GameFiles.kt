package com.angelfirela.brawlermaker.core

import java.io.File
import java.util.zip.ZipFile

/** Read access to a game's `assets/` directory. */
interface GameFiles {
    /** Paths relative to `assets/`, always with forward slashes. */
    fun list(directory: String): List<String>
    fun read(path: String): ByteArray?
}

class ApkGameFiles(private val apk: File) : GameFiles {
    override fun list(directory: String): List<String> = ZipFile(apk).use { zip ->
        zip.entries().asSequence()
            .map { it.name }
            .filter { it.startsWith("assets/$directory/") && !it.endsWith("/") }
            .map { it.removePrefix("assets/") }
            .toList()
    }

    override fun read(path: String): ByteArray? = ZipFile(apk).use { zip ->
        zip.getEntry("assets/$path")?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } }
    }
}

class FolderGameFiles(folder: File) : GameFiles {
    private val root = listOf(folder, File(folder, "assets"), folder.absoluteFile.parentFile ?: folder)
        .firstOrNull { File(it, "csv_logic").isDirectory } ?: folder

    override fun list(directory: String): List<String> =
        File(root, directory).listFiles().orEmpty().filter(File::isFile).map { "$directory/${it.name}" }.sorted()

    override fun read(path: String): ByteArray? = File(root, path).takeIf(File::isFile)?.readBytes()
}

/** A problem the user can understand and act on. */
class BrawlerMakerException(message: String, cause: Throwable? = null) : Exception(message, cause)
