package com.euedrc.bugsc.client

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NewsBitmapBudgetTest {
    private val cardBytes = 384L * 384 * 4
    private val detailBytes = 2048L * 2048 * 4

    @Test fun freshHostCannotStartWhenOldHostDecodersStillOwnTheEntireProcessBudget() = runBlocking {
        withTimeout(10_000) {
            fun owner(): NewsFeedOwner {
                val session = unopenedNewsFeedSession(this)
                return NewsFeedOwner(session, LazyListState(), NewsImageLoader(), NewsGalleryActivity(),
                    reader = NewsReaderOwner(this), original = NewsOriginalLink(this) { error("Unexpected navigation") },
                    verification = NewsVerificationOwner(this, session))
            }
            val previous = owner()
            val replacement = owner()
            val gate = CompletableDeferred<Unit>()
            val firstEntered = CompletableDeferred<Unit>()
            val secondEntered = CompletableDeferred<Unit>()
            val image = ImageBitmap(2, 1)
            fun oldSlot(entered: CompletableDeferred<Unit>) = NewsImageSlot(previous.imageBudget) { _, _ ->
                entered.complete(Unit)
                withContext(NonCancellable) { gate.await() }
                image
            }
            val first = oldSlot(firstEntered)
            val second = oldSlot(secondEntered)
            var newRequests = 0
            val fresh = NewsImageSlot(replacement.imageBudget) { _, _ -> newRequests++; image }
            try {
                val firstDecode = first.show(this, "first", NewsImageSize.Detail)
                val secondDecode = second.show(this, "second", NewsImageSize.Detail)
                firstEntered.await()
                secondEntered.await()
                first.clear()
                second.clear()
                assertEquals(2 * detailBytes, previous.imageBudget.usedBytes)
                val next = fresh.show(this, "fresh", NewsImageSize.Detail)
                yield()
                assertEquals(0, newRequests, "The retiring decoders still reserve the full 32 MiB")
                assertNull(fresh.bitmap)
                gate.complete(Unit)
                firstDecode.join()
                secondDecode.join()
                next.join()
                assertEquals(1, newRequests)
                assertSame(image, fresh.bitmap)
                assertEquals(8L, replacement.imageBudget.usedBytes)
            } finally {
                gate.complete(Unit)
                first.clear()
                second.clear()
                fresh.clear()
            }
        }
    }

    @Test fun oldComposeSnapshotCannotReadReleasedPixels() = runBlocking {
        withTimeout(10_000) {
            val budget = NewsBitmapBudget(cardBytes)
            val image = ImageBitmap(2, 1)
            val slot = NewsImageSlot(budget) { _, _ -> image }
            slot.show(this, "image", NewsImageSize.Card).join()
            val snapshot = Snapshot.takeSnapshot()
            try {
                snapshot.enter { assertSame(image, slot.bitmap) }
                slot.clear()
                assertEquals(0L, budget.usedBytes)
                snapshot.enter { assertNull(slot.bitmap) }
            } finally {
                snapshot.dispose()
                slot.clear()
            }
        }
    }

    @Test fun thirtyTwoMiBBoundaryRefundAndDoubleClose() = runBlocking {
        withTimeout(10_000) {
            val budget = NewsBitmapBudget()
            val first = budget.reserve(detailBytes)
            val second = budget.reserve(detailBytes)
            assertEquals(32L * 1024 * 1024, budget.usedBytes)
            val candidate = async(start = CoroutineStart.UNDISPATCHED) { budget.reserve(cardBytes) }
            assertFalse(candidate.isCompleted)
            first.settle(8)
            val card = candidate.await()
            assertEquals(detailBytes + 8 + cardBytes, budget.usedBytes)
            first.close()
            first.close()
            assertEquals(detailBytes + cardBytes, budget.usedBytes)
            card.close()
            second.close()
            assertEquals(0L, budget.usedBytes)
        }
    }

    @Test fun cancelledQueueHeadReleasesTheNextFittingCandidateWithoutStarvation() = runBlocking {
        withTimeout(10_000) {
            val budget = NewsBitmapBudget(16)
            val occupied = budget.reserve(12)
            val oldest = async(start = CoroutineStart.UNDISPATCHED) { budget.reserve(8) }
            val smaller = async(start = CoroutineStart.UNDISPATCHED) { budget.reserve(4) }
            assertFalse(oldest.isCompleted)
            assertFalse(smaller.isCompleted)
            oldest.cancelAndJoin()
            val small = smaller.await()
            assertEquals(16L, budget.usedBytes)
            small.close()
            occupied.close()
            assertEquals(0L, budget.usedBytes)
        }
    }

    @Test fun replacingAnUninterruptibleDecodeCannotReleaseItsReservationOrPublishItsResult() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val firstEntered = CompletableDeferred<Unit>()
        val requested = mutableListOf<String>()
        val oldBitmap = ImageBitmap(1, 1)
        val newBitmap = ImageBitmap(2, 1)
        val budget = NewsBitmapBudget(cardBytes)
        val slot = NewsImageSlot(budget) { key, _ ->
            requested += key
            if (key == "old") {
                firstEntered.complete(Unit)
                withContext(NonCancellable) { gate.await() }
                oldBitmap
            } else newBitmap
        }
        withTimeout(10_000) {
            try {
                val old = slot.show(this, "old", NewsImageSize.Card)
                firstEntered.await()
                val obsolete = slot.show(this, "offscreen", NewsImageSize.Card)
                yield()
                val current = slot.show(this, "new", NewsImageSize.Card)
                obsolete.join()
                assertTrue(obsolete.isCancelled)
                assertEquals(cardBytes, budget.usedBytes)
                assertNull(slot.bitmap)
                assertEquals(listOf("old"), requested)
                gate.complete(Unit)
                old.join()
                current.join()
                assertTrue(old.isCancelled)
                assertEquals(listOf("old", "new"), requested)
                assertSame(newBitmap, slot.bitmap)
                assertEquals(8L, budget.usedBytes)
                slot.clear()
                slot.clear()
                assertNull(slot.bitmap)
                assertEquals(0L, budget.usedBytes)
            } finally {
                gate.complete(Unit)
                slot.clear()
            }
        }
    }

    @Test fun lateDecodeCannotOverwriteANewerPublishedImage() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val oldBitmap = ImageBitmap(1, 1)
        val currentBitmap = ImageBitmap(2, 1)
        val budget = NewsBitmapBudget(2 * cardBytes)
        val slot = NewsImageSlot(budget) { key, _ ->
            if (key == "old") {
                entered.complete(Unit)
                withContext(NonCancellable) { gate.await() }
                oldBitmap
            } else currentBitmap
        }
        withTimeout(10_000) {
            try {
                val old = slot.show(this, "old", NewsImageSize.Card)
                entered.await()
                slot.show(this, "new", NewsImageSize.Card).join()
                assertSame(currentBitmap, slot.bitmap)
                assertEquals(cardBytes + 8, budget.usedBytes)
                gate.complete(Unit)
                old.join()
                assertTrue(old.isCancelled)
                assertSame(currentBitmap, slot.bitmap)
                assertEquals(8L, budget.usedBytes)
            } finally {
                gate.complete(Unit)
                slot.clear()
            }
            assertEquals(0L, budget.usedBytes)
        }
    }

    @Test fun outputLargerThanTheReservationIsNeverPublished() = runBlocking {
        withTimeout(10_000) {
            val budget = NewsBitmapBudget(cardBytes)
            val slot = NewsImageSlot(budget) { _, _ -> ImageBitmap(385, 384) }
            slot.show(this, "oversized-output", NewsImageSize.Card).join()
            assertEquals(NewsImageError.TooLarge, slot.error)
            assertNull(slot.bitmap)
            assertEquals(0L, budget.usedBytes)
        }
    }

    @Test fun dismissingCardsLetsPreviewAcquireBudgetAndLocalRetryReplacesFailure() = runBlocking {
        withTimeout(10_000) {
            val budget = NewsBitmapBudget(detailBytes)
            val image = ImageBitmap(2, 1)
            val card = NewsImageSlot(budget) { _, size ->
                assertEquals(NewsImageSize.Card, size)
                image
            }
            var calls = 0
            val preview = NewsImageSlot(budget) { _, size ->
                assertEquals(NewsImageSize.Detail, size)
                if (++calls == 1) throw NewsImageException(NewsImageError.Timeout)
                image
            }
            card.show(this, "image", NewsImageSize.Card).join()
            assertEquals(8L, budget.usedBytes)
            val waiting = preview.show(this, "image", NewsImageSize.Detail)
            yield()
            assertEquals(0, calls)
            assertNull(preview.bitmap)
            card.clear()
            assertNull(card.bitmap)
            waiting.join()
            assertEquals(NewsImageError.Timeout, preview.error)
            assertEquals(0L, budget.usedBytes)
            preview.show(this, "image", NewsImageSize.Detail).join()
            assertEquals(2, calls)
            assertNull(preview.error)
            assertSame(image, preview.bitmap)
            assertEquals(8L, budget.usedBytes)
            preview.clear()
            assertEquals(0L, budget.usedBytes)
        }
    }
}
