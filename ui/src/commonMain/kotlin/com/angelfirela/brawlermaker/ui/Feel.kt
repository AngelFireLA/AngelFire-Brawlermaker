package com.angelfirela.brawlermaker.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon

/** How a control currently responds to the pointer and keyboard. Pass [interaction] to its clickable. */
class Feel(
    val interaction: MutableInteractionSource,
    private val enabled: Boolean,
    private val hoverAmount: State<Float>,
    private val scaleAmount: State<Float>,
    /** Focused by keyboard. Clicking also focuses a control, but a ring left behind by the mouse is just noise. */
    val showRing: Boolean,
) {
    /** 0 at rest, 1 when hovered. */
    val hover: Float get() = hoverAmount.value

    /** Outline that lights up on hover and keyboard focus. */
    fun outline(rest: Color = Palette.ink): Color = if (showRing) Color.White else lerp(rest, Palette.yellow, hover)

    /** Goes before the clip, so the whole control grows and shrinks. */
    val motion: Modifier
        get() = Modifier.graphicsLayer {
            scaleX = scaleAmount.value
            scaleY = scaleAmount.value
        }

    /** Goes after the background: brightens it behind the text, which stays crisp, and shows a hand cursor. */
    val glow: Modifier
        get() = Modifier
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .drawBehind {
                if (hover > 0f) drawRect(Color.White, alpha = hover * 0.2f)
            }
}

/** [grow] is the size when hovered. Large controls should use a value close to 1. */
@Composable
fun rememberFeel(enabled: Boolean = true, grow: Float = 1.05f): Feel {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    var clicked by remember { mutableStateOf(false) }
    if (pressed) clicked = true else if (!focused) clicked = false

    val hover = animateFloatAsState(if (enabled && hovered) 1f else 0f, tween(110))
    val scale = animateFloatAsState(
        when {
            !enabled -> 1f
            pressed -> 1f - (grow - 1f) * 1.2f
            hovered -> grow
            else -> 1f
        },
        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
    )
    return Feel(interaction, enabled, hover, scale, enabled && focused && !clicked)
}
