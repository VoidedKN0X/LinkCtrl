package com.vknxworks.linkctrl.data

import com.vknxworks.linkctrl.net.Packet
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/**
 * The parts of the plugins that are pure logic (no Android): which plugin a packet belongs to, the other
 * device's media players, audio outputs and commands, typing, calls, vCards and text messages. Ported from
 * LinkCtrl for Linux with its tests.
 */
object Plugins {
    /** The plugins you can turn off per device (keys as on Linux). */
    val KEYS = listOf("battery", "clipboard", "notifications", "share", "ping", "findmyphone", "mpris", "runcommand", "input", "volume", "sms", "telephony", "contacts", "connectivity")

    /**
     * What a newly paired device may not do until you say so: read and send your text messages, read your
     * contacts, be controlled from this phone (remote input, run commands) and write to this phone's clipboard.
     * Asked right after pairing; devices paired before keep what they had.
     */
    val NEW_PAIRING_OFF = listOf("sms", "contacts", "input", "runcommand", CLIPBOARD_RECEIVE)

    /** A per-device switch of its own: the other device's clipboard coming to this phone (the "clipboard" plugin covers both ways). */
    const val CLIPBOARD_RECEIVE = "clipboard_receive"

    /** Which per-device plugin a packet type belongs to. */
    fun pluginOf(kind: String): String {
        val k = kind.removePrefix("kdeconnect.").substringBefore('.')
        return when (k) {
            "battery" -> "battery"
            "clipboard" -> "clipboard"
            "notification" -> "notifications"
            "share" -> "share"
            "ping" -> "ping"
            "findmyphone" -> "findmyphone"
            "mpris" -> "mpris"
            "runcommand" -> "runcommand"
            "mousepad", "presenter" -> "input"
            "systemvolume" -> "volume"
            "sms" -> "sms"
            "telephony" -> "telephony"
            "contacts" -> "contacts"
            "connectivity_report" -> "connectivity"
            else -> ""
        }
    }

    /** Text or a link: a link (no spaces, http/https) goes as a link (the other side opens it), anything else as text. */
    fun shareBody(text: String): Pair<String, String>? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val isUrl = t.none { it.isWhitespace() } && (t.startsWith("http://") || t.startsWith("https://"))
        return if (isUrl) "url" to t else "text" to t
    }

    /** Links another device may open here. */
    fun openableUrl(url: String): Boolean = listOf("http://", "https://", "mailto:", "tel:", "geo:").any { url.startsWith(it) }

    /** The first http(s) link in a text. */
    fun firstLink(text: String): String? = Regex("""https?://[^\s<>"']+""").find(text)?.value?.trimEnd('.', ',', ')', ';', '!', '?')
}

// ---------------------------------------------------------------- media players on the other device

data class Player(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    /** Position and length in ms; [posAt] is when the position was reported (elapsed ms). */
    val pos: Long = 0,
    val posAt: Long = 0,
    val length: Long = 0,
    val volume: Long = 0,
    val canPlay: Boolean = false,
    val canPause: Boolean = false,
    val canNext: Boolean = false,
    val canPrev: Boolean = false,
    val canSeek: Boolean = false,
    val artUrl: String = "",
    val art: ByteArray? = null,
) {
    /** Where playback is now, counting the time since it was reported. */
    fun positionNow(now: Long): Long {
        if (!playing || posAt <= 0) return pos
        val p = pos + (now - posAt)
        return if (length > 0) minOf(p, length) else p
    }
}

/** A paired device's players. */
data class RemoteMedia(val players: List<String> = emptyList(), val current: String = "", val state: Map<String, Player> = emptyMap()) {
    val player: Player? get() = state[current]

    /**
     * An mpris packet from the device: the new state, and what to ask for (players we know nothing about,
     * album art that changed).
     */
    fun apply(p: Packet, art: ByteArray?, now: Long): Pair<RemoteMedia, List<Packet>> {
        val requests = mutableListOf<Packet>()
        var r = this
        if (p.bool("transferringAlbumArt")) {
            val name = p.string("player")
            val pl = state[name]
            if (art != null && pl != null && pl.artUrl == p.string("albumArtUrl")) r = r.copy(state = state + (name to pl.copy(art = art)))
            return r to requests
        }
        (p.body["playerList"] as? JsonArray)?.let { arr ->
            val list = arr.mapNotNull { (it as? JsonPrimitive)?.takeIf { x -> x.isString }?.content }
            for (pl in list) if (pl !in r.state) requests += Packet.of("kdeconnect.mpris.request", "player" to pl, "requestNowPlaying" to true, "requestVolume" to true)
            r = r.copy(players = list, state = r.state.filterKeys { it in list }, current = if (r.current in list) r.current else list.firstOrNull() ?: "")
        }
        val name = p.str("player")
        if (name != null) {
            var pl = r.state[name] ?: Player()
            p.str("title")?.let { pl = pl.copy(title = it) }
            p.str("artist")?.let { pl = pl.copy(artist = it) }
            p.str("album")?.let { pl = pl.copy(album = it) }
            if (p.has("isPlaying")) pl = pl.copy(playing = p.bool("isPlaying"))
            p.int("pos")?.let { pl = pl.copy(pos = it, posAt = now) }
            p.int("length")?.let { pl = pl.copy(length = it) }
            p.int("volume")?.let { pl = pl.copy(volume = it) }
            if (p.has("canPlay")) pl = pl.copy(canPlay = p.bool("canPlay"))
            if (p.has("canPause")) pl = pl.copy(canPause = p.bool("canPause"))
            if (p.has("canGoNext")) pl = pl.copy(canNext = p.bool("canGoNext"))
            if (p.has("canGoPrevious")) pl = pl.copy(canPrev = p.bool("canGoPrevious"))
            if (p.has("canSeek")) pl = pl.copy(canSeek = p.bool("canSeek"))
            p.str("albumArtUrl")?.let { url ->
                if (url != pl.artUrl) {
                    pl = pl.copy(artUrl = url, art = null)
                    if (url.isNotEmpty()) requests += Packet.of("kdeconnect.mpris.request", "player" to name, "albumArtUrl" to url)
                }
            }
            r = r.copy(state = r.state + (name to pl))
        }
        return r to requests
    }
}

// ---------------------------------------------------------------- audio outputs

data class Sink(val name: String, val description: String = "", val volume: Long = 0, val max: Long = 65536, val muted: Boolean = false, val enabled: Boolean = false) {
    fun json() = Packet.obj("name" to name, "description" to description, "volume" to volume, "maxVolume" to max, "muted" to muted, "enabled" to enabled)

    companion object {
        fun from(o: JsonObject): Sink? {
            val name = (o["name"] as? JsonPrimitive)?.content ?: return null
            fun l(k: String) = (o[k] as? JsonPrimitive)?.longOrNull
            fun b(k: String) = (o[k] as? JsonPrimitive)?.booleanOrNull
            return Sink(name, (o["description"] as? JsonPrimitive)?.content ?: "", l("volume") ?: 0, l("maxVolume") ?: 65536, b("muted") ?: false, b("enabled") ?: false)
        }

        /** The device's outputs after a systemvolume packet: a whole list, or a change to one. */
        fun apply(list: List<Sink>, p: Packet): List<Sink> {
            (p.body["sinkList"] as? JsonArray)?.let { a -> return a.mapNotNull { (it as? JsonObject)?.let(::from) } }
            val name = p.str("name") ?: return list
            if (list.none { it.name == name }) return list
            val makeDefault = p.has("enabled") && p.bool("enabled")
            return list.map { s ->
                var x = s
                if (s.name == name) {
                    p.int("volume")?.let { x = x.copy(volume = it) }
                    if (p.has("muted")) x = x.copy(muted = p.bool("muted"))
                }
                if (makeDefault) x = x.copy(enabled = s.name == name)
                x
            }
        }
    }
}

// ---------------------------------------------------------------- run commands

data class RemoteCommand(val key: String, val name: String, val command: String)

object Commands {
    /** The device's command list: a JSON object in a string (or an object), {key: {name, command}}, by name. */
    fun parse(p: Packet): List<RemoteCommand>? {
        val raw = p.body["commandList"] ?: return null
        val o = when {
            raw is JsonPrimitive && raw.isString -> runCatching { Json.parseToJsonElement(raw.content) as? JsonObject }.getOrNull()
            raw is JsonObject -> raw
            else -> null
        } ?: return emptyList()
        return o.entries.map { (k, v) ->
            val c = v as? JsonObject
            RemoteCommand(k, (c?.get("name") as? JsonPrimitive)?.content ?: k, (c?.get("command") as? JsonPrimitive)?.content ?: "")
        }.sortedBy { it.name.lowercase() }
    }
}

// ---------------------------------------------------------------- typing on the computer

object Typing {
    /**
     * What changed in the text field, as keys for the computer: backspaces for what went away at the end, then
     * the new characters (by code point, so emoji go as one key).
     */
    fun diff(old: String, now: String): Pair<Int, List<String>> {
        val a = old.codePoints().toArray()
        val b = now.codePoints().toArray()
        var common = 0
        while (common < a.size && common < b.size && a[common] == b[common]) common++
        return (a.size - common) to b.drop(common).map { String(Character.toChars(it)) }
    }

    /** KDE Connect's special keys. */
    const val BACKSPACE = 1
    const val TAB = 2
    const val LEFT = 4
    const val UP = 5
    const val RIGHT = 6
    const val DOWN = 7
    const val PAGE_UP = 8
    const val PAGE_DOWN = 9
    const val HOME = 10
    const val END = 11
    const val ENTER = 12
    const val ESCAPE = 14
    const val F5 = 25
}

// ---------------------------------------------------------------- calls

/**
 * Incoming calls as KDE Connect reports them: "ringing", then "talking" when answered (the ringing one
 * cancelled), and "missedCall" when one rang without being answered.
 */
class CallTracker {
    private var number = ""
    private var rang = false
    private var talked = false
    private var lastEvent = ""

    /** (event, number, isCancel) for each packet to send. States: 0 idle, 1 ringing, 2 off the hook. */
    fun onState(state: Int, incomingNumber: String?): List<Triple<String, String, Boolean>> {
        val out = mutableListOf<Triple<String, String, Boolean>>()
        if (!incomingNumber.isNullOrEmpty()) number = incomingNumber
        when (state) {
            1 -> if (!rang) {
                rang = true
                lastEvent = "ringing"
                out += Triple("ringing", number, false)
            }
            2 -> if (rang && !talked) {
                talked = true
                out += Triple(lastEvent, number, true)
                lastEvent = "talking"
                out += Triple("talking", number, false)
            }
            0 -> {
                if (lastEvent.isNotEmpty()) out += Triple(lastEvent, number, true)
                if (rang && !talked) out += Triple("missedCall", number, false)
                number = ""
                rang = false
                talked = false
                lastEvent = ""
            }
        }
        return out
    }

    val active: Boolean get() = rang
}

// ---------------------------------------------------------------- vCards

object Vcard {
    /** A vCard property's value (the first), ignoring parameters (TEL;TYPE=cell:…). */
    fun field(vcard: String, name: String): String? = fields(vcard, name).firstOrNull()

    fun fields(vcard: String, name: String): List<String> = vcard.lines().mapNotNull { l ->
        val i = l.indexOf(':')
        if (i < 0) return@mapNotNull null
        val k = l.substring(0, i).substringBefore(';')
        if (k.equals(name, ignoreCase = true)) l.substring(i + 1).trim() else null
    }

    /** REV:2024-01-02T03:04:05Z (or 20240102T030405Z, or a number) as milliseconds. */
    fun revMs(r: String): Long {
        r.toLongOrNull()?.let { return it }
        val iso = if (r.length == 16 && !r.contains('-')) {
            "${r.substring(0, 4)}-${r.substring(4, 6)}-${r.substring(6, 8)}T${r.substring(9, 11)}:${r.substring(11, 13)}:${r.substring(13, 15)}Z"
        } else {
            r
        }
        return runCatching { Instant.parse(iso).toEpochMilli() }.getOrElse {
            runCatching { LocalDateTime.parse(iso.removeSuffix("Z"), DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrDefault(0L)
        }
    }

    fun digits(n: String) = n.filter { it in '0'..'9' }

    /** Whether two phone numbers are the same (on their last 9 digits). */
    fun sameNumber(a: String, b: String): Boolean {
        val x = digits(a)
        val y = digits(b)
        if (x.length < 4 || y.length < 4) return false
        return y.endsWith(x.takeLast(9)) || x.endsWith(y.takeLast(9))
    }

    /**
     * A vCard as KDE Connect's Android app sends it: without its REV line, then the computer's ID line and the
     * timestamp, before END:VCARD.
     */
    fun forDevice(vcard: String, uid: String, rev: Long, device: String): String {
        val base = vcard.trimEnd().removeSuffix("END:VCARD").trimEnd().lines().filter { !it.startsWith("REV:") }.joinToString("\n")
        return "$base\nX-KDECONNECT-ID-DEV-$device:$uid\nREV:$rev\nEND:VCARD"
    }
}

// ---------------------------------------------------------------- text messages

/** A text message as KDE Connect's SMS plugin sends it. */
data class Sms(
    val id: Long,
    val thread: Long,
    val body: String,
    val incoming: Boolean,
    val timeMs: Long,
    val read: Boolean,
    val addresses: List<String>,
    val subId: Long = 0,
) {
    fun json(): JsonObject = Packet.obj(
        "event" to (1 or if (addresses.size > 1) 2 else 0),
        "body" to body,
        "addresses" to addresses.map { mapOf("address" to it) },
        "date" to timeMs,
        "type" to if (incoming) 1 else 2,
        "read" to if (read) 1 else 0,
        "thread_id" to thread,
        "_id" to id,
        "sub_id" to subId,
    )

    companion object {
        fun packet(list: List<Sms>) = Packet.of("kdeconnect.sms.messages", "version" to 2, "messages" to list.map { it.json() })

        /** Who a send request is for: its addresses (or the older single phoneNumber). */
        fun recipients(p: Packet): List<String> {
            val list = (p.body["addresses"] as? JsonArray)?.mapNotNull { ((it as? JsonObject)?.get("address") as? JsonPrimitive)?.content }?.filter { it.isNotBlank() }.orEmpty()
            return list.ifEmpty { listOfNotNull(p.str("phoneNumber")?.takeIf { it.isNotBlank() }) }
        }
    }
}
