package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Owned by the news UI dispatcher. Only the loader switches dispatchers for network and decode. */
internal class NewsBitmapBudget(private val limitBytes: Long = 32L * 1024 * 1024) {
    companion object {
        // A retiring host may still own an uninterruptible decode when its replacement starts.
        val processWide = NewsBitmapBudget()
    }

    var usedBytes = 0L
        private set
    private val waiting = ArrayDeque<Waiter>()

    private class Waiter(val bytes: Long) {
        val ready = CompletableDeferred<Unit>()
        var lease: Lease? = null
    }

    inner class Lease internal constructor(private var bytes: Long) {
        fun settle(actual: Long) {
            if (actual !in 1..bytes) throw NewsImageException(NewsImageError.TooLarge)
            val refund = bytes - actual
            bytes = actual
            release(refund)
        }

        fun close() {
            val refund = bytes
            bytes = 0
            release(refund)
        }
    }

    suspend fun reserve(bytes: Long): Lease {
        require(bytes in 1..limitBytes)
        currentCoroutineContext().ensureActive()
        val waiter = Waiter(bytes)
        waiting.addLast(waiter)
        admitWaiters()
        try {
            waiter.ready.await()
            currentCoroutineContext().ensureActive()
            return checkNotNull(waiter.lease)
        } catch (cancelled: CancellationException) {
            waiting.remove(waiter)
            waiter.lease?.close()
            admitWaiters()
            throw cancelled
        }
    }

    private fun release(bytes: Long) {
        if (bytes == 0L) return
        usedBytes -= bytes
        admitWaiters()
    }

    private fun admitWaiters() {
        while (waiting.isNotEmpty()) {
            val next = waiting.first()
            if (next.bytes > limitBytes - usedBytes) return
            waiting.removeFirst()
            usedBytes += next.bytes
            next.lease = Lease(next.bytes)
            next.ready.complete(Unit)
        }
    }
}

/** One displayed image. An in-progress decoder owns its reservation until its coroutine exits. */
internal class NewsImageSlot(
    private val budget: NewsBitmapBudget,
    private val load: suspend (String, NewsImageSize) -> ImageBitmap,
) {
    // Snapshot records may outlive this display position. Only the attempt number enters Compose state.
    var bitmap: ImageBitmap? = null
        private set
    var finishedAttempt by mutableStateOf<Long?>(null)
        private set
    var error by mutableStateOf<NewsImageError?>(null)
        private set

    private var generation = 0L
    private var job: Job? = null
    private var published: NewsBitmapBudget.Lease? = null

    fun clear() {
        generation++
        bitmap = null
        finishedAttempt = null
        error = null
        job?.cancel()
        job = null
        published?.close()
        published = null
    }

    fun show(scope: CoroutineScope, url: String, size: NewsImageSize): Job {
        clear()
        val attempt = generation
        return scope.launch {
            val lease = budget.reserve(size.maxEdge.toLong() * size.maxEdge * 4)
            var transferred = false
            try {
                val decoded = load(url, size)
                ensureActive()
                if (attempt != generation) return@launch
                lease.settle(decoded.width.toLong() * decoded.height * 4)
                published = lease
                transferred = true
                bitmap = decoded
                finishedAttempt = attempt
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: NewsImageException) {
                ensureActive()
                if (attempt == generation) {
                    error = failure.error
                    finishedAttempt = attempt
                }
            } finally {
                if (!transferred) lease.close()
            }
        }.also { job = it }
    }
}
