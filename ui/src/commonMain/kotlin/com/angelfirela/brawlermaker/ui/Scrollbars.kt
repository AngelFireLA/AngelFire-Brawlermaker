package com.angelfirela.brawlermaker.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp

/** Room to leave at the right edge so the scrollbar never covers anything. */
expect val scrollbarSpace: Dp

/** A draggable scrollbar at the right edge where a mouse is expected; nothing on touch devices. */
@Composable
expect fun BoxScope.EdgeScrollbar(state: ScrollState)

@Composable
expect fun BoxScope.EdgeScrollbar(state: LazyGridState)
