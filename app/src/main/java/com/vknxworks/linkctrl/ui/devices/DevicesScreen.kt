package com.vknxworks.linkctrl.ui.devices

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material.icons.outlined.Tv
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container
import com.vknxworks.linkctrl.data.settings.SettingsBackups
import com.vknxworks.linkctrl.link.Dev
import com.vknxworks.linkctrl.net.Engine.PairState
import com.vknxworks.linkctrl.ui.components.CtrlAlertDialog
import com.vknxworks.linkctrl.ui.components.CtrlCard
import com.vknxworks.linkctrl.ui.components.CtrlSquareButton
import com.vknxworks.linkctrl.ui.components.CtrlTextField
import com.vknxworks.linkctrl.ui.components.Group
import com.vknxworks.linkctrl.ui.components.GroupRow
import com.vknxworks.linkctrl.ui.components.StatusDot
import com.vknxworks.linkctrl.ui.components.StatusTag
import com.vknxworks.linkctrl.ui.components.TabTitle
import com.vknxworks.linkctrl.ui.components.bottomClearance
import com.vknxworks.linkctrl.ui.nav.DeviceRoute
import com.vknxworks.linkctrl.ui.nav.DevicesRoute
import com.vknxworks.linkctrl.ui.nav.LocalNavigator
import com.vknxworks.linkctrl.ui.nav.rememberTabScrollState
import com.vknxworks.linkctrl.ui.theme.CtrlColors
import com.vknxworks.linkctrl.ui.theme.CtrlHeroRing
import com.vknxworks.linkctrl.ui.theme.CtrlType
import com.vknxworks.linkctrl.ui.theme.Gutter

fun kindIcon(kind: String): ImageVector = when (kind) {
    "phone", "smartphone" -> Icons.Outlined.PhoneAndroid
    "tablet" -> Icons.Outlined.TabletAndroid
    "laptop" -> Icons.Outlined.Laptop
    "tv" -> Icons.Outlined.Tv
    else -> Icons.Outlined.Computer
}

@Composable
fun kindName(kind: String): String = stringResource(
    when (kind) {
        "phone", "smartphone" -> R.string.kind_phone
        "tablet" -> R.string.kind_tablet
        "laptop" -> R.string.kind_laptop
        "tv" -> R.string.kind_tv
        else -> R.string.kind_desktop
    },
)

/** "Connected · 80 % · charging", "Wants to pair", … */
@Composable
fun devSubtitle(d: Dev): String {
    val parts = mutableListOf<String>()
    parts += if (d.paired) {
        stringResource(if (d.connected) R.string.connected else R.string.not_connected)
    } else {
        stringResource(
            when (d.pair) {
                PairState.REQUESTED_BY_PEER -> R.string.wants_to_pair
                PairState.REQUESTED -> R.string.waiting_for_answer
                else -> R.string.tap_to_pair
            },
        )
    }
    val b = d.battery
    if (b != null && d.connected) parts += if (b.second) stringResource(R.string.battery_charging, b.first) else stringResource(R.string.battery_pct, b.first)
    return parts.joinToString(" · ")
}

/** Devices: this phone as others see it, the paired devices with their battery, and devices nearby to pair with. */
@Composable
fun DevicesScreen() {
    val context = LocalContext.current
    val hub = context.container.hub
    val nav = LocalNavigator.current
    val list by hub.list.collectAsStateWithLifecycle()
    val port by hub.listening.collectAsStateWithLifecycle()
    val settings by context.container.settings.settings.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    val tick by hub.networkTick.collectAsStateWithLifecycle()
    val ips = remember(port, list.size, tick) { hub.localAddresses() }
    var notifAllowed by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifAllowed = it }

    val unreadable by hub.unreadable.collectAsStateWithLifecycle()
    if (unreadable) {
        UnreadablePage(hub)
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberTabScrollState(DevicesRoute)).statusBarsPadding().bottomClearance()) {
        TabTitle(stringResource(R.string.tab_devices), trailing = {
            CtrlSquareButton(Icons.Outlined.Refresh, stringResource(R.string.look_for_devices), onClick = {
                hub.announce()
                hub.toast(context.getString(R.string.looking_for_devices))
            })
        })
        // The hero: this phone in a ring, its name, address and whether others can reach it.
        val reachable = list.count { it.paired && it.connected }
        val on = (port ?: -1) > 0 && ips.isNotEmpty()
        Column(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalAlignment = Alignment.CenterHorizontally) {
            CtrlHeroRing(if (on) 1f else 0f, size = 168.dp, stroke = 12.dp) {
                Icon(kindIcon(settings.deviceType), null, Modifier.size(52.dp), tint = CtrlColors.Text)
            }
            Spacer(Modifier.size(12.dp))
            Text(hub.deviceName(settings), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.size(4.dp))
            val addr = if (ips.isEmpty()) stringResource(R.string.no_network) else ips.joinToString(" · ")
            Text(if ((port ?: -1) > 0) "$addr · ${stringResource(R.string.port)} $port" else addr, style = CtrlType.Data, color = CtrlColors.Muted, textAlign = TextAlign.Center)
            Spacer(Modifier.size(10.dp))
            StatusTag(
                when {
                    !on -> stringResource(R.string.not_reachable)
                    reachable > 0 -> pluralStringResource(R.plurals.devices_connected, reachable, reachable)
                    else -> stringResource(R.string.visible_on_network)
                },
                active = on,
            )
            Spacer(Modifier.size(10.dp))
            Text(
                when {
                    port == -1 -> stringResource(R.string.cant_listen)
                    ips.isEmpty() -> stringResource(R.string.no_network_hint)
                    else -> stringResource(R.string.pair_hint)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = CtrlColors.Muted,
                textAlign = TextAlign.Center,
            )
        }
        if (!notifAllowed) {
            CtrlCard(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 10.dp)) {
                // Narrow or large text: the button goes under the message, so the message isn't squeezed to a word a line.
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.padding(horizontal = 16.dp)) {
                    val stacked = maxWidth / androidx.compose.ui.platform.LocalDensity.current.fontScale < 300.dp
                    val message = @Composable { m: Modifier ->
                        Row(m, verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.NotificationsOff, null, Modifier.size(22.dp), tint = CtrlColors.Warning)
                            Spacer(Modifier.width(14.dp))
                            Text(stringResource(R.string.notif_permission_needed), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    val button = @Composable { m: Modifier ->
                        TextButton(onClick = { askNotif.launch(Manifest.permission.POST_NOTIFICATIONS) }, modifier = m) { Text(stringResource(R.string.allow), color = CtrlColors.AccentText) }
                    }
                    if (stacked) {
                        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth()) {
                            message(Modifier.padding(top = 8.dp))
                            button(Modifier.align(Alignment.End))
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            message(Modifier.weight(1f))
                            button(Modifier)
                        }
                    }
                }
            }
        }
        val (paired, near) = list.partition { it.paired }
        if (paired.isNotEmpty()) {
            Group(stringResource(R.string.paired_devices)) {
                paired.forEach { d -> DeviceRow(d) { nav.navigate(DeviceRoute(d.id)) } }
            }
        }
        Group(stringResource(R.string.available_devices)) {
            if (near.isEmpty()) GroupRow(stringResource(R.string.no_devices_yet), stringResource(R.string.no_devices_yet_sub), icon = Icons.Outlined.Search)
            near.forEach { d -> DeviceRow(d) { nav.navigate(DeviceRoute(d.id)) } }
            GroupRow(stringResource(R.string.add_by_address), icon = Icons.Outlined.Add, onClick = { adding = true })
        }
    }
    if (adding) AddAddressDialog { adding = false }
}

@Composable
private fun DeviceRow(d: Dev, onClick: () -> Unit) {
    GroupRow(d.name, devSubtitle(d), icon = kindIcon(d.kind), showChevron = true, onClick = onClick, trailing = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!d.paired && d.pair == PairState.REQUESTED_BY_PEER) Text(stringResource(R.string.pair_question), style = CtrlType.Status, color = CtrlColors.AccentText)
            if (d.paired) StatusDot(d.connected)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = CtrlColors.Muted)
        }
    })
}

/** "Add a device by address": for networks that don't pass broadcasts. */
@Composable
fun AddAddressDialog(onDone: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    CtrlAlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.add_by_address), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.add_by_address_body), style = MaterialTheme.typography.bodyMedium)
                CtrlTextField(
                    value = text,
                    onValueChange = { text = it.take(15) },
                    singleLine = true,
                    placeholder = { Text("192.0.2.20") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val ip = text.trim()
                if (SettingsBackups.isIpv4(ip)) {
                    context.container.hub.addAddress(ip)
                    onDone()
                } else {
                    android.widget.Toast.makeText(context, R.string.not_an_ipv4, android.widget.Toast.LENGTH_SHORT).show()
                }
            }) { Text(stringResource(R.string.add)) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel), color = CtrlColors.Text) } },
    )
}

/** The paired devices and this phone's identity can't be opened: why, what to try, and starting again as your own choice. */
@Composable
private fun UnreadablePage(hub: com.vknxworks.linkctrl.link.LinkHub) {
    val mayStart by hub.mayStartAgain.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberTabScrollState(DevicesRoute)).statusBarsPadding().bottomClearance()) {
        TabTitle(stringResource(R.string.tab_devices))
        com.vknxworks.linkctrl.ui.components.MessageView(
            Icons.Outlined.Lock, stringResource(R.string.unreadable_title), stringResource(R.string.unreadable_body),
            actionLabel = stringResource(R.string.unreadable_try), onAction = { hub.tryAgain() },
        )
        if (mayStart) com.vknxworks.linkctrl.ui.components.CtrlSecondaryButton(onClick = { asking = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = Gutter)) { Text(stringResource(R.string.unreadable_start)) }
    }
    if (asking) {
        com.vknxworks.linkctrl.ui.components.ConfirmDialog(
            stringResource(R.string.unreadable_start_title), stringResource(R.string.unreadable_start_body), stringResource(R.string.unreadable_start),
            onDismiss = { asking = false }, onConfirm = { asking = false; hub.startAgain() },
        )
    }
}
