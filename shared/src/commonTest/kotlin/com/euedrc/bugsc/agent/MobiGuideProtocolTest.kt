package com.euedrc.bugsc.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MobiGuideProtocolTest {
    @Test fun buildsOpenAiCompatibleRequest() {
        val body = MobiGuideProtocol.requestBody(MobiGuideSettings("key"), listOf(MobiGuideMessage("user", "你好")))
        assertTrue(body.contains("deepseek-chat"))
        assertTrue(body.contains("你好"))
    }

    @Test fun parsesAnswer() {
        assertEquals("回答", MobiGuideProtocol.responseText("""{"choices":[{"message":{"content":"回答"}}]}"""))
    }
}
