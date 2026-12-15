package com.vknxworks.linkctrl.link

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import com.vknxworks.linkctrl.ui.theme.Gutter
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container
import com.vknxworks.linkctrl.ui.components.Group
import com.vknxworks.linkctrl.ui.components.GroupRow
import com.vknxworks.linkctrl.ui.components.MessageView
import com.vknxworks.linkctrl.ui.devices.kindIcon
import com.vknxworks.linkctrl.ui.lock.AppLockGate
import com.vknxworks.linkctrl.ui.theme.LinkCtrlTheme
import com.vknxworks.linkctrl.ui.theme.pulseBackground

/**
 * "Share to LinkCtrl" in other apps' share menus (once you turn it on in Settings): pick a connected paired
 * device and the files, text or link go there.
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val c = container
        if (c.settings.settings.value.hideScreenshots || c.vault.enabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val files = uris(intent)
        val text = if (files.isEmpty()) intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() else null
        setContent {
            LinkCtrlTheme(isSystemInDarkTheme()) {
                AppLockGate {
                    Surface(Modifier.fillMaxSize().pulseBackground(), color = androidx.compose.ui.graphics.Color.Transparent, contentColor = com.vknxworks.linkctrl.ui.theme.CtrlColors.Text) {
                        Picker(files, text) { finish() }
                    }
                }
            }
        }
    }

    private fun uris(i: Intent): List<Uri> = when (i.action) {
        Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }

    @Composable
    private fun Picker(files: List<Uri>, text: String?, done: () -> Unit) {
        val hub = container.hub
        val list by hub.list.collectAsStateWithLifecycle()
        val targets = list.filter { it.paired && it.connected && it.can("kdeconnect.share.request") }
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            // Its own top bar: the shared ScreenTopBar needs the app's navigator, which this screen doesn't have.
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Gutter, vertical = 12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                com.vknxworks.linkctrl.ui.components.CtrlSquareButton(Icons.Outlined.Close, stringResource(R.string.cancel), onClick = done)
                androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 14.dp))
                androidx.compose.material3.Text(stringResource(R.string.share_to), style = androidx.compose.material3.MaterialTheme.typography.titleLarge, color = com.vknxworks.linkctrl.ui.theme.CtrlColors.Text)
            }
            if (targets.isEmpty()) {
                MessageView(Icons.Outlined.Devices, stringResource(R.string.share_no_devices), stringResource(R.string.share_no_devices_body))
                return@Column
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                val what = if (files.isNotEmpty()) pluralStringResource(R.plurals.n_files, files.size, files.size) else stringResource(R.string.share_text_or_link)
                Group(what) {
                    targets.forEach { d ->
                        GroupRow(d.name, d.address, icon = kindIcon(d.kind), showChevron = true, onClick = {
                            if (files.isNotEmpty()) hub.sendFiles(d.id, files) else if (text != null) hub.sendText(d.id, text)
                            done()
                        })
                    }
                }
            }
        }
    }

    companion object {
        /** Lists LinkCtrl in other apps' share menus, or takes it out. */
        fun setEnabled(context: Context, on: Boolean) {
            val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            runCatching {
                context.packageManager.setComponentEnabledSetting(ComponentName(context, ShareActivity::class.java), state, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
