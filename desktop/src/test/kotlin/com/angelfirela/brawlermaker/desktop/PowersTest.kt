package com.angelfirela.brawlermaker.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.angelfirela.brawlermaker.core.AreaKind
import com.angelfirela.brawlermaker.ui.AppState
import com.angelfirela.brawlermaker.ui.BrawlerMakerApp
import com.angelfirela.brawlermaker.ui.ExportStatus
import com.angelfirela.brawlermaker.ui.GameStatus
import com.angelfirela.brawlermaker.ui.PickedFile
import com.angelfirela.brawlermaker.ui.Platform
import com.angelfirela.brawlermaker.ui.Step
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

/** Star powers, gadgets, boss attacks and the projectile maker, clicked through like a player would. */
@OptIn(ExperimentalComposeUiApi::class)
class PowersTest {
    @get:Rule val temp = TemporaryFolder()
    private val apk = File(System.getenv("BRAWLERMAKER_TEST_APK").orEmpty())
    private val v14 = File(System.getenv("BRAWLERMAKER_TEST_V14").orEmpty())

    private inner class FakePlatform(override val storage: File, val game: File) : Platform {
        override val canInstall = false
        override val canPickFolder = false
        override suspend fun openFile(title: String, extensions: List<String>) = PickedFile(game.name, game.length(), game::inputStream)
        override suspend fun saveFile(suggestedName: String, source: File) = source.path
        override fun openUrl(url: String) = Unit
        override fun install(apk: File) = Unit
    }

    private fun ui(action: () -> Unit) = runBlocking { withContext(Dispatchers.Swing) { action() } }
    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 60_000
        while (!runBlocking { withContext(Dispatchers.Swing) { condition() } }) { assertTrue("timed out waiting for $what", System.currentTimeMillis() < end); Thread.sleep(50) }
    }
    private fun open(game: File, other: Boolean = false): AppState {
        lateinit var state: AppState
        ui { state = AppState(FakePlatform(temp.newFolder(), game), CoroutineScope(Dispatchers.Swing)) }
        waitFor("startup") { state.game == GameStatus.Missing }
        ui { if (other) state.pickOtherGame() else state.pickGame() }
        waitFor("the game to load") { state.data != null }
        ui { state.newBrawler(); state.update { copy(name = "Zed") } }
        return state
    }

    /** Presses everything in [clicks] by its text, then takes a picture. [hover] is something with an explanation. */
    private fun page(state: AppState, name: String, vararg clicks: String, hover: String? = null, width: Int = 1180, height: Int = 2400, density: Float = 1f) = ui {
        ImageComposeScene(width, height, Density(density)) { BrawlerMakerApp(state, "test") }.use { scene ->
            var time = 0L
            fun settle(frames: Int = 12) = repeat(frames) { Thread.sleep(15); time += 50_000_000; scene.render(time) }
            fun nodes(): List<SemanticsNode> {
                fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
                return scene.semanticsOwners.toList().asReversed().flatMap { all(it.rootSemanticsNode) }
            }
            settle(20)
            for (click in clicks) {
                val target = nodes().firstOrNull { node ->
                    node.config.getOrNull(SemanticsActions.OnClick) != null && node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.equals(click, true) } == true
                } ?: error("nothing to press called $click")
                target.config[SemanticsActions.OnClick].action!!.invoke()
                settle()
            }
            if (hover != null) {
                val dot = nodes().first { node -> node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("About $hover") } == true }
                scene.sendPointerEvent(PointerEventType.Move, Offset(dot.boundsInRoot.center.x, dot.boundsInRoot.center.y))
                settle()
            }
            File(File("build/screens").apply { mkdirs() }, "$name.png").writeBytes(scene.render(time + 50_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }

    @Test fun `star powers, gadgets, bosses and custom projectiles`() {
        assumeTrue("no test APK given", apk.isFile)
        val state = open(apk)
        ui { state.step = Step.POWERS }
        page(state, "p-1-empty", height = 800)
        page(state, "p-2-picker", "Add gadget", height = 800)
        page(state, "p-3-chosen", "Add star power", "Band-Aid", "Add gadget", "Fast Forward", "Add shield or speed", hover = "Dash speed")
        assertEquals("ShotgunGirl_unique_2", state.draft!!.starPowers.single().source)
        assertEquals("ShotgunGirl_Dash", state.draft!!.gadgets.single().source)
        page(state, "p-4-second", "Remove", "Add star power", "Shell Shock", "Add another", "Tough Guy", "Rename")
        assertEquals(listOf("ShotgunGirl_unique", "BullDude_unique_2"), state.draft!!.starPowers.map { it.source })
        page(state, "p-5-phone", width = 824, height = 1784, density = 2f)

        ui { state.step = Step.ATTACK }
        page(state, "p-6-bosses", "Shelly attack", "Bosses", height = 800)
        page(state, "p-7-maker", "Customize", "Through enemies", "Poison", hover = "Slow")
        assertTrue(state.draft!!.attack.shot!!.let { it.pierces && it.poison })
        page(state, "p-8-kinds", "Thrown", "Explosion", height = 900)
        val shot = state.draft!!.attack.shot!!
        assertTrue(shot.thrown)
        assertEquals(AreaKind.EXPLOSION, shot.impact!!.kind)
        page(state, "p-9-areas", "Add", "Burning ground", height = 2600)
        assertEquals(AreaKind.BURN, state.draft!!.attack.shot!!.leaves!!.kind)
        page(state, "p-10-phone", width = 824, height = 1784, density = 2f)

        ui {
            state.step = Step.SUPER
            val boss = state.data!!.styles.first { it.label == "Mega Monster stomp" }
            state.update { copy(attack = state.data!!.skillFrom(boss, "", "").copy(damage = 900), superCharge = 0, superSkill = superSkill.copy(shot = attack.shot!!.copy(impact = state.data!!.newArea(AreaKind.STUN)))) }
        }
        page(state, "p-11-super", height = 2900)
        ui { state.step = Step.ATTACK }
        page(state, "p-12-boss", height = 1300)
        ui { state.step = Step.REVIEW }
        page(state, "p-13-review", height = 900)
        assertEquals(emptyList<String>(), state.data!!.problems(state.draft!!))
        ui { state.saveDraft(); state.openExport(); state.exportFiles() }
        waitFor("the export") { state.export !is ExportStatus.Running && state.export !is ExportStatus.Idle }
        val file = (state.export as? ExportStatus.Done ?: error(state.export.toString())).file
        ZipFile(file).use { zip ->
            fun text(name: String) = zip.getInputStream(zip.getEntry("assets/csv_logic/$name.csv")).reader().readText()
            assertTrue("Zed_gadget" in text("cards") && "Zed_gadget" in text("accessories"))
            assertTrue(listOf("ZedUltiShot", "ZedUltiImpact", "ZedUltiLeaves").all { it in text("projectiles") } && "ZedUltiLeaves" in text("area_effects") && "Zed_unique_2" in text("cards"))
        }
    }

    @Test fun `v14 keeps its one star power`() {
        assumeTrue("no v14 files given", v14.isFile)
        val state = open(v14, other = true)
        ui { state.step = Step.POWERS }
        page(state, "p-20-v14", height = 1100)
        assertEquals(1, state.data!!.starPowersOf(state.draft!!).size)
        ui { state.step = Step.ATTACK }
        page(state, "p-21-v14-attack", "Customize", height = 2000)
        assertNull(state.data!!.problems(state.draft!!).firstOrNull())
    }
}
