package com.euedrc.bugsc.client

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CatalogImageLoaderTest {
    @Test fun decodingFailureTriesDistinctBackupWithoutRewritingSignedUrl() = runBlocking {
        val primary = "https://robertsspaceindustries.com/image.webp?signature=a%2Bb&key=1&key=2"
        val backup = "https://media.robertsspaceindustries.com/backup.png"
        val calls = mutableListOf<String>()
        val image = ImageBitmap(4, 3)
        val loader = CatalogImageLoader(
            fetch = { url -> calls += url; if (url == primary) byteArrayOf(0) else byteArrayOf(1) },
            decode = { bytes, edge ->
                assertEquals(384, edge)
                if (bytes[0] == 0.toByte()) error("bad raster")
                image
            },
        )
        assertSame(image, loader.load(listOf(primary, primary, backup)))
        assertEquals(listOf(primary, backup), calls)
    }

    @Test fun missingCandidatesDoNotIssueRequestsAndFailureCanBeRetriedLocally() = runBlocking {
        var requests = 0
        var offline = true
        val image = ImageBitmap(1, 1)
        val loader = CatalogImageLoader(
            fetch = { requests++; if (offline) error("offline") else byteArrayOf(1) },
            decode = { _, _ -> image },
        )
        assertNull(loader.load(emptyList()))
        assertEquals(0, requests)
        assertNull(loader.load(listOf("primary", "primary")))
        assertEquals(1, requests)
        offline = false
        assertSame(image, loader.load(listOf("primary")))
        assertEquals(2, requests)
    }

    @Test fun emptyAndOversizedDownloadsAreRejectedBeforeDecoder() = runBlocking {
        var decodes = 0
        for (bytes in listOf(byteArrayOf(), ByteArray(SHIP_IMAGE_MAX_BYTES + 1))) {
            val loader = CatalogImageLoader(fetch = { bytes }, decode = { _, _ -> decodes++; ImageBitmap(1, 1) })
            assertNull(loader.load(listOf("primary")))
        }
        assertEquals(0, decodes)
    }

    @Test fun callerCannotRequestUnboundedDecodedOutput() = runBlocking {
        var requests = 0
        val loader = CatalogImageLoader(fetch = { requests++; byteArrayOf(1) })
        for (edge in listOf(0, -1, 2049, Int.MAX_VALUE)) {
            assertFailsWith<IllegalArgumentException> { loader.load(listOf("primary"), edge) }
        }
        assertEquals(0, requests)
        val oversizedOutput = CatalogImageLoader(fetch = { byteArrayOf(1) }, decode = { _, _ -> ImageBitmap(385, 1) })
        assertNull(oversizedOutput.load(listOf("primary")))
    }

    @Test fun navigationCancellationDoesNotBecomeFailureOrTryBackup() = runBlocking {
        val cancelled = CancellationException("page left")
        val calls = mutableListOf<String>()
        val loader = CatalogImageLoader(fetch = { calls += it; throw cancelled })
        assertSame(cancelled, assertFailsWith<CancellationException> { loader.load(listOf("primary", "backup")) })
        assertEquals(listOf("primary"), calls)
    }

    @Test fun obsoleteDownloadOrDecodeCannotPublish() = runBlocking {
        var publications = 0
        var decodes = 0
        for (cancelDuringDownload in listOf(true, false)) {
            val loader = CatalogImageLoader(
                fetch = { if (cancelDuringDownload) currentCoroutineContext().cancel(); byteArrayOf(1) },
                decode = { _, _ -> decodes++; currentCoroutineContext().cancel(); ImageBitmap(1, 1) },
            )
            val job = launch { loader.load(listOf("primary", "backup")); publications++ }
            job.join()
            assertTrue(job.isCancelled)
        }
        assertEquals(1, decodes)
        assertEquals(0, publications)
    }

    @Test fun actualRasterDecoderSamplesLargeCatalogImages() = runBlocking {
        val loader = CatalogImageLoader(fetch = { NewsImageTestFixtures.largePng })
        val image = loader.load(listOf("primary"), 384)!!
        assertTrue(image.width <= 384)
        assertTrue(image.height <= 384)
        assertTrue(image.width >= 300)
    }

    @Test fun cancelledSynchronousDecodeRetainsItsPipelineReservation() = runBlocking {
        val releaseDecoder = CompletableDeferred<Unit>()
        val releaseSecondDownload = CompletableDeferred<Unit>()
        val started = mutableListOf<String>()
        val image = ImageBitmap(1, 1)
        val loader = CatalogImageLoader(
            fetch = { name ->
                started += name
                if (name == "2") releaseSecondDownload.await()
                byteArrayOf(name.toInt().toByte())
            },
            decode = { bytes, _ ->
                if (bytes[0] == 1.toByte()) withContext(NonCancellable) { releaseDecoder.await() }
                image
            },
        )
        val first = launch(start = CoroutineStart.UNDISPATCHED) { loader.load(listOf("1")) }
        val second = launch(start = CoroutineStart.UNDISPATCHED) { loader.load(listOf("2")) }
        val third = launch(start = CoroutineStart.UNDISPATCHED) { loader.load(listOf("3")) }
        first.cancel()
        yield()
        assertEquals(listOf("1", "2"), started)
        releaseDecoder.complete(Unit)
        first.join()
        third.join()
        assertEquals(listOf("1", "2", "3"), started)
        releaseSecondDownload.complete(Unit)
        second.join()
    }
}
