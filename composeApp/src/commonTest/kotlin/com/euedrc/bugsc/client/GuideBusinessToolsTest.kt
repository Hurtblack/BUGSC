package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession
import kotlinx.coroutines.*
import kotlin.test.*

class GuideBusinessToolsTest {
    private val session = ScmClientSession("private-email", "private-token", userId = 7)
    private val local = GuideLocalTools { _, term -> GuideToolResult("实际本地:$term", "本地打包数据") }
    private val order = ClientMarketOrder("ORDER-7", ClientMarketType.SELL, "Iron", 8, "9007199254740993.05",
        ClientMarketVisibility.VISIBLE, creatorId = 7, nickname = "private-nickname", avatar = "https://private.invalid/secret")
    private open inner class Market : ClientMarketService {
        override val available = true
        var reads = 0; var writes = 0
        override suspend fun page(session: ScmClientSession?, request: ClientMarketListRequest): ClientMarketResult<ClientMarketOrderPage> {
            reads++; return ClientMarketResult.Success(ClientMarketOrderPage(listOf(order), 1))
        }
        override suspend fun ownOrders(session: ScmClientSession?, request: ClientMarketListRequest) = page(session, request)
        override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
            writes++; return ClientMarketResult.Success(ClientMarketReceipt("RECEIPT-42"))
        }
    }
    private fun services(market: ClientMarketService? = null, catalog: ClientCatalogService = ClientOnlineServices.Disabled.catalog) =
        ClientOnlineServices(ClientOnlineServices.Disabled.scm, catalog, market = market)

    @Test fun disabledProviderNeverRequestsAndFallsBackToActualPackagedData() = runBlocking {
        var requests = 0
        val disabled = object : ClientCatalogService {
            override val available = false
            override suspend fun search(resource: String, query: String, limit: Int): CatalogSearchResult { requests++; error("disabled") }
            override suspend fun shipDetail(id: String): ShipCatalogDetail { requests++; error("disabled") }
        }
        val tools = GuideBusinessTools(services(catalog = disabled), { session }, local)
        val result = assertIs<GuideToolExecution.Data>(tools.execute("search_ship", mapOf("term" to "Iron"))).result
        assertTrue(result.text.contains("实际本地:Iron"))
        assertEquals(0, requests)
    }

    @Test fun anonymousOnlineSearchDoesNotRequireScmAndPreservesActualSource() = runBlocking {
        val queries = mutableListOf<String>()
        val catalog = object : ClientCatalogService {
            override val available = true
            override suspend fun search(resource: String, query: String, limit: Int): CatalogSearchResult {
                queries += "$resource:$query"; return CatalogSearchResult.Success(listOf(CatalogHit("ships", "rsi-polaris", "Polaris")))
            }
            override suspend fun shipDetail(id: String): ShipCatalogDetail = ShipCatalogDetail.NotFound
        }
        val tools = GuideBusinessTools(services(catalog = catalog), { ScmClientSession() }, local)
        val result = assertIs<GuideToolExecution.Data>(tools.execute("search_online_ship", mapOf("query" to "Polaris"))).result
        assertEquals(listOf("ships:Polaris"), queries)
        assertTrue(result.text.contains("rsi-polaris"))
        assertTrue(result.source.contains("在线"))
    }

    @Test fun marketResultsUseExactDecimalsAndExcludeSessionAndPrivateMedia() = runBlocking {
        val market = Market()
        val result = assertIs<GuideToolExecution.Data>(GuideBusinessTools(services(market), { session }, local, { true })
            .execute("search_market", mapOf("query" to "Iron", "side" to "sell", "page" to "1"))).result
        assertTrue(result.text.contains("9007199254740993.05"))
        for (secret in listOf("private-token", "private-email", "private-nickname", "private.invalid")) assertFalse(result.text.contains(secret))
        assertEquals(1, market.reads)
        assertEquals(0, market.writes)
    }

    @Test fun modelConfirmOnlyGeneratesTypedProposalAndNeverWrites() = runBlocking {
        val market = Market()
        val outcome = GuideBusinessTools(services(market), { session }, local, { true }).execute("manage_my_order",
            mapOf("action" to "hide", "orderNumber" to "ORDER-7", "confirm" to "true"))
        val proposal = assertIs<GuideToolExecution.Proposal>(outcome).proposal
        assertIs<GuideProposal.Market>(proposal)
        assertEquals(ClientMarketMutation.SetStatus("ORDER-7", ClientMarketVisibility.HIDDEN), proposal.mutation)
        assertEquals(0, market.writes)
        assertFalse(proposal.toString().contains("private-token"))
    }

    @Test fun explicitPrepareAndConfirmUseExistingOwnerAndActualReceiptOnce() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val market = Market(); val api = services(market)
        val proposal = assertIs<GuideToolExecution.Proposal>(GuideBusinessTools(api, { session }, local, { true })
            .execute("manage_my_order", mapOf("action" to "hide", "orderNumber" to "ORDER-7"))).proposal
        val coordinator = GuideProposalCoordinator(scope, api) { session }
        val ticket = assertNotNull(coordinator.prepare(proposal))
        assertEquals(0, market.writes)
        assertNotNull(coordinator.commit(ticket)).join()
        val actual = assertIs<GuideActionOutcome.Confirmed>(coordinator.outcome)
        assertTrue(actual.text.contains("RECEIPT-42"))
        assertNull(coordinator.commit(ticket))
        assertEquals(1, market.writes)
        coordinator.close(); scope.cancel()
    }

    @Test fun changedSessionInvalidatesPreparedActionWithoutAnyWrite() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val market = Market(); val api = services(market)
        var current = session
        val proposal = assertIs<GuideToolExecution.Proposal>(GuideBusinessTools(api, { current }, local, { true })
            .execute("manage_my_order", mapOf("action" to "delete", "orderNumber" to "ORDER-7"))).proposal
        val coordinator = GuideProposalCoordinator(scope, api) { current }
        val ticket = assertNotNull(coordinator.prepare(proposal))
        current = ScmClientSession("B", "new-token", userId = 8)
        assertNull(coordinator.commit(ticket))
        assertEquals(0, market.writes)
        coordinator.close(); scope.cancel()
    }

    @Test fun unknownReceiptNeverClaimsSuccessOrCreatesAnAutomaticReplay() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val market = object : Market() {
            override suspend fun mutate(session: ScmClientSession?, mutation: ClientMarketMutation): ClientMarketResult<ClientMarketReceipt> {
                writes++; return ClientMarketResult.Failure(ClientMarketFailure.UNKNOWN_RESULT)
            }
        }
        val api = services(market)
        val proposal = assertIs<GuideToolExecution.Proposal>(GuideBusinessTools(api, { session }, local, { true })
            .execute("manage_my_order", mapOf("action" to "hide", "orderNumber" to "ORDER-7"))).proposal
        val first = GuideProposalCoordinator(scope, api) { session }
        assertNotNull(first.commit(assertNotNull(first.prepare(proposal)))).join()
        assertIs<GuideActionOutcome.Unknown>(first.outcome)
        first.close()
        val recreated = GuideProposalCoordinator(scope, api) { session }
        assertNull(recreated.prepare(proposal))
        assertEquals(1, market.writes)
        recreated.close(); scope.cancel()
    }

    @Test fun malformedExplicitEditQuantityIsRejectedInsteadOfReplacingItWithOldQuantity() = runBlocking {
        val market = Market()
        val result = GuideBusinessTools(services(market), { session }, local, { true }).execute("manage_my_order",
            mapOf("action" to "edit", "orderNumber" to "ORDER-7", "remainingQuantity" to "1.5", "unitPrice" to "10"))
        assertIs<GuideToolExecution.Data>(result)
        assertFalse(result.result.found)
        assertEquals(0, market.writes)
    }

    @Test fun malformedExplicitEditQualityIsRejectedInsteadOfBeingOmitted() = runBlocking {
        val market = Market()
        val result = GuideBusinessTools(services(market), { session }, local, { true }).execute("manage_my_order",
            mapOf("action" to "edit", "orderNumber" to "ORDER-7", "quality" to "1.5"))
        assertIs<GuideToolExecution.Data>(result)
        assertFalse(result.result.found)
        assertEquals(0, market.writes)
    }

    @Test fun malformedExplicitEditExpiryIsRejectedInsteadOfDefaultingToSevenDays() = runBlocking {
        val market = Market()
        val result = GuideBusinessTools(services(market), { session }, local, { true }).execute("manage_my_order",
            mapOf("action" to "edit", "orderNumber" to "ORDER-7", "expireTime" to "1000"))
        assertIs<GuideToolExecution.Data>(result)
        assertFalse(result.result.found)
        assertEquals(0, market.writes)
    }

    @Test fun rsiInventoryTypesFollowAndroidUpgradePatternLiveryAndSourcePermissions() = runBlocking {
        fun item(id: String, name: String, upgrade: Boolean = false) = com.euedrc.bugsc.auth.RsiHangarItem(
            id, name, 0, "", "", 1, false, false, upgrade)
        val state = RsiAccountState(
            session = com.euedrc.bugsc.auth.RsiSession(token = "fixture", authenticated = true),
            inventory = listOf(item("1", "Ember Livery"), item("2", "Aurora", true), item("3", "Upgrade module toolkit")),
            inventoryComplete = true,
        )
        val tools = GuideUtilityTools { state }
        val paint = tools.execute("get_rsi_inventory", mapOf("type" to "paint"))
        assertTrue(paint.text.contains("Ember Livery"))
        assertFalse(paint.text.contains("Aurora"))
        val ship = tools.execute("get_rsi_inventory", mapOf("type" to "ship"))
        assertTrue(ship.text.contains("Aurora"))
        val ccu = tools.execute("get_rsi_inventory", mapOf("type" to "ccu"))
        assertFalse(ccu.found)
        assertFalse(ccu.text.contains("Upgrade module toolkit"))
    }

    @Test fun onlineShipDetailReturnsActualNestedHardpointsAndQueryableComponentIdentity() = runBlocking {
        val record = com.euedrc.bugsc.data.ShipRecord(
            com.euedrc.bugsc.data.ShipIdentity("polaris", "Polaris"),
            loadout = com.euedrc.bugsc.data.ShipLoadoutDefinition(slots = listOf(
                com.euedrc.bugsc.data.ShipSlotDefinition("rack", "Rack", itemType = "MissileRack", children = listOf(
                    com.euedrc.bugsc.data.ShipSlotDefinition("missile", "TorpedoPort", itemType = "Missile", size = 10, locked = true, defaultComponentId = "TYPHOON-ID"),
                )),
            ), components = listOf(com.euedrc.bugsc.data.ShipComponentDefinition("TYPHOON-ID", "Typhoon", resource = "missiles", type = "Missile", size = 10, source = com.euedrc.bugsc.data.ShipDataSource.ONLINE))),
            source = com.euedrc.bugsc.data.ShipDataSource.ONLINE,
        )
        val catalog = object : ClientCatalogService {
            override val available = true
            override suspend fun search(resource: String, query: String, limit: Int): CatalogSearchResult = CatalogSearchResult.Success(emptyList())
            override suspend fun shipDetail(id: String): ShipCatalogDetail = ShipCatalogDetail.Success(record)
        }
        val result = assertIs<GuideToolExecution.Data>(GuideBusinessTools(services(catalog = catalog), { ScmClientSession() }, local)
            .execute("get_online_ship_detail", mapOf("id" to "polaris"))).result
        for (fact in listOf("TorpedoPort", "TYPHOON-ID", "missiles", "10")) assertTrue(result.text.contains(fact), fact)
    }

    @Test fun signedOutScmAccountToolReportsLoginRequiredWithoutCancellingOrReading() = runBlocking {
        val market = Market()
        val result = assertIs<GuideToolExecution.Data>(GuideBusinessTools(services(market), { ScmClientSession() }, local, { true })
            .execute("list_my_orders", emptyMap())).result
        assertFalse(result.found)
        assertTrue(result.text.contains("登录"))
        assertEquals(0, market.reads)
        assertEquals(0, market.writes)
    }
}
