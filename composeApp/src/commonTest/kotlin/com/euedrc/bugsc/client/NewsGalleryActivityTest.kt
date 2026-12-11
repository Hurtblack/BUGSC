package com.euedrc.bugsc.client

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class NewsGalleryActivityTest {
    @Test fun pauseResumeAndTabSelectionDirectlyControlRegisteredVisibleWork() = runBlocking {
        val activity = NewsGalleryActivity()
        val budget = NewsBitmapBudget()
        val cardBytes = 384L * 384 * 4
        val gate = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val oldReturned = CompletableDeferred<Unit>()
        val restarted = CompletableDeferred<Unit>()
        var fastPublished = CompletableDeferred<Unit>()
        val image = ImageBitmap(2, 1)
        lateinit var firstDecode: Job
        var calls = 0
        var now = 0L
        val card = NewsCarousel(3) { now }
        val slow = NewsImageSlot(budget) { _, _ ->
            if (++calls == 1) {
                entered.complete(Unit)
                withContext(NonCancellable) { gate.await() }
                ImageBitmap(1, 1)
            } else image
        }
        val fast = NewsImageSlot(budget) { _, _ -> image }
        withTimeout(10_000) {
            activity.setNewsSelected(true)
            val removeTimer = activity.register(card::setVisible)
            val removeFast = activity.register { active ->
                if (active) {
                    val done = CompletableDeferred<Unit>()
                    fastPublished = done
                    fast.show(this, "fast", NewsImageSize.Card).invokeOnCompletion {
                        if (fast.bitmap != null) card.showResult(card.index, fast)
                        done.complete(Unit)
                    }
                } else fast.clear()
            }
            val removeSlow = activity.register { active ->
                if (active) {
                    val attempt = calls
                    val job = slow.show(this, "slow", NewsImageSize.Card)
                    if (attempt == 0) firstDecode = job
                    job.invokeOnCompletion {
                        if (attempt == 0) oldReturned.complete(Unit) else restarted.complete(Unit)
                    }
                } else slow.clear()
            }
            try {
                assertNull(card.deadlineMillis)
                activity.setResumed(true)
                entered.await()
                fastPublished.await()
                assertEquals(cardBytes + 8, budget.usedBytes)
                assertEquals(4_000L, card.deadlineMillis)

                activity.setResumed(false)
                assertTrue(firstDecode.isCancelled)
                assertFalse(firstDecode.isCompleted)
                assertNull(fast.bitmap)
                assertEquals(cardBytes, budget.usedBytes)
                assertNull(card.deadlineMillis)
                now = 900_000
                activity.setResumed(true)
                assertNull(card.deadlineMillis)
                fastPublished.await()
                assertEquals(904_000L, card.deadlineMillis)
                restarted.await()
                fastPublished.await()
                assertSame(image, slow.bitmap)
                gate.complete(Unit)
                oldReturned.await()
                assertSame(image, slow.bitmap)
                assertEquals(16L, budget.usedBytes)

                activity.setNewsSelected(false)
                assertNull(card.deadlineMillis)
                assertNull(slow.bitmap)
                assertNull(fast.bitmap)
                assertEquals(0L, budget.usedBytes)
                activity.setResumed(false)
                activity.setResumed(true)
                assertNull(card.deadlineMillis)
                now += 200_000
                activity.setNewsSelected(true)
                assertNull(card.deadlineMillis)
                fastPublished.await()
                assertEquals(now + 4_000, card.deadlineMillis)
            } finally {
                gate.complete(Unit)
                removeSlow()
                removeFast()
                removeTimer()
            }
            assertNull(card.deadlineMillis)
            assertEquals(0L, budget.usedBytes)
        }
    }

    @Test fun legacyCardDuplicatesDoNotConsumeTheEightImageAllowance() {
        val urls = listOf("a", "a", "b", "c", "b", "d", "e", "f", "g", "h", "i")
        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g", "h"), newsCardImages(urls))
    }

    @Test fun staleSettlementCannotUndoAnOwnerCommandWhileItsTargetIsPending() {
        val sync = NewsPagerSync()
        assertEquals(NewsPagerChange.None, sync.observe(0, 0, false))
        assertEquals(NewsPagerChange.ShowOwner, sync.observe(1, 0, false))
        assertEquals(NewsPagerChange.None, sync.observe(1, 0, false))
        assertEquals(NewsPagerChange.None, sync.observe(1, 0, true))
        assertEquals(NewsPagerChange.None, sync.observe(1, 1, false))
        assertEquals(NewsPagerChange.None, sync.observe(1, 1, true))
        assertEquals(NewsPagerChange.AcceptPage, sync.observe(1, 2, false))
        assertEquals(NewsPagerChange.None, sync.observe(2, 2, false))
    }

    @Test fun pointerlessMotionHoldsAcrossTheDeadlineEvenWhenItSettlesOnTheStartingPage() {
        var now = 0L
        val card = NewsCarousel(3, initialIndex = 1) { now }
        val sync = NewsPagerSync(card::setPagerMoving)
        card.setVisible(true)
        card.showResult(card.index, Any())
        sync.observe(1, 1, moving = false)
        now = 3_900
        sync.observe(1, 1, moving = true)
        assertNull(card.deadlineMillis)
        now = 4_000
        card.tick()
        assertEquals(1, card.index)

        now = 4_500
        sync.observe(1, 1, moving = false)
        assertEquals(12_500L, card.deadlineMillis)
        now = 12_499
        card.tick()
        assertEquals(1, card.index)
        now++
        card.tick()
        assertEquals(2, card.index)
        card.showResult(2, Any())
        assertEquals(16_500L, card.deadlineMillis)

        assertEquals(NewsPagerChange.ShowOwner, sync.observe(2, 1, moving = false))
        sync.observe(2, 1, moving = true)
        assertEquals(16_500L, card.deadlineMillis)
        sync.observe(2, 2, moving = false)
        assertEquals(16_500L, card.deadlineMillis)
    }

    @Test fun aPointerStillHeldAfterPagerMotionEndsKeepsTheDeadlinePaused() {
        var now = 0L
        val card = NewsCarousel(3) { now }
        val sync = NewsPagerSync(card::setPagerMoving)
        card.setVisible(true)
        card.showResult(card.index, Any())
        sync.observe(0, 0, moving = false)
        card.beginDrag()
        sync.observe(0, 0, moving = true)
        now = 5_000
        sync.observe(0, 0, moving = false)
        assertNull(card.deadlineMillis)
        now = 20_000
        card.tick()
        assertEquals(0, card.index)
        card.endDrag(0)
        assertEquals(28_000L, card.deadlineMillis)
    }

    @Test fun pointerlessSettlementUpdatesIndexAndDefersButAutomaticSettlementKeepsCadence() {
        var now = 0L
        val card = NewsCarousel(3) { now }
        card.setVisible(true)
        card.showResult(card.index, Any())
        now = 4_000
        card.tick()
        card.pagerSettled(1)
        card.showResult(1, Any())
        assertEquals(8_000L, card.deadlineMillis)
        now = 6_000
        card.pagerSettled(2)
        card.showResult(2, Any())
        assertEquals(2, card.index)
        assertEquals(14_000L, card.deadlineMillis)
        now = 7_000
        card.pagerSettled(2)
        assertEquals(14_000L, card.deadlineMillis)
        now = 14_000
        card.tick()
        card.pagerSettled(0)
        card.showResult(0, Any())
        assertEquals(0, card.index)
        assertEquals(18_000L, card.deadlineMillis)
    }
}
