package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*
import kotlin.test.*

class ClientWarehouseOwnerTest {
    private val account = ScmClientSession(accessToken = "test-token-not-logged", userId = 7)
    private val item = ClientWarehouseInventoryItem(11, 12, "钛", quantity = Long.MAX_VALUE, reservedQuantity = 1, spaceId = 3,
        location = ClientWarehouseLocation(5, "Location"))
    private open inner class Service : ClientWarehouseService {
        override var available = true
        var reads = 0
        val writes = mutableListOf<Pair<String, String?>>()
        var outcome: ClientWarehouseWriteResult = ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt())
        override suspend fun spaces(session: ScmClientSession) = listOf(ClientWarehouseSpace(3, 5, "Space")).also { reads++ }
        override suspend fun locations(session: ScmClientSession, keyword: String) = listOf(ClientWarehouseLocation(5, "Location"))
        override suspend fun inventory(session: ScmClientSession, pageNo: Int, pageSize: Int, spaceId: Long?, keyword: String): ClientWarehouseInventoryPage {
            assertEquals(account, session); reads++; return ClientWarehouseInventoryPage(listOf(item), 1)
        }
        override suspend fun searchItems(session: ScmClientSession, keyword: String) = listOf(ClientWarehouseItemOption(12, "钛"))
        override suspend fun createSpace(session: ScmClientSession, draft: ClientWarehouseSpaceDraft): ClientWarehouseWriteResult { writes += "create" to null; return outcome }
        override suspend fun stockIn(session: ScmClientSession, draft: ClientWarehouseStockInDraft, idempotencyKey: String): ClientWarehouseWriteResult {
            assertEquals(account, session); assertEquals(Long.MAX_VALUE - 1, draft.quantity)
            writes += "in" to idempotencyKey; return outcome
        }
        override suspend fun stockOut(session: ScmClientSession, item: ClientWarehouseInventoryItem, draft: ClientWarehouseStockOutDraft, idempotencyKey: String): ClientWarehouseWriteResult { writes += "out" to idempotencyKey; return outcome }
        override suspend fun listForSale(session: ScmClientSession, item: ClientWarehouseInventoryItem, draft: ClientWarehouseSellDraft, idempotencyKey: String): ClientWarehouseWriteResult { writes += "sell" to idempotencyKey; return outcome }
    }

    @Test fun disabledOrUnauthenticatedClientsMakeNoPrivateCalls() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service().apply { available = false }
            val disabled = ClientWarehouseOwner(scope, service, account)
            assertNull(disabled.refresh())
            assertNull(disabled.loadLocations(""))
            assertNull(disabled.searchItems("钛"))
            service.available = true
            val signedOut = ClientWarehouseOwner(scope, service, ScmClientSession())
            assertNull(signedOut.refresh())
            assertEquals(0, service.reads)
            assertTrue(service.writes.isEmpty())
        } finally { scope.cancel() }
    }

    @Test fun onlyTheCurrentReviewCanCommitOnceWithAnExactLongQuantityAndStableKey() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service()
            val owner = ClientWarehouseOwner(scope, service, account, newKey = { "unique-key" })
            assertNotNull(owner.refresh()).join()
            assertNotNull(owner.searchItems("钛")).join()
            val mutation = ClientWarehouseMutation.StockIn(ClientWarehouseStockInDraft(3, 12, Long.MAX_VALUE - 1))
            val review = assertNotNull(owner.review(mutation))
            assertTrue(service.writes.isEmpty())
            assertNotNull(owner.confirm(review)).join()
            assertNull(owner.confirm(review))
            assertEquals(1, service.writes.size)
            assertTrue(service.writes.single().second!!.contains("unique-key"))
        } finally { scope.cancel() }
    }

    @Test fun unknownResultsLockNewWritesUntilAnExplicitReadAndUserVerification() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val service = Service().apply { outcome = ClientWarehouseWriteResult.Unknown }
            val owner = ClientWarehouseOwner(scope, service, account)
            assertNotNull(owner.refresh()).join()
            val action = ClientWarehouseMutation.StockOut(item, ClientWarehouseStockOutDraft(1, ClientWarehouseStockOutReason.PHYSICAL_WITHDRAWAL))
            assertNotNull(owner.confirm(assertNotNull(owner.review(action)))).join()
            assertTrue(owner.needsVerification)
            assertNull(owner.review(action))
            assertFalse(owner.acknowledgeVerified())
            assertNotNull(owner.refresh()).join()
            assertTrue(owner.needsVerification, "A read is not the user's confirmation of an ambiguous write")
            assertTrue(owner.acknowledgeVerified())
            assertFalse(owner.needsVerification)
            assertEquals(1, service.writes.size)
            assertNotNull(owner.review(action))
            Unit
        } finally { scope.cancel() }
    }

    @Test fun malformedAndFailingReadsPreserveTheLastCompleteInventoryWithoutRawErrors() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            var fail = false
            val service = object : Service() {
                override suspend fun inventory(session: ScmClientSession, pageNo: Int, pageSize: Int, spaceId: Long?, keyword: String): ClientWarehouseInventoryPage {
                    if (fail) error("private-service-response-token")
                    return super.inventory(session, pageNo, pageSize, spaceId, keyword)
                }
            }
            val owner = ClientWarehouseOwner(scope, service, account)
            assertNotNull(owner.refresh()).join()
            fail = true
            assertNotNull(owner.searchInventory(1, 3, "new input")).join()
            assertEquals(listOf(item), owner.state.inventory)
            assertFalse(owner.state.message.orEmpty().contains("private"))
            assertFalse(owner.state.busy)
        } finally { scope.cancel() }
    }

    @Test fun leavingDuringAWriteRetainsTheUnknownLockAcrossAReplacementOwner() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val gate = ClientWarehouseWriteGate()
        try {
            val service = object : Service() {
                override suspend fun stockOut(session: ScmClientSession, item: ClientWarehouseInventoryItem, draft: ClientWarehouseStockOutDraft, idempotencyKey: String): ClientWarehouseWriteResult {
                    writes += "out" to idempotencyKey; started.complete(Unit)
                    withContext(NonCancellable) { release.await() }
                    return ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt())
                }
            }
            val old = ClientWarehouseOwner(scope, service, account, gate)
            assertNotNull(old.refresh()).join()
            val mutation = ClientWarehouseMutation.StockOut(item, ClientWarehouseStockOutDraft(1, ClientWarehouseStockOutReason.DISCARDED))
            val pending = assertNotNull(old.confirm(assertNotNull(old.review(mutation))))
            started.await()
            old.retire()
            val replacement = ClientWarehouseOwner(scope, service, account, gate)
            assertNotNull(replacement.refresh()).join()
            assertTrue(replacement.needsVerification)
            assertNull(replacement.review(mutation))
            release.complete(Unit)
            pending.join()
            assertTrue(replacement.needsVerification)
            assertFalse(replacement.acknowledgeVerified(), "A read completed before the uncertain write ended cannot verify it")
            assertNotNull(replacement.refresh()).join()
            assertTrue(replacement.acknowledgeVerified())
            assertTrue(old.state.inventory.isEmpty())
            assertEquals(1, service.writes.size)
        } finally { release.complete(Unit); scope.cancel() }
    }
}
