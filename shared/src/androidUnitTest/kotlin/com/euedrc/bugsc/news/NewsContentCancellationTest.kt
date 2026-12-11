package com.euedrc.bugsc.news

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class NewsContentCancellationTest {
    @Test fun cancellationAtWorkerDispatchPropagatesWithoutPublishing(): Unit = runBlocking {
        val item = NewsItem("title", "", "", "", emptyList(), "link", "", "", NewsSourceContent("", listOf("body")))
        val gate = WorkerDispatchGate()
        var published = false
        var sawCancellation = false
        val projection = launch(gate, start = CoroutineStart.UNDISPATCHED) {
            try {
                NewsContentProjector.project(item)
                published = true
            } catch (cancelled: CancellationException) {
                sawCancellation = true
                throw cancelled
            }
        }
        try {
            assertTrue(gate.entered.await(10, TimeUnit.SECONDS), "Projection must enter its Default worker")
            projection.cancel(CancellationException("reader left"))
        } finally {
            gate.release.countDown()
        }
        projection.join()
        assertTrue(sawCancellation)
        assertFalse(published)
    }

    private class WorkerDispatchGate : ThreadContextElement<Unit>, AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<WorkerDispatchGate>

        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun updateThreadContext(context: CoroutineContext) {
            if (context[ContinuationInterceptor] === Dispatchers.Default) {
                entered.countDown()
                release.await()
            }
        }

        override fun restoreThreadContext(context: CoroutineContext, oldState: Unit) = Unit
    }
}
