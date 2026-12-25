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

/** What reading a sealed file gave: [bytes], or nothing because there is no file, or (then [shut]) because it can't be opened. */
internal class Found(val bytes: ByteArray?, val shut: Boolean = false)

/**
 * A file sealed with the data key. One that can't be opened (the key doesn't answer, or is gone) is never written over,
 * moved or deleted by itself: see [LinkData].
 */
internal class SealedStore(private val file: File, private val keys: DataKeyStore) {
    private val tmp = File(file.path + ".tmp")
    val exists get() = file.exists()

    fun read(from: File = file): Found {
        if (!from.exists()) return Found(null)
        val bytes = runCatching { from.readBytes() }.getOrNull() ?: return Found(null, shut = true)
        if (!SealedFile.isSealed(bytes)) return Found(bytes)
        for (key in listOfNotNull(keys.get(create = false)) + if (from != file) keys.older() else emptyList()) {
            runCatching { SealedFile.open(key, bytes) }.onSuccess { return Found(it) }
        }
        return Found(null, shut = true)
    }

    fun write(plain: ByteArray): Boolean {
        val key = keys.get(create = true) ?: return false
        val sealed = SealedFile.sealChecked(key, plain) ?: return false
        return runCatching { SealedFile.writeAtomic(file, tmp, sealed) }.isSuccess
    }

    /** The files kept aside, by what their name ends in; "" is the one earlier versions made. */
    fun asides(): Map<String, File> = file.parentFile?.listFiles().orEmpty().filter { it.name.startsWith(file.name + ASIDE) }
        .associateBy { it.name.removePrefix(file.name + ASIDE) }

    fun setAside(end: String): Boolean = !file.exists() || file.renameTo(File(file.path + ASIDE + end))

    fun bringBack(aside: File): Boolean = !file.exists() && aside.renameTo(file)

    /** False when a file stayed. */
    fun delete(): Boolean {
        file.delete()
        tmp.delete()
        asides().values.forEach { it.delete() }
        return !file.exists() && !tmp.exists() && asides().isEmpty()
    }

    private companion object {
        const val ASIDE = ".unreadable"
    }
}

/**
 * This phone's identity and the paired devices, read together: a device only knows this phone by the identity it was
 * paired with, so one without the other is worth nothing.
 *
 * When they can't be opened (the phone's secure storage doesn't answer, or lost the key in a system update), nothing
 * changes and no other identity is made: [open] says no, and is asked again later. Only [startAgain], your own choice,
 * keeps them aside and makes a new identity. If they ever open again they come back, as long as nothing was paired since.
 */
class LinkData(private val dir: File, private val keys: DataKeyStore) {
    val devices = DeviceStore(dir, keys)
    private val identities = IdentityStore(dir, keys)

    /** The identity (second: false when it couldn't be saved), with [devices] filled; or null when they can't be opened. */
    @Synchronized
    fun open(): Pair<Identity, Boolean>? {
        // Earlier versions moved what they couldn't open aside by themselves, also when the key only didn't answer.
        if (!identities.sealed.exists) identities.sealed.asides()[""]?.let { old ->
            if (identities.sealed.bringBack(old) && !devices.sealed.exists) devices.sealed.asides()[""]?.let(devices.sealed::bringBack)
        }
        if (!devices.load()) return null
        val mine = identities.load()
        if (mine.shut) return null
        if (devices.list.value.isEmpty()) older()?.let { return it to true }
        mine.identity?.let { return it to true }
        val new = Identity.generate()
        if (identities.save(new)) return new to true
        // Nothing here is sealed with the data key, so one that is lost can make way (it is kept aside too).
        return new to (keys.state == DataKeyStore.State.LOST && !devices.sealed.exists && keys.startNew() != null && identities.save(new))
    }

    /** An identity with its devices that was kept aside and opens again: put back. The newest first. */
    private fun older(): Identity? {
        val all = devices.sealed.asides()
        for ((end, file) in identities.sealed.asides().toList().sortedByDescending { it.first }) {
            val list = all[end]?.let { devices.read(it) }.orEmpty()
            val id = identities.read(file).identity
            if (id == null || list.isEmpty()) continue
            // The devices last: cut off in between, this is done again at the next start.
            if (!identities.save(id) || !devices.replace(list)) return null
            file.delete()
            all[end]?.delete()
            return id
        }
        return null
    }

    /** What [open] couldn't open may only be waiting for the phone's secure storage to answer. */
    val busy: Boolean get() = keys.state == DataKeyStore.State.BUSY

    /** The next [open] asks the secure storage again, however short ago it failed. */
    fun again() = keys.reset()

    /** Your choice: keeps what can't be opened aside, for a new identity and an empty list. False: nothing was started. */
    @Synchronized
    fun startAgain(): Boolean {
        var time = System.currentTimeMillis()
        while (listOf(identities.sealed, devices.sealed).any { "-$time" in it.asides() }) time++
        // The identity last: until it has gone, the next start still says that something can't be opened.
        return keys.startNew() != null && devices.sealed.setAside("-$time") && identities.sealed.setAside("-$time")
    }

    /** "Forgot PIN?": the devices go, and with them everything kept aside. False when something stayed. */
    @Synchronized
    fun forget(): Boolean {
        val shut = identities.load().shut
        var gone = devices.clear()
        identities.sealed.asides().values.forEach { it.delete() }
        if (identities.sealed.asides().isNotEmpty()) gone = false
        if (shut) {
            if (!identities.sealed.delete()) gone = false
            keys.startNew()
        }
        return gone
    }
}

/**
 * This phone's KDE Connect identity: its device ID and certificate, and the private key, all sealed with the
 * data key (whose own key lives in the Android Keystore), so a copy of the app's files alone can't pose as this
 * phone. Paired devices pin the certificate, so it stays the same: a new one means pairing again everywhere.
 */
internal class IdentityStore(dir: File, keys: DataKeyStore) {
    @Serializable
    private data class Stored(@SerialName("device_id") val deviceId: String, val cert: String, val key: String)

    internal class Loaded(val identity: Identity?, val shut: Boolean)

    private val file = File(dir, "identity.json")
    internal val sealed = SealedStore(file, keys)

    internal fun load(): Loaded = read(file)

    internal fun read(from: File): Loaded {
        val found = sealed.read(from)
        val bytes = found.bytes ?: return Loaded(null, found.shut)
        val id = runCatching {
            val s = json.decodeFromString(Stored.serializer(), bytes.toString(Charsets.UTF_8))
            Identity.restore(s.deviceId, unb64(s.cert)!!, unb64(s.key)!!)
        }.getOrNull()
        // Something is there and it isn't an identity: kept, like one that can't be opened.
        return Loaded(id, shut = id == null)
    }

    internal fun save(id: Identity): Boolean =
        sealed.write(json.encodeToString(Stored.serializer(), Stored(id.deviceId, b64(id.certDer), b64(id.keyPkcs8()))).toByteArray())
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

/** The paired devices, sealed at rest. Made and read by [LinkData]. */
class DeviceStore internal constructor(dir: File, keys: DataKeyStore) {
    private val file = File(dir, "devices.json")
    internal val sealed = SealedStore(file, keys)
    private val serializer = ListSerializer(Known.serializer())
    private val state = MutableStateFlow<List<Known>>(emptyList())
    val list: StateFlow<List<Known>> = state

    /** Told when a change couldn't be saved (it lasts until the app stops). */
    var onNotSaved: () -> Unit = {}

    /** Reads them (off the main thread: the first read asks the secure hardware for the data key). False: they can't be opened. */
    internal fun load(): Boolean {
        val list = read(file) ?: return false
        state.value = list
        return true
    }

    /** The devices in [from] (none when there is no file), or null when it can't be opened. */
    internal fun read(from: File): List<Known>? {
        val found = sealed.read(from)
        val bytes = found.bytes ?: return if (found.shut) null else emptyList()
        return runCatching { json.decodeFromString(serializer, bytes.toString(Charsets.UTF_8)) }.getOrNull()
    }

    internal fun replace(all: List<Known>): Boolean = write(all).also { if (it) state.value = all }

    private fun write(all: List<Known>) = sealed.write(json.encodeToString(serializer, all).toByteArray())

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
    fun clear(): Boolean {
        state.value = emptyList()
        return sealed.delete()
    }

    private fun save(all: List<Known>) {
        state.value = all
        if (!write(all)) onNotSaved()
    }

    /** What the engine needs: paired devices' certificates. */
    fun trusted(): Map<String, ByteArray> = state.value.filter { it.cert.isNotEmpty() }.associate { it.id to it.certDer() }

    companion object {
        fun b64(b: ByteArray) = com.vknxworks.linkctrl.data.b64(b)
    }
}
