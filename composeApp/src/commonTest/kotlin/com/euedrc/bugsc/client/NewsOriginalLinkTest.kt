package com.euedrc.bugsc.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewsOriginalLinkTest {
    private val raw = "HtTp://127.0.0.1:8172/%2fStory?sig=%2B&a=1&a=2#Original"

    @Test fun waitsForTheActualResultAndRetriesWithTheIdenticalSourceString() = runBlocking {
        withTimeout(10_000) {
            val entered = CompletableDeferred<Unit>()
            val completion = CompletableDeferred<Boolean>()
            val calls = mutableListOf<String>()
            val controller = NewsOriginalLink(this) { url ->
                calls += url
                entered.complete(Unit)
                if (calls.size == 1) completion.await() else true
            }
            val attempt = controller.open(raw)
            entered.await()
            assertFalse(attempt.isCompleted)
            assertFalse(controller.failed)
            completion.complete(false)
            attempt.join()
            assertTrue(controller.failed)
            controller.open(raw).join()
            assertFalse(controller.failed)
            assertEquals(listOf(raw, raw), calls)
        }
    }

    @Test fun invalidOriginalIsRetryableWithoutAnOsRequest() = runBlocking {
        val calls = mutableListOf<String>()
        val controller = NewsOriginalLink(this) { calls += it; true }
        for (url in listOf("file:///tmp/article", "javascript:alert(1)", "//example.test/path",
            "https:///article", "https://user:pwd@example.test", "https://@example.test",
            "https://example.test\\@other.test/path", "https://exam ple.test/story",
            "https://example.test/article?sig={draft}", "https://example.test/story%",
            "https://example.test/article?sig=%2", "https://example.test/article?sig=%GG")) {
            controller.open(url).join()
            assertTrue(controller.failed, url)
        }
        val https = "HTTPS://Example.test/%2fA?sig=%2B&a=1&a=2#Original"
        controller.open(https).join()
        assertFalse(controller.failed)
        assertEquals(listOf(https), calls)
    }

    @Test fun newerAttemptAndLeavingReaderInvalidateEitherLateOsResult() = runBlocking {
        withTimeout(10_000) {
            for (leave in listOf(false, true)) for (oldResult in listOf(false, true)) {
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                var calls = 0
                val controller = NewsOriginalLink(this) {
                    if (++calls == 1) {
                        entered.complete(Unit)
                        withContext(NonCancellable) { release.await() }
                        oldResult
                    } else !oldResult
                }
                val first = controller.open(raw)
                try {
                    entered.await()
                    if (leave) controller.invalidate() else controller.open(raw).join()
                    release.complete(Unit)
                    first.join()
                    assertEquals(!leave && oldResult, controller.failed)
                } finally {
                    release.complete(Unit)
                }
            }
        }
    }

    @Test fun openerCancellationAndParentCancellationDoNotBecomeFailureMessages() = runBlocking {
        withTimeout(10_000) {
            val controller = NewsOriginalLink(this) { throw CancellationException("left reader") }
            val cancelled = controller.open(raw)
            cancelled.join()
            assertTrue(cancelled.isCancelled)
            assertFalse(controller.failed)

            val parent = Job(currentCoroutineContext()[Job])
            val entered = CompletableDeferred<Unit>()
            val blocked = NewsOriginalLink(CoroutineScope(currentCoroutineContext() + parent)) {
                entered.complete(Unit)
                CompletableDeferred<Boolean>().await()
            }
            try {
                val pending = blocked.open(raw)
                entered.await()
                parent.cancel()
                pending.join()
                assertTrue(pending.isCancelled)
                assertFalse(blocked.failed)
            } finally {
                parent.cancel()
            }
        }
    }
}
