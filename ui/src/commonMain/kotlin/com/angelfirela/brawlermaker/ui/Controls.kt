package com.angelfirela.brawlermaker.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

private val fieldShape = RoundedCornerShape(8.dp)

@Composable
private fun Modifier.fieldBox(interaction: MutableInteractionSource): Modifier {
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val outline by animateColorAsState(if (focused) Palette.yellow else if (hovered) Palette.blue else Palette.ink, tween(110))
    return this.clip(fieldShape).background(Palette.field).border(2.dp, outline, fieldShape)
}

@Composable
fun TextInput(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    maxLength: Int,
    modifier: Modifier = Modifier,
    multiline: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Title(label, size = 15.sp)
        BasicTextField(
            value, { onChange(it.take(maxLength)) },
            Modifier.fillMaxWidth().fieldBox(interaction).semantics { contentDescription = label },
            interactionSource = interaction,
            // The padding is part of the field, so clicking anywhere in the box starts typing.
            decorationBox = { text ->
                Box(Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
                    if (value.isEmpty()) Body(placeholder, color = Palette.muted.copy(alpha = 0.55f), size = 16.sp)
                    text()
                }
            },
            singleLine = !multiline, minLines = if (multiline) 2 else 1, maxLines = if (multiline) 5 else 1,
            textStyle = TextStyle(Color.White, 16.sp, FontWeight.Medium), cursorBrush = SolidColor(Palette.yellow),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
        )
    }
}

/**
 * A number that can be dragged or typed. The slider covers the values that make sense ([slider]);
 * typing allows anything up to the hard [limits].
 */
@Composable
fun NumberInput(
    label: String,
    value: Int,
    onChange: (Int) -> Unit,
    slider: IntRange,
    limits: IntRange,
    step: Int,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    hint: String? = null,
    help: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    // While typing, keep exactly what was typed, so clearing the box doesn't fight the user.
    var typed by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Image(painterResource(icon), null, Modifier.size(20.dp))
            Title(label, size = 15.sp)
            if (help != null) HelpDot(label, help)
            if (hint != null) Body(hint, Modifier.weight(1f), size = 13.sp, maxLines = 1, align = TextAlign.End)
            else Spacer(Modifier.weight(1f))
            BasicTextField(
                typed ?: value.toString(),
                { text ->
                    val clean = text.filterIndexed { i, c -> c.isDigit() || (c == '-' && i == 0 && limits.first < 0) }.take(6)
                    typed = clean
                    clean.toIntOrNull()?.let { onChange(it.coerceIn(limits)) }
                },
                Modifier.width(76.dp).fieldBox(interaction)
                    .onFocusChanged { if (!it.isFocused) typed = null }
                    .semantics { contentDescription = label },
                interactionSource = interaction,
                decorationBox = { text -> Box(Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) { text() } },
                singleLine = true,
                textStyle = TextStyle(Color.White, 16.sp, FontWeight.Bold, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(Palette.yellow),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            )
        }
        SliderBar(label, value, { typed = null; onChange(it.coerceIn(limits)) }, slider, step)
    }
}

/** A small question mark that explains something, when the mouse is on it or after a tap. */
@Composable
fun HelpDot(label: String, text: String) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var opened by remember { mutableStateOf(false) }
    val shown = hovered || opened
    Box {
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(if (shown) Palette.yellow else Palette.panelLight).border(1.5.dp, Palette.ink, CircleShape)
                .hoverable(interaction).pointerHoverIcon(PointerIcon.Hand)
                .clickable(interaction, null, role = Role.Button, onClickLabel = "Explain $label") { opened = !opened }
                .semantics { contentDescription = "About $label: $text" },
            contentAlignment = Alignment.Center,
        ) { Title("?", size = 13.sp) }
        if (shown) Popup(
            remember { AboveOrBelow }, onDismissRequest = { opened = false },
        ) {
            Box(
                Modifier.padding(6.dp).widthIn(max = 280.dp).clip(fieldShape).background(Palette.ink).border(2.dp, Palette.yellow, fieldShape).padding(horizontal = 12.dp, vertical = 9.dp),
            ) { Body(text, color = Color.White, size = 14.sp) }
        }
    }
}

/** Above what it belongs to when there's room, and always inside the window. */
private object AboveOrBelow : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val above = anchorBounds.top - popupContentSize.height
        return IntOffset(x, if (above >= 0) above else anchorBounds.bottom)
    }
}

/** A chip that is on or off. */
@Composable
fun Switch(label: String, on: Boolean, onChange: (Boolean) -> Unit, offLabel: String = label) {
    val feel = rememberFeel()
    Box(
        feel.motion.clip(fieldShape).background(if (on) Palette.green else Palette.field).then(feel.glow).border(2.5.dp, feel.outline(), fieldShape)
            .toggleable(on, feel.interaction, null, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) { Title(if (on) label else offLabel, size = 14.sp, color = if (on) Color.White else Palette.muted) }
}

@Composable
private fun SliderBar(label: String, value: Int, onChange: (Int) -> Unit, range: IntRange, step: Int) {
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(value)
    val span = (range.last - range.first).toFloat()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val thumbScale by animateFloatAsState(if (dragging) 1.25f else if (hovered) 1.14f else 1f, spring(0.55f, Spring.StiffnessMedium))
    val thumb = 26.dp
    fun snap(fraction: Float): Int {
        val raw = range.first + fraction.coerceIn(0f, 1f) * span
        return (range.first + ((raw - range.first) / step).roundToInt() * step).coerceIn(range)
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(34.dp)
            .semantics {
                contentDescription = "$label slider"
                stateDescription = value.toString()
                progressBarRangeInfo = ProgressBarRangeInfo(
                    value.coerceIn(range).toFloat(), range.first.toFloat()..range.last.toFloat(), ((range.last - range.first) / step - 1).coerceAtLeast(0),
                )
                setProgress { change(it.roundToInt().coerceIn(range)); true }
            }
            .onKeyEvent {
                val direction = when (it.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
                if (direction != 0 && it.type == KeyEventType.KeyDown) change((current + direction * step).coerceIn(range))
                direction != 0
            }
            .focusable(interactionSource = interaction)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(range, step) {
                val margin = thumb.toPx() / 2
                fun moveTo(x: Float) = change(snap((x - margin) / (size.width - 2 * margin)))
                awaitEachGesture {
                    val down = awaitFirstDown()
                    try {
                        if (down.type == PointerType.Mouse) {
                            // A mouse can't be scrolling, so follow it from the very first pixel.
                            dragging = true
                            moveTo(down.position.x)
                            horizontalDrag(down.id) { it.consume(); moveTo(it.position.x) }
                        } else {
                            // Wait to see whether the finger is scrolling the page before moving anything.
                            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { event, _ -> event.consume() }
                            if (drag != null) {
                                dragging = true
                                moveTo(drag.position.x)
                                horizontalDrag(drag.id) { it.consume(); moveTo(it.position.x) }
                            } else {
                                val end = currentEvent.changes.firstOrNull { it.id == down.id }
                                if (end != null && end.changedToUp()) moveTo(end.position.x)
                            }
                        }
                    } finally {
                        dragging = false
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val fraction = ((value - range.first) / span).coerceIn(0f, 1f)
        val x = (maxWidth - thumb) * fraction
        Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(Palette.ink).padding(2.5.dp)) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(Palette.field))
            Box(Modifier.width(x + thumb / 2).fillMaxHeight().clip(CircleShape).background(Palette.blue))
        }
        Box(
            Modifier.offset(x = x).size(thumb).scale(thumbScale).clip(CircleShape).background(Palette.ink).padding(3.dp)
                .clip(CircleShape).background(if (focused || dragging) Color.White else Palette.yellow)
        )
    }
}

/** A row that shows the current choice and opens a picker. */
@Composable
fun ChoiceRow(
    label: String, value: String, detail: String?, icon: String?, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier,
    portrait: @Composable () -> Unit = { Portrait(icon, 52.dp, color) },
) {
    val feel = rememberFeel(grow = 1.012f)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Title(label, size = 15.sp)
        Row(
            Modifier.fillMaxWidth().then(feel.motion).clip(fieldShape).background(Palette.field).then(feel.glow)
                .border(2.dp, feel.outline(), fieldShape).clickable(feel.interaction, null, role = Role.Button, onClickLabel = "Change $label", onClick = onClick).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            portrait()
            Column(Modifier.weight(1f)) {
                Title(value, size = 17.sp)
                if (detail != null) Body(detail, size = 13.sp, maxLines = 1)
            }
            Title("Change", Modifier.padding(end = 6.dp), size = 14.sp, color = Palette.yellow)
        }
    }
}

/** [portrait] draws something else than the [icon], at the size it's given. */
class Choice(val id: String, val label: String, val detail: String?, val icon: String?, val portrait: (@Composable (Dp) -> Unit)? = null, val group: Int = 0)

/**
 * Full-size searchable picker. With [groups], one group shows at a time but searching looks through all of them.
 * [extra] is shown below the search with the open group and whether anything was found.
 */
@Composable
fun PickerDialog(
    title: String, choices: List<Choice>, selected: String?, onPick: (String) -> Unit, onDismiss: () -> Unit,
    groups: List<String> = emptyList(), detailLines: Int = 1, extra: @Composable (group: Int, found: Boolean) -> Unit = { _, _ -> },
) {
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(choices.firstOrNull { it.id == selected }?.group ?: 0) }
    val shown = remember(query, choices, group) {
        val words = query.trim().split(' ').filter(String::isNotEmpty)
        if (words.isEmpty() && groups.isNotEmpty()) choices.filter { it.group == group }
        else choices.filter { choice -> words.all { choice.label.contains(it, true) || choice.detail.orEmpty().contains(it, true) } }
    }
    val grid = rememberLazyGridState(remember { shown.indexOfFirst { it.id == selected }.coerceAtLeast(0) })
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Panel(Modifier.popIn().padding(12.dp).widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight(0.92f), color = Palette.panel.copy(alpha = 1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(title, Modifier.weight(1f))
                BrawlButton("Close", onDismiss, color = Palette.red, size = 14.sp, padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp))
            }
            TextInput("Search", query, { query = it }, "Type a name", 40)
            if (groups.isNotEmpty() && query.isBlank()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEachIndexed { i, name ->
                    BrawlButton(name, { group = i }, color = if (i == group) Palette.yellow else Palette.grey, size = 14.sp, padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp))
                }
            }
            if (shown.isEmpty() && query.isNotBlank()) Body("Nothing matches “$query”.")
            extra(if (query.isBlank()) group else -1, shown.isNotEmpty())
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyVerticalGrid(
                    GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(start = 4.dp, end = 4.dp + scrollbarSpace, top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(shown, key = { it.id }) { choice ->
                        val active = choice.id == selected
                        val feel = rememberFeel(grow = 1.03f)
                        Row(
                            Modifier.fillMaxWidth().then(feel.motion).clip(fieldShape).background(if (active) Palette.blue else Palette.panelLight).then(feel.glow)
                                .border(2.dp, feel.outline(if (active) Palette.yellow else Palette.ink), fieldShape)
                                .clickable(feel.interaction, null, role = Role.RadioButton) { onPick(choice.id) }.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            choice.portrait?.invoke(60.dp) ?: Portrait(choice.icon, 46.dp)
                            Column(Modifier.weight(1f)) {
                                Title(choice.label, size = 13.sp, maxLines = 3)
                                if (choice.detail != null) Body(choice.detail, size = 11.sp, maxLines = detailLines)
                            }
                        }
                    }
                }
                EdgeScrollbar(grid)
            }
        }
    }
}

@Composable
fun NoticeDialog(notice: Notice, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties()) {
        Panel(Modifier.popIn().widthIn(max = 440.dp).fillMaxWidth(), padding = 20.dp, color = Palette.panel.copy(alpha = 1f)) {
            Title(notice.title, size = 22.sp, maxLines = 3)
            Body(notice.text, size = 15.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                if (notice.confirm != null) {
                    BrawlButton("Cancel", onDismiss, color = Palette.grey, size = 16.sp)
                    BrawlButton(notice.confirm, { onDismiss(); notice.onConfirm() }, color = if (notice.harmless) Palette.green else Palette.red, size = 16.sp)
                } else BrawlButton("OK", onDismiss, color = Palette.green, size = 16.sp)
            }
        }
    }
}

/** Dialogs bounce in slightly instead of just being there. */
@Composable
private fun Modifier.popIn(): Modifier {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, spring(0.7f, Spring.StiffnessMediumLow)) }
    return graphicsLayer {
        scaleX = 0.9f + 0.1f * shown.value
        scaleY = scaleX
        alpha = (shown.value * 1.6f).coerceIn(0f, 1f)
    }
}

@Composable
fun ProgressBar(progress: Float?, modifier: Modifier = Modifier) {
    val smooth by animateFloatAsState(progress ?: 0f, tween(200))
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier.fillMaxWidth().height(24.dp).clip(shape).background(Palette.ink).padding(3.dp).clip(shape).background(Palette.field)
            .semantics { progressBarRangeInfo = progress?.let { ProgressBarRangeInfo(it, 0f..1f) } ?: ProgressBarRangeInfo.Indeterminate },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (progress != null) {
            Box(Modifier.fillMaxWidth(smooth.coerceIn(0f, 1f)).fillMaxHeight().background(Palette.green))
            Title("${(progress * 100).toInt()}%", Modifier.align(Alignment.Center), size = 13.sp)
        } else IndeterminateStripes()
    }
}
