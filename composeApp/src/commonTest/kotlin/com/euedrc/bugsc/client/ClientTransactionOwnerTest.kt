package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*
import kotlin.test.*

class ClientTransactionOwnerTest {
    private val session = ScmClientSession(accessToken = "fixture-only", userId = 12)
    private fun record(status: Int = 1, delivery: Int = 0) = ClientTransactionRecord(
        transactionNumber = "T-1", orderOwnerId = 20, tradingerId = 12,
        creatorType = 1, transactionStatus = status, deliveryStatus = delivery,
        itemsName = "Fixture item", amount = "9007199254740993.29", shippingFee = "0.01",
    )
    private open class Fake : ClientTransactionService {
        override var available = true
        var pages = 0; var writes = 0; var creates = 0
        var fail = false
        var pageResult = ClientTransactionList(emptyList(), 0)
        var detail: ClientTransactionRecord? = null
        var wait: CompletableDeferred<Unit>? = null
        var ongoing = false
        var addresses = emptyList<ClientTransactionAddress>()
        override suspend fun page(session: ScmClientSession, pageNo: Int, status: Int?) : ClientTransactionList {
            pages++; wait?.await(); if (fail) error("untrusted secret response")
            return pageResult
        }
        override suspend fun get(session: ScmClientSession, transactionNumber: String) = detail
        override suspend fun updateStatus(session: ScmClientSession, transactionNumber: String, deliveryStatus: Int) {
            writes++; if (fail) error("unknown network result")
        }
        override suspend fun addressList(session: ScmClientSession) = addresses
        override suspend fun checkOngoing(session: ScmClientSession, orderNumber: String) = ongoing
        override suspend fun create(session: ScmClientSession, draft: ClientTransactionDraft): String { creates++; detail = detail?.copy(transactionNumber = "T-2"); return "T-2" }
    }
    @Test fun disabledAndSignedOutPerformNoRequests() = runBlocking {
        val service = Fake().apply { available = false }
        val owner = ClientTransactionOwner(this, service, session)
        owner.refresh(); yield(); assertEquals(0, service.pages)
        val signedOut = ClientTransactionOwner(this, Fake(), ScmClientSession())
        signedOut.refresh(); yield(); assertTrue(signedOut.state.rows.isEmpty())
    }
    @Test fun failedRefreshPreservesRowsWithoutLeakingProviderError() = runBlocking {
        val service = Fake().apply { pageResult = ClientTransactionList(listOf(record()), 1) }
        val owner = ClientTransactionOwner(this, service, session)
        owner.refresh(); yield(); assertEquals("T-1", owner.state.rows.single().transactionNumber)
        service.fail = true; owner.refresh(); yield()
        assertEquals(1, owner.state.rows.size)
        assertFalse(owner.state.message.orEmpty().contains("secret"))
    }
    @Test fun cancelledOldPageCannotPublishAfterDispose() = runBlocking {
        val service = Fake().apply { pageResult = ClientTransactionList(listOf(record()), 1); wait = CompletableDeferred() }
        val owner = ClientTransactionOwner(this, service, session)
        owner.refresh(); yield(); owner.dispose(); service.wait!!.complete(Unit); yield()
        assertTrue(owner.state.rows.isEmpty())
    }
    @Test fun statusWritesRequireMatchingSingleUseReviewAndCurrentPermission() = runBlocking {
        val service = Fake().apply { detail = record() }
        val owner = ClientTransactionOwner(this, service, session)
        owner.open("T-1"); yield()
        val ticket = owner.review(ClientTransactionAction.CANCEL)
        assertNotNull(ticket); assertEquals(0, service.writes)
        owner.confirm(ticket); owner.confirm(ticket); yield()
        assertEquals(1, service.writes)
        assertNull(owner.review(ClientTransactionAction.DELIVER))
    }
    @Test fun unknownWriteResultBlocksAnotherWriteUntilExplicitRead() = runBlocking {
        val service = Fake().apply { detail = record() }
        val owner = ClientTransactionOwner(this, service, session)
        owner.open("T-1"); yield(); val ticket = owner.review(ClientTransactionAction.CANCEL)!!
        service.fail = true; owner.confirm(ticket); yield()
        assertTrue(owner.state.needsVerification)
        assertNull(owner.review(ClientTransactionAction.CANCEL))
        assertEquals(1, service.writes)
        service.fail = false; owner.open("T-1"); yield()
        assertFalse(owner.state.needsVerification)
    }
    @Test fun participantPolicyMatchesAndroidWithoutUnknownRoles() {
        assertEquals(listOf(ClientTransactionAction.CANCEL), ClientTransactionRules.actions(record(), 12))
        assertEquals(listOf(ClientTransactionAction.DELIVER), ClientTransactionRules.actions(record(delivery = 1), 20))
        assertTrue(ClientTransactionRules.actions(record(status = 2), 12).isEmpty())
        assertTrue(ClientTransactionRules.actions(record(), 99).isEmpty())
        assertTrue(ClientTransactionRules.actions(record().copy(creatorType = 9), 20).isEmpty())
    }
    @Test fun anotherOwnerCannotClearAnInflightWriteByReadingOldDetails() = runBlocking {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val service = object : ClientTransactionService {
            override val available = true
            var writes = 0
            override suspend fun page(session: ScmClientSession, pageNo: Int, status: Int?) = ClientTransactionList(emptyList(), 0)
            override suspend fun get(session: ScmClientSession, transactionNumber: String) = record()
            override suspend fun updateStatus(session: ScmClientSession, transactionNumber: String, deliveryStatus: Int) { writes++; started.complete(Unit); release.await() }
            override suspend fun addressList(session: ScmClientSession) = emptyList<ClientTransactionAddress>()
            override suspend fun checkOngoing(session: ScmClientSession, orderNumber: String) = false
            override suspend fun create(session: ScmClientSession, draft: ClientTransactionDraft) = "unused"
        }
        val first = ClientTransactionOwner(this, service, session)
        first.open("T-1"); yield(); first.confirm(first.review(ClientTransactionAction.CANCEL)!!); started.await()
        val second = ClientTransactionOwner(this, service, session.copy(accessToken = "renewed"))
        second.open("T-1"); yield(); assertNull(second.review(ClientTransactionAction.CANCEL))
        assertEquals(1, service.writes)
        release.complete(Unit); yield(); second.open("T-1"); yield()
        assertNotNull(second.review(ClientTransactionAction.CANCEL))
        Unit
    }
    @Test fun draftRetainsExactMoneyAndRejectsNonLeafOrUnavailableQuantity() {
        val offer = ClientTradeOffer("O-1", "Fixture", 5, "9007199254740993.29")
        val addresses = listOf(ClientTransactionAddress(1, 0, "System"), ClientTransactionAddress(2, 1, "Leaf"))
        assertNull(ClientTransactionRules.draft(offer, "0", 2, "0.1", addresses))
        assertNull(ClientTransactionRules.draft(offer, "1", 1, "0.1", addresses))
        assertNull(ClientTransactionRules.draft(offer, "6", 2, "0.1", addresses))
        assertNull(ClientTransactionRules.draft(offer, "1", 2, "-1", addresses))
        assertEquals("9007199254740993.29", ClientTransactionRules.total(offer.unitPrice, 1))
        assertEquals("18014398509481986.58", ClientTransactionRules.total(offer.unitPrice, 2))
        assertEquals("0.10", ClientTransactionRules.draft(offer, "2", 2, "0.10", addresses)?.shippingFee)
    }
    @Test fun confirmedCreationCanBeReadAndManagedFromAnotherOwner() = runBlocking {
        val service = Fake().apply { detail = record(); addresses = listOf(ClientTransactionAddress(1, 0, "Leaf")) }
        val owner = ClientTransactionOwner(this, service, session)
        owner.loadTrade(); yield()
        val review = assertNotNull(owner.reviewTrade(ClientTradeOffer("O-1", "Fixture", 5, "1.00"), "1", 1, "0"))
        owner.confirmTrade(review); yield(); assertEquals(1, service.creates)
        val next = ClientTransactionOwner(this, service, session)
        next.open("T-2"); yield()
        assertNotNull(next.review(ClientTransactionAction.CANCEL))
        Unit
    }
    @Test fun existingTradePrecheckDoesNotLockUnrelatedTransactionActions() = runBlocking {
        val service = Fake().apply { detail = record(); addresses = listOf(ClientTransactionAddress(1, 0, "Leaf")); ongoing = true }
        val owner = ClientTransactionOwner(this, service, session)
        owner.loadTrade(); yield()
        val review = assertNotNull(owner.reviewTrade(ClientTradeOffer("O-1", "Fixture", 5, "1.00"), "1", 1, "0"))
        owner.confirmTrade(review); yield(); assertEquals(0, service.creates)
        val next = ClientTransactionOwner(this, service, session)
        next.open("T-1"); yield()
        assertNotNull(next.review(ClientTransactionAction.CANCEL))
        Unit
    }
    @Test fun anOlderReadCannotClearANewerUnconfirmedWriteLease() = runBlocking {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        var reads = 0
        val service = object : Fake() {
            override suspend fun get(session: ScmClientSession, transactionNumber: String): ClientTransactionRecord? {
                reads++
                if (reads == 2) { started.complete(Unit); withContext(NonCancellable) { release.await() } }
                return detail
            }
        }.apply { detail = record(); fail = true }
        val first = ClientTransactionOwner(this, service, session)
        val stale = ClientTransactionOwner(this, service, session)
        val fresh = ClientTransactionOwner(this, service, session)
        try {
            first.open("T-1"); yield(); first.confirm(first.review(ClientTransactionAction.CANCEL)!!); yield()
            stale.open("T-1"); withTimeout(5000) { started.await() }
            fresh.open("T-1"); yield(); fresh.confirm(fresh.review(ClientTransactionAction.CANCEL)!!); yield()
            assertEquals(2, service.writes)
            release.complete(Unit); yield()
            assertNull(stale.review(ClientTransactionAction.CANCEL), "An old response cannot acknowledge a different write")
        } finally { release.complete(Unit); first.dispose(); stale.dispose(); fresh.dispose() }
    }
}
