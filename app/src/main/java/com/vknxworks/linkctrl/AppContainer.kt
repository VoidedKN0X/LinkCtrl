package com.vknxworks.linkctrl

import android.content.Context
import com.vknxworks.linkctrl.data.DeviceStore
import com.vknxworks.linkctrl.data.IdentityStore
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

    val devices = DeviceStore(context.filesDir, dataKeys)

    /** The KDE Connect engine, the plugins and what the screens show. */
    val hub = LinkHub(context, settings, devices, IdentityStore(context.filesDir, dataKeys), appScope)

    /** The app lock's PIN and fingerprint key (the shared Ctrl series lock). */
    val vault = LockVault(context, "linkctrl")

    /** Turns the app lock on with [pin]. */
    suspend fun enableLock(pin: String) {
        // Unlocked first, so the lock screen doesn't flash up while the PIN is being saved.
        AppLock.markUnlocked()
        withContext(Dispatchers.Default) { vault.setUp(pin) }
    }

    /** Turns the app lock off (after the PIN was confirmed). */
    fun disableLock() {
        vault.disable()
    }

    /**
     * "Forgot PIN?": the PIN can't be recovered, and skipping it would make the lock pointless, so what the lock
     * protects (the paired devices: they're unpaired and have to pair again) is forgotten and the lock turned
     * off, as in LinkCtrl for Linux. Received files stay where they are.
     */
    suspend fun forgetEverything() {
        withContext(Dispatchers.Main) { hub.forgetDevices() }
        vault.disable()
        AppLock.markUnlocked()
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
            var old = settings.settings.value
            settings.settings.collect { s ->
                val prev = old
                old = s
                if (prev != s) withContext(Dispatchers.Main) { hub.settingsChanged(prev, s) }
            }
        }
    }
}

val Context.container: AppContainer
    get() = (applicationContext as LinkCtrlApp).container
