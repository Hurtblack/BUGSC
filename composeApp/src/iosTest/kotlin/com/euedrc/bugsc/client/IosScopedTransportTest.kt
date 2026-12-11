@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.toKString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSCondition
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSinceNow
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import platform.posix.getenv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosScopedTransportTest {
    private val base: String get() = checkNotNull(getenv("SC_TRANSPORT_FIXTURE_BASE")?.toKString()) {
        "Start the loopback HTTP fixture and set SC_TRANSPORT_FIXTURE_BASE for the Simulator test process."
    }.also { require(it.matches(Regex("http://127\\.0\\.0\\.1:[0-9]+"))) }

    private suspend fun get(path: String, scope: ServiceScope = ServiceScope.RSI, cap: Int = 1024, timeout: Long = 5000) =
        platformExecute(TransportRequest(scope, "GET", base + path), TransportLimits(cap, timeout, allowLoopbackHttp = true))

    @Test
    fun realSessionSeparatesCookiesAndRefusesRedirects() = runBlocking {
        for (scope in ServiceScope.entries) {
            platformClearScope(scope)
            assertEquals(200, get("/set?" + scope.name, scope).status)
        }
        for (scope in ServiceScope.entries) {
            val sent = get("/account", scope).body.decodeToString()
            if (scope.usesCookies) assertTrue(scope.name in sent) else assertEquals("none", sent)
            assertEquals(if (scope.usesCookies) scope.name else null, platformSessionCookies(scope, base + "/account")["scope"])
            assertFalse("scope" in platformSessionCookies(scope, base + "/other"))
            assertEquals(if (scope.usesCookies) scope.name else null, platformSessionCookies(scope, base + "/account/child")["scope"])
            assertFalse("scope" in platformSessionCookies(scope, base + "/accounting"))
            assertEquals("none", get("/accounting", scope).body.decodeToString())
            if (scope.usesCookies) assertTrue(scope.name in get("/account/child", scope).body.decodeToString())
        }
        platformClearScope(ServiceScope.RSI)
        assertEquals("none", get("/account").body.decodeToString())
        assertTrue("SCM" in get("/account", ServiceScope.SCM).body.decodeToString())
        assertEquals(302, get("/redirect").status)
        val before = counter("/target-count")
        assertEquals(302, get("/redirect-cross").status)
        assertEquals(before, counter("/target-count"))
        assertEquals(TransportFailure.TOO_LARGE, assertFailsWith<TransportException> { get("/chunks", cap = 32) }.failure)
    }

    @Test
    fun challengeResponseMarkerIsScopedToNewsAndPreservedAsText() = runBlocking {
        val challengePath = "/news-challenge"
        val challengeUrl = base + challengePath
        val maintenance = "<html><title>Service unavailable</title></html>"
        platformClearScope(ServiceScope.NEWS)
        val news = get(challengePath, ServiceScope.NEWS)
        assertTrue(news.newsVerificationRequired)
        assertTrue(platformSessionCookies(ServiceScope.NEWS, challengeUrl).isEmpty())
        for (scope in ServiceScope.entries.filter { it != ServiceScope.NEWS }) {
            assertFalse(get(challengePath, scope).newsVerificationRequired, scope.name)
        }
        val text = platformGet(ServiceScope.NEWS, challengeUrl)
        assertTrue(text.newsVerificationRequired)
        assertEquals(503, text.status)
        assertEquals(maintenance, text.body)
        for (path in listOf("/news-ordinary-503", "/news-unrelated-marker")) {
            val response = get(path, ServiceScope.NEWS)
            assertFalse(response.newsVerificationRequired, path)
            assertEquals(503, response.status)
            assertEquals(maintenance, response.body.decodeToString())
        }
        assertEquals("none", get("/account", ServiceScope.NEWS).body.decodeToString())
    }

    private suspend fun counter(path: String) = get(path, ServiceScope.NEWS).body.decodeToString().trim().toInt()

    @Test
    fun deadlineOuterCancellationAndResetDisconnectRealSocket() = runBlocking {
        for (mode in listOf("deadline", "parent", "clear")) {
            val before = counter("/disconnect-count")
            val started = counter("/slow-start-count")
            val call = async {
                runCatching {
                    if (mode == "parent") withTimeout(1200) { get("/slow", cap = 200000) }
                    else get("/slow", cap = 200000, timeout = if (mode == "deadline") 1200 else 5000)
                }
            }
            withTimeout(3000) { while (counter("/slow-start-count") <= started) delay(30) }
            if (mode == "clear") platformClearScope(ServiceScope.RSI)
            val error = call.await().exceptionOrNull()
            when (mode) {
                "clear" -> assertTrue(error is CancellationException)
                "parent" -> assertTrue(error is TimeoutCancellationException)
                else -> assertEquals(TransportFailure.TIMEOUT, (error as TransportException).failure)
            }
            withTimeout(3000) { while (counter("/disconnect-count") <= before) delay(30) }
        }
    }

    @Test
    fun resetDuringPreparationPreventsNetworkDispatch() = runBlocking {
        val before = counter("/target-count")
        val result = runCatching {
            platformExecute(
                TransportRequest(ServiceScope.RSI, "GET", base + "/target", headersResettingRsi()),
                TransportLimits(allowLoopbackHttp = true),
            )
        }
        assertEquals(before, counter("/target-count"))
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    @Test
    fun bothPostWrappersBindBeforeHeaderPreparation() = runBlocking {
        val before = counter("/target-count")
        val errors = callPostWhileResetting(base + "/target")
        assertEquals(before, counter("/target-count"))
        assertTrue(errors.all { it is CancellationException })
    }

    @Test
    fun unconfinedResponseCanWaitForConcurrentClear() = runBlocking {
        val condition = NSCondition()
        var cleared = false
        val finishedInline = withContext(Dispatchers.Unconfined) {
            assertEquals(200, get("/account").status)
            condition.lock()
            val worker = CoroutineScope(Dispatchers.Default).launch {
                platformClearScope(ServiceScope.RSI)
                condition.lock()
                cleared = true
                condition.signal()
                condition.unlock()
            }
            val deadline = NSDate.dateWithTimeIntervalSinceNow(1.5)
            while (!cleared && condition.waitUntilDate(deadline)) { }
            val beforeReturn = cleared
            condition.unlock()
            withTimeout(3000) { worker.join() }
            beforeReturn
        }
        assertTrue(finishedInline, "Continuation blocked clearing the session on another thread")
    }
}
