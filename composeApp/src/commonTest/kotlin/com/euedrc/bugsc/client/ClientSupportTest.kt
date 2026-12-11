package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.NewsContentBlock
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class ClientSupportTest {
    private class Memory : DiagnosticStorage {
        val files = mutableMapOf<String, String>()
        var failWrite = false
        override suspend fun read(day: String) = files[day]
        override suspend fun replace(day: String, text: String) {
            check(!failWrite)
            files[day] = text
        }
        override suspend fun prune(day: String) { files.keys.toList().filter { it != day }.forEach(files::remove) }
    }

    @Test fun legalNamesAreClosedAndCannotEscapeBundledDirectory() {
        assertEquals("privacy_policy.html", LegalDocument.PRIVACY.fileName)
        assertEquals(LegalDocument.AGREEMENT, LegalDocument.fromFile("user_agreement.html"))
        assertNull(LegalDocument.fromFile("../privacy_policy.html"))
        assertNull(LegalDocument.fromFile("https://example.org/"))
    }

    @Test fun completeLegalTextIsReadableWithoutExecutableContent() = runBlocking {
        val tail = "终止与联系".repeat(1000)
        val blocks = LegalDocument.PRIVACY.bodyBlocks("<head><title>隐藏标题</title><style>secretStyle</style></head><body><h1>SCMobiGlas 隐私政策</h1><h2>使用范围</h2><p>收集 &amp; 使用</p><script>secretScript</script><p>$tail</p></body>")
        assertEquals("使用范围", assertIs<NewsContentBlock.Heading>(blocks.first()).text)
        val text = blocks.filterIsInstance<NewsContentBlock.Text>().map { it.text }
        assertTrue(text.any { it == "收集 & 使用" })
        assertTrue(text.joinToString("\n").contains(tail))
        assertFalse(text.joinToString().contains("secret"))
        assertFalse(text.joinToString().contains("隐藏标题"))
    }

    @Test fun nextLocalDayRemovesOldEventsAndExportRetainsOnlyTypedFields() = runBlocking {
        val storage = Memory()
        var day = "2026-11-30"
        val journal = DiagnosticJournal(storage, { day })
        journal.record(DiagnosticEvent(ServiceScope.RSI, DiagnosticOutcome.FAILURE, DiagnosticCode.NETWORK))
        assertTrue(journal.export("iOS", "1.1.2", "public").contains("RSI\tFAILURE\tNETWORK"))
        day = "2026-12-01"
        val next = journal.export("iOS", "1.1.2", "public")
        assertFalse(next.contains("NETWORK"))
        assertFalse("2026-11-30" in storage.files)
        assertTrue(next.contains("2026-12-01"))
    }

    @Test fun untrustedStoredRowsAndMetadataCannotEnterExport() = runBlocking {
        val storage = Memory()
        storage.files["2026-11-30"] = """[{"scope":"RSI","outcome":"FAILURE","code":"NETWORK","body":"password=secret","url":"https://private.example/"},{"scope":"TOKEN=secret","outcome":"FAILURE","code":"NETWORK"}]"""
        val text = DiagnosticJournal(storage, { "2026-11-30" }).export("iOS", "1.1.2\npassword=secret", "public")
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("private.example"))
        assertFalse(text.contains("password"))
    }

    @Test fun boundedJournalKeepsLatestEventsAndReportsWriteFailure() = runBlocking {
        val storage = Memory()
        val journal = DiagnosticJournal(storage, { "2026-11-30" }, limit = 2)
        journal.record(DiagnosticEvent(ServiceScope.RSI, DiagnosticOutcome.SUCCESS, DiagnosticCode.HTTP))
        repeat(2) { journal.record(DiagnosticEvent(ServiceScope.SCM, DiagnosticOutcome.FAILURE, DiagnosticCode.TIMEOUT)) }
        assertFalse(journal.export("iOS", "1.1.2", "public").contains("RSI\tSUCCESS"))
        storage.failWrite = true
        assertFails { journal.record(DiagnosticEvent(ServiceScope.RSI, DiagnosticOutcome.FAILURE, DiagnosticCode.NETWORK)) }
        Unit
    }

    @Test fun accountStagesAndHttpCodesRemainUsefulWithoutRequestDetails() = runBlocking {
        val journal = DiagnosticJournal(Memory(), { "2026-11-30" })
        journal.record(DiagnosticEvent(ServiceScope.RSI, DiagnosticOutcome.FAILURE, DiagnosticCode.HTTP,
            DiagnosticStage.LOGIN, 401))
        journal.record(DiagnosticEvent(ServiceScope.RSI, DiagnosticOutcome.FAILURE, DiagnosticCode.HTTP,
            DiagnosticStage.INVENTORY, 503))
        val text = journal.export("iOS", "1.1.2", "public")
        assertTrue(text.contains("LOGIN\t401"))
        assertTrue(text.contains("INVENTORY\t503"))
        assertFails { DiagnosticEvent(ServiceScope.RSI, DiagnosticOutcome.FAILURE, DiagnosticCode.HTTP, DiagnosticStage.LOGIN, 999) }
        Unit
    }
}
