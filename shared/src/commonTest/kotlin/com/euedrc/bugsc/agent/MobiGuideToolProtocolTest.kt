package com.euedrc.bugsc.agent

import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MobiGuideToolProtocolTest {
    @Test fun toolSchemaUsesExistingAndroidLocalToolNamesAndReadOnlyTerms() {
        val request = Json.parseToJsonElement(MobiGuideProtocol.toolRequestBody(MobiGuideSettings("key"), emptyList())).jsonObject
        val names = request.getValue("tools").jsonArray.map { it.jsonObject.getValue("function").jsonObject.getValue("name").jsonPrimitive.content }
        assertEquals(listOf("search_ship", "search_blueprint", "search_mission", "search_mining", "search_wikelo"), names)
        assertFalse(request.toString().contains("key"))
    }

    @Test fun parsesActualToolCallAndNeverTreatsItAsACompletedAnswer() {
        val response = MobiGuideProtocol.toolResponse("""{"choices":[{"message":{"content":null,"tool_calls":[{"id":"tool-5","type":"function","function":{"name":"search_ship","arguments":"{\"term\":\"Avenger\"}"}}]}}]}""")
        assertEquals("", response.content)
        assertEquals("tool-5", response.calls.single().id)
        assertEquals("search_ship", response.calls.single().name)
        assertEquals("Avenger", response.calls.single().term)
    }

    @Test fun rawErrorsMalformedCallsAndExcessiveBodiesFailSafely() {
        for (body in listOf(
            """{"error":{"message":"secret-service-content"}}""",
            """{"choices":[{"message":{"tool_calls":[{"id":"x","type":"function","function":{"name":"search_ship","arguments":"bad arguments"}}]}}]}""",
            "x".repeat(1024 * 1024 + 1),
        )) {
            val failure = assertFailsWith<IllegalArgumentException> { MobiGuideProtocol.toolResponse(body) }
            assertFalse(failure.message.orEmpty().contains("secret-service-content"))
        }
        assertTrue(MobiGuideProtocol.toolResponse("""{"choices":[{"message":{"content":"回答"}}]}""").calls.isEmpty())
    }
}
