package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.ClientSettings
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal typealias ToolServiceLevel = com.euedrc.bugsc.tools.ToolServiceLevel
internal typealias ToolStatusSnapshot = com.euedrc.bugsc.tools.ToolStatusSnapshot
internal typealias ToolStatusCodec = com.euedrc.bugsc.tools.ToolStatusCodec
internal enum class ToolStatusSource { FRESH, CACHE }
internal data class ToolStatusReading(val snapshot: ToolStatusSnapshot, val source: ToolStatusSource)

internal class ToolStatusRepository(
    private val settings: ClientSettings,
    private val fetch: suspend () -> String = {
        val response = platformGet(ServiceScope.NEWS, "https://status.robertsspaceindustries.com/index.xml")
        check(response.status in 200..299) { "服务状态请求失败" }
        response.body
    },
    private val now: () -> Long = ::currentEpochSeconds,
) {
    fun loadCache(): ToolStatusReading? = settings.read(KEY)?.let { ToolStatusReading(ToolStatusCodec.decode(it), ToolStatusSource.CACHE) }
    suspend fun refresh(): ToolStatusReading {
        val snapshot = ToolStatusCodec.parseFeed(fetch(), now())
        currentCoroutineContext().ensureActive()
        settings.write(KEY, ToolStatusCodec.encode(snapshot))
        currentCoroutineContext().ensureActive()
        return ToolStatusReading(snapshot, ToolStatusSource.FRESH)
    }
    private companion object { const val KEY = "tool_status_v1" }
}
