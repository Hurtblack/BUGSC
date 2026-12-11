package com.euedrc.bugsc.wb

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.File

/** Shared WB rules with the existing Android cache path retained for upgrades. Call off the UI thread. */
class WbRepository(context: Context) {
    data class WbItem(
        val nameEn: String, val nameZh: String?, val warbondPrice: Double?, val standardPrice: Double?,
        val currency: String, val url: String?, val thumbnail: String?,
    ) {
        val displayName: String get() = com.euedrc.bugsc.wb.WbItem(nameEn, nameZh).displayName
    }
    private val appContext = context.applicationContext
    private val storage = object : WbStorage {
        private fun file() = AtomicFile(File(appContext.filesDir, "wb/daily_wb.json"))
        override suspend fun readCache(): String? = if (file().baseFile.exists()) file().openRead().bufferedReader().use { it.readText() } else null
        override suspend fun readBundle() = appContext.assets.open("wb/daily_wb.json").bufferedReader().use { it.readText() }
        override suspend fun readAliases() = appContext.assets.open("shipfit/zh_aliases.json").bufferedReader().use { it.readText() }
        override suspend fun writeCacheAtomically(text: String) {
            WbCacheFile(file().baseFile).writeAtomically(text)
        }
    }
    private val session = WbSession(storage)
    internal suspend fun loadSnapshot(): WbSnapshot = session.current ?: session.load()
    private fun snapshot(): WbSnapshot = session.current ?: runBlocking { loadSnapshot() }
    fun loadWbItems(): List<WbItem> = snapshot().catalog.items.map {
        WbItem(it.nameEn, it.nameZh, it.warbondPrice, it.standardPrice, it.currency, it.url, it.thumbnail)
    }
    fun generatedAt(): String? = snapshot().catalog.generatedAt.takeIf(String::isNotBlank)
    fun sourceLabel(): String = snapshot().source.label
    fun refreshFromRemote(): Boolean = runBlocking { refreshFromRemoteSuspending() }
    suspend fun refreshFromRemoteSuspending(): Boolean = refreshSnapshot().updated
    internal suspend fun refreshSnapshot(): WbRefreshResult {
        if (session.current == null) {
            try { session.load() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* A fresh anonymous fetch can recover unavailable local snapshots. */ }
        }
        return session.refresh { WbRemoteClient().fetchCatalogSuspending() }
    }
}
