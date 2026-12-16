package com.vknxworks.linkctrl.link

import android.app.Activity
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container

/** What LinkCtrl's notification buttons do (not exported: only LinkCtrl's own notifications can send these). */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val hub = context.container.hub
        val dev = intent.getStringExtra(EXTRA_DEVICE) ?: ""
        when (intent.action) {
            PAIR_ACCEPT -> hub.acceptPair(dev)
            PAIR_REJECT -> hub.rejectPair(dev)
            FOUND_IT -> hub.ring.stop()
            CANCEL_TRANSFER -> hub.cancelTransfer(intent.getStringExtra(EXTRA_ID) ?: return)
            COPY -> {
                val text = intent.getStringExtra(EXTRA_TEXT) ?: return
                hub.clipboard.set(text)
                hub.notifier.cancel(intent.getStringExtra(EXTRA_TAG) ?: return)
            }
            NOTIF_ACTION -> hub.notifications.action(dev, intent.getStringExtra(EXTRA_ID) ?: return, intent.getStringExtra(EXTRA_TEXT) ?: return)
            NOTIF_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString() ?: return
                hub.notifications.reply(dev, intent.getStringExtra(EXTRA_ID) ?: return, text, intent.getStringExtra(EXTRA_TAG))
            }
            NOTIF_DISMISSED -> hub.notifications.dismissedHere(dev, intent.getStringExtra(EXTRA_ID) ?: return)
            STOP -> {
                context.stopService(Intent(context, LinkService::class.java))
                if (hub.settings.background) hub.toast(context.getString(R.string.stopped_until_open))
            }
        }
    }

    companion object {
        const val PAIR_ACCEPT = "com.vknxworks.linkctrl.PAIR_ACCEPT"
        const val PAIR_REJECT = "com.vknxworks.linkctrl.PAIR_REJECT"
        const val FOUND_IT = "com.vknxworks.linkctrl.FOUND_IT"
        const val CANCEL_TRANSFER = "com.vknxworks.linkctrl.CANCEL_TRANSFER"
        const val COPY = "com.vknxworks.linkctrl.COPY"
        const val NOTIF_ACTION = "com.vknxworks.linkctrl.NOTIF_ACTION"
        const val NOTIF_REPLY = "com.vknxworks.linkctrl.NOTIF_REPLY"
        const val NOTIF_DISMISSED = "com.vknxworks.linkctrl.NOTIF_DISMISSED"
        const val STOP = "com.vknxworks.linkctrl.STOP"
        const val EXTRA_DEVICE = "device"
        const val EXTRA_ID = "id"
        const val EXTRA_TEXT = "text"
        const val EXTRA_TAG = "tag"
        const val KEY_REPLY = "reply"
    }
}

/**
 * "Send clipboard" from the background notification: Android lets only the app in front read the clipboard,
 * so this invisible screen comes up for a moment, reads it, sends it to the connected devices and goes.
 */
class ClipboardActivity : Activity() {
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val cm = getSystemService(ClipboardManager::class.java)
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        container.hub.clipboard.sendToAll(text)
        finish()
    }

    companion object {
        fun pending(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            11,
            Intent(context, ClipboardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** Copies [text] (used by notification buttons that hand the text over directly). */
fun copyText(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text).apply { description.extras = android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) } })
}
