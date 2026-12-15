package com.vknxworks.linkctrl.link.plugins

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container
import com.vknxworks.linkctrl.link.ActionReceiver
import com.vknxworks.linkctrl.link.LinkHub
import com.vknxworks.linkctrl.link.Notifier
import com.vknxworks.linkctrl.net.Packet
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * Notifications, both ways:
 * - this phone's notifications go to paired devices from the apps you allowed (an allow-list; every app starts
 *   off), through Android's notification access. Dismissing one on the computer dismisses it here; the
 *   computer can press its buttons and answer chats;
 * - paired devices' notifications show here with their icon, buttons and a reply field when they offer one;
 *   swiping one away dismisses it there too.
 */
class NotificationsPlugin(private val hub: LinkHub) {
    private class Local(val key: String, val pkg: String, val app: String, val title: String, val text: String, val time: Long, val actions: List<Notification.Action>, val replyId: String?, val reply: Notification.Action?)

    @Volatile var listener: NotificationListenerService? = null
    private val active = LinkedHashMap<String, Local>()
    private val replies = HashMap<String, Notification.Action>()
    /** Notifications paired devices showed here: tag → (device, their ID). */
    private val shown = HashMap<String, Pair<String, String>>()
    private val labels = hub.context.getSharedPreferences("app_labels", Context.MODE_PRIVATE)

    fun accessGranted(): Boolean {
        val flat = Settings.Secure.getString(hub.context.contentResolver, "enabled_notification_listeners") ?: return false
        return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == hub.context.packageName }
    }

    fun label(pkg: String): String = labels.getString(pkg, null) ?: pkg

    // ---------------------------------------------------------------- this phone's notifications

    /** A notification came or changed; [announce]: false for the ones already there when access starts. */
    fun posted(sbn: StatusBarNotification, announce: Boolean = true) {
        val n = sbn.notification
        if (sbn.packageName == hub.context.packageName || !sbn.isClearable || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        val info = runCatching { extras.getParcelable("android.appInfo", ApplicationInfo::class.java) }.getOrNull()
        val app = info?.loadLabel(hub.context.packageManager)?.toString() ?: label(sbn.packageName)
        if (labels.getString(sbn.packageName, null) != app) labels.edit().putString(sbn.packageName, app).apply()
        val actions = n.actions.orEmpty().filter { it.remoteInputs.isNullOrEmpty() && it.title != null }
        val reply = n.actions.orEmpty().firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        val old = active[sbn.key]
        val replyId = reply?.let { old?.replyId ?: UUID.randomUUID().toString() }
        val local = Local(sbn.key, sbn.packageName, app, title, text, sbn.postTime, actions, replyId, reply)
        active[sbn.key] = local
        if (replyId != null && reply != null) replies[replyId] = reply
        if (active.size > 200) active.remove(active.keys.first())
        if (!allowed(sbn.packageName) || !announce) return
        send(null, local, silent = old != null, icon = info)
    }

    fun removed(sbn: StatusBarNotification) {
        val n = active.remove(sbn.key) ?: return
        n.replyId?.let { replies.remove(it) }
        val s = hub.settings
        if (s.notifSend && s.notifApps[n.pkg] == true) hub.sendAll(Packet.of("kdeconnect.notification", "id" to n.key, "isCancel" to true))
    }

    /** Whether this app's notifications may go out (and remember apps we haven't seen yet, turned off). */
    private fun allowed(pkg: String): Boolean {
        val s = hub.settings
        val v = s.notifApps[pkg]
        if (v == null) hub.scope.launch { hub.settingsRepo.update { it.copy(notifApps = it.notifApps + (pkg to false)) } }
        return s.notifSend && v == true
    }

    private fun packet(n: Local, silent: Boolean): Packet {
        val body = if (hub.settings.notifBody) n.text else ""
        return Packet.of(
            "kdeconnect.notification",
            "id" to n.key,
            "appName" to n.app,
            "title" to n.title,
            "text" to body,
            "ticker" to if (body.isEmpty()) n.title else "${n.title}: $body",
            "isClearable" to true,
            "time" to n.time.toString(),
            "silent" to silent,
            *listOfNotNull(
                n.actions.takeIf { it.isNotEmpty() }?.let { a -> "actions" to a.map { it.title.toString() } },
                n.replyId?.let { "requestReplyId" to it },
            ).toTypedArray(),
        )
    }

    /** Sends one notification (to [to], or every device that takes notifications), with the app's icon. */
    private fun send(to: String?, n: Local, silent: Boolean, icon: ApplicationInfo? = null) {
        val e = hub.engine ?: return
        val targets = if (to != null) listOf(to) else hub.reachable().filter { it.can("kdeconnect.notification") }.map { it.id }
        val png = (icon ?: runCatching { hub.context.packageManager.getApplicationInfo(n.pkg, 0) }.getOrNull())?.let { appIconPng(it) }
        for (id in targets) {
            if (hub.devices.get(id)?.enabled("notifications") == false) continue
            var p = packet(n, silent)
            if (png != null) {
                p = p.copy(body = kotlinx.serialization.json.JsonObject(p.body + ("payloadHash" to kotlinx.serialization.json.JsonPrimitive(md5(png)))))
                e.sendWithBytes(id, p, png)
            } else {
                e.send(id, p)
            }
        }
    }

    private fun appIconPng(info: ApplicationInfo): ByteArray? = runCatching {
        val d = info.loadIcon(hub.context.packageManager)
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 96, 96)
        d.draw(Canvas(bmp))
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }.getOrNull()

    private fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

    /** A paired device connected: nothing to do until it asks (KDE Connect asks with request: true). */
    fun connected(id: String) {}

    /** A paired device asks for our notifications, dismissed one, pressed a button or answered. */
    fun request(id: String, p: Packet) {
        when (p.kind) {
            "kdeconnect.notification.request" -> {
                if (p.bool("request")) {
                    val allowed = hub.settings.notifApps
                    active.values.filter { allowed[it.pkg] == true }.forEach { send(id, it, silent = true) }
                }
                p.str("cancel")?.let { key ->
                    if (active[key]?.let { hub.settings.notifApps[it.pkg] == true } == true) runCatching { listener?.cancelNotification(key) }
                }
            }
            "kdeconnect.notification.action" -> {
                val n = active[p.string("key")] ?: return
                if (hub.settings.notifApps[n.pkg] != true) return
                n.actions.firstOrNull { it.title?.toString() == p.string("action") }?.actionIntent?.let { runCatching { it.send() } }
            }
            "kdeconnect.notification.reply" -> {
                val a = replies[p.string("requestReplyId")] ?: return
                val message = p.str("message")?.takeIf { it.isNotBlank() } ?: return
                val inputs = a.remoteInputs ?: return
                val intent = Intent()
                val results = Bundle()
                for (ri in inputs) results.putCharSequence(ri.resultKey, message)
                RemoteInput.addResultsToIntent(inputs, intent, results)
                runCatching { a.actionIntent.send(hub.context, 0, intent) }
            }
        }
    }

    // ---------------------------------------------------------------- paired devices' notifications here

    private fun tagFor(dev: String, their: String): String =
        "dev-" + dev.take(12) + "-" + MessageDigest.getInstance("SHA-1").digest(their.toByteArray()).joinToString("") { "%02x".format(it) }.take(12)

    fun fromDevice(dev: String, p: Packet, payload: com.vknxworks.linkctrl.net.Engine.Payload?) {
        val their = p.string("id")
        if (their.isEmpty()) return
        val tag = tagFor(dev, their)
        if (p.bool("isCancel")) {
            shown.remove(tag)
            hub.notifier.cancel(tag)
            return
        }
        val ctx = hub.context
        val name = hub.nameOf(dev)
        val app = p.string("appName")
        val title = p.str("title")?.takeIf { it.isNotEmpty() } ?: app
        val text = p.str("text")?.takeIf { it.isNotEmpty() } ?: p.string("ticker")
        val from = if (app.isEmpty()) name else ctx.getString(R.string.app_on_device, app, name)
        val b = hub.notifier.builder(Notifier.CH_REMOTE)
            .setContentTitle(title)
            .setContentText(text.ifEmpty { from })
            .setSubText(from)
            .setStyle(Notification.BigTextStyle().bigText(text.ifEmpty { from }))
            .setContentIntent(hub.notifier.openApp(dev))
            .setDeleteIntent(hub.notifier.action(ActionReceiver.NOTIF_DISMISSED, ActionReceiver.EXTRA_DEVICE to dev, ActionReceiver.EXTRA_ID to their))
            .setGroup("dev-$dev")
        (payload as? com.vknxworks.linkctrl.net.Engine.Payload.Bytes)?.bytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()?.let { b.setLargeIcon(Icon.createWithBitmap(it)) }
        }
        // "Silent" ones are updates or the list on connecting: shown, but they don't buzz again.
        if (p.bool("silent")) b.setOnlyAlertOnce(true)
        for (a in p.strings("actions").take(3)) {
            b.addAction(Notification.Action.Builder(null, a, hub.notifier.action(ActionReceiver.NOTIF_ACTION, ActionReceiver.EXTRA_DEVICE to dev, ActionReceiver.EXTRA_ID to their, ActionReceiver.EXTRA_TEXT to a)).build())
        }
        p.str("requestReplyId")?.takeIf { it.isNotEmpty() }?.let { rid ->
            val input = RemoteInput.Builder(ActionReceiver.KEY_REPLY).setLabel(ctx.getString(R.string.reply)).build()
            val pi: PendingIntent = hub.notifier.action(ActionReceiver.NOTIF_REPLY, ActionReceiver.EXTRA_DEVICE to dev, ActionReceiver.EXTRA_ID to rid, ActionReceiver.EXTRA_TAG to tag, mutable = true)
            b.addAction(Notification.Action.Builder(null, ctx.getString(R.string.reply), pi).addRemoteInput(input).build())
        }
        shown[tag] = dev to their
        hub.notifier.post(tag, b.build())
    }

    /** A button on a paired device's notification. */
    fun action(dev: String, key: String, action: String) {
        hub.send(dev, Packet.of("kdeconnect.notification.action", "key" to key, "action" to action))
    }

    /** Answers a paired device's notification (a chat message). */
    fun reply(dev: String, replyId: String, text: String, tag: String?) {
        if (text.isNotBlank()) hub.send(dev, Packet.of("kdeconnect.notification.reply", "requestReplyId" to replyId, "message" to text))
        tag?.let { hub.notifier.cancel(it) }
    }

    /** You swiped a paired device's notification away here: it goes away there too. */
    fun dismissedHere(dev: String, their: String) {
        shown.remove(tagFor(dev, their))
        hub.send(dev, Packet.of("kdeconnect.notification.request", "cancel" to their))
    }

    /** Withdraws the notifications a device showed here when it goes away. */
    fun deviceGone(dev: String) {
        val tags = shown.filterValues { it.first == dev }.keys.toList()
        tags.forEach {
            shown.remove(it)
            hub.notifier.cancel(it)
        }
    }

    fun allDevicesGone() {
        shown.keys.toList().forEach { hub.notifier.cancel(it) }
        shown.clear()
    }
}

/** Android's notification access: what this phone's notifications go out through (once you allow it). */
class LinkNotificationListener : NotificationListenerService() {
    private val plugin get() = applicationContext.container.hub.notifications

    override fun onListenerConnected() {
        plugin.listener = this
        applicationContext.container.hub.mediaPlugin.start()
        runCatching { activeNotifications?.forEach { plugin.posted(it, announce = false) } }
    }

    override fun onListenerDisconnected() {
        if (plugin.listener === this) plugin.listener = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        plugin.posted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        plugin.removed(sbn)
    }
}
