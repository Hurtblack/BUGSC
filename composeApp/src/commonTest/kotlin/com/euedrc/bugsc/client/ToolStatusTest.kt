package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.ClientSettings
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToolStatusTest {
    private val active = """<rss><channel><title>RSI Status</title><item><title>Persistent Universe outage</title><description>Joining shards unavailable</description></item><item><title>Platform degradation</title><description>Website errors</description></item><item><title>[Resolved] Old issue</title></item><item><title>Arena Commander outage</title></item></channel></rss>"""
    private class MemorySettings : ClientSettings {
        var raw: String? = null
        override fun read(key: String) = raw
        override fun write(key: String, value: String) { raw = value }
    }
    @Test fun activeIncidentsStopAtResolvedBoundary() {
        val snapshot = ToolStatusCodec.parseFeed(active, 100)
        assertEquals(ToolServiceLevel.DEGRADED, snapshot.platform)
        assertEquals(ToolServiceLevel.OUTAGE, snapshot.persistentUniverse)
        assertEquals(ToolServiceLevel.OPERATIONAL, snapshot.arenaCommander)
        assertEquals(snapshot, ToolStatusCodec.decode(ToolStatusCodec.encode(snapshot)))
    }
    @Test fun invalidResponseDoesNotBecomeHealthyStatus() {
        for (raw in listOf("", "<html>Access Denied</html>", "<rss></rss>", "{\"status\":\"ok\"}")) {
            assertFailsWith<Exception> { ToolStatusCodec.parseFeed(raw, 100) }
        }
    }
    @Test fun realRssShapeSupportsSelfClosedAtomLinkAndCdata() {
        val rss = """<?xml version="1.0"?><rss xmlns:atom="http://www.w3.org/2005/Atom"><channel><title>RSI Status</title><atom:link href="https://status.robertsspaceindustries.com/index.xml" rel="self"/><item><title><![CDATA[Platform degraded]]></title><description><![CDATA[Website unavailable &amp; launcher offline]]></description></item></channel></rss>"""
        assertEquals(ToolServiceLevel.OUTAGE, ToolStatusCodec.parseFeed(rss, 100).platform)
    }
    @Test fun failurePreservesSavedSnapshotAndReportsCacheSource() = runBlocking {
        val settings = MemorySettings()
        val first = ToolStatusRepository(settings, { active }, { 100 })
        val fresh = first.refresh()
        assertEquals(ToolStatusSource.FRESH, fresh.source)
        val next = ToolStatusRepository(settings, { error("offline") }, { 200 })
        val cache = next.loadCache()
        assertEquals(ToolStatusSource.CACHE, cache?.source)
        assertEquals(fresh.snapshot, cache?.snapshot)
        assertFailsWith<IllegalStateException> { next.refresh() }
        assertEquals(cache, next.loadCache())
    }
    @Test fun missingAndCorruptCacheRemainDistinct() {
        val settings = MemorySettings()
        val repository = ToolStatusRepository(settings, { active }, { 100 })
        assertNull(repository.loadCache())
        settings.raw = "{broken"
        assertFailsWith<Exception> { repository.loadCache() }
        assertTrue(settings.raw!!.contains("broken"))
    }
}
