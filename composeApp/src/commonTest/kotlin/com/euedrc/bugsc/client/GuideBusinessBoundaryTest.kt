package com.euedrc.bugsc.client

import com.euedrc.bugsc.auth.*
import com.euedrc.bugsc.scm.*
import kotlinx.coroutines.*
import kotlin.test.*

class GuideBusinessBoundaryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private class Store : GuideStore {
        var text = ""
        override suspend fun read(): String? = null
        override suspend fun write(text: String) { this.text = text }
    }
    private class Market : ClientMarketService {
        override val available = true
        var reads = 0
        var writes = 0
        override suspend fun ownOrders(session: ScmClientSession?, request: ClientMarketListRequest): ClientMarketResult<ClientMarketOrderPage> {
            reads++
            return ClientMarketResult.Success(ClientMarketOrderPage(listOf(ClientMarketOrder("PRIVATE-ORDER", ClientMarketType.SELL, "PRIVATE-ITEM", 2, "5.25", ClientMarketVisibility.VISIBLE, creatorId = session?.userId)), 1))
        }
        override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
            writes++; return ClientMarketResult.Success(ClientMarketReceipt("ACTUAL"))
        }
    }
    private fun accounts(market: ClientMarketService): AccountSessionOwner {
        val scm = object : ScmAccountService {
            override val available = true
            override suspend fun login(session: ScmClientSession, email: String, password: String, code: String) = ScmLoginOutcome.Success("fixture", ScmClientSession(email, "NEVER-SEND-TOKEN", userId = 7))
        }
        val rsi = object : RsiAccountService {
            override suspend fun login(input: RsiLoginInput): RsiLoginOutcome = RsiLoginOutcome.Success("fixture", RsiSession(username = "same-rsi", token = "same-rsi-token", authenticated = true))
            override suspend fun captcha(session: RsiSession): ByteArray = error("unused")
            override suspend fun inventoryPage(session: RsiSession, page: Int): RsiInventoryPage = error("unused")
        }
        val storage = object : AccountCredentialStore {
            override suspend fun read(scope: ServiceScope): String? = null
            override suspend fun save(scope: ServiceScope, value: String) {}
            override suspend fun clear(scope: ServiceScope) {}
        }
        return AccountSessionOwner(scope, rsi, ClientOnlineServices(scm, ClientOnlineServices.Disabled.catalog, market = market), storage, {})
    }
    private val tool = HttpResult(200, """{"choices":[{"message":{"tool_calls":[{"id":"my-1","type":"function","function":{"name":"list_my_orders","arguments":"{}"}}]}}]}""")
    private val answer = HttpResult(200, """{"choices":[{"message":{"content":"PRIVATE-DERIVED-ANSWER"}}]}""")
    @AfterTest fun cleanup() { scope.cancel() }

    @Test fun accountToolsRequireExplicitSharingAndBusinessHistoryOnlyStoresPlaceholders() = runBlocking {
        val market = Market(); val accounts = accounts(market)
        accounts.loginScm("NEVER-SEND-EMAIL", "fixture", "")
        val store = Store(); val requests = mutableListOf<String>()
        var mode = 0
        val guide = GuideSessionOwner(scope, store, request = { _, body ->
            requests += body
            if (mode++ % 2 == 0) tool else answer
        })
        guide.initialization.join(); guide.configure(accounts.services, accounts); guide.apiKey = "NEVER-PERSIST-KEY"
        assertFalse(guide.accountSharingAllowed)
        assertNotNull(guide.send("查看我的挂单")).join()
        assertEquals(0, market.reads)
        assertFalse(requests.first().contains("\"name\":\"list_my_orders\""))
        mode = 0; requests.clear()
        guide.setAccountSharing(true)
        assertTrue(guide.accountSharingAllowed)
        assertNotNull(guide.send("查看我的挂单")).join()
        assertEquals(1, market.reads)
        assertTrue(requests.last().contains("PRIVATE-ITEM"))
        assertTrue(guide.messages.any { it.content.contains("PRIVATE-DERIVED-ANSWER") })
        for (secret in listOf("NEVER-SEND-TOKEN", "NEVER-SEND-EMAIL", "NEVER-PERSIST-KEY", "PRIVATE-ITEM", "PRIVATE-ORDER", "PRIVATE-DERIVED-ANSWER")) assertFalse(store.text.contains(secret), secret)
        assertTrue(store.text.contains("仅保留于本进程"))
        for (secret in listOf("NEVER-SEND-TOKEN", "NEVER-SEND-EMAIL")) assertFalse(requests.joinToString().contains(secret))
        guide.baseUrl = "https://different-model.invalid"
        assertFalse(guide.accountSharingAllowed)
        requests.clear(); mode = 1
        assertNotNull(guide.send("继续")).join()
        assertFalse(requests.first().contains("PRIVATE-ITEM"))
        assertFalse(requests.first().contains("PRIVATE-DERIVED-ANSWER"))
        accounts.retire()
    }

    @Test fun mainLogoutCancelsBeforeRecompositionAndASecondLoginStillInvalidates() = runBlocking {
        val market = Market(); val accounts = accounts(market)
        accounts.loginScm("A", "fixture", "")
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val guide = GuideSessionOwner(scope, Store(), request = { _, _ ->
            started.complete(Unit)
            withContext(NonCancellable) { release.await() }
            answer
        })
        guide.initialization.join(); guide.configure(accounts.services, accounts); guide.apiKey = "key"
        guide.setAccountSharing(true)
        val pending = assertNotNull(guide.send("账号查询")); started.await()
        accounts.logoutScm()
        assertFalse(guide.busy)
        assertFalse(guide.accountSharingAllowed)
        release.complete(Unit); pending.join()
        assertFalse(guide.messages.any { it.content.contains("PRIVATE-DERIVED-ANSWER") })
        accounts.loginScm("A", "fixture", "")
        guide.setAccountSharing(true); assertTrue(guide.accountSharingAllowed)
        accounts.logoutScm()
        assertFalse(guide.accountSharingAllowed)
        accounts.retire()
    }

    @Test fun revokedThenRegrantedSharingCannotResurrectOldProposalOrPreparedTicket() = runBlocking {
        val market = Market(); val accounts = accounts(market)
        accounts.loginScm("A", "fixture", "")
        val proposalReply = HttpResult(200, """{"choices":[{"message":{"tool_calls":[{"id":"write-1","type":"function","function":{"name":"manage_my_order","arguments":"{\"action\":\"hide\",\"orderNumber\":\"PRIVATE-ORDER\"}"}}]}}]}""")
        val guide = GuideSessionOwner(scope, Store(), request = { _, _ -> proposalReply })
        guide.initialization.join(); guide.configure(accounts.services, accounts); guide.apiKey = "key"
        guide.setAccountSharing(true)
        assertNotNull(guide.send("准备下架我的挂单")).join()
        val proposal = assertNotNull(guide.pendingProposal)
        val coordinator = assertNotNull(guide.proposalReviewCoordinator())
        val ticket = assertNotNull(coordinator.prepare(proposal))
        guide.setAccountSharing(false)
        guide.setAccountSharing(true)
        coordinator.commit(ticket)?.join()
        assertEquals(0, market.writes)
        assertNull(guide.pendingProposal)
        assertNull(guide.proposalReviewCoordinator())
        accounts.retire()
    }

    @Test fun cancellingProposalEndsThisRoundsConsentAndExcludesPrivateToolsFromNextRequest() = runBlocking {
        val market = Market(); val accounts = accounts(market)
        accounts.loginScm("A", "fixture", "")
        val requests = mutableListOf<String>()
        val reply = HttpResult(200, """{"choices":[{"message":{"tool_calls":[{"id":"cancel-1","type":"function","function":{"name":"manage_my_order","arguments":"{\"action\":\"hide\",\"orderNumber\":\"PRIVATE-ORDER\"}"}}]}}]}""")
        val guide = GuideSessionOwner(scope, Store(), request = { _, body -> requests += body; reply })
        guide.initialization.join(); guide.configure(accounts.services, accounts); guide.apiKey = "key"
        guide.setAccountSharing(true)
        assertNotNull(guide.send("准备下架我的挂单")).join()
        assertNotNull(guide.pendingProposal)
        guide.dismissProposal()
        val allowedAfterCancel = guide.accountSharingAllowed
        requests.clear()
        assertNotNull(guide.send("继续")).join()
        assertFalse(allowedAfterCancel)
        assertFalse(requests.first().contains("\"name\":\"manage_my_order\""))
        assertFalse(requests.first().contains("PRIVATE-ORDER"))
        assertEquals(1, market.reads)
        assertEquals(0, market.writes)
        accounts.retire()
    }

    @Test fun rsiLogoutAndSameValueLoginCannotReviveOldConsentOrLatePrivateModelReply() = runBlocking {
        val market = Market(); val accounts = accounts(market)
        accounts.loginScm("A", "fixture", "")
        accounts.loginRsi("same-rsi", "fixture", "", "").join()
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val guide = GuideSessionOwner(scope, Store(), request = { _, _ ->
            started.complete(Unit)
            withContext(NonCancellable) { release.await() }
            answer
        })
        guide.initialization.join(); guide.configure(accounts.services, accounts); guide.apiKey = "key"
        guide.setAccountSharing(true)
        val pending = assertNotNull(guide.send("账户查询")); started.await()
        accounts.logoutRsi()
        accounts.loginRsi("same-rsi", "fixture", "", "").join()
        val allowedAfterSameValueLogin = guide.accountSharingAllowed
        val runningAfterSameValueLogin = guide.busy
        release.complete(Unit); pending.join()
        assertFalse(allowedAfterSameValueLogin)
        assertFalse(runningAfterSameValueLogin)
        assertFalse(guide.messages.any { it.content.contains("PRIVATE-DERIVED-ANSWER") })
        accounts.retire()
    }
}
