package com.angelfirela.brawlermaker.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

actual val scrollbarSpace: Dp = 14.dp

private val barStyle = ScrollbarStyle(
    minimalHeight = 40.dp, thickness = 9.dp, shape = RoundedCornerShape(5.dp), hoverDurationMillis = 150,
    unhoverColor = Color.White.copy(alpha = 0.35f), hoverColor = Palette.yellow,
)

@Composable
actual fun BoxScope.EdgeScrollbar(state: ScrollState) = Bar(rememberScrollbarAdapter(state))

@Composable
actual fun BoxScope.EdgeScrollbar(state: LazyGridState) = Bar(rememberScrollbarAdapter(state))

@Composable
private fun BoxScope.Bar(adapter: ScrollbarAdapter) =
    VerticalScrollbar(adapter, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 6.dp, horizontal = 2.dp), style = barStyle)
