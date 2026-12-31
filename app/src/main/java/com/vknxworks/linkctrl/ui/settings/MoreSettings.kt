package com.vknxworks.linkctrl.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container
import com.vknxworks.linkctrl.ui.components.Group
import com.vknxworks.linkctrl.ui.components.GroupChoice
import com.vknxworks.linkctrl.ui.components.GroupRow
import com.vknxworks.linkctrl.ui.components.GroupSwitch
import com.vknxworks.linkctrl.ui.components.ScreenTopBar
import com.vknxworks.linkctrl.ui.devices.AddAddressDialog
import com.vknxworks.linkctrl.ui.theme.CtrlColors
import kotlinx.coroutines.launch

/** The allow-list: every app seen posting a notification, each on or off. */
@Composable
fun NotificationAppsScreen() {
    val c = LocalContext.current.container
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val apps = s.notifApps.entries.map { (pkg, on) -> Triple(pkg, c.hub.notifications.label(pkg), on) }.sortedBy { it.second.lowercase() }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.notif_apps))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Group(footer = stringResource(R.string.notif_apps_footer)) {
                if (apps.isEmpty()) GroupRow(stringResource(R.string.no_apps_yet), stringResource(R.string.no_apps_yet_sub), icon = Icons.Outlined.Apps)
                apps.forEach { (pkg, label, on) ->
                    GroupSwitch(label, pkg.takeIf { it != label }, checked = on) { v -> c.appScope.launch { c.settings.update { it.copy(notifApps = it.notifApps + (pkg to v)) } } }
                }
            }
        }
    }
}

/** The addresses LinkCtrl announces itself to besides broadcasting. */
@Composable
fun AddressesScreen() {
    val c = LocalContext.current.container
    val s by c.settings.settings.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.addresses))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Group(footer = stringResource(R.string.addresses_footer)) {
                if (s.customDevices.isEmpty()) GroupRow(stringResource(R.string.no_addresses), icon = Icons.Outlined.Dns)
                s.customDevices.forEach { a ->
                    GroupRow(a, icon = Icons.Outlined.Dns, wordButton = true, trailing = {
                        TextButton(onClick = { c.appScope.launch { c.settings.update { it.copy(customDevices = it.customDevices - a) } } }) { Text(stringResource(R.string.remove), color = CtrlColors.Error) }
                    })
                }
                GroupRow(stringResource(R.string.add_by_address), icon = Icons.Outlined.Add, onClick = { adding = true })
            }
        }
    }
    if (adding) AddAddressDialog { adding = false }
}

/** Touchpad: pointer speed and scrolling direction. */
@Composable
fun TouchpadSettingsScreen() {
    val c = LocalContext.current.container
    val s by c.settings.settings.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.touchpad))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Group {
                val speeds = (1..16).map { it * 0.25 }
                GroupChoice(stringResource(R.string.pointer_speed), speeds.map { it to "%.2f×".format(it) }, s.touchpadSpeed, icon = Icons.Outlined.Speed) { v ->
                    c.appScope.launch { c.settings.update { it.copy(touchpadSpeed = v) } }
                }
                GroupSwitch(stringResource(R.string.reverse_scrolling), stringResource(R.string.reverse_scrolling_sub), checked = s.touchpadScrollReverse, icon = Icons.Outlined.SwapVert) { on ->
                    c.appScope.launch { c.settings.update { it.copy(touchpadScrollReverse = on) } }
                }
            }
        }
    }
}
