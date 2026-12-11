package com.euedrc.bugsc.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GuideHistoryTest {
    @Test fun boundedRetentionKeepsTheActiveSessionAndNewestMessages() {
        val sessions = (0..12).map { n -> GuideConversation("id-$n", "会话$n", (0..45).map { GuideMessage("user", "消息$it") }) }
        val encoded = GuideHistoryCodec.encode(GuideHistory("id-12", sessions))
        val restored = GuideHistoryCodec.decode(encoded)
        assertEquals(10, restored.conversations.size)
        assertEquals("id-12", restored.conversations.first().id)
        assertEquals(40, restored.conversations.first().messages.size)
        assertEquals("消息45", restored.conversations.first().messages.last().content)
        assertFalse(encoded.contains("apiKey"))
    }

    @Test fun utf8BudgetBoundsStoredConversationsWithoutCuttingIndividualMessages() {
        val content = "矿".repeat(16_000)
        val sessions = (0..9).map { n -> GuideConversation("id-$n", "会话$n", (0..39).map { GuideMessage("assistant", content) }) }
        val encoded = GuideHistoryCodec.encode(GuideHistory("id-9", sessions))
        assertTrue(encoded.encodeToByteArray().size <= GUIDE_HISTORY_MAX_BYTES)
        val restored = GuideHistoryCodec.decode(encoded)
        assertEquals("id-9", restored.activeId)
        assertTrue(restored.conversations.first().messages.all { it.content == content })
    }

    @Test fun malformedFieldsAndOversizedHistoryFailInsteadOfSilentlyDiscardingMessages() {
        val valid = GuideHistoryCodec.encode(GuideHistory("id", listOf(GuideConversation("id", "会话", listOf(GuideMessage("user", "问题"))))))
        for (raw in listOf(valid.replace("\"version\":1", "\"version\":2"), valid.replace("\"role\":\"user\"", "\"role\":12"), valid.replace("\"content\":\"问题\"", "\"content\":null"), "x".repeat(GUIDE_HISTORY_MAX_BYTES + 1))) {
            assertFails { GuideHistoryCodec.decode(raw) }
        }
    }

    @Test fun boundedReaderRejectsOversizedAndInvalidUtf8Files() {
        fun read(bytes: ByteArray): String {
            var offset = 0
            return readGuideHistory { buffer, start, count ->
                val size = minOf(count, bytes.size - offset)
                if (size == 0) -1 else { bytes.copyInto(buffer, start, offset, offset + size); offset += size; size }
            }
        }
        assertEquals("历史", read("历史".encodeToByteArray()))
        assertFails { read(ByteArray(GUIDE_HISTORY_MAX_BYTES + 1)) }
        assertFails { read(byteArrayOf(0xc3.toByte(), 0x28)) }
    }
}
