package com.vknxworks.linkctrl.data.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vknxworks.linkctrl.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(name = "linkctrl")

/** How long LinkCtrl can be in the background before the app lock asks again (-1: only after a restart). */
enum class LockTimeout(@StringRes val label: Int, val millis: Long) {
    IMMEDIATELY(R.string.lock_again_immediately, 0L),
    MINUTE_1(R.string.lock_again_1m, 60_000L),
    MINUTES_5(R.string.lock_again_5m, 5 * 60_000L),
    MINUTES_15(R.string.lock_again_15m, 15 * 60_000L),
    HOUR_1(R.string.lock_again_1h, 60 * 60_000L),
    RESTART(R.string.lock_again_restart, -1L),
}

/**
 * The settings, with the names LinkCtrl for Linux uses in its settings.json (so a settings file moves between
 * the two). Plugins start on, as in KDE Connect; the ones that need an Android permission only work once it's
 * granted.
 */
@Serializable
data class AppSettings(
    // This device
    val name: String = "",
    /** phone or tablet. */
    @SerialName("device_type") val deviceType: String = "phone",
    /** Other devices' addresses to announce to (for networks where broadcasts don't arrive). */
    @SerialName("custom_devices") val customDevices: List<String> = emptyList(),
    /** Publish and browse _kdeconnect._udp (mDNS, KDE Connect 24.08+). */
    val mdns: Boolean = true,
    // Plugins
    val battery: Boolean = true,
    @SerialName("clipboard_send") val clipboardSend: Boolean = true,
    @SerialName("clipboard_receive") val clipboardReceive: Boolean = true,
    /** This phone's notifications to paired devices. */
    @SerialName("notif_send") val notifSend: Boolean = true,
    /** Apps (package names) seen posting notifications, and whether theirs go out: an allow-list, new apps start off. */
    @SerialName("notif_apps") val notifApps: Map<String, Boolean> = emptyMap(),
    /** Send the notification's text too (not only the app and title). */
    @SerialName("notif_body") val notifBody: Boolean = true,
    /** Paired devices' notifications on the phone. */
    @SerialName("notif_receive") val notifReceive: Boolean = true,
    @SerialName("share_receive") val shareReceive: Boolean = true,
    /** A folder you picked (a document tree URI), or empty for Download/LinkCtrl. */
    @SerialName("download_tree") val downloadTree: String = "",
    /** Open links shared to the phone right away (while LinkCtrl is open). */
    @SerialName("open_urls") val openUrls: Boolean = false,
    @SerialName("find_my_phone") val findMyPhone: Boolean = true,
    @SerialName("mpris_control") val mprisControl: Boolean = true,
    @SerialName("mpris_expose") val mprisExpose: Boolean = true,
    @SerialName("run_commands") val runCommands: Boolean = true,
    val sms: Boolean = true,
    val telephony: Boolean = true,
    val contacts: Boolean = true,
    val connectivity: Boolean = true,
    @SerialName("volume_expose") val volumeExpose: Boolean = true,
    @SerialName("remote_input") val remoteInput: Boolean = true,
    // Background
    /** Keep connected with the app closed (a foreground service), and start with the phone. */
    val background: Boolean = false,
    /** List LinkCtrl in other apps' share menus. */
    @SerialName("open_with") val openWith: Boolean = false,
    // Remote input
    @SerialName("touchpad_speed") val touchpadSpeed: Double = 1.0,
    @SerialName("touchpad_scroll_reverse") val touchpadScrollReverse: Boolean = false,
    // Privacy
    @SerialName("lock_timeout") val lockTimeout: LockTimeout = LockTimeout.IMMEDIATELY,
    /** "Hide in screenshots": FLAG_SECURE on the app's windows (screenshots, recordings and the Recents preview). */
    @SerialName("hide_screenshots") val hideScreenshots: Boolean = false,
    /** "Hide in recent apps": the Recents view shows a blank card. Screenshots still work. */
    @SerialName("hide_recents") val hideRecents: Boolean = false,
    /** The user's own settings; false for the cautious ones that count while those can't be read. Never saved. */
    @Transient val own: Boolean = true,
) {
    companion object {
        val DEVICE_TYPES = listOf("phone", "tablet", "laptop", "desktop", "tv")
        const val SPEED_MIN = 0.25
        const val SPEED_MAX = 4.0
    }
}

class SettingsRepository(private val context: Context, scope: CoroutineScope) {
    private val key = stringPreferencesKey("settings")

    /**
     * The settings file. While it can't be read, LinkCtrl stays off the network ([AppSettings.own]): paired devices would see
     * another name, and get what you may have turned off.
     */
    val safe = SafePrefs(context.appDataStore, File(context.filesDir, "datastore/linkctrl.preferences_pb"), usable = { it[key].let { t -> t == null || read(t) != null } }) { it[key] = encode(CAUTIOUS) }

    private val prefs: Flow<Preferences> = safe.dataOrCautious

    private val current = MutableStateFlow(CAUTIOUS)
    private val read = MutableStateFlow(false)

    /** The settings; the cautious ones until the saved ones have been read (see [loaded]), or while they can't be. */
    val settings: StateFlow<AppSettings> = current

    /** True once the saved settings have been read (set after [settings] got them). */
    val loaded: StateFlow<Boolean> = read

    init {
        scope.launch {
            prefs.map { if (it === safe.cautious) CAUTIOUS else decode(it[key]) }.collect { s ->
                current.value = s
                read.value = true
            }
        }
    }

    /** Saves a change. False, with nothing changed, when that isn't possible (settings that can't be read, a full storage). */
    suspend fun update(transform: (AppSettings) -> AppSettings): Boolean {
        return try {
            safe.edit { p ->
                p[key] = encode(transform(decode(p[key])))
            }
            true
        } catch (e: IOException) {
            false
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        fun decode(text: String?): AppSettings = text?.let(::read) ?: AppSettings()
        /** Null when [text] isn't settings. */
        fun read(text: String): AppSettings? = runCatching { json.decodeFromString(AppSettings.serializer(), text) }.getOrNull()

        /** What counts while the settings can't be read: nothing goes out, comes in or is carried out, and everything is hidden. */
        val CAUTIOUS = AppSettings(
            mdns = false, battery = false, clipboardSend = false, clipboardReceive = false, notifSend = false, notifBody = false, notifReceive = false,
            shareReceive = false, findMyPhone = false, mprisControl = false, mprisExpose = false, runCommands = false, sms = false, telephony = false,
            contacts = false, connectivity = false, volumeExpose = false, remoteInput = false, hideScreenshots = true, hideRecents = true, own = false,
        )
        fun encode(s: AppSettings): String = json.encodeToString(AppSettings.serializer(), s)
    }
}
