package com.euedrc.bugsc.client

import kotlin.test.*

class ShipImageReceivePolicyTest {
    @Test fun emptyAndExactCapBodiesAreBoundedWithoutDeclaredLength() {
        val empty = ShipImageReceivePolicy(8)
        assertTrue(empty.acceptDeclaredLength(-1))
        assertTrue(empty.acceptChunk(0))
        assertEquals(0, empty.receivedBytes)
        val exact = ShipImageReceivePolicy(8)
        assertTrue(exact.acceptDeclaredLength(-1))
        assertTrue(exact.acceptChunk(8))
        assertEquals(8, exact.receivedBytes)
        assertFalse(exact.acceptChunk(1))
        assertEquals(8, exact.receivedBytes)
    }

    @Test fun multipleChunksCannotExceedCapEvenWithMissingOrMisleadingLength() {
        for (declared in listOf(-1L, 1L, 8L)) {
            val body = ShipImageReceivePolicy(8)
            assertTrue(body.acceptDeclaredLength(declared))
            assertTrue(body.acceptChunk(3))
            assertTrue(body.acceptChunk(4))
            assertFalse(body.acceptChunk(2))
            assertEquals(7, body.receivedBytes)
        }
        val single = ShipImageReceivePolicy(8)
        assertFalse(single.acceptChunk(9))
        assertEquals(0, single.receivedBytes)
        assertFalse(single.acceptChunk(-1))
        assertFalse(single.acceptChunk(Long.MAX_VALUE))
        assertEquals(0, single.receivedBytes)
    }

    @Test fun KnownOversizedLengthRejectsBeforeReceivingAnyBytes() {
        val body = ShipImageReceivePolicy(8)
        assertFalse(body.acceptDeclaredLength(9))
        assertFalse(body.acceptDeclaredLength(Long.MAX_VALUE))
        assertFalse(body.acceptDeclaredLength(-2))
        assertEquals(0, body.receivedBytes)
    }

    @Test fun onlyAnonymousHttpsAllowlistedDirectTargetsArePermitted() {
        assertTrue(shipImageTargetAllowed("https", "media.robertsspaceindustries.com", null, false))
        assertFalse(shipImageTargetAllowed("http", "media.robertsspaceindustries.com", null, false))
        assertFalse(shipImageTargetAllowed("https", "untrusted.example", null, false))
        assertFalse(shipImageTargetAllowed("https", "cdn.uexcorp.space", "account", false))
        assertFalse(shipImageTargetAllowed("https", "untrusted.example", null, true))
        // All redirects are declined, including a redirect to another permitted CDN.
        assertFalse(shipImageTargetAllowed("https", "cdn.uexcorp.space", null, true))
    }
}
