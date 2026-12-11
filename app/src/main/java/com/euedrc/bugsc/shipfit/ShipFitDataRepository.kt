package com.euedrc.bugsc.shipfit

import android.content.Context
import com.euedrc.bugsc.data.LocalCatalogDatabase
import org.json.JSONObject

class ShipFitDataRepository(private val context: Context) {

    fun loadShips(): List<ShipCard> {
        cachedShips?.let { return it }
        synchronized(shipCacheLock) {
            cachedShips?.let { return it }
            val sourceVersion = catalogSourceVersion()
            val database = LocalCatalogDatabase(context)
            val stored = runCatching { database.readShips(sourceVersion) }.getOrNull()
            if (stored != null) {
                cachedShips = stored
                return stored
            }
            val parsed = loadShipsFromAssets()
            runCatching { database.replaceShips(sourceVersion, parsed) }
            cachedShips = parsed
            return parsed
        }
    }

    private fun loadShipsFromAssets() = ShipCatalogImporter(readAsset = ::readAsset).ships()

    fun loadComponents(): List<FitComponent> {
        cachedComponents?.let { return it }
        synchronized(componentCacheLock) {
            cachedComponents?.let { return it }
            val sourceVersion = componentSourceVersion()
            val database = LocalCatalogDatabase(context)
            val stored = runCatching { database.readComponents(sourceVersion) }.getOrNull()
            if (stored != null) {
                cachedComponents = stored
                return stored
            }
            val parsed = loadComponentsFromAssets()
            runCatching { database.replaceComponents(sourceVersion, parsed) }
            cachedComponents = parsed
            return parsed
        }
    }

    private fun loadComponentsFromAssets() = ShipCatalogImporter(readAsset = ::readAsset).components()

    fun findComponentById(id: String): FitComponent? {
        loadComponents()
        return runCatching { LocalCatalogDatabase(context).componentById(id) }.getOrNull()
            ?: cachedComponents?.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }

    fun searchComponents(query: String, limit: Int = 20): List<FitComponent> {
        if (query.isBlank()) return emptyList()
        loadComponents()
        return runCatching { LocalCatalogDatabase(context).searchComponents(query, limit) }
            .getOrDefault(emptyList())
    }

    /** Exact stable-id lookup backed by the normalized Room catalog after first import. */
    fun findShipById(id: String): ShipCard? {
        loadShips()
        return runCatching { LocalCatalogDatabase(context).findShipById(id) }.getOrNull()
            ?: cachedShips?.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }

    /** Lightweight Room name/id lookup; fuzzy compatibility ranking remains in [ShipSearchResolver]. */
    fun searchShips(query: String, limit: Int = 8): List<ShipCard> {
        if (query.isBlank()) return emptyList()
        loadShips()
        return runCatching { LocalCatalogDatabase(context).searchShips(query, limit) }.getOrDefault(emptyList())
    }

    private fun readAsset(path: String): String =
        context.assets.open(path).bufferedReader().use { it.readText() }

    private fun catalogSourceVersion(): String {
        val lastUpdateTime = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        }.getOrDefault(0L)
        return "$CATALOG_SCHEMA_VERSION:$lastUpdateTime"
    }

    private fun componentSourceVersion(): String {
        val lastUpdateTime = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        }.getOrDefault(0L)
        return "$COMPONENT_CATALOG_SCHEMA_VERSION:$lastUpdateTime"
    }

    companion object {
        @Volatile private var cachedShips: List<ShipCard>? = null
        private val shipCacheLock = Any()
        private const val CATALOG_SCHEMA_VERSION = 3
        @Volatile private var cachedComponents: List<FitComponent>? = null
        private val componentCacheLock = Any()
        private const val COMPONENT_CATALOG_SCHEMA_VERSION = 1


        internal fun mergeRsiShipCatalog(ships: List<ShipCard>, rsiRoot: JSONObject?) =
            ShipCatalogImporter.mergeRsiPayload(ships, rsiRoot?.toString())

        internal fun createUexOnlyShipCard(u: JSONObject, zhName: String?) =
            ShipCatalogImporter.uexOnlyPayload(u.toString(), zhName)
    }
}
