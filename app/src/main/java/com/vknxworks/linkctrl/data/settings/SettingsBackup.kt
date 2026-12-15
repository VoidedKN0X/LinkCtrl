package com.vknxworks.linkctrl.data.settings

import com.vknxworks.linkctrl.net.Packet
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

class BackupFormatException(val newer: Boolean) : Exception()

/**
 * Settings files, the same format as LinkCtrl for Linux ("linkctrl-settings" v1: the settings under their
 * settings.json names), so a file from either restores on the other; each side takes the keys it knows.
 * Never the app lock, this phone's certificate, the paired devices, the notification allow-list (Android apps
 * aren't Linux apps) or the folder for received files: those belong to this phone. Privacy settings only get
 * stricter on restore.
 */
object SettingsBackups {
    const val FORMAT = "linkctrl-settings"
    const val VERSION = 1
    const val MAX_BYTES = 256 * 1024

    private val pretty = Json { prettyPrint = true }

    /** What a file brings: the settings, and the look switches kept outside them (null: not in the file). */
    data class Restored(val settings: AppSettings, val wallpaperColour: Boolean?, val reduceTransparency: Boolean?, val createdAt: String?, val raw: String)

    fun write(s: AppSettings, wallpaperColour: Boolean, reduceTransparency: Boolean, appVersion: String, createdAt: String): String {
        val settings = Packet.obj(
            "name" to s.name,
            "device_type" to s.deviceType,
            "custom_devices" to s.customDevices,
            "mdns" to s.mdns,
            "battery" to s.battery,
            "clipboard_send" to s.clipboardSend,
            "clipboard_receive" to s.clipboardReceive,
            "notif_send" to s.notifSend,
            "notif_body" to s.notifBody,
            "notif_receive" to s.notifReceive,
            "share_receive" to s.shareReceive,
            "open_urls" to s.openUrls,
            "find_my_phone" to s.findMyPhone,
            "mpris_control" to s.mprisControl,
            "mpris_expose" to s.mprisExpose,
            "run_commands" to s.runCommands,
            "sms" to s.sms,
            "telephony" to s.telephony,
            "contacts" to s.contacts,
            "connectivity" to s.connectivity,
            "volume_expose" to s.volumeExpose,
            "remote_input" to s.remoteInput,
            "background" to s.background,
            "open_with" to s.openWith,
            "touchpad_speed" to s.touchpadSpeed,
            "touchpad_scroll_reverse" to s.touchpadScrollReverse,
            "system_accent" to wallpaperColour,
            "reduce_transparency" to reduceTransparency,
            "lock_timeout" to s.lockTimeout.name,
            "hide_screenshots" to s.hideScreenshots,
            "hide_recents" to s.hideRecents,
        )
        val root = Packet.obj("format" to FORMAT, "version" to VERSION, "appVersion" to appVersion, "createdAt" to createdAt, "settings" to settings)
        return pretty.encodeToString(JsonObject.serializer(), root)
    }

    /** [cur] with the file's settings; keys this app doesn't know and values of another kind are left out. */
    fun read(text: String, cur: AppSettings): Restored {
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: throw BackupFormatException(false)
        if ((root["format"] as? JsonPrimitive)?.takeIf { it.isString }?.content != FORMAT) throw BackupFormatException(false)
        val version = (root["version"] as? JsonPrimitive)?.longOrNull ?: throw BackupFormatException(false)
        if (version > VERSION) throw BackupFormatException(true)
        if (version < 1) throw BackupFormatException(false)
        val o = root["settings"] as? JsonObject ?: throw BackupFormatException(false)
        fun b(k: String): Boolean? = (o[k] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
        fun str(k: String): String? = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun num(k: String): Double? = (o[k] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        fun list(k: String): List<String>? = (o[k] as? JsonArray)?.mapNotNull { e: JsonElement -> (e as? JsonPrimitive)?.takeIf { it.isString }?.content }
        val lock = LockTimeout.entries.firstOrNull { it.name == str("lock_timeout") }
        val name = str("name")?.let { Packet.filterName(it) }?.takeIf { it.isNotEmpty() }
        val s = cur.copy(
            name = name ?: cur.name,
            deviceType = str("device_type")?.takeIf { it in AppSettings.DEVICE_TYPES } ?: cur.deviceType,
            customDevices = list("custom_devices")?.filter { isIpv4(it) } ?: cur.customDevices,
            mdns = b("mdns") ?: cur.mdns,
            battery = b("battery") ?: cur.battery,
            clipboardSend = b("clipboard_send") ?: cur.clipboardSend,
            clipboardReceive = b("clipboard_receive") ?: cur.clipboardReceive,
            notifSend = b("notif_send") ?: cur.notifSend,
            notifBody = b("notif_body") ?: cur.notifBody,
            notifReceive = b("notif_receive") ?: cur.notifReceive,
            shareReceive = b("share_receive") ?: cur.shareReceive,
            openUrls = b("open_urls") ?: cur.openUrls,
            findMyPhone = b("find_my_phone") ?: cur.findMyPhone,
            mprisControl = b("mpris_control") ?: cur.mprisControl,
            mprisExpose = b("mpris_expose") ?: cur.mprisExpose,
            runCommands = b("run_commands") ?: cur.runCommands,
            sms = b("sms") ?: cur.sms,
            telephony = b("telephony") ?: cur.telephony,
            contacts = b("contacts") ?: cur.contacts,
            connectivity = b("connectivity") ?: cur.connectivity,
            volumeExpose = b("volume_expose") ?: cur.volumeExpose,
            remoteInput = b("remote_input") ?: cur.remoteInput,
            background = b("background") ?: cur.background,
            openWith = b("open_with") ?: cur.openWith,
            touchpadSpeed = (num("touchpad_speed") ?: cur.touchpadSpeed).coerceIn(AppSettings.SPEED_MIN, AppSettings.SPEED_MAX),
            touchpadScrollReverse = b("touchpad_scroll_reverse") ?: cur.touchpadScrollReverse,
            // Privacy only gets stricter: sooner, never later; hiding on, never off.
            lockTimeout = if (lock != null && lock.ordinal <= cur.lockTimeout.ordinal) lock else cur.lockTimeout,
            hideScreenshots = cur.hideScreenshots || b("hide_screenshots") == true,
            hideRecents = cur.hideRecents || b("hide_recents") == true,
        )
        return Restored(s, b("system_accent"), b("reduce_transparency"), (root["createdAt"] as? JsonPrimitive)?.content, text)
    }

    fun isIpv4(s: String): Boolean {
        val parts = s.trim().split('.')
        return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all { it.isDigit() } && p.toInt() in 0..255 }
    }
}
