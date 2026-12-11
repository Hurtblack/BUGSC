package com.euedrc.bugsc.agent

import kotlinx.serialization.json.*
import kotlin.test.*

class MobiGuideBusinessProtocolTest {
    private val definitions = listOf(MobiGuideToolDefinition("search_market", "真实市场查询", listOf(
        MobiGuideToolParameter("query", "关键词"),
        MobiGuideToolParameter("side", "方向", choices = listOf("buy", "sell")),
        MobiGuideToolParameter("page", "页码"),
    )))
    private fun response(arguments: JsonObject) = buildJsonObject {
        putJsonArray("choices") { addJsonObject { putJsonObject("message") {
            putJsonArray("tool_calls") { addJsonObject {
                put("id", "market-1"); put("type", "function")
                putJsonObject("function") { put("name", "search_market"); put("arguments", arguments.toString()) }
            } }
        } } }
    }.toString()

    @Test fun advertisesOnlyExplicitDefinitionsAndNoSecrets() {
        val text = MobiGuideProtocol.toolRequestBody(MobiGuideSettings("not-in-request-body"), emptyList(), definitions)
        val tools = Json.parseToJsonElement(text).jsonObject.getValue("tools").jsonArray
        assertEquals(listOf("search_market"), tools.map { it.jsonObject.getValue("function").jsonObject.getValue("name").jsonPrimitive.content })
        assertFalse(text.contains("not-in-request-body"))
        assertFalse(text.contains("search_ship"))
        assertTrue(text.contains("additionalProperties"))
    }

    @Test fun parsesTypedToolArgumentsWithoutInventingLocalTerm() {
        val call = MobiGuideProtocol.toolResponse(response(buildJsonObject {
            put("query", "Iron"); put("side", "sell"); put("page", "2")
        }), definitions).calls.single()
        assertEquals("market-1", call.id)
        assertEquals("2", call.values["page"])
        assertEquals("sell", call.values["side"])
    }

    @Test fun rejectsModelConfirmationExtraPropertiesBadTypesAndInvalidEnums() {
        for (args in listOf(
            buildJsonObject { put("query", "Iron"); put("confirm", "true") },
            buildJsonObject { put("query", "Iron"); put("page", 2) },
            buildJsonObject { put("query", "Iron"); put("side", "arbitrary") },
            buildJsonObject { put("query", "x".repeat(513)) },
        )) {
            val failure = assertFailsWith<IllegalArgumentException> { MobiGuideProtocol.toolResponse(response(args), definitions) }
            assertFalse(failure.message.orEmpty().contains("arbitrary"))
        }
    }
}
