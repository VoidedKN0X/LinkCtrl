package com.vknxworks.linkctrl.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * KDE Connect network packets: one JSON object per line,
 * `{"id": <ms>, "type": "kdeconnect.ping", "body": {…}, "payloadSize": n, "payloadTransferInfo": {"port": p}}`.
 */
data class Packet(
    val kind: String,
    val body: JsonObject = JsonObject(emptyMap()),
    /** The payload's size (-1: a stream of unknown length) when the packet comes with one. */
    val payloadSize: Long? = null,
    val payloadPort: Int? = null,
) {
    /** The line to send, with its newline. */
    fun toLine(now: Long = System.currentTimeMillis()): ByteArray {
        val o = buildJsonObject {
            put("id", now)
            put("type", kind)
            put("body", body)
            if (payloadSize != null) {
                put("payloadSize", payloadSize)
                put("payloadTransferInfo", buildJsonObject { if (payloadPort != null) put("port", payloadPort) })
            }
        }
        return (o.toString() + "\n").toByteArray(Charsets.UTF_8)
    }

    fun str(k: String): String? = (body[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    fun string(k: String): String = str(k) ?: ""
    fun bool(k: String): Boolean = (body[k] as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.isString && it.content == "true") } ?: false
    fun int(k: String): Long? = (body[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { p ->
        p.longOrNull ?: p.doubleOrNull?.toLong() ?: if (p.isString) p.content.trim().toLongOrNull() else null
    }
    fun has(k: String): Boolean = body.containsKey(k)
    fun strings(k: String): List<String> = (body[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList()

    companion object {
        const val PROTOCOL_VERSION = 8
        const val IDENTITY = "kdeconnect.identity"
        const val PAIR = "kdeconnect.pair"

        private val json = Json { ignoreUnknownKeys = true }

        fun parse(line: ByteArray): Packet? = parse(line.toString(Charsets.UTF_8))

        fun parse(line: String): Packet? {
            val v = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return null
            val kind = (v["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            if (kind.isEmpty()) return null
            val body = v["body"] as? JsonObject ?: JsonObject(emptyMap())
            val info = v["payloadTransferInfo"] as? JsonObject
            val port = (info?.get("port") as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }
                ?.takeIf { it in 0..65535 }?.toInt()
            val size = (v["payloadSize"] as? JsonPrimitive)?.longOrNull
            return Packet(kind, body, if (port != null) (size ?: -1L) else null, port)
        }

        /** A packet with [body] built in place. */
        fun of(kind: String, vararg pairs: Pair<String, Any?>): Packet = Packet(kind, obj(*pairs))

        /** A JSON object from Kotlin values (String, Number, Boolean, JsonElement, lists, maps, null). */
        fun obj(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.associate { (k, v) -> k to toJson(v) })

        fun toJson(v: Any?): JsonElement = when (v) {
            null -> JsonNull
            is JsonElement -> v
            is String -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            is Boolean -> JsonPrimitive(v)
            is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to toJson(x) })
            is Iterable<*> -> JsonArray(v.map { toJson(it) })
            is Array<*> -> JsonArray(v.map { toJson(it) })
            else -> JsonPrimitive(v.toString())
        }

        /** Device IDs as KDE Connect accepts them: 32 to 38 of [a-zA-Z0-9_-]. */
        fun validDeviceId(id: String): Boolean =
            id.length in 32..38 && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }

        /** Device names without the characters KDE Connect strips, at most 32 characters. */
        fun filterName(s: String): String =
            s.filter { it !in "\"',;:.!?()[]<>" }.let { f -> f.codePoints().limit(32).toArray().let { String(it, 0, it.size) } }.trim()
    }
}
