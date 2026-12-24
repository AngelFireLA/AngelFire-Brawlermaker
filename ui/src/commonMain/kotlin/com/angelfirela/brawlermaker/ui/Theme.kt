package com.angelfirela.brawlermaker.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angelfirela.brawlermaker.core.Rarity
import com.angelfirela.brawlermaker.ui.res.Res
import com.angelfirela.brawlermaker.ui.res.allDrawableResources
import com.angelfirela.brawlermaker.ui.res.lilita_one
import com.angelfirela.brawlermaker.ui.res.star
import com.angelfirela.brawlermaker.ui.res.stat_super
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.imageResource
import org.jetbrains.compose.resources.painterResource

object Palette {
    val ink = Color(0xFF05070F)
    val panel = Color(0xE6101D4A)
    val panelLight = Color(0xFF1D3380)
    val field = Color(0xFF0A1231)
    val muted = Color(0xFFB4C6F5)
    val yellow = Color(0xFFFFC91F)
    val green = Color(0xFF4CD62B)
    val blue = Color(0xFF2A8CFF)
    val red = Color(0xFFF0384B)
    val grey = Color(0xFF6E7BA6)
    val warning = Color(0xFFFFD66B)
}

val Rarity.color: Color
    get() = when (this) {
        Rarity.COMMON -> Color(0xFFA9DDF5)
        Rarity.RARE -> Color(0xFF3FD63A)
        Rarity.SUPER_RARE -> Color(0xFF2E8FFF)
        Rarity.EPIC -> Color(0xFFB83CF2)
        Rarity.MYTHIC -> Color(0xFFF2314B)
        Rarity.LEGENDARY -> Color(0xFFFFE11A)
    }

@Composable
fun brawlFont() = FontFamily(Font(Res.font.lilita_one))

/** White text with the game's thick black outline. */
@Composable
fun Title(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 18.sp,
    color: Color = Color.White,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = 1,
    outline: Boolean = true,
) {
    val style = TextStyle(fontFamily = brawlFont(), fontSize = size, textAlign = align, lineHeight = size * 1.15f)
    val caps = text.uppercase()
    Box(modifier) {
        if (outline) {
            val width = with(LocalDensity.current) { size.toPx() } * 0.2f
            BasicText(
                caps, Modifier.matchParentSize().clearAndSetSemantics {}, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
                style = style.copy(color = Palette.ink, drawStyle = Stroke(width, join = StrokeJoin.Round)),
            )
        }
        BasicText(caps, maxLines = maxLines, overflow = TextOverflow.Ellipsis, style = style.copy(color = color))
    }
}

/** Plain readable text for explanations. */
@Composable
fun Body(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Palette.muted,
    size: TextUnit = 14.sp,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
) = BasicText(
    text, modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    style = TextStyle(color = color, fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.Medium, textAlign = align),
)

/** The slanted shape Brawl Stars uses for its buttons and tabs. */
class Slanted(private val slant: Dp = 8.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val offset = with(density) { slant.toPx() }.coerceAtMost(size.width / 3)
        return Outline.Generic(Path().apply {
            moveTo(offset, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width - offset, size.height)
            lineTo(0f, size.height)
            close()
        })
    }
}

@Composable
fun BrawlButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Palette.blue,
    enabled: Boolean = true,
    size: TextUnit = 18.sp,
    icon: DrawableResource? = null,
    padding: PaddingValues = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
) {
    val feel = rememberFeel(enabled)
    val base = if (enabled) color else Palette.grey
    val shape = remember { Slanted() }
    Row(
        modifier
            .then(feel.motion)
            .clip(shape)
            .background(if (feel.showRing) Color.White else Palette.ink)
            .padding(3.dp)
            .clip(shape)
            .drawBehind {
                drawRect(base)
                drawRect(lerp(base, Color.White, 0.35f), size = Size(this.size.width, this.size.height * 0.12f))
                drawRect(lerp(base, Color.Black, 0.25f), topLeft = Offset(0f, this.size.height * 0.88f))
            }
            .then(feel.glow)
            .clickable(feel.interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(padding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Drawn larger than the space it takes, so buttons with and without an icon are equally tall.
        if (icon != null) Image(painterResource(icon), null, Modifier.size(26.dp, 18.dp).requiredHeight(26.dp))
        Title(text, size = size, align = TextAlign.Center)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, padding: Dp = 16.dp, color: Color = Palette.panel, outline: Color = Palette.ink, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.clip(shape).background(color).border(2.5.dp, outline, shape).padding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Title(text, modifier.semantics { heading() }, size = 20.sp, color = Palette.yellow)

/** Blue gradient with the faint skull and star pattern. */
@Composable
fun BrawlBackground(content: @Composable BoxScope.() -> Unit) {
    val skull = imageResource(Res.drawable.stat_super)
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val glow = Brush.radialGradient(
                listOf(Color(0xFF3E9BFA), Color(0xFF2260E0), Color(0xFF173FB0)),
                center = Offset(size.width / 2, size.height * 0.35f), radius = maxOf(size.width, size.height) * 0.75f,
            )
            val cell = 96.dp.toPx()
            val star = starPath(cell * 0.3f)
            val skullSize = 52.dp.roundToPx()
            onDrawBehind {
                drawRect(glow)
                val faint = Color.White.copy(alpha = 0.06f)
                for (row in 0..(size.height / cell).toInt()) for (column in 0..(size.width / cell).toInt()) {
                    val center = Offset((column + 0.5f) * cell, (row + 0.5f) * cell)
                    if ((row + column) % 2 == 0) translate(center.x, center.y) { drawPath(star, faint) }
                    else drawImage(
                        skull, dstOffset = IntOffset((center.x - skullSize / 2f).toInt(), (center.y - skullSize / 2f).toInt()),
                        dstSize = IntSize(skullSize, skullSize), alpha = 0.07f,
                    )
                }
            }
        },
        content = content,
    )
}

private fun starPath(radius: Float) = Path().apply {
    for (i in 0 until 12) {
        val r = if (i % 2 == 0) radius else radius * 0.66f
        val angle = PI / 6 * i - PI / 2
        val x = (r * cos(angle)).toFloat()
        val y = (r * sin(angle)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** A brawler's portrait, or [picture] instead (up to the edges with [fill]), on its colour. Games with unknown brawlers fall back to a star. */
@Composable
fun Portrait(
    icon: String?, size: Dp, color: Color = Palette.panelLight, modifier: Modifier = Modifier,
    picture: ImageBitmap? = null, loading: Boolean = false, fill: Boolean = false,
) {
    val image = icon?.let { Res.allDrawableResources[it] }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.size(size).clip(shape)
            .background(Brush.verticalGradient(listOf(lerp(color, Color.White, 0.2f), lerp(color, Color.Black, 0.2f))))
            .border(2.5.dp, Palette.ink, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) return@Box
        if (picture != null) {
            Image(picture, null, Modifier.fillMaxSize().padding(if (fill) 0.dp else 2.dp))
        }
        else if (image != null) Image(painterResource(image), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Image(painterResource(Res.drawable.star), null, Modifier.size(size * 0.6f))
    }
}
