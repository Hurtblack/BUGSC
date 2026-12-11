@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)

package com.euedrc.bugsc.client

import androidx.compose.runtime.staticCompositionLocalOf
import com.euedrc.bugsc.wikelo.WikeloCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import scmobiglas.composeapp.generated.resources.Res

internal val LocalWikeloCatalogLoader = staticCompositionLocalOf<WikeloCatalogLoader> {
    error("Wikelo catalog loader is missing")
}

internal class WikeloCatalogLoader(
    private val read: suspend (String) -> String = { name ->
        Res.readBytes("files/wikelo/$name").decodeToString(throwOnInvalidSequence = true)
    },
) {
    private val mutex = Mutex()
    private var cached: WikeloCatalog? = null

    suspend fun load(): WikeloCatalog = mutex.withLock {
        cached?.let { return@withLock it }
        val catalog = withContext(Dispatchers.Default) {
            WikeloCatalog.parse(read("banu_trades.json"), read("banu_materials.json"))
        }
        currentCoroutineContext().ensureActive()
        catalog.also { cached = it }
    }
}
