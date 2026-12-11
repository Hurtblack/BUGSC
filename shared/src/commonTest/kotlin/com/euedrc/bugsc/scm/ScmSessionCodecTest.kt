package com.euedrc.bugsc.scm

import kotlin.test.Test
import kotlin.test.assertEquals

class ScmSessionCodecTest {
    @Test
    fun `session codec round trips tokens and device`() {
        val original = ScmClientSession("pilot@example.com", "access", "refresh", "tomorrow", 42, "device")
        assertEquals(original, ScmSessionCodec.decode(ScmSessionCodec.encode(original)))
    }
}
