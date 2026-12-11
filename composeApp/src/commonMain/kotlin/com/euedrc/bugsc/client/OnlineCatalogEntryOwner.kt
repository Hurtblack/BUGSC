package com.euedrc.bugsc.client

import androidx.compose.runtime.*
import kotlinx.coroutines.*

internal data class OnlineCatalogEntryView(val hit: CatalogHit, val document: CatalogDocument?, val cached: Boolean, val savedAt: Long?)
internal data class OnlineCatalogEntrySnapshot(val query: String, val entries: List<OnlineCatalogEntryView>)
internal interface OnlineCatalogEntryCache {
    suspend fun read(kind: OnlineCatalogEntryKind): OnlineCatalogEntrySnapshot?
    suspend fun prepareWrite(kind: OnlineCatalogEntryKind, value: OnlineCatalogEntrySnapshot): OnlineCatalogCacheWrite
}
internal expect fun platformOnlineCatalogEntryCache(): OnlineCatalogEntryCache
internal class OnlineCatalogEntryPageLease

/** A host's callbacks retain its own lease, so late effects cannot operate on a replacement host. */
internal class OnlineCatalogEntryAccess(val owner: OnlineCatalogEntryOwner) {
    private var lease: OnlineCatalogEntryPageLease? = null
    fun enter() { close(); lease = owner.enterPage() }
    fun close() { lease?.let(owner::leavePage); lease = null }
    fun cancel() { lease?.let(owner::cancel) }
    fun restore(): Job? = lease?.let(owner::restore)
    fun search(query: String): Job? = lease?.let { owner.search(it, query) }
    fun retry(): Job? = lease?.let(owner::retry)
    fun snapshot(): OnlineCatalogEntrySnapshot? = lease?.let(owner::snapshot)
}

/** Anonymous, explicit queries only. Documents supplement rather than rewrite any packaged model. */
internal class OnlineCatalogEntryOwner(
    private val scope: CoroutineScope,
    private val service: ClientCatalogService,
    val kind: OnlineCatalogEntryKind,
    private val cache: OnlineCatalogEntryCache = platformOnlineCatalogEntryCache(),
    private val now: () -> Long = ::currentEpochSeconds,
    private val signedIn: () -> Boolean = { false },
) {
    val available get() = service.available && !retired
    var snapshot by mutableStateOf<OnlineCatalogEntrySnapshot?>(null); private set
    var loading by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null); private set
    private var generation = 0L
    private var work: Job? = null
    private var retired = false
    private var cacheLoaded = false
    private var opening: OnlineCatalogEntryPageLease? = null
    private var lastRequest: String? = null

    fun enterPage(): OnlineCatalogEntryPageLease {
        if (opening != null) cancel()
        return OnlineCatalogEntryPageLease().also { opening = it }
    }
    fun leavePage(lease: OnlineCatalogEntryPageLease) { if (opening === lease) { opening = null; cancel() } }
    fun cancel(lease: OnlineCatalogEntryPageLease) { if (owns(lease)) cancel() }
    fun restore(lease: OnlineCatalogEntryPageLease): Job? = if (owns(lease)) restore() else null
    fun search(lease: OnlineCatalogEntryPageLease, query: String): Job? = if (owns(lease)) search(query) else null
    fun retry(lease: OnlineCatalogEntryPageLease): Job? = if (owns(lease)) retry() else null
    fun snapshot(lease: OnlineCatalogEntryPageLease): OnlineCatalogEntrySnapshot? = if (owns(lease)) snapshot else null
    private fun owns(lease: OnlineCatalogEntryPageLease) = opening === lease && !retired
    fun retire() { retired = true; opening = null; cancel() }
    fun cancel() { generation++; work?.cancel(); work = null; loading = false }

    fun restore(): Job? {
        if (retired || cacheLoaded || snapshot != null) return null
        cancel()
        val operation = generation
        return scope.launch {
            try { loadCache(operation) }
            catch (cancelled: CancellationException) { throw cancelled }
            finally { if (generation == operation) work = null }
        }.also { work = it }
    }

    fun retry(): Job? = lastRequest?.let { search(it, forceRefresh = true) }

    fun search(raw: String, forceRefresh: Boolean = false): Job? {
        val query = raw.trim()
        if (!available || query.isEmpty()) return null
        if (query.length > 512) { message = "在线查询关键词不能超过512字符"; return null }
        cancel()
        val operation = generation
        lastRequest = query
        loading = true
        message = null
        snapshot = snapshot?.cached()
        return scope.launch {
            var prepared: OnlineCatalogCacheWrite? = null
            try {
                loadCache(operation)
                checkCurrent(operation)
                // Cache read errors are independent. Report at most one online failure in this round.
                message = null
                var response: CatalogSearchResult = CatalogSearchResult.Success(emptyList())
                for (candidate in kind.queryCandidates(query)) {
                    response = service.search(kind.resource, candidate, 3)
                    checkCurrent(operation)
                    if (response !is CatalogSearchResult.Success || response.items.isNotEmpty()) break
                }
                if (response !is CatalogSearchResult.Success) {
                    message = when (response) {
                        CatalogSearchResult.Unavailable -> "当前在线目录不可用，本地资料仍可用"
                        CatalogSearchResult.QuotaExhausted -> quotaMessage()
                        else -> "服务器正忙，请稍后再试"
                    }
                    return@launch
                }
                require(response.items.size <= 100 && response.items.all(::validHit))
                val prior = snapshot?.entries.orEmpty().associateBy { it.hit.id }
                val rows = response.items.distinctBy { it.id }.take(3).map { hit ->
                    checkCurrent(operation)
                    val cached = prior[hit.id]?.takeIf { it.document != null }
                    val age = cached?.savedAt?.let { now() - it }
                    if (!forceRefresh && cached != null && age != null && age in 0..299) return@map cached.copy(hit = hit, cached = true)
                    val detail = try { service.catalogDetail(kind.resource, hit.id) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { CatalogDocumentResult.Busy }
                    checkCurrent(operation)
                    when (detail) {
                        is CatalogDocumentResult.Success -> {
                            if (catalogDocumentIsValid(detail.document, kind.resource, hit.id)) {
                                OnlineCatalogEntryView(hit, detail.document.copy(facts = detail.document.facts.toList(), sections = detail.document.sections.toList()), false, now())
                            } else {
                                onlineFailure("服务器正忙，请稍后再试")
                                cached?.copy(hit = hit, cached = true) ?: OnlineCatalogEntryView(hit, null, false, null)
                            }
                        }
                        else -> {
                            onlineFailure(when (detail) {
                                CatalogDocumentResult.Unavailable -> "供应方未提供此类在线详情，仅展示搜索匹配；本地资料仍可用"
                                CatalogDocumentResult.NotFound -> "未找到该项在线详情，本地资料仍可用"
                                CatalogDocumentResult.QuotaExhausted -> quotaMessage()
                                else -> "服务器正忙，请稍后再试"
                            })
                            cached?.copy(hit = hit, cached = true) ?: OnlineCatalogEntryView(hit, null, false, null)
                        }
                    }
                }
                checkCurrent(operation)
                val result = OnlineCatalogEntrySnapshot(query, rows)
                // Validate and detach provider-owned lists before persistence or publication.
                val normalized = OnlineCatalogEntryCodec.decode(kind, OnlineCatalogEntryCodec.encode(kind, result))
                    .copy(entries = result.entries)
                try {
                    val pending = cache.prepareWrite(kind, normalized)
                    prepared = pending
                    checkCurrent(operation)
                    pending.commit()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { onlineFailure("在线资料已加载，但缓存保存失败；可重试在线查询") }
                checkCurrent(operation)
                snapshot = normalized
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (isCurrent(operation)) onlineFailure("服务器正忙，请稍后再试") }
            finally {
                withContext(NonCancellable) { try { prepared?.discard() } catch (_: Exception) { } }
                if (isCurrent(operation)) { loading = false; work = null }
            }
        }.also { work = it }
    }

    private suspend fun loadCache(operation: Long) {
        if (cacheLoaded) return
        try {
            val value = cache.read(kind)
            checkCurrent(operation)
            if (value != null) snapshot = OnlineCatalogEntryCodec.decode(kind, OnlineCatalogEntryCodec.encode(kind, value)).cached()
            cacheLoaded = true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            checkCurrent(operation)
            cacheLoaded = true
            message = "在线资料缓存读取失败，本地资料仍可用"
        }
    }
    private fun OnlineCatalogEntrySnapshot.cached() = copy(entries = entries.map { it.copy(cached = true) })
    private fun onlineFailure(value: String) { if (message == null) message = value }
    private fun quotaMessage() = if (signedIn()) "查询额度已用尽，请稍后再试" else "请登录 SCM 账号获取更多查询额度，或 30 分钟后再试"
    private fun validHit(hit: CatalogHit) = hit.resource == kind.resource && hit.id.isNotBlank() && hit.id.length <= 512 && hit.title.isNotBlank() && hit.title.length <= 1024 && !hit.title.contains("UNINITIALIZED", ignoreCase = true)
    private fun isCurrent(operation: Long) = generation == operation && !retired && scope.isActive
    private suspend fun checkCurrent(operation: Long) { currentCoroutineContext().ensureActive(); if (!isCurrent(operation)) throw CancellationException("Obsolete online catalog entry") }
}

/** Public-data owners retain the last successful search across tabs; a new provider retires all old work. */
internal object ApplicationOnlineCatalogEntry {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var provider: ClientCatalogService? = null
    private val owners = mutableMapOf<OnlineCatalogEntryKind, OnlineCatalogEntryOwner>()
    fun forService(service: ClientCatalogService, kind: OnlineCatalogEntryKind): OnlineCatalogEntryOwner {
        if (provider !== service) { owners.values.forEach { it.retire() }; owners.clear(); provider = service }
        return owners.getOrPut(kind) { OnlineCatalogEntryOwner(scope, service, kind, signedIn = { ApplicationAccounts.scmSignedIn(service) }) }
    }
}
