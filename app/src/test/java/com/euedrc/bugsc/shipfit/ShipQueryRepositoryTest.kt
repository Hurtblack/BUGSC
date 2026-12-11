package com.euedrc.bugsc.shipfit

import com.euedrc.bugsc.data.OnlineQueryResult
import com.euedrc.bugsc.data.OnlineComponentDetail
import com.euedrc.bugsc.data.OnlineShipDetail
import com.euedrc.bugsc.data.OnlineShipSearchResult
import com.euedrc.bugsc.data.ShipDataSource
import com.euedrc.bugsc.data.ShipIdentity
import com.euedrc.bugsc.data.ShipOnlineDataSource
import com.euedrc.bugsc.data.ShipRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ShipQueryRepositoryTest {
    @Test
    fun packagedResultResolvesExactIdEvenWithTheSameDisplayName() {
        val ship = localShip()
        val variant = ship.copy(id = "variant")
        val repository = ShipQueryRepository(FakeSource(), listOf(ship, variant))
        assertEquals(ship.id, repository.packagedShip(ship.id)?.identity?.id)
        assertEquals(variant.id, repository.packagedShip(variant.id)?.identity?.id)
        assertEquals(null, repository.packagedShip("missing"))
    }

    @Test
    fun onlineRecordWinsAndAliasesReuseCanonicalCache() = runBlocking {
        val source = FakeSource()
        val repository = ShipQueryRepository(source, listOf(localShip()))

        val first = repository.query("北极星") as ShipQueryResult.Ready
        val second = repository.query("北极星") as ShipQueryResult.Ready

        assertEquals(ShipDataSource.ONLINE, first.record.source)
        assertEquals("rsi-polaris", first.record.identity.id)
        assertEquals(first.record, second.record)
        assertEquals(1, source.searchCalls.get())
        assertEquals(1, source.detailCalls.get())
    }

    @Test
    fun failureFallsBackAndNextQueryRetries() = runBlocking {
        val source = FakeSource(failFirstDetail = true)
        val repository = ShipQueryRepository(source, listOf(localShip()))

        val fallback = repository.query("Polaris") as ShipQueryResult.Ready
        val retried = repository.query("Polaris") as ShipQueryResult.Ready

        assertEquals(ShipDataSource.LOCAL_FALLBACK, fallback.record.source)
        assertEquals(ShipDataSource.ONLINE, retried.record.source)
        assertEquals(2, source.detailCalls.get())
    }

    @Test
    fun selectedSuggestionLoadsOnlineDetailByIdWithoutSearchingItsLabel() = runBlocking {
        val source = FakeSource()
        val repository = ShipQueryRepository(source, listOf(localShip()))

        val result = repository.queryById("rsi-polaris") as ShipQueryResult.Ready

        assertEquals(ShipDataSource.ONLINE, result.record.source)
        assertEquals(0, source.searchCalls.get())
        assertEquals(1, source.detailCalls.get())
    }

    @Test
    fun selectedOnlineSuggestionFallsBackByCanonicalNameWhenDetailIsMissing() = runBlocking {
        val local = localShip().copy(id = "stingray", name = "S-65 Stingray", zhName = "S-65 刺鳐")
        val repository = ShipQueryRepository(
            FakeSource(returnEmptyDetail = true),
            listOf(local),
        )

        val result = repository.queryById(
            id = "Ship.krig-s65-stingray",
            fallbackQuery = "S-65 Stingray",
        ) as ShipQueryResult.Ready

        assertEquals(ShipDataSource.LOCAL_FALLBACK, result.record.source)
        assertEquals("stingray", result.record.identity.id)
        assertEquals("S-65 Stingray", result.record.identity.name)
    }

    @Test
    fun bilingualLocalLabelRetriesOnlineWithCanonicalEnglishName() = runBlocking {
        val source = FakeSource(requiredSearchQuery = "Polaris")
        val repository = ShipQueryRepository(source, listOf(localShip()))

        val result = repository.query("北极星 (Polaris) (rsi_polaris)") as ShipQueryResult.Ready

        assertEquals(ShipDataSource.ONLINE, result.record.source)
        assertEquals(listOf("北极星 (Polaris) (rsi_polaris)", "Polaris"), source.searchQueries)
    }

    @Test
    fun typingAndOpeningPackagedSuggestionNeverCallOnlineProvider() = runBlocking {
        val source = FakeSource(returnEmptySearch = true)
        val repository = ShipQueryRepository(source, listOf(localShip()))

        val suggestion = repository.suggestions("北极星").single()

        assertEquals("北极星 / Polaris", suggestion.label)
        assertEquals(null, suggestion.onlineId)
        assertEquals("Polaris", suggestion.lookupQuery)
        assertEquals(ShipDataSource.LOCAL, repository.openLocal(suggestion.id)?.source)
        assertEquals(0, source.searchCalls.get())
        assertEquals(0, source.detailCalls.get())
    }

    @Test
    fun onlineDetailIsPersistedAndUsedWhenNextRepositoryIsOffline() = runBlocking {
        val cache = MemoryShipRecordCache()
        val onlineRepository = ShipQueryRepository(FakeSource(), listOf(localShip()), persistentCache = cache)

        val online = onlineRepository.query("Polaris") as ShipQueryResult.Ready
        val offlineRepository = ShipQueryRepository(
            FakeSource(returnEmptySearch = true),
            listOf(localShip()),
            onlineEnabled = false,
            persistentCache = cache,
        )
        val cached = offlineRepository.query("Polaris") as ShipQueryResult.Ready

        assertEquals(ShipDataSource.ONLINE, online.record.source)
        assertEquals(ShipDataSource.CACHED_ONLINE, cached.record.source)
        assertEquals("rsi-polaris", cached.record.identity.id)
        assertEquals(1, cache.putCount)
    }

    @Test
    fun expiredProcessCacheRefreshesOnlineAndPersistsReplacement() = runBlocking {
        var now = 1_000L
        val source = FakeSource()
        val cache = MemoryShipRecordCache()
        val repository = ShipQueryRepository(
            source,
            listOf(localShip()),
            persistentCache = cache,
            nowMillis = { now },
            onlineRefreshIntervalMs = 100L,
        )

        repository.query("Polaris")
        now += 101L
        repository.query("Polaris")

        assertEquals(2, source.searchCalls.get())
        assertEquals(2, source.detailCalls.get())
        assertEquals(2, cache.putCount)
    }

    @Test
    fun onlineRecordKeepsIndependentLocalImageAsFallback() = runBlocking {
        val local = localShip().copy(
            imageUrl = "https://media.example/official.jpg",
            backupImageUrl = "https://uex.example/fallback.jpg",
        )
        val repository = ShipQueryRepository(
            FakeSource(onlineImageUrl = "https://rsi.example/online.jpg"),
            listOf(local),
        )

        val result = repository.query("Polaris") as ShipQueryResult.Ready

        assertEquals("https://rsi.example/online.jpg", result.record.identity.imageUrl)
        assertEquals("https://uex.example/fallback.jpg", result.record.identity.backupImageUrl)
    }

    @Test
    fun onlineRecordIsSupplementedWithLocalStaticFieldsBeforeItIsPersisted() = runBlocking {
        val cache = MemoryShipRecordCache()
        val local = localShip().copy(
            imageUrl = "https://local.example/polaris.jpg",
            size = "166/82/35m",
            crew = "6-14",
            cargo = "576 SCU",
            slots = listOf(ShipSlot("weapon-1", 4, 5, listOf("WeaponGun"))),
        )
        val repository = ShipQueryRepository(FakeSource(), listOf(local), persistentCache = cache)

        val result = repository.query("Polaris") as ShipQueryResult.Ready

        assertTrue(result.record.localSupplemented)
        assertEquals("https://local.example/polaris.jpg", result.record.identity.imageUrl)
        assertEquals(576.0, result.record.identity.cargoScu)
        assertEquals(166.0, result.record.dimensions?.length)
        assertEquals(1, result.record.loadout.slots.size)

        val offline = ShipQueryRepository(
            FakeSource(returnEmptySearch = true),
            listOf(local),
            onlineEnabled = false,
            persistentCache = cache,
        ).query("Polaris") as ShipQueryResult.Ready
        assertEquals(ShipDataSource.CACHED_ONLINE, offline.record.source)
        assertTrue(offline.record.localSupplemented)
        assertEquals(166.0, offline.record.dimensions?.length)
    }

    @Test
    fun onlineSearchMissMarksLocalMatchAsFallback() = runBlocking {
        val source = FakeSource(returnEmptySearch = true)
        val repository = ShipQueryRepository(source, listOf(localShip()))

        val result = repository.query("Polaris") as ShipQueryResult.Ready

        assertEquals(ShipDataSource.LOCAL_FALLBACK, result.record.source)
    }

    @Test
    fun concurrentDetailRequestsAreCoalesced() = runBlocking {
        val source = FakeSource(detailDelayMs = 50)
        val repository = ShipQueryRepository(source, emptyList())

        val records = List(5) { async { repository.findById("rsi-polaris") } }.awaitAll()

        assertTrue(records.all { it?.identity?.id == "rsi-polaris" })
        assertEquals(1, source.detailCalls.get())
    }

    @Test
    fun reopenByExactModelRestoresTimeAndFailedRefreshPreservesCache() = runBlocking {
        val cache = MemoryShipRecordCache()
        val local = localShip()
        val repository = ShipQueryRepository(FakeSource(), listOf(local), persistentCache = cache, nowMillis = { 100L })
        repository.onlineDetail("rsi-polaris")
        val source = FakeSource(returnEmptyDetail = true)
        var now = 101L
        val reopened = ShipQueryRepository(source, listOf(local), persistentCache = cache, nowMillis = { now })
        val cached = requireNotNull(reopened.openLocal(local.id))
        assertEquals(ShipDataSource.CACHED_ONLINE, cached.source)
        assertEquals(100L, cached.onlineFetchedAtMillis)
        assertTrue(reopened.isRecent(cached))
        assertEquals(cached, reopened.onlineDetail(cached.identity.id).valueOrNull())
        assertEquals(0, source.detailCalls.get())
        now += 300_000L
        assertEquals(false, reopened.isRecent(cached))
        assertEquals(OnlineQueryResult.NotFound, reopened.onlineDetail(cached.identity.id))
        assertEquals(cached, reopened.openLocal(local.id))
        assertEquals(1, cache.putCount)
        assertEquals(0, source.searchCalls.get())
    }

    @Test
    fun explicitSearchListsVariantsAndOnlySelectedIdFetchesDetail() = runBlocking {
        val fetched = mutableListOf<String>()
        val source = object : ShipOnlineDataSource {
            override suspend fun searchShipsResult(query: String, limit: Int) = OnlineQueryResult.Success(
                listOf("touring", "explorer").map {
                    OnlineShipSearchResult("ships", it, "600i $it", null, "600i $it")
                }
            )
            override suspend fun getShipDetailResult(id: String): OnlineQueryResult<OnlineShipDetail> {
                fetched += id
                return OnlineQueryResult.RateLimited()
            }
        }
        val repository = ShipQueryRepository(source, emptyList())
        val hits = requireNotNull(repository.searchOnline("600i").valueOrNull())
        assertEquals(listOf("touring", "explorer"), hits.map { it.id })
        assertTrue(fetched.isEmpty())
        assertEquals(OnlineQueryResult.RateLimited(), repository.onlineDetail(hits.last().id))
        assertEquals(listOf("explorer"), fetched)
    }

    @Test
    fun ambiguousLocalNameCannotSupplementOrRestoreAnotherVariantsCache() = runBlocking {
        val local = localShip().copy(cargo = "576 SCU")
        val cache = MemoryShipRecordCache()
        val repository = ShipQueryRepository(FakeSource(), listOf(local, local.copy(id = "variant")),
            persistentCache = cache)
        val online = requireNotNull(repository.onlineDetail("rsi-polaris").valueOrNull())
        assertEquals(null, online.identity.cargoScu)
        assertEquals(ShipDataSource.LOCAL, repository.openLocal("variant")?.source)
    }

    private class FakeSource(
        private val failFirstDetail: Boolean = false,
        private val detailDelayMs: Long = 0,
        private val returnEmptySearch: Boolean = false,
        private val requiredSearchQuery: String? = null,
        private val onlineImageUrl: String? = null,
        private val returnEmptyDetail: Boolean = false,
    ) : ShipOnlineDataSource {
        val searchCalls = AtomicInteger()
        val detailCalls = AtomicInteger()
        val searchQueries = mutableListOf<String>()

        override suspend fun searchShips(query: String, limit: Int): List<OnlineShipSearchResult> {
            searchCalls.incrementAndGet()
            searchQueries += query
            if (returnEmptySearch) return emptyList()
            if (requiredSearchQuery != null && query != requiredSearchQuery) return emptyList()
            return listOf(OnlineShipSearchResult("ships", "rsi-polaris", "北极星", "北极星", "Polaris"))
        }

        override suspend fun getShipDetail(id: String): OnlineShipDetail? {
            val call = detailCalls.incrementAndGet()
            if (detailDelayMs > 0) delay(detailDelayMs)
            if (failFirstDetail && call == 1) error("offline")
            if (returnEmptyDetail) return null
            val record = ShipRecord(
                ShipIdentity("rsi-polaris", "Polaris", "北极星", imageUrl = onlineImageUrl),
                source = ShipDataSource.ONLINE,
            )
            return OnlineShipDetail(id, "北极星", "北极星", "Polaris", "{}", record)
        }

        override suspend fun getComponentDetail(type: String, id: String): OnlineComponentDetail? = null
    }

    private class MemoryShipRecordCache : ShipRecordCache {
        private var record: ShipRecord? = null
        var putCount = 0

        override fun get(id: String): ShipRecord? = record?.takeIf { it.identity.id == id }
        override fun find(query: String): ShipRecord? = record?.takeIf {
            it.identity.name.contains(query, ignoreCase = true) ||
                query.contains(it.identity.name, ignoreCase = true)
        }

        override fun put(record: ShipRecord) {
            this.record = record
            putCount += 1
        }
    }

    private fun localShip() = ShipCard(
        id = "rsi_polaris",
        name = "Polaris",
        uexId = null,
        imageUrl = null,
        backupImageUrl = null,
        size = null,
        crew = null,
        cargo = null,
        officialUrl = null,
        enginePortCount = 0,
        engineSizeScore = 0,
        slots = emptyList(),
        slotPatched = false,
        zhName = "北极星",
    )
}
