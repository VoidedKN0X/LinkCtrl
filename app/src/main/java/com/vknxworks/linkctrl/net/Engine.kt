package com.vknxworks.linkctrl.net

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlinx.serialization.json.JsonObject

/**
 * The KDE Connect engine (protocol version 8), in plain Kotlin on threads (no Android here, so it runs in
 * unit tests too):
 * - discovery: identity packets over UDP (port 1716) to the network's broadcast addresses and to addresses
 *   you added; a device that hears one opens a TCP connection to the announcer's port (1716–1764);
 * - links: the opener sends a short identity line, the connection turns into TLS (the opener is the TLS
 *   server), then both send their full identity inside TLS;
 * - pairing: kdeconnect.pair with a timestamp, the 8-character verification key on both screens, and the
 *   peer's certificate pinned once paired;
 * - payloads (files, icons, album art): the sender listens on a port from 1739–1764 and names it in the
 *   packet; the receiver connects with TLS and reads the bytes.
 *
 * Everything that isn't the network happens in the app: paired devices' packets come out as [Event.Received].
 */
class Engine(
    val identity: Identity,
    config: Config,
    trusted: Map<String, ByteArray>,
    private val downloads: Downloads,
    private val listener: (Event) -> Unit,
) {
    data class Config(
        val name: String,
        /** phone, tablet, desktop, laptop or tv. */
        val kind: String,
        val bind: InetAddress = InetAddress.getByName("0.0.0.0"),
        /** The UDP port we listen on for announcements (1716). */
        val udpPort: Int = 1716,
        /** The UDP port others listen on (1716; test instances talk to each other on their own ports). */
        val peerUdpPort: Int = 1716,
        val tcpPorts: IntRange = 1716..1764,
        val payloadPorts: IntRange = 1739..1764,
        /** Announce to the broadcast addresses of the phone's networks. */
        val broadcast: Boolean = true,
        /** Announce to these addresses too (devices added by address, paired devices' last address). */
        val targets: List<InetAddress> = emptyList(),
        val incoming: List<String> = emptyList(),
        val outgoing: List<String> = emptyList(),
        /** Test instances: accept announcements from 127.0.0.1 (real ones ignore loopback, as KDE Connect). */
        val allowLoopback: Boolean = false,
        /** Tests through port forwarding (the emulator): the local port to reach the other side's payload port. */
        val payloadPortMap: (Int) -> Int = { it },
    )

    data class DeviceInfo(
        val id: String,
        val name: String,
        val kind: String,
        val protocol: Int,
        val incoming: List<String>,
        val outgoing: List<String>,
        val cert: ByteArray,
        val address: InetAddress,
        /** The TCP port it listens on (from its announcement), for reconnecting by address. */
        val tcpPort: Int,
    ) {
        /** The device takes packets of this type (it lists it as incoming). */
        fun accepts(kind: String) = kind in incoming
    }

    enum class PairState { NOT_PAIRED, REQUESTED, REQUESTED_BY_PEER, PAIRED }
    enum class PairFailure { DECLINED, CANCELLED, TIMED_OUT, CLOCK_SKEW, UNREACHABLE }

    /** What a file is: its name, size, and a way to read it (a content URI on the phone, a file in tests). */
    interface Source {
        val name: String
        val size: Long
        val lastModified: Long? get() = null
        fun open(): InputStream
    }

    class BytesSource(override val name: String, private val bytes: ByteArray) : Source {
        override val size get() = bytes.size.toLong()
        override fun open(): InputStream = bytes.inputStream()
    }

    /** Where received files go (Downloads/LinkCtrl through MediaStore on the phone, a folder in tests). */
    fun interface Downloads {
        fun create(name: String, size: Long, lastModified: Long?): Download
    }

    interface Download {
        val out: OutputStream
        /** Done: makes the file visible and says where it is (a URI or a path). */
        fun commit(): String
        /** Failed or cancelled: takes the partial file away. */
        fun abort()
    }

    sealed class Payload {
        class Bytes(val bytes: ByteArray) : Payload()
        /** A file that was saved: where it is. */
        class Saved(val location: String) : Payload()
    }

    enum class TransferState { RUNNING, DONE, FAILED, CANCELLED }

    data class Transfer(
        val id: String,
        val device: String,
        val incoming: Boolean,
        val name: String,
        val size: Long,
        val done: Long,
        val state: TransferState,
        val location: String? = null,
        /** This file is number [index] (from 1) of [count] in the batch. */
        val index: Int = 1,
        val count: Int = 1,
        val error: String? = null,
    )

    sealed class Event {
        /** The TCP listener: the port, or null when no port was free. */
        data class Listening(val port: Int?) : Event()
        data class Connected(val info: DeviceInfo, val state: PairState) : Event()
        data class Disconnected(val id: String) : Event()
        /** Someone wants to pair; show [key] and ask. */
        data class PairRequest(val id: String, val key: String) : Event()
        data class Paired(val info: DeviceInfo) : Event()
        data class PairFailed(val id: String, val reason: PairFailure) : Event()
        data class Unpaired(val id: String) : Event()
        /** A packet from a paired device, with its payload when it came with one. */
        class Received(val id: String, val packet: Packet, val payload: Payload?) : Event()
        data class Progress(val transfer: Transfer) : Event()
        /** A device showed a different certificate than the one pinned when pairing. */
        data class CertificateMismatch(val id: String) : Event()
    }

    private class Link(val socket: SSLSocket, private val pool: ExecutorService) : Closeable {
        private val queue = LinkedBlockingQueue<ByteArray>()
        val closed = AtomicBoolean(false)
        private val out = socket.outputStream

        fun start() {
            pool.execute {
                try {
                    while (!closed.get()) {
                        val b = queue.poll(30, TimeUnit.SECONDS) ?: continue
                        if (b.isEmpty()) break
                        out.write(b)
                        out.flush()
                    }
                } catch (_: Exception) {
                }
                close()
            }
        }

        fun send(b: ByteArray): Boolean = !closed.get() && queue.offer(b)
        override fun close() {
            if (closed.compareAndSet(false, true)) {
                queue.offer(ByteArray(0))
                runCatching { socket.close() }
            }
        }
    }

    private class Peer(
        val info: DeviceInfo,
        val link: Link,
        val linkId: Long,
        val openedByMe: Boolean,
        val since: Long,
        var pair: PairState,
        var pairTs: Long,
        var pairGen: Long,
    )

    @Volatile var config: Config = config
        private set
    private val lock = Any()
    private val peers = HashMap<String, Peer>()
    private val trusted = HashMap(trusted)
    private val pool: ExecutorService = Executors.newCachedThreadPool { r -> Thread(r, "linkctrl-net").apply { isDaemon = true } }
    private val timer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "linkctrl-timer").apply { isDaemon = true } }
    private val next = AtomicLong(1)
    private val recent = HashMap<String, Long>()
    private val cancels = ConcurrentHashMap<String, Cancel>()
    private val ssl: SSLContext = Tls.context(identity)
    @Volatile private var udp: DatagramSocket? = null
    @Volatile private var server: ServerSocket? = null
    @Volatile var tcpPort: Int = 0
        private set
    @Volatile private var running = false

    private class Cancel {
        val flag = AtomicBoolean(false)
        @Volatile var socket: Socket? = null
        fun cancel() {
            flag.set(true)
            runCatching { socket?.close() }
        }
    }

    val deviceId: String get() = identity.deviceId

    private fun dbg(m: String) {
        if (System.getProperty("linkctrl.debug") != null) System.err.println("[${config.name}] $m")
    }

    private fun emit(e: Event) {
        dbg("emit $e")
        try {
            listener(e)
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------- start and stop

    /** Starts listening and announcing (in the background; [Event.Listening] says how it went). */
    fun start() {
        running = true
        pool.execute { startListening() }
    }

    /** New name, capabilities or announce targets. Connected devices get the new identity when they next connect. */
    fun setConfig(c: Config) {
        config = c
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        runCatching { udp?.close() }
        val all = synchronized(lock) { peers.values.toList().also { peers.clear() } }
        all.forEach { it.link.close() }
        cancels.values.forEach { it.cancel() }
        pool.shutdownNow()
        timer.shutdownNow()
    }

    private fun startListening() {
        val c = config
        var ss: ServerSocket? = null
        for (port in c.tcpPorts) {
            ss = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(c.bind, port)) } }.getOrNull()
            if (ss != null) break
        }
        if (ss == null) {
            emit(Event.Listening(null))
            return
        }
        server = ss
        tcpPort = ss.localPort
        emit(Event.Listening(tcpPort))
        pool.execute {
            while (running && !ss.isClosed) {
                val tcp = runCatching { ss.accept() }.getOrNull() ?: continue
                if (rateLimited("tcp:" + tcp.inetAddress.hostAddress)) {
                    runCatching { tcp.close() }
                    continue
                }
                pool.execute { accept(tcp) }
            }
        }
        val sock = runCatching {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(c.bind, c.udpPort))
            }
        }.getOrNull()
        if (sock != null) {
            udp = sock
            pool.execute { receiveUdp(sock) }
        }
        announce()
    }

    // ---------------------------------------------------------------- discovery

    private fun receiveUdp(sock: DatagramSocket) {
        val buf = ByteArray(65536)
        while (running && !sock.isClosed) {
            val dp = DatagramPacket(buf, buf.size)
            try {
                sock.receive(dp)
            } catch (_: Exception) {
                if (sock.isClosed) return
                continue
            }
            val src = dp.address
            if (src.isLoopbackAddress && !config.allowLoopback) continue
            val p = Packet.parse(String(dp.data, dp.offset, dp.length, Charsets.UTF_8)) ?: continue
            if (p.kind != Packet.IDENTITY) continue
            val id = p.string("deviceId")
            if (id == deviceId || !Packet.validDeviceId(id)) continue
            val port = p.int("tcpPort")?.takeIf { it in 1..65535 }?.toInt() ?: continue
            val protocol = p.int("protocolVersion")?.toInt() ?: 0
            dbg("udp from $src id=$id")
            if (rateLimited("udp:" + src.hostAddress)) continue
            pool.execute { connectOut(src, port, id, protocol) }
        }
    }

    /**
     * The phone's IPv4 addresses with their prefix length, on its local networks (not loopback, not the mobile
     * network). Android sets this from its network callbacks; without it, the network interfaces are asked.
     */
    @Volatile var networks: (() -> List<Pair<Inet4Address, Int>>)? = null

    private fun localNets(): List<Pair<Inet4Address, Int>> = networks?.invoke() ?: runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { i ->
            i.isUp && !i.isLoopback && listOf("rmnet", "wwan", "ccmni", "qmimux", "v4-rmnet", "dummy").none { i.name.startsWith(it) }
        }.flatMap { i -> i.interfaceAddresses.mapNotNull { a -> (a.address as? Inet4Address)?.let { it to a.networkPrefixLength.toInt() } } }
    }.getOrDefault(emptyList())

    /** The broadcast addresses of the phone's local networks (10.0.0.255 for 10.0.0.20/24). */
    fun broadcastAddresses(): List<InetAddress> = localNets().mapNotNull { (a, prefix) ->
        if (prefix !in 1..30) return@mapNotNull null
        val ip = a.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
        val mask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
        val b = ip or (mask.inv() and 0xffffffffL)
        InetAddress.getByAddress(byteArrayOf((b shr 24).toByte(), (b shr 16).toByte(), (b shr 8).toByte(), b.toByte()))
    }

    /** This phone's IPv4 addresses on its local networks. */
    fun localAddresses(): List<String> = localNets().mapNotNull { it.first.hostAddress }.distinct()

    /** Announces this device to everyone (or only to [only]): after a network change, or a pull to refresh. */
    fun announce(only: InetAddress? = null) {
        if (!running) return
        pool.execute {
            if (tcpPort == 0) return@execute
            val c = config
            val line = discoveryPacket().toLine()
            val to = LinkedHashSet<InetAddress>()
            if (only != null) {
                to += only
            } else {
                if (c.broadcast) {
                    to += InetAddress.getByName("255.255.255.255")
                    to += broadcastAddresses()
                }
                to += c.targets
            }
            val sock = udp ?: runCatching { DatagramSocket(InetSocketAddress(c.bind, 0)).apply { broadcast = true } }.getOrNull() ?: return@execute
            for (ip in to) {
                runCatching { sock.send(DatagramPacket(line, line.size, ip, c.peerUdpPort)) }
            }
            if (sock !== udp) sock.close()
        }
    }

    /** Connects to a device heard of another way (mDNS): its address, TCP port and ID. */
    fun discovered(ip: InetAddress, port: Int, id: String, protocol: Int) {
        if (running) pool.execute { connectOut(ip, port, id, protocol) }
    }

    /** True when a connection to [key] (a device ID or address) was tried in the last 500 ms. */
    private fun rateLimited(key: String): Boolean = synchronized(recent) {
        val now = System.nanoTime()
        recent.entries.removeIf { now - it.value > 500_000_000L }
        if (key in recent || recent.size > 1024) return true
        recent[key] = now
        false
    }

    // ---------------------------------------------------------------- packets we send about ourselves

    private fun identityBody(extra: Map<String, Any?> = emptyMap()): JsonObject {
        val c = config
        return Packet.obj(
            "deviceId" to deviceId,
            "deviceName" to c.name,
            "deviceType" to c.kind,
            "protocolVersion" to Packet.PROTOCOL_VERSION,
            "tcpPort" to tcpPort,
            *extra.toList().toTypedArray(),
        )
    }

    /** Our identity inside TLS. */
    internal fun identityPacket() = Packet(Packet.IDENTITY, identityBody(mapOf("incomingCapabilities" to config.incoming, "outgoingCapabilities" to config.outgoing)))

    /** The announcement: who we are and where to connect. */
    internal fun discoveryPacket() = Packet(Packet.IDENTITY, identityBody())

    /** What the opener of a connection sends before TLS: our ID, and which device we mean to reach. */
    internal fun connectionPacket(target: String) = Packet(Packet.IDENTITY, identityBody(mapOf("targetDeviceId" to target, "targetProtocolVersion" to Packet.PROTOCOL_VERSION)))

    // ---------------------------------------------------------------- links

    private fun keepalive(s: Socket) {
        runCatching {
            s.keepAlive = true
            s.tcpNoDelay = true
        }
    }

    /** Reads one line of at most [max] bytes (without the newline). Null at the end or when too long. */
    private fun readLine(input: InputStream, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\n'.code) return out.toByteArray()
            out.write(b)
            if (out.size() > max) return null
        }
    }

    /** We heard of a device (UDP or mDNS): connect to it, unless we're already linked. */
    private fun connectOut(ip: InetAddress, port: Int, id: String, protocol: Int) {
        if (protocol < Packet.PROTOCOL_VERSION || !Packet.validDeviceId(id) || id == deviceId) return
        if (connected(id) || rateLimited(id)) return
        dbg("connect out $ip:$port")
        val tcp = Socket()
        try {
            tcp.connect(InetSocketAddress(ip, port), 5000)
        } catch (_: Exception) {
            runCatching { tcp.close() }
            // Couldn't reach it: ask it to connect to us instead (as KDE Connect does).
            if (ip is Inet4Address) announce(ip)
            return
        }
        keepalive(tcp)
        val s = try {
            tcp.soTimeout = HANDSHAKE_MS
            tcp.getOutputStream().apply { write(connectionPacket(id).toLine()); flush() }
            Tls.wrap(ssl, tcp, server = true, HANDSHAKE_MS)
        } catch (_: Exception) {
            runCatching { tcp.close() }
            return
        }
        finish(s, ip, id, port, openedByMe = true)
    }

    /** Someone connected to our TCP port: read its identity line, then TLS as the client. */
    private fun accept(tcp: Socket) {
        keepalive(tcp)
        try {
            tcp.soTimeout = HANDSHAKE_MS
            val raw = tcp.getInputStream()
            val line = readLine(raw, MAX_IDENTITY) ?: throw IllegalStateException()
            val p = Packet.parse(line) ?: throw IllegalStateException()
            if (p.kind != Packet.IDENTITY) throw IllegalStateException()
            val id = p.string("deviceId")
            if (!Packet.validDeviceId(id) || id == deviceId) throw IllegalStateException()
            val target = p.str("targetDeviceId")
            if (!target.isNullOrEmpty() && target != deviceId) throw IllegalStateException()
            if ((p.int("protocolVersion") ?: 0) < Packet.PROTOCOL_VERSION) throw IllegalStateException()
            val port = p.int("tcpPort")?.takeIf { it in 1..65535 }?.toInt() ?: 1716
            // Nothing may follow the identity line before TLS starts.
            if (raw.available() > 0) throw IllegalStateException()
            val s = Tls.wrap(ssl, tcp, server = false, HANDSHAKE_MS)
            finish(s, tcp.inetAddress, id, port, openedByMe = false)
        } catch (e: Exception) {
            if (System.getProperty("linkctrl.debug") != null) e.printStackTrace()
            runCatching { tcp.close() }
        }
    }

    /** Both sides send their identity inside TLS; then the checks, and the link runs until it closes. */
    private fun finish(s: SSLSocket, address: InetAddress, id: String, port: Int, openedByMe: Boolean) {
        try {
            val cert = Tls.peerCert(s) ?: return s.close()
            // The certificate must be the claimed device's (KDE Connect puts the ID in its common name).
            if (Der.commonName(cert) != id) return s.close()
            val pinned = trustedCert(id)
            if (pinned != null && !pinned.contentEquals(cert)) {
                emit(Event.CertificateMismatch(id))
                return s.close()
            }
            val input = BufferedInputStream(s.inputStream)
            s.outputStream.apply { write(identityPacket().toLine()); flush() }
            dbg("tls ok with $id, sent identity")
            val p = Packet.parse(readLine(input, MAX_IDENTITY) ?: return s.close()) ?: return s.close()
            dbg("got identity $p")
            if (p.kind != Packet.IDENTITY || p.string("deviceId") != id || (p.int("protocolVersion") ?: 0) < Packet.PROTOCOL_VERSION) return s.close()
            val name = Packet.filterName(p.string("deviceName"))
            if (name.isEmpty()) return s.close()
            val info = DeviceInfo(
                id = id,
                name = name,
                kind = p.str("deviceType") ?: "unknown",
                protocol = (p.int("protocolVersion") ?: 8).toInt(),
                incoming = p.strings("incomingCapabilities"),
                outgoing = p.strings("outgoingCapabilities"),
                cert = cert,
                address = address,
                tcpPort = p.int("tcpPort")?.takeIf { it in 1..65535 }?.toInt() ?: port,
            )
            s.soTimeout = 0
            val link = Link(s, pool)
            val linkId = next.getAndIncrement()
            if (!register(info, link, linkId, openedByMe)) return s.close()
            link.start()
            while (running) {
                val line = readLine(input, MAX_PACKET) ?: break
                val packet = Packet.parse(line) ?: continue
                incoming(id, packet)
            }
            link.close()
            unregister(id, linkId)
        } catch (e: Exception) {
            if (System.getProperty("linkctrl.debug") != null) e.printStackTrace()
            runCatching { s.close() }
        }
    }

    /** A link finished its handshake. False when it should be closed (an older link wins). */
    private fun register(info: DeviceInfo, link: Link, linkId: Long, openedByMe: Boolean): Boolean {
        val paired = isTrusted(info.id)
        val state = if (paired) PairState.PAIRED else PairState.NOT_PAIRED
        val replaced: Link?
        synchronized(lock) {
            val old = peers[info.id]
            if (old != null && System.nanoTime() - old.since < 3_000_000_000L && !old.link.closed.get()) {
                // Two links at once (both sides heard each other): both ends keep the one opened by the device
                // with the smaller ID, so they agree. Otherwise the newer link wins.
                val meSmaller = deviceId < info.id
                if (old.openedByMe == meSmaller) return false
            }
            var pair = old?.pair ?: state
            pair = if (paired) PairState.PAIRED else if (pair == PairState.PAIRED) PairState.NOT_PAIRED else pair
            peers[info.id] = Peer(info, link, linkId, openedByMe, System.nanoTime(), pair, old?.pairTs ?: 0, old?.pairGen ?: 0)
            replaced = old?.link
        }
        replaced?.close()
        emit(Event.Connected(info, state))
        return true
    }

    private fun unregister(id: String, linkId: Long) {
        val gone = synchronized(lock) {
            if (peers[id]?.linkId == linkId) {
                peers.remove(id)
                true
            } else {
                false
            }
        }
        if (gone) emit(Event.Disconnected(id))
    }

    fun connected(id: String): Boolean = synchronized(lock) { peers[id]?.link?.closed?.get() == false }
    fun info(id: String): DeviceInfo? = synchronized(lock) { peers[id]?.info }
    fun connectedIds(): List<String> = synchronized(lock) { peers.filterValues { !it.link.closed.get() }.keys.toList() }

    fun isTrusted(id: String): Boolean = synchronized(lock) { id in trusted }
    private fun trustedCert(id: String): ByteArray? = synchronized(lock) { trusted[id] }

    fun pairState(id: String): PairState = synchronized(lock) {
        peers[id]?.pair ?: if (id in trusted) PairState.PAIRED else PairState.NOT_PAIRED
    }

    /** Sends a packet over the device's link. False when it isn't connected. */
    fun sendRaw(id: String, p: Packet): Boolean {
        val link = synchronized(lock) { peers[id]?.link } ?: return false
        return link.send(p.toLine())
    }

    /** Sends a packet to a paired device (only paired devices get anything but pairing packets). */
    fun send(id: String, p: Packet): Boolean = isTrusted(id) && sendRaw(id, p)

    /** Sends to every connected paired device that takes this kind of packet. */
    fun sendAll(p: Packet) {
        for (id in connectedIds()) if (info(id)?.accepts(p.kind) == true) send(id, p)
    }

    // ---------------------------------------------------------------- pairing

    fun verificationKey(id: String): String? {
        val (cert, ts) = synchronized(lock) {
            val p = peers[id] ?: return null
            if (p.pair != PairState.REQUESTED && p.pair != PairState.REQUESTED_BY_PEER) return null
            p.info.cert to p.pairTs
        }
        return Tls.verificationKey(identity.certDer, cert, ts)
    }

    private fun setPair(id: String, state: PairState, ts: Long? = null): Long? = synchronized(lock) {
        val p = peers[id] ?: return null
        p.pair = state
        if (ts != null) p.pairTs = ts
        p.pairGen++
        p.pairGen
    }

    private fun pairTimer(id: String, generation: Long) {
        runCatching {
            timer.schedule({
                val expired = synchronized(lock) {
                    val waiting = peers[id]?.let { it.pairGen == generation && (it.pair == PairState.REQUESTED || it.pair == PairState.REQUESTED_BY_PEER) } == true
                    if (waiting) {
                        setPair(id, PairState.NOT_PAIRED)
                        sendRaw(id, Packet.of(Packet.PAIR, "pair" to false))
                    }
                    waiting
                }
                if (expired) emit(Event.PairFailed(id, PairFailure.TIMED_OUT))
            }, PAIR_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** Asks the device to pair: returns the verification key. The answer comes as Paired or PairFailed. */
    fun requestPair(id: String): String? {
        when (pairState(id)) {
            PairState.PAIRED -> return null
            PairState.REQUESTED_BY_PEER -> {
                acceptPair(id)
                return null
            }
            else -> {}
        }
        val ts = nowSecs()
        val g = setPair(id, PairState.REQUESTED, ts)
        if (g == null) {
            emit(Event.PairFailed(id, PairFailure.UNREACHABLE))
            return null
        }
        if (!sendRaw(id, Packet.of(Packet.PAIR, "pair" to true, "timestamp" to ts))) {
            setPair(id, PairState.NOT_PAIRED)
            emit(Event.PairFailed(id, PairFailure.UNREACHABLE))
            return null
        }
        pairTimer(id, g)
        return verificationKey(id)
    }

    // The answers below change our own state and send the packet as one step (sending only puts it in the link's
    // queue): the other device can react the moment it arrives, and must then find the new state here.

    fun acceptPair(id: String): Boolean {
        synchronized(lock) {
            if (pairState(id) != PairState.REQUESTED_BY_PEER) return false
            val info = if (sendRaw(id, Packet.of(Packet.PAIR, "pair" to true))) trust(id) else null
            if (info == null) setPair(id, PairState.NOT_PAIRED)
            // Still inside the step, so that nothing the device sends is passed on before Paired (the listener only queues it).
            emit(if (info != null) Event.Paired(info) else Event.PairFailed(id, PairFailure.UNREACHABLE))
            return info != null
        }
    }

    /** Declines a request, or stops waiting for an answer to ours. */
    fun cancelPair(id: String) {
        synchronized(lock) {
            val s = pairState(id)
            if (s == PairState.REQUESTED || s == PairState.REQUESTED_BY_PEER) {
                setPair(id, PairState.NOT_PAIRED)
                sendRaw(id, Packet.of(Packet.PAIR, "pair" to false))
            }
        }
    }

    /** Forgets the device (and tells it, when it's connected). */
    fun unpair(id: String) {
        synchronized(lock) {
            trusted.remove(id)
            setPair(id, PairState.NOT_PAIRED)
            sendRaw(id, Packet.of(Packet.PAIR, "pair" to false))
        }
        emit(Event.Unpaired(id))
    }

    /** Marks the connected device as paired and keeps its certificate. */
    private fun trust(id: String): DeviceInfo? = synchronized(lock) {
        val info = peers[id]?.info ?: return null
        setPair(id, PairState.PAIRED)
        trusted[id] = info.cert
        info
    }

    private fun pairPacket(id: String, p: Packet) {
        val events = mutableListOf<Event>()
        synchronized(lock) { pairPacket(id, p, events) }
        events.forEach(::emit)
    }

    /** Works out what a pairing packet changes, with the lock held; what there is to tell goes into [events]. */
    private fun pairPacket(id: String, p: Packet, events: MutableList<Event>) {
        val state = pairState(id)
        if (p.bool("pair")) {
            when (state) {
                PairState.REQUESTED -> trust(id)?.let { events += Event.Paired(it) }
                PairState.REQUESTED_BY_PEER -> {}
                PairState.PAIRED, PairState.NOT_PAIRED -> {
                    // Accepts carry no timestamp; a request while paired means the other side forgot us.
                    if (state == PairState.PAIRED) {
                        if (!p.has("timestamp")) return
                        trusted.remove(id)
                        events += Event.Unpaired(id)
                    }
                    val ts = p.int("timestamp") ?: return
                    if (kotlin.math.abs(ts - nowSecs()) > PAIR_CLOCK_SKEW) {
                        setPair(id, PairState.NOT_PAIRED)
                        events += Event.PairFailed(id, PairFailure.CLOCK_SKEW)
                        return
                    }
                    val g = setPair(id, PairState.REQUESTED_BY_PEER, ts) ?: return
                    pairTimer(id, g)
                    events += Event.PairRequest(id, verificationKey(id) ?: "")
                }
            }
        } else {
            if (state != PairState.NOT_PAIRED) setPair(id, PairState.NOT_PAIRED)
            when (state) {
                PairState.NOT_PAIRED -> {}
                PairState.REQUESTED -> events += Event.PairFailed(id, PairFailure.DECLINED)
                PairState.REQUESTED_BY_PEER -> events += Event.PairFailed(id, PairFailure.CANCELLED)
                PairState.PAIRED -> {
                    trusted.remove(id)
                    events += Event.Unpaired(id)
                }
            }
        }
    }

    /** A packet arrived on a link. */
    private fun incoming(id: String, p: Packet) {
        if (p.kind == Packet.PAIR) return pairPacket(id, p)
        if (p.kind == Packet.IDENTITY) return
        if (!isTrusted(id)) {
            // As KDE Connect: tell a device that thinks it's paired with us that it isn't.
            sendRaw(id, Packet.of(Packet.PAIR, "pair" to false))
            return
        }
        if (p.payloadPort != null) {
            pool.execute { receivePayload(id, p) }
        } else {
            emit(Event.Received(id, p, null))
        }
    }

    // ---------------------------------------------------------------- payloads

    private fun connectPayload(device: String, port: Int): SSLSocket {
        val info = info(device) ?: error("not connected")
        val tcp = Socket()
        tcp.connect(InetSocketAddress(info.address, config.payloadPortMap(port)), 10_000)
        keepalive(tcp)
        val s = Tls.wrap(ssl, tcp, server = false)
        val cert = Tls.peerCert(s)
        if (cert == null || !cert.contentEquals(trustedCert(device))) {
            s.close()
            error("the sender's certificate isn't the paired one")
        }
        s.soTimeout = 60_000
        return s
    }

    /** A packet with a payload from a paired device: fetch the payload, then hand both over. */
    private fun receivePayload(device: String, p: Packet) {
        val port = p.payloadPort ?: return
        val size = p.payloadSize ?: -1
        if (p.kind == SHARE) return downloadFile(device, port, p, size)
        if (size > MAX_IN_MEMORY) return emit(Event.Received(device, p, null))
        val bytes = runCatching {
            connectPayload(device, port).use { s ->
                val limit = if (size >= 0) size else MAX_IN_MEMORY
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                val input = s.inputStream
                while (out.size() < limit) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), limit - out.size()).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray().takeIf { size < 0 || it.size.toLong() == size }
            }
        }.getOrNull()
        emit(Event.Received(device, p, bytes?.let { Payload.Bytes(it) }))
    }

    private fun downloadFile(device: String, port: Int, p: Packet, size: Long) {
        val name = p.str("filename")?.substringAfterLast('/')?.substringAfterLast('\\') ?: "file"
        val id = "in-${next.getAndIncrement()}"
        val count = (p.int("numberOfFiles") ?: 1).coerceAtLeast(1).toInt()
        var t = Transfer(id, device, true, name, size, 0, TransferState.RUNNING, count = count)
        emit(Event.Progress(t))
        val cancel = Cancel()
        cancels[id] = cancel
        var dl: Download? = null
        try {
            val s = connectPayload(device, port)
            cancel.socket = s
            s.use {
                val d = downloads.create(name, size, p.int("lastModified"))
                dl = d
                val input = s.inputStream
                val buf = ByteArray(64 * 1024)
                var last = System.nanoTime()
                var done = 0L
                while (size < 0 || done < size) {
                    if (cancel.flag.get()) throw CancelledException()
                    val n = input.read(buf)
                    if (n < 0) break
                    d.out.write(buf, 0, n)
                    done += n
                    if (System.nanoTime() - last > 250_000_000L) {
                        last = System.nanoTime()
                        t = t.copy(done = done)
                        emit(Event.Progress(t))
                    }
                }
                d.out.flush()
                d.out.close()
                if (cancel.flag.get()) throw CancelledException()
                if (size >= 0 && done != size) error("the connection closed early")
                val where = d.commit()
                t = t.copy(done = done, state = TransferState.DONE, location = where)
            }
            cancels.remove(id)
            emit(Event.Progress(t))
            emit(Event.Received(device, p, Payload.Saved(t.location ?: "")))
        } catch (e: Exception) {
            cancels.remove(id)
            runCatching { dl?.out?.close() }
            runCatching { dl?.abort() }
            val cancelled = cancel.flag.get() || e is CancelledException
            emit(Event.Progress(t.copy(state = if (cancelled) TransferState.CANCELLED else TransferState.FAILED, error = e.message)))
        }
    }

    private class CancelledException : Exception("cancelled")

    /** Listens on a free payload port, sends [packet] naming it, and serves the payload to the device once. */
    private fun sendOne(device: String, packet: Packet, src: Source, progress: ((Long) -> Unit)? = null, cancel: Cancel? = null) {
        val c = config
        var ss: ServerSocket? = null
        for (port in c.payloadPorts) {
            ss = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(c.bind, port)) } }.getOrNull()
            if (ss != null) break
        }
        ss ?: error("no free port for the transfer")
        // Opened before the packet goes out: a file that can't be read fails here, not as an empty file there.
        val input = try {
            src.open()
        } catch (e: Exception) {
            ss.close()
            throw e
        }
        input.use { _ -> ss.use { server ->
            server.soTimeout = 30_000
            if (!send(device, packet.copy(payloadSize = src.size, payloadPort = server.localPort))) error("not connected")
            val tcp = try {
                server.accept()
            } catch (_: SocketTimeoutException) {
                error("the other device didn't fetch it")
            }
            keepalive(tcp)
            Tls.wrap(ssl, tcp, server = true).use { s ->
                cancel?.socket = s
                val cert = Tls.peerCert(s)
                if (cert == null || !cert.contentEquals(trustedCert(device))) error("the receiver's certificate isn't the paired one")
                s.soTimeout = 60_000
                val out = s.outputStream
                run {
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        if (cancel?.flag?.get() == true) throw CancelledException()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        progress?.invoke(done)
                    }
                    if (src.size >= 0 && done != src.size) error("the file changed while it was sent")
                }
                out.flush()
            }
        } }
    }

    /** Sends a packet with bytes as its payload (a notification icon, album art). */
    fun sendWithBytes(device: String, p: Packet, bytes: ByteArray) {
        if (!isTrusted(device) || !running) return
        pool.execute { runCatching { sendOne(device, p, BytesSource("payload", bytes)) } }
    }

    /**
     * Sends files one after another, each in a share packet ([extra] is added to every packet, e.g.
     * {"open": true}). Progress comes as [Event.Progress]; returns the batch's ID.
     */
    fun shareFiles(device: String, files: List<Source>, extra: Map<String, Any?> = emptyMap()): String {
        val batch = "out-${next.getAndIncrement()}"
        val cancel = Cancel()
        cancels[batch] = cancel
        pool.execute {
            val total = files.sumOf { it.size.coerceAtLeast(0) }
            for ((i, f) in files.withIndex()) {
                val body = Packet.obj(
                    "filename" to f.name,
                    "numberOfFiles" to files.size,
                    "totalPayloadSize" to total,
                    *listOfNotNull(f.lastModified?.let { "lastModified" to it }).toTypedArray(),
                    *extra.toList().toTypedArray(),
                )
                var t = Transfer(batch, device, false, f.name, f.size, 0, TransferState.RUNNING, index = i + 1, count = files.size)
                emit(Event.Progress(t))
                var last = System.nanoTime()
                try {
                    sendOne(device, Packet(SHARE, body), f, { done ->
                        if (System.nanoTime() - last > 250_000_000L) {
                            last = System.nanoTime()
                            t = t.copy(done = done)
                            emit(Event.Progress(t))
                        }
                    }, cancel)
                    emit(Event.Progress(t.copy(done = f.size, state = TransferState.DONE)))
                } catch (e: Exception) {
                    val cancelled = cancel.flag.get() || e is CancelledException
                    emit(Event.Progress(t.copy(state = if (cancelled) TransferState.CANCELLED else TransferState.FAILED, error = e.message)))
                    break
                }
            }
            cancels.remove(batch)
        }
        return batch
    }

    /** Stops a running transfer (sending or receiving). */
    fun cancelTransfer(id: String) {
        cancels[id]?.cancel()
    }

    fun transfersRunning(): Boolean = cancels.isNotEmpty()

    companion object {
        const val SHARE = "kdeconnect.share.request"
        /** How long a pairing request waits for an answer (as KDE Connect: 30 s). */
        const val PAIR_TIMEOUT_MS = 30_000L
        /** A pair request's timestamp may be this far off our clock (as KDE Connect: 30 min). */
        const val PAIR_CLOCK_SKEW = 1800L
        private const val MAX_IDENTITY = 8192
        private const val MAX_PACKET = 32 * 1024 * 1024
        private const val HANDSHAKE_MS = 10_000
        /** Payloads kept in memory (icons, album art) may be at most this big. */
        private const val MAX_IN_MEMORY = 16L * 1024 * 1024

        fun nowSecs(): Long = System.currentTimeMillis() / 1000

        /** A safe file name from another device: no folders, no hidden dot files, never empty. */
        fun cleanName(name: String): String {
            val base = name.substringAfterLast('/').substringAfterLast('\\').replace('\u0000', '_')
            val c = base.trimStart('.').trim()
            return c.ifEmpty { "file" }
        }

        /** A free name among [taken] for [name]: "photo.jpg", then "photo (1).jpg", … */
        fun uniqueName(name: String, taken: (String) -> Boolean): String {
            val clean = cleanName(name)
            if (!taken(clean)) return clean
            val dot = clean.lastIndexOf('.')
            val (stem, ext) = if (dot > 0) clean.substring(0, dot) to clean.substring(dot) else clean to ""
            var n = 1
            while (true) {
                val c = "$stem ($n)$ext"
                if (!taken(c)) return c
                n++
            }
        }
    }
}
