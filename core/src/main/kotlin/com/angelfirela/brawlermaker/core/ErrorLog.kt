package com.angelfirela.brawlermaker.core

import java.io.File
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Problems the app ran into, in a text file that people can send. [about] says which version and device it is. */
class ErrorLog(val file: File, private val about: String) {
    private val crashMarker = File(file.path + ".crashed")

    val isEmpty: Boolean get() = file.length() == 0L

    @Synchronized fun add(what: String, error: Throwable) {
        // Logging must never cause a problem itself, for example when the disk is full.
        runCatching {
            file.absoluteFile.parentFile.mkdirs()
            val before = if (file.isFile) file.readText().takeLast(MAX_LENGTH) else ""
            val time = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
            file.writeText("$before$time  $what\n$about\n${error.stackTraceToString().take(MAX_LENGTH / 4)}\n\n")
        }
    }

    /** Also writes down what makes the app stop. Android or Windows still handles it as usual after that. */
    fun catchCrashes() {
        val usual = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            add("Crashed", error)
            runCatching { crashMarker.createNewFile() }
            if (usual != null) usual.uncaughtException(thread, error) else error.printStackTrace()
        }
    }

    /** Whether the app crashed since this was last asked. */
    fun crashed(): Boolean = crashMarker.delete()

    private companion object { const val MAX_LENGTH = 200_000 }
}
