package com.euedrc.bugsc.client

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal expect fun Throwable.isCatalogDriverLinkageError(): Boolean

internal typealias CatalogIndexRow = com.euedrc.bugsc.catalog.CatalogPayload
internal class UnpublishedCatalog(val rows: List<CatalogIndexRow>) : Exception()

private typealias LoadRows = suspend () -> List<CatalogIndexRow>
private val catalogWrites = Mutex()

internal class CatalogDiskIndex(
    private val path: String,
    private val openConnection: (String) -> SQLiteConnection = { BundledSQLiteDriver().open(it) },
) {
    suspend fun summaries(domain: String, signature: String?, load: LoadRows): List<String> =
        summaries(domain, signature, { it }, load)

    suspend fun <T> summaries(domain: String, signature: String?, decode: (String) -> T, load: LoadRows): List<T> =
        read(domain, signature, load, { rows -> rows.map { decode(it.summary) } }) { connection ->
            connection.prepare("SELECT summary FROM catalog_rows WHERE domain=? ORDER BY position").use { query ->
                query.bindText(1, domain)
                buildList { while (query.step()) add(decode(query.getText(0))) }
            }
        }

    suspend fun <T : Any> summariesByKey(domain: String, signature: String?, keys: List<String>, decode: (String) -> T, load: LoadRows): List<T> {
        if (keys.isEmpty()) return emptyList()
        return read(domain, signature, load, { rows ->
            val byKey = rows.associateBy { it.key }
            keys.mapNotNull { byKey[it]?.summary?.let(decode) }
        }) { db ->
            db.prepare("SELECT summary FROM catalog_rows WHERE domain=? AND item_key=?").use { query ->
                keys.mapNotNull { key ->
                    query.bindText(1, domain)
                    query.bindText(2, key)
                    val summary = if (query.step()) decode(query.getText(0)) else null
                    query.reset()
                    summary
                }
            }
        }
    }

    suspend fun existingKeys(domain: String, signature: String?, keys: List<String>, load: LoadRows): Set<String> {
        if (keys.isEmpty()) return emptySet()
        val requested = keys.toSet()
        return read(domain, signature, load, { rows -> rows.map { it.key }.filterTo(mutableSetOf(), requested::contains) }) { db ->
            db.prepare("SELECT 1 FROM catalog_rows WHERE domain=? AND item_key=?").use { query ->
                requested.filterTo(mutableSetOf()) { key ->
                    query.bindText(1, domain)
                    query.bindText(2, key)
                    query.step().also { query.reset() }
                }
            }
        }
    }

    suspend fun prepare(domain: String, signature: String?, load: LoadRows) {
        read(domain, signature, load, { Unit }) { Unit }
    }

    suspend fun <T> ship(key: String, signature: String?, decode: (String, List<String>) -> T, load: LoadRows): T? =
        read("ships", signature, load, { rows ->
            rows.firstOrNull { it.key == key }?.let { decode(it.summary, it.orderedSlots) }
        }) { db ->
            val header = db.prepare("SELECT summary FROM catalog_rows WHERE domain='ships' AND item_key=?").use {
                it.bindText(1, key)
                if (it.step()) it.getText(0) else null
            }
            header?.let {
                val slots = db.prepare("SELECT slot FROM ship_slots WHERE ship_id=? ORDER BY position").use { query ->
                    query.bindText(1, key)
                    buildList { while (query.step()) add(query.getText(0)) }
                }
                decode(header, slots)
            }
        }

    private fun SQLiteConnection.replaceSlots(rows: List<CatalogIndexRow>, checkActive: () -> Unit) {
        execSQL("DELETE FROM ship_slots")
        prepare("INSERT INTO ship_slots(ship_id,position,slot) VALUES(?,?,?)").use { insert ->
            for (row in rows) {
                checkActive()
                row.orderedSlots.forEachIndexed { position, slot ->
                    insert.bindText(1, row.key)
                    insert.bindLong(2, position.toLong())
                    insert.bindText(3, slot)
                    insert.step()
                    insert.reset()
                }
            }
        }
    }

    suspend fun detail(domain: String, signature: String?, key: String, load: LoadRows): String? =
        detail(domain, signature, key, { it }, load)

    suspend fun <T> detail(domain: String, signature: String?, key: String, decode: (String) -> T, load: LoadRows): T? =
        read(domain, signature, load, { rows -> rows.find { it.key == key }?.detail?.let(decode) }) { connection ->
            connection.prepare("SELECT detail FROM catalog_rows WHERE domain=? AND item_key=?").use { query ->
                query.bindText(1, domain)
                query.bindText(2, key)
                if (query.step()) decode(query.getText(0)) else null
            }
        }

    // The wrapper distinguishes a cached null (a missing detail) from a stale domain.
    private data class Hit<T>(val value: T)

    private suspend fun <T> read(
        domain: String, signature: String?, load: LoadRows,
        fallback: (List<CatalogIndexRow>) -> T, query: (SQLiteConnection) -> T
    ): T = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        suspend fun currentRows() = try {
            load()
        } catch (partial: UnpublishedCatalog) {
            partial.rows
        }
        if (signature == null) return@withContext fallback(currentRows())
        fun probe(): Hit<T>? = connection { db ->
            db.transaction("BEGIN") {
                if (db.signature(domain) == signature) Hit(query(db)) else null
            }
        }
        var attemptedImport = false
        var imported: List<CatalogIndexRow>? = null
        try {
            probe()?.let { return@withContext it.value }
            catalogWrites.withLock {
                probe()?.let { return@withLock it.value }
                attemptedImport = true
                val rows = load()
                imported = rows
                context.ensureActive()
                connection { db ->
                    db.transaction("BEGIN IMMEDIATE") {
                        if (db.signature(domain) != signature) {
                            db.prepare("DELETE FROM catalog_rows WHERE domain=?").use {
                                it.bindText(1, domain)
                                it.step()
                            }
                            db.prepare("INSERT INTO catalog_rows(domain,item_key,position,summary,detail) VALUES(?,?,?,?,?)").use { insert ->
                                rows.forEachIndexed { position, row ->
                                    context.ensureActive()
                                    insert.bindText(1, domain)
                                    insert.bindText(2, row.key)
                                    insert.bindLong(3, position.toLong())
                                    insert.bindText(4, row.summary)
                                    insert.bindText(5, row.detail)
                                    insert.step()
                                    insert.reset()
                                }
                            }
                            if (domain == "ships") db.replaceSlots(rows) { context.ensureActive() }
                            db.prepare("INSERT OR REPLACE INTO catalog_meta VALUES(?,?)").use {
                                it.bindText(1, domain)
                                it.bindText(2, signature)
                                it.step()
                            }
                        }
                        query(db).also { context.ensureActive() }
                    }
                }
            }
        } catch (partial: UnpublishedCatalog) {
            context.ensureActive()
            fallback(partial.rows)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            if (failure !is Exception && !failure.isCatalogDriverLinkageError()) throw failure
            context.ensureActive()
            if (attemptedImport && imported == null) throw failure
            fallback(imported ?: currentRows())
        }
    }

    private fun <T> connection(block: (SQLiteConnection) -> T): T =
        openConnection(path).use { db ->
            db.execSQL("PRAGMA busy_timeout=5000")
            db.execSQL("CREATE TABLE IF NOT EXISTS catalog_meta(domain TEXT PRIMARY KEY, signature TEXT NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS catalog_rows(domain TEXT NOT NULL,item_key TEXT NOT NULL,position INTEGER NOT NULL,summary TEXT NOT NULL,detail TEXT NOT NULL,PRIMARY KEY(domain,item_key))")
            db.execSQL("CREATE TABLE IF NOT EXISTS ship_slots(ship_id TEXT NOT NULL,position INTEGER NOT NULL,slot TEXT NOT NULL,PRIMARY KEY(ship_id,position))")
            block(db)
        }

    private fun SQLiteConnection.signature(domain: String): String? =
        prepare("SELECT signature FROM catalog_meta WHERE domain=?").use {
            it.bindText(1, domain)
            if (it.step()) it.getText(0) else null
        }

    private inline fun <T> SQLiteConnection.transaction(begin: String, block: () -> T): T {
        execSQL(begin)
        try {
            return block().also { execSQL("COMMIT") }
        } catch (failure: Throwable) {
            runCatching { execSQL("ROLLBACK") }
            throw failure
        }
    }
}
