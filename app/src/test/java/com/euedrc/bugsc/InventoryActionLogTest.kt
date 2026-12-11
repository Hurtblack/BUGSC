package com.euedrc.bugsc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryActionLogTest {

    private class MemoryStore(var value: String? = null) : InventoryActionLogStore {
        override fun read(): String? = value
        override fun write(value: String?) { this.value = value }
    }

    @Test
    fun appendKeepsNewestFirstAndSurvivesReload() {
        val store = MemoryStore()
        val log = InventoryActionLog(store)
        log.append("融解", "Aurora MR", "111", "成功", nowMillis = 1_000)
        log.append("赠送", "Avenger Titan", "222", "失败", nowMillis = 2_000)
        val entries = log.entries()
        assertEquals(2, entries.size)
        assertEquals("赠送", entries.first().action)
        assertEquals("融解", entries.last().action)
        assertEquals(entries, InventoryActionLog(store).entries())
    }

    @Test
    fun logIsBounded() {
        val store = MemoryStore()
        val log = InventoryActionLog(store)
        repeat(InventoryActionLogCodec.MAX_ENTRIES + 20) { index ->
            log.append("同步", "物品 $index", "$index", "成功", nowMillis = index.toLong())
        }
        assertEquals(InventoryActionLogCodec.MAX_ENTRIES, log.entries().size)
    }

    @Test
    fun recipientAddressIsNeverKept() {
        val store = MemoryStore()
        val log = InventoryActionLog(store)
        log.append("赠送", "Aurora MR", "111", "已提交至 friend@example.com", nowMillis = 1_000)
        val raw = store.value.orEmpty()
        assertFalse(raw.contains("friend@example.com"))
        assertTrue(log.entries().first().outcome.contains("[已隐藏]"))
    }

    @Test
    fun clearRemovesEverything() {
        val store = MemoryStore()
        val log = InventoryActionLog(store)
        log.append("融解", "Aurora MR", "111", "成功", nowMillis = 1_000)
        log.clear()
        assertTrue(log.entries().isEmpty())
    }

    @Test
    fun malformedStorageReadsAsEmpty() {
        assertTrue(InventoryActionLogCodec.decode("not json").isEmpty())
        assertTrue(InventoryActionLogCodec.decode("").isEmpty())
    }
}
