package com.vknxworks.linkctrl.ui.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AppRegistration
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material.icons.outlined.ShortText
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container
import com.vknxworks.linkctrl.data.lock.LockVault
import com.vknxworks.linkctrl.data.settings.AppSettings
import com.vknxworks.linkctrl.data.settings.LockTimeout
import com.vknxworks.linkctrl.link.LinkService
import com.vknxworks.linkctrl.net.Packet
import com.vknxworks.linkctrl.ui.components.ChoiceSheet
import com.vknxworks.linkctrl.ui.components.Group
import com.vknxworks.linkctrl.ui.components.GroupChoice
import com.vknxworks.linkctrl.ui.components.GroupRow
import com.vknxworks.linkctrl.ui.components.GroupSwitch
import com.vknxworks.linkctrl.ui.components.NameDialog
import com.vknxworks.linkctrl.ui.components.ScreenTopBar
import com.vknxworks.linkctrl.ui.lock.AppLock
import com.vknxworks.linkctrl.ui.lock.PinRequest
import com.vknxworks.linkctrl.ui.lock.findActivity
import com.vknxworks.linkctrl.ui.nav.AddressesRoute
import com.vknxworks.linkctrl.ui.nav.LocalNavigator
import com.vknxworks.linkctrl.ui.nav.NotificationAppsRoute
import com.vknxworks.linkctrl.ui.nav.TouchpadSettingsRoute
import com.vknxworks.linkctrl.ui.theme.PulseAccent
import kotlinx.coroutines.launch

private typealias Setter = ((AppSettings) -> AppSettings) -> Unit

/**
 * Settings, opened from the You page (tap the profile picture): this phone as others see it, the plugins (for
 * every device; each device's screen turns them off one by one), background, look, privacy, backups. LinkCtrl
 * follows the phone's dark theme setting.
 */
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val c = context.container
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val set: Setter = { transform -> c.appScope.launch { c.settings.update(transform) } }
    // Permissions and notification access can change in the system's settings: look again on return.
    var tick by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { tick++ } }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.settings))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(top = 4.dp, bottom = 24.dp)) {
            ThisPhoneGroup(settings, set)
            SharingGroup(settings, set)
            ClipboardGroup(settings, set)
            NotificationsGroup(settings, tick, set)
            MediaGroup(settings, set)
            PhoneGroup(settings, tick, set)
            BackgroundGroup(settings, set)
            AppearanceGroup(settings)
            PrivacyAndSecurityGroup(settings)
            BackupGroup()
        }
    }
}

@Composable
private fun ThisPhoneGroup(s: AppSettings, set: Setter) {
    val context = LocalContext.current
    val hub = context.container.hub
    val nav = LocalNavigator.current
    var rename by remember { mutableStateOf(false) }
    Group(stringResource(R.string.this_phone), footer = stringResource(R.string.this_phone_footer)) {
        GroupRow(stringResource(R.string.device_name), hub.deviceName(s), icon = Icons.Outlined.Badge, showChevron = true, onClick = { rename = true })
        GroupChoice(
            stringResource(R.string.device_type),
            listOf("phone" to stringResource(R.string.kind_phone), "tablet" to stringResource(R.string.kind_tablet)),
            s.deviceType,
            icon = Icons.Outlined.PhoneAndroid,
        ) { v -> set { it.copy(deviceType = v) } }
        GroupSwitch(stringResource(R.string.mdns), stringResource(R.string.mdns_sub), checked = s.mdns, icon = Icons.Outlined.TravelExplore) { on -> set { it.copy(mdns = on) } }
        GroupRow(
            stringResource(R.string.addresses),
            if (s.customDevices.isEmpty()) stringResource(R.string.none) else s.customDevices.joinToString(", "),
            icon = Icons.Outlined.Dns,
            showChevron = true,
            onClick = { nav.navigate(AddressesRoute) },
        )
    }
    if (rename) {
        NameDialog(stringResource(R.string.device_name), hub.deviceName(s), onDismiss = { rename = false }) { v ->
            val name = Packet.filterName(v)
            if (name.isEmpty()) {
                Toast.makeText(context, R.string.name_letters, Toast.LENGTH_SHORT).show()
            } else {
                set { it.copy(name = name) }
                rename = false
            }
        }
    }
}

@Composable
private fun SharingGroup(s: AppSettings, set: Setter) {
    val context = LocalContext.current
    val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.takePersistableUriPermission(uri, rw) }
        val old = s.downloadTree
        if (old.isNotEmpty() && old != uri.toString()) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), rw) }
        set { it.copy(downloadTree = uri.toString()) }
    }
    var chooseDest by remember { mutableStateOf(false) }
    val treeName = remember(s.downloadTree) {
        if (s.downloadTree.isEmpty()) null else runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(s.downloadTree)).substringAfter(':').ifEmpty { "/" } }.getOrNull()
    }
    Group(stringResource(R.string.group_sharing)) {
        GroupSwitch(stringResource(R.string.receive_files), stringResource(R.string.receive_files_sub), checked = s.shareReceive, icon = Icons.Outlined.Download) { on -> set { it.copy(shareReceive = on) } }
        GroupRow(stringResource(R.string.save_files_to), treeName ?: "Download/LinkCtrl", icon = Icons.Outlined.Folder, showChevron = true, onClick = { chooseDest = true })
        GroupSwitch(stringResource(R.string.open_links), stringResource(R.string.open_links_sub), checked = s.openUrls, icon = Icons.Outlined.Public) { on -> set { it.copy(openUrls = on) } }
        GroupSwitch(stringResource(R.string.share_to_linkctrl), stringResource(R.string.share_to_linkctrl_sub), checked = s.openWith, icon = Icons.Outlined.Send) { on -> set { it.copy(openWith = on) } }
    }
    if (chooseDest) {
        ChoiceSheet(
            stringResource(R.string.save_files_to),
            listOf(0 to "Download/LinkCtrl", 1 to stringResource(R.string.choose_folder)),
            if (s.downloadTree.isEmpty()) 0 else 1,
            onDismiss = { chooseDest = false },
        ) { v ->
            chooseDest = false
            if (v == 0) {
                if (s.downloadTree.isNotEmpty()) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(s.downloadTree), rw) }
                set { it.copy(downloadTree = "") }
            } else {
                AppLock.expectReturn()
                pickFolder.launch(null)
            }
        }
    }
}

@Composable
private fun ClipboardGroup(s: AppSettings, set: Setter) {
    Group(stringResource(R.string.p_clipboard), footer = stringResource(R.string.clipboard_footer)) {
        GroupSwitch(stringResource(R.string.clipboard_send), stringResource(R.string.clipboard_send_sub), checked = s.clipboardSend, icon = Icons.Outlined.ContentCopy) { on -> set { it.copy(clipboardSend = on) } }
        GroupSwitch(stringResource(R.string.clipboard_receive), stringResource(R.string.clipboard_receive_sub), checked = s.clipboardReceive, icon = Icons.Outlined.ContentPaste) { on -> set { it.copy(clipboardReceive = on) } }
    }
}

/** Opens one of the system's settings screens, counting as a side trip for the app lock. */
private fun openSystem(context: android.content.Context, action: String, data: Uri? = null) {
    try {
        AppLock.expectReturn()
        context.startActivity(Intent(action).apply { if (data != null) this.data = data }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
    }
}

@Composable
private fun NotificationsGroup(s: AppSettings, tick: Int, set: Setter) {
    val context = LocalContext.current
    val hub = context.container.hub
    val nav = LocalNavigator.current
    val access = remember(tick) { hub.notifications.accessGranted() }
    Group(stringResource(R.string.p_notifications), footer = stringResource(R.string.notif_footer)) {
        GroupSwitch(stringResource(R.string.notif_send), stringResource(R.string.notif_send_sub), checked = s.notifSend, icon = Icons.Outlined.Notifications) { on -> set { it.copy(notifSend = on) } }
        GroupRow(
            stringResource(R.string.notif_access),
            stringResource(if (access) R.string.notif_access_on else R.string.notif_access_off),
            icon = Icons.Outlined.NotificationsActive,
            showChevron = true,
            onClick = { openSystem(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
        )
        val allowed = s.notifApps.values.count { it }
        GroupRow(stringResource(R.string.notif_apps), pluralStringResource(R.plurals.n_apps, allowed, allowed), icon = Icons.Outlined.AppRegistration, showChevron = true, onClick = { nav.navigate(NotificationAppsRoute) })
        GroupSwitch(stringResource(R.string.notif_body), stringResource(R.string.notif_body_sub), checked = s.notifBody, icon = Icons.Outlined.ShortText) { on -> set { it.copy(notifBody = on) } }
        GroupSwitch(stringResource(R.string.notif_receive), stringResource(R.string.notif_receive_sub), checked = s.notifReceive, icon = Icons.Outlined.MarkChatUnread) { on -> set { it.copy(notifReceive = on) } }
    }
}

@Composable
private fun MediaGroup(s: AppSettings, set: Setter) {
    Group(stringResource(R.string.group_media)) {
        GroupSwitch(stringResource(R.string.mpris_control), stringResource(R.string.mpris_control_sub), checked = s.mprisControl, icon = Icons.Outlined.SettingsRemote) { on -> set { it.copy(mprisControl = on) } }
        GroupSwitch(stringResource(R.string.mpris_expose), stringResource(R.string.mpris_expose_sub), checked = s.mprisExpose, icon = Icons.Outlined.MusicNote) { on -> set { it.copy(mprisExpose = on) } }
        GroupSwitch(stringResource(R.string.volume_expose), stringResource(R.string.volume_expose_sub), checked = s.volumeExpose, icon = Icons.Outlined.VolumeUp) { on -> set { it.copy(volumeExpose = on) } }
        GroupSwitch(stringResource(R.string.p_input), stringResource(R.string.remote_input_sub), checked = s.remoteInput, icon = Icons.Outlined.TouchApp) { on -> set { it.copy(remoteInput = on) } }
        GroupSwitch(stringResource(R.string.p_runcommand), stringResource(R.string.run_commands_sub), checked = s.runCommands, icon = Icons.Outlined.Terminal) { on -> set { it.copy(runCommands = on) } }
    }
}

/** A plugin switch that asks for its Android permissions when turned on (and says when they're missing). */
@Composable
private fun PermissionSwitch(title: String, sub: String, on: Boolean, perms: Array<String>, tick: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    var granted by remember(tick) { mutableStateOf(perms.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        granted = perms.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        context.container.hub.phone.start()
    }
    GroupSwitch(title, if (on && !granted) stringResource(R.string.needs_permission) else sub, checked = on, icon = icon) { v ->
        onChange(v)
        if (v && !granted) {
            AppLock.expectReturn()
            ask.launch(perms)
        }
    }
    if (on && !granted) {
        GroupRow(stringResource(R.string.allow_permission), stringResource(R.string.allow_permission_sub), showChevron = true, onClick = {
            AppLock.expectReturn()
            ask.launch(perms)
        })
    }
}

@Composable
private fun PhoneGroup(s: AppSettings, tick: Int, set: Setter) {
    Group(stringResource(R.string.group_phone), footer = stringResource(R.string.phone_footer)) {
        GroupSwitch(stringResource(R.string.p_battery), stringResource(R.string.battery_sub), checked = s.battery, icon = Icons.Outlined.BatteryFull) { on -> set { it.copy(battery = on) } }
        GroupSwitch(stringResource(R.string.p_findmyphone), stringResource(R.string.findmyphone_sub), checked = s.findMyPhone, icon = Icons.Outlined.WifiTethering) { on -> set { it.copy(findMyPhone = on) } }
        PermissionSwitch(stringResource(R.string.p_sms), stringResource(R.string.sms_sub), s.sms, arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS), tick, Icons.Outlined.Sms) { on -> set { it.copy(sms = on) } }
        PermissionSwitch(stringResource(R.string.p_telephony), stringResource(R.string.telephony_sub), s.telephony, arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG), tick, Icons.Outlined.Call) { on -> set { it.copy(telephony = on) } }
        PermissionSwitch(stringResource(R.string.p_contacts), stringResource(R.string.contacts_sub), s.contacts, arrayOf(Manifest.permission.READ_CONTACTS), tick, Icons.Outlined.Contacts) { on -> set { it.copy(contacts = on) } }
        PermissionSwitch(stringResource(R.string.p_connectivity), stringResource(R.string.connectivity_sub), s.connectivity, arrayOf(Manifest.permission.READ_PHONE_STATE), tick, Icons.Outlined.SignalCellularAlt) { on -> set { it.copy(connectivity = on) } }
    }
}

@Composable
private fun BackgroundGroup(s: AppSettings, set: Setter) {
    val context = LocalContext.current
    Group(stringResource(R.string.group_background)) {
        GroupSwitch(stringResource(R.string.run_in_background), stringResource(R.string.run_in_background_sub), checked = s.background, icon = Icons.Outlined.SyncAlt) { on -> set { it.copy(background = on) } }
        if (s.background) {
            GroupRow(stringResource(R.string.stop_linkctrl), stringResource(R.string.stop_linkctrl_sub), icon = Icons.Outlined.PowerSettingsNew, onClick = {
                context.stopService(Intent(context, LinkService::class.java))
                Toast.makeText(context, R.string.stopped_until_open, Toast.LENGTH_SHORT).show()
            })
        }
    }
}

@Composable
private fun AppearanceGroup(s: AppSettings) {
    val nav = LocalNavigator.current
    Group(stringResource(R.string.pulse_appearance)) {
        GroupSwitch(stringResource(R.string.pulse_wallpaper), stringResource(R.string.pulse_wallpaper_subtitle), checked = PulseAccent.enabled, icon = Icons.Outlined.Wallpaper, onChange = { PulseAccent.set(it) })
        GroupSwitch(stringResource(R.string.island_reduce_transparency), stringResource(R.string.island_reduce_transparency_subtitle), checked = PulseAccent.reduceTransparency, icon = Icons.Outlined.Layers, onChange = { PulseAccent.changeReduceTransparency(it) })
        GroupRow(stringResource(R.string.touchpad_speed), "%.2f×".format(s.touchpadSpeed), icon = Icons.Outlined.TouchApp, showChevron = true, onClick = { nav.navigate(TouchpadSettingsRoute) })
    }
}

/** Privacy and security: the shared Ctrl series app lock, then hiding LinkCtrl in screenshots. */
@Composable
private fun PrivacyAndSecurityGroup(settings: AppSettings) {
    val context = LocalContext.current
    val c = context.container
    val bioAvailable = remember { AppLock.biometricAvailable(context) }
    val lockOn = c.vault.enabled
    Group(stringResource(R.string.group_privacy), footer = stringResource(R.string.privacy_footer)) {
        GroupRow(stringResource(R.string.network), stringResource(R.string.network_sub), icon = Icons.Outlined.Hub)
        GroupSwitch(
            stringResource(R.string.app_lock),
            stringResource(R.string.app_lock_subtitle),
            checked = lockOn,
            icon = Icons.Outlined.Lock,
        ) { on -> AppLock.request = if (on) PinRequest.ENABLE else PinRequest.DISABLE }
        if (lockOn) {
            GroupRow(
                stringResource(R.string.lock_change_pin),
                stringResource(R.string.lock_change_pin_subtitle, LockVault.PIN_MIN),
                icon = Icons.Outlined.Password,
                showChevron = true,
                onClick = { AppLock.request = PinRequest.CHANGE },
            )
            GroupSwitch(
                stringResource(R.string.lock_fingerprint),
                stringResource(if (bioAvailable || c.vault.biometricEnabled) R.string.lock_fingerprint_subtitle else R.string.lock_fingerprint_unavailable),
                checked = c.vault.biometricEnabled,
                icon = Icons.Outlined.Fingerprint,
            ) { on ->
                if (!on) {
                    c.vault.disableBiometric()
                } else if (bioAvailable) {
                    val activity = context.findActivity()
                    val cipher = c.vault.biometricEnrolCipher()
                    if (activity == null || cipher == null) {
                        Toast.makeText(context, context.getString(R.string.lock_fingerprint_setup_failed), Toast.LENGTH_SHORT).show()
                    } else {
                        AppLock.biometricPrompt(
                            activity,
                            context.getString(R.string.lock_fingerprint_enable_title),
                            context.getString(R.string.lock_fingerprint_enable_subtitle),
                            cipher,
                        ) { unlocked ->
                            if (!c.vault.finishBiometricEnrol(unlocked)) {
                                Toast.makeText(context, context.getString(R.string.lock_fingerprint_setup_failed), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            GroupChoice(
                stringResource(R.string.lock_again),
                LockTimeout.entries.map { it to stringResource(it.label) },
                settings.lockTimeout,
                icon = Icons.Outlined.Timer,
            ) { t -> c.appScope.launch { c.settings.update { it.copy(lockTimeout = t) } } }
        }
        GroupSwitch(
            stringResource(R.string.hide_screenshots),
            stringResource(R.string.hide_screenshots_subtitle),
            checked = settings.hideScreenshots,
            icon = Icons.Outlined.VisibilityOff,
        ) { on -> c.appScope.launch { c.settings.update { it.copy(hideScreenshots = on) } } }
        GroupSwitch(
            stringResource(R.string.hide_recents),
            stringResource(R.string.hide_recents_subtitle),
            checked = settings.hideRecents,
            icon = Icons.Outlined.Layers,
        ) { on -> c.appScope.launch { c.settings.update { it.copy(hideRecents = on) } } }
    }
}
