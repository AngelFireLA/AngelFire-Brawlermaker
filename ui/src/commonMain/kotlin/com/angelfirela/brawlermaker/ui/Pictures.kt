package com.angelfirela.brawlermaker.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angelfirela.brawlermaker.core.Brawler
import com.angelfirela.brawlermaker.core.CustomModel
import com.angelfirela.brawlermaker.core.GameData
import com.angelfirela.brawlermaker.core.Library
import com.angelfirela.brawlermaker.core.ModelPack
import com.angelfirela.brawlermaker.core.ModelPictures
import com.angelfirela.brawlermaker.core.Picture
import com.angelfirela.brawlermaker.core.Scene
import com.angelfirela.brawlermaker.core.SkinOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import java.util.concurrent.ConcurrentHashMap

/** Reads a PNG or JPEG, or returns null when it's something else. */
internal fun readPicture(bytes: ByteArray): Picture? = try {
    bytes.decodeToImageBitmap().let { image ->
        val pixels = IntArray(image.width * image.height)
        image.readPixels(pixels)
        Picture(image.width, image.height, pixels)
    }
} catch (_: Exception) {
    null
} catch (_: OutOfMemoryError) {
    null
}

internal fun Picture.toImage(): ImageBitmap = toPng().decodeToImageBitmap()

/** Pictures of a game's skins, drawn from its 3D models when they're first needed. */
class Pictures(private val game: GameData) {
    /** [image] is null when the skin can't be drawn, for example without the game's 3D files. */
    class Drawn(val image: ImageBitmap?)

    private val drawer = ModelPictures(game, ::readPicture)
    private val small = ConcurrentHashMap<String, Drawn>()
    private val workers = Dispatchers.Default.limitedParallelism(3)

    fun ready(model: SkinOption, texture: SkinOption): Drawn? = small[key(model, texture)]

    suspend fun load(model: SkinOption, texture: SkinOption): Drawn = withContext(workers) {
        small.getOrPut(key(model, texture)) { Drawn(drawer.skin(model, texture, size = SMALL)?.toImage()) }
    }

    /** One of the ready-made pictures in a [ModelPack]. */
    suspend fun load(pack: ModelPack, id: String): Drawn = withContext(workers) {
        small.getOrPut("pack $id ${pack.hashCode()}") { Drawn(pack.picture(id)?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }) }
    }

    suspend fun load(custom: CustomModel): Drawn = withContext(workers) { Drawn(drawer.sceneOf(custom)?.draw(SMALL, 25.0)?.toImage()) }

    suspend fun scene(model: SkinOption, texture: SkinOption, customTexture: ByteArray?): Scene? =
        withContext(workers) { drawer.sceneOf(model, texture, customTexture, LARGE) }

    suspend fun scene(model: CustomModel, customTexture: ByteArray?): Scene? = withContext(workers) { drawer.sceneOf(model, customTexture) }

    /** What [brawler] looks like in the game. [custom] is its imported model, if it has one. */
    suspend fun sceneOf(library: Library, brawler: Brawler, custom: CustomModel?): Scene? {
        val texture = withContext(Dispatchers.IO) { brawler.customTexture?.let(library::readTexture) }
        if (custom != null) return scene(custom, texture)
        return game.skin(brawler.model)?.let { scene(it, game.skin(brawler.texture) ?: it, texture) }
    }

    suspend fun draw(scene: Scene, degrees: Float): ImageBitmap = withContext(workers) { scene.draw(LARGE, degrees.toDouble()).toImage() }

    private fun key(model: SkinOption, texture: SkinOption) = "${model.id} ${texture.id}"

    private companion object {
        const val SMALL = 112
        const val LARGE = 320
    }
}

/** A picture of [model] wearing [texture], or its brawler's portrait when it can't be drawn. */
@Composable
fun SkinPortrait(pictures: Pictures?, model: SkinOption?, texture: SkinOption?, size: Dp, color: Color = Palette.panelLight) {
    if (pictures == null || model == null) return Portrait(model?.hero?.icon, size, color)
    val worn = texture ?: model
    val drawn by produceState(pictures.ready(model, worn), pictures, model, worn) { value = pictures.ready(model, worn) ?: pictures.load(model, worn) }
    Portrait(model.hero?.icon, size, color, picture = drawn?.image, loading = drawn == null)
}

/** The brawler's own portrait if the open game can show it, or else the icon it uses from the game. */
@Composable
fun BrawlerPortrait(state: AppState, brawler: Brawler, size: Dp, modifier: Modifier = Modifier) {
    val game = state.data
    val icon = game?.hero(brawler.portrait)?.icon
    val name = brawler.customPortrait?.takeIf { game == null || remember(game) { game.takesCustomPortraits } }
        ?: return Portrait(icon, size, brawler.rarity.color, modifier)
    val drawn by produceState(state.readyPortrait(name), name) { value = state.portrait(name) }
    Portrait(icon, size, brawler.rarity.color, modifier, picture = drawn?.image, loading = drawn == null, fill = true)
}

/** A picture that [load] gets, on the usual tile. */
@Composable
fun LoadedPortrait(key: Any?, size: Dp, color: Color = Palette.panelLight, load: suspend () -> Pictures.Drawn?) {
    val drawn by produceState<Pictures.Drawn?>(null, key) { value = load() }
    Portrait(null, size, color, picture = drawn?.image, loading = drawn == null)
}

/** What the brawler will look like in the game. Dragging sideways turns it. */
@Composable
fun ModelPreview(state: AppState, brawler: Brawler, custom: CustomModel?, modifier: Modifier = Modifier) {
    val pictures = state.pictures ?: return
    var scene by remember { mutableStateOf<Scene?>(null) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var turn by remember { mutableFloatStateOf(25f) }
    LaunchedEffect(pictures, brawler.model, brawler.texture, brawler.customTexture, brawler.customModel, custom) {
        if (brawler.customModel != null && custom == null) return@LaunchedEffect
        val next = pictures.sceneOf(state.library, brawler, custom)
        failed = next == null
        scene = next
    }
    LaunchedEffect(scene) {
        val shown = scene ?: return@LaunchedEffect
        // Drawing can be slower than the finger, so skip the angles in between.
        snapshotFlow { turn }.conflate().collect { image = pictures.draw(shown, it) }
    }
    if (failed) return
    val shape = RoundedCornerShape(8.dp)
    val color = brawler.rarity.color
    Box(
        modifier.fillMaxWidth().height(230.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(lerp(color, Color.White, 0.2f), lerp(color, Color.Black, 0.35f))))
            .border(2.dp, Palette.ink, shape)
            .draggable(rememberDraggableState { turn += it * 0.6f }, Orientation.Horizontal),
        contentAlignment = Alignment.Center,
    ) {
        image?.let { Image(it, "3D model", Modifier.size(210.dp)) }
        Body("Drag to turn", Modifier.align(Alignment.BottomEnd).padding(8.dp), color = Color.White, size = 12.sp)
    }
}
