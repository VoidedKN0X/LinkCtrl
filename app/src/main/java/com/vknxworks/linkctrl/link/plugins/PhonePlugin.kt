package com.vknxworks.linkctrl.link.plugins

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SignalStrength
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.data.CallTracker
import com.vknxworks.linkctrl.data.Sms
import com.vknxworks.linkctrl.data.Vcard
import com.vknxworks.linkctrl.link.LinkHub
import com.vknxworks.linkctrl.link.Notifier
import com.vknxworks.linkctrl.net.Packet
import java.util.concurrent.Executors

/**
 * The phone side for paired computers: text messages (read from Android's message store, sent with the phone's
 * SIM), calls (ringing, talking, missed; the computer can mute the ringer), contacts (names for both) and the
 * mobile network's signal. Each needs its Android permission; without it, that part stays quiet.
 */
class PhonePlugin(private val hub: LinkHub) {
    private val ctx = hub.context
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "linkctrl-phone").apply { isDaemon = true } }
    private val tm = ctx.getSystemService(TelephonyManager::class.java)
    private val calls = CallTracker()
    private var callReceiver: BroadcastReceiver? = null
    private var signalCallback: TelephonyCallback? = null
    private var smsObserver: ContentObserver? = null
    /** Devices that asked for messages (only they get new ones pushed, as on Android). */
    private val listeners = HashSet<String>()
    @Volatile private var lastSmsId = -1L
    private var lastSignal = ""
    private var signal = -1
    private var mutedRinger = false

    fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun start() {
        val s = hub.settings
        if (hub.engine == null) return
        if (s.telephony && granted(Manifest.permission.READ_PHONE_STATE) && callReceiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val state = when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
                        TelephonyManager.EXTRA_STATE_RINGING -> 1
                        TelephonyManager.EXTRA_STATE_OFFHOOK -> 2
                        else -> 0
                    }
                    @Suppress("DEPRECATION")
                    callState(state, intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER))
                }
            }
            callReceiver = r
            ctx.registerReceiver(r, IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        } else if (!s.telephony) {
            callReceiver?.let { runCatching { ctx.unregisterReceiver(it) } }
            callReceiver = null
        }
        if (s.connectivity && signalCallback == null && tm != null) {
            val cb = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                override fun onSignalStrengthsChanged(ss: SignalStrength) {
                    signal = ss.level
                    hub.main.post { connectivityReport(null) }
                }
            }
            runCatching { tm.registerTelephonyCallback(ctx.mainExecutor, cb) }.onSuccess { signalCallback = cb }
        } else if (!s.connectivity) {
            signalCallback?.let { runCatching { tm?.unregisterTelephonyCallback(it) } }
            signalCallback = null
        }
        if (s.sms && granted(Manifest.permission.READ_SMS) && smsObserver == null) {
            val o = object : ContentObserver(hub.main) {
                override fun onChange(selfChange: Boolean) = checkNew()
            }
            smsObserver = o
            ctx.contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, o)
            io.execute { lastSmsId = maxSmsId() }
        } else if (!s.sms) {
            smsObserver?.let { ctx.contentResolver.unregisterContentObserver(it) }
            smsObserver = null
        }
    }

    fun stop() {
        callReceiver?.let { runCatching { ctx.unregisterReceiver(it) } }
        callReceiver = null
        signalCallback?.let { runCatching { tm?.unregisterTelephonyCallback(it) } }
        signalCallback = null
        smsObserver?.let { ctx.contentResolver.unregisterContentObserver(it) }
        smsObserver = null
        listeners.clear()
        lastSignal = ""
    }

    fun connected(id: String) {
        connectivityReport(id)
    }

    // ---------------------------------------------------------------- calls

    private fun callState(state: Int, number: String?) {
        for ((event, num, cancel) in calls.onState(state, number)) {
            if (!hub.settings.telephony) continue
            val name = contactName(num) ?: num
            hub.sendAll(Packet.of("kdeconnect.telephony", "event" to event, "phoneNumber" to num, "contactName" to name, *listOfNotNull(if (cancel) "isCancel" to true else null).toTypedArray()))
        }
        if (state == 0 && mutedRinger) {
            mutedRinger = false
            runCatching { ctx.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_UNMUTE, 0) }
        }
    }

    /** The ringer goes quiet (a paired computer's "mute" button) until the call ends. */
    fun muteRinger() {
        if (!calls.active || mutedRinger) return
        mutedRinger = runCatching { ctx.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_MUTE, 0) }.isSuccess
    }

    // ---------------------------------------------------------------- mobile network

    private fun networkType(): String {
        if (!granted(Manifest.permission.READ_PHONE_STATE)) return "Unknown"
        @Suppress("DEPRECATION")
        return when (runCatching { tm?.dataNetworkType }.getOrNull() ?: TelephonyManager.NETWORK_TYPE_UNKNOWN) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G"
            TelephonyManager.NETWORK_TYPE_LTE, TelephonyManager.NETWORK_TYPE_IWLAN -> "LTE"
            TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA -> "HSPA"
            TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "UMTS"
            TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
            TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
            TelephonyManager.NETWORK_TYPE_GSM -> "GSM"
            TelephonyManager.NETWORK_TYPE_CDMA, TelephonyManager.NETWORK_TYPE_1xRTT -> "CDMA"
            TelephonyManager.NETWORK_TYPE_EVDO_0, TelephonyManager.NETWORK_TYPE_EVDO_A, TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_EHRPD -> "CDMA2000"
            TelephonyManager.NETWORK_TYPE_IDEN -> "iDEN"
            else -> "Unknown"
        }
    }

    /** Signal strength and network type, to one device or (when it changed) all. */
    fun connectivityReport(to: String?) {
        if (!hub.settings.connectivity || tm == null || signal < 0 && to == null) return
        val sub = SubscriptionManager.getDefaultDataSubscriptionId().takeIf { it >= 0 } ?: 0
        val body = Packet.obj("signalStrengths" to mapOf(sub.toString() to mapOf("networkType" to networkType(), "signalStrength" to signal)))
        val p = Packet("kdeconnect.connectivity_report", body)
        if (to != null) {
            if (hub.device(to)?.can(p.kind) == true) hub.send(to, p)
            return
        }
        val key = body.toString()
        if (key != lastSignal) {
            lastSignal = key
            hub.sendAll(p)
        }
    }

    // ---------------------------------------------------------------- contacts

    private fun contactName(number: String): String? {
        if (number.isEmpty() || !hub.settings.contacts || !granted(Manifest.permission.READ_CONTACTS)) return null
        return runCatching {
            ctx.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    /** The address book for the computer (read only): IDs with when they changed, then the vCards it asks for. */
    fun contactsRequest(id: String, p: Packet) {
        if (!granted(Manifest.permission.READ_CONTACTS)) return
        io.execute {
            val all = runCatching {
                ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP), null, null, null)?.use { c ->
                    buildList { while (c.moveToNext()) add(Triple(c.getLong(0).toString(), c.getString(1) ?: "", c.getLong(2))) }
                }
            }.getOrNull().orEmpty()
            val body = LinkedHashMap<String, Any?>()
            if (p.kind == "kdeconnect.contacts.request_all_uids_timestamps") {
                for ((uid, _, rev) in all) body[uid] = rev
                body["uids"] = all.map { it.first }
                hub.main.post { hub.send(id, Packet("kdeconnect.contacts.response_uids_timestamps", Packet.toJson(body) as kotlinx.serialization.json.JsonObject)) }
            } else {
                val want = p.strings("uids").toSet()
                val sent = mutableListOf<String>()
                for ((uid, lookup, rev) in all) {
                    if (uid !in want || lookup.isEmpty()) continue
                    val card = runCatching {
                        ctx.contentResolver.openInputStream(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, Uri.encode(lookup)))?.use { it.readBytes().toString(Charsets.UTF_8) }
                    }.getOrNull() ?: continue
                    body[uid] = Vcard.forDevice(card, uid, rev, id)
                    sent += uid
                }
                body["uids"] = sent
                hub.main.post { hub.send(id, Packet("kdeconnect.contacts.response_vcards", Packet.toJson(body) as kotlinx.serialization.json.JsonObject)) }
            }
        }
    }

    // ---------------------------------------------------------------- text messages

    private val projection = arrayOf(Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ, Telephony.Sms.SUBSCRIPTION_ID)

    private fun query(selection: String?, args: Array<String>?, order: String, limit: Int = Int.MAX_VALUE): List<Sms> = runCatching {
        ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, projection, selection, args, order)?.use { c ->
            buildList {
                while (c.moveToNext() && size < limit) {
                    val type = c.getInt(5)
                    if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue
                    add(Sms(c.getLong(0), c.getLong(1), c.getString(3) ?: "", type == Telephony.Sms.MESSAGE_TYPE_INBOX, c.getLong(4), c.getInt(6) != 0, listOfNotNull(c.getString(2)), c.getLong(7)))
                }
            }
        }
    }.getOrNull().orEmpty()

    private fun maxSmsId(): Long = runCatching {
        ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID), null, null, "${Telephony.Sms._ID} DESC LIMIT 1")?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
    }.getOrNull() ?: 0L

    fun smsRequest(id: String, p: Packet) {
        when (p.kind) {
            "kdeconnect.sms.request_conversations" -> {
                listeners += id
                if (!granted(Manifest.permission.READ_SMS)) return
                io.execute {
                    // The newest message of each conversation, newest first; one packet each, as Android sends them.
                    val seen = HashSet<Long>()
                    val latest = query(null, null, "${Telephony.Sms.DATE} DESC", 20_000).filter { seen.add(it.thread) }
                    hub.main.post { latest.forEach { hub.send(id, Sms.packet(listOf(it))) } }
                }
            }
            "kdeconnect.sms.request_conversation" -> {
                listeners += id
                if (!granted(Manifest.permission.READ_SMS)) return
                val thread = p.int("threadID") ?: return
                val start = p.int("rangeStartTimestamp") ?: -1
                val count = (p.int("numberToRequest") ?: -1).let { if (it > 0) it.toInt() else Int.MAX_VALUE }
                io.execute {
                    val sel = if (start >= 0) "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.DATE} < ?" else "${Telephony.Sms.THREAD_ID} = ?"
                    val args = if (start >= 0) arrayOf(thread.toString(), start.toString()) else arrayOf(thread.toString())
                    val list = query(sel, args, "${Telephony.Sms.DATE} DESC", count).reversed()
                    hub.main.post { hub.send(id, Sms.packet(list)) }
                }
            }
            "kdeconnect.sms.request" -> {
                val text = p.string("messageBody")
                val to = Sms.recipients(p)
                if (to.isEmpty() || text.isBlank()) return
                val ok = granted(Manifest.permission.SEND_SMS) && runCatching {
                    val sub = p.int("subID")?.toInt()?.takeIf { it >= 0 }
                    val sm = if (sub != null) ctx.getSystemService(SmsManager::class.java).createForSubscriptionId(sub) else ctx.getSystemService(SmsManager::class.java)
                    for (n in to) sm.sendMultipartTextMessage(n, null, sm.divideMessage(text), null, null)
                }.isSuccess
                if (!ok) {
                    hub.notifier.post(
                        "sms-failed-$id",
                        hub.notifier.builder(Notifier.CH_EVENTS)
                            .setContentTitle(ctx.getString(R.string.sms_failed, hub.nameOf(id)))
                            .setContentText(ctx.resources.getQuantityString(R.plurals.sms_failed_body, to.size, to.size))
                            .setAutoCancel(true)
                            .build(),
                    )
                }
            }
        }
    }

    /** Pushes messages stored since we last looked to the devices that asked for messages. */
    private fun checkNew() {
        val last = lastSmsId
        if (last < 0 || !hub.settings.sms) return
        io.execute {
            val list = query("${Telephony.Sms._ID} > ?", arrayOf(last.toString()), "${Telephony.Sms._ID} ASC")
            if (list.isEmpty()) return@execute
            lastSmsId = maxOf(last, list.maxOf { it.id })
            hub.main.post {
                for (id in listeners) if (hub.device(id)?.can("kdeconnect.sms.messages") == true) hub.send(id, Sms.packet(list))
            }
        }
    }
}
