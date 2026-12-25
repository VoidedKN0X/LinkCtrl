package com.vknxworks.linkctrl.link.plugins

import android.app.Notification
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.data.Plugins
import com.vknxworks.linkctrl.link.ActionReceiver
import com.vknxworks.linkctrl.link.LinkHub
import com.vknxworks.linkctrl.link.LinkService
import com.vknxworks.linkctrl.link.Notifier
import com.vknxworks.linkctrl.net.Engine
import com.vknxworks.linkctrl.net.Packet
import java.io.OutputStream

/**
 * Share: files from paired devices are saved in Download/LinkCtrl (through MediaStore, no storage permission)
 * or a folder you picked; text goes to the clipboard and links to a notification (or open right away while
 * LinkCtrl is open). Sending is on each device's screen and in other apps' share menus.
 */
class SharePlugin(private val hub: LinkHub) {
    private val resolver = hub.context.contentResolver

    fun mimeOf(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    /** Where received files go. */
    val downloads = Engine.Downloads { name, _, _ ->
        val clean = Engine.cleanName(name)
        val tree = hub.settings.downloadTree
        if (tree.isNotEmpty()) treeDownload(Uri.parse(tree), clean) else mediaStoreDownload(clean)
    }

    private fun mediaStoreDownload(name: String): Engine.Download {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/LinkCtrl")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("can't save in Download")
        val out = resolver.openOutputStream(uri, "w") ?: run {
            resolver.delete(uri, null, null)
            error("can't save in Download")
        }
        return object : Engine.Download {
            override val out: OutputStream = out
            override fun commit(): String {
                // A file that stays pending is hidden, and Android deletes it after a week: then it isn't received.
                val shown = resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                if (shown < 1) error("the phone's library didn't take the file")
                return uri.toString()
            }
            override fun abort() {
                runCatching { resolver.delete(uri, null, null) }
            }
        }
    }

    private fun treeDownload(tree: Uri, name: String): Engine.Download {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(resolver, parent, mimeOf(name), name) ?: error("can't save in the folder")
        val out = resolver.openOutputStream(doc, "w") ?: error("can't save in the folder")
        return object : Engine.Download {
            override val out: OutputStream = out
            override fun commit(): String = doc.toString()
            override fun abort() {
                runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            }
        }
    }

    private fun open(uri: Uri, mime: String? = null): Boolean = try {
        hub.context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                if (mime != null) setDataAndType(uri, mime) else data = uri
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
        )
        true
    } catch (e: ActivityNotFoundException) {
        hub.toast(hub.context.getString(R.string.no_app_opens))
        false
    } catch (e: SecurityException) {
        false
    }

    fun receive(id: String, p: Packet, payload: Engine.Payload?) {
        val name = hub.nameOf(id)
        val ctx = hub.context
        if (payload is Engine.Payload.Saved) {
            // Android lets apps open other apps only while they're on screen.
            if (p.bool("open") && hub.visible) open(Uri.parse(payload.location), mimeOf(p.string("filename")))
            return
        }
        p.str("text")?.let { text ->
            hub.clipboard.set(text)
            val tag = "text-$id"
            val b = hub.notifier.builder(Notifier.CH_EVENTS)
                .setContentTitle(ctx.getString(R.string.text_from, name))
                .setContentText(text.take(300))
                .setStyle(Notification.BigTextStyle().bigText(text.take(300) + "\n" + ctx.getString(R.string.copied_to_clipboard)))
                .setContentIntent(hub.notifier.openApp(id))
                .setAutoCancel(true)
            Plugins.firstLink(text)?.let { link -> b.addAction(Notification.Action.Builder(null, ctx.getString(R.string.open_link), hub.notifier.view(Uri.parse(link))).build()) }
            hub.notifier.post(tag, b.build())
            hub.toast(ctx.getString(R.string.text_copied_from, name))
            return
        }
        p.str("url")?.let { url ->
            if (!Plugins.openableUrl(url)) return
            if (hub.settings.openUrls && hub.visible && open(Uri.parse(url))) return
            val tag = "url-$id"
            hub.notifier.post(
                tag,
                hub.notifier.builder(Notifier.CH_EVENTS)
                    .setContentTitle(ctx.getString(R.string.link_from, name))
                    .setContentText(url)
                    .setContentIntent(hub.notifier.view(Uri.parse(url)))
                    .setAutoCancel(true)
                    .addAction(Notification.Action.Builder(null, ctx.getString(R.string.open), hub.notifier.view(Uri.parse(url))).build())
                    .addAction(Notification.Action.Builder(null, ctx.getString(R.string.copy), hub.notifier.action(ActionReceiver.COPY, ActionReceiver.EXTRA_TEXT to url, ActionReceiver.EXTRA_TAG to tag)).build())
                    .build(),
            )
        }
    }

    /** A transfer's progress: the list on the You page, and notifications. */
    fun progress(t: Engine.Transfer) {
        val key = "${t.id}#${t.index}"
        hub.transfers.value = hub.transfers.value + (key to t)
        val ctx = hub.context
        val name = hub.nameOf(t.device)
        val tag = "transfer-${t.id}"
        if (t.state == Engine.TransferState.RUNNING) {
            if (t.incoming) LinkService.transferStarted(ctx)
            val pct = if (t.size > 0) (t.done * 100 / t.size).toInt().coerceIn(0, 100) else 0
            hub.notifier.post(
                tag,
                hub.notifier.builder(Notifier.CH_TRANSFERS)
                    .setContentTitle(ctx.getString(if (t.incoming) R.string.receiving_from else R.string.sending_to, name))
                    .setContentText(if (t.count > 1 && !t.incoming) "${t.name} (${t.index}/${t.count})" else t.name)
                    .setProgress(100, pct, t.size <= 0)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .addAction(Notification.Action.Builder(null, ctx.getString(R.string.cancel), hub.notifier.action(ActionReceiver.CANCEL_TRANSFER, ActionReceiver.EXTRA_ID to t.id)).build())
                    .build(),
            )
            return
        }
        hub.main.postDelayed({ LinkService.transferEnded(ctx) }, 500)
        when (t.state) {
            Engine.TransferState.DONE -> if (t.incoming) {
                hub.received.value++
                val uri = Uri.parse(t.location ?: "")
                hub.notifier.post(
                    tag,
                    hub.notifier.builder(Notifier.CH_EVENTS)
                        .setContentTitle(ctx.getString(R.string.received_file_from, name))
                        .setContentText(t.name)
                        .setContentIntent(hub.notifier.view(uri, mimeOf(t.name)))
                        .setAutoCancel(true)
                        .build(),
                )
            } else if (t.index == t.count) {
                if (hub.visible) {
                    hub.notifier.cancel(tag)
                    hub.toast(ctx.getString(R.string.sent_to, name))
                } else {
                    hub.notifier.post(tag, hub.notifier.builder(Notifier.CH_EVENTS).setContentTitle(ctx.getString(R.string.sent_to, name)).setContentText(t.name).setAutoCancel(true).build())
                }
            }
            Engine.TransferState.CANCELLED -> hub.notifier.cancel(tag)
            else -> {
                val title = ctx.getString(if (t.incoming) R.string.receiving_failed else R.string.sending_failed, name)
                if (hub.visible) {
                    hub.notifier.cancel(tag)
                    hub.toast(title)
                } else {
                    hub.notifier.post(tag, hub.notifier.builder(Notifier.CH_EVENTS).setContentTitle(title).setContentText(t.name).setAutoCancel(true).build())
                }
            }
        }
    }
}
