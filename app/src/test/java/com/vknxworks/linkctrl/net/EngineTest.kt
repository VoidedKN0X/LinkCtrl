package com.vknxworks.linkctrl.net

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Two engines talking to each other on 127.0.0.1, on ports of their own (28716–28799, never KDE Connect's own
 * 1714–1764): discovery, the TLS link, pairing with the same key on both sides, packets, files both ways,
 * cancelling, unpairing, and a device that shows a different certificate than the pinned one.
 */
class EngineTest {
    private class Side(val name: String, udp: Int, peerUdp: Int, tcp: Int, payload: Int, val dir: File, trusted: Map<String, ByteArray> = emptyMap(), val id: Identity = Identity.generate(), announces: Boolean = true) {
        val events = LinkedBlockingQueue<Engine.Event>()
        val config = Engine.Config(
            name = name,
            kind = "phone",
            bind = InetAddress.getByName("127.0.0.1"),
            udpPort = udp,
            peerUdpPort = peerUdp,
            tcpPorts = tcp..tcp,
            payloadPorts = payload..payload + 3,
            broadcast = false,
            targets = if (announces) listOf(InetAddress.getByName("127.0.0.1")) else emptyList(),
            incoming = listOf("kdeconnect.ping", Engine.SHARE),
            outgoing = listOf("kdeconnect.ping", Engine.SHARE),
            allowLoopback = true,
        )
        val engine = Engine(id, config, trusted, { name, _, _ -> FileDownload(dir, name) }) { events.add(it) }

        inline fun <reified T : Engine.Event> await(seconds: Long = 15, filter: (T) -> Boolean = { true }): T {
            val end = System.nanoTime() + seconds * 1_000_000_000L
            while (true) {
                val left = end - System.nanoTime()
                if (left <= 0) throw AssertionError("$name: no ${T::class.simpleName}")
                val e = events.poll(left, TimeUnit.NANOSECONDS) ?: continue
                if (e is T && filter(e)) return e
            }
        }
    }

    private class FileDownload(dir: File, name: String) : Engine.Download {
        private val file = File(dir, Engine.uniqueName(name) { File(dir, it).exists() })
        private val part = File(dir, ".${file.name}.part")
        override val out: OutputStream = part.outputStream()
        override fun commit(): String {
            part.renameTo(file)
            return file.path
        }
        override fun abort() {
            part.delete()
        }
    }

    private class FileSource(val f: File) : Engine.Source {
        override val name: String get() = f.name
        override val size: Long get() = f.length()
        override fun open() = f.inputStream()
    }

    private lateinit var tmp: File
    private val started = mutableListOf<Engine>()

    @Before
    fun setUp() {
        tmp = kotlin.io.path.createTempDirectory("linkctrl-engine").toFile()
    }

    @After
    fun tearDown() {
        started.forEach { it.stop() }
        tmp.deleteRecursively()
    }

    private fun pair(base: Int): Pair<Side, Side> {
        val a = Side("Phone A", base, base + 1, base + 10, base + 20, File(tmp, "a").apply { mkdirs() })
        val b = Side("Computer B", base + 1, base, base + 11, base + 30, File(tmp, "b").apply { mkdirs() }, announces = false)
        b.engine.start().also { started += b.engine }
        b.await<Engine.Event.Listening>()
        // B hears A only once its UDP socket is there (it opens right after Listening).
        val udp = Engine::class.java.getDeclaredField("udp").apply { isAccessible = true }
        val end = System.nanoTime() + 5_000_000_000L
        while (udp.get(b.engine) == null && System.nanoTime() < end) Thread.sleep(5)
        a.engine.start().also { started += a.engine }
        a.await<Engine.Event.Listening>()
        // Only A announces, so B connects to A and there is one link: with two at once, one is closed again and what was sent on it is lost.
        val ca = a.await<Engine.Event.Connected>()
        val cb = b.await<Engine.Event.Connected>()
        assertEquals(b.id.deviceId, ca.info.id)
        assertEquals("Computer B", ca.info.name)
        assertEquals(a.id.deviceId, cb.info.id)
        assertEquals(Engine.PairState.NOT_PAIRED, ca.state)
        assertArrayEquals(b.id.certDer, ca.info.cert)
        return a to b
    }

    @Test
    fun discoverPairTalkAndUnpair() {
        val (a, b) = pair(28716)
        val bid = b.id.deviceId
        val aid = a.id.deviceId
        // Not paired: packets other than pairing don't go out.
        assertFalse(a.engine.send(bid, Packet.of("kdeconnect.ping")))
        val key = a.engine.requestPair(bid)
        assertNotNull(key)
        val req = b.await<Engine.Event.PairRequest>()
        assertEquals(aid, req.id)
        assertEquals(key, req.key)
        assertTrue(b.engine.acceptPair(aid))
        b.await<Engine.Event.Paired>()
        val paired = a.await<Engine.Event.Paired>()
        assertArrayEquals(b.id.certDer, paired.info.cert)
        assertEquals(Engine.PairState.PAIRED, a.engine.pairState(bid))

        assertTrue(a.engine.send(bid, Packet.of("kdeconnect.ping", "message" to "hello")))
        val got = b.await<Engine.Event.Received> { it.packet.kind == "kdeconnect.ping" }
        assertEquals("hello", got.packet.str("message"))

        // A file from A to B, and bytes from B to A.
        val f = File(tmp, "report.bin").apply { writeBytes(ByteArray(300_000) { (it % 251).toByte() }) }
        a.engine.shareFiles(bid, listOf(FileSource(f)), mapOf("open" to false))
        val done = a.await<Engine.Event.Progress>(30) { it.transfer.state == Engine.TransferState.DONE }
        assertEquals(1, done.transfer.count)
        val saved = b.await<Engine.Event.Received>(30) { it.packet.kind == Engine.SHARE }
        val where = (saved.payload as Engine.Payload.Saved).location
        assertArrayEquals(f.readBytes(), File(where).readBytes())
        assertEquals("report.bin", File(where).name)
        assertFalse(saved.packet.bool("open"))
        // Same name again: a second copy beside it.
        a.engine.shareFiles(bid, listOf(FileSource(f)))
        val second = b.await<Engine.Event.Received>(30) { it.packet.kind == Engine.SHARE }
        assertEquals("report (1).bin", File((second.payload as Engine.Payload.Saved).location).name)

        b.engine.sendWithBytes(aid, Packet.of("kdeconnect.mpris", "player" to "P", "transferringAlbumArt" to true), byteArrayOf(1, 2, 3))
        val art = a.await<Engine.Event.Received>(30) { it.packet.kind == "kdeconnect.mpris" }
        assertArrayEquals(byteArrayOf(1, 2, 3), (art.payload as Engine.Payload.Bytes).bytes)

        // Unpairing tells the other side.
        a.engine.unpair(bid)
        b.await<Engine.Event.Unpaired>()
        assertFalse(b.engine.isTrusted(aid))
        assertFalse(a.engine.send(bid, Packet.of("kdeconnect.ping")))
    }

    @Test
    fun declineAndCancel() {
        val (a, b) = pair(28746)
        val bid = b.id.deviceId
        val aid = a.id.deviceId
        a.engine.requestPair(bid)
        b.await<Engine.Event.PairRequest>()
        b.engine.cancelPair(aid)
        assertEquals(Engine.PairFailure.DECLINED, a.await<Engine.Event.PairFailed>().reason)
        a.engine.requestPair(bid)
        b.await<Engine.Event.PairRequest>()
        a.engine.cancelPair(bid)
        assertEquals(Engine.PairFailure.CANCELLED, b.await<Engine.Event.PairFailed>().reason)
        assertFalse(a.engine.isTrusted(bid))
    }

    /** Makes every send from [this] engine's links pause right after the packet is on its way: the other side's answer arrives first. */
    private fun Engine.pauseAfterSending() {
        fun Any.field(name: String) = javaClass.getDeclaredField(name).apply { isAccessible = true }
        for (peer in (field("peers").get(this) as Map<*, *>).values) {
            val link = peer!!.field("link").get(peer)!!
            val field = link.field("queue")
            @Suppress("UNCHECKED_CAST")
            val real = field.get(link) as LinkedBlockingQueue<ByteArray>
            field.set(
                link,
                object : LinkedBlockingQueue<ByteArray>() {
                    override fun offer(e: ByteArray): Boolean = real.offer(e).also { Thread.sleep(300) }
                    override fun poll(timeout: Long, unit: TimeUnit): ByteArray? = real.poll(timeout, unit)
                },
            )
        }
    }

    /**
     * The other device may answer a decline as soon as it arrives: this side must have its own new state by then,
     * or the new request is lost.
     */
    @Test
    fun askedAgainRightAfterDeclining() {
        val (a, b) = pair(28736)
        val bid = b.id.deviceId
        val aid = a.id.deviceId
        a.engine.requestPair(bid)
        b.await<Engine.Event.PairRequest>()
        b.engine.pauseAfterSending()
        val decline = Thread { b.engine.cancelPair(aid) }.apply { start() }
        assertEquals(Engine.PairFailure.DECLINED, a.await<Engine.Event.PairFailed>().reason)
        a.engine.requestPair(bid)
        b.await<Engine.Event.PairRequest>(5)
        decline.join()
        assertEquals(Engine.PairState.REQUESTED_BY_PEER, b.engine.pairState(aid))
    }

    /** The same for accepting: a packet that comes at once must not be answered with "not paired". */
    @Test
    fun packetRightAfterAccepting() {
        val (a, b) = pair(28756)
        val bid = b.id.deviceId
        val aid = a.id.deviceId
        a.engine.requestPair(bid)
        b.await<Engine.Event.PairRequest>()
        b.engine.pauseAfterSending()
        val accept = Thread { b.engine.acceptPair(aid) }.apply { start() }
        a.await<Engine.Event.Paired>()
        assertTrue(a.engine.send(bid, Packet.of("kdeconnect.ping")))
        b.await<Engine.Event.Received>(5) { it.packet.kind == "kdeconnect.ping" }
        accept.join()
        assertEquals(Engine.PairState.PAIRED, a.engine.pairState(bid))
        assertEquals(Engine.PairState.PAIRED, b.engine.pairState(aid))
    }

    @Test
    fun cancelAFileHalfway() {
        val (a, b) = pair(28776)
        val bid = b.id.deviceId
        a.engine.requestPair(bid)
        b.await<Engine.Event.PairRequest>()
        b.engine.acceptPair(a.id.deviceId)
        a.await<Engine.Event.Paired>()
        // A stream that never ends; cancelling stops it on both sides.
        val endless = object : Engine.Source {
            override val name = "endless.bin"
            override val size = 1L shl 40
            override fun open() = object : java.io.InputStream() {
                override fun read() = 0
                override fun read(b: ByteArray, off: Int, len: Int): Int = len
            }
        }
        val batch = a.engine.shareFiles(bid, listOf(endless))
        b.await<Engine.Event.Progress>(30) { it.transfer.incoming && it.transfer.done > 0 }
        a.engine.cancelTransfer(batch)
        val end = a.await<Engine.Event.Progress>(30) { it.transfer.state != Engine.TransferState.RUNNING }
        assertEquals(Engine.TransferState.CANCELLED, end.transfer.state)
        val other = b.await<Engine.Event.Progress>(90) { it.transfer.state != Engine.TransferState.RUNNING }
        assertTrue(other.transfer.state == Engine.TransferState.FAILED || other.transfer.state == Engine.TransferState.CANCELLED)
        assertTrue(File(tmp, "b").listFiles()!!.none { it.name.startsWith("endless") })
    }

    /** A device ID with a pinned certificate that then shows up with another one is refused. */
    @Test
    fun differentCertificateIsRefused() {
        val impostor = Identity.generate()
        val real = Identity.generate(impostor.deviceId)
        val a = Side("Phone A", 28806, 28807, 28816, 28826, File(tmp, "a").apply { mkdirs() }, trusted = mapOf(impostor.deviceId to real.certDer))
        val b = Side("Impostor", 28807, 28806, 28817, 28836, File(tmp, "b").apply { mkdirs() }, id = impostor)
        b.engine.start().also { started += b.engine }
        b.await<Engine.Event.Listening>()
        a.engine.start().also { started += a.engine }
        a.await<Engine.Event.CertificateMismatch>(15) { it.id == impostor.deviceId }
        assertFalse(a.engine.connected(impostor.deviceId))
    }

    @Test
    fun broadcastAddressesFromTheNetworks() {
        val a = Side("Phone A", 28896, 28897, 28898, 28890, File(tmp, "a").apply { mkdirs() })
        a.engine.networks = { listOf(InetAddress.getByName("10.1.2.20") as java.net.Inet4Address to 24, InetAddress.getByName("172.16.5.9") as java.net.Inet4Address to 20) }
        assertEquals(listOf("10.1.2.255", "172.16.15.255"), a.engine.broadcastAddresses().map { it.hostAddress })
        assertEquals(listOf("10.1.2.20", "172.16.5.9"), a.engine.localAddresses())
    }

    @Test
    fun selfAndBadAnnouncementsAreIgnored() {
        val a = Side("Phone A", 28856, 28857, 28866, 28876, File(tmp, "a").apply { mkdirs() })
        a.engine.start().also { started += a.engine }
        a.await<Engine.Event.Listening>()
        val sock = java.net.DatagramSocket()
        for (body in listOf(
            """{"id":1,"type":"kdeconnect.identity","body":{"deviceId":"${a.id.deviceId}","tcpPort":28866,"protocolVersion":8}}""",
            """{"id":1,"type":"kdeconnect.identity","body":{"deviceId":"bad id","tcpPort":28866,"protocolVersion":8}}""",
            """{"id":1,"type":"kdeconnect.identity","body":{"deviceId":"0123456789abcdef0123456789abcdef","tcpPort":28899,"protocolVersion":7}}""",
            "garbage",
        )) {
            val bytes = body.toByteArray()
            sock.send(java.net.DatagramPacket(bytes, bytes.size, InetAddress.getByName("127.0.0.1"), 28856))
        }
        sock.close()
        Thread.sleep(1000)
        assertTrue(a.events.none { it is Engine.Event.Connected })
        assertTrue(a.engine.connectedIds().isEmpty())
        // The output buffers are fine too.
        ByteArrayOutputStream().close()
    }
}
