package com.vknxworks.linkctrl

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.linkctrl.ui.lock.AppLockGate
import com.vknxworks.linkctrl.ui.lock.GuardWindow
import com.vknxworks.linkctrl.ui.lock.AppLock
import com.vknxworks.linkctrl.ui.lock.lockCovering
import com.vknxworks.linkctrl.ui.nav.AppRoot
import com.vknxworks.linkctrl.ui.nav.OpenRequests
import com.vknxworks.linkctrl.ui.nav.DeviceRoute
import com.vknxworks.linkctrl.ui.theme.LinkCtrlTheme

private const val KEY_HANDLED_INTENTS = "handled_intents"

class MainActivity : ComponentActivity() {

    override fun onResume() {
        super.onResume()
        // The lock's time-away check (side trips such as a file picker end here).
        val c = container
        AppLock.onMainScreenShown(c.vault.enabled, c.settings.settings.value.lockTimeout.millis)
    }

    // Intents already taken, kept across process death: a task whose process Android ended in the background comes
    // back with the intent that reopened it (a notification, a shortcut, a shared or opened file) as its own, and
    // that one must be taken; one taken before the process ended must not be taken twice.
    private var handledIntents: List<String> = emptyList()

    private fun intentKey(i: Intent): String =
        listOf(i.action, i.dataString, i.type, i.extras?.keySet()?.sorted()?.joinToString(",") { k -> "$k=${i.extras?.get(k)}" })
            .joinToString("|")

    private fun isNewIntent(i: Intent?): Boolean = i?.action != null && i.action != Intent.ACTION_MAIN && intentKey(i) !in handledIntents

    private fun markHandled(i: Intent?) {
        if (i != null) handledIntents = (handledIntents - intentKey(i) + intentKey(i)).takeLast(10)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_HANDLED_INTENTS, ArrayList(handledIntents))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        markHandled(intent)
        takeDevice(intent)
    }

    /** A notification asked for a device's screen. */
    private fun takeDevice(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_DEVICE) ?: return
        // Once only, also after the activity is recreated.
        intent.removeExtra(EXTRA_DEVICE)
        OpenRequests.pending.value = DeviceRoute(id)
    }

    companion object {
        const val EXTRA_DEVICE = "com.vknxworks.linkctrl.DEVICE"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handledIntents = savedInstanceState?.getStringArrayList(KEY_HANDLED_INTENTS).orEmpty()
        if (savedInstanceState == null || isNewIntent(intent)) {
            markHandled(intent)
            takeDevice(intent)
        }
        enableEdgeToEdge()
        val c = container
        // Hidden from screenshots until the saved settings say otherwise, and no frame drawn before they're in.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val firstFrame = FirstFrameGate(this)
        setContent {
            // Follows the phone's dark theme setting. Status and navigation bars take the background colour,
            // with light icons in dark and dark icons in light.
            val dark = isSystemInDarkTheme()
            DisposableEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                onDispose { }
            }
            // Read before the settings: once this is true, the settings read below are the saved ones.
            val loaded by c.settings.loaded.collectAsStateWithLifecycle()
            val settings by c.settings.settings.collectAsStateWithLifecycle()
            SideEffect { if (loaded) firstFrame.ready = true }
            // "Hide in screenshots": FLAG_SECURE (also blanks the Recents preview). Always on, whatever the
            // switch says, while the lock screen or a PIN screen shows.
            val secure = !loaded || settings.hideScreenshots || lockCovering(c.vault)
            // "Hide in recent apps": a blank Recents card; screenshots still work. Always with the app lock on,
            // so Recents never shows what's behind the lock.
            val blankRecents = settings.hideRecents || c.vault.enabled
            // No overlays over the lock and PIN screens, and their content hidden from accessibility misuse.
            GuardWindow(lockCovering(c.vault), sensitive = true)
            LaunchedEffect(secure, blankRecents) {
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                setRecentsScreenshotEnabled(!blankRecents)
            }
            LinkCtrlTheme(dark) {
                // Nothing of the app is shown while the app lock is locked.
                AppLockGate { AppRoot() }
            }
        }
    }
}

/** The Ctrl / Signal backgrounds behind the status and navigation bars: dark #08080A, light #F5F5F1. */
private val DARK_BAR = android.graphics.Color.rgb(8, 8, 10)
private val LIGHT_BAR = android.graphics.Color.rgb(245, 245, 241)

/**
 * Holds back the window's first frame until the saved settings have been applied to what is drawn, so the
 * app doesn't flash its default settings first. The system's start screen stays up for those few
 * milliseconds; after [MAX_WAIT_MS] the frame is drawn regardless.
 */
internal class FirstFrameGate(activity: ComponentActivity) {
    /** Set once a composition has run with the saved settings. */
    @Volatile
    var ready = false

    init {
        val content: View = activity.findViewById(android.R.id.content)
        val started = SystemClock.uptimeMillis()
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!ready && SystemClock.uptimeMillis() - started < MAX_WAIT_MS) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
    }

    private companion object {
        const val MAX_WAIT_MS = 500L
    }
}
