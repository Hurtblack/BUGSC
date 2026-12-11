package com.euedrc.bugsc.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class BugShareCompatibilityTest {
    @Test fun legacyOrgJsonShareDecodesAndSharedShareDecodesWithOrgJson() {
        val legacyBug = JSONObject().apply {
            put("id", "legacy-中文"); put("title", "标题"); put("summary", "摘要")
            put("description", "说明\n第二行 \"引号\" \\ 路径"); put("notes", "备注")
            put("steps", JSONArray(listOf("步骤一", "步骤二")))
            put("typeTags", JSONArray(listOf("游戏")))
            put("hardware", JSONObject().put("gpuVendors", JSONArray(listOf("AMD"))).put("vramMinGB", 8))
            put("updatedAt", 5L)
        }
        val envelope = JSONObject().put("version", 1).put("type", "bug-share").put("exportedAt", 10L).put("bug", legacyBug)
        val oldCode = "BUG|" + Base64.getEncoder().encodeToString(envelope.toString().toByteArray(Charsets.UTF_8))
        val bug = BugShareCodec.decode(oldCode)
        assertEquals("标题", bug.title)
        assertEquals("medium", bug.severity)
        assertEquals(listOf("Any"), bug.hardware.cpuVendors)
        val newCode = BugShareCodec.encode(bug, 20)
        val decoded = JSONObject(String(Base64.getDecoder().decode(newCode.removePrefix("BUG|")), Charsets.UTF_8))
        assertEquals(1, decoded.getInt("version"))
        assertEquals("bug-share", decoded.getString("type"))
        assertEquals("legacy-中文", decoded.getJSONObject("bug").getString("id"))
        assertEquals(2, decoded.getJSONObject("bug").getJSONArray("steps").length())
        assertEquals(legacyBug.getString("description"), decoded.getJSONObject("bug").getString("description"))
        assertEquals(8, decoded.getJSONObject("bug").getJSONObject("hardware").getInt("vramMinGB"))
        val persisted = BugStorageCodec.encode(listOf(bug))
        assertEquals("标题", JSONArray(persisted).getJSONObject(0).getString("title"))
        assertEquals(bug, BugStorageCodec.decode(JSONArray().put(legacyBug).toString()).single())
    }
}
