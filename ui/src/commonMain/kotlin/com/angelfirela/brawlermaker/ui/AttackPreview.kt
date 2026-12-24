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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.angelfirela.brawlermaker.core.Flight
import com.angelfirela.brawlermaker.core.Skill
import com.angelfirela.brawlermaker.core.SkillStyle
import com.angelfirela.brawlermaker.core.rangeInTiles
import com.angelfirela.brawlermaker.core.shotsOf
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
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

/** A looping top-down view of the attack, with the paths and timing the game itself uses. [portrait] stands where it starts. */
@Composable
fun AttackPreview(skill: Skill, style: SkillStyle, flight: Flight, color: Color, modifier: Modifier = Modifier, portrait: @Composable (Modifier) -> Unit) {
    val shots = remember(skill, style, flight) { shotsOf(skill, style, flight) }
    val totalMs = (shots.maxOf { it.delayMs + it.flightMs } + PAUSE_MS).toInt()
    // Restart when the timing changes, so the loop never jumps mid-way.
    key(totalMs) {
        val time by rememberInfiniteTransition().animateFloat(0f, totalMs.toFloat(), infiniteRepeatable(tween(totalMs, easing = LinearEasing)))
        val shape = RoundedCornerShape(8.dp)
        Box(
            modifier.fillMaxWidth().height(190.dp).clip(shape).border(2.dp, Palette.ink, shape)
                .semantics { contentDescription = "Attack preview" },
            contentAlignment = Alignment.CenterStart,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val origin = Offset(38.dp.toPx(), size.height / 2)
                val far = shots.maxOf { it.endX + it.areaRadius }.coerceAtLeast(1f)
                val wide = shots.maxOf { max(abs(it.endY) + it.areaRadius, abs(it.startY)) }.coerceAtLeast(0.5f)
                val tile = min(30.dp.toPx(), min((size.width - origin.x - 12.dp.toPx()) / far, (size.height / 2 - 6.dp.toPx()) / wide))
                drawRect(Color(0xFFE0A860))
                val columns = ceil(size.width / tile).toInt()
                val rows = ceil(size.height / tile / 2).toInt() + 1
                for (column in -2..columns) for (row in -rows..rows) if ((column + row) % 2 == 0) {
                    drawRect(Color(0xFFD69B52), Offset(origin.x + (column - 0.5f) * tile, origin.y + (row - 0.5f) * tile), Size(tile, tile))
                }
                fun at(x: Float, y: Float) = origin + Offset(x, y) * tile
                val reach = rangeInTiles(skill.range) * tile
                if (shots.none { it.thrown }) {
                    val aim = shots.maxOf { atan2(abs(it.endY - it.startY), it.endX) } * 180 / PI.toFloat()
                    val half = max(aim, 2.5f)
                    drawArc(
                        Color.White.copy(alpha = 0.3f), -half, half * 2, true,
                        Offset(origin.x - reach, origin.y - reach), Size(reach * 2, reach * 2),
                    )
                } else drawCircle(Color.White.copy(alpha = 0.5f), reach, origin, style = Stroke(2.dp.toPx()))
                for (shot in shots) {
                    val progress = (time - shot.delayMs) / shot.flightMs
                    if (progress < 0) continue
                    val end = at(shot.endX, shot.endY)
                    if (progress > 1) {
                        // What a bomb leaves behind stays visible until the loop restarts.
                        if (shot.areaRadius > 0) drawCircle(color.copy(alpha = 0.35f), shot.areaRadius * tile, end)
                        continue
                    }
                    val start = at(shot.startX, shot.startY)
                    val ground = start + (end - start) * progress
                    val lift = if (shot.thrown) sin(progress * PI).toFloat() * tile * 1.2f else 0f
                    val radius = max(shot.radius * tile, 3.5.dp.toPx())
                    if (shot.thrown) drawCircle(Palette.ink.copy(alpha = 0.3f), radius, ground)
                    drawCircle(Palette.ink, radius + 1.5.dp.toPx(), ground - Offset(0f, lift))
                    drawCircle(color, radius, ground - Offset(0f, lift))
                }
            }
            portrait(Modifier.offset(x = 16.dp))
        }
    }
}

private const val PAUSE_MS = 600
