package com.angelfirela.brawlermaker.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.angelfirela.brawlermaker.ui.AppState
import com.angelfirela.brawlermaker.ui.BrawlerMakerApp
import com.angelfirela.brawlermaker.ui.PickedFile
import com.angelfirela.brawlermaker.ui.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.Dimension
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.swing.JFileChooser
import javax.swing.UIManager

private val VERSION = System.getProperty("brawlermaker.version") ?: "dev"

fun main() {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    application {
        val platform = remember { DesktopPlatform() }
        val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
        val state = remember { AppState(platform, scope).apply { errors.catchCrashes() } }
        Window(
            onCloseRequest = ::exitApplication,
            title = "Brawler Maker",
            icon = painterResource("icon.png"),
            state = rememberWindowState(size = DpSize(1180.dp, 800.dp), position = WindowPosition.PlatformDefault),
            onKeyEvent = {
                val escape = it.key == Key.Escape && it.type == KeyEventType.KeyDown && state.canGoBack
                if (escape) state.back()
                escape
            },
        ) {
            DisposableEffect(Unit) {
                platform.window = window
                window.minimumSize = Dimension(420, 560)
                onDispose { scope.cancel() }
            }
            BrawlerMakerApp(state, VERSION)
        }
    }
}

private val isWindows = System.getProperty("os.name").startsWith("Windows")

private class DesktopPlatform : Platform {
    var window: Frame? = null

    override val storage = System.getenv("BRAWLERMAKER_HOME")?.let(::File) ?: when {
        System.getenv("LOCALAPPDATA") != null -> File(System.getenv("LOCALAPPDATA"), "BrawlerMaker")
        else -> File(System.getProperty("user.home"), ".local/share/BrawlerMaker")
    }
    override val about = "Brawler Maker $VERSION, ${System.getProperty("os.name")} ${System.getProperty("os.version")}"
    override val canInstall = false
    override val canPickFolder = true

    override suspend fun openFile(title: String, extensions: List<String>): PickedFile? {
        val dialog = FileDialog(window, title, FileDialog.LOAD).apply {
            // Windows uses this as the filter. On Linux it would be the name of a file.
            if (isWindows) file = extensions.joinToString(";") { "*.$it" }
            setFilenameFilter { _, name -> extensions.any { name.endsWith(".$it", ignoreCase = true) } }
            isVisible = true
        }
        val file = dialog.files.firstOrNull() ?: return null
        return PickedFile(file.name, file.length(), file::inputStream)
    }

    override suspend fun saveFile(suggestedName: String, source: File): String? {
        val dialog = FileDialog(window, "Save", FileDialog.SAVE).apply {
            file = suggestedName
            isVisible = true
        }
        val chosen = dialog.files.firstOrNull() ?: return null
        val target = if (chosen.extension.isEmpty()) File(chosen.path + "." + source.extension) else chosen
        withContext(Dispatchers.IO) { Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        return target.path
    }

    override suspend fun openFolder(): File? {
        val chooser = JFileChooser().apply {
            dialogTitle = "Choose the assets folder (the one with csv_logic in it)"
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        }
        return if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    override fun openUrl(url: String) {
        // Java can't open links on every Linux desktop.
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) Desktop.getDesktop().browse(URI(url))
        else ProcessBuilder("xdg-open", url).start()
    }

    override fun install(apk: File) = error("Not available on a computer")
}
