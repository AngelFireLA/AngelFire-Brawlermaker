package com.angelfirela.brawlermaker.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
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
    private val v14 = File(System.getenv("BRAWLERMAKER_TEST_V14").orEmpty())
    private var picked = apk
    private val saved = ArrayList<File>()

    private inner class FakePlatform(override val storage: File) : Platform {
        override val canInstall = false
        override val canPickFolder = true
        override suspend fun openFile(title: String, extensions: List<String>) = PickedFile(picked.name, picked.length(), picked::inputStream)
        override suspend fun saveFile(suggestedName: String, source: File) =
            File(temp.root, suggestedName).also { source.copyTo(it); saved += it }.path
        override fun openUrl(url: String) = Unit
        override fun install(apk: File) = Unit
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun shoot(state: AppState, name: String, scrollDown: Boolean = false) {
        val folder = File("build/screens").apply { mkdirs() }
        for ((kind, width, height, density) in listOf(Size("pc", 1180, 800, 1f), Size("phone", 824, 1784, 2f))) {
            ImageComposeScene(width, height, Density(density)) { BrawlerMakerApp(state, "test") }.use { scene ->
                scene.render(0)
                if (scrollDown) {
                    scene.sendPointerEvent(PointerEventType.Scroll, Offset(width * 0.6f, height * 0.5f), Offset(0f, 200f))
                    for (frame in 1..60) scene.render(400_000_000L + frame * 16_000_000)
                }
                val image = scene.render(1_400_000_000)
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

    @Test fun `switching to another version and back`() {
        assumeTrue("no v14 files given", v14.isFile && apk.isFile)
        val storage = temp.newFolder()
        lateinit var state: AppState
        fun start() {
            ui { state = AppState(FakePlatform(storage), CoroutineScope(Dispatchers.Swing)) }
            waitFor("startup") { state.game !is GameStatus.Busy }
        }
        fun ready() = state.game as? GameStatus.Ready
        start()
        ui { state.pickGame() }
        waitFor("v29") { ready() != null }
        ui {
            for (style in listOf("SHELLY attack", "SURGE attack")) {
                state.newBrawler()
                val game = state.data!!
                state.update { copy(name = style.substringBefore(' '), attack = game.skillFrom(game.styles.first { it.label == style }, "", "")) }
                state.saveDraft()
            }
            assertEquals(2, state.selected.size)
            // The normal button must not swap v29 for something else.
            picked = v14
            state.pickGame()
        }
        waitFor("the refusal") { state.game is GameStatus.Failed }
        ui { shoot(state, "a1-refused"); state.pickOtherGame() }
        waitFor("v14") { ready()?.isOther == true }
        ui {
            assertEquals(22, state.data!!.heroes.size)
            assertEquals(listOf("SHELLY"), state.selected.map { it.name })
            assertEquals(listOf("SURGE"), state.leftOut.map { it.name })
            shoot(state, "a2-home-v14")
            state.showAdvanced = true
            shoot(state, "a5-advanced")
            state.showAdvanced = false
            state.openExport()
            shoot(state, "a3-export-v14")
            state.exportFiles()
        }
        waitFor("the export") { state.export is ExportStatus.Done }
        ui {
            state.back()
            state.edit(state.brawlers.first())
            state.step = Step.SUPER
            shoot(state, "a4-super-v14", scrollDown = true)
            state.back(); state.back(); state.back(); state.back()
        }
        start()
        ui {
            assertTrue("the choice is remembered", ready()!!.isOther)
            state.useDownloadedGame()
        }
        waitFor("v29 again") { ready()?.isOther == false }
        ui { assertEquals(2, state.selected.size); state.useOtherGame() }
        waitFor("v14 again") { ready()?.isOther == true }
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
