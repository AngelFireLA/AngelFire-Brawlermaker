package com.angelfirela.brawlermaker.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.angelfirela.brawlermaker.core.Brawler
import com.angelfirela.brawlermaker.core.Rarity
import com.angelfirela.brawlermaker.ui.AppState
import com.angelfirela.brawlermaker.ui.BrawlerMakerApp
import com.angelfirela.brawlermaker.ui.ExportStatus
import com.angelfirela.brawlermaker.ui.GameStatus
import com.angelfirela.brawlermaker.ui.PickedFile
import com.angelfirela.brawlermaker.ui.Platform
import com.angelfirela.brawlermaker.ui.Screen
import com.angelfirela.brawlermaker.ui.Step
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Walks through the whole app at desktop and phone sizes and writes what it sees to build/screens. */
class ScreensTest {
    @get:Rule val temp = TemporaryFolder()
    private val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())
    private val saved = ArrayList<File>()

    private inner class FakePlatform(override val storage: File) : Platform {
        override val canInstall = false
        override val canPickFolder = true
        override suspend fun openFile(title: String, extensions: List<String>) = PickedFile(apk.name, apk.length(), apk::inputStream)
        override suspend fun saveFile(suggestedName: String, source: File) =
            File(temp.root, suggestedName).also { source.copyTo(it); saved += it }.path
        override fun openUrl(url: String) = Unit
        override fun install(apk: File) = Unit
    }

    private fun shoot(state: AppState, name: String) {
        val folder = File("build/screens").apply { mkdirs() }
        for ((kind, width, height, density) in listOf(Size("pc", 1180, 800, 1f), Size("phone", 824, 1784, 2f))) {
            ImageComposeScene(width, height, Density(density)) { BrawlerMakerApp(state, "test") }.use { scene ->
                scene.render(0)
                val image = scene.render(400_000_000)
                File(folder, "$name-$kind.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }
    }

    private data class Size(val kind: String, val width: Int, val height: Int, val density: Float)

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 60_000
        while (!runBlocking { withContext(Dispatchers.Swing) { condition() } }) {
            assertTrue("timed out waiting for $what", System.currentTimeMillis() < end)
            Thread.sleep(50)
        }
    }

    private fun ui(action: () -> Unit) = runBlocking { withContext(Dispatchers.Swing) { action() } }

    @Test fun `from an empty app to an exported game`() {
        assumeTrue("no test APK given", apk.isFile)
        lateinit var state: AppState
        ui { state = AppState(FakePlatform(temp.newFolder()), CoroutineScope(Dispatchers.Swing)) }
        waitFor("startup") { state.game == GameStatus.Missing }
        ui { shoot(state, "1-first-start") }

        ui { state.pickGame() }
        waitFor("the game to load") { state.data != null }
        ui {
            shoot(state, "2-empty")
            state.newBrawler()
            shoot(state, "3-basics-empty")
            state.update { dressedUp(state) }
            for (step in Step.entries) { state.step = step; shoot(state, "4-${step.ordinal}-${step.name.lowercase()}") }
            state.saveDraft()
            assertEquals(Screen.HOME, state.screen)
            state.duplicate(state.brawlers.single())
            state.toggle(state.brawlers.last())
            shoot(state, "5-home")
            state.delete(state.brawlers.last())
            shoot(state, "6-notice")
            state.back()
            shoot(state, "7-about".also { state.openAbout() })
            state.back()
            state.openExport()
            shoot(state, "8-export")
            state.exportApk()
        }
        waitFor("the export") { state.export !is ExportStatus.Running }
        ui { shoot(state, "9-done"); assertTrue(state.export.toString(), state.export is ExportStatus.Done) }

        ui { state.back(); state.share(state.brawlers.first()) }
        waitFor("sharing") { saved.isNotEmpty() }
        assertEquals("Time Master.brawler", saved.single().name)
    }

    private fun dressedUp(state: AppState): Brawler {
        val game = state.data!!
        val attack = game.styles.first { it.label == "COLT attack" }
        val superStyle = game.styles.first { it.label == "SHELLY super" }
        return state.draft!!.copy(
            name = "Time Master", title = "Fighter", rarity = Rarity.LEGENDARY, portrait = "Ninja", model = "NinjaDefault", texture = "NinjaDefault",
            description = "The Time Master is a watchmaker who made a deal with Star to get the power of time.",
            attack = game.skillFrom(attack, "Time Disease", "Six quick ticks."),
            superSkill = game.skillFrom(superStyle, "Infinite Bouncing", "Won't stop until it hits."),
        )
    }
}
