package com.vknxworks.linkctrl.ui.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container
import com.vknxworks.linkctrl.data.Typing
import com.vknxworks.linkctrl.ui.components.CtrlCard
import com.vknxworks.linkctrl.ui.components.CtrlSecondaryButton
import com.vknxworks.linkctrl.ui.components.FitWords
import com.vknxworks.linkctrl.ui.components.CtrlSquareButton
import com.vknxworks.linkctrl.ui.components.CtrlTextField
import com.vknxworks.linkctrl.ui.components.Group
import com.vknxworks.linkctrl.ui.components.GroupRow
import com.vknxworks.linkctrl.ui.components.MessageView
import com.vknxworks.linkctrl.ui.components.ScreenTopBar
import com.vknxworks.linkctrl.ui.theme.CtrlColors
import com.vknxworks.linkctrl.ui.theme.CtrlShapes
import com.vknxworks.linkctrl.ui.theme.Gutter
import com.vknxworks.linkctrl.ui.theme.PulseColors
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The phone as touchpad (move, tap, two-finger tap for right click, three for middle, two-finger scroll, hold
 * to drag) and keyboard; or as presenter (next/previous slide, start/stop, zoom, the laser pointer).
 */
@Composable
fun TouchpadScreen(id: String, presenter: Boolean) {
    val c = LocalContext.current.container
    val hub = c.hub
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        ScreenTopBar(stringResource(if (presenter) R.string.presenter else R.string.touchpad) + " · " + hub.nameOf(id))
        // On a phone on its side the keys left no height for the pad: there the pad stands beside them, and they scroll.
        val low = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
        val keys: @Composable () -> Unit = {
            if (presenter) {
                PresenterButtons(id)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((label, what) in listOf(R.string.mouse_left to "singleclick", R.string.mouse_middle to "middleclick", R.string.mouse_right to "rightclick")) {
                        CtrlSecondaryButton(onClick = { hub.mousepad(id, what to true) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) { FitWords(stringResource(label), androidx.compose.material3.LocalTextStyle.current, CtrlColors.Text, maxLines = 1) }
                    }
                }
                Keyboard(id)
            }
        }
        val space = Modifier.fillMaxSize().padding(start = Gutter, end = Gutter, bottom = 16.dp)
        if (low) {
            Row(space, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) { Surface(id, presenter) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { keys() }
            }
        } else {
            Column(space, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (presenter) keys()
                Surface(id, presenter)
                if (!presenter) keys()
            }
        }
    }
}

/** The touch surface: one finger moves, taps click, two fingers scroll, holding still drags. */
@Composable
private fun ColumnScope.Surface(id: String, presenter: Boolean) {
    val c = LocalContext.current.container
    val hub = c.hub
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .fillMaxWidth()
            .weight(1f)
            .clip(CtrlShapes.Card)
            .background(CtrlColors.Surface)
            .border(1.dp, CtrlColors.Outline, CtrlShapes.Card)
            .pointerInput(id, presenter, s.touchpadSpeed, s.touchpadScrollReverse) {
                val speed = s.touchpadSpeed.toFloat() / density
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val started = System.nanoTime()
                    var maxPointers = 1
                    var moved = 0f
                    var holding = false
                    var down = 1
                    var scroll = 0f
                    var hold: Job? = null
                    if (!presenter) {
                        hold = scope.launch {
                            delay(500)
                            if (down == 1 && moved < 8f * density) {
                                holding = true
                                hub.mousepad(id, "singlehold" to true)
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        }
                    }
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.filter { it.pressed }
                        down = pressed.size
                        if (pressed.isEmpty()) break
                        maxPointers = maxOf(maxPointers, pressed.size)
                        var dx = 0f
                        var dy = 0f
                        for (ch in pressed) {
                            val d = ch.position - ch.previousPosition
                            dx += d.x
                            dy += d.y
                            ch.consume()
                        }
                        dx /= pressed.size
                        dy /= pressed.size
                        moved += abs(dx) + abs(dy)
                        if (presenter) {
                            if (dx != 0f || dy != 0f) hub.presenter(id, "dx" to dx / density / 400.0, "dy" to dy / density / 400.0)
                        } else if (pressed.size >= 2) {
                            scroll += dy / density
                            if (abs(scroll) > 0.5f) {
                                hub.mousepad(id, "scroll" to true, "dx" to 0.0, "dy" to (if (s.touchpadScrollReverse) -scroll else scroll).toDouble())
                                scroll = 0f
                            }
                        } else if (dx != 0f || dy != 0f) {
                            hub.mousepad(id, "dx" to (dx * speed).toDouble(), "dy" to (dy * speed).toDouble())
                        }
                    }
                    hold?.cancel()
                    when {
                        presenter -> hub.presenter(id, "stop" to true)
                        holding -> hub.mousepad(id, "singlerelease" to true)
                        System.nanoTime() - started < 300_000_000L && moved < 12f * density -> {
                            val what = when (maxPointers) {
                                1 -> "singleclick"
                                2 -> "rightclick"
                                else -> "middleclick"
                            }
                            hub.mousepad(id, what to true)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(if (presenter) R.string.presenter_hint else R.string.touchpad_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = CtrlColors.Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(24.dp),
        )
    }
}

/** A key on the keyboard rows. */
@Composable
private fun Key(label: String, modifier: Modifier, on: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (on) PulseColors.TabFill else CtrlColors.Surface)
            .border(1.dp, CtrlColors.ControlOutline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { FitWords(label, MaterialTheme.typography.labelLarge, if (on) PulseColors.TabInk else CtrlColors.Text, maxLines = 1) }
}

/** Typing: what you type in the field goes to the computer key by key. */
@Composable
private fun Keyboard(id: String) {
    val hub = LocalContext.current.container.hub
    val mods = remember { mutableStateListOf(false, false, false, false) }
    var field by remember { mutableStateOf("") }
    val haptics = LocalHapticFeedback.current
    fun withMods(vararg pairs: Pair<String, Any?>): Array<Pair<String, Any?>> =
        arrayOf(*pairs) + listOf("ctrl", "alt", "shift", "super").filterIndexed { i, _ -> mods[i] }.map { it to true }
    fun special(code: Int) {
        hub.mousepad(id, *withMods("specialKey" to code))
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    CtrlTextField(
        value = field,
        onValueChange = { v ->
            val (back, keys) = Typing.diff(field, v)
            repeat(back) { hub.mousepad(id, *withMods("specialKey" to Typing.BACKSPACE)) }
            keys.forEach { k -> hub.mousepad(id, *withMods("key" to k)) }
            // Keep the field short.
            field = if (v.length > 40) "" else v
        },
        placeholder = { Text(stringResource(R.string.type_here)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onSend = {
            special(Typing.ENTER)
            field = ""
        }),
        modifier = Modifier.fillMaxWidth(),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((l, k) in listOf("Esc" to Typing.ESCAPE, "Tab" to Typing.TAB, "←" to Typing.LEFT, "↑" to Typing.UP, "↓" to Typing.DOWN, "→" to Typing.RIGHT)) Key(l, Modifier.weight(1f)) { special(k) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((l, k) in listOf("⌫" to Typing.BACKSPACE, "⏎" to Typing.ENTER, "Home" to Typing.HOME, "End" to Typing.END, "PgUp" to Typing.PAGE_UP, "PgDn" to Typing.PAGE_DOWN)) Key(l, Modifier.weight(1f)) { special(k) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Ctrl", "Alt", "Shift", "Super").forEachIndexed { i, l -> Key(l, Modifier.weight(1f), on = mods[i]) { mods[i] = !mods[i] } }
        }
    }
}

@Composable
private fun PresenterButtons(id: String) {
    val hub = LocalContext.current.container.hub
    val haptics = LocalHapticFeedback.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((label, code) in listOf(R.string.previous to Typing.PAGE_UP, R.string.next to Typing.PAGE_DOWN)) {
            CtrlCard(Modifier.weight(1f), onClick = {
                hub.mousepad(id, "specialKey" to code)
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }) {
                Text(stringResource(label), style = MaterialTheme.typography.titleLarge, modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp), textAlign = TextAlign.Center)
            }
        }
    }
    val small = listOf<Pair<Int, Array<Pair<String, Any?>>>>(
        R.string.slideshow_start to arrayOf("specialKey" to Typing.F5),
        R.string.slideshow_stop to arrayOf("specialKey" to Typing.ESCAPE),
        R.string.zoom_in to arrayOf("key" to "+", "ctrl" to true),
        R.string.zoom_out to arrayOf("key" to "-", "ctrl" to true),
    )
    small.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (label, body) -> CtrlSecondaryButton(onClick = { hub.mousepad(id, *body) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) { FitWords(stringResource(label), androidx.compose.material3.LocalTextStyle.current, CtrlColors.Text, maxLines = 1) } }
        }
    }
}

/** The other device's commands (KDE Connect's "Run command"). */
@Composable
fun CommandsScreen(id: String) {
    val hub = LocalContext.current.container.hub
    val all by hub.commands.collectAsStateWithLifecycle()
    val list = all[id]
    LaunchedEffect(id) { hub.refreshCommands(id) }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.run_command)) {
            CtrlSquareButton(Icons.Outlined.Refresh, stringResource(R.string.refresh), onClick = { hub.refreshCommands(id) })
            CtrlSquareButton(Icons.Outlined.Edit, stringResource(R.string.edit_commands), onClick = { hub.setupCommands(id) })
        }
        if (list.isNullOrEmpty()) {
            MessageView(Icons.Outlined.Terminal, stringResource(R.string.no_commands), stringResource(R.string.no_commands_body))
            return@Column
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Group(hub.nameOf(id)) {
                list.forEach { cmd -> GroupRow(cmd.name, cmd.command, icon = Icons.Outlined.Terminal, onClick = { hub.runCommand(id, cmd) }) }
            }
        }
    }
}

/** The other device's audio outputs: volume, mute, which one is used. */
@Composable
fun VolumeScreen(id: String) {
    val hub = LocalContext.current.container.hub
    val all by hub.sinks.collectAsStateWithLifecycle()
    val list = all[id]
    LaunchedEffect(id) { hub.refreshSinks(id) }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.volume) + " · " + hub.nameOf(id)) {
            CtrlSquareButton(Icons.Outlined.Refresh, stringResource(R.string.refresh), onClick = { hub.refreshSinks(id) })
        }
        if (list.isNullOrEmpty()) {
            MessageView(Icons.Outlined.VolumeOff, stringResource(R.string.no_outputs), stringResource(R.string.no_outputs_body))
            return@Column
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            list.forEach { sink ->
                CtrlCard(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 6.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = sink.enabled, onClick = { hub.setSinkDefault(id, sink.name) }, colors = RadioButtonDefaults.colors(selectedColor = CtrlColors.Accent))
                            Text(sink.description.ifEmpty { sink.name }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = { hub.setSinkMuted(id, sink.name, !sink.muted) }) {
                                Icon(if (sink.muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp, stringResource(R.string.mute), tint = if (sink.muted) CtrlColors.Error else CtrlColors.Text)
                            }
                        }
                        var v by remember(sink.volume) { mutableFloatStateOf(sink.volume.toFloat()) }
                        Slider(
                            value = v.coerceIn(0f, sink.max.toFloat().coerceAtLeast(1f)),
                            onValueChange = { v = it },
                            onValueChangeFinished = { hub.setSinkVolume(id, sink.name, v.toLong()) },
                            valueRange = 0f..sink.max.toFloat().coerceAtLeast(1f),
                            colors = SliderDefaults.colors(thumbColor = CtrlColors.Accent, activeTrackColor = CtrlColors.Accent),
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        Text("${(v * 100 / sink.max.coerceAtLeast(1)).toInt()} %", style = MaterialTheme.typography.bodySmall, color = CtrlColors.Muted, modifier = Modifier.padding(start = 8.dp))
                        Spacer(Modifier.size(4.dp))
                    }
                }
            }
        }
    }
}
