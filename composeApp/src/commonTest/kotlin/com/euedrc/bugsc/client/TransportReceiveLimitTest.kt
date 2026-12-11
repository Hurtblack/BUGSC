package com.euedrc.bugsc.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TransportReceiveLimitTest {
    @Test
    fun declarationAndActualChunksAreCheckedIndependently() {
        val limit = TransportReceiveLimit(8)
        limit.checkDeclared(2)
        limit.accept(3)
        limit.accept(5)
        assertEquals(TransportFailure.TOO_LARGE, assertFailsWith<TransportException> { limit.accept(1) }.failure)
        assertEquals(TransportFailure.TOO_LARGE, assertFailsWith<TransportException> {
            TransportReceiveLimit(8).checkDeclared(Long.MAX_VALUE)
        }.failure)
    }
}
