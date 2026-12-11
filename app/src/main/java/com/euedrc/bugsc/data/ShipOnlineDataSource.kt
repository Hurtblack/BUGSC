package com.euedrc.bugsc.data

data class OnlineShipSearchResult(
    val resource: String,
    val id: String,
    val title: String,
    val nameCn: String?,
    val nameEn: String?,
)

data class OnlineShipDetail(
    val id: String,
    val title: String,
    val nameCn: String?,
    val nameEn: String?,
    val rawJson: String,
    /** Normalized contract consumed by shared UI/repositories. Old adapters may leave it null. */
    val record: ShipRecord? = null,
)

data class OnlineComponentDetail(
    val type: String,
    val id: String,
    val rawJson: String,
)

data class OnlineCatalogSearchResult(
    val resource: String,
    val id: String,
    val title: String,
    val nameCn: String?,
    val nameEn: String?,
)

data class OnlineCatalogDetail(
    val resource: String,
    val id: String,
    val rawJson: String,
)

/**
 * 在线资料数据源。
 *
 * 两组方法表达同一份能力：
 * - `*Result` 是主契约，区分未登录、限流、繁忙、未命中，调用方据此提示并回退本地数据。
 * - 不带后缀的历史签名把状态折叠成空结果，供不需要展示状态的调用方使用。
 *
 * 实现类**只需覆写其中一组**。默认的 `*Result` 由历史方法推导（空/null 视为
 * [OnlineQueryResult.NotFound]），因此只覆写历史方法的实现（例如测试替身）无需改动；
 * 需要区分失败原因的实现覆写 `*Result`，并同时覆写历史方法以便旧调用方拿到成功值。
 */
interface ShipOnlineDataSource {
    suspend fun searchShips(query: String, limit: Int): List<OnlineShipSearchResult> =
        searchCatalog("ships", query, limit).map {
            OnlineShipSearchResult(it.resource, it.id, it.title, it.nameCn, it.nameEn)
        }

    suspend fun getShipDetail(id: String): OnlineShipDetail? = null

    suspend fun getComponentDetail(type: String, id: String): OnlineComponentDetail? = null

    /** SCAPI 的通用目录查询；OSS/旧实现保持默认空结果。 */
    suspend fun searchCatalog(resource: String, query: String, limit: Int): List<OnlineCatalogSearchResult> = emptyList()

    suspend fun getCatalogDetail(resource: String, id: String): OnlineCatalogDetail? = null

    suspend fun searchCatalogResult(
        resource: String,
        query: String,
        limit: Int,
    ): OnlineQueryResult<List<OnlineCatalogSearchResult>> =
        searchCatalog(resource, query, limit).nonEmptyOrNotFound()

    suspend fun getCatalogDetailResult(resource: String, id: String): OnlineQueryResult<OnlineCatalogDetail> =
        getCatalogDetail(resource, id).presentOrNotFound()

    suspend fun getShipDetailResult(id: String): OnlineQueryResult<OnlineShipDetail> =
        getShipDetail(id).presentOrNotFound()

    suspend fun getComponentDetailResult(type: String, id: String): OnlineQueryResult<OnlineComponentDetail> =
        getComponentDetail(type, id).presentOrNotFound()

    suspend fun searchShipsResult(query: String, limit: Int): OnlineQueryResult<List<OnlineShipSearchResult>> =
        searchCatalogResult("ships", query, limit).map { rows ->
            rows.map { OnlineShipSearchResult(it.resource, it.id, it.title, it.nameCn, it.nameEn) }
        }
}

private fun <T : Any> T?.presentOrNotFound(): OnlineQueryResult<T> =
    if (this == null) OnlineQueryResult.NotFound else OnlineQueryResult.Success(this)

private fun <T : Any> List<T>.nonEmptyOrNotFound(): OnlineQueryResult<List<T>> =
    if (isEmpty()) OnlineQueryResult.NotFound else OnlineQueryResult.Success(this)
