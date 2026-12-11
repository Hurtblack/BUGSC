@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
package com.euedrc.bugsc.client

import com.euedrc.bugsc.mining.MiningCatalog
import com.euedrc.bugsc.query.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import scmobiglas.composeapp.generated.resources.Res

internal data class QueryHomeCatalog(
    val engine: LocalQuerySearchEngine,
    private val routeQueries: Map<String, String>,
    val failedDomains: List<String>,
    private val materialRoutes: Set<String> = emptySet(),
) {
    fun routeQuery(result: QuerySearchResult): String? = result.value?.let { routeQueries[identity(result)] }
    fun materialMode(result: QuerySearchResult): Boolean =
        result.destination == QueryDestination.WIKELO && identity(result) in materialRoutes
    companion object {
        fun identity(result: QuerySearchResult): String = "${result.destination}:${result.value}:${result.title}"
    }
}

/** Summary reads do not load every ship's equipment or the global component catalog. */
internal suspend fun loadQueryHomeCatalog(
    openCatalog: suspend () -> PackagedDiskCatalog = { PackagedDiskCatalog.open() },
): QueryHomeCatalog = withContext(Dispatchers.Default) {
    val entries = mutableListOf<QueryEntity>()
    val routes = mutableMapOf<String, String>()
    val failed = mutableListOf<String>()
    val materialRoutes = mutableSetOf<String>()
    fun add(type: String, value: String, title: String, aliases: List<String>, route: String) {
        val display = title.takeIf(String::isNotBlank) ?: value
        val entity = QueryEntity(type, value, display, aliases)
        entries += entity
        val destination = when (type) {
            "ship" -> QueryDestination.SHIP
            "blueprint" -> QueryDestination.BLUEPRINT
            "mission" -> QueryDestination.MISSION
            "mining_element" -> QueryDestination.MINING
            else -> QueryDestination.WIKELO
        }
        val identity = "$destination:$value:$display"
        routes[identity] = route
        if (type == "wikelo_material") materialRoutes += identity
    }
    suspend fun domain(name: String, read: suspend () -> Unit) {
        try { read(); currentCoroutineContext().ensureActive() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed += name }
    }
    // Each source fails independently. Module search is available even if every source is unreadable.
    domain("飞船") {
        openCatalog().ships().forEach { ship ->
            add("ship", ship.id, ship.zhName ?: ship.name,
                listOfNotNull(ship.name, ship.zhName, ship.manufacturer), ship.id)
        }
    }
    domain("蓝图") {
        openCatalog().blueprints().forEach { blueprint ->
            add("blueprint", blueprint.nameEn, blueprint.displayName,
                listOf(blueprint.nameEn) + blueprint.materials, blueprint.nameEn)
        }
    }
    domain("任务") {
        openCatalog().missions().forEach { mission ->
            add("mission", mission.guid, mission.displayTitle, listOf(mission.searchTokens), mission.displayTitle)
        }
    }
    domain("矿物") {
        suspend fun read(name: String) = Res.readBytes("files/mining/$name.json").decodeToString(throwOnInvalidSequence = true)
        MiningCatalog.parse(read("mining_data"), read("element_translations"), read("location_translations"), read("manifest"))
            .minerals.forEach { mineral ->
                add("mining_element", mineral.guid, mineral.displayName, listOfNotNull(mineral.nameEn, mineral.nameCn), mineral.nameEn)
            }
    }
    domain("维克洛") {
        val catalog = WikeloCatalogLoader().load()
        catalog.trades.forEach { trade ->
            add("wikelo_trade", trade.nameEn, trade.nameCn, listOfNotNull(trade.nameEn, trade.rewardItem), trade.nameCn.ifBlank { trade.nameEn })
        }
        catalog.materialEntries.forEach { material ->
            val record = material.records.first()
            val display = record.nameCn.takeUnless { it.isBlank() || it == "-" } ?: record.nameEn
            add("wikelo_material", record.nameEn, display,
                material.records.flatMap { listOf(it.nameCn, it.nameEn) }, display)
        }
    }
    QueryHomeCatalog(LocalQuerySearchEngine(entries, includeHangar = !isIosClient), routes, failed, materialRoutes)
}
