package com.angelfirela.brawlermaker.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.angelfirela.brawlermaker.core.ApkGameFiles
import com.angelfirela.brawlermaker.core.Brawler
import com.angelfirela.brawlermaker.core.ErrorLog
import com.angelfirela.brawlermaker.core.Move
import com.angelfirela.brawlermaker.core.Rarity
import com.angelfirela.brawlermaker.ui.AppState
import com.angelfirela.brawlermaker.ui.BrawlerMakerApp
import com.angelfirela.brawlermaker.ui.ExportStatus
import com.angelfirela.brawlermaker.ui.GameStatus
import com.angelfirela.brawlermaker.ui.PickedFile
import com.angelfirela.brawlermaker.ui.Platform
import com.angelfirela.brawlermaker.ui.Screen
import com.angelfirela.brawlermaker.ui.Step
import com.sun.net.httpserver.HttpServer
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
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.net.InetSocketAddress
import java.util.zip.ZipFile
import javax.imageio.ImageIO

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
    private fun shoot(state: AppState, name: String, scrollDown: Boolean = false, click: Offset? = null, waitMs: Long = 0) {
        val folder = File("build/screens").apply { mkdirs() }
        for ((kind, width, height, density) in listOf(Size("pc", 1180, 800, 1f), Size("phone", 824, 1784, 2f))) {
            ImageComposeScene(width, height, Density(density)) { BrawlerMakerApp(state, "test") }.use { scene ->
                scene.render(0)
                if (scrollDown) {
                    scene.sendPointerEvent(PointerEventType.Scroll, Offset(width * 0.6f, height * 0.5f), Offset(0f, 200f))
                    for (frame in 1..60) scene.render(400_000_000L + frame * 16_000_000)
                }
                if (click != null) for (type in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(
                        type, click * density, buttons = PointerButtons(isPrimaryPressed = type == PointerEventType.Press),
                        button = PointerButton.Primary.takeIf { type != PointerEventType.Move },
                    )
                    scene.render(1_300_000_000)
                }
                // 3D pictures are drawn in the background, so give them time to arrive.
                if (waitMs > 0) for (step in 1..20) { Thread.sleep(waitMs / 20); scene.render(1_300_000_000 + step * 16_000_000L) }
                val image = scene.render(1_700_000_000)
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

    @Test fun `offers the error log after a crash`() {
        val home = temp.newFolder()
        ErrorLog(File(home, "errors.txt"), "test").add("Crashed", IllegalStateException("boom"))
        File(home, "errors.txt.crashed").createNewFile()
        lateinit var state: AppState
        ui { state = AppState(FakePlatform(home), CoroutineScope(Dispatchers.Swing)) }
        waitFor("startup") { state.game == GameStatus.Missing }
        ui {
            shoot(state, "8-crashed")
            state.notice!!.let { state.notice = null; it.onConfirm() }
        }
        waitFor("the log") { saved.isNotEmpty() && state.notice?.title == "Saved" }
        assertTrue("boom" in saved.single().readText())
        ui { state.notice = null; state.openAbout(); shoot(state, "8-about") }
        ui { assertEquals(null, AppState(FakePlatform(home), CoroutineScope(Dispatchers.Swing)).notice) }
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

    @Test fun `importing a model`() {
        assumeTrue("no test APK given", apk.isFile)
        lateinit var state: AppState
        ui { state = AppState(FakePlatform(temp.newFolder()), CoroutineScope(Dispatchers.Swing)) }
        waitFor("startup") { state.game == GameStatus.Missing }
        ui { state.pickGame() }
        waitFor("the game to load") { state.data != null }
        ui {
            state.newBrawler()
            state.update { copy(name = "Kit") }
            state.step = Step.LOOK
            shoot(state, "b1-look", waitMs = 700)
            // Click the skin row to open the picker with a picture of every skin.
            shoot(state, "b2-skins", click = Offset(700f, 420f), waitMs = 1200)
            picked = apk
            state.importModel()
        }
        waitFor("the refusal") { state.notice != null }
        ui { shoot(state, "b3-refused"); state.notice = null; assertEquals(null, state.draft!!.customModel) }
        // One of the game's own models, which has its texture in another file.
        picked = File(temp.root, "crow_geo.glb").also { it.writeBytes(ApkGameFiles(apk).read("sc3d/crow_geo.glb")!!) }
        val models = File(System.getenv("BRAWLERMAKER_TEST_MODELS").orEmpty())
        for (file in listOf(picked) + models.listFiles { file -> file.name in listOf("kit.glb", "clancy.glb") }.orEmpty()) {
            val before = state.draft!!.customModel
            picked = file
            ui { state.importModel() }
            waitFor("the import") { state.draft!!.customModel != before }
            ui { shoot(state, "b4-${file.nameWithoutExtension}", waitMs = 700); shoot(state, "b5-${file.nameWithoutExtension}", scrollDown = true, waitMs = 700) }
        }
        ui { state.saveDraft(); state.exportApk() }
        waitFor("the export") { state.export !is ExportStatus.Running && state.export !is ExportStatus.Idle }
        ui { assertTrue(state.export.toString(), state.export is ExportStatus.Done) }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun `turning off animations and choosing portraits`() {
        assumeTrue("no test APK given", apk.isFile)
        lateinit var state: AppState
        ui { state = AppState(FakePlatform(temp.newFolder()), CoroutineScope(Dispatchers.Swing)) }
        waitFor("startup") { state.game == GameStatus.Missing }
        ui { state.pickGame() }
        waitFor("the game to load") { state.data != null }
        /** All of the look page at once. */
        fun page(name: String, click: String? = null) = ui {
            ImageComposeScene(1180, 1900, Density(1f)) { BrawlerMakerApp(state, "test") }.use { scene ->
                for (step in 1..25) { Thread.sleep(40); scene.render(step * 50_000_000L) }
                if (click != null) {
                    fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
                    val target = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
                        .first { node -> node.config.getOrNull(SemanticsProperties.ToggleableState) != null && all(node).any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == click } == true } }
                    for (type in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) {
                        scene.sendPointerEvent(
                            type, target.boundsInRoot.center, buttons = PointerButtons(isPrimaryPressed = type == PointerEventType.Press),
                            button = PointerButton.Primary.takeIf { type != PointerEventType.Move },
                        )
                        scene.render(1_300_000_000)
                    }
                }
                for (step in 1..10) { Thread.sleep(20); scene.render(1_400_000_000 + step * 50_000_000L) }
                File(File("build/screens").apply { mkdirs() }, "e-$name.png").writeBytes(scene.render(2_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }
        val cart = state.data!!.skins.first { it.isProp && "cart" in it.id.lowercase() + it.label.lowercase() }
        ui { state.newBrawler(); state.step = Step.LOOK; state.update { copy(name = "Cart", model = cart.id, texture = cart.id) } }
        page("1-cart", click = "WALK")
        assertEquals(setOf(Move.WALK), state.draft!!.stillMoves)
        ui { state.portraitFromModel(null) }
        waitFor("the cart's portrait") { state.draft!!.customPortrait != null }
        page("2-cart-portrait")
        ui { state.saveDraft(); state.newBrawler(); state.step = Step.LOOK; state.update { copy(name = "Shelly") }; state.portraitFromModel(null) }
        waitFor("Shelly's portrait") { state.draft!!.customPortrait != null }
        page("3-shelly-portrait")
        val drawn = state.draft!!.customPortrait
        picked = File(temp.root, "photo.jpg").also { ImageIO.write(BufferedImage(900, 500, BufferedImage.TYPE_INT_RGB).apply { createGraphics().run { color = Color.ORANGE; fillRect(0, 0, 900, 500); color = Color.BLUE; fillOval(250, 50, 400, 400) } }, "jpg", it) }
        ui { state.importPortrait() }
        waitFor("the picture") { state.draft!!.customPortrait != drawn }
        page("4-picture")
        ui { state.saveDraft(); shoot(state, "e-5-home", waitMs = 200); state.openExport(); shoot(state, "e-6-export", waitMs = 200); state.exportFiles() }
        waitFor("the export") { state.export !is ExportStatus.Running && state.export !is ExportStatus.Idle }
        val file = (state.export as? ExportStatus.Done ?: error(state.export.toString())).file
        ZipFile(file).use { zip -> assertTrue(listOf("ui.sc", "ui_tex.sc").all { zip.getEntry("assets/sc/$it") != null }) }
        System.getenv("BRAWLERMAKER_KEEP_PORTRAITS")?.let { out ->
            ZipFile(file).use { zip -> for (name in listOf("ui.sc", "ui_tex.sc")) File(out, name).writeBytes(zip.getInputStream(zip.getEntry("assets/sc/$name")).use { it.readBytes() }) }
        }
    }

    @Test fun `getting and using the newer brawlers`() {
        val file = File(System.getenv("BRAWLERMAKER_TEST_PACK").orEmpty())
        assumeTrue("no test APK or pack given", apk.isFile && file.isFile)
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { request ->
            request.responseHeaders.add("Content-Type", "application/octet-stream")
            request.sendResponseHeaders(200, file.length())
            request.responseBody.use { out -> file.inputStream().use { it.copyTo(out) } }
        }
        server.start()
        val storage = temp.newFolder()
        lateinit var state: AppState
        fun start() {
            ui { state = AppState(FakePlatform(storage), CoroutineScope(Dispatchers.Swing), "http://localhost:${server.address.port}/") }
            waitFor("startup") { state.game !is GameStatus.Busy }
        }
        /** Opens the model picker, clicks [then] and takes a picture. */
        fun picker(name: String, then: Offset? = null) = ui {
            ImageComposeScene(1180, 800, Density(1f)) { BrawlerMakerApp(state, "test") }.use { scene ->
                var time = 0L
                fun frames(count: Int) = repeat(count) { time += 16_000_000; scene.render(time); Thread.sleep(8) }
                frames(20)
                for (spot in listOfNotNull(Offset(737f, 416f), then)) {
                    for (type in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) {
                        scene.sendPointerEvent(
                            type, spot, buttons = PointerButtons(isPrimaryPressed = type == PointerEventType.Press),
                            button = PointerButton.Primary.takeIf { type != PointerEventType.Move },
                        )
                        frames(1)
                    }
                    frames(60)
                }
                File(File("build/screens").apply { mkdirs() }, "d-$name.png").writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }
        try {
            start()
            ui { state.pickGame() }
            waitFor("the game to load") { state.data != null }
            ui { state.newBrawler(); state.step = Step.LOOK }
            val newer = Offset(458f, 205f)
            picker("1-picker")
            picker("2-before", newer)
            ui { state.downloadPack(); state.cancelPack() }
            waitFor("cancelling") { state.packProgress == null }
            assertEquals(null, state.pack)
            ui { state.downloadPack() }
            waitFor("the download") { state.packProgress == null }
            assertEquals(null, state.notice?.text)
            assertTrue(state.pack!!.models.any { it.name == "Lumi" })
            picker("3-after", newer)
            val lumi = state.pack!!.models.first { it.name == "Lumi" }
            ui { state.update { copy(name = "Lumi") }; state.usePackModel(lumi) }
            waitFor("the model") { state.draft!!.customModel != null }
            assertEquals(lumi.size, state.draft!!.size)
            ui { shoot(state, "d-4-lumi", waitMs = 1000); state.saveDraft() }
            // The brawler has its own copy, so it must survive without the pack.
            ui { state.exportApk() }
            waitFor("the export") { state.export !is ExportStatus.Running && state.export !is ExportStatus.Idle }
            assertTrue(state.export.toString(), state.export is ExportStatus.Done)
            start()
            assertEquals("the pack is still there after a restart", 72, state.pack?.models?.size)
            ui { state.edit(state.brawlers.single()); state.step = Step.LOOK }
            picker("5-again")
        } finally {
            server.stop(0)
        }
    }

    @Test fun `attack previews`() {
        assumeTrue("no test APK given", apk.isFile)
        lateinit var state: AppState
        ui { state = AppState(FakePlatform(temp.newFolder()), CoroutineScope(Dispatchers.Swing)) }
        waitFor("startup") { state.game == GameStatus.Missing }
        ui { state.pickGame() }
        waitFor("the game to load") { state.data != null }
        ui {
            state.newBrawler()
            state.step = Step.ATTACK
            for (name in listOf("PAM attack", "LEON attack", "8-BIT attack", "BARLEY super", "GALE attack", "EMZ attack")) {
                val style = state.data!!.styles.first { it.label == name }
                state.update { copy(name = "x", attack = state.data!!.skillFrom(style, "", "")) }
                val scene = ImageComposeScene(1180, 800, Density(1f)) { BrawlerMakerApp(state, "test") }
                scene.use {
                    for (frame in 0..70) {
                        val image = it.render(frame * 16_000_000L)
                        if (frame % 14 == 0 && frame > 0) File(File("build/screens").apply { mkdirs() }, "c-${name.replace(' ', '-').lowercase()}-${frame / 14}.png")
                            .writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
                    }
                }
            }
        }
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
