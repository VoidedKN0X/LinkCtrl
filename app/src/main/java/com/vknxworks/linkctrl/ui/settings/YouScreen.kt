package com.vknxworks.linkctrl.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Warning
import com.vknxworks.linkctrl.container
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.linkctrl.BuildConfig
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.ui.components.ConfirmDialog
import com.vknxworks.linkctrl.ui.components.Group
import com.vknxworks.linkctrl.ui.components.GroupRow
import com.vknxworks.linkctrl.ui.components.CtrlAlertDialog
import com.vknxworks.linkctrl.ui.components.CtrlButton
import com.vknxworks.linkctrl.ui.components.CtrlSquareButton
import com.vknxworks.linkctrl.ui.components.SectionLabel
import com.vknxworks.linkctrl.ui.theme.CtrlColors
import com.vknxworks.linkctrl.ui.theme.CtrlType
import com.vknxworks.linkctrl.ui.lock.AppLock
import com.vknxworks.linkctrl.ui.nav.LocalNavigator
import com.vknxworks.linkctrl.ui.nav.SettingsRoute
import com.vknxworks.linkctrl.ui.theme.Gutter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

private const val SPONSOR_URL = "https://github.com/sponsors/VoidedKN0X"
private const val REPO_URL = "https://github.com/VoidedKN0X/LinkCtrl"
private const val ISSUES_URL = "https://github.com/VoidedKN0X/LinkCtrl/issues"
private const val LICENCE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

/**
 * The You page, opened from the profile picture on every tab. LinkCtrl has no accounts, so
 * the card at the top is this phone. Then the way into Settings, and the About section every Ctrl app ends with.
 */
@Composable
fun YouScreen() {
    val context = LocalContext.current
    val nav = LocalNavigator.current
    val c = context.container
    val hub = c.hub
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val deviceName = hub.deviceName(settings)
    val known by c.devices.list.collectAsStateWithLifecycle()
    val list by hub.list.collectAsStateWithLifecycle()
    val received by hub.received.collectAsStateWithLifecycle()
    val fingerprint = hub.identity?.certDer?.let { com.vknxworks.linkctrl.net.Tls.fingerprint(it) } ?: ""

    fun open(url: String) {
        try {
            // Opening the browser from here doesn't count as leaving LinkCtrl for the app lock.
            AppLock.expectReturn()
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Close button and a mono PROFILE label, like every Ctrl app's profile page.
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Gutter, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CtrlSquareButton(Icons.Outlined.Close, stringResource(R.string.back), onClick = nav::back)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { SectionLabel(stringResource(R.string.label_profile)) }
            Spacer(Modifier.size(44.dp))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 10.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(68.dp).clip(RoundedCornerShape(22.dp)).background(CtrlColors.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.PhoneAndroid, null, Modifier.size(30.dp), tint = CtrlColors.OnAccent)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        deviceName.ifBlank { stringResource(R.string.you_this_phone) },
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = com.vknxworks.linkctrl.ui.components.textLines(2),
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.device_id, hub.identity?.deviceId ?: "…"),
                        style = CtrlType.Data,
                        color = CtrlColors.Muted,
                    )
                }
            }

            com.vknxworks.linkctrl.ui.components.StatRow(
                { m -> com.vknxworks.linkctrl.ui.components.StatTile(pluralStringResource(R.plurals.paired_devices_n, known.size), known.size.toString(), m) },
                { m -> com.vknxworks.linkctrl.ui.components.StatTile(stringResource(R.string.connected_now), list.count { it.paired && it.connected }.toString(), m, sub = stringResource(R.string.files_received_n, received)) },
            )

            Group(stringResource(R.string.your_phone), footer = stringResource(R.string.your_phone_footer)) {
                GroupRow(
                    stringResource(R.string.received_files),
                    if (settings.downloadTree.isEmpty()) "Download/LinkCtrl" else stringResource(R.string.chosen_folder),
                    icon = Icons.Outlined.FolderOpen,
                    showChevron = true,
                    onClick = {
                        AppLock.expectReturn()
                        val i = if (settings.downloadTree.isEmpty()) Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
                        else Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(settings.downloadTree), android.provider.DocumentsContract.Document.MIME_TYPE_DIR).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        try {
                            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, R.string.no_app_opens, Toast.LENGTH_SHORT).show()
                        }
                    },
                )
                GroupRow(stringResource(R.string.cert_fingerprint), fingerprint, icon = Icons.Outlined.Lock)
                if (!hub.identitySaved) GroupRow(stringResource(R.string.keystore_missing), stringResource(R.string.keystore_missing_sub), icon = Icons.Outlined.Warning, iconTint = CtrlColors.Warning)
            }

            Group(stringResource(R.string.label_app)) {
                GroupRow(
                    stringResource(R.string.settings),
                    stringResource(R.string.settings_subtitle),
                    icon = Icons.Outlined.Tune,
                    showChevron = true,
                    onClick = { nav.navigate(SettingsRoute) },
                )
            }

            Group(stringResource(R.string.group_about)) {
                GroupRow(
                    stringResource(R.string.bugs_title),
                    stringResource(R.string.bugs_subtitle),
                    icon = Icons.Outlined.BugReport,
                    showChevron = true,
                    onClick = { open(ISSUES_URL) },
                )
                GroupRow(
                    stringResource(R.string.source_title),
                    stringResource(R.string.source_subtitle),
                    icon = Icons.Outlined.Code,
                    showChevron = true,
                    onClick = { open(REPO_URL) },
                )
                GroupRow(
                    stringResource(R.string.licence_title),
                    stringResource(R.string.licence_subtitle),
                    icon = Icons.Outlined.Gavel,
                    value = "GPL-3.0",
                    onClick = { open(LICENCE_URL) },
                )
                GroupRow(stringResource(R.string.not_kde), stringResource(R.string.not_kde_sub), icon = Icons.Outlined.Info)
            }

            Column(
                Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CtrlButton(
                    stringResource(R.string.support_title),
                    onClick = { open(SPONSOR_URL) },
                    icon = Icons.Outlined.FavoriteBorder,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.label_footer_badges).uppercase(),
                    style = CtrlType.Label.copy(letterSpacing = 0.12.em),
                    color = CtrlColors.Muted,
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(R.string.about_footer, BuildConfig.VERSION_NAME),
                    style = CtrlType.Data,
                    color = CtrlColors.Muted,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
