package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.ClientSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RecentSearchStoreTest {
    private class MemorySettings : ClientSettings {
        var value: String? = null
        var failWrite = false
        override fun read(key: String) = value
        override fun write(key: String, value: String) { if (failWrite) error("write"); this.value = value }
    }
    @Test fun historyTrimsDeduplicatesAndPersistsEightEntries() {
        val settings = MemorySettings()
        val store = RecentSearchStore(settings)
        store.remember(" Polaris ")
        store.remember("polaris")
        assertEquals(listOf("polaris"), RecentSearchStore(settings).load())
        for (number in 1..10) store.remember("ship$number")
        assertEquals((10 downTo 3).map { "ship$it" }, RecentSearchStore(settings).load())
        store.remember(" ")
        assertEquals(8, store.load().size)
    }
    @Test fun clearAndFailedSaveDoNotInventPersistedSuccess() {
        val settings = MemorySettings()
        val store = RecentSearchStore(settings)
        store.remember("Polaris")
        settings.failWrite = true
        assertFailsWith<IllegalStateException> { store.remember("Zeus") }
        assertEquals(listOf("Polaris"), store.load())
        assertFailsWith<IllegalStateException> { store.clear() }
        settings.failWrite = false
        store.clear()
        assertEquals(emptyList(), RecentSearchStore(settings).load())
    }
    @Test fun malformedHistoryRemainsAnExplicitReadFailure() {
        val settings = MemorySettings().apply { value = "{broken" }
        assertFailsWith<Exception> { RecentSearchStore(settings).load() }
        assertEquals("{broken", settings.value)
    }
}
