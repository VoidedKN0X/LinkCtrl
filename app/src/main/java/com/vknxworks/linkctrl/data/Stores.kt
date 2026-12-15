package com.vknxworks.linkctrl.data

import com.vknxworks.linkctrl.data.crypto.DataKeyStore
import com.vknxworks.linkctrl.data.crypto.SealedFile
import com.vknxworks.linkctrl.net.Identity
import java.io.File
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
private fun unb64(s: String): ByteArray? = runCatching { Base64.getDecoder().decode(s) }.getOrNull()

/**
 * A file sealed with the data key. Never overwrites a sealed file it can't open (the key is gone): that one is
 * moved aside first, so nothing readable is ever lost.
 */
private class SealedStore(private val file: File, private val keys: DataKeyStore) {
    private val tmp = File(file.path + ".tmp")

    fun read(): ByteArray? {
        if (!file.exists()) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (!SealedFile.isSealed(bytes)) return bytes
        val key = keys.get(create = false) ?: return null.also { setAside() }
        return runCatching { SealedFile.open(key, bytes) }.getOrElse { setAside(); null }
    }

    private fun setAside() {
        runCatching { file.renameTo(File(file.path + ".unreadable")) }
    }

    fun write(plain: ByteArray): Boolean {
        val key = keys.get(create = true) ?: return false
        val sealed = SealedFile.sealChecked(key, plain) ?: return false
        return runCatching { SealedFile.writeAtomic(file, tmp, sealed) }.isSuccess
    }

    fun delete() {
        file.delete()
    }
}

/**
 * This phone's KDE Connect identity: its device ID and certificate, and the private key, all sealed with the
 * data key (whose own key lives in the Android Keystore), so a copy of the app's files alone can't pose as this
 * phone. Paired devices pin the certificate, so it stays the same: a new one means pairing again everywhere.
 */
class IdentityStore(dir: File, keys: DataKeyStore) {
    @Serializable
    private data class Stored(@SerialName("device_id") val deviceId: String, val cert: String, val key: String)

    private val store = SealedStore(File(dir, "identity.json"), keys)

    /** The saved identity, or a new one. Second: false when it couldn't be saved (it lasts until the app stops). */
    fun loadOrCreate(): Pair<Identity, Boolean> {
        store.read()?.let { bytes ->
            runCatching { json.decodeFromString(Stored.serializer(), bytes.toString(Charsets.UTF_8)) }.getOrNull()?.let { s ->
                val cert = unb64(s.cert)
                val key = unb64(s.key)
                if (cert != null && key != null) Identity.restore(s.deviceId, cert, key)?.let { return it to true }
            }
        }
        val id = Identity.generate()
        val ok = store.write(json.encodeToString(Stored.serializer(), Stored(id.deviceId, b64(id.certDer), b64(id.keyPkcs8()))).toByteArray())
        return id to ok
    }
}

/**
 * A paired device: name, type, the pinned certificate, where it was last seen (to find it again by address),
 * and the plugins turned off for it. Same fields as LinkCtrl for Linux's devices.json.
 */
@Serializable
data class Known(
    val id: String,
    val name: String = "",
    /** desktop, laptop, phone, tablet or tv. */
    val kind: String = "",
    /** The pinned certificate (DER, base64). */
    val cert: String = "",
    @SerialName("last_ip") val lastIp: String = "",
    @SerialName("tcp_port") val tcpPort: Int = 0,
    @SerialName("last_seen") val lastSeen: Long = 0,
    @SerialName("paired_at") val pairedAt: Long = 0,
    /** Plugin keys turned off for this device. */
    val disabled: List<String> = emptyList(),
) {
    fun certDer(): ByteArray = unb64(cert) ?: ByteArray(0)
    fun enabled(plugin: String) = plugin.isEmpty() || plugin !in disabled
}

/** The paired devices, sealed at rest. */
class DeviceStore(dir: File, keys: DataKeyStore) {
    private val store = SealedStore(File(dir, "devices.json"), keys)
    private val serializer = ListSerializer(Known.serializer())
    private val state = MutableStateFlow<List<Known>>(emptyList())
    val list: StateFlow<List<Known>> = state

    /** Reads them (off the main thread: the first read asks the secure hardware for the data key). */
    fun load() {
        state.value = store.read()?.let { runCatching { json.decodeFromString(serializer, it.toString(Charsets.UTF_8)) }.getOrNull() } ?: emptyList()
    }

    fun get(id: String): Known? = state.value.firstOrNull { it.id == id }

    @Synchronized
    fun update(id: String, f: (Known) -> Known) {
        val all = state.value.toMutableList()
        val i = all.indexOfFirst { it.id == id }
        if (i >= 0) all[i] = f(all[i]) else all += f(Known(id))
        save(all)
    }

    @Synchronized
    fun remove(id: String) = save(state.value.filter { it.id != id })

    @Synchronized
    fun clear() {
        state.value = emptyList()
        store.delete()
    }

    private fun save(all: List<Known>) {
        state.value = all
        store.write(json.encodeToString(serializer, all).toByteArray())
    }

    /** What the engine needs: paired devices' certificates. */
    fun trusted(): Map<String, ByteArray> = state.value.filter { it.cert.isNotEmpty() }.associate { it.id to it.certDer() }

    companion object {
        fun b64(b: ByteArray) = com.vknxworks.linkctrl.data.b64(b)
    }
}
