package com.angelfirela.brawlermaker.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

actual val scrollbarSpace: Dp = 0.dp

@Composable
actual fun BoxScope.EdgeScrollbar(state: ScrollState) = Unit

@Composable
actual fun BoxScope.EdgeScrollbar(state: LazyGridState) = Unit
