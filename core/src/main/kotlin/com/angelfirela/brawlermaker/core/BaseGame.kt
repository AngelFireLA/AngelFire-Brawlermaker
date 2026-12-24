package com.angelfirela.brawlermaker.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** Where the base game comes from. */
object BaseGame {
    const val PAGE_URL = "https://www.mediafire.com/file/8sqpv4d3iupl6pc/BrawlStars-v29-Offline.apk"
    const val SIZE_LABEL = "155 MB"
    private const val ATTEMPTS = 4
    private const val RETRY_DELAY_MS = 1000L
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"

    /** Downloads the base game to [target]. [onProgress] gets a fraction, and may throw to cancel. */
    fun download(target: File, onProgress: (Float) -> Unit) = replace(target) { part ->
        val page = retrying { open(PAGE_URL).use { it.inputStream.readBytes().toString(Charsets.UTF_8) } }
        val link = directLink(page)
            ?: throw BrawlerMakerException("MediaFire didn't give a download link. Open the page and pick the APK yourself.")
        fetch(link, part, onProgress = onProgress)
    }

    /** Copies a user-picked game to [target]. [anyVersion] also allows older games and ZIPs of loose CSV files. */
    fun import(source: InputStream, size: Long, target: File, anyVersion: Boolean = false, onProgress: (Float) -> Unit) = replace(target, anyVersion) { part ->
        part.outputStream().use { out -> copy(source, out) { done -> if (size > 0) onProgress(fraction(done, size)) } }
    }

    /** Fetches [link], picking up where it left off when the connection drops, as phones' often do. */
    internal fun fetch(
        link: String, part: File, webPage: String = "MediaFire sent a web page instead of the APK. Open the page and pick the APK yourself.", onProgress: (Float) -> Unit,
    ) {
        var done = 0L
        retrying(madeProgress = { part.length() > done }) {
            done = part.length()
            open(link, from = done).use { connection ->
                if (connection.contentType.orEmpty().startsWith("text/")) {
                    throw BrawlerMakerException(webPage)
                }
                // 200 instead of 206 means the server ignored the offset and is starting over.
                val start = if (connection.responseCode == HttpURLConnection.HTTP_PARTIAL) done else 0L
                val length = connection.contentLengthLong
                val size = if (length >= 0) start + length else -1L
                FileOutputStream(part, start > 0).use { out ->
                    copy(connection.inputStream, out) { if (size > 0) onProgress(fraction(start + it, size)) }
                }
                if (size > 0 && part.length() != size) throw IOException("Connection closed early")
            }
        }
    }

    /** Works next to [target] and checks the result is usable, so a bad file never replaces a good one. */
    private fun replace(target: File, anyVersion: Boolean = false, fill: (File) -> Unit) {
        target.absoluteFile.parentFile.mkdirs()
        val part = File(target.path + ".part").apply { delete() }
        try {
            fill(part)
            try {
                val files = ApkGameFiles(part)
                val oldLayout = GameData.load(files).oldLayout
                if (!anyVersion && oldLayout) throw BrawlerMakerException("That's an older version of the game. You can use it under Advanced.")
                if (!anyVersion && !files.isApk) throw BrawlerMakerException("That's a ZIP of game files, not an APK. You can use it under Advanced.")
            } catch (e: IOException) {
                throw BrawlerMakerException("That file isn't a valid APK or ZIP.", e)
            }
            target.delete()
            if (!part.renameTo(target)) throw BrawlerMakerException("Couldn't save the base game.")
        } finally {
            part.delete()
        }
    }

    /** Gives up after [ATTEMPTS] failures in a row; getting further resets the count. */
    private fun <T> retrying(madeProgress: () -> Boolean = { false }, work: () -> T): T {
        var failures = 0
        while (true) {
            try {
                return work()
            } catch (e: IOException) {
                failures = if (madeProgress()) 1 else failures + 1
                if (failures >= ATTEMPTS) {
                    throw BrawlerMakerException("The download keeps failing. Check your internet connection and free space, then try again.", e)
                }
                Thread.sleep(RETRY_DELAY_MS * failures)
            }
        }
    }

    private inline fun copy(input: InputStream, out: OutputStream, onCopied: (Long) -> Unit) {
        val buffer = ByteArray(1 shl 16)
        var done = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            done += read
            onCopied(done)
        }
    }

    private fun fraction(done: Long, size: Long) = (done.toFloat() / size).coerceAtMost(1f)

    internal fun directLink(page: String): String? {
        Regex("data-scrambled-url=\"([^\"]+)\"").find(page)?.let {
            val decoded = runCatching { Base64.getDecoder().decode(it.groupValues[1]).toString(Charsets.UTF_8) }.getOrNull()
            if (decoded?.startsWith("https://") == true) return decoded
        }
        return Regex("https://download[0-9]*\\.mediafire\\.com/[^\"'\\s]+").find(page)?.value
    }

    private fun open(url: String, from: Long = 0): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.setRequestProperty("User-Agent", USER_AGENT)
        if (from > 0) connection.setRequestProperty("Range", "bytes=$from-")
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
        return connection
    }

    private inline fun <T> HttpURLConnection.use(block: (HttpURLConnection) -> T): T =
        try { block(this) } finally { disconnect() }
}
