package com.vknxworks.linkctrl.ui.remote

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container
import com.vknxworks.linkctrl.data.Plugins
import com.vknxworks.linkctrl.link.Dev
import com.vknxworks.linkctrl.ui.components.ChoiceSheet
import com.vknxworks.linkctrl.ui.components.CtrlCard
import com.vknxworks.linkctrl.ui.components.MessageView
import com.vknxworks.linkctrl.ui.components.PickerField
import com.vknxworks.linkctrl.ui.components.SectionLabel
import com.vknxworks.linkctrl.ui.components.TabTitle
import com.vknxworks.linkctrl.ui.components.bottomClearance
import com.vknxworks.linkctrl.ui.devices.Tool
import com.vknxworks.linkctrl.ui.devices.ToolGrid
import com.vknxworks.linkctrl.ui.nav.CommandsRoute
import com.vknxworks.linkctrl.ui.nav.LocalNavigator
import com.vknxworks.linkctrl.ui.nav.RemoteRoute
import com.vknxworks.linkctrl.ui.nav.TouchpadRoute
import com.vknxworks.linkctrl.ui.nav.VolumeRoute
import com.vknxworks.linkctrl.ui.nav.rememberTabScrollState
import com.vknxworks.linkctrl.ui.theme.CtrlColors
import com.vknxworks.linkctrl.ui.theme.CtrlType
import com.vknxworks.linkctrl.ui.theme.Gutter
import com.vknxworks.linkctrl.ui.theme.PulseColors
import kotlinx.coroutines.delay

fun mmss(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * Remote: the paired computer's media (player, album art, title, seek, play/pause, volume) and one tap to the
 * touchpad, presenter, commands and volume. With several devices connected, pills at the top choose which one.
 */
@Composable
fun RemoteScreen() {
    val context = LocalContext.current
    val hub = context.container.hub
    val nav = LocalNavigator.current
    val list by hub.list.collectAsStateWithLifecycle()
    val selected by hub.selected.collectAsStateWithLifecycle()
    val s by context.container.settings.settings.collectAsStateWithLifecycle()
    val reach = list.filter { it.paired && it.connected }
    val target = reach.firstOrNull { it.id == selected } ?: reach.firstOrNull { it.can("kdeconnect.mpris.request") } ?: reach.firstOrNull()

    Column(Modifier.fillMaxSize().verticalScroll(rememberTabScrollState(RemoteRoute)).statusBarsPadding().bottomClearance()) {
        TabTitle(stringResource(R.string.tab_remote))
        if (target == null) {
            MessageView(Icons.Outlined.DevicesOther, stringResource(R.string.remote_none), stringResource(R.string.remote_none_body))
            return@Column
        }
        if (reach.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                reach.forEach { d ->
                    val on = d.id == target.id
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (on) PulseColors.TabFill else CtrlColors.Surface)
                            .clickable { hub.selected.value = d.id }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    ) { Text(d.name, style = MaterialTheme.typography.labelLarge, color = if (on) PulseColors.TabInk else CtrlColors.Text) }
                }
            }
        }
        val known = context.container.devices.get(target.id)
        fun ok(kind: String) = target.can(kind) && known?.enabled(Plugins.pluginOf(kind)) != false
        if (s.mprisControl && ok("kdeconnect.mpris.request")) {
            SectionLabel(stringResource(R.string.media), Modifier.padding(start = Gutter + 16.dp, top = 14.dp, bottom = 8.dp))
            MediaCard(target)
        }
        val tools = mutableListOf<Tool>()
        if (s.remoteInput && ok("kdeconnect.mousepad.request")) tools += Tool(Icons.Outlined.TouchApp, stringResource(R.string.touchpad)) { nav.navigate(TouchpadRoute(target.id)) }
        if (s.remoteInput && ok("kdeconnect.presenter")) tools += Tool(Icons.Outlined.Slideshow, stringResource(R.string.presenter)) { nav.navigate(TouchpadRoute(target.id, true)) }
        if (s.runCommands && ok("kdeconnect.runcommand.request")) tools += Tool(Icons.Outlined.Terminal, stringResource(R.string.run_command)) { nav.navigate(CommandsRoute(target.id)) }
        if (ok("kdeconnect.systemvolume.request")) tools += Tool(Icons.Outlined.VolumeUp, stringResource(R.string.volume)) { nav.navigate(VolumeRoute(target.id)) }
        if (s.clipboardSend && ok("kdeconnect.clipboard")) tools += Tool(Icons.Outlined.ContentPaste, stringResource(R.string.send_clipboard)) { hub.clipboard.sendNow(target.id) }
        if (ok("kdeconnect.findmyphone.request")) tools += Tool(Icons.Outlined.WifiTethering, stringResource(R.string.ring)) { hub.ringRemote(target.id) }
        if (tools.isNotEmpty()) {
            SectionLabel(stringResource(R.string.control), Modifier.padding(start = Gutter + 16.dp, top = 14.dp, bottom = 4.dp))
            ToolGrid(tools)
        }
    }
}

@Composable
private fun MediaCard(d: Dev) {
    val hub = LocalContext.current.container.hub
    val all by hub.media.collectAsStateWithLifecycle()
    val m = all[d.id]
    val p = m?.player
    var choose by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(p?.playing) {
        while (p?.playing == true) {
            now = android.os.SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    LaunchedEffect(d.id) { hub.refreshRemote(d.id) }
    CtrlCard(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 4.dp)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (m == null || m.players.isEmpty() || p == null) {
                Text(stringResource(R.string.nothing_playing), style = MaterialTheme.typography.bodyMedium, color = CtrlColors.Muted)
                return@Column
            }
            if (m.players.size > 1) PickerField(stringResource(R.string.player), m.current, onClick = { choose = true })
            Row(verticalAlignment = Alignment.CenterVertically) {
                val art = remember(p.art) { p.art?.let { b -> runCatching { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull() } }
                Box(Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)).background(PulseColors.Tile), contentAlignment = Alignment.Center) {
                    if (art != null) Image(art, null, Modifier.fillMaxSize().aspectRatio(1f), contentScale = ContentScale.Crop)
                    else Icon(Icons.Outlined.MusicNote, null, Modifier.size(32.dp), tint = CtrlColors.Muted)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.title.ifEmpty { m.current }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(p.artist, p.album).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = CtrlColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (p.length > 0) {
                var dragging by remember { mutableStateOf<Float?>(null) }
                val pos = p.positionNow(now)
                Slider(
                    value = dragging ?: (pos.toFloat() / p.length).coerceIn(0f, 1f),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { hub.mediaSeek(d.id, (it * p.length).toLong()) }
                        dragging = null
                    },
                    enabled = p.canSeek,
                    colors = SliderDefaults.colors(thumbColor = CtrlColors.Accent, activeTrackColor = CtrlColors.Accent),
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(mmss(dragging?.let { (it * p.length).toLong() } ?: pos), style = CtrlType.Data, color = CtrlColors.Muted, modifier = Modifier.weight(1f))
                    Text(mmss(p.length), style = CtrlType.Data, color = CtrlColors.Muted)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { hub.mediaAction(d.id, "Previous") }, enabled = p.canPrev) { Icon(Icons.Outlined.SkipPrevious, stringResource(R.string.previous), Modifier.size(30.dp)) }
                FilledIconButton(
                    onClick = { hub.mediaAction(d.id, "PlayPause") },
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = CtrlColors.Accent, contentColor = CtrlColors.OnAccent),
                ) { Icon(if (p.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(R.string.play_pause), Modifier.size(32.dp)) }
                IconButton(onClick = { hub.mediaAction(d.id, "Next") }, enabled = p.canNext) { Icon(Icons.Outlined.SkipNext, stringResource(R.string.next), Modifier.size(30.dp)) }
            }
            var vol by remember(p.volume) { mutableFloatStateOf(p.volume.toFloat()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.VolumeUp, stringResource(R.string.volume), Modifier.size(20.dp), tint = CtrlColors.Muted)
                Spacer(Modifier.width(10.dp))
                Slider(
                    value = vol,
                    onValueChange = { vol = it },
                    onValueChangeFinished = { hub.mediaVolume(d.id, vol.toLong()) },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = CtrlColors.Accent, activeTrackColor = CtrlColors.Accent),
                )
            }
        }
    }
    if (choose && m != null) {
        ChoiceSheet(stringResource(R.string.player), m.players.map { it to it }, m.current, onDismiss = { choose = false }) {
            hub.choosePlayer(d.id, it)
            choose = false
        }
    }
}
