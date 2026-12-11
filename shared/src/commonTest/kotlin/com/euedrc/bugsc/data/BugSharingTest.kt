package com.euedrc.bugsc.data

import kotlin.io.encoding.Base64
import kotlin.test.*

class BugSharingTest {
    private class Settings : ClientSettings {
        val values = mutableMapOf<String, String>()
        var fail = false
        override fun read(key: String) = values[key]
        override fun write(key: String, value: String) { check(!fail); values[key] = value }
    }
    private fun bug(id: String = "user-1") = Bug(id, "中文 title", "summary", steps = listOf("step"))
    @Test fun legacyStorageRetainsInvalidHistoricalRecordsAndDefaults() {
        val legacy = """[{"id":"old","title":"","summary":"","updatedAt":3}]"""
        val stored = BugStorageCodec.decode(legacy).single()
        assertEquals("old", stored.id)
        assertEquals("medium", stored.severity)
        assertEquals(listOf("Any"), stored.hardware.gpuVendors)
        assertEquals(stored, BugStorageCodec.decode(BugStorageCodec.encode(listOf(stored))).single())
        assertFails { BugShareCodec.encode(stored, 1) }
    }
    @Test fun standardBase64EnvelopeIsCompatibleAndStrictlyValidated() {
        val code = BugShareCodec.encode(bug(), 10)
        val json = Base64.decode(code.removePrefix("BUG|")).decodeToString()
        assertTrue(json.contains("\"version\":1"))
        assertTrue(json.contains("\"type\":\"bug-share\""))
        assertFalse(code.contains('\n'))
        assertEquals(bug(), BugShareCodec.decode(code))
        assertFails { BugShareCodec.decode("BUG|%%%") }
        assertFails { BugShareCodec.decode("BUG|" + Base64.encode(json.replace("\"version\":1", "\"version\":2").encodeToByteArray())) }
        assertFails { BugShareCodec.decode("BUG|" + "A".repeat(BugShareCodec.MAX_CODE_LENGTH)) }
        assertFails { BugShareCodec.encode(bug().copy(hardware = Hardware(ramMinGB = -1)), 1) }
        assertFails { BugShareCodec.encode(bug().copy(steps = emptyList()), 1) }
        assertFails { BugShareCodec.encode(bug().copy(title = "x".repeat(201)), 1) }
    }
    @Test fun submissionParsesWhitespaceTagsAndRejectsBadCapacity() {
        fun build(capacity: String) = BugSubmission.build(" title ", " summary ", "", "", " one\n\n two ", "a,b，c d\te", "", "", "", capacity, "")
        val input = build("2")
        assertEquals(listOf("a", "b", "c", "d", "e"), input.typeTags)
        assertEquals(listOf("one", "two"), input.steps)
        assertEquals("medium", input.severity)
        assertEquals(2, input.hardware.vramMinGB)
        assertFails { build("-1") }
        assertFails { build("abc") }
    }
    @Test fun importPreviewCancelOverwriteConflictAndRestart() {
        val settings = Settings()
        val session = BugSession(SettingsBugStore(settings))
        val preview = session.previewImport(BugShareCodec.encode(bug(), 0))
        assertTrue(SettingsBugStore(settings).userBugs().isEmpty()) // preview/cancel is read-only
        val first = session.importBug(preview, 10)
        assertTrue(first.created)
        session.toggleFavorite(first.id)
        val overwrite = session.previewImport(BugShareCodec.encode(bug().copy(title = "changed"), 0))
        assertFails { session.importBug(overwrite, 11) }
        assertEquals("中文 title", session.bugs.first { it.id == "user-1" }.title)
        assertFalse(session.importBug(overwrite, 12, true).created)
        assertTrue(first.id in session.favorites)
        assertTrue(first.id in BugSession(SettingsBugStore(settings)).favorites)
        assertEquals(12, BugSession(SettingsBugStore(settings)).bugs.first { it.id == "user-1" }.updatedAt)
        val builtIn = SAMPLE_BUGS.first()
        val conflict = session.previewImport(BugShareCodec.encode(builtIn, 0))
        val imported = session.importBug(conflict, 20)
        assertTrue(imported.created)
        assertNotEquals(builtIn.id, imported.id)
        val second = session.importBug(conflict, 20)
        assertNotEquals(imported.id, second.id)
        assertEquals(builtIn, session.bugs.first { it.id == builtIn.id })
    }
    @Test fun failedWritePreservesStateAndRepeatedCreationHasUniqueIds() {
        val settings = Settings()
        val session = BugSession(SettingsBugStore(settings))
        val first = session.createLocalBug(bug(), 1)
        val second = session.createLocalBug(bug(), 1)
        assertNotEquals(first.id, second.id)
        val before = session.bugs
        val stored = settings.values.toMap()
        settings.fail = true
        assertFails { session.createLocalBug(bug(), 2) }
        assertFails { session.importBug(session.previewImport(BugShareCodec.encode(bug(), 0)), 3) }
        assertEquals(before, session.bugs)
        assertEquals(stored, settings.values)
        assertEquals(before.map { if (it.source == "user") it.copy(createdAt = 0) else it }, BugSession(SettingsBugStore(settings)).bugs)
    }
    @Test fun shareRejectsWrongTypesInsteadOfCoercingLegacyDefaults() {
        fun code(fields: String) = "BUG|" + Base64.encode(
            ("""{"version":1,"type":"bug-share","bug":{"id":"x","title":"t","summary":"s","steps":["step"]""" + fields + "}}").encodeToByteArray())
        for (fields in listOf(
            ",\"hardware\":{\"ramMinGB\":\"garbage\"}",
            ",\"hardware\":{\"ramMinGB\":2147483648}",
            ",\"hardware\":{\"ramMinGB\":1.5}",
            ",\"steps\":[2]", ",\"id\":5", ",\"title\":false",
            ",\"hardware\":null", ",\"severity\":2")) {
            val failure = assertFailsWith<IllegalArgumentException> { BugShareCodec.decode(code(fields)) }
            assertEquals("分享码内容无效", failure.message)
        }
        assertEquals("medium", BugShareCodec.decode(code("")).severity)
    }
    @Test fun stalePreviewAndHistoricalBuiltInCollisionCannotOverwriteCatalog() {
        val settings = Settings()
        val store = SettingsBugStore(settings)
        val session = BugSession(store)
        val code = BugShareCodec.encode(bug(), 0)
        val stale = session.previewImport(code)
        session.importBug(stale, 1)
        assertFails { session.importBug(stale, 2, true) }
        val builtIn = SAMPLE_BUGS.first()
        store.saveUserBugs(listOf(bug(builtIn.id)))
        session.reload()
        val preview = session.previewImport(BugShareCodec.encode(builtIn, 0))
        val result = session.importBug(preview, 3, true)
        assertNotEquals(builtIn.id, result.id)
        assertEquals(builtIn, session.bugs.first { it.id == builtIn.id })
        assertEquals(2, store.userBugs().size)
    }
    @Test fun legacyNullOptionalsArePreservedWithDefaults() {
        val record = BugStorageCodec.decode("""[{"id":"old","title":"","summary":"","hardware":null,"steps":null,"typeTags":null}]""").single()
        assertEquals(Hardware(), record.hardware)
        assertTrue(record.steps.isEmpty())
    }

    @Test fun shareRejectsBlankRequiredFieldsAndAcceptsExactTitleBoundary() {
        val valid = bug().copy(title = "字".repeat(200))
        assertEquals(valid, BugShareCodec.decode(BugShareCodec.encode(valid, 1)))
        fun code(fields: String) = "BUG|" + Base64.encode(
            ("""{"version":1,"type":"bug-share","bug":{"id":"x","title":"t","summary":"s","steps":["one"]""" + fields + "}}").encodeToByteArray())
        for (fields in listOf(
            ",\"id\":\" \"", ",\"title\":\" \"", ",\"summary\":\" \"",
            ",\"steps\":[]", ",\"steps\":[\" \"]")) {
            assertFailsWith<IllegalArgumentException> { BugShareCodec.decode(code(fields)) }
        }
        assertFailsWith<IllegalArgumentException> { BugShareCodec.decode("BUG|/w==") }
    }

}
