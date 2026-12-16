package com.vknxworks.linkctrl.link.plugins

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.BatteryManager
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.link.ActionReceiver
import com.vknxworks.linkctrl.link.LinkHub
import com.vknxworks.linkctrl.link.Notifier
import com.vknxworks.linkctrl.net.Packet
import kotlinx.coroutines.flow.MutableStateFlow

/** Battery: this phone's charge and whether it's charging to paired devices when it changes, and theirs. */
class BatteryPlugin(private val hub: LinkHub) {
    /** (charge %, charging), or null when unknown. */
    private var state: Pair<Int, Boolean>? = null
    private var receiver: BroadcastReceiver? = null

    fun start() {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = changed(intent)
        }
        receiver = r
        hub.context.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)?.let { changed(it) }
    }

    fun stop() {
        receiver?.let { runCatching { hub.context.unregisterReceiver(it) } }
        receiver = null
    }

    private fun changed(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val now = (level * 100 / scale) to charging
        if (now == state) return
        state = now
        if (hub.settings.battery) packet()?.let { hub.sendAll(it) }
    }

    /** KDE Connect's low-battery event below 15 %. */
    private fun packet(): Packet? {
        val (charge, charging) = state ?: return null
        return Packet.of("kdeconnect.battery", "currentCharge" to charge, "isCharging" to charging, "thresholdEvent" to if (charge < 15 && !charging) 1 else 0)
    }

    fun sendTo(id: String) {
        if (!hub.settings.battery) return
        val p = packet() ?: return
        if (hub.device(id)?.can(p.kind) == true) hub.send(id, p)
    }

    /** A paired device's battery. */
    fun remote(id: String, p: Packet) {
        val charge = p.int("currentCharge")?.toInt() ?: -1
        hub.setDev(id) { it.copy(battery = if (charge >= 0) charge to p.bool("isCharging") else null) }
        if (p.int("thresholdEvent") == 1L) {
            val name = hub.nameOf(id)
            hub.notifier.post(
                "battery-$id",
                hub.notifier.builder(Notifier.CH_EVENTS).setContentTitle(hub.context.getString(R.string.battery_low, name)).setContentText("$charge %").setContentIntent(hub.notifier.openApp(id)).setAutoCancel(true).build(),
            )
        }
    }
}

/**
 * Clipboard sync, both ways. Android lets only the app in front read the clipboard, so what you copy goes out
 * while LinkCtrl is open, from "Send clipboard" on a device, and from the background notification's button;
 * what paired devices copy is put on the phone's clipboard any time.
 */
class ClipboardPlugin(private val hub: LinkHub) {
    private val cm = hub.context.getSystemService(ClipboardManager::class.java)
    /** The clipboard's text as we last saw or set it, and when it changed (ms; 0: before LinkCtrl looked). */
    private var current = "" to 0L
    private var listening = false
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { read()?.let { changedLocally(it) } }

    fun start() {
        if (listening) return
        listening = true
        cm.addPrimaryClipChangedListener(listener)
        read()?.let { current = it to 0L }
    }

    fun stop() {
        if (listening) cm.removePrimaryClipChangedListener(listener)
        listening = false
    }

    private fun read(): String? = runCatching { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(hub.context)?.toString() }.getOrNull()

    private fun changedLocally(text: String) {
        if (text.isEmpty() || text == current.first) return
        current = text to System.currentTimeMillis()
        if (hub.settings.clipboardSend) hub.sendAll(Packet.of("kdeconnect.clipboard", "content" to text))
    }

    /** "Send clipboard" on a device's screen (the app is in front, so it may read it). */
    fun sendNow(id: String) {
        val text = read().orEmpty()
        if (text.isEmpty()) return hub.toast(hub.context.getString(R.string.clipboard_empty))
        current = text to System.currentTimeMillis()
        if (hub.send(id, Packet.of("kdeconnect.clipboard", "content" to text))) hub.toast(hub.context.getString(R.string.clipboard_sent))
    }

    /** From the background notification's "Send clipboard". */
    fun sendToAll(text: String) {
        if (text.isEmpty()) return hub.toast(hub.context.getString(R.string.clipboard_empty))
        current = text to System.currentTimeMillis()
        hub.sendAll(Packet.of("kdeconnect.clipboard", "content" to text))
        hub.toast(hub.context.getString(R.string.clipboard_sent))
    }

    /** Puts text on the phone's clipboard. */
    fun set(text: String) {
        current = text to System.currentTimeMillis()
        runCatching { cm.setPrimaryClip(ClipData.newPlainText("LinkCtrl", text).apply { description.extras = android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) } }) }
    }

    /** On connecting, as KDE Connect: our clipboard with when it changed; the newer one wins. */
    fun connected(id: String) {
        if (!hub.settings.clipboardSend) return
        val (text, ts) = current
        if (text.isEmpty() || ts == 0L) return
        if (hub.device(id)?.can("kdeconnect.clipboard.connect") == true) hub.send(id, Packet.of("kdeconnect.clipboard.connect", "content" to text, "timestamp" to ts))
    }

    fun receive(p: Packet) {
        val text = p.str("content")?.takeIf { it.isNotEmpty() } ?: return
        if (p.kind == "kdeconnect.clipboard.connect") {
            val ts = p.int("timestamp") ?: 0
            if (ts == 0L || ts <= current.second) return
        }
        if (text == current.first) return
        set(text)
    }
}

/**
 * Find my phone: a paired device rings this phone (the ringtone on the alarm stream at full volume, so also in
 * silent mode) until you tap "Found it"; ringing the other device is on its screen.
 */
class FindMyPhonePlugin(private val hub: LinkHub) {
    private var player: MediaPlayer? = null
    private var volumeBefore: Int? = null
    /** The name of the device that's ringing this phone (the "Found it" screen shows while it's set). */
    val ringing = MutableStateFlow<String?>(null)

    fun ring(id: String) {
        val name = hub.nameOf(id)
        ringing.value = name
        if (player == null) {
            val am = hub.context.getSystemService(AudioManager::class.java)
            runCatching {
                volumeBefore = am.getStreamVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            }
            val uri = RingtoneManager.getActualDefaultRingtoneUri(hub.context, RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            player = runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    setDataSource(hub.context, uri)
                    isLooping = true
                    prepare()
                    start()
                }
            }.getOrNull()
        }
        val found = hub.notifier.action(ActionReceiver.FOUND_IT)
        hub.notifier.post(
            TAG,
            hub.notifier.builder(Notifier.CH_RING)
                .setContentTitle(hub.context.getString(R.string.looking_for_phone, name))
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .setContentIntent(hub.notifier.openApp())
                .setDeleteIntent(found)
                .addAction(Notification.Action.Builder(null, hub.context.getString(R.string.found_it), found).build())
                .build(),
        )
    }

    /** "Found it": stop ringing. */
    fun stop() {
        player?.let { p -> runCatching { p.stop() }; p.release() }
        player = null
        volumeBefore?.let { v -> runCatching { hub.context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } }
        volumeBefore = null
        ringing.value = null
        hub.notifier.cancel(TAG)
    }

    private companion object {
        const val TAG = "findmyphone"
    }
}
