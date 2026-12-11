package com.euedrc.bugsc.data

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.*

/** Legacy Android JSON subset: deliberately readable without accepting it as new input. */
object BugStorageCodec {
    fun encode(bugs: List<Bug>): String = JsonArray(bugs.map(::toJson)).toString()
    fun decode(text: String): List<Bug> = Json.parseToJsonElement(text).jsonArray.map { fromJson(it.jsonObject) }
    internal fun toJson(b: Bug): JsonObject = buildJsonObject {
        put("id", b.id); put("title", b.title); put("summary", b.summary)
        put("description", b.description); put("notes", b.notes); put("severity", b.severity)
        put("updatedAt", b.updatedAt)
        put("typeTags", strings(b.typeTags)); put("steps", strings(b.steps))
        put("hardware", buildJsonObject {
            put("gpuVendors", strings(b.hardware.gpuVendors)); put("cpuVendors", strings(b.hardware.cpuVendors))
            put("vramMinGB", b.hardware.vramMinGB); put("ramMinGB", b.hardware.ramMinGB)
        })
    }
    private fun strings(values: List<String>) = JsonArray(values.map(::JsonPrimitive))
    internal fun fromJson(j: JsonObject): Bug {
        fun str(key: String, default: String = "") = j[key]?.jsonPrimitive?.contentOrNull ?: default
        fun list(o: JsonObject, key: String) = (o[key] as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList()
        val h = (j["hardware"] as? JsonObject) ?: JsonObject(emptyMap())
        return Bug(str("id"), str("title"), str("summary"), str("description"), list(j,"typeTags"),
            str("severity", "medium"), Hardware(list(h,"gpuVendors").ifEmpty { listOf("Any") },
                h["vramMinGB"]?.jsonPrimitive?.intOrNull ?: 0, h["ramMinGB"]?.jsonPrimitive?.intOrNull ?: 0,
                list(h,"cpuVendors").ifEmpty { listOf("Any") }), list(j,"steps"), str("notes"),
            j["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L)
    }
}

object BugShareCodec {
    const val MAX_CODE_LENGTH = 262144
    fun encode(bug: Bug, now: Long): String {
        BugSubmission.validate(bug)
        val payload = buildJsonObject {
            put("version", 1); put("type", "bug-share"); put("exportedAt", now)
            put("bug", BugStorageCodec.toJson(bug))
        }
        return ("BUG|" + Base64.encode(payload.toString().encodeToByteArray())).also {
            require(it.length <= MAX_CODE_LENGTH) { "分享码过长" }
        }
    }
    fun decode(code: String): Bug {
        require(code.length <= MAX_CODE_LENGTH) { "分享码过长" }
        val raw = code.trim()
        require(raw.startsWith("BUG|")) { "分享码格式错误" }
        return try {
            val j = Json.parseToJsonElement(Base64.decode(raw.substring(4)).decodeToString(throwOnInvalidSequence = true)).jsonObject
            require(j["version"]?.jsonPrimitive?.intOrNull == 1 && j["type"]?.jsonPrimitive?.content == "bug-share") { "分享码版本或类型无效" }
            val payload = j.getValue("bug").jsonObject
            validateShape(payload)
            BugStorageCodec.fromJson(payload).also { BugSubmission.validate(it) }
        } catch (e: Exception) { throw IllegalArgumentException("分享码内容无效", e) }
    }
    private fun validateShape(j: JsonObject) {
        fun string(o: JsonObject, key: String, required: Boolean = false) {
            val value = o[key]
            require((value == null && !required) || (value is JsonPrimitive && value.isString))
        }
        fun strings(o: JsonObject, key: String, required: Boolean = false) {
            val value = o[key]
            require((value == null && !required) || (value is JsonArray && value.all { it is JsonPrimitive && it.isString }))
        }
        for (key in listOf("id", "title", "summary")) string(j, key, true)
        for (key in listOf("description", "notes", "severity")) string(j, key)
        strings(j, "steps", true); strings(j, "typeTags")
        j["updatedAt"]?.let { require(it is JsonPrimitive && !it.isString && it.longOrNull != null) }
        j["hardware"]?.let { value ->
            require(value is JsonObject)
            strings(value, "gpuVendors"); strings(value, "cpuVendors")
            for (key in listOf("vramMinGB", "ramMinGB")) value[key]?.let {
                require(it is JsonPrimitive && !it.isString && it.intOrNull != null && it.int >= 0)
            }
        }
    }

}

object BugSubmission {
    fun build(title: String, summary: String, description: String, notes: String, stepsText: String,
              tagsText: String, severity: String, gpu: String, cpu: String, vramText: String, ramText: String): Bug {
        fun capacity(text: String): Int = if (text.isBlank()) 0 else text.trim().toIntOrNull()?.also {
            require(it >= 0) { "容量不能为负数" }
        } ?: throw IllegalArgumentException("容量须为非负整数")
        return Bug("", title.trim(), summary.trim(), description.trim(),
            tagsText.split(Regex("[,，\\s]+")).filter { it.isNotBlank() }, severity.ifBlank { "medium" },
            Hardware(listOf(gpu.ifBlank { "Any" }), capacity(vramText), capacity(ramText), listOf(cpu.ifBlank { "Any" })),
            stepsText.lines().map { it.trim() }.filter { it.isNotEmpty() }, notes.trim()).also { validate(it, false) }
    }
    fun validate(b: Bug, requireId: Boolean = true) {
        require(!requireId || (b.id.isNotBlank() && b.id.length <= 200)) { "条目标识无效" }
        require(b.title.isNotBlank() && b.title.length <= 200) { "标题必填且最多 200 字" }
        require(b.summary.isNotBlank() && b.summary.length <= 2000) { "摘要必填且最多 2000 字" }
        require(b.description.length <= 32000 && b.notes.length <= 16000) { "描述或备注过长" }
        require(b.steps.isNotEmpty() && b.steps.size <= 100 && b.steps.all { it.isNotBlank() && it.length <= 4000 }) { "步骤必填，最多 100 条，每条最多 4000 字" }
        require(b.typeTags.size <= 50 && b.typeTags.all { it.length <= 100 }) { "标签过多或过长" }
        require(b.hardware.vramMinGB >= 0 && b.hardware.ramMinGB >= 0) { "容量不能为负数" }
        require(b.hardware.gpuVendors.size <= 20 && b.hardware.cpuVendors.size <= 20 &&
            (b.hardware.gpuVendors + b.hardware.cpuVendors).all { it.length <= 100 }) { "硬件信息过长" }
        require(b.severity in listOf("low", "medium", "high")) { "严重程度无效" }
    }
}
