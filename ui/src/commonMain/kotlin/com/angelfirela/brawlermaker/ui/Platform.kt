package com.angelfirela.brawlermaker.ui

import java.io.File
import java.io.InputStream

class PickedFile(val name: String, val size: Long, val open: () -> InputStream)

/** The few things that differ between Windows and Android. */
interface Platform {
    /** Private folder for the base game and saved brawlers. */
    val storage: File

    /** Which version of the app this is and what it runs on, for the error log. */
    val about: String get() = ""

    /** True where an exported APK can be installed on this very device. */
    val canInstall: Boolean

    /** Something the user should know about this device before exporting, if anything. */
    val deviceWarning: String? get() = null

    /** Asks for a file. [extensions] is a hint; the result still has to be checked. Null when cancelled. */
    suspend fun openFile(title: String, extensions: List<String>): PickedFile?

    /** Asks where to save, copies [source] there and returns a readable location. Null when cancelled. */
    suspend fun saveFile(suggestedName: String, source: File): String?

    /** Asks for a folder of game files, or null when cancelled. Only called when [canPickFolder]. */
    suspend fun openFolder(): File? = null
    val canPickFolder: Boolean get() = false

    fun openUrl(url: String)
    fun install(apk: File)
    fun keepAwake(on: Boolean) {}
}
