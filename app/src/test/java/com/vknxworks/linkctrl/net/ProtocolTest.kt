package com.vknxworks.linkctrl.net

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Linux port's net/packet.rs, net/tls.rs and net/payload.rs tests. */
class ProtocolTest {
    @Test
    fun roundtrip() {
        val p = Packet(Engine.SHARE, Packet.obj("filename" to "a.txt"), payloadSize = 12, payloadPort = 1739)
        val line = p.toLine()
        assertEquals('\n'.code.toByte(), line.last())
        val q = Packet.parse(line.copyOf(line.size - 1))!!
        assertEquals(Engine.SHARE, q.kind)
        assertEquals("a.txt", q.str("filename"))
        assertEquals(12L, q.payloadSize)
        assertEquals(1739, q.payloadPort)
        val r = Packet.parse("""{"id":1,"type":"kdeconnect.ping","body":{}}""")!!
        assertNull(r.payloadSize)
        // Older senders: the port as a string; a payload of unknown size.
        val s = Packet.parse("""{"id":1,"type":"x","body":{"n":"42","b":"true","f":1.5},"payloadTransferInfo":{"port":"1740"}}""")!!
        assertEquals(1740, s.payloadPort)
        assertEquals(-1L, s.payloadSize)
        assertEquals(42L, s.int("n"))
        assertEquals(1L, s.int("f"))
        assertTrue(s.bool("b"))
        assertNull(Packet.parse("""{"id":1,"type":"","body":{}}"""))
        assertNull(Packet.parse("not json"))
    }

    @Test
    fun idsAndNames() {
        assertTrue(Packet.validDeviceId("0123456789abcdef0123456789abcdef"))
        assertTrue(Packet.validDeviceId("_0123456789abcdef_0123456789abcdef_"))
        assertFalse(Packet.validDeviceId("short"))
        assertFalse(Packet.validDeviceId("0123456789abcdef0123456789abcde/"))
        assertEquals("Alexs phone 2", Packet.filterName("Alex's phone (2)!"))
        assertEquals(32, Packet.filterName("x".repeat(40)).length)
    }

    @Test
    fun identityAndDer() {
        val a = Identity.generate()
        assertEquals(32, a.deviceId.length)
        assertEquals(a.deviceId, Der.commonName(a.certDer))
        // Java parses it, and the key in it is the one we hold.
        assertEquals(a.deviceId, a.cert.subjectX500Principal.name.substringAfter("CN=").substringBefore(","))
        a.cert.verify(a.cert.publicKey)
        val k = Der.publicKey(a.certDer)!!
        assertEquals(0x30, k[0].toInt())
        assertArrayEquals(a.cert.publicKey.encoded, k)
        val b = Identity.generate()
        val v1 = Tls.verificationKey(a.certDer, b.certDer, 1700000000)
        val v2 = Tls.verificationKey(b.certDer, a.certDer, 1700000000)
        assertEquals(v1, v2)
        assertEquals(8, v1.length)
        assertNotEquals(v1, Tls.verificationKey(a.certDer, b.certDer, 1700000001))
        assertEquals(95, Tls.fingerprint(a.certDer).length)
        // Saved and restored, it's the same identity.
        val r = Identity.restore(a.deviceId, a.certDer, a.keyPkcs8())!!
        assertArrayEquals(a.key.encoded, r.key.encoded)
    }

    /** The verification key against a fixed vector: SHA-256(larger key ‖ smaller key ‖ "1700000000"). */
    @Test
    fun verificationKeyVector() {
        val a = Identity.generate()
        val b = Identity.generate()
        val ka = a.cert.publicKey.encoded
        val kb = b.cert.publicKey.encoded
        fun unsigned(x: ByteArray, y: ByteArray): Int {
            for (i in 0 until minOf(x.size, y.size)) {
                val d = (x[i].toInt() and 0xff) - (y[i].toInt() and 0xff)
                if (d != 0) return d
            }
            return x.size - y.size
        }
        val (big, small) = if (unsigned(ka, kb) >= 0) ka to kb else kb to ka
        val h = java.security.MessageDigest.getInstance("SHA-256").digest(big + small + "1700000000".toByteArray())
        assertEquals(h.copyOf(4).joinToString("") { "%02X".format(it) }, Tls.verificationKey(a.certDer, b.certDer, 1700000000))
    }

    /** File names from another device can't leave the download folder or hide as dot files. */
    @Test
    fun hostileNamesStayInTheFolder() {
        for (n in listOf("../../.bashrc", "/etc/passwd", "..", ".", "", "a\u0000b", "....hidden", " ", "日本語 🙂.txt", "x/../../y", "C:\\x\\..\\evil")) {
            val c = Engine.cleanName(n)
            assertFalse("$n -> $c", c.contains('/') || c.contains('\\') || c.startsWith('.') || c.isEmpty())
        }
        val taken = setOf("a.txt", "a (1).txt")
        assertEquals("a (2).txt", Engine.uniqueName("a.txt") { it in taken })
        assertEquals("b.txt", Engine.uniqueName("b.txt") { it in taken })
        assertEquals("noext (1)", Engine.uniqueName("noext") { it == "noext" })
    }

    @Test
    fun cleanNameKeepsGoodNames() {
        assertEquals("photo.jpg", Engine.cleanName("photo.jpg"))
        assertEquals("日本語 🙂.txt", Engine.cleanName("日本語 🙂.txt"))
        assertEquals("y", Engine.cleanName("x/../../y"))
        assertTrue(File("/tmp", Engine.cleanName("../../etc/passwd")).parentFile == File("/tmp"))
    }
}
