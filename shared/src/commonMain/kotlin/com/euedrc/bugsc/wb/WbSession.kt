package com.euedrc.bugsc.wb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Cache writes must replace atomically or throw, retaining the prior file on failure. */
interface WbStorage {
    suspend fun readCache(): String?
    suspend fun readBundle(): String
    suspend fun readAliases(): String
    suspend fun writeCacheAtomically(text: String)
}

enum class WbSource(val label: String) { PACKAGED("内置快照"), CACHED("本地缓存"), LIVE("RSI 实时") }
data class WbSnapshot(val catalog: WbCatalog, val source: WbSource)
data class WbRefreshResult(val snapshot: WbSnapshot, val updated: Boolean)
enum class WbOperation { LOCAL_LOAD, REMOTE_REFRESH }

class WbSession(private val storage: WbStorage) {
    var current: WbSnapshot? = null
        private set
    var lastOperation: WbOperation = WbOperation.LOCAL_LOAD
        private set
    private var aliases: Map<String, String> = emptyMap()

    suspend fun load(): WbSnapshot {
        lastOperation = WbOperation.LOCAL_LOAD
        aliases = optional { WbCatalogCodec.aliases(storage.readAliases()) } ?: emptyMap()
        val bundle = optional { WbCatalogCodec.decode(storage.readBundle()) }
        val cached = optional { storage.readCache()?.let(WbCatalogCodec::decode) }
        val selected = when {
            cached != null && (bundle == null || cached.version >= bundle.version) -> WbSnapshot(cached, WbSource.CACHED)
            bundle != null -> WbSnapshot(bundle, WbSource.PACKAGED)
            else -> error("没有可用的 WB 快照，请重试")
        }
        return selected.copy(catalog = selected.catalog.withAliases(aliases)).also { current = it }
    }

    suspend fun refresh(fetch: suspend () -> WbCatalog): WbRefreshResult {
        lastOperation = WbOperation.REMOTE_REFRESH
        val fresh = fetch().withAliases(aliases)
        currentCoroutineContext().ensureActive()
        WbCatalogCodec.validate(fresh)
        val previous = current
        if (previous != null && fresh.version < previous.catalog.version) return WbRefreshResult(previous, updated = false)
        currentCoroutineContext().ensureActive()
        storage.writeCacheAtomically(WbCatalogCodec.encode(fresh))
        return WbRefreshResult(WbSnapshot(fresh, WbSource.LIVE).also { current = it }, updated = true)
    }

    private suspend fun <T> optional(block: suspend () -> T): T? = try { block() }
    catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { null }
}

private fun WbCatalog.withAliases(aliases: Map<String, String>) = copy(items = items.map {
    it.copy(nameZh = aliases[it.nameEn]?.takeIf(String::isNotBlank) ?: it.nameZh)
})
