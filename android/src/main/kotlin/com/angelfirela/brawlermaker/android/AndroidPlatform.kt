package com.angelfirela.brawlermaker.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.angelfirela.brawlermaker.core.BrawlerMakerException
import com.angelfirela.brawlermaker.ui.PickedFile
import com.angelfirela.brawlermaker.ui.Platform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class AndroidPlatform(private val context: Context) : Platform {
    var activity: MainActivity? = null
    private var pending: CompletableDeferred<Uri?>? = null

    override val storage: File = context.filesDir
    override val about = "Brawler Maker ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}, " +
        "${Build.SUPPORTED_ABIS.joinToString()}, ${Runtime.getRuntime().maxMemory() / 1024 / 1024} MB for apps"
    override val canInstall = true

    // Shown for games that only contain 32-bit code, which some recent phones can't run at all.
    override val deviceWarning: String? = if (Build.SUPPORTED_32_BIT_ABIS.isNotEmpty()) null else {
        "This phone only runs 64-bit apps, and this version of Brawl Stars is a 32-bit game. " +
            "You can build it here, but you'll need another phone to play it."
    }

    override suspend fun openFile(title: String, extensions: List<String>): PickedFile? {
        val uri = ask { it.launchOpen() } ?: return null
        val (name, size) = describe(uri)
        return PickedFile(name, size) {
            context.contentResolver.openInputStream(uri) ?: throw IOException("Couldn't open $name")
        }
    }

    override suspend fun saveFile(suggestedName: String, source: File): String? {
        val uri = ask { it.launchSave(suggestedName) } ?: return null
        withContext(Dispatchers.IO) {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Couldn't write the file")
            out.use { target -> source.inputStream().use { it.copyTo(target) } }
        }
        return describe(uri).first
    }

    fun onOpened(uri: Uri?) {
        pending?.complete(uri)
        pending = null
    }

    override fun openUrl(url: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "No browser is installed.")

    override fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(intent, "This device can't install APKs. Save the APK instead.")
    }

    override fun keepAwake(on: Boolean) {
        activity?.keepScreenOn(on)
    }

    private suspend fun ask(launch: (MainActivity) -> Unit): Uri? {
        val activity = activity ?: return null
        pending?.complete(null)
        val answer = CompletableDeferred<Uri?>().also { pending = it }
        try {
            launch(activity)
        } catch (e: ActivityNotFoundException) {
            pending = null
            throw BrawlerMakerException("This device has no file picker.", e)
        }
        return answer.await()
    }

    private fun start(intent: Intent, failure: String) {
        try {
            activity?.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            throw BrawlerMakerException(failure, e)
        }
    }

    private fun describe(uri: Uri): Pair<String, Long> {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                return (cursor.getString(0) ?: "file") to (if (cursor.isNull(1)) -1L else cursor.getLong(1))
            }
        }
        return (uri.lastPathSegment ?: "file") to -1L
    }
}
