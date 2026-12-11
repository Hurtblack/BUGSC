package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.ShipRecord
import com.euedrc.bugsc.scm.ScmAccountUnavailable
import com.euedrc.bugsc.scm.ScmClientSession
import com.euedrc.bugsc.scm.ScmLoginOutcome

interface ScmAccountService {
    val available: Boolean
    val workflows: ClientScmWorkflows? get() = null
    suspend fun login(session: ScmClientSession, email: String, password: String, code: String): ScmLoginOutcome
}

data class CatalogHit(val resource: String, val id: String, val title: String, val nameCn: String? = null, val nameEn: String? = null)

sealed interface CatalogSearchResult {
    data class Success(val items: List<CatalogHit>) : CatalogSearchResult
    data object Unavailable : CatalogSearchResult
    data object QuotaExhausted : CatalogSearchResult
    data object Busy : CatalogSearchResult
}

sealed interface ShipCatalogDetail {
    data class Success(val record: ShipRecord) : ShipCatalogDetail
    data object Unavailable : ShipCatalogDetail
    data object NotFound : ShipCatalogDetail
    data object QuotaExhausted : ShipCatalogDetail
    data object Busy : ShipCatalogDetail
}

interface ClientCatalogService {
    val available: Boolean
    suspend fun search(resource: String, query: String, limit: Int): CatalogSearchResult
    suspend fun shipDetail(id: String): ShipCatalogDetail
    suspend fun catalogDetail(resource: String, id: String): CatalogDocumentResult = CatalogDocumentResult.Unavailable
}

class ClientOnlineServices(
    val scm: ScmAccountService,
    val catalog: ClientCatalogService,
    val market: ClientMarketService? = null,
    val transactions: ClientTransactionService? = null,
    val chat: ClientChatService? = null,
    val warehouse: ClientWarehouseService? = null,
) {
    companion object {
        val Disabled = ClientOnlineServices(
            object : ScmAccountService {
                override val available = false
                override suspend fun login(session: ScmClientSession, email: String, password: String, code: String) =
                    ScmAccountUnavailable
            },
            object : ClientCatalogService {
                override val available = false
                override suspend fun search(resource: String, query: String, limit: Int) = CatalogSearchResult.Unavailable
                override suspend fun shipDetail(id: String) = ShipCatalogDetail.Unavailable
            },
        )
    }
}
