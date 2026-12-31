package com.vknxworks.linkctrl.ui.devices

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import android.widget.Toast
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.ShortText
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container
import com.vknxworks.linkctrl.data.Plugins
import com.vknxworks.linkctrl.link.Dev
import com.vknxworks.linkctrl.net.Engine.PairState
import com.vknxworks.linkctrl.net.Tls
import com.vknxworks.linkctrl.ui.components.ConfirmDialog
import com.vknxworks.linkctrl.ui.components.CtrlAlertDialog
import com.vknxworks.linkctrl.ui.components.FitWords
import com.vknxworks.linkctrl.ui.components.CtrlBottomSheet
import com.vknxworks.linkctrl.ui.components.CtrlButton
import com.vknxworks.linkctrl.ui.components.CtrlCard
import com.vknxworks.linkctrl.ui.components.CtrlSecondaryButton
import com.vknxworks.linkctrl.ui.components.CtrlTextField
import com.vknxworks.linkctrl.ui.components.Group
import com.vknxworks.linkctrl.ui.components.GroupRow
import com.vknxworks.linkctrl.ui.components.GroupSwitch
import com.vknxworks.linkctrl.ui.components.MessageView
import com.vknxworks.linkctrl.ui.components.ScreenTopBar
import com.vknxworks.linkctrl.ui.components.SectionLabel
import com.vknxworks.linkctrl.ui.lock.AppLock
import com.vknxworks.linkctrl.ui.lock.lockCovering
import com.vknxworks.linkctrl.ui.nav.CommandsRoute
import com.vknxworks.linkctrl.ui.nav.LocalNavigator
import com.vknxworks.linkctrl.ui.nav.PluginsRoute
import com.vknxworks.linkctrl.ui.nav.RemoteRoute
import com.vknxworks.linkctrl.ui.nav.TouchpadRoute
import com.vknxworks.linkctrl.ui.nav.VolumeRoute
import com.vknxworks.linkctrl.ui.theme.CtrlColors
import com.vknxworks.linkctrl.ui.theme.CtrlType
import com.vknxworks.linkctrl.ui.theme.Gutter
import com.vknxworks.linkctrl.ui.theme.PulseColors

/** An action on a device's screen: a tile with an icon and its name. */
data class Tool(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** Tiles three to a row; two on a narrow screen with large text, where the names didn't fit. */
@Composable
fun ToolGrid(tools: List<Tool>) {
    val across = with(androidx.compose.ui.platform.LocalDensity.current) { if (fontScale >= 1.3f && androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() < 600.dp) 2 else 3 }
    Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tools.chunked(across).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { t ->
                    CtrlCard(Modifier.weight(1f), onClick = t.onClick, padding = androidx.compose.foundation.layout.PaddingValues(vertical = 14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(PulseColors.Tile), contentAlignment = Alignment.Center) {
                                Icon(t.icon, null, Modifier.size(20.dp), tint = CtrlColors.Text)
                            }
                            Spacer(Modifier.size(8.dp))
                            FitWords(t.label, MaterialTheme.typography.labelLarge, CtrlColors.Text, textAlign = TextAlign.Center)
                        }
                    }
                }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The big verification key both screens show. */
@Composable
private fun KeyText(key: String?) {
    SelectionContainer { Text(key ?: "--------", style = CtrlType.Readout, color = CtrlColors.Text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
}

/** How long chosen files wait for their device to be connected again. */
private const val CONNECT_MS = 15_000L

/**
 * A device's screen: its state and battery; pairing (with the key both screens show); what you can do with it
 * (send files and text, ring, ping, media, touchpad, presenter, commands, volume); its plugins; the
 * encryption details; unpairing.
 */
@Composable
fun DeviceScreen(id: String) {
    val context = LocalContext.current
    val hub = context.container.hub
    val nav = LocalNavigator.current
    val list by hub.list.collectAsStateWithLifecycle()
    val known by context.container.devices.list.collectAsStateWithLifecycle()
    val d = list.firstOrNull { it.id == id }
    var textDialog by remember { mutableStateOf(false) }
    var pingDialog by remember { mutableStateOf(false) }
    var unpairAsk by remember { mutableStateOf(false) }
    var encryption by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) context.container.appScope.launch(Dispatchers.Main) {
            // Android can end LinkCtrl behind the file page, and the device is connected again a moment later.
            val there = withTimeoutOrNull(CONNECT_MS) { hub.list.first { l -> l.any { it.id == id && it.connected } } } != null
            if (there) hub.sendFiles(id, uris)
            else Toast.makeText(context.applicationContext, context.getString(R.string.files_not_sent), Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(d?.name ?: "")
        if (d == null) {
            MessageView(Icons.Outlined.TravelExplore, stringResource(R.string.device_gone))
            return@Column
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            CtrlCard(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 6.dp)) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(if (d.connected) CtrlColors.Accent else PulseColors.Tile), contentAlignment = Alignment.Center) {
                        Icon(kindIcon(d.kind), null, Modifier.size(28.dp), tint = if (d.connected) CtrlColors.OnAccent else CtrlColors.Text)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name, style = MaterialTheme.typography.titleMedium)
                        Text(devSubtitle(d), style = MaterialTheme.typography.bodySmall, color = CtrlColors.Muted)
                        val where = listOf(kindName(d.kind), d.address).filter { it.isNotEmpty() }.joinToString(" · ")
                        Text(where, style = CtrlType.Data, color = CtrlColors.Muted)
                    }
                }
            }
            if (!d.connected && d.paired) {
                Text(stringResource(R.string.device_not_connected_note, d.name), style = MaterialTheme.typography.bodyMedium, color = CtrlColors.Muted, modifier = Modifier.padding(horizontal = Gutter + 16.dp, vertical = 8.dp))
            }
            if (d.connected && !d.paired) PairCard(d)
            if (d.paired && d.connected) {
                val tools = actions(d, onFiles = { AppLock.expectReturn(); pick.launch(arrayOf("*/*")) }, onText = { textDialog = true }, onPing = { pingDialog = true }, navigate = { nav.navigate(it) })
                if (tools.isNotEmpty()) {
                    SectionLabel(stringResource(R.string.actions), Modifier.padding(start = Gutter + 16.dp, top = 14.dp, bottom = 4.dp))
                    ToolGrid(tools)
                }
            }
            if (d.paired) {
                val cert = d.info?.cert ?: known.firstOrNull { it.id == id }?.certDer()
                val mine = hub.identity?.certDer?.let { Tls.fingerprint(it) } ?: ""
                Group(stringResource(R.string.device_group)) {
                    GroupRow(stringResource(R.string.plugins), stringResource(R.string.plugins_sub), icon = Icons.Outlined.Extension, showChevron = true, onClick = { nav.navigate(PluginsRoute(id)) })
                    val info = stringResource(R.string.encryption_mine) + "\n" + mine + "\n\n" + stringResource(R.string.encryption_theirs, d.name) + "\n" + (cert?.let { Tls.fingerprint(it) } ?: "")
                    GroupRow(stringResource(R.string.encryption), "TLS · SHA-256 " + mine.take(23) + "…", icon = Icons.Outlined.Lock, showChevron = true, onClick = { encryption = info })
                    GroupRow(stringResource(R.string.unpair), stringResource(R.string.unpair_sub, d.name), icon = Icons.Outlined.DeleteOutline, iconTint = CtrlColors.Error, titleColor = CtrlColors.Error, onClick = { unpairAsk = true })
                }
            }
        }
    }
    if (textDialog) {
        TextDialog(stringResource(R.string.send_text_title), stringResource(R.string.send_text_body), multiline = true, onDismiss = { textDialog = false }) {
            hub.sendText(id, it)
            textDialog = false
        }
    }
    if (pingDialog) {
        TextDialog(stringResource(R.string.send_ping), null, placeholder = stringResource(R.string.ping_message_optional), allowEmpty = true, onDismiss = { pingDialog = false }) {
            hub.ping(id, it.trim())
            pingDialog = false
        }
    }
    encryption?.let { info ->
        CtrlAlertDialog(
            onDismissRequest = { encryption = null },
            title = { Text(stringResource(R.string.encryption), style = MaterialTheme.typography.titleLarge) },
            text = { SelectionContainer { Text(info, style = CtrlType.Data) } },
            confirmButton = { TextButton(onClick = { encryption = null }) { Text(stringResource(R.string.lock_ok)) } },
        )
    }
    if (unpairAsk) {
        ConfirmDialog(stringResource(R.string.unpair_title, d?.name ?: ""), stringResource(R.string.unpair_body), stringResource(R.string.unpair), onDismiss = { unpairAsk = false }) {
            unpairAsk = false
            hub.unpair(id)
            nav.back()
        }
    }
}

/** What you can do with a connected, paired device. */
@Composable
private fun actions(d: Dev, onFiles: () -> Unit, onText: () -> Unit, onPing: () -> Unit, navigate: (Any) -> Unit): List<Tool> {
    val context = LocalContext.current
    val hub = context.container.hub
    val s by context.container.settings.settings.collectAsStateWithLifecycle()
    val known = context.container.devices.get(d.id)
    fun ok(kind: String) = d.can(kind) && known?.enabled(Plugins.pluginOf(kind)) != false
    val out = mutableListOf<Tool>()
    if (ok("kdeconnect.share.request")) {
        out += Tool(Icons.Outlined.Send, stringResource(R.string.send_files), onFiles)
        out += Tool(Icons.Outlined.ShortText, stringResource(R.string.send_text), onText)
    }
    if (ok("kdeconnect.clipboard") && s.clipboardSend) out += Tool(Icons.Outlined.ContentPaste, stringResource(R.string.send_clipboard)) { hub.clipboard.sendNow(d.id) }
    if (ok("kdeconnect.mpris.request") && s.mprisControl) out += Tool(Icons.Outlined.MusicNote, stringResource(R.string.media)) {
        hub.selected.value = d.id
        navigate(RemoteRoute)
    }
    if (s.remoteInput && ok("kdeconnect.mousepad.request")) out += Tool(Icons.Outlined.TouchApp, stringResource(R.string.touchpad)) { navigate(TouchpadRoute(d.id)) }
    if (s.remoteInput && ok("kdeconnect.presenter")) out += Tool(Icons.Outlined.Slideshow, stringResource(R.string.presenter)) { navigate(TouchpadRoute(d.id, presenter = true)) }
    if (s.runCommands && ok("kdeconnect.runcommand.request")) out += Tool(Icons.Outlined.Terminal, stringResource(R.string.run_command)) { navigate(CommandsRoute(d.id)) }
    if (ok("kdeconnect.systemvolume.request")) out += Tool(Icons.Outlined.VolumeUp, stringResource(R.string.volume)) { navigate(VolumeRoute(d.id)) }
    if (ok("kdeconnect.findmyphone.request")) out += Tool(Icons.Outlined.WifiTethering, stringResource(R.string.ring)) { hub.ringRemote(d.id) }
    if (ok("kdeconnect.ping")) out += Tool(Icons.Outlined.NotificationsActive, stringResource(R.string.ping), onPing)
    return out
}

@Composable
private fun PairCard(d: Dev) {
    val hub = LocalContext.current.container.hub
    CtrlCard(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 10.dp)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (d.pair) {
                PairState.REQUESTED_BY_PEER -> {
                    Text(stringResource(R.string.wants_to_pair_with_phone, d.name), style = MaterialTheme.typography.titleMedium)
                    KeyText(d.key)
                    Text(stringResource(R.string.check_key), style = MaterialTheme.typography.bodyMedium, color = CtrlColors.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CtrlSecondaryButton(onClick = { hub.rejectPair(d.id) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.reject)) }
                        CtrlButton(stringResource(R.string.accept), onClick = { hub.acceptPair(d.id) }, modifier = Modifier.weight(1f))
                    }
                }
                PairState.REQUESTED -> {
                    Text(stringResource(R.string.waiting_to_accept, d.name), style = MaterialTheme.typography.titleMedium)
                    KeyText(d.key)
                    Text(stringResource(R.string.check_key), style = MaterialTheme.typography.bodyMedium, color = CtrlColors.Muted)
                    CtrlSecondaryButton(onClick = { hub.rejectPair(d.id) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
                }
                else -> {
                    Text(stringResource(R.string.not_paired), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.pair_explain, d.name), style = MaterialTheme.typography.bodyMedium, color = CtrlColors.Muted)
                    CtrlButton(stringResource(R.string.pair), onClick = { hub.requestPair(d.id) }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** A dialog asking for a line (or a few) of text. */
@Composable
fun TextDialog(title: String, body: String?, placeholder: String? = null, multiline: Boolean = false, allowEmpty: Boolean = false, onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    CtrlAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium)
                CtrlTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = !multiline,
                    minLines = if (multiline) 4 else 1,
                    placeholder = placeholder?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSend(text) }, enabled = allowEmpty || text.isNotBlank()) { Text(stringResource(R.string.send)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = CtrlColors.Text) } },
    )
}

/** The device's plugins, each on or off for it. */
@Composable
fun PluginsScreen(id: String) {
    val context = LocalContext.current
    val hub = context.container.hub
    val known by context.container.devices.list.collectAsStateWithLifecycle()
    val k = known.firstOrNull { it.id == id }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.plugins_for, k?.name ?: hub.nameOf(id)))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Group(footer = stringResource(R.string.plugins_footer)) {
                for ((key, icon, title, sub) in pluginList()) {
                    GroupSwitch(title, sub, checked = k?.enabled(key) != false, icon = icon) { hub.setPluginEnabled(id, key, it) }
                }
            }
        }
    }
}

private data class PluginItem(val key: String, val icon: ImageVector, val title: String, val sub: String)

@Composable
private fun pluginList(): List<PluginItem> = listOf(
    PluginItem("battery", Icons.Outlined.BatteryFull, stringResource(R.string.p_battery), stringResource(R.string.p_battery_sub)),
    PluginItem("clipboard", Icons.Outlined.ContentPaste, stringResource(R.string.p_clipboard), stringResource(R.string.p_clipboard_sub)),
    PluginItem(Plugins.CLIPBOARD_RECEIVE, Icons.Outlined.ContentPaste, stringResource(R.string.p_clipboard_receive), stringResource(R.string.p_clipboard_receive_sub)),
    PluginItem("notifications", Icons.Outlined.Notifications, stringResource(R.string.p_notifications), stringResource(R.string.p_notifications_sub)),
    PluginItem("share", Icons.Outlined.Share, stringResource(R.string.p_share), stringResource(R.string.p_share_sub)),
    PluginItem("ping", Icons.Outlined.NotificationsActive, stringResource(R.string.ping), stringResource(R.string.p_ping_sub)),
    PluginItem("findmyphone", Icons.Outlined.WifiTethering, stringResource(R.string.p_findmyphone), stringResource(R.string.p_findmyphone_sub)),
    PluginItem("mpris", Icons.Outlined.MusicNote, stringResource(R.string.p_mpris), stringResource(R.string.p_mpris_sub)),
    PluginItem("runcommand", Icons.Outlined.Terminal, stringResource(R.string.p_runcommand), stringResource(R.string.p_runcommand_sub)),
    PluginItem("input", Icons.Outlined.SettingsRemote, stringResource(R.string.p_input), stringResource(R.string.p_input_sub)),
    PluginItem("volume", Icons.Outlined.VolumeUp, stringResource(R.string.p_volume), stringResource(R.string.p_volume_sub)),
    PluginItem("sms", Icons.Outlined.Sms, stringResource(R.string.p_sms), stringResource(R.string.p_sms_sub)),
    PluginItem("telephony", Icons.Outlined.Call, stringResource(R.string.p_telephony), stringResource(R.string.p_telephony_sub)),
    PluginItem("contacts", Icons.Outlined.Contacts, stringResource(R.string.p_contacts), stringResource(R.string.p_contacts_sub)),
    PluginItem("connectivity", Icons.Outlined.SignalCellularAlt, stringResource(R.string.p_connectivity), stringResource(R.string.p_connectivity_sub)),
)

/** "Pair with …?" over the app: the key both screens show, Accept or Reject. */
@Composable
fun PairPrompt() {
    val c = LocalContext.current.container
    val hub = c.hub
    val id by hub.pairPrompt.collectAsStateWithLifecycle()
    val list by hub.list.collectAsStateWithLifecycle()
    val d = id?.let { i -> list.firstOrNull { it.id == i } } ?: return
    if (lockCovering(c.vault) || d.pair != PairState.REQUESTED_BY_PEER) return
    CtrlAlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.pair_with_title, d.name), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // The key first: with large text it stood below the explanation, out of sight, with "Accept" in sight.
                KeyText(d.key)
                Text(stringResource(R.string.pair_with_body, d.name), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = { hub.acceptPair(d.id) }) { Text(stringResource(R.string.accept), color = CtrlColors.AccentText) } },
        dismissButton = { TextButton(onClick = { hub.rejectPair(d.id) }) { Text(stringResource(R.string.reject), color = CtrlColors.Text) } },
        guard = true,
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
/** Right after a first pairing: what the new device may do. The powerful plugins start off (Plugins.NEW_PAIRING_OFF). */
@Composable
fun NewPairingPrompt() {
    val c = LocalContext.current.container
    val hub = c.hub
    val id by hub.newPairing.collectAsStateWithLifecycle()
    val known by c.devices.list.collectAsStateWithLifecycle()
    val k = id?.let { i -> known.firstOrNull { it.id == i } } ?: return
    if (lockCovering(c.vault)) return
    val items = pluginList().filter { it.key in Plugins.NEW_PAIRING_OFF }
    CtrlBottomSheet(onDismissRequest = { hub.newPairing.value = null }, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.new_pairing_title, k.name), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
            Text(stringResource(R.string.new_pairing_body), style = MaterialTheme.typography.bodyMedium, color = CtrlColors.Muted, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            Group {
                for ((key, icon, title, sub) in items) {
                    GroupSwitch(title, sub, checked = k.enabled(key), icon = icon) { hub.setPluginEnabled(k.id, key, it) }
                }
            }
            CtrlButton(stringResource(R.string.done), onClick = { hub.newPairing.value = null }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}

/** A paired device is ringing this phone: a big "Found it" over everything. */
@Composable
fun FoundItOverlay() {
    val hub = LocalContext.current.container.hub
    val name by hub.ring.ringing.collectAsStateWithLifecycle()
    val n = name ?: return
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(CtrlColors.Background).clickable { hub.ring.stop() }.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Outlined.WifiTethering, null, Modifier.size(88.dp), tint = CtrlColors.AccentText)
            Spacer(Modifier.size(24.dp))
            Text(stringResource(R.string.looking_for_phone, n), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.size(32.dp))
            CtrlButton(stringResource(R.string.found_it), onClick = { hub.ring.stop() }, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp))
        }
    }
}
