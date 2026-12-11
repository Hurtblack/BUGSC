package com.euedrc.bugsc.client

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NewsImageLoaderTest {
    private val url = "HTTPS://assets.example.test/CaSe/%2Fa.jpg?signature=a%2Bb%3D"
    private val binary = byteArrayOf(0x80.toByte(), 0xff.toByte(), 0, 0x7f)
    private val image = ImageBitmap(2, 1)

    @Test fun binaryRequestPreservesSourceUrlUsesAnonymousNewsScopeAndSelectsOutputBudget() = runBlocking {
        val sizes = mutableListOf<Int>()
        val loader = NewsImageLoader(
            fetch = { request ->
                assertEquals(ServiceScope.NEWS, request.scope)
                assertFalse(request.scope.usesCookies)
                assertEquals("GET", request.method)
                assertEquals(url, request.url)
                assertNull(request.body)
                assertEquals(mapOf("Accept" to "image/*"), request.resolvedHeaders())
                BinaryHttpResult(206, binary)
            },
            decode = { bytes, targetPixels ->
                assertContentEquals(binary, bytes)
                sizes += targetPixels
                image
            },
        )
        assertSame(image, loader.load(url, NewsImageSize.Card))
        assertSame(image, loader.load(url, NewsImageSize.Detail))
        assertEquals(listOf(384, 2048), sizes)
    }

    @Test fun malformedOrDisallowedSourceNeverStartsNetworkWork() = runBlocking {
        val loader = NewsImageLoader(fetch = { error("unexpected fetch") })
        for (invalid in listOf(
            "", "/relative.jpg", "//example.test/image", "https:///image", "https://",
            "http://example.test/image", "file:///image", "data:image/png;base64,AA",
            "javascript:alert(1)", "https://name@example.test/image",
            "https://name:password@example.test/image", "https://@example.test/image",
            "https://example.test/im\nage", "https://example.test/im\u0000age",
        )) {
            val failure = assertFailsWith<NewsImageException> { loader.load(invalid, NewsImageSize.Card) }
            assertEquals(NewsImageError.InvalidUrl, failure.error)
        }
        val restricted = NewsImageLoader(
            allowSource = { candidate -> candidate == "https://first.example.test/i" },
            fetch = { error("unexpected fetch") },
        )
        assertEquals(NewsImageError.InvalidUrl, assertFailsWith<NewsImageException> {
            restricted.load(url, NewsImageSize.Card)
        }.error)
    }

    @Test fun rejectsRedirectsErrorsEmptyAndOversizeBeforeDecode() = runBlocking {
        suspend fun rejected(response: BinaryHttpResult, expected: NewsImageError) {
            val loader = NewsImageLoader(fetch = { response }, decode = { _, _ -> error("unexpected decode") })
            assertEquals(expected, assertFailsWith<NewsImageException> {
                loader.load(url, NewsImageSize.Card)
            }.error)
        }
        for (status in listOf(199, 301, 304, 403, 500)) {
            rejected(BinaryHttpResult(status, binary), NewsImageError.HttpStatus(status))
        }
        rejected(BinaryHttpResult(200, byteArrayOf()), NewsImageError.EmptyBody)
        rejected(BinaryHttpResult(200, ByteArray(8 * 1024 * 1024 + 1)), NewsImageError.TooLarge)
        val atBoundary = NewsImageLoader(
            fetch = { BinaryHttpResult(200, ByteArray(8 * 1024 * 1024)) },
            decode = { bytes, _ -> assertEquals(8 * 1024 * 1024, bytes.size); image },
        )
        assertSame(image, atBoundary.load(url, NewsImageSize.Card))
    }

    @Test fun sourcePolicyFailureIsSafeAndCancellationPropagatesBeforeFetch() = runBlocking {
        val forbidden = NewsImageLoader(
            allowSource = { throw IllegalArgumentException(it) },
            fetch = { error("unexpected fetch") },
        )
        val failure = assertFailsWith<NewsImageException> { forbidden.load(url, NewsImageSize.Card) }
        assertEquals(NewsImageError.InvalidUrl, failure.error)
        assertFalse(failure.toString().contains("signature"))
        assertNull(failure.cause)
        val cancelled = CancellationException("cancelled source decision")
        val interrupted = NewsImageLoader(allowSource = { throw cancelled }, fetch = { error("unexpected fetch") })
        assertSame(cancelled, assertFailsWith<CancellationException> { interrupted.load(url, NewsImageSize.Card) })
    }

    @Test fun exceptionsDoNotExposeSourceOrResponseAndCancellationPropagates() = runBlocking {
        val sensitive = "secret-from-url-and-body"
        val network = NewsImageLoader(fetch = { throw IllegalStateException(sensitive) })
        val decode = NewsImageLoader(
            fetch = { BinaryHttpResult(200, sensitive.encodeToByteArray()) },
            decode = { _, _ -> throw IllegalArgumentException(sensitive) },
        )
        for ((loader, expected) in listOf(network to NewsImageError.Network, decode to NewsImageError.InvalidImage)) {
            val failure = assertFailsWith<NewsImageException> {
                loader.load("https://assets.example.test/$sensitive", NewsImageSize.Detail)
            }
            assertEquals(expected, failure.error)
            assertFalse(failure.toString().contains(sensitive))
            assertNull(failure.cause)
        }
        val cancelled = CancellationException("cancelled operation")
        for (loader in listOf(
            NewsImageLoader(fetch = { throw cancelled }),
            NewsImageLoader(fetch = { BinaryHttpResult(200, binary) }, decode = { _, _ -> throw cancelled }),
        )) {
            assertSame(cancelled, assertFailsWith<CancellationException> { loader.load(url, NewsImageSize.Card) })
        }
    }

    @Test fun lateFetchAndDecodeResultsObserveCallerCancellation() = runBlocking {
        var decoderCalls = 0
        var publications = 0
        for (cancelDuringFetch in listOf(true, false)) {
            val loader = NewsImageLoader(
                fetch = {
                    if (cancelDuringFetch) currentCoroutineContext().cancel()
                    BinaryHttpResult(200, binary)
                },
                decode = { _, _ ->
                    decoderCalls++
                    currentCoroutineContext().cancel()
                    image
                },
            )
            val job = launch {
                loader.load(url, NewsImageSize.Card)
                publications++
            }
            job.join()
            assertTrue(job.isCancelled)
        }
        assertEquals(1, decoderCalls)
        assertEquals(0, publications)
    }

    @Test fun twoWholePipelineSlotsStayOccupiedUntilEvenCancelledDecodeReturns() = runBlocking {
        val firstDecode = CompletableDeferred<Unit>()
        val secondFetch = CompletableDeferred<Unit>()
        val started = mutableListOf<String>()
        fun loader() = NewsImageLoader(
            fetch = { request ->
                val id = request.url.substringAfterLast('/')
                started += id
                if (id == "2") secondFetch.await()
                BinaryHttpResult(200, byteArrayOf(id.toInt().toByte()))
            },
            decode = { bytes, _ ->
                if (bytes[0].toInt() == 1) withContext(NonCancellable) { firstDecode.await() }
                image
            },
        )
        val firstLoader = loader()
        val secondLoader = loader()
        suspend fun NewsImageLoader.loadId(id: Int) = load("https://assets.example.test/$id", NewsImageSize.Card)
        val first = launch(start = CoroutineStart.UNDISPATCHED) { firstLoader.loadId(1) }
        val second = async(start = CoroutineStart.UNDISPATCHED) { firstLoader.loadId(2) }
        val third = async(start = CoroutineStart.UNDISPATCHED) { secondLoader.loadId(3) }
        val abandoned = launch(start = CoroutineStart.UNDISPATCHED) { secondLoader.loadId(4) }
        val jobs = listOf(first, second, third, abandoned)
        try {
            withTimeout(10_000) {
                abandoned.cancel()
                first.cancel()
                yield()
                assertEquals(listOf("1", "2"), started)
                firstDecode.complete(Unit)
                first.join()
                assertSame(image, third.await())
                secondFetch.complete(Unit)
                assertSame(image, second.await())
                abandoned.join()
                assertEquals(listOf("1", "2", "3"), started)
            }
        } finally {
            firstDecode.complete(Unit)
            secondFetch.complete(Unit)
            jobs.forEach { it.cancel() }
            withContext(NonCancellable) { withTimeout(10_000) { jobs.joinAll() } }
        }
    }
}
