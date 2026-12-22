package com.angelfirela.brawlermaker.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.angelfirela.brawlermaker.core.Skill
import com.angelfirela.brawlermaker.core.SkillStyle
import com.angelfirela.brawlermaker.core.rangeInTiles
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Composable
fun IndeterminateStripes() {
    val shift by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)))
    Canvas(Modifier.fillMaxSize()) {
        val step = 32.dp.toPx()
        var x = -step * 2 + shift * step
        while (x < size.width + step) {
            drawLine(Palette.green, Offset(x, size.height * 1.5f), Offset(x + size.height * 2, -size.height * 0.5f), step * 0.4f)
            x += step
        }
    }
}

/** A looping top-down sketch of the shot: tiles, the aiming cone and the bullets. An approximation, not the game's maths. */
@Composable
fun AttackPreview(skill: Skill, style: SkillStyle, icon: String?, color: Color, modifier: Modifier = Modifier) {
    val tiles = rangeInTiles(skill.range)
    val volleys = style.volleys.coerceAtMost(20)
    val flightMs = 160 + tiles * 55
    val totalMs = (flightMs + (volleys - 1) * style.volleyDelayMs + 500).toInt()
    // Restart when the timing changes, so the loop never jumps mid-way.
    key(totalMs) {
        val time by rememberInfiniteTransition().animateFloat(0f, totalMs.toFloat(), infiniteRepeatable(tween(totalMs, easing = LinearEasing)))
        val shape = RoundedCornerShape(8.dp)
        Box(
            modifier.fillMaxWidth().height(170.dp).clip(shape).border(2.dp, Palette.ink, shape)
                .semantics { contentDescription = "Attack preview" },
            contentAlignment = Alignment.CenterStart,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val origin = Offset(38.dp.toPx(), size.height / 2)
                val tile = min(30.dp.toPx(), (size.width - origin.x - 16.dp.toPx()) / max(tiles, 1f))
                drawRect(Color(0xFFE0A860))
                val columns = ceil(size.width / tile).toInt()
                val rows = ceil(size.height / tile / 2).toInt() + 1
                for (column in -1..columns) for (row in -rows..rows) if ((column + row) % 2 == 0) {
                    drawRect(Color(0xFFD69B52), Offset(origin.x + (column - 0.5f) * tile, origin.y + (row - 0.5f) * tile), Size(tile, tile))
                }
                // The game's spread unit is about half a degree.
                val spread = (skill.spread / 2f).coerceIn(0f, 180f)
                val reach = tiles * tile
                val aim = max(spread, 5f)
                drawArc(
                    Color.White.copy(alpha = 0.35f), -aim / 2, aim, true,
                    Offset(origin.x - reach, origin.y - reach), Size(reach * 2, reach * 2),
                )
                for (volley in 0 until volleys) {
                    val progress = (time - volley * style.volleyDelayMs) / flightMs
                    if (progress !in 0f..1f) continue
                    for (i in 0 until skill.projectiles) {
                        val share = if (skill.projectiles == 1) 0f else i / (skill.projectiles - 1f) - 0.5f
                        val angle = (share * spread * PI / 180).toFloat()
                        val at = origin + Offset(cos(angle), sin(angle)) * (reach * progress)
                        drawCircle(Palette.ink, 6.dp.toPx(), at)
                        drawCircle(color, 4.dp.toPx(), at)
                    }
                }
            }
            Portrait(icon, 44.dp, color, Modifier.offset(x = 16.dp))
        }
    }
}
