@file:OptIn(ExperimentalComposeUiApi::class)

package com.angelfirela.brawlermaker.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.dp
import com.angelfirela.brawlermaker.ui.BrawlButton
import com.angelfirela.brawlermaker.ui.NumberInput
import com.angelfirela.brawlermaker.ui.TextInput
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uses the real controls with a simulated mouse and finger. */
class InteractionTest {
    private class Hand(val scene: ImageComposeScene, val type: PointerType) {
        private var time = 0L

        /** Renders [ms] of frames and returns the last one's pixels. */
        fun wait(ms: Int = 400): ByteArray {
            repeat(ms / 16) { time += 16_000_000; scene.render(time) }
            return scene.render(time).let { org.jetbrains.skia.Bitmap.makeFromImage(it).readPixels()!! }
        }

        private fun send(event: PointerEventType, x: Float, y: Float, down: Boolean) {
            time += 16_000_000
            scene.sendPointerEvent(
                event, Offset(x, y), timeMillis = time / 1_000_000, type = type,
                buttons = PointerButtons(isPrimaryPressed = down), button = PointerButton.Primary.takeIf { event != PointerEventType.Move },
            )
            scene.render(time)
        }

        fun hover(x: Float, y: Float) = send(PointerEventType.Move, x, y, false)
        fun press(x: Float, y: Float) = send(PointerEventType.Press, x, y, true)
        fun drag(x: Float, y: Float) = send(PointerEventType.Move, x, y, true)
        fun release(x: Float, y: Float) = send(PointerEventType.Release, x, y, false)
    }

    private fun with(type: PointerType, content: @Composable () -> Unit, test: Hand.() -> Unit) = runBlocking(kotlinx.coroutines.Dispatchers.Swing) {
        val scene = ImageComposeScene(400, 300) { content() }
        try { Hand(scene, type).apply { wait() }.test() } finally { scene.close() }
    }

    private var value by mutableStateOf(500)

    @Composable
    private fun Slider() = Box(Modifier.padding(10.dp)) { NumberInput("Power", value, { value = it }, 0..1000, 0..1000, 10) }

    @Test fun `buttons light up under the mouse and settle afterwards`() {
        var clicks = 0
        with(PointerType.Mouse, { Box(Modifier.padding(30.dp)) { BrawlButton("Go", { clicks++ }) } }) {
            val rest = wait()
            hover(60f, 55f)
            val hovered = wait()
            assertFalse("hovering must change something", rest.contentEquals(hovered))
            press(60f, 55f)
            assertFalse("pressing must change something", hovered.contentEquals(wait()))
            release(60f, 55f)
            assertEquals(1, clicks)
            hover(390f, 290f)
            assertTrue("nothing may stay lit after the mouse leaves", rest.contentEquals(wait(1500)))
        }
    }

    @Test fun `disabled buttons don't react`() = with(PointerType.Mouse, { Box(Modifier.padding(30.dp)) { BrawlButton("Go", {}, enabled = false) } }) {
        val rest = wait()
        hover(60f, 55f)
        assertTrue(rest.contentEquals(wait()))
    }

    @Test fun `the slider follows a mouse from the first pixel`() = with(PointerType.Mouse, { Slider() }) {
        press(200f, 62f)
        drag(203f, 62f)
        val near = value
        drag(290f, 62f)
        assertTrue("$near", near in 480..530)
        assertTrue("$value", value in 730..780)
        release(290f, 62f)
        hover(100f, 62f)
        assertTrue("released sliders stay put", value in 730..780)
    }

    @Test fun `the slider can be tapped and dragged with a finger`() = with(PointerType.Touch, { Slider() }) {
        press(100f, 62f); release(100f, 62f)
        assertTrue("$value", value in 200..260)
        press(100f, 62f); drag(140f, 62f); drag(290f, 62f); release(290f, 62f)
        assertTrue("$value", value in 730..780)
    }

    @Test fun `scrolling across a slider leaves it alone`() {
        lateinit var scroll: androidx.compose.foundation.ScrollState
        with(PointerType.Touch, {
            scroll = rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) { Box(Modifier.height(180.dp)); Slider(); Box(Modifier.height(600.dp)) }
        }) {
            press(100f, 242f)
            for (y in 1..12) drag(100f + y / 3f, 242f - y * 10)
            release(104f, 122f)
            wait()
            assertTrue("the page scrolled", scroll.value > 50)
            assertEquals(500, value)
        }
    }

    @Test fun `clicking the edge of a text box focuses it`() = with(PointerType.Mouse, { Box(Modifier.padding(10.dp)) { TextInput("Name", "", {}, "Type", 20) } }) {
        val rest = wait()
        press(14f, 40f); release(14f, 40f)
        hover(390f, 290f)
        assertFalse(rest.contentEquals(wait(100)))
    }
}
