package com.angelfirela.brawlermaker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(state: AppState) = CenteredPage {
    val game = state.game as? GameStatus.Ready
    when (val export = state.export) {
        ExportStatus.Idle -> {
            Panel(Modifier.fillMaxWidth()) {
                SectionTitle("Going in the game")
                for (brawler in state.selected) Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BrawlerPortrait(state, brawler, 44.dp)
                    Title(brawler.name, size = 18.sp)
                }
            }
            if (state.leftOut.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
                SectionTitle("Left out")
                Body("These use something this version of the game doesn't have. Edit them to put them in.", size = 15.sp)
                for (brawler in state.leftOut) Body("${brawler.name}: ${state.problem(brawler)}", color = Palette.warning, size = 14.sp)
            }
            state.platform.deviceWarning?.takeIf { game?.is32BitOnly == true }?.let { Panel(Modifier.fillMaxWidth()) { Body(it, color = Palette.warning, size = 15.sp) } }
            Panel(Modifier.fillMaxWidth()) {
                if (game?.apk != null) {
                    BrawlButton("Build the APK", state::exportApk, Modifier.fillMaxWidth(), Palette.green, size = 22.sp)
                    Body("Makes a complete game, signed and ready to install.")
                }
                BrawlButton("Only the changed files", state::exportFiles, Modifier.fillMaxWidth(), Palette.panelLight, size = 15.sp)
                Body("A ZIP of the edited CSV files and textures, for modding by hand.")
            }
            BrawlButton("Back", state::back, color = Palette.grey)
        }
        is ExportStatus.Running -> Panel(Modifier.fillMaxWidth()) {
            SectionTitle(export.stage.label)
            ProgressBar(export.progress)
            Body(if (state.platform.canInstall) "Keep the app open. This can take a minute on slower phones." else if (state.selected.any { it.customPortrait != null }) "This can take a minute, because of the custom portraits." else "This usually takes a few seconds.")
        }
        is ExportStatus.Failed -> {
            Panel(Modifier.fillMaxWidth()) {
                SectionTitle("The export failed")
                Body(export.message, color = Palette.warning, size = 15.sp)
                Body("Your brawlers are safe and nothing was changed.")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BrawlButton("Back", state::back, color = Palette.grey)
                BrawlButton("Try again", state::openExport, color = Palette.yellow)
            }
        }
        is ExportStatus.Done -> {
            Panel(Modifier.fillMaxWidth()) {
                Title(if (export.isApk) "Your game is ready!" else "Your files are ready!", size = 28.sp, maxLines = 2)
                if (export.isApk && state.platform.canInstall) {
                    BrawlButton("Install", { state.install(export) }, Modifier.fillMaxWidth(), Palette.green, size = 22.sp)
                    BrawlButton("Save the APK", { state.saveExport(export) }, Modifier.fillMaxWidth(), Palette.panelLight, size = 15.sp)
                } else BrawlButton("Save", { state.saveExport(export) }, Modifier.fillMaxWidth(), Palette.green, size = 22.sp)
                if (export.isApk) Body(
                    "If Android says the app conflicts with another package, uninstall your current copy of the game and try again. " +
                        "Games made with Brawler Maker update each other."
                )
                if (export.isApk) Body("If the game crashes, open it again. It then saves a log in Downloads that you can send on Discord.")
            }
            BrawlButton("Done", state::back, color = Palette.blue)
        }
    }
}

@Composable
fun AboutScreen(state: AppState, version: String) = CenteredPage {
    Panel(Modifier.fillMaxWidth()) {
        Title("Brawler Maker $version", size = 26.sp, maxLines = 2)
        Body("By AngelFire. Free and open source (MIT).", size = 15.sp)
        BrawlButton("Discord", { state.platform.openUrl("https://discord.gg/B3bKcEvWEA") }, color = Palette.blue)
        if (!state.errors.isEmpty) BrawlButton("Save the error log", state::saveErrors, color = Palette.panelLight)
        BrawlButton("Source code", { state.platform.openUrl("https://github.com/AngelFireLA/AngelFire-Brawlermaker") }, color = Palette.panelLight)
    }
    Panel(Modifier.fillMaxWidth()) {
        SectionTitle("Fan content")
        Body(
            "This material is unofficial and is not endorsed by Supercell. For more information see Supercell's Fan Content Policy: " +
                "www.supercell.com/fan-content-policy."
        )
        Body("Brawl Stars artwork belongs to Supercell. The Lilita One font is by Juan Montoreano, under the SIL Open Font License.")
    }
    BrawlButton("Back", state::back, color = Palette.grey)
}

@Composable
private fun CenteredPage(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) { content() }
        }
        EdgeScrollbar(scroll)
    }
}
