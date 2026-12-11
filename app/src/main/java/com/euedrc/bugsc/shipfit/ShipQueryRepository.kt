package com.euedrc.bugsc.shipfit

import android.content.Context
import com.euedrc.bugsc.data.OnlineQueryResult
import com.euedrc.bugsc.data.map
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.DisabledShipOnlineDataSource
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.data.ShipOnlineDataSource
import com.euedrc.bugsc.data.ShipRecord
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

sealed class ShipQueryResult {
    data class Ready(val record: ShipRecord) : ShipQueryResult()
    data class NotFound(val query: String) : ShipQueryResult()
}

data class ShipQuerySuggestion(
    val id: String,
    val label: String,
    /** Null for packaged search results. */
    val onlineId: String? = id,
    val lookupQuery: String = label,
)

/** User-triggered online-first lookup with process-local success caching and request coalescing. */
class ShipQueryRepository(
    private val online: ShipOnlineDataSource,
    localShips: List<ShipCard>,
    val onlineEnabled: Boolean = online !== DisabledShipOnlineDataSource,
    private val persistentCache: ShipRecordCache = NoOpShipRecordCache,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val onlineRefreshIntervalMs: Long = DEFAULT_ONLINE_REFRESH_INTERVAL_MS,
) {
    private val local = localShips
    private val localById = localShips.associateBy { normalize(it.id) }
    private val mutex = Mutex()
    private val onlineById = LinkedHashMap<String, ShipRecord>()
    private val localIndex = ShipSearchResolver.index(localShips)
    private val aliases = LinkedHashMap<String, String>()
    private val inFlight = mutableMapOf<String, CompletableDeferred<OnlineQueryResult<ShipRecord>>>()

    fun packagedShip(id: String): ShipRecord? = localById[normalize(id)]?.toShipRecord()

    fun suggestions(input: String, limit: Int = 8): List<ShipQuerySuggestion> =
        if (input.isBlank()) emptyList() else localIndex.search(input).take(limit).map {
            ShipQuerySuggestion(it.id, bilingualLabel(it), onlineId = null, lookupQuery = it.name)
        }

    private fun matchingLocal(record: ShipRecord): ShipCard? =
        localById[normalize(record.identity.id)] ?: local.singleOrNull {
            it.name.equals(record.identity.name, ignoreCase = true)
        }

    fun offlineDetail(row: ShipQuerySuggestion): ShipRecord? {
        val cached = runCatching { persistentCache.get(row.id) }.getOrNull()
        if (cached != null) return cached.copy(source = ShipDataSource.CACHED_ONLINE)
        val ship = localById[normalize(row.id)] ?: local.singleOrNull { it.name.equals(row.lookupQuery, true) }
        return ship?.let { openLocal(it.id) }
    }

    fun openLocal(id: String): ShipRecord? {
        val ship = localById[normalize(id)] ?: return null
        val cached = if (onlineEnabled) runCatching {
            persistentCache.get(id) ?: persistentCache.findExactName(ship.name)
        }.getOrNull() else null
        return cached?.takeIf { matchingLocal(it)?.id == ship.id }?.copy(source = ShipDataSource.CACHED_ONLINE)
            ?: ship.toShipRecord()
    }

    suspend fun searchOnline(input: String): OnlineQueryResult<List<ShipQuerySuggestion>> {
        if (!onlineEnabled) return OnlineQueryResult.Disabled
        if (input.isBlank()) return OnlineQueryResult.NotFound
        return online.searchShipsResult(input.trim(), 8).map { hits ->
            hits.distinctBy { it.id }.take(8).map { hit ->
                val name = hit.nameCn ?: hit.nameEn ?: hit.title
                val label = hit.nameEn?.takeIf { it != name }?.let { "$name ($it)" } ?: name
                ShipQuerySuggestion(hit.id, label, lookupQuery = hit.nameEn ?: name)
            }
        }
    }

    fun isRecent(record: ShipRecord): Boolean = record.onlineFetchedAtMillis?.let {
        nowMillis() - it in 0 until onlineRefreshIntervalMs
    } == true

    suspend fun query(input: String): ShipQueryResult {
        val query = input.trim()
        val localMatch = ShipSearchResolver.resolve(query, local)
        if (!onlineEnabled) {
            return cachedOrLocal(query, localMatch)
        }

        val normalizedQuery = normalize(query)
        mutex.withLock {
            aliases[normalizedQuery]?.let(::freshOnlineRecord)?.let { return ShipQueryResult.Ready(it) }
        }

        return try {
            // A local dropdown label can contain Chinese, English and an internal asset id.
            // SCAPI search is much more reliable with the canonical English name, while a
            // plain ambiguous query (for example "宙斯") must stay ambiguous and return
            // online variants instead of silently picking the first local ship.
            var hit: com.euedrc.bugsc.data.OnlineShipSearchResult? = null
            for (candidate in onlineQueryCandidates(query, localMatch)) {
                hit = online.searchShips(candidate, 5).firstOrNull()
                if (hit != null) break
            }
            hit ?: return cachedOrLocal(query, localMatch)
            val record = loadOnlineRecord(hit.id)
                ?: return cachedOrLocal(query, localMatch, hit.id)
            mutex.withLock { aliases[normalizedQuery] = normalize(record.identity.id) }
            ShipQueryResult.Ready(record)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            cachedOrLocal(query, localMatch)
        }
    }

    /** Resolves a selected suggestion by its stable catalog ID, never by its display label. */
    suspend fun queryById(id: String, fallbackQuery: String? = null): ShipQueryResult {
        val normalizedId = normalize(id)
        if (normalizedId.isBlank()) return ShipQueryResult.NotFound(id)
        val localMatch = localById[normalizedId]
            ?: fallbackQuery?.let { ShipSearchResolver.resolve(it, local) }
        if (!onlineEnabled) {
            return cachedOrLocal(id, localMatch, id)
        }
        return try {
            loadOnlineRecord(id)?.let(ShipQueryResult::Ready)
                ?: cachedOrLocal(id, localMatch, id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            cachedOrLocal(id, localMatch, id)
        }
    }

    suspend fun findById(id: String): ShipRecord? {
        val key = normalize(id)
        mutex.withLock { freshOnlineRecord(key)?.let { return it } }
        runCatching { persistentCache.get(id) }.getOrNull()?.let {
            return it.copy(source = ShipDataSource.CACHED_ONLINE)
        }
        localById[key]?.let { return it.toShipRecord() }
        if (!onlineEnabled) return null
        return runCatching { loadOnlineRecord(id) }.getOrNull()
    }

    private suspend fun loadOnlineRecord(id: String): ShipRecord? = onlineDetail(id).valueOrNull()

    suspend fun onlineDetail(id: String): OnlineQueryResult<ShipRecord> {
        if (!onlineEnabled) return OnlineQueryResult.Disabled
        if (id.isBlank()) return OnlineQueryResult.NotFound
        val key = normalize(id)
        var owner = false
        val deferred = mutex.withLock {
            freshOnlineRecord(key)?.let { return OnlineQueryResult.Success(it) }
            inFlight[key] ?: CompletableDeferred<OnlineQueryResult<ShipRecord>>().also {
                inFlight[key] = it
                owner = true
            }
        }
        if (!owner) return deferred.await()

        try {
            val saved = runCatching { persistentCache.get(id) }.getOrNull()
            if (saved != null && saved.identity.id.equals(id, true) && isRecent(saved)) {
                val cached = OnlineQueryResult.Success(saved.copy(source = ShipDataSource.CACHED_ONLINE))
                deferred.complete(cached)
                return cached
            }
            val response = online.getShipDetailResult(id)
            val result = response.map { detail ->
                val record = requireNotNull(detail.record)
                require(detail.id.equals(id, true) && record.identity.id.equals(id, true))
                val merged = mergeWithLocalSnapshot(record.copy(
                    source = ShipDataSource.ONLINE, onlineFetchedAtMillis = nowMillis(),
                ))
                runCatching { persistentCache.put(merged) }
                mutex.withLock {
                    onlineById[key] = merged
                }
                merged
            }
            deferred.complete(result)
            return result
        } catch (cancelled: CancellationException) {
            deferred.cancel(cancelled)
            throw cancelled
        } catch (_: Exception) {
            deferred.complete(OnlineQueryResult.Unavailable)
            return OnlineQueryResult.Unavailable
        } catch (error: Throwable) {
            deferred.completeExceptionally(error)
            throw error
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { mutex.withLock { inFlight.remove(key) } }
        }
    }

    private fun localOrNotFound(localMatch: ShipCard?, query: String, fallback: Boolean): ShipQueryResult =
        localMatch?.toShipRecord(if (fallback) ShipDataSource.LOCAL_FALLBACK else ShipDataSource.LOCAL)
            ?.let(ShipQueryResult::Ready)
            ?: ShipQueryResult.NotFound(query)

    private fun cachedOrLocal(query: String, localMatch: ShipCard?, id: String? = null): ShipQueryResult =
        runCatching { id?.let(persistentCache::get) ?: persistentCache.find(query) }
            .getOrNull()
            ?.copy(source = ShipDataSource.CACHED_ONLINE)
            ?.let(ShipQueryResult::Ready)
            ?: localOrNotFound(localMatch, query, fallback = true)

    /** Caller holds [mutex]. Expired data remains durable in Room for network-failure fallback. */
    private fun freshOnlineRecord(key: String): ShipRecord? {
        return onlineById[key]?.takeIf(::isRecent)
    }

    /** Online details are authoritative; packaged data only fills missing static fields. */
    private fun mergeWithLocalSnapshot(record: ShipRecord): ShipRecord {
        val localMatch = matchingLocal(record) ?: return record
        val localRecord = localMatch.toShipRecord()
        var supplemented = false
        fun localText(onlineValue: String?, localValue: String?): String? {
            if (!onlineValue.isNullOrBlank()) return onlineValue
            if (!localValue.isNullOrBlank()) supplemented = true
            return localValue
        }
        fun localNumber(onlineValue: Double?, localValue: Double?): Double? {
            if (onlineValue != null) return onlineValue
            if (localValue != null) supplemented = true
            return localValue
        }
        val imageCandidates = listOfNotNull(
            record.identity.imageUrl,
            record.identity.backupImageUrl,
            // The local backup is normally the UEX CDN and is more independent than its
            // gallery image, which may point back to the same RSI media host.
            localMatch.backupImageUrl,
            localMatch.imageUrl,
        ).filter(String::isNotBlank).distinct()
        val slots = if (record.loadout.slots.isNotEmpty()) {
            record.loadout.slots
        } else {
            localRecord.loadout.slots.also { if (it.isNotEmpty()) supplemented = true }
        }
        return record.copy(
            identity = record.identity.copy(
                nameCn = localText(record.identity.nameCn, localRecord.identity.nameCn),
                manufacturer = localText(record.identity.manufacturer, localRecord.identity.manufacturer),
                role = localText(record.identity.role, localRecord.identity.role),
                imageUrl = imageCandidates.firstOrNull().also {
                    if (record.identity.imageUrl.isNullOrBlank() && !it.isNullOrBlank()) supplemented = true
                },
                backupImageUrl = imageCandidates.drop(1).firstOrNull(),
                officialUrl = localText(record.identity.officialUrl, localRecord.identity.officialUrl),
                crew = localText(record.identity.crew, localRecord.identity.crew),
                cargoScu = localNumber(record.identity.cargoScu, localRecord.identity.cargoScu),
            ),
            dimensions = record.dimensions ?: localRecord.dimensions.also {
                if (it != null) supplemented = true
            },
            loadout = record.loadout.copy(slots = slots),
            localSupplemented = record.localSupplemented || supplemented,
        )
    }

    private fun normalize(value: String): String = value.trim().lowercase(Locale.ROOT)

    private fun onlineQueryCandidates(query: String, localMatch: ShipCard?): List<String> = buildList {
        add(query)
        parenthesizedParts(query).forEach(::add)
        localMatch?.name?.let(::add)
    }.map(String::trim).filter(String::isNotBlank).distinctBy(::normalize)

    private fun parenthesizedParts(value: String): List<String> =
        Regex("""[（(]([^()（）]+)[）)]""")
            .findAll(value)
            .map { it.groupValues[1].trim() }
            .filter { part -> part.any { it in 'A'..'Z' || it in 'a'..'z' } }
            .toList()

    private fun bilingualLabel(ship: ShipCard): String =
        ship.zhName?.takeIf { it.isNotBlank() && !it.equals(ship.name, ignoreCase = true) }
            ?.let { "$it / ${ship.name}" }
            ?: ship.name

    private companion object {
        const val DEFAULT_ONLINE_REFRESH_INTERVAL_MS = 5 * 60 * 1000L
    }
}

object ShipQueryRepositoryProvider {
    @Volatile private var repository: ShipQueryRepository? = null

    fun get(context: Context): ShipQueryRepository = repository ?: synchronized(this) {
        repository ?: ShipQueryRepository(
            online = AppServices.shipOnline,
            localShips = ShipFitDataRepository(context.applicationContext).loadShips(),
            persistentCache = RoomShipRecordCache(context.applicationContext),
        ).also { repository = it }
    }

    internal fun resetForTest() {
        repository = null
    }
}
