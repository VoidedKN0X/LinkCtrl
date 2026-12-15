package com.vknxworks.linkctrl.net

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/**
 * This device's ID, certificate and key. Every KDE Connect device has a self-signed certificate whose common
 * name is its device ID. There is no CA: an unpaired device is trusted for nothing, and once paired its
 * certificate is pinned, so later connections must show exactly that certificate (and hold its key, which the
 * handshake proves). Both sides always show their certificate.
 */
class Identity(val deviceId: String, val certDer: ByteArray, val key: PrivateKey) {
    val cert: X509Certificate by lazy { parseCert(certDer) }

    /** The private key as PKCS#8 (kept sealed at rest). */
    fun keyPkcs8(): ByteArray = key.encoded

    companion object {
        /**
         * A new device ID (32 hex digits, like KDE Connect's), a P-256 key and a self-signed certificate for it,
         * valid from a year ago for 10 years.
         */
        fun generate(deviceId: String = UUID.randomUUID().toString().replace("-", "")): Identity {
            val gen = KeyPairGenerator.getInstance("EC")
            gen.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
            val keys: KeyPair = gen.generateKeyPair()
            val serial = ByteArray(16).also { SecureRandom().nextBytes(it) }.also { it[0] = (it[0].toInt() and 0x7f).toByte() }
            val year = ZonedDateTime.now(ZoneOffset.UTC).year
            val der = Der.selfSigned(
                deviceId,
                keys,
                BigInteger(1, serial).max(BigInteger.ONE),
                ZonedDateTime.of(year - 1, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
                ZonedDateTime.of(year + 10, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
            )
            return Identity(deviceId, der, keys.private)
        }

        fun restore(deviceId: String, certDer: ByteArray, keyPkcs8: ByteArray): Identity? = runCatching {
            val alg = parseCert(certDer).publicKey.algorithm
            Identity(deviceId, certDer, KeyFactory.getInstance(alg).generatePrivate(PKCS8EncodedKeySpec(keyPkcs8)))
        }.getOrNull()
    }
}

fun parseCert(der: ByteArray): X509Certificate =
    CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate

object Tls {
    /** SHA-256 of a certificate as KDE Connect's "Encryption info" shows it (aa:bb:…). */
    fun fingerprint(certDer: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certDer).joinToString(":") { "%02x".format(it) }

    private fun compareUnsigned(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val d = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff)
            if (d != 0) return d
        }
        return a.size - b.size
    }

    /**
     * The 8-character code both screens show while pairing: SHA-256 over the two public keys (the larger
     * first) and the request's timestamp, as KDE Connect (protocol 8) computes it.
     */
    fun verificationKey(mine: ByteArray, theirs: ByteArray, timestamp: Long): String {
        var a = Der.publicKey(mine) ?: return "--------"
        var b = Der.publicKey(theirs) ?: return "--------"
        if (compareUnsigned(a, b) < 0) a = b.also { b = a }
        val h = MessageDigest.getInstance("SHA-256")
        h.update(a)
        h.update(b)
        h.update(timestamp.toString().toByteArray(Charsets.US_ASCII))
        return h.digest().copyOf(4).joinToString("") { "%02X".format(it) }
    }

    /** Takes any certificate: who the peer is gets checked after the handshake (its common name, the pin). */
    private object AnyCert : X509ExtendedTrustManager() {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        private fun check(chain: Array<out X509Certificate>?) {
            if (chain.isNullOrEmpty()) throw java.security.cert.CertificateException("no certificate")
        }
    }

    /** Our one key and certificate, offered whenever the asked-for key type fits it (EC, or RSA for older devices' keys). */
    private class OwnKey(private val id: Identity) : X509ExtendedKeyManager() {
        private val alg = id.key.algorithm.uppercase().let { if (it == "ECDSA") "EC" else it }
        private fun fits(t: String?) = t == null || t.uppercase().let { it == alg || it.startsWith(alg + "_") || it.endsWith("_" + alg) || (alg == "EC" && it.contains("ECDSA")) }
        private fun fitsAny(t: Array<out String>?) = t == null || t.any { fits(it) }
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = if (fits(keyType)) arrayOf(ALIAS) else null
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = if (fitsAny(keyType)) ALIAS else null
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = if (fits(keyType)) arrayOf(ALIAS) else null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = if (fits(keyType)) ALIAS else null
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = if (fitsAny(keyType)) ALIAS else null
        override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = if (fits(keyType)) ALIAS else null
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(id.cert)
        override fun getPrivateKey(alias: String?): PrivateKey = id.key
    }

    private const val ALIAS = "kdeconnect"

    fun context(id: Identity): SSLContext = SSLContext.getInstance("TLS").apply {
        init(arrayOf(OwnKey(id)), arrayOf(AnyCert), SecureRandom())
    }

    /**
     * TLS over an open TCP connection. [server]: this side is the TLS server (on the main connection, the
     * device that opened it; on a payload connection, the sender). Both sides must show a certificate.
     */
    fun wrap(ctx: SSLContext, tcp: Socket, server: Boolean, timeoutMs: Int = 10_000): SSLSocket {
        val s = ctx.socketFactory.createSocket(tcp, tcp.inetAddress.hostAddress, tcp.port, true) as SSLSocket
        s.useClientMode = !server
        if (server) s.needClientAuth = true
        s.enabledProtocols = s.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
        s.soTimeout = timeoutMs
        s.startHandshake()
        return s
    }

    /** The certificate the other side showed. */
    fun peerCert(s: SSLSocket): ByteArray? = runCatching { s.session.peerCertificates.firstOrNull()?.encoded }.getOrNull()
}
