package com.angelfirela.brawlermaker.core

import java.io.File
import java.util.zip.ZipFile

/** Read access to a game's `assets/` directory. */
interface GameFiles {
    /** Paths relative to `assets/`, always with forward slashes. */
    fun list(directory: String): List<String>
    fun read(path: String): ByteArray?

    /** Those of [paths] that exist. */
    fun readAll(paths: List<String>): Map<String, ByteArray> = paths.mapNotNull { path -> read(path)?.let { path to it } }.toMap()
}

/** A whole game, or just a ZIP that has its `csv_logic` and `localization` folders somewhere inside. */
class ApkGameFiles(private val apk: File) : GameFiles {
    private val names by lazy { ZipFile(apk).use { zip -> zip.entries().asSequence().map { it.name }.toList() } }
    private val prefix by lazy {
        val marker = "csv_logic/characters.csv"
        if ("assets/$marker" in names) "assets/"
        else names.firstOrNull { it == marker || it.endsWith("/$marker") }?.removeSuffix(marker) ?: "assets/"
    }

    /** False for a ZIP of loose files, which can't be turned into an installable game. */
    val isApk: Boolean get() = "AndroidManifest.xml" in names

    /** True when the game only has 32-bit code, which some recent phones can't run. */
    val is32BitOnly: Boolean get() = names.any { it.startsWith("lib/armeabi") } && names.none { it.startsWith("lib/arm64") }

    override fun list(directory: String): List<String> =
        names.filter { it.startsWith("$prefix$directory/") && !it.endsWith("/") }.map { it.removePrefix(prefix) }

    override fun read(path: String): ByteArray? = ZipFile(apk).use { zip ->
        zip.getEntry(prefix + path)?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } }
    }

    override fun readAll(paths: List<String>): Map<String, ByteArray> = ZipFile(apk).use { zip ->
        paths.mapNotNull { path -> zip.getEntry(prefix + path)?.let { entry -> path to zip.getInputStream(entry).use { it.readBytes() } } }.toMap()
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
