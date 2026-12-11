package com.euedrc.bugsc.client

import com.euedrc.bugsc.auth.*
import com.euedrc.bugsc.scm.*
import kotlinx.coroutines.*
import kotlin.test.*

class ClientWarehouseAccountBoundaryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val item = ClientWarehouseInventoryItem(1, 2, "Item", quantity = 10, spaceId = 3, location = ClientWarehouseLocation(4, "Location"))
    private open inner class Warehouse : ClientWarehouseService {
        override val available = true
        var reads = 0; var writes = 0
        override suspend fun spaces(session: ScmClientSession) = listOf(ClientWarehouseSpace(3, 4, "Space"))
        override suspend fun locations(session: ScmClientSession, keyword: String) = listOf(ClientWarehouseLocation(4, "Location"))
        override suspend fun inventory(session: ScmClientSession, pageNo: Int, pageSize: Int, spaceId: Long?, keyword: String): ClientWarehouseInventoryPage {
            reads++; return ClientWarehouseInventoryPage(listOf(item), 1)
        }
        override suspend fun searchItems(session: ScmClientSession, keyword: String) = listOf(ClientWarehouseItemOption(2, "Item"))
        override suspend fun createSpace(session: ScmClientSession, draft: ClientWarehouseSpaceDraft): ClientWarehouseWriteResult { writes++; return ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt()) }
        override suspend fun stockIn(session: ScmClientSession, draft: ClientWarehouseStockInDraft, idempotencyKey: String): ClientWarehouseWriteResult { writes++; return ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt()) }
        override suspend fun stockOut(session: ScmClientSession, item: ClientWarehouseInventoryItem, draft: ClientWarehouseStockOutDraft, idempotencyKey: String): ClientWarehouseWriteResult { writes++; return ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt()) }
        override suspend fun listForSale(session: ScmClientSession, item: ClientWarehouseInventoryItem, draft: ClientWarehouseSellDraft, idempotencyKey: String): ClientWarehouseWriteResult { writes++; return ClientWarehouseWriteResult.Confirmed(ClientWarehouseReceipt()) }
    }
    private fun accounts(warehouse: ClientWarehouseService): AccountSessionOwner {
        val scm = object : ScmAccountService {
            override val available = true
            override suspend fun login(session: ScmClientSession, email: String, password: String, code: String) =
                ScmLoginOutcome.Success("fixture", ScmClientSession(email, "fixture-$email", userId = if (email == "A") 7 else 8))
        }
        val official = object : RsiAccountService {
            override suspend fun login(input: RsiLoginInput): RsiLoginOutcome = error("unused")
            override suspend fun captcha(session: RsiSession): ByteArray = error("unused")
            override suspend fun inventoryPage(session: RsiSession, page: Int): RsiInventoryPage = error("unused")
        }
        val credentials = object : AccountCredentialStore {
            override suspend fun read(scope: ServiceScope): String? = null
            override suspend fun save(scope: ServiceScope, value: String) {}
            override suspend fun clear(scope: ServiceScope) {}
        }
        return AccountSessionOwner(scope, official,
            ClientOnlineServices(scm, ClientOnlineServices.Disabled.catalog, warehouse = warehouse), credentials, {})
    }
    @AfterTest fun cleanup() { scope.cancel() }

    @Test fun logoutRejectsAnOldConfirmedPreviewBeforeAnyPageRecomposition() = runBlocking {
        val service = Warehouse()
        val account = accounts(service)
        account.loginScm("A", "fixture", "")
        val warehouse = ClientWarehouseOwner(scope, service, account.scm.session)
        assertNotNull(warehouse.refresh()).join()
        val preview = assertNotNull(warehouse.review(ClientWarehouseMutation.StockOut(item, ClientWarehouseStockOutDraft(1, ClientWarehouseStockOutReason.DISCARDED))))
        account.logoutScm()
        // Keep the existing page and warehouse object: no Compose recomposition or disposal.
        assertFalse(warehouse.enabled)
        assertNull(warehouse.confirm(preview))
        assertNull(warehouse.refresh())
        assertTrue(warehouse.state.inventory.isEmpty())
        assertEquals(0, service.writes)
    }

    @Test fun accountReplacementInvalidatesAQueuedWarehouseReadBeforeItsLateCallback() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val service = object : Warehouse() {
            override suspend fun inventory(session: ScmClientSession, pageNo: Int, pageSize: Int, spaceId: Long?, keyword: String): ClientWarehouseInventoryPage {
                reads++; started.complete(Unit)
                withContext(NonCancellable) { release.await() }
                return ClientWarehouseInventoryPage(listOf(item), 1)
            }
        }
        try {
            val account = accounts(service)
            account.loginScm("A", "fixture", "")
            val warehouse = ClientWarehouseOwner(scope, service, account.scm.session)
            val pending = assertNotNull(warehouse.refresh())
            started.await()
            account.loginScm("B", "fixture", "")
            assertEquals(8L, account.scm.session.userId)
            release.complete(Unit)
            pending.join()
            assertFalse(warehouse.enabled)
            assertTrue(warehouse.state.inventory.isEmpty())
            assertNull(warehouse.refresh())
        } finally { release.complete(Unit) }
    }

    @Test fun loggingBackIntoTheSameAccountDoesNotReuseTheRetiredFactoryOwner() {
        val service = Warehouse()
        val account = accounts(service)
        account.loginScm("A", "fixture", "")
        val firstSession = account.scm.session
        val first = ApplicationWarehouse.forSession(service, firstSession)
        account.logoutScm()
        account.loginScm("A", "fixture", "")
        assertEquals(firstSession, account.scm.session)
        val replacement = ApplicationWarehouse.forSession(service, account.scm.session)
        assertNotSame(first, replacement)
        assertFalse(first.enabled)
        assertTrue(replacement.enabled)
        account.retire()
    }
}
