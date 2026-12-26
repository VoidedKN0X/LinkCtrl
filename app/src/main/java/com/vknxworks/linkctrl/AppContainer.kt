package com.vknxworks.linkctrl

import android.content.Context
import com.vknxworks.linkctrl.data.LinkData
import com.vknxworks.linkctrl.data.crypto.DataKeyStore
import com.vknxworks.linkctrl.data.crypto.KeystoreWrapper
import com.vknxworks.linkctrl.data.lock.LockVault
import com.vknxworks.linkctrl.data.settings.AppSettings
import com.vknxworks.linkctrl.data.settings.SettingsRepository
import com.vknxworks.linkctrl.link.LinkHub
import com.vknxworks.linkctrl.ui.lock.AppLock
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Manual dependency container; one per process. */
class AppContainer(val context: Context) {
    /**
     * Background work that outlives a screen (saving settings). A failure there (for example a full disk) must
     * never close the app, so it's dropped here instead of crashing.
     */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })

    val settings = SettingsRepository(context, appScope)

    /**
     * The key this phone's KDE Connect identity (its private key) and the paired devices are sealed with at
     * rest. Nothing is asked of the phone's secure hardware here: that happens on a background thread, the
     * first time they're read.
     */
    private val dataKeys = DataKeyStore(context.filesDir, KeystoreWrapper("linkctrl_data_at_rest"))

    private val data = LinkData(context.filesDir, dataKeys)
    val devices = data.devices

    /** The KDE Connect engine, the plugins and what the screens show. */
    val hub = LinkHub(context, settings, data, appScope)

    /** The app lock's PIN and fingerprint key (the shared Ctrl series lock). */
    val vault = LockVault(context, "linkctrl")

    /** Turns the app lock on with [pin]. */
    suspend fun enableLock(pin: String) {
        // Unlocked first, so the lock screen doesn't flash up while the PIN is being saved.
        AppLock.markUnlocked()
        withContext(Dispatchers.Default) { vault.setUp(pin) }
    }

    /** After the PIN was confirmed. Nothing is sealed with the lock here. Throws, still on, when it can't or the app locked. */
    fun disableLock() = vault.turnOff()

    /**
     * The key behind the PIN can't be used any more and the fingerprint doesn't open the lock either. Unlike "Forgot
     * PIN?" everything stays: nothing is encrypted with that key. The old lock stays until [pin] is saved, so cut off
     * before that, this can be done again.
     */
    suspend fun replaceLostLock(pin: String): Unit = withContext(Dispatchers.Default) { vault.setUp(pin) }

    /**
     * "Forgot PIN?": the PIN can't be recovered, and skipping it would make the lock pointless, so what the lock
     * protects (the paired devices: they're unpaired and have to pair again) is forgotten and the lock turned
     * off, as in LinkCtrl for Linux. Received files stay where they are.
     */
    suspend fun forgetEverything(): Boolean {
        // Still on the phone: the lock stays on.
        if (!withContext(Dispatchers.Main) { hub.forgetDevices() }) return false
        // The lock last; when that can't be saved it stays on.
        try {
            vault.disable()
        } catch (_: java.io.IOException) {
            return false
        }
        AppLock.markUnlocked()
        return true
    }

    fun onLocked() {
        vault.close()
    }

    fun onUnlocked() {
        AppLock.markUnlocked()
    }

    init {
        AppLock.onLocked = { onLocked() }
        // The engine and the plugins follow the settings (name, capabilities, background, share menu).
        appScope.launch {
            settings.loaded.first { it }
            // Your own settings, as the hub last got them. While they can't be read, it stays as it is.
            var known: com.vknxworks.linkctrl.data.settings.AppSettings? = null
            settings.settings.filter { it.own }.collect { s ->
                val prev = known
                known = s
                withContext(Dispatchers.Main) { if (prev == null) hub.settingsKnown(s) else if (prev != s) hub.settingsChanged(prev, s) }
            }
        }
    }
}

val Context.container: AppContainer
    get() = (applicationContext as LinkCtrlApp).container
