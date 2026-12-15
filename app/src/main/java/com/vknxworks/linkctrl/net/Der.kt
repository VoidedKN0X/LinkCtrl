package com.vknxworks.linkctrl.net

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.Signature
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * A little DER: reading the fields KDE Connect cares about from a certificate (its common name, which is the
 * device ID, and its public key), and writing the self-signed certificate every device has.
 */
object Der {
    /** An element at the start of [b] from [at]: (tag, header length, content length). */
    private fun head(b: ByteArray, at: Int): Triple<Int, Int, Int>? {
        if (at + 2 > b.size) return null
        val tag = b[at].toInt() and 0xff
        val l0 = b[at + 1].toInt() and 0xff
        if (l0 < 0x80) return Triple(tag, 2, l0)
        val n = l0 and 0x7f
        if (n == 0 || n > 4 || at + 2 + n > b.size) return null
        var len = 0L
        for (i in 0 until n) len = (len shl 8) or (b[at + 2 + i].toLong() and 0xff)
        if (len > Int.MAX_VALUE) return null
        return Triple(tag, 2 + n, len.toInt())
    }

    /** One element: its tag, where it starts and ends (whole encoding), and where its content starts. */
    class El(val tag: Int, val start: Int, val contentStart: Int, val end: Int)

    private fun take(b: ByteArray, at: Int, limit: Int = b.size): El? {
        val (tag, h, n) = head(b, at) ?: return null
        val end = at.toLong() + h + n
        if (end > limit) return null
        return El(tag, at, at + h, end.toInt())
    }

    /** The children of a constructed element. */
    private fun children(b: ByteArray, e: El): List<El>? {
        val out = ArrayList<El>()
        var at = e.contentStart
        while (at < e.end) {
            val c = take(b, at, e.end) ?: return null
            out += c
            at = c.end
        }
        return out
    }

    /** tbsCertificate's subject and subjectPublicKeyInfo. */
    private fun tbsFields(cert: ByteArray): Pair<El, El>? {
        val c = take(cert, 0) ?: return null
        val tbs = children(cert, c)?.firstOrNull() ?: return null
        val f = children(cert, tbs) ?: return null
        var i = 0
        if (f.getOrNull(0)?.tag == 0xA0) i++ // version
        i++ // serial
        i++ // signature algorithm
        i++ // issuer
        i++ // validity
        val subject = f.getOrNull(i) ?: return null
        val spki = f.getOrNull(i + 1) ?: return null
        return subject to spki
    }

    /** The DER SubjectPublicKeyInfo (what Java's PublicKey.getEncoded() gives). */
    fun publicKey(cert: ByteArray): ByteArray? = tbsFields(cert)?.second?.let { cert.copyOfRange(it.start, it.end) }

    /** The certificate's common name (KDE Connect puts the device ID there). */
    fun commonName(cert: ByteArray): String? {
        val (subject, _) = tbsFields(cert) ?: return null
        for (set in children(cert, subject) ?: return null) {
            val atv = children(cert, set)?.firstOrNull() ?: continue
            val kids = children(cert, atv) ?: continue
            val oid = kids.getOrNull(0) ?: continue
            val v = kids.getOrNull(1) ?: continue
            if (cert.copyOfRange(oid.contentStart, oid.end).contentEquals(byteArrayOf(0x55, 0x04, 0x03))) {
                return String(cert, v.contentStart, v.end - v.contentStart, Charsets.UTF_8)
            }
        }
        return null
    }

    // ---------------------------------------------------------------- writing

    private fun len(n: Int): ByteArray = when {
        n < 0x80 -> byteArrayOf(n.toByte())
        n < 0x100 -> byteArrayOf(0x81.toByte(), n.toByte())
        n < 0x10000 -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
        else -> byteArrayOf(0x83.toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
    }

    fun tlv(tag: Int, content: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(tag)
        o.write(len(content.size))
        o.write(content)
        return o.toByteArray()
    }

    fun seq(vararg parts: ByteArray): ByteArray = tlv(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun set(vararg parts: ByteArray): ByteArray = tlv(0x31, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun int(v: BigInteger): ByteArray = tlv(0x02, v.toByteArray())
    private fun oid(vararg bytes: Int): ByteArray = tlv(0x06, ByteArray(bytes.size) { bytes[it].toByte() })
    private fun utf8(s: String): ByteArray = tlv(0x0C, s.toByteArray(Charsets.UTF_8))

    private fun time(t: ZonedDateTime): ByteArray {
        val u = t.withZoneSameInstant(ZoneOffset.UTC)
        return if (u.year < 2050) {
            tlv(0x17, u.format(DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'")).toByteArray(Charsets.US_ASCII))
        } else {
            tlv(0x18, u.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'")).toByteArray(Charsets.US_ASCII))
        }
    }

    private val ECDSA_SHA256 = seq(oid(0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x04, 0x03, 0x02))

    /**
     * A self-signed certificate as KDE Connect devices have them: CN = the device ID, O = KDE,
     * OU = KDE Connect, signed with the device's own P-256 key (ECDSA with SHA-256).
     */
    fun selfSigned(deviceId: String, keys: KeyPair, serial: BigInteger, notBefore: ZonedDateTime, notAfter: ZonedDateTime): ByteArray {
        val name = seq(
            set(seq(oid(0x55, 0x04, 0x03), utf8(deviceId))),
            set(seq(oid(0x55, 0x04, 0x0A), utf8("KDE"))),
            set(seq(oid(0x55, 0x04, 0x0B), utf8("KDE Connect"))),
        )
        val tbs = seq(
            tlv(0xA0, int(BigInteger.valueOf(2))),
            int(serial),
            ECDSA_SHA256,
            name,
            seq(time(notBefore), time(notAfter)),
            name,
            keys.public.encoded,
        )
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(keys.private)
            update(tbs)
            sign()
        }
        return seq(tbs, ECDSA_SHA256, tlv(0x03, byteArrayOf(0) + sig))
    }
}
