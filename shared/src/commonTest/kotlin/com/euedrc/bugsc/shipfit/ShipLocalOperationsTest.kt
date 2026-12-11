package com.euedrc.bugsc.shipfit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class ShipLocalOperationsTest {
    @Test fun failedPrimaryUsesBackupAndDoesNotRetryDuplicateUrl() = runBlocking {
        val calls = mutableListOf<String>()
        val result = loadShipImage(listOf("primary", "backup", "primary")) { url ->
            calls += url
            if (url == "primary") error("offline")
            byteArrayOf(1)
        }
        assertContentEquals(byteArrayOf(1), result)
        assertEquals(listOf("primary", "backup"), calls)
    }

    @Test fun allImageFailuresRemainOptionalButCancellationEscapes(): Unit = runBlocking {
        assertNull(loadShipImage(listOf("primary", "primary")) { error("offline") })
        assertFailsWith<CancellationException> {
            loadShipImage(listOf("primary", "backup")) { throw CancellationException("left page") }
        }
    }

    @Test fun externalLaunchUsesActualResultAndPropagatesCancellation(): Unit = runBlocking {
        assertFalse(openShipOfficialUrl("https://example.com") { false })
        assertFalse(openShipOfficialUrl("https://example.com") { error("no handler") })
        assertFailsWith<CancellationException> {
            openShipOfficialUrl("https://example.com") { throw CancellationException("left page") }
        }
    }
    @Test fun corruptPrimaryDecodeAlsoUsesTheBackup() = runBlocking {
        val attempts = mutableListOf<String>()
        assertEquals("decoded", loadShipImage(listOf("corrupt", "valid")) {
            attempts += it
            if (it == "corrupt") throw IllegalArgumentException("bad image format")
            "decoded"
        })
        assertEquals(listOf("corrupt", "valid"), attempts)
    }

}
