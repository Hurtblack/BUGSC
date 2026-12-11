package com.euedrc.bugsc.client

import com.euedrc.bugsc.agent.MobiGuideSettings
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
import kotlin.test.assertTrue

class GuideSessionOwnerTest {
    private class MemoryStore : GuideStore {
        var raw: String? = null
        var failRead = false
        var failWrite = false
        var writes = 0
        override suspend fun read(): String? { if (failRead) error("secret-store-message"); return raw }
        override suspend fun write(text: String) { if (failWrite) error("secret-store-message"); raw = text; writes++ }
    }
    private val answer = HttpResult(200, """{"choices":[{"message":{"content":"有据回答"}}]}""")

    @Test fun localToolsNeedNoApiKeyAndHistorySurvivesHostRecreation() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val store = MemoryStore()
        val owner = GuideSessionOwner(scope, store, request = { _, _ -> error("no model request") },
            tools = GuideLocalTools { name, term -> GuideToolResult("$name:$term", "本地打包数据") })
        owner.initialization.join()
        assertNotNull(owner.searchLocal("search_ship", "Avenger")).join()
        assertEquals("search_ship:Avenger", owner.messages.last().content)
        assertEquals("本地打包数据", owner.messages.last().source)
        owner.baseUrl = "https://models.example.test/v1"
        owner.model = "example-model"
        owner.apiKey = "process-secret-key"
        assertNotNull(owner.saveSettings()).join()
        assertFalse(store.raw.orEmpty().contains("process-secret-key"))
        val restored = GuideSessionOwner(scope, store, request = { _, _ -> answer })
        restored.initialization.join()
        assertEquals(owner.messages, restored.messages)
        assertEquals(owner.baseUrl, restored.baseUrl)
        assertEquals("example-model", restored.model)
        assertEquals("", restored.apiKey)
        scope.cancel()
    }

    @Test fun modelToolCallsUseActualLocalResultsAndPreserveToolCallIdentity() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val bodies = mutableListOf<String>()
        val calls = mutableListOf<Pair<String, String>>()
        val owner = GuideSessionOwner(scope, MemoryStore(), request = { _, body ->
            bodies += body
            if (bodies.size == 1) HttpResult(200, """{"choices":[{"message":{"content":null,"tool_calls":[{"id":"call-17","type":"function","function":{"name":"search_mining","arguments":"{\"term\":\"Iron\"}"}}]}}]}""") else answer
        }, tools = GuideLocalTools { name, term -> calls += name to term; GuideToolResult("真实矿物证据", "本地打包数据") })
        owner.initialization.join()
        owner.apiKey = "key"
        assertNotNull(owner.send("Iron 产地")).join()
        assertEquals(listOf("search_mining" to "Iron"), calls)
        assertEquals(2, bodies.size)
        assertTrue(bodies[1].contains("call-17"))
        assertTrue(bodies[1].contains("真实矿物证据"))
        assertTrue(owner.messages.any { it.source == "本地打包数据" && it.content.contains("真实矿物证据") })
        assertEquals("有据回答", owner.messages.last().content)
        scope.cancel()
    }

    @Test fun storageFailuresRemainRetryableAndNeverPublishServiceBodies() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val store = MemoryStore()
        val owner = GuideSessionOwner(scope, store, request = { _, _ -> HttpResult(503, "credential-and-raw-upstream-body") },
            tools = GuideLocalTools { _, _ -> error("credential-and-raw-upstream-body") })
        owner.initialization.join()
        owner.apiKey = "key"
        assertNotNull(owner.send("hello")).join()
        assertTrue(owner.error.orEmpty().contains("503"))
        assertFalse(owner.error.orEmpty().contains("credential"))
        val previous = store.raw
        store.failWrite = true
        owner.baseUrl = "https://changed.example.test"
        assertNotNull(owner.saveSettings()).join()
        assertEquals(previous, store.raw)
        assertTrue(owner.storageError != null)
        assertFalse(owner.storageError.orEmpty().contains("secret"))
        store.failWrite = false
        assertNotNull(owner.retryStorage()).join()
        assertEquals(null, owner.storageError)
        assertTrue(store.raw.orEmpty().contains("changed.example.test"))
        scope.cancel()
    }

    @Test fun unreadableHistoryIsNotOverwrittenByAnEmptyNewSession() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val store = MemoryStore().apply { failRead = true; raw = "unreadable-original" }
        val owner = GuideSessionOwner(scope, store)
        owner.initialization.join()
        owner.newConversation()?.join()
        owner.saveSettings()?.join()
        assertEquals(0, store.writes)
        assertEquals("unreadable-original", store.raw)
        assertTrue(owner.storageError != null)
        scope.cancel()
    }

    @Test fun lateCancelledModelReplyCannotReplaceANewerConversation() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val owner = GuideSessionOwner(scope, MemoryStore(), request = { _, _ ->
            started.complete(Unit)
            withContext(NonCancellable) { release.await() }
            answer
        })
        owner.initialization.join()
        owner.apiKey = "key"
        val pending = assertNotNull(owner.send("old question"))
        started.await()
        owner.cancel()
        assertNotNull(owner.newConversation()).join()
        release.complete(Unit)
        pending.join()
        assertTrue(owner.messages.isEmpty())
        assertFalse(owner.busy)
        assertEquals(null, owner.error)
        scope.cancel()
    }

    @Test fun newConversationAndRestorePreserveBothHistories() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val owner = GuideSessionOwner(scope, MemoryStore(), tools = GuideLocalTools { _, term -> GuideToolResult(term) })
        owner.initialization.join()
        assertNotNull(owner.searchLocal("search_blueprint", "first")).join()
        val first = owner.conversations.first().id
        assertNotNull(owner.newConversation()).join()
        assertNotNull(owner.searchLocal("search_mission", "second")).join()
        assertNotNull(owner.restore(first)).join()
        assertEquals("first", owner.messages.last().content)
        assertEquals(2, owner.conversations.size)
        scope.cancel()
    }

    @Test fun repeatedModelCallCannotRunAnUnboundedToolLoop() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        var requests = 0
        var tools = 0
        val owner = GuideSessionOwner(scope, MemoryStore(), request = { _, _ ->
            requests++
            HttpResult(200, """{"choices":[{"message":{"tool_calls":[{"id":"call-$requests","type":"function","function":{"name":"search_ship","arguments":"{\"term\":\"ship\"}"}}]}}]}""")
        }, tools = GuideLocalTools { _, _ -> tools++; GuideToolResult("本地命中") })
        owner.initialization.join()
        owner.apiKey = "key"
        assertNotNull(owner.send("ship")).join()
        assertTrue(requests <= 4)
        assertEquals(1, tools)
        assertFalse(owner.busy)
        assertTrue(owner.error != null)
        scope.cancel()
    }
}
