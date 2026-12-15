package com.vknxworks.linkctrl.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.vknxworks.linkctrl.MainActivity
import com.vknxworks.linkctrl.R

/** LinkCtrl's notification channels and the intents its notifications' buttons send. */
class Notifier(private val context: Context) {
    val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    init {
        val channels = listOf(
            NotificationChannel(CH_PAIR, context.getString(R.string.ch_pair), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_REMOTE, context.getString(R.string.ch_remote), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_EVENTS, context.getString(R.string.ch_events), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_TRANSFERS, context.getString(R.string.ch_transfers), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(CH_RING, context.getString(R.string.ch_ring), NotificationManager.IMPORTANCE_HIGH).apply {
                // LinkCtrl plays the ringtone itself (on the alarm stream, also in silent mode).
                setSound(null, null)
                setBypassDnd(true)
            },
            NotificationChannel(CH_BACKGROUND, context.getString(R.string.ch_background), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) },
        )
        manager.createNotificationChannels(channels)
    }

    fun builder(channel: String): Notification.Builder =
        Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_stat_link).setColor(0xFFFB7185.toInt())

    fun post(tag: String, n: Notification) {
        runCatching { manager.notify(tag, 1, n) }
    }

    fun cancel(tag: String) {
        manager.cancel(tag, 1)
    }

    /** Opens the app (on a device's screen when [device] is given). */
    fun openApp(device: String? = null): PendingIntent {
        val i = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (device != null) i.putExtra(MainActivity.EXTRA_DEVICE, device)
        return PendingIntent.getActivity(context, (device ?: "").hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** A button that sends [action] to LinkCtrl's receiver with [extras]. [mutable]: for a reply field. */
    fun action(action: String, vararg extras: Pair<String, String>, mutable: Boolean = false): PendingIntent {
        val i = Intent(context, ActionReceiver::class.java).setAction(action)
        extras.forEach { (k, v) -> i.putExtra(k, v) }
        val code = (action + extras.joinToString { it.second }).hashCode()
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, code, i, flags)
    }

    /** Opens a link or a file in another app. */
    fun view(uri: Uri, mime: String? = null): PendingIntent {
        val i = Intent(Intent.ACTION_VIEW).apply {
            if (mime != null) setDataAndType(uri, mime) else data = uri
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return PendingIntent.getActivity(context, uri.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val CH_PAIR = "pair"
        const val CH_REMOTE = "remote"
        const val CH_EVENTS = "events"
        const val CH_TRANSFERS = "transfers"
        const val CH_RING = "ring"
        const val CH_BACKGROUND = "background"
    }
}
