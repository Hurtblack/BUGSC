package com.euedrc.bugsc.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ApplicationGuideTest {
    @Test fun obsoleteHostDisposalCannotReplaceTheLatestSavedReadingPosition() = runBlocking {
        val application = CoroutineScope(coroutineContext + SupervisorJob())
        val registry = GuideOwnerRegistry(application) { scope -> GuideSessionOwner(scope, object : GuideStore {
            override suspend fun read(): String? = null
            override suspend fun write(text: String) {}
        }) }
        try {
            val owner = registry.forHost()
            owner.initialization.join()
            val pageA = owner.enterPage()
            val pageB = owner.enterPage()
            owner.leavePage(pageB, 19, 78)
            owner.leavePage(pageA, 2, 4)
            val restored = registry.forHost()
            assertSame(owner, restored)
            val pageC = restored.enterPage()
            assertEquals(19, restored.messageScrollIndex)
            assertEquals(78, restored.messageScrollOffset)
            restored.leavePage(pageC)
        } finally { application.cancel() }
    }

    @Test fun recreatedHostRetainsTheOwnerAndAnOldPhysicalWriteCannotWinLast() = runBlocking {
        val application = CoroutineScope(coroutineContext + SupervisorJob())
        val oldHost = CoroutineScope(coroutineContext + SupervisorJob())
        val firstWriteStarted = CompletableDeferred<Unit>()
        val releaseFirstWrite = CompletableDeferred<Unit>()
        var raw: String? = null
        var writes = 0
        val store = object : GuideStore {
            override suspend fun read(): String? = raw
            override suspend fun write(text: String) {
                writes++
                if (writes == 1) {
                    firstWriteStarted.complete(Unit)
                    releaseFirstWrite.await()
                }
                raw = text
            }
        }
        var factories = 0
        val registry = GuideOwnerRegistry(application) { scope ->
            factories++
            GuideSessionOwner(scope, store, tools = GuideLocalTools { _, term -> GuideToolResult(term) })
        }
        try {
        val first = registry.forHost()
        first.initialization.join()
        val oldPage = first.enterPage()
        first.apiKey = "process-only"
        val oldRound = assertNotNull(first.searchLocal("search_ship", "old question"))
        firstWriteStarted.await()
        first.leavePage(oldPage)
        oldHost.cancel()
        val recreated = registry.forHost()
        assertSame(first, recreated)
        assertEquals(1, factories)
        assertEquals("process-only", recreated.apiKey)
        val newPage = recreated.enterPage()
        val newConversation = assertNotNull(recreated.newConversation())
        yield()
        assertFalse(newConversation.isCompleted)
        releaseFirstWrite.complete(Unit)
        oldRound.join()
        newConversation.join()
        assertNotNull(recreated.searchLocal("search_ship", "new question")).join()
        val finalHistory = GuideHistoryCodec.decode(assertNotNull(raw))
        assertEquals(recreated.activeConversationId, finalHistory.activeId)
        assertEquals("new question", finalHistory.conversations.first().messages.last().content)
        assertFalse(finalHistory.conversations.first().messages.any { it.content == "old question" })
        recreated.leavePage(newPage)
        } finally {
            releaseFirstWrite.complete(Unit)
            oldHost.cancel()
            application.cancel()
        }
    }

    @Test fun leavingThePageCancelsPendingToolsButRetainsConversationAndDraftConfiguration() = runBlocking {
        val application = CoroutineScope(coroutineContext + SupervisorJob())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val store = object : GuideStore {
            override suspend fun read(): String? = null
            override suspend fun write(text: String) {}
        }
        val registry = GuideOwnerRegistry(application) { scope -> GuideSessionOwner(scope, store, tools = GuideLocalTools { _, _ ->
            started.complete(Unit)
            withContext(NonCancellable) { release.await() }
            GuideToolResult("obsolete result")
        }) }
        try {
        val owner = registry.forHost()
        owner.initialization.join()
        val page = owner.enterPage()
        val pending = assertNotNull(owner.searchLocal("search_ship", "Avenger"))
        started.await()
        owner.apiKey = "key"
        owner.baseUrl = "https://draft.example.test"
        owner.model = "draft-model"
        owner.input = "unsent draft"
        owner.leavePage(page)
        assertFalse(owner.busy)
        release.complete(Unit)
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(listOf("Avenger"), owner.messages.map { it.content })
        assertEquals("key", owner.apiKey)
        assertEquals("https://draft.example.test", owner.baseUrl)
        assertEquals("draft-model", owner.model)
        assertEquals("unsent draft", owner.input)
        } finally { release.complete(Unit); application.cancel() }
    }

    @Test fun disposingAnOldHostCannotCancelTheNewPageRequest() = runBlocking {
        val application = CoroutineScope(coroutineContext + SupervisorJob())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val owner = GuideSessionOwner(application, object : GuideStore {
            override suspend fun read(): String? = null
            override suspend fun write(text: String) {}
        }, request = { _, _ -> started.complete(Unit); release.await(); HttpResult(200, """{"choices":[{"message":{"content":"new response"}}]}""") })
        try {
        owner.initialization.join()
        val oldPage = owner.enterPage()
        val newPage = owner.enterPage()
        owner.apiKey = "key"
        val pending = assertNotNull(owner.send("new question"))
        started.await()
        owner.leavePage(oldPage)
        assertTrue(owner.busy)
        assertFalse(pending.isCancelled)
        release.complete(Unit)
        pending.join()
        assertEquals("new response", owner.messages.last().content)
        owner.leavePage(newPage)
        } finally { release.complete(Unit); application.cancel() }
    }

    @Test fun replacingThePageInvalidatesTheOldRoundBeforeItsLateDisposal() = runBlocking {
        val application = CoroutineScope(coroutineContext + SupervisorJob())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var requests = 0
        val owner = GuideSessionOwner(application, object : GuideStore {
            override suspend fun read(): String? = null
            override suspend fun write(text: String) {}
        }, request = { _, _ ->
            requests++
            if (requests == 1) {
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
                HttpResult(200, """{"choices":[{"message":{"content":"obsolete response"}}]}""")
            } else HttpResult(200, """{"choices":[{"message":{"content":"new response"}}]}""")
        })
        try {
            owner.initialization.join()
            val oldPage = owner.enterPage()
            owner.apiKey = "key"
            val oldRound = assertNotNull(owner.send("old question"))
            started.await()
            val newPage = owner.enterPage()
            assertTrue(oldRound.isCancelled)
            assertNotNull(owner.send("new question")).join()
            owner.leavePage(oldPage)
            release.complete(Unit)
            oldRound.join()
            assertEquals("new response", owner.messages.last().content)
            assertFalse(owner.messages.any { it.content == "obsolete response" })
            owner.leavePage(newPage)
        } finally { release.complete(Unit); application.cancel() }
    }
}
