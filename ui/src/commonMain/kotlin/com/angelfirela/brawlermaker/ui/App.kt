package com.angelfirela.brawlermaker.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** [content] padding keeps controls clear of system bars while the background still fills the screen. */
@Composable
fun BrawlerMakerApp(state: AppState, version: String, content: Modifier = Modifier) {
    BrawlBackground {
        AnimatedContent(
            state.screen, Modifier.fillMaxSize().then(content),
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(tween(220), initialScale = 0.97f)).togetherWith(fadeOut(tween(110)))
            },
        ) { screen ->
            when (screen) {
                Screen.HOME -> HomeScreen(state)
                Screen.EDITOR -> EditorScreen(state)
                Screen.EXPORT -> ExportScreen(state)
                Screen.ABOUT -> AboutScreen(state, version)
            }
        }
    }
    state.notice?.let { NoticeDialog(it) { state.notice = null } }
}
