package com.vknxworks.linkctrl.link

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.widget.Toast
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.data.DeviceStore
import com.vknxworks.linkctrl.data.LinkData
import com.vknxworks.linkctrl.data.Plugins
import com.vknxworks.linkctrl.data.RemoteCommand
import com.vknxworks.linkctrl.data.RemoteMedia
import com.vknxworks.linkctrl.data.Sink
import com.vknxworks.linkctrl.data.settings.AppSettings
import com.vknxworks.linkctrl.data.settings.SettingsRepository
import com.vknxworks.linkctrl.data.settings.capabilities
import com.vknxworks.linkctrl.link.plugins.BatteryPlugin
import com.vknxworks.linkctrl.link.plugins.ClipboardPlugin
import com.vknxworks.linkctrl.link.plugins.FindMyPhonePlugin
import com.vknxworks.linkctrl.link.plugins.MdnsPlugin
import com.vknxworks.linkctrl.link.plugins.MediaPlugin
import com.vknxworks.linkctrl.link.plugins.NotificationsPlugin
import com.vknxworks.linkctrl.link.plugins.PhonePlugin
import com.vknxworks.linkctrl.link.plugins.SharePlugin
import com.vknxworks.linkctrl.link.plugins.VolumePlugin
import com.vknxworks.linkctrl.net.Engine
import com.vknxworks.linkctrl.net.Engine.Event
import com.vknxworks.linkctrl.net.Engine.PairState
import com.vknxworks.linkctrl.net.Identity
import com.vknxworks.linkctrl.net.Packet
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** A device as the screens show it: paired ones (connected or not) and the ones nearby. */
data class Dev(
    val id: String,
    val name: String,
    val kind: String,
    val paired: Boolean,
    val connected: Boolean,
    val pair: PairState,
    /** The verification key while pairing. */
    val key: String? = null,
    /** (charge %, charging) of a connected paired device. */
    val battery: Pair<Int, Boolean>? = null,
    val address: String = "",
    val info: Engine.DeviceInfo? = null,
) {
    /** It takes this kind of packet (it said so when it connected). */
    fun can(kind: String) = info?.accepts(kind) == true
}

/**
 * The link between the KDE Connect engine and the phone: it runs the engine while LinkCtrl is open (and
 * all the time with "Run in the background", from the foreground service), keeps what the screens show,
 * and hands paired devices' packets to the plugins. Everything here happens on the main thread.
 */
class LinkHub(val context: Context, val settingsRepo: SettingsRepository, private val data: LinkData, val scope: CoroutineScope) {
    val devices: DeviceStore = data.devices
    val main = Handler(Looper.getMainLooper())
    val notifier = Notifier(context)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "linkctrl-io").apply { isDaemon = true } }

    val settings: AppSettings get() = settingsRepo.settings.value

    @Volatile var engine: Engine? = null
        private set
    var identity: Identity? = null
        private set
    /** False when the identity couldn't be saved (paired devices would have to pair again after a restart). */
    var identitySaved = true
        private set

    /**
     * This phone's identity and the paired devices can't be opened (the phone's secure storage doesn't give the key).
     * The engine stays off then: with another identity no paired device would know this phone.
     */
    val unreadable = MutableStateFlow(false)
    private var tries = 0
    private val retry = Runnable { if (unreadable.value) ensure() }

    private val devs = MutableStateFlow<List<Dev>>(emptyList())
    val list: StateFlow<List<Dev>> = devs
    val listening = MutableStateFlow<Int?>(null)
    val media = MutableStateFlow<Map<String, RemoteMedia>>(emptyMap())
    val commands = MutableStateFlow<Map<String, List<RemoteCommand>>>(emptyMap())
    val sinks = MutableStateFlow<Map<String, List<Sink>>>(emptyMap())
    val transfers = MutableStateFlow<Map<String, Engine.Transfer>>(emptyMap())
    /** A device waiting for you to accept or reject pairing (the dialog over the app). */
    val pairPrompt = MutableStateFlow<String?>(null)

    /** A device that was just paired for the first time: the app asks what it may do (see Plugins.NEW_PAIRING_OFF). */
    val newPairing = MutableStateFlow<String?>(null)
    /** The device the Remote tab controls. */
    val selected = MutableStateFlow<String?>(null)
    val received = MutableStateFlow(0)
    /** Counts network changes, so the Devices tab shows this phone's current addresses. */
    val networkTick = MutableStateFlow(0)
    @Volatile var visible = false
        private set

    val battery = BatteryPlugin(this)
    val clipboard = ClipboardPlugin(this)
    val notifications = NotificationsPlugin(this)
    val share = SharePlugin(this)
    val ring = FindMyPhonePlugin(this)
    val mediaPlugin = MediaPlugin(this)
    val volume = VolumePlugin(this)
    val phone = PhonePlugin(this)
    private val mdns = MdnsPlugin(this)
    private val network = NetworkWatch(this)

    init {
        devices.onNotSaved = { toast(context.getString(R.string.not_saved)) }
    }

    // ---------------------------------------------------------------- running or not

    /** Whether the engine should run: the app is on screen, or the service keeps it going. */
    private var serviceRunning = false
    private var stopping: Runnable? = null

    fun setVisible(v: Boolean) {
        visible = v
        if (v) {
            ensure()
            // "Run in the background" is on but the service was stopped (Stop LinkCtrl): opening the app starts it again.
            if (settingsRepo.loaded.value && settings.background && !LinkService.running) LinkService.start(context)
            mdns.browse(true)
            announce()
        } else {
            mdns.browse(false)
        }
        later()
    }

    fun setServiceRunning(on: Boolean) {
        serviceRunning = on
        if (on) ensure() else later()
    }

    /** Stops the engine a little after nothing needs it any more (so a quick trip to a file picker doesn't drop links). */
    private fun later() {
        stopping?.let { main.removeCallbacks(it) }
        if (visible || serviceRunning) return
        val r = Runnable { if (!visible && !serviceRunning) stopEngine() }
        stopping = r
        main.postDelayed(r, 20_000)
    }

    /** Starts the engine (reading the identity and the paired devices off the main thread the first time). */
    fun ensure() {
        stopping?.let { main.removeCallbacks(it) }
        // Without your settings nobody knows what may go out: [settingsKnown] starts it then.
        if (engine != null || starting || !settings.own) return
        starting = true
        io.execute {
            val opened = identity?.let { it to identitySaved } ?: data.open()
            main.post {
                starting = false
                if (opened == null) {
                    cannotOpen()
                    return@post
                }
                if (unreadable.value) notifier.cancel(UNREADABLE)
                unreadable.value = false
                triedAgain = false
                mayStartAgain.value = false
                tries = 0
                val (id, saved) = opened
                identity = id
                identitySaved = saved
                if (engine != null || (!visible && !serviceRunning)) return@post
                val e = Engine(id, engineConfig(settings), devices.trusted(), share.downloads) { ev -> main.post { handle(ev) } }
                e.networks = ::localNetworks
                engine = e
                devs.value = devices.list.value.map { k -> Dev(k.id, k.name, k.kind, paired = true, connected = false, pair = PairState.PAIRED, address = k.lastIp) }
                e.start()
                battery.start()
                clipboard.start()
                mediaPlugin.start()
                volume.start()
                phone.start()
                network.start()
            }
        }
    }

    @Volatile private var starting = false
    private var triedAgain = false

    /** [unreadable], and not only because the phone's secure storage is busy; or it still was after "Try again". */
    val mayStartAgain = MutableStateFlow(false)

    /** Says so, and tries again a few times, further and further apart, and every time LinkCtrl is opened. */
    private fun cannotOpen() {
        unreadable.value = true
        if (!data.busy || triedAgain) mayStartAgain.value = true
        main.removeCallbacks(retry)
        RETRIES.getOrNull(tries)?.let { main.postDelayed(retry, it) }
        // Often it only takes a moment: the notification waits for the third try.
        if (++tries == 3 && !visible) {
            val text = context.getString(R.string.unreadable_notify)
            notifier.post(
                UNREADABLE,
                notifier.builder(Notifier.CH_EVENTS).setContentTitle(context.getString(R.string.unreadable_title)).setContentText(text)
                    .setStyle(android.app.Notification.BigTextStyle().bigText(text)).setContentIntent(notifier.openApp()).setAutoCancel(true).build(),
            )
        }
    }

    /** "Try again". */
    fun tryAgain() {
        triedAgain = true
        data.again()
        ensure()
    }

    /** Your choice when nothing can be opened: a new identity, no paired devices; what can't be opened is kept aside. */
    fun startAgain() {
        if (!unreadable.value || starting) return
        starting = true
        io.execute {
            val ok = data.startAgain()
            main.post {
                starting = false
                if (!ok) toast(context.getString(R.string.not_saved))
                ensure()
            }
        }
    }

    private fun stopEngine() {
        val e = engine ?: return
        engine = null
        battery.stop()
        clipboard.stop()
        mediaPlugin.stop()
        volume.stop()
        phone.stop()
        network.stop()
        mdns.stop()
        listening.value = null
        io.execute { e.stop() }
        devs.value = devs.value.filter { it.paired }.map { it.copy(connected = false, key = null, info = null, battery = null) }
        media.value = emptyMap()
        sinks.value = emptyMap()
        commands.value = emptyMap()
        notifications.allDevicesGone()
    }

    /** Your settings were read (at the start, or again after they couldn't be): LinkCtrl goes on the network as they say. */
    fun settingsKnown(s: AppSettings) {
        ShareActivity.setEnabled(context, s.openWith)
        if (s.background && !LinkService.running) LinkService.start(context)
        if (visible || serviceRunning) ensure()
        if (visible) mdns.browse(true)
    }

    /** Settings changed: name, capabilities, addresses; the service on or off. */
    fun settingsChanged(old: AppSettings, new: AppSettings) {
        engine?.setConfig(engineConfig(new))
        if (old.name != new.name || old.deviceType != new.deviceType) {
            announce()
            mdns.publish()
        }
        if (old.mdns != new.mdns) if (new.mdns) mdns.publish() else mdns.stop()
        if (old.background != new.background) LinkService.update(context, new.background)
        if (old.openWith != new.openWith) ShareActivity.setEnabled(context, new.openWith)
        if (old.mprisExpose != new.mprisExpose) mediaPlugin.start()
        if (old.connectivity != new.connectivity || old.telephony != new.telephony || old.sms != new.sms) phone.start()
    }

    /** This phone's name as others see it: the one you set, else the phone's own. */
    fun deviceName(s: AppSettings = settings): String {
        val own = Packet.filterName(s.name)
        if (own.isNotEmpty()) return own
        val phone = runCatching { android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME) }.getOrNull()
        return Packet.filterName(phone ?: "").ifEmpty { Packet.filterName("${Build.MANUFACTURER} ${Build.MODEL}") }.ifEmpty { "Android" }
    }

    fun engineConfig(s: AppSettings): Engine.Config {
        val (inc, out) = capabilities(s)
        val targets = (s.customDevices + devices.list.value.map { it.lastIp }).filter { com.vknxworks.linkctrl.data.settings.SettingsBackups.isIpv4(it) }
            .distinct().mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        return Engine.Config(name = deviceName(s), kind = s.deviceType.ifEmpty { "phone" }, targets = targets, incoming = inc, outgoing = out)
    }

    // ---------------------------------------------------------------- the screens' view of devices

    fun device(id: String): Dev? = devs.value.firstOrNull { it.id == id }

    /** Connected, paired devices. */
    fun reachable(): List<Dev> = devs.value.filter { it.paired && it.connected }

    fun setDev(id: String, f: (Dev) -> Dev) {
        devs.value = devs.value.map { if (it.id == id) f(it) else it }
    }

    fun toast(text: String) {
        if (visible) main.post { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    }

    fun nameOf(id: String) = device(id)?.name ?: devices.get(id)?.name ?: id

    fun announce() {
        engine?.announce()
    }

    fun announceTo(ip: String) {
        val e = engine ?: return
        runCatching { InetAddress.getByName(ip) }.getOrNull()?.let { e.announce(it) }
    }

    /** Sends to a paired device, unless the plugin is turned off for it. */
    fun send(id: String, p: Packet): Boolean {
        if (devices.get(id)?.enabled(Plugins.pluginOf(p.kind)) == false) return false
        return engine?.send(id, p) == true
    }

    /** Sends to every connected paired device that takes this kind of packet (and has the plugin on). */
    fun sendAll(p: Packet) {
        for (d in reachable()) if (d.can(p.kind)) send(d.id, p)
    }

    // ---------------------------------------------------------------- events

    private fun handle(ev: Event) {
        val e = engine ?: return
        when (ev) {
            is Event.Listening -> {
                listening.value = ev.port ?: -1
                if (ev.port != null) mdns.publish()
            }
            is Event.Connected -> connected(e, ev.info, ev.state)
            is Event.Disconnected -> {
                val id = ev.id
                if (device(id)?.paired == true) setDev(id) { it.copy(connected = false, key = null, battery = null) } else devs.value = devs.value.filter { it.id != id }
                media.value = media.value - id
                commands.value = commands.value - id
                sinks.value = sinks.value - id
                notifier.cancel("pair-$id")
                if (pairPrompt.value == id) pairPrompt.value = null
                notifications.deviceGone(id)
            }
            is Event.PairRequest -> {
                val id = ev.id
                setDev(id) { it.copy(pair = PairState.REQUESTED_BY_PEER, key = ev.key) }
                val name = nameOf(id)
                if (visible) {
                    pairPrompt.value = id
                    return
                }
                notifier.post(
                    "pair-$id",
                    notifier.builder(Notifier.CH_PAIR)
                        .setContentTitle(context.getString(R.string.pair_wants, name))
                        .setContentText(context.getString(R.string.pair_check_key, ev.key))
                        .setContentIntent(notifier.openApp(id))
                        .setAutoCancel(true)
                        .setTimeoutAfter(Engine.PAIR_TIMEOUT_MS)
                        .addAction(android.app.Notification.Action.Builder(null, context.getString(R.string.reject), notifier.action(ActionReceiver.PAIR_REJECT, ActionReceiver.EXTRA_DEVICE to id)).build())
                        .addAction(android.app.Notification.Action.Builder(null, context.getString(R.string.accept), notifier.action(ActionReceiver.PAIR_ACCEPT, ActionReceiver.EXTRA_DEVICE to id)).build())
                        .build(),
                )
            }
            is Event.Paired -> {
                val info = ev.info
                // A device that wasn't paired before starts without the powerful plugins (X: asked right after).
                val fresh = devices.get(info.id)?.cert.isNullOrEmpty()
                devices.update(info.id) {
                    (if (fresh) it.copy(disabled = (it.disabled + com.vknxworks.linkctrl.data.Plugins.NEW_PAIRING_OFF).distinct()) else it).copy(name = info.name, kind = info.kind, cert = DeviceStore.b64(info.cert), lastIp = info.address.hostAddress ?: "", tcpPort = info.tcpPort, pairedAt = Engine.nowSecs(), lastSeen = Engine.nowSecs())
                }
                setDev(info.id) { it.copy(paired = true, pair = PairState.PAIRED, key = null) }
                notifier.cancel("pair-${info.id}")
                if (pairPrompt.value == info.id) pairPrompt.value = null
                toast(context.getString(R.string.paired_with, info.name))
                if (fresh) newPairing.value = info.id
                e.setConfig(engineConfig(settings))
                pluginsConnected(info.id)
            }
            is Event.PairFailed -> {
                val id = ev.id
                setDev(id) { it.copy(pair = PairState.NOT_PAIRED, key = null) }
                notifier.cancel("pair-$id")
                if (pairPrompt.value == id) pairPrompt.value = null
                val name = nameOf(id)
                toast(
                    when (ev.reason) {
                        Engine.PairFailure.DECLINED -> context.getString(R.string.pair_declined, name)
                        Engine.PairFailure.CANCELLED -> context.getString(R.string.pair_cancelled, name)
                        Engine.PairFailure.TIMED_OUT -> context.getString(R.string.pair_timed_out)
                        Engine.PairFailure.CLOCK_SKEW -> context.getString(R.string.pair_clock_skew)
                        Engine.PairFailure.UNREACHABLE -> context.getString(R.string.pair_unreachable, name)
                    },
                )
            }
            is Event.Unpaired -> {
                val id = ev.id
                devices.remove(id)
                if (e.connected(id)) setDev(id) { it.copy(paired = false, pair = PairState.NOT_PAIRED) } else devs.value = devs.value.filter { it.id != id }
                e.setConfig(engineConfig(settings))
                notifications.deviceGone(id)
            }
            is Event.Received -> {
                if (devices.get(ev.id)?.enabled(Plugins.pluginOf(ev.packet.kind)) == false) return
                dispatch(ev.id, ev.packet, ev.payload)
            }
            is Event.Progress -> share.progress(ev.transfer)
            is Event.CertificateMismatch -> {
                val name = devices.get(ev.id)?.name ?: ev.id
                notifier.post(
                    "cert-${ev.id}",
                    notifier.builder(Notifier.CH_PAIR)
                        .setContentTitle(context.getString(R.string.cert_mismatch, name))
                        .setStyle(android.app.Notification.BigTextStyle().bigText(context.getString(R.string.cert_mismatch_body)))
                        .setContentText(context.getString(R.string.cert_mismatch_body))
                        .setContentIntent(notifier.openApp(ev.id))
                        .setAutoCancel(true)
                        .build(),
                )
            }
        }
    }

    private fun connected(e: Engine, info: Engine.DeviceInfo, state: PairState) {
        val id = info.id
        val paired = state == PairState.PAIRED
        val d = Dev(id, info.name, info.kind, paired, true, e.pairState(id), address = info.address.hostAddress ?: "", info = info)
        devs.value = if (devs.value.any { it.id == id }) devs.value.map { if (it.id == id) d.copy(battery = it.battery) else it } else devs.value + d
        if (paired) {
            devices.update(id) { it.copy(name = info.name, kind = info.kind, lastIp = info.address.hostAddress ?: "", tcpPort = info.tcpPort, lastSeen = Engine.nowSecs()) }
            pluginsConnected(id)
        }
    }

    /** A paired device connected: tell it what it should know and ask what we want to know. */
    private fun pluginsConnected(id: String) {
        val d = device(id) ?: return
        battery.sendTo(id)
        clipboard.connected(id)
        if (settings.mprisControl && d.can("kdeconnect.mpris.request")) send(id, Packet.of("kdeconnect.mpris.request", "requestPlayerList" to true))
        if (settings.runCommands && d.can("kdeconnect.runcommand.request")) send(id, Packet.of("kdeconnect.runcommand.request", "requestCommandList" to true))
        if (d.can("kdeconnect.systemvolume.request")) send(id, Packet.of("kdeconnect.systemvolume.request", "requestSinks" to true))
        volume.connected(id)
        mediaPlugin.sendPlayerList(id)
        phone.connected(id)
        notifications.connected(id)
    }

    /** A packet from a paired device. */
    private fun dispatch(id: String, p: Packet, payload: Engine.Payload?) {
        val s = settings
        when (p.kind) {
            "kdeconnect.ping" -> ping(id, p)
            "kdeconnect.battery" -> battery.remote(id, p)
            "kdeconnect.clipboard", "kdeconnect.clipboard.connect" -> if (s.clipboardReceive && devices.get(id)?.enabled(com.vknxworks.linkctrl.data.Plugins.CLIPBOARD_RECEIVE) != false) clipboard.receive(p)
            "kdeconnect.share.request" -> if (s.shareReceive) share.receive(id, p, payload)
            "kdeconnect.findmyphone.request" -> if (s.findMyPhone) ring.ring(id)
            "kdeconnect.notification" -> if (s.notifReceive) notifications.fromDevice(id, p, payload)
            "kdeconnect.notification.request", "kdeconnect.notification.action", "kdeconnect.notification.reply" -> if (s.notifSend) notifications.request(id, p)
            "kdeconnect.mpris" -> remoteMedia(id, p, (payload as? Engine.Payload.Bytes)?.bytes)
            "kdeconnect.mpris.request" -> if (s.mprisExpose) mediaPlugin.request(id, p)
            "kdeconnect.runcommand" -> com.vknxworks.linkctrl.data.Commands.parse(p)?.let { commands.value = commands.value + (id to it) }
            "kdeconnect.systemvolume" -> sinks.value = sinks.value + (id to Sink.apply(sinks.value[id].orEmpty(), p))
            "kdeconnect.systemvolume.request" -> if (s.volumeExpose) volume.request(id, p)
            "kdeconnect.sms.request", "kdeconnect.sms.request_conversations", "kdeconnect.sms.request_conversation" -> if (s.sms) phone.smsRequest(id, p)
            "kdeconnect.telephony.request_mute" -> if (s.telephony) phone.muteRinger()
            "kdeconnect.contacts.request_all_uids_timestamps", "kdeconnect.contacts.request_vcards_by_uid" -> if (s.contacts) phone.contactsRequest(id, p)
            "kdeconnect.connectivity_report.request" -> if (s.connectivity) phone.connectivityReport(id)
        }
    }

    private fun remoteMedia(id: String, p: Packet, art: ByteArray?) {
        val (m, requests) = (media.value[id] ?: RemoteMedia()).apply(p, art, android.os.SystemClock.elapsedRealtime())
        media.value = media.value + (id to m)
        requests.forEach { send(id, it) }
    }

    private fun ping(id: String, p: Packet) {
        val name = nameOf(id)
        val text = p.str("message")?.takeIf { it.isNotEmpty() } ?: context.getString(R.string.ping_default)
        notifier.post(
            "ping-$id",
            notifier.builder(Notifier.CH_EVENTS).setContentTitle(name).setContentText(text).setContentIntent(notifier.openApp(id)).setAutoCancel(true).build(),
        )
        toast(context.getString(R.string.ping_from, name))
    }

    // ---------------------------------------------------------------- what the screens do

    fun requestPair(id: String) {
        val key = engine?.requestPair(id)
        setDev(id) { it.copy(pair = PairState.REQUESTED, key = key) }
    }

    fun acceptPair(id: String) {
        notifier.cancel("pair-$id")
        if (pairPrompt.value == id) pairPrompt.value = null
        engine?.acceptPair(id)
    }

    fun rejectPair(id: String) {
        notifier.cancel("pair-$id")
        if (pairPrompt.value == id) pairPrompt.value = null
        engine?.cancelPair(id)
        setDev(id) { it.copy(pair = PairState.NOT_PAIRED, key = null) }
    }

    /** Forgets a device; it's told when it's connected. Works for devices that aren't connected too. */
    fun unpair(id: String) {
        val e = engine
        if (e != null) {
            e.unpair(id)
        } else {
            devices.remove(id)
            devs.value = devs.value.filter { it.id != id }
        }
    }

    fun setPluginEnabled(id: String, plugin: String, on: Boolean) {
        devices.update(id) { k -> k.copy(disabled = if (on) k.disabled - plugin else (k.disabled + plugin).distinct()) }
    }

    fun ping(id: String, message: String?): Boolean {
        val ok = send(id, if (message.isNullOrBlank()) Packet.of("kdeconnect.ping") else Packet.of("kdeconnect.ping", "message" to message))
        if (ok) toast(context.getString(R.string.ping_sent))
        return ok
    }

    fun ringRemote(id: String) {
        if (send(id, Packet.of("kdeconnect.findmyphone.request"))) toast(context.getString(R.string.ringing_name, nameOf(id)))
    }

    /** Sends text or a link: a link goes as a link (the other side opens it), anything else as text. */
    fun sendText(id: String, text: String): Boolean {
        val (k, v) = Plugins.shareBody(text) ?: return false
        val ok = send(id, Packet.of("kdeconnect.share.request", k to v))
        if (ok) toast(context.getString(R.string.sent_to, nameOf(id)))
        return ok
    }

    /** Sends files (content URIs another app or the picker gave). */
    fun sendFiles(id: String, uris: List<Uri>) {
        val e = engine ?: return
        if (uris.isEmpty()) return
        val sources = uris.map { UriSource(context.contentResolver, it) }
        LinkService.transferStarted(context)
        e.shareFiles(id, sources)
        val name = nameOf(id)
        toast(if (uris.size == 1) context.getString(R.string.sending_one, name) else context.getString(R.string.sending_n, uris.size, name))
    }

    fun cancelTransfer(id: String) {
        engine?.cancelTransfer(id)
    }

    fun refreshRemote(id: String) {
        send(id, Packet.of("kdeconnect.mpris.request", "requestPlayerList" to true))
        media.value[id]?.current?.takeIf { it.isNotEmpty() }?.let { send(id, Packet.of("kdeconnect.mpris.request", "player" to it, "requestNowPlaying" to true, "requestVolume" to true)) }
    }

    fun mediaAction(id: String, action: String) {
        val pl = media.value[id]?.current?.takeIf { it.isNotEmpty() } ?: return
        send(id, Packet.of("kdeconnect.mpris.request", "player" to pl, "action" to action))
    }

    fun mediaSeek(id: String, ms: Long) {
        val m = media.value[id] ?: return
        val pl = m.current.takeIf { it.isNotEmpty() } ?: return
        send(id, Packet.of("kdeconnect.mpris.request", "player" to pl, "SetPosition" to ms))
        val p = m.state[pl] ?: return
        media.value = media.value + (id to m.copy(state = m.state + (pl to p.copy(pos = ms, posAt = android.os.SystemClock.elapsedRealtime()))))
    }

    fun mediaVolume(id: String, v: Long) {
        val m = media.value[id] ?: return
        val pl = m.current.takeIf { it.isNotEmpty() } ?: return
        send(id, Packet.of("kdeconnect.mpris.request", "player" to pl, "setVolume" to v))
        val p = m.state[pl] ?: return
        media.value = media.value + (id to m.copy(state = m.state + (pl to p.copy(volume = v))))
    }

    fun choosePlayer(id: String, player: String) {
        val m = media.value[id] ?: RemoteMedia()
        media.value = media.value + (id to m.copy(current = player))
        send(id, Packet.of("kdeconnect.mpris.request", "player" to player, "requestNowPlaying" to true, "requestVolume" to true))
    }

    fun runCommand(id: String, c: RemoteCommand) {
        if (send(id, Packet.of("kdeconnect.runcommand.request", "key" to c.key))) toast(context.getString(R.string.running_command, c.name))
    }

    fun setupCommands(id: String) {
        if (send(id, Packet.of("kdeconnect.runcommand.request", "setup" to true))) toast(context.getString(R.string.commands_setup_opened))
    }

    fun refreshCommands(id: String) = send(id, Packet.of("kdeconnect.runcommand.request", "requestCommandList" to true))

    fun setSinkVolume(id: String, name: String, v: Long) {
        send(id, Packet.of("kdeconnect.systemvolume.request", "name" to name, "volume" to v))
        sinks.value = sinks.value + (id to sinks.value[id].orEmpty().map { if (it.name == name) it.copy(volume = v) else it })
    }

    fun setSinkMuted(id: String, name: String, muted: Boolean) {
        send(id, Packet.of("kdeconnect.systemvolume.request", "name" to name, "muted" to muted))
        sinks.value = sinks.value + (id to sinks.value[id].orEmpty().map { if (it.name == name) it.copy(muted = muted) else it })
    }

    fun setSinkDefault(id: String, name: String) {
        send(id, Packet.of("kdeconnect.systemvolume.request", "name" to name, "enabled" to true))
        sinks.value = sinks.value + (id to sinks.value[id].orEmpty().map { it.copy(enabled = it.name == name) })
    }

    fun refreshSinks(id: String) = send(id, Packet.of("kdeconnect.systemvolume.request", "requestSinks" to true))

    /** Touchpad, keyboard and presenter. */
    fun mousepad(id: String, vararg pairs: Pair<String, Any?>) = send(id, Packet.of("kdeconnect.mousepad.request", *pairs))
    fun presenter(id: String, vararg pairs: Pair<String, Any?>) = send(id, Packet.of("kdeconnect.presenter", *pairs))

    fun addAddress(ip: String) {
        scope.launch { settingsRepo.update { s -> if (ip in s.customDevices) s else s.copy(customDevices = s.customDevices + ip) } }
        announceTo(ip)
        toast(context.getString(R.string.announced_to, ip))
    }

    /** "Forgot PIN?": forget the paired devices too (what the lock protects). False when something stayed. */
    fun forgetDevices(): Boolean {
        for (d in devices.list.value) unpair(d.id)
        val gone = data.forget()
        devs.value = devs.value.filter { !it.paired }
        return gone
    }

    private companion object {
        const val UNREADABLE = "unreadable"
        val RETRIES = listOf(1_000L, 4_000L, 15_000L, 60_000L, 300_000L, 1_800_000L)
    }

    fun localAddresses(): List<String> = engine?.localAddresses().orEmpty()

    /** Wi-Fi and Ethernet networks' IPv4 addresses (from Android, which apps may ask; not the mobile network). */
    private fun localNetworks(): List<Pair<java.net.Inet4Address, Int>> = runCatching {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        cm.allNetworks.filter { n ->
            cm.getNetworkCapabilities(n)?.let { c ->
                c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
            } == true
        }.flatMap { n -> cm.getLinkProperties(n)?.linkAddresses.orEmpty().mapNotNull { la -> (la.address as? java.net.Inet4Address)?.let { it to la.prefixLength } } }
    }.getOrDefault(emptyList())
}

/** A file another app shared (or the picker gave), read through its content URI. */
class UriSource(private val resolver: ContentResolver, private val uri: Uri) : Engine.Source {
    private val meta: Pair<String, Long> by lazy {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var size = -1L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        if (size < 0) size = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
        name to size
    }
    override val name: String get() = meta.first
    override val size: Long get() = meta.second
    override fun open() = resolver.openInputStream(uri) ?: throw java.io.FileNotFoundException(uri.toString())
}
