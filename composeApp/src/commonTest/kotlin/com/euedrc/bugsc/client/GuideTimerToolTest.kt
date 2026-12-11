package com.euedrc.bugsc.client

import com.euedrc.bugsc.timer.*
import kotlinx.coroutines.*
import kotlin.test.*

class GuideTimerToolTest {
    private val now = 100000L
    private val previous = HangarTimerAnchor(List(5) { HangarTimerEngine.LightColor.RED }, now - 10)
    private val fresh = HangarTimerSyncCandidate("exec.xyxyll.com", now, 11100.0)
    private class Store(var value: HangarTimerAnchor? = null) : HangarTimerStore {
        var writes = 0
        var fail = false
        var failRead = false
        override suspend fun load(): HangarTimerAnchor? {
            if (failRead) error("SECRET latest-store/token")
            return value
        }
        override suspend fun save(anchor: HangarTimerAnchor) {
            if (fail) error("SECRET upstream/address/token")
            writes++; value = anchor
        }
    }

    @Test fun toolInvocationSyncsExistingSourceAndPersistsBeforeClaimingFreshResult() = runBlocking {
        val store = Store(previous); var requests = 0
        val tool = GuideTimerTool(store, { requests++; fresh }, { now })
        val result = tool.execute()
        assertEquals(1, requests)
        assertEquals(1, store.writes)
        assertEquals(fresh.lights, store.value?.lights)
        assertEquals(fresh.projectedAnchorSeconds, store.value?.anchorAtSeconds)
        assertTrue(result.source.contains("exec.xyxyll.com"))
        assertTrue(result.text.contains("开启"))
        assertTrue(result.found)
    }

    @Test fun failedSyncPreservesConfirmedCalibrationAndNeverExposesRawException() = runBlocking {
        val store = Store(previous)
        val result = GuideTimerTool(store, { error("SECRET upstream/address/token") }, { now }).execute()
        assertEquals(previous, store.value)
        assertEquals(0, store.writes)
        assertTrue(result.found)
        assertTrue(result.source.contains("本地"))
        assertTrue(result.text.contains("同步失败"))
        assertFalse(result.text.contains("SECRET"))
    }

    @Test fun failedSyncWithoutCalibrationDoesNotInventDefaultTimer() = runBlocking {
        val store = Store()
        val result = GuideTimerTool(store, { error("network") }, { now }).execute()
        assertFalse(result.found)
        assertTrue(result.source.contains("不可用"))
        assertEquals(0, store.writes)
        assertNull(store.value)
    }

    @Test fun failedSaveKeepsPriorCalibrationAndDoesNotClaimSuccessfulSync() = runBlocking {
        val store = Store(previous).apply { fail = true }
        val result = GuideTimerTool(store, { fresh }, { now }).execute()
        assertEquals(previous, store.value)
        assertTrue(result.source.contains("本地"))
        assertTrue(result.text.contains("失败"))
        assertFalse(result.text.contains("SECRET"))
    }

    @Test fun cancellationPropagatesWithoutSavingOrPretendingFallbackSucceeded() = runBlocking {
        val store = Store(previous)
        assertFailsWith<CancellationException> {
            GuideTimerTool(store, { throw CancellationException("cancel") }, { now }).execute()
        }
        assertEquals(0, store.writes)
        assertEquals(previous, store.value)
    }

    @Test fun cancelledLateSyncCannotSaveOverExistingCalibration() = runBlocking {
        val store = Store(previous)
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val pending = launch {
            GuideTimerTool(store, {
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
                fresh
            }, { now }).execute()
        }
        started.await(); pending.cancel(); release.complete(Unit); pending.join()
        assertEquals(0, store.writes)
        assertEquals(previous, store.value)
    }

    @Test fun manualCalibrationChangedDuringFetchWinsOverObsoleteSync() = runBlocking {
        val store = Store(previous)
        val manual = HangarTimerAnchor(List(5) { HangarTimerEngine.LightColor.GRAY }, now)
        val result = GuideTimerTool(store, { store.value = manual; fresh }, { now }).execute()
        assertEquals(manual, store.value)
        assertEquals(0, store.writes)
        assertTrue(result.source.contains("本地"))
        assertTrue(result.text.contains("更新"))
    }

    @Test fun changedCalibrationIsRereadAfterSyncFailureWithoutReturningOldCurrentState() = runBlocking {
        val store = Store(previous)
        val manual = HangarTimerAnchor(List(5) { HangarTimerEngine.LightColor.GRAY }, now)
        val result = GuideTimerTool(store, { store.value = manual; error("SECRET upstream") }, { now }).execute()
        assertEquals(manual, store.value)
        assertEquals(0, store.writes)
        assertTrue(result.text.contains("校准epoch秒 $now"))
        assertFalse(result.text.contains("校准epoch秒 ${previous.anchorAtSeconds}"))
        assertTrue(result.text.contains("同步失败"))
        assertTrue(result.source.contains("当前本地"))
        assertFalse(result.text.contains("SECRET"))
    }

    @Test fun changedCalibrationIsRereadAfterSyncTimeoutWithoutReturningOldCurrentState() = runBlocking {
        val store = Store(previous)
        val manual = HangarTimerAnchor(List(5) { HangarTimerEngine.LightColor.GREEN }, now)
        val result = GuideTimerTool(store, {
            store.value = manual
            // Exercise the same timeout catch without a thirty-second test delay.
            withTimeout(1) { delay(10000); fresh }
        }, { now }).execute()
        assertEquals(manual, store.value)
        assertEquals(0, store.writes)
        assertTrue(result.text.contains("校准epoch秒 $now"))
        assertFalse(result.text.contains("校准epoch秒 ${previous.anchorAtSeconds}"))
        assertTrue(result.text.contains("同步超时"))
        assertTrue(result.source.contains("当前本地"))
    }

    @Test fun calibrationClearedDuringFailedSyncDoesNotReviveEarlierConfirmedSnapshot() = runBlocking {
        val store = Store(previous)
        val result = GuideTimerTool(store, { store.value = null; error("network") }, { now }).execute()
        assertNull(store.value)
        assertEquals(0, store.writes)
        assertFalse(result.found)
        assertTrue(result.source.contains("不可用"))
        assertFalse(result.text.contains("校准epoch秒 ${previous.anchorAtSeconds}"))
    }

    @Test fun failedReloadLabelsEarlierSnapshotAsUnverifiedInsteadOfCurrentCalibration() = runBlocking {
        val store = Store(previous)
        val result = GuideTimerTool(store, { store.failRead = true; error("network") }, { now }).execute()
        assertEquals(previous, store.value)
        assertEquals(0, store.writes)
        assertTrue(result.found)
        assertTrue(result.source.contains("此前"))
        assertFalse(result.source.contains("当前"))
        assertTrue(result.text.contains("无法确认当前"))
        assertFalse(result.text.contains("SECRET"))
    }
}
