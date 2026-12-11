package com.euedrc.bugsc.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class IosCredentialBytesTest {
    @Test fun invalidUtf8InsideSessionTokenIsCorrupt() {
        val prefix = """{"token":"""".encodeToByteArray()
        val suffix = """","authenticated":true}""".encodeToByteArray()
        val invalid = prefix + byteArrayOf(0xc3.toByte(), 0x28) + suffix
        assertFailsWith<InvalidAccountCredential> { decodeCredentialUtf8(invalid) }

        val valid = """{"token":"测试","authenticated":true}"""
        assertEquals(valid, decodeCredentialUtf8(valid.encodeToByteArray()))
    }
}
