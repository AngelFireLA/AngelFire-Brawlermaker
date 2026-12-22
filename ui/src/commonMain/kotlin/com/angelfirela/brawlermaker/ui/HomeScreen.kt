package com.angelfirela.brawlermaker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angelfirela.brawlermaker.core.BaseGame
import com.angelfirela.brawlermaker.core.Brawler
import com.angelfirela.brawlermaker.ui.res.Res
import com.angelfirela.brawlermaker.ui.res.nav_brawlers
import com.angelfirela.brawlermaker.ui.res.trophy

private val smallPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(state: AppState) {
    val ready = state.data != null
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        val grid = rememberLazyGridState()
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyVerticalGrid(
                GridCells.Adaptive(300.dp), Modifier.fillMaxHeight().widthIn(max = 1100.dp).fillMaxWidth(), grid,
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Title("AngelFire's", size = 18.sp, color = Palette.yellow)
                            Title("Brawler Maker", size = 36.sp)
                        }
                        BrawlButton("About", state::openAbout, color = Palette.panelLight, size = 14.sp, padding = smallPadding)
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { GamePanel(state) }
                if (state.brawlers.isEmpty() && ready) item(span = { GridItemSpan(maxLineSpan) }) {
                    Panel {
                        SectionTitle("No brawlers yet")
                        Body("Create your first one, then build an APK with it. You can put as many as you like in the same game.", size = 15.sp)
                    }
                }
                items(state.brawlers, key = { it.id }) { BrawlerCard(state, it, Modifier.animateItem()) }
            }
            EdgeScrollbar(grid)
        }
        if (ready || state.brawlers.isNotEmpty()) FlowRow(
            Modifier.fillMaxWidth().background(Palette.panel).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BrawlButton("Import", state::importBrawler, color = Palette.blue)
            BrawlButton("New brawler", state::newBrawler, color = Palette.yellow, enabled = ready, icon = Res.drawable.nav_brawlers)
            val count = state.selected.size
            BrawlButton(
                if (count > 0) "Build game ($count)" else "Build game", state::openExport,
                color = Palette.green, enabled = ready && count > 0, icon = Res.drawable.trophy,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GamePanel(state: AppState) {
    @Composable
    fun Sources(primary: String) = FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BrawlButton(primary, state::downloadGame, color = Palette.green)
        BrawlButton("Use my own APK", state::pickGame, color = Palette.blue)
    }
    when (val game = state.game) {
        is GameStatus.Busy -> Panel(Modifier.fillMaxWidth()) {
            SectionTitle(game.label)
            ProgressBar(game.progress)
            if (game.canCancel) BrawlButton("Cancel", state::cancelGameWork, color = Palette.red, size = 14.sp, padding = smallPadding)
        }
        GameStatus.Missing -> Panel(Modifier.fillMaxWidth()) {
            SectionTitle("Get the game first")
            Body(
                "Brawler Maker adds your brawlers to Brawl Stars v29 Offline. It only has to be downloaded once (${BaseGame.SIZE_LABEL}).",
                size = 15.sp,
            )
            Sources("Download")
        }
        is GameStatus.Failed -> Panel(Modifier.fillMaxWidth()) {
            SectionTitle("That didn't work")
            Body(game.message, size = 15.sp, color = Palette.warning)
            Sources("Try the download again")
            BrawlButton("Open download page", { state.platform.openUrl(BaseGame.PAGE_URL) }, color = Palette.panelLight, size = 14.sp, padding = smallPadding)
        }
        is GameStatus.Ready -> FlowRow(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Body(
                game.folder?.let { "Using the files in ${it.name}" } ?: "Base game ready: ${game.data.heroes.size} brawlers",
                color = Color.White, size = 15.sp,
            )
            BrawlButton("Change APK", state::pickGame, color = Palette.panelLight, size = 13.sp, padding = smallPadding)
            if (state.platform.canPickFolder) {
                if (game.folder == null) BrawlButton("Use CSV folder", state::pickGameFolder, color = Palette.panelLight, size = 13.sp, padding = smallPadding)
                else BrawlButton("Back to the APK", state::useDownloadedGame, color = Palette.panelLight, size = 13.sp, padding = smallPadding)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrawlerCard(state: AppState, brawler: Brawler, modifier: Modifier = Modifier) {
    val card = rememberFeel(enabled = state.data != null, grow = 1.015f)
    val check = rememberFeel(grow = 1.12f)
    val problem = state.data?.problems(brawler)?.firstOrNull()
    Panel(modifier.then(card.motion), padding = 12.dp, outline = card.outline()) {
        Row(
            Modifier.fillMaxWidth().then(card.glow).clickable(card.interaction, null, enabled = state.data != null, role = Role.Button, onClickLabel = "Edit") { state.edit(brawler) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Portrait(state.data?.hero(brawler.portrait)?.icon, 76.dp, brawler.rarity.color)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Title(brawler.name, size = 22.sp)
                Title(brawler.rarity.label, size = 14.sp, color = brawler.rarity.color)
                Body("${brawler.health} health · ${brawler.attack.damage} damage", size = 13.sp, maxLines = 1)
            }
        }
        if (problem != null) Body(problem, color = Palette.warning, size = 13.sp)
        Row(
            Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).toggleable(brawler.includeInExport, check.interaction, null, role = Role.Checkbox) { state.toggle(brawler) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val shape = RoundedCornerShape(6.dp)
            Box(
                Modifier.size(26.dp).then(check.motion).clip(shape).background(if (brawler.includeInExport) Palette.green else Palette.field).border(2.5.dp, check.outline(), shape),
                contentAlignment = Alignment.Center,
            ) { if (brawler.includeInExport) Title("✓", size = 16.sp, align = TextAlign.Center) }
            Body("Put in the game", color = Color.White, size = 14.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BrawlButton("Edit", { state.edit(brawler) }, color = Palette.yellow, size = 13.sp, padding = smallPadding, enabled = state.data != null)
            BrawlButton("Copy", { state.duplicate(brawler) }, size = 13.sp, padding = smallPadding)
            BrawlButton("Share", { state.share(brawler) }, size = 13.sp, padding = smallPadding)
            BrawlButton("Delete", { state.delete(brawler) }, color = Palette.red, size = 13.sp, padding = smallPadding)
        }
    }
}
