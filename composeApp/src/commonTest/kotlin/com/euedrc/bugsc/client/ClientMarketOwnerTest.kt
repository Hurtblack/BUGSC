package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ClientMarketOwnerTest {
    private val session = ScmClientSession(userId = 7, accessToken = "fixture-only")
    private val order = ClientMarketOrder("order-1", ClientMarketType.SELL, "钛", 3, "12.50", ClientMarketVisibility.VISIBLE, creatorId = 7)
    private open class Service : ClientMarketService {
        override val available = true
        val calls = mutableListOf<ClientMarketListRequest>()
        val writes = mutableListOf<ClientMarketMutation>()
        override suspend fun page(session: ScmClientSession?, request: ClientMarketListRequest): ClientMarketResult<ClientMarketOrderPage> {
            calls += request
            return ClientMarketResult.Success(ClientMarketOrderPage(emptyList(), 0))
        }
        override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
            writes += mutation
            return ClientMarketResult.Success(ClientMarketReceipt())
        }
    }
    @Test fun publicReadMayBeAnonymousButWritesRequireSessionAndTwoSeparateActions() = runBlocking {
        val service = Service()
        val owner = ClientMarketOwner(this, service, null)
        owner.searchPublic()?.join()
        assertEquals(1, service.calls.size)
        assertFalse(owner.prepare(ClientMarketMutation.Delete("order-1")))
        assertTrue(service.writes.isEmpty())
        owner.replaceSession(session)
        owner.openOrder(order)
        assertTrue(owner.prepare(ClientMarketMutation.Delete("order-1")))
        val review = assertNotNull(owner.pending)
        assertTrue(service.writes.isEmpty())
        assertNotNull(owner.confirm(review)).join()
        assertNull(owner.confirm(review))
        assertEquals<List<ClientMarketMutation>>(listOf(ClientMarketMutation.Delete("order-1")), service.writes)
    }
    @Test fun failedAppendRetainsSnapshotAndRetryKeepsCommittedQueryAndPage() = runBlocking {
        var fail = false
        val service = object : Service() {
            override suspend fun page(session: ScmClientSession?, request: ClientMarketListRequest): ClientMarketResult<ClientMarketOrderPage> {
                calls += request
                if (fail) return ClientMarketResult.Failure(ClientMarketFailure.UNAVAILABLE)
                return ClientMarketResult.Success(ClientMarketOrderPage(listOf(order.copy(orderNumber = "order-${request.page}")), 2))
            }
        }
        val owner = ClientMarketOwner(this, service, session)
        owner.keyword = " 钛 "
        owner.searchPublic()?.join()
        fail = true
        owner.keyword = "another-input"
        owner.loadMorePublic()?.join()
        assertEquals(listOf("order-1"), owner.publicOrders.map { it.orderNumber })
        assertEquals(1, owner.publicPage)
        fail = false
        owner.retryRead()?.join()
        assertEquals(2, owner.publicPage)
        assertEquals("钛", service.calls.last().keyword)
        assertEquals(2, service.calls.last().page)
    }
    @Test fun newAccountInvalidatesPreparedAndLateReadCompletions() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val service = object : Service() {
            override suspend fun page(session: ScmClientSession?, request: ClientMarketListRequest): ClientMarketResult<ClientMarketOrderPage> {
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
                return ClientMarketResult.Success(ClientMarketOrderPage(listOf(order), 1))
            }
        }
        val owner = ClientMarketOwner(this, service, session)
        val reading = assertNotNull(owner.searchPublic())
        var old: ClientMarketReview? = null
        try {
            withTimeout(5_000) { started.await() }
            owner.openOrder(order)
            assertTrue(owner.prepare(ClientMarketMutation.Delete("order-1")))
            old = assertNotNull(owner.pending)
            owner.replaceSession(null)
        } finally {
            release.complete(Unit)
            reading.join()
        }
        assertTrue(owner.publicOrders.isEmpty())
        assertNull(owner.pending)
        assertNull(owner.confirm(assertNotNull(old)))
        assertTrue(service.writes.isEmpty())
    }
    @Test fun unknownMutationIsNeverReplayedAndRequiresExplicitReconciliation() = runBlocking {
        val service = object : Service() {
            override suspend fun ownOrders(session: ScmClientSession?, request: ClientMarketListRequest) =
                ClientMarketResult.Success(ClientMarketOrderPage(listOf(order), 1))
            override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
                writes += mutation
                return ClientMarketResult.Failure(ClientMarketFailure.UNKNOWN_RESULT)
            }
        }
        val owner = ClientMarketOwner(this, service, session)
        owner.openOrder(order)
        val command = ClientMarketMutation.QuantityAdd("order-1")
        assertTrue(owner.prepare(command))
        val review = assertNotNull(owner.pending)
        owner.confirm(review)?.join()
        assertTrue(owner.unknownResult)
        assertFalse(owner.prepare(command))
        assertNull(owner.confirm(review))
        assertFalse(owner.acknowledgeUnknown())
        owner.refreshOwn()?.join()
        assertTrue(owner.unknownResult)
        assertTrue(owner.acknowledgeUnknown())
        assertTrue(owner.prepare(command))
        assertEquals(1, service.writes.size)
    }
    @Test fun cancellingPreviewMakesNoRequestAndCannotConfirmAnObsoletePreview() = runBlocking {
        val service = Service()
        val owner = ClientMarketOwner(this, service, session)
        owner.openOrder(order)
        owner.prepare(ClientMarketMutation.Delete("order-1"))
        val review = assertNotNull(owner.pending)
        owner.cancelPreview()
        assertNull(owner.pending)
        assertNull(owner.confirm(review))
        assertTrue(service.writes.isEmpty())
    }
    @Test fun unknownResultSurvivesPageOwnerReplacementForSameProviderAndAccount() = runBlocking {
        val service = object : Service() {
            override suspend fun ownOrders(session: ScmClientSession?, request: ClientMarketListRequest) =
                ClientMarketResult.Success(ClientMarketOrderPage(listOf(order), 1))
            override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
                writes += mutation
                return ClientMarketResult.Failure(ClientMarketFailure.UNKNOWN_RESULT)
            }
        }
        val first = ClientMarketOwner(this, service, session)
        first.openOrder(order)
        first.prepare(ClientMarketMutation.Delete("order-1"))
        first.confirm(assertNotNull(first.pending))?.join()
        first.leave()
        val next = ClientMarketOwner(this, service, session.copy(accessToken = "replacement-fixture-only"))
        next.openOrder(order)
        assertTrue(next.unknownResult)
        assertFalse(next.prepare(ClientMarketMutation.Delete("order-1")))
        next.refreshOwn()?.join()
        assertTrue(next.acknowledgeUnknown())
        assertEquals(1, service.writes.size)
    }

    @Test fun inFlightWriteBlocksASecondOwnerAndLeavingMarksUnknown() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val service = object : Service() {
            override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
                writes += mutation
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
                return ClientMarketResult.Success(ClientMarketReceipt())
            }
        }
        val first = ClientMarketOwner(this, service, session)
        first.openOrder(order)
        first.prepare(ClientMarketMutation.QuantityAdd("order-1"))
        val work = assertNotNull(first.confirm(assertNotNull(first.pending)))
        var next: ClientMarketOwner? = null
        var admitted = false
        try {
            withTimeout(5_000) { started.await() }
            next = ClientMarketOwner(this, service, session)
            next.openOrder(order)
            admitted = next.prepare(ClientMarketMutation.QuantityAdd("order-1"))
        } finally {
            first.leave()
            release.complete(Unit)
            work.join()
        }
        assertFalse(admitted)
        assertTrue(assertNotNull(next).unknownResult)
        assertEquals(1, service.writes.size)
    }
    @Test fun unknownUploadRequiresItsOwnFreshImageStatusInsteadOfAnUnrelatedOrderRefresh() = runBlocking {
        val service = object : Service() {
            override suspend fun ownOrders(session: ScmClientSession?, request: ClientMarketListRequest) =
                ClientMarketResult.Success(ClientMarketOrderPage(emptyList(), 0))
            override suspend fun imageStatus(session: ScmClientSession?, itemId: Long) =
                ClientMarketResult.Success<ClientMarketImageStatus?>(null)
            override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation) =
                ClientMarketResult.Failure(ClientMarketFailure.UNKNOWN_RESULT)
        }
        val owner = ClientMarketOwner(this, service, session)
        owner.addItem(ClientMarketItem(11, "钛"))
        owner.refreshImageStatus(11)?.join()
        assertTrue(owner.prepare(ClientMarketMutation.Upload(11, ClientMarketImage(byteArrayOf(1), "image/png", "titanium.png"))))
        owner.confirm(assertNotNull(owner.pending))?.join()
        owner.refreshOwn()?.join()
        assertFalse(owner.acknowledgeUnknown())
        owner.refreshImageStatus(11)?.join()
        assertTrue(owner.acknowledgeUnknown())
    }

    @Test fun leavingCannotReconcileAnOperationWhileThePhysicalProviderStillRuns() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val service = object : Service() {
            override suspend fun ownOrders(session: ScmClientSession?, request: ClientMarketListRequest) =
                ClientMarketResult.Success(ClientMarketOrderPage(listOf(order), 1))
            override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
                writes += mutation
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
                return ClientMarketResult.Success(ClientMarketReceipt())
            }
        }
        val first = ClientMarketOwner(this, service, session)
        first.openOrder(order)
        first.prepare(ClientMarketMutation.QuantityAdd("order-1"))
        val work = assertNotNull(first.confirm(assertNotNull(first.pending)))
        var secondWrite: kotlinx.coroutines.Job? = null
        var next: ClientMarketOwner? = null
        var physicalBusy = false
        var acknowledgedWhileRunning = false
        var admitted = false
        var writesWhileRunning = 0
        try {
            withTimeout(5_000) { started.await() }
            first.leave()
            val current = ClientMarketOwner(this, service, session.copy(accessToken = "replacement-fixture-only"))
            next = current
            current.openOrder(order)
            physicalBusy = current.writing
            current.refreshUnknown()?.join()
            acknowledgedWhileRunning = current.acknowledgeUnknown()
            admitted = current.prepare(ClientMarketMutation.QuantityAdd("order-1"))
            current.pending?.let { secondWrite = current.confirm(it) }
            yield()
            writesWhileRunning = service.writes.size
        } finally {
            release.complete(Unit)
            withTimeout(5_000) { work.join(); secondWrite?.join() }
        }
        assertTrue(physicalBusy)
        assertFalse(acknowledgedWhileRunning)
        assertFalse(admitted)
        assertEquals(1, writesWhileRunning)
        assertTrue(assertNotNull(next).unknownResult)
        // A pre-completion read cannot stand in for checking the final remote state.
        assertFalse(next.acknowledgeUnknown())
        next.refreshUnknown()?.join()
        assertTrue(next.acknowledgeUnknown())
        first.close(); next.close()
    }

    @Test fun readStartedBeforePhysicalCompletionCannotAcknowledgeAfterItFinishes() = runBlocking {
        val writeStarted = CompletableDeferred<Unit>()
        val releaseWrite = CompletableDeferred<Unit>()
        val readStarted = CompletableDeferred<Unit>()
        val releaseRead = CompletableDeferred<Unit>()
        val service = object : Service() {
            override suspend fun ownOrders(session: ScmClientSession?, request: ClientMarketListRequest): ClientMarketResult<ClientMarketOrderPage> {
                readStarted.complete(Unit)
                withContext(NonCancellable) { releaseRead.await() }
                return ClientMarketResult.Success(ClientMarketOrderPage(listOf(order), 1))
            }
            override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
                writes += mutation
                writeStarted.complete(Unit)
                withContext(NonCancellable) { releaseWrite.await() }
                return ClientMarketResult.Success(ClientMarketReceipt())
            }
        }
        val first = ClientMarketOwner(this, service, session)
        first.openOrder(order)
        first.prepare(ClientMarketMutation.QuantityAdd("order-1"))
        val work = assertNotNull(first.confirm(assertNotNull(first.pending)))
        var reading: kotlinx.coroutines.Job? = null
        var next: ClientMarketOwner? = null
        try {
            withTimeout(5_000) { writeStarted.await() }
            first.leave()
            next = ClientMarketOwner(this, service, session.copy(accessToken = "replacement-fixture-only"))
            reading = assertNotNull(next.refreshUnknown())
            withTimeout(5_000) { readStarted.await() }
            releaseWrite.complete(Unit)
            withTimeout(5_000) { work.join() }
        } finally {
            releaseWrite.complete(Unit); releaseRead.complete(Unit)
            withTimeout(5_000) { work.join(); reading?.join() }
        }
        assertFalse(assertNotNull(next).acknowledgeUnknown())
        assertTrue(next.unknownResult)
        assertFalse(next.prepare(ClientMarketMutation.QuantityAdd("order-1")))
        assertEquals(1, service.writes.size)
        first.close(); next.close()
    }

    @Test fun successfulUploadInvalidatesOldApprovalUntilItsFollowUpStatusReadCompletes() = runBlocking {
        val statusStarted = CompletableDeferred<Unit>()
        val releaseStatus = CompletableDeferred<Unit>()
        var uploaded = false
        val service = object : Service() {
            override suspend fun imageStatus(session: ScmClientSession?, itemId: Long): ClientMarketResult<ClientMarketImageStatus?> {
                if (uploaded) withContext(NonCancellable) { statusStarted.complete(Unit); releaseStatus.await() }
                return ClientMarketResult.Success(null)
            }
            override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
                writes += mutation; uploaded = true
                return ClientMarketResult.Success(ClientMarketReceipt())
            }
        }
        val owner = ClientMarketOwner(this, service, session)
        val upload = ClientMarketMutation.Upload(11, ClientMarketImage(byteArrayOf(1), "image/png", "fixture.png"))
        var admitted = false
        var hadObsoleteStatus = true
        try {
            owner.addItem(ClientMarketItem(11, "钛"))
            owner.refreshImageStatus(11)?.join()
            assertTrue(owner.prepare(upload))
            owner.confirm(assertNotNull(owner.pending))?.join()
            withTimeout(5_000) { statusStarted.await() }
            hadObsoleteStatus = owner.imageStatuses.containsKey(11)
            admitted = owner.prepare(upload)
        } finally {
            releaseStatus.complete(Unit)
            owner.close()
            yield()
        }
        assertFalse(hadObsoleteStatus)
        assertFalse(admitted)
        assertEquals(1, service.writes.size)
    }

    @Test fun uploadConfirmationCannotUseAnApprovalSnapshotFromBeforeAStatusRefresh() = runBlocking {
        val service = object : Service() {
            override suspend fun imageStatus(session: ScmClientSession?, itemId: Long): ClientMarketResult<ClientMarketImageStatus?> = ClientMarketResult.Success(null)
        }
        val owner = ClientMarketOwner(this, service, session)
        owner.addItem(ClientMarketItem(11, "钛"))
        owner.refreshImageStatus(11)?.join()
        assertTrue(owner.prepare(ClientMarketMutation.Upload(11, ClientMarketImage(byteArrayOf(1), "image/png", "fixture.png"))))
        val preview = assertNotNull(owner.pending)
        owner.refreshImageStatus(11)?.join()
        val obsolete = owner.confirm(preview)
        obsolete?.join()
        assertNull(obsolete)
        assertTrue(service.writes.isEmpty())
        owner.close()
    }

    @Test fun oneOwnersUploadInvalidatesAnotherOwnersEarlierApprovalSnapshot() = runBlocking {
        val service = object : Service() {
            override suspend fun imageStatus(session: ScmClientSession?, itemId: Long): ClientMarketResult<ClientMarketImageStatus?> = ClientMarketResult.Success(null)
        }
        val first = ClientMarketOwner(this, service, session)
        val second = ClientMarketOwner(this, service, session.copy(accessToken = "replacement-fixture-only"))
        try {
            val item = ClientMarketItem(11, "钛")
            first.addItem(item); second.addItem(item)
            first.refreshImageStatus(11)?.join(); second.refreshImageStatus(11)?.join()
            val upload = ClientMarketMutation.Upload(11, ClientMarketImage(byteArrayOf(1), "image/png", "fixture.png"))
            assertTrue(first.prepare(upload))
            first.confirm(assertNotNull(first.pending))?.join()
            yield()
            assertFalse(second.prepare(upload))
            assertEquals(1, service.writes.size)
            second.refreshImageStatus(11)?.join()
            assertTrue(second.prepare(upload))
        } finally { first.close(); second.close() }
    }
}
