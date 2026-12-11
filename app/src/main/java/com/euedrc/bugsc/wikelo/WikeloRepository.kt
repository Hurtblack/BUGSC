package com.euedrc.bugsc.wikelo

import android.content.Context

/** Android asset adapter for the shared Wikelo snapshot. */
class WikeloRepository private constructor(internal val catalog: WikeloCatalog) {
    val trades get() = catalog.trades
    val materials get() = catalog.materials
    val repTiers get() = catalog.repTiers
    val version get() = catalog.version
    val needsVerification get() = catalog.needsVerification
    val systemNotes get() = catalog.systemNotes

    fun allTrades(): List<WikeloTrade> = trades

    fun tradesByBranch(branch: WikeloBranch?): List<WikeloTrade> = catalog.tradesByBranch(branch)

    fun categoriesIn(branch: WikeloBranch?): List<String> = catalog.categoriesIn(branch)

    fun tradesByCategory(branch: WikeloBranch?, category: String?): List<WikeloTrade> =
        catalog.filterTrades(branch, category, "", false)

    fun search(keyword: String): List<WikeloTrade> = catalog.search(keyword)

    fun acquisitionFor(materialNameCn: String): List<String>? = catalog.acquisitionFor(materialNameCn)

    fun unavailableCount(): Int = trades.count { !it.available }

    companion object {
        @Volatile private var instance: WikeloRepository? = null

        /** The first call reads and indexes the assets. Call it off the main thread. */
        fun get(context: Context): WikeloRepository =
            instance ?: synchronized(this) {
                instance ?: load(context.applicationContext).also { instance = it }
            }

        private fun load(context: Context): WikeloRepository {
            fun read(file: String) = context.assets.open("wikelo/$file").bufferedReader().use { it.readText() }
            return WikeloRepository(WikeloCatalog.parse(read("banu_trades.json"), read("banu_materials.json")))
        }
    }
}
