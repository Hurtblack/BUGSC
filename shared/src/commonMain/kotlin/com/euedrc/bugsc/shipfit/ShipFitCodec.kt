package com.euedrc.bugsc.shipfit

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.*

data class ShipFitPayload(val ship: String, val slots: Map<String, String>)

sealed class DecodeResult {
    data class Success(val payload: ShipFitPayload) : DecodeResult()
    data class Error(val code: String, val message: String) : DecodeResult()
}

object ShipFitCodec {
    const val MAX_TEXT_LENGTH = 256 * 1024
    private const val MAX_BYTES = 64 * 1024
    private const val MAX_SLOTS = 256
    private const val MAX_ID = 256
    private const val MAX_DEPTH = 16
    private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    private val codeRegex = Regex("""BUGFIT\s*:\s*v1\s*:\s*([A-Za-z0-9_-]+={0,2})""", RegexOption.IGNORE_CASE)
    private val paramRegex = Regex("""[?&](?:code|fit)=([^&#\s]+)""", RegexOption.IGNORE_CASE)
    private val whitespace = Regex("""\s+""")

    fun encode(payload: ShipFitPayload): String {
        require(payload.ship.isNotBlank() && payload.ship.length <= MAX_ID && payload.slots.size <= MAX_SLOTS)
        require(payload.slots.all { (k, v) -> k.isNotBlank() && v.isNotBlank() && k.length <= MAX_ID && v.length <= MAX_ID })
        val bytes = buildJsonObject {
            put("ship", payload.ship)
            put("s", buildJsonObject { payload.slots.forEach { (k, v) -> put(k, v) } })
        }.toString().encodeToByteArray()
        require(bytes.size <= MAX_BYTES)
        return "BUGFIT:v1:" + base64.encode(bytes)
    }

    fun decode(code: String): DecodeResult {
        if (code.length > MAX_TEXT_LENGTH) return limit()
        val parts = extract(code).split(':', limit = 4)
        if (parts.size != 3 || parts[0] != "BUGFIT") return DecodeResult.Error("INVALID_PREFIX", "不是有效的 BUGFIT 配船码")
        if (parts[1] != "v1") return DecodeResult.Error("UNSUPPORTED_VERSION", "不支持该配船码版本")
        val encoded = parts[2]
        if (encoded.length > (MAX_BYTES + 2) / 3 * 4) return limit()
        val bytes = try { base64.decode(encoded) }
        catch (_: IllegalArgumentException) { return DecodeResult.Error("INVALID_BASE64", "配船码损坏（Base64 解析失败）") }
        if (bytes.size > MAX_BYTES) return limit()
        val json = bytes.decodeToString()
        validateBeforeParsing(json)?.let { return it }
        val obj = try { Json.parseToJsonElement(json) as? JsonObject }
        catch (_: IllegalArgumentException) { null }
            ?: return invalidJson()
        val ship = obj["ship"]?.optStringOrNull() ?: return shape()
        val slots = obj["s"] as? JsonObject ?: return shape()
        if (ship.isBlank()) return shape()
        if (ship.length > MAX_ID || slots.size > MAX_SLOTS) return limit()
        val result = linkedMapOf<String, String>()
        for ((key, value) in slots) {
            val id = value.optStringOrNull() ?: return shape()
            if (key.isBlank() || id.isBlank()) return shape()
            if (key.length > MAX_ID || id.length > MAX_ID) return limit()
            result[key] = id
        }
        return DecodeResult.Success(ShipFitPayload(ship, result))
    }

    // Android optString delegates scalars to String.valueOf; nested values use Android's JSONStringer.
    private fun JsonElement.optStringOrNull(): String? = try { legacyString() }
    catch (_: ArithmeticException) { null }

    private fun JsonElement.legacyString(nested: Boolean = false): String = when (this) {
        is JsonArray -> joinToString(",", "[", "]") { it.legacyString(nested = true) }
        is JsonObject -> entries.joinToString(",", "{", "}") { (k, v) ->
            androidQuote(k) + ":" + v.legacyString(nested = true)
        }
        is JsonPrimitive -> when {
            isString -> if (nested) androidQuote(content) else content
            this == JsonNull || booleanOrNull != null -> content
            else -> legacyNumber(content, nested)
        }
    }

    private fun androidQuote(value: String) = JsonPrimitive(value).toString().replace("/", "\\/")

    private fun legacyNumber(literal: String, nested: Boolean): String {
        literal.toLongOrNull()?.let { return it.toString() }
        val number = literal.toDoubleOrNull() ?: return literal
        // JSONArray accepts overflow while parsing, but JSONStringer cannot serialize that array as an ID.
        if (!number.isFinite()) throw ArithmeticException("Non-finite JSON number")
        if (nested) {
            if (number.toBits() == (-0.0).toBits()) return "-0"
            val integer = number.toLong()
            if (number == integer.toDouble()) return integer.toString()
        }
        return number.toString()
    }
    private fun limit() = DecodeResult.Error("LIMIT_EXCEEDED", "配船码超过允许的大小、槽位数量或嵌套深度")
    private fun invalidJson() = DecodeResult.Error("INVALID_JSON", "配船码损坏（JSON 解析失败）")
    private fun shape() = DecodeResult.Error("INVALID_SHAPE", "配船码缺少有效的船只或槽位键值")

    private fun extract(raw: String): String {
        val normalized = raw.trim().replace('：', ':')
        paramRegex.find(normalized)?.let { return decodeQuery(it.groupValues[1]).replace('：', ':') }
        codeRegex.find(normalized)?.let { return "BUGFIT:v1:" + it.groupValues[1] }
        return normalized.replace(whitespace, "")
    }

    // URLDecoder decodes adjacent percent bytes as UTF-8 and leaves the entire input intact on bad % escapes.
    private fun decodeQuery(value: String): String {
        if ('%' !in value) return value.replace('+', ' ')
        val bytes = ByteArray(value.length / 3)
        return buildString {
            var i = 0
            while (i < value.length) {
                if (value[i] != '%') {
                    append(if (value[i] == '+') ' ' else value[i])
                    i++
                } else {
                    var count = 0
                    while (i < value.length && value[i] == '%') {
                        if (i + 2 >= value.length) return value
                        val high = value[i + 1].digitToIntOrNull(16) ?: return value
                        val low = value[i + 2].digitToIntOrNull(16) ?: return value
                        bytes[count++] = (high * 16 + low).toByte()
                        i += 3
                    }
                    append(bytes.decodeToString(endIndex = count))
                }
            }
        }
    }

    private fun validateBeforeParsing(json: String): DecodeResult.Error? {
        var depth = 0
        var quoted = false
        var escaped = false
        for ((index, c) in json.withIndex()) {
            if (quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{', '[' -> if (++depth > MAX_DEPTH) return limit()
                '}', ']' -> if (depth > 0) depth--
                ':' -> if (nonFiniteMember(json, index + 1)) return invalidJson()
            }
        }
        return null
    }

    // JSONObject.put checks each numeric member immediately, even if a later duplicate key overwrites it.
    private fun nonFiniteMember(json: String, valueStart: Int): Boolean {
        var start = valueStart
        while (start < json.length && json[start].isWhitespace()) start++
        if (start == json.length || json[start] !in "-+.0123456789IN") return false
        var end = start
        while (end < json.length && (json[end].isLetterOrDigit() || json[end] in "-+.")) end++
        return json.substring(start, end).toDoubleOrNull()?.isFinite() == false
    }
}
