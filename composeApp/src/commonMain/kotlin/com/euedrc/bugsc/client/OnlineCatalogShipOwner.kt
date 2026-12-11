package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.euedrc.bugsc.data.*
import com.euedrc.bugsc.shipfit.ShipCard
import com.euedrc.bugsc.shipfit.toShipRecord
import kotlinx.coroutines.*

internal interface OnlineCatalogCacheWrite {
    /** Small atomic replacement, performed only after the owner's current-operation check. */
    fun commit()
    suspend fun discard()
}
internal interface OnlineCatalogShipCache {
    suspend fun read(id: String): OnlineCatalogCachedShip?
    suspend fun prepareWrite(id: String, value: OnlineCatalogCachedShip): OnlineCatalogCacheWrite
}
internal expect fun platformOnlineCatalogShipCache(): OnlineCatalogShipCache
internal data class OnlineCatalogSearchSnapshot(val query: String, val hits: List<CatalogHit>, val source: ShipDataSource)
internal data class OnlineCatalogShipView(val record: ShipRecord, val fittingShip: ShipCard?, val savedAt: Long?)
internal class OnlineCatalogPageLease

/** Only explicit search/selection requests invoke the supplied public service contract. */
internal class OnlineCatalogShipOwner(
    private val scope: CoroutineScope,
    private val service: ClientCatalogService,
    private val cache: OnlineCatalogShipCache = platformOnlineCatalogShipCache(),
    private val localShip: suspend (String) -> ShipCard? = { id -> PackagedDiskCatalog.open().ship(id) },
    private val now: () -> Long = ::currentEpochSeconds,
) {
    val available get() = service.available
    var searchResult by mutableStateOf<OnlineCatalogSearchSnapshot?>(null)
        private set
    var searchLoading by mutableStateOf(false)
        private set
    var searchMessage by mutableStateOf<String?>(null)
        private set
    var detail by mutableStateOf<OnlineCatalogShipView?>(null)
        private set
    var detailLoading by mutableStateOf(false)
        private set
    var detailMessage by mutableStateOf<String?>(null)
        private set
    private var searchGeneration = 0L
    private var detailGeneration = 0L
    private var searchJob: Job? = null
    private var detailJob: Job? = null
    private var detailTarget: String? = null
    private var page: OnlineCatalogPageLease? = null
    private var retired = false

    fun enterPage(): OnlineCatalogPageLease {
        if (page != null) cancel()
        return OnlineCatalogPageLease().also { page = it }
    }
    fun leavePage(opening: OnlineCatalogPageLease) { if (page === opening) { page = null; cancel() } }
    fun retire() { retired = true; page = null; cancel() }
    fun cancel() {
        searchGeneration++; detailGeneration++
        searchJob?.cancel(); detailJob?.cancel()
        searchJob = null; detailJob = null
        searchLoading = false; detailLoading = false
    }

    fun search(rawQuery: String): Job? {
        val query = rawQuery.trim()
        if (retired || !available || query.isEmpty()) return null
        if (query.length > 512) { searchMessage = "在线查询关键词不能超过512字符"; return null }
        cancel()
        val operation = ++searchGeneration
        searchLoading = true
        searchMessage = null
        searchResult = searchResult?.copy(source = ShipDataSource.CACHED_ONLINE)
        return scope.launch {
            try {
                val response = service.search("ships", query, 12)
                checkSearch(operation)
                when (response) {
                    is CatalogSearchResult.Success -> {
                        require(response.items.size <= 100 && response.items.all(::validHit))
                        searchResult = OnlineCatalogSearchSnapshot(query, response.items.distinctBy { it.id }.take(12), ShipDataSource.ONLINE)
                    }
                    CatalogSearchResult.Unavailable -> searchMessage = "当前在线目录不可用"
                    CatalogSearchResult.QuotaExhausted -> searchMessage = "查询额度已用尽，请稍后再试"
                    CatalogSearchResult.Busy -> searchMessage = "服务器正忙，请稍后再试"
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { if (searchGeneration == operation && !retired) searchMessage = "服务器正忙，请稍后再试" }
            finally { if (searchGeneration == operation && !retired) { searchLoading = false; searchJob = null } }
        }.also { searchJob = it }
    }

    fun select(hit: CatalogHit, forceRefresh: Boolean = false): Job? {
        if (retired || !available) return null
        if (!validHit(hit)) { detailMessage = "在线资料身份无效，未发起查询"; return null }
        cancel()
        return loadDetail(hit, forceRefresh, requestOnline = true)
    }

    /** Recreating a page can restore local/cache data without a speculative protected request. */
    fun restoreDetail(hit: CatalogHit): Job? {
        if (retired || !validHit(hit) || detail?.record?.identity?.id == hit.id || (detailLoading && detailTarget == hit.id)) return null
        cancel()
        return loadDetail(hit, forceRefresh = false, requestOnline = false)
    }

    private fun loadDetail(hit: CatalogHit, forceRefresh: Boolean, requestOnline: Boolean): Job {
        val operation = ++detailGeneration
        detailTarget = hit.id
        detailLoading = true
        detailMessage = null
        detail = detail?.takeIf { it.record.identity.id == hit.id }?.let { it.copy(record = it.record.copy(source = ShipDataSource.CACHED_ONLINE)) }
        return scope.launch {
            try {
                val cached = readCache(hit.id)
                checkDetail(operation)
                val local = readLocal(hit.id)
                checkDetail(operation)
                val fresh = cached != null && now() >= cached.savedAt && now() - cached.savedAt < 60
                if (cached != null && (!requestOnline || (!forceRefresh && fresh))) {
                    detail = OnlineCatalogShipView(supplementOnlineShip(cached.record, local).copy(source = ShipDataSource.CACHED_ONLINE), local, cached.savedAt)
                    return@launch
                }
                if (!requestOnline) {
                    publishFallback(cached, local, "在线缓存不可用，请显式刷新在线详情", operation)
                    return@launch
                }
                val response = try { service.shipDetail(hit.id) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { checkDetail(operation); publishFallback(cached, local, "服务器正忙，请稍后再试", operation); return@launch }
                checkDetail(operation)
                when (response) {
                    is ShipCatalogDetail.Success -> {
                        require(response.record.identity.id == hit.id && response.record.identity.name.isNotBlank())
                        val normalized = withContext(Dispatchers.Default) {
                            val value = OnlineCatalogCachedShip(supplementOnlineShip(response.record.copy(source = ShipDataSource.ONLINE), local), now())
                            // Detach mutable provider collections and validate the complete public record.
                            OnlineCatalogShipCodec.decode(OnlineCatalogShipCodec.encode(value))
                        }
                        checkDetail(operation)
                        var prepared: OnlineCatalogCacheWrite? = null
                        try {
                            prepared = cache.prepareWrite(hit.id, normalized)
                            checkDetail(operation)
                            prepared.commit()
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { checkDetail(operation); detailMessage = "在线资料已取得，但缓存未保存；可重试刷新" }
                        finally { prepared?.let { value -> withContext(NonCancellable) { try { value.discard() } catch (_: Exception) { } } } }
                        checkDetail(operation)
                        detail = OnlineCatalogShipView(normalized.record, local, normalized.savedAt)
                    }
                    ShipCatalogDetail.Unavailable -> publishFallback(cached, local, "当前在线目录不可用", operation)
                    ShipCatalogDetail.NotFound -> publishFallback(cached, local, "在线未找到所选飞船", operation)
                    ShipCatalogDetail.QuotaExhausted -> publishFallback(cached, local, "查询额度已用尽，请稍后再试", operation)
                    ShipCatalogDetail.Busy -> publishFallback(cached, local, "服务器正忙，请稍后再试", operation)
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                if (detailGeneration == operation && !retired) {
                    val cached = readCache(hit.id)
                    checkDetail(operation)
                    val local = readLocal(hit.id)
                    publishFallback(cached, local, "在线资料无效，已保留可用数据", operation)
                }
            } finally { if (detailGeneration == operation && !retired) { detailLoading = false; detailJob = null } }
        }.also { detailJob = it }
    }

    private suspend fun readCache(id: String): OnlineCatalogCachedShip? = try {
        cache.read(id)?.takeIf { it.record.identity.id == id && it.record.source in setOf(ShipDataSource.ONLINE, ShipDataSource.CACHED_ONLINE) }
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { null }
    private suspend fun readLocal(id: String): ShipCard? = try { localShip(id)?.takeIf { it.id == id } }
    catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { null }
    private suspend fun publishFallback(cached: OnlineCatalogCachedShip?, local: ShipCard?, reason: String, operation: Long) {
        checkDetail(operation)
        detail = when {
            cached != null -> OnlineCatalogShipView(supplementOnlineShip(cached.record, local).copy(source = ShipDataSource.CACHED_ONLINE), local, cached.savedAt)
            local != null -> OnlineCatalogShipView(local.toShipRecord(ShipDataSource.LOCAL_FALLBACK), local, null)
            else -> null
        }
        detailMessage = reason
    }
    private suspend fun checkSearch(operation: Long) { currentCoroutineContext().ensureActive(); checkActive(); if (searchGeneration != operation) throw CancellationException("Obsolete catalog search") }
    private suspend fun checkDetail(operation: Long) { currentCoroutineContext().ensureActive(); checkActive(); if (detailGeneration != operation) throw CancellationException("Obsolete catalog detail") }
    private fun checkActive() { if (retired || !scope.isActive) throw CancellationException("Inactive catalog owner") }
    private fun validHit(hit: CatalogHit) = hit.resource == "ships" && hit.id.isNotBlank() && hit.id.length <= 512 && hit.title.isNotBlank() && hit.title.length <= 1024
}

/** Same-process hosts join the supplied provider's owner; replacing a provider retires old work. */
internal object ApplicationOnlineCatalog {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeService: ClientCatalogService? = null
    private var active: OnlineCatalogShipOwner? = null
    fun forService(service: ClientCatalogService): OnlineCatalogShipOwner {
        if (activeService === service) return requireNotNull(active)
        active?.retire()
        return OnlineCatalogShipOwner(scope, service).also { activeService = service; active = it }
    }
}

/** Fill missing static data only for the exact stable ship identity; commerce stays authoritative. */
internal fun supplementOnlineShip(record: ShipRecord, local: ShipCard?): ShipRecord {
    if (local == null || record.identity.id != local.id) return record
    val fallback = local.toShipRecord()
    var changed = false
    fun text(online: String?, packaged: String?): String? = online?.takeIf(String::isNotBlank)
        ?: packaged?.takeIf(String::isNotBlank)?.also { changed = true }
    fun number(online: Double?, packaged: Double?): Double? = online ?: packaged?.also { changed = true }
    val dimension = record.dimensions
    val dimensions = ShipDimensions(number(dimension?.length, fallback.dimensions?.length), number(dimension?.beam, fallback.dimensions?.beam), number(dimension?.height, fallback.dimensions?.height))
        .takeIf { listOf(it.length, it.beam, it.height).any { value -> value != null } }
    val slots = if (record.loadout.slots.isNotEmpty()) record.loadout.slots else fallback.loadout.slots.also { if (it.isNotEmpty()) changed = true }
    val identity = record.identity.copy(nameCn = text(record.identity.nameCn, fallback.identity.nameCn), manufacturer = text(record.identity.manufacturer, fallback.identity.manufacturer),
        role = text(record.identity.role, fallback.identity.role), imageUrl = text(record.identity.imageUrl, fallback.identity.imageUrl), backupImageUrl = text(record.identity.backupImageUrl, fallback.identity.backupImageUrl),
        officialUrl = text(record.identity.officialUrl, fallback.identity.officialUrl), crew = text(record.identity.crew, fallback.identity.crew), cargoScu = number(record.identity.cargoScu, fallback.identity.cargoScu))
    return record.copy(identity = identity, dimensions = dimensions, loadout = record.loadout.copy(slots = slots), localSupplemented = record.localSupplemented || changed)
}
