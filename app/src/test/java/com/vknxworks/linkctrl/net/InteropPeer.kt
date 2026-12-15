package com.vknxworks.linkctrl.net

import com.vknxworks.linkctrl.data.Sms
import com.vknxworks.linkctrl.data.Vcard
import com.vknxworks.linkctrl.data.settings.AppSettings
import com.vknxworks.linkctrl.data.settings.capabilities
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * LinkCtrl's engine on its own, driven line by line from stdin, for checking it against the official KDE
 * Connect daemon (scripts/interop-test.sh runs both in private network namespaces). Not a unit test: run it
 * with `java -cp … com.vknxworks.linkctrl.net.InteropPeer <download dir> <announce to>`.
 *
 * It answers KDE Connect's SMS and contacts requests with synthetic data in the exact shapes the Android
 * plugins send (Sms.packet, Vcard.forDevice), so those formats are checked against KDE Connect too.
 *
 * Commands: accept ID · pair ID · unpair ID · send ID TYPE JSON · share ID PATH · quit
 * Output: one line per event (EVENT …, PACKET kind body, SAVED path).
 */
object InteropPeer {
    private val messages = listOf(
        Sms(1, 1, "Hi there", incoming = true, timeMs = 1765700000000, read = true, addresses = listOf("+15550100")),
        Sms(2, 1, "Hello back", incoming = false, timeMs = 1765700060000, read = true, addresses = listOf("+15550100")),
        Sms(3, 2, "Lunch tomorrow?", incoming = true, timeMs = 1765700100000, read = false, addresses = listOf("+15550101")),
    )
    private const val VCARD = "BEGIN:VCARD\nVERSION:2.1\nN:Example;Alex;;;\nFN:Alex Example\nTEL;CELL:+1 555 0100\nEND:VCARD"

    @JvmStatic
    fun main(args: Array<String>) {
        val dir = File(args[0]).apply { mkdirs() }
        val target = InetAddress.getByName(args.getOrElse(1) { "127.0.0.1" })
        val (inc, out) = capabilities(AppSettings())
        // "emu": a peer for the Android emulator, reached only through adb forward/reverse on 127.0.0.1.
        val emu = args.getOrNull(2) == "emu"
        val cfg = if (emu) {
            Engine.Config(
                name = "Test PC", kind = "desktop", bind = InetAddress.getByName("127.0.0.1"), udpPort = 28717, peerUdpPort = 28718,
                tcpPorts = 28790..28790, payloadPorts = 28760..28763, broadcast = false, incoming = out + listOf("kdeconnect.mousepad.request", "kdeconnect.presenter", "kdeconnect.mpris.request", "kdeconnect.runcommand.request", "kdeconnect.systemvolume.request", "kdeconnect.findmyphone.request", "kdeconnect.share.request", "kdeconnect.clipboard", "kdeconnect.ping", "kdeconnect.notification"),
                outgoing = inc + listOf("kdeconnect.mpris", "kdeconnect.runcommand", "kdeconnect.systemvolume", "kdeconnect.notification", "kdeconnect.findmyphone.request"), allowLoopback = true, payloadPortMap = { it + 27000 },
            )
        } else {
            Engine.Config(name = "LinkCtrl Android test", kind = "phone", targets = listOf(target), incoming = inc, outgoing = out)
        }
        lateinit var engine: Engine
        val downloads = Engine.Downloads { name, _, _ ->
            val f = File(dir, Engine.uniqueName(name) { File(dir, it).exists() })
            object : Engine.Download {
                override val out: OutputStream = f.outputStream()
                override fun commit() = f.path
                override fun abort() {
                    f.delete()
                }
            }
        }
        fun say(s: String) = synchronized(this) { println(s); System.out.flush() }
        engine = Engine(Identity.generate(), cfg, emptyMap(), downloads) { e ->
            when (e) {
                is Engine.Event.Received -> {
                    say("PACKET ${e.packet.kind} ${e.packet.body}")
                    (e.payload as? Engine.Payload.Saved)?.let { say("SAVED ${it.location}") }
                    (e.payload as? Engine.Payload.Bytes)?.let { say("BYTES ${it.bytes.size}") }
                    answer(engine, e.id, e.packet)
                }
                else -> say("EVENT $e")
            }
        }
        say("ID ${engine.deviceId}")
        engine.start()
        val json = Json { ignoreUnknownKeys = true }
        while (true) {
            val line = readlnOrNull() ?: break
            val parts = line.trim().split(" ", limit = 4)
            when (parts.getOrNull(0)) {
                "accept" -> say("OK ${engine.acceptPair(parts[1])}")
                "pair" -> say("KEY ${engine.requestPair(parts[1])}")
                "unpair" -> engine.unpair(parts[1])
                "announce" -> engine.announce()
                "discover" -> parts[1].split(":").let { (h, p) -> engine.discovered(InetAddress.getByName(h), p.toInt(), parts[2], 8) }
                "send" -> say("SENT ${engine.send(parts[1], Packet(parts[2], json.parseToJsonElement(parts.getOrElse(3) { "{}" }) as JsonObject))}")
                "share" -> {
                    val f = File(parts[1].let { parts[2] })
                    engine.shareFiles(parts[1], listOf(object : Engine.Source {
                        override val name = f.name
                        override val size = f.length()
                        override fun open() = f.inputStream()
                    }))
                }
                "quit" -> break
            }
        }
        engine.stop()
    }

    /** What the Android plugins answer, with synthetic data. */
    private fun answer(e: Engine, id: String, p: Packet) {
        when (p.kind) {
            "kdeconnect.sms.request_conversations" -> messages.groupBy { it.thread }.values.map { it.maxBy { m -> m.timeMs } }.forEach { e.send(id, Sms.packet(listOf(it))) }
            "kdeconnect.sms.request_conversation" -> e.send(id, Sms.packet(messages.filter { it.thread == p.int("threadID") }))
            "kdeconnect.mpris.request" -> if (p.bool("requestPlayerList")) {
                e.send(id, Packet.of("kdeconnect.mpris", "playerList" to listOf("Test Player"), "supportAlbumArtPayload" to true))
            } else if (p.str("player") == "Test Player") {
                e.send(id, Packet.of("kdeconnect.mpris", "player" to "Test Player", "title" to "Synthetic Song", "artist" to "Test Artist", "album" to "Test Album", "isPlaying" to (p.str("action") != "Pause"), "pos" to 42000, "length" to 215000, "volume" to 60, "canPlay" to true, "canPause" to true, "canGoNext" to true, "canGoPrevious" to true, "canSeek" to true))
            }
            "kdeconnect.runcommand.request" -> if (p.bool("requestCommandList")) e.send(id, Packet.of("kdeconnect.runcommand", "commandList" to """{"c1":{"name":"Lock screen","command":"loginctl lock-session"},"c2":{"name":"Say hello","command":"echo hello"}}"""))
            "kdeconnect.systemvolume.request" -> if (p.bool("requestSinks")) e.send(id, Packet.of("kdeconnect.systemvolume", "sinkList" to listOf(mapOf("name" to "speakers", "description" to "Speakers", "volume" to 40000, "maxVolume" to 65536, "muted" to false, "enabled" to true), mapOf("name" to "headphones", "description" to "Headphones", "volume" to 20000, "maxVolume" to 65536, "muted" to true, "enabled" to false))))
            "kdeconnect.contacts.request_all_uids_timestamps" -> e.send(id, Packet.of("kdeconnect.contacts.response_uids_timestamps", "7" to 1704164645000L, "uids" to listOf("7")))
            "kdeconnect.contacts.request_vcards_by_uid" -> if ("7" in p.strings("uids")) {
                e.send(id, Packet.of("kdeconnect.contacts.response_vcards", "7" to Vcard.forDevice(VCARD, "7", 1704164645000L, id), "uids" to listOf("7")))
            }
        }
    }
}
