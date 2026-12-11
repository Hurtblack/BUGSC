package com.euedrc.bugsc.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewsVerificationPolicyTest {
    @Test fun productionAcceptsOnlyItsHttpsOriginAcrossPathsAndParameters() {
        val policy = NewsVerificationPolicy.production()
        assertEquals("https://news.citizenwiki.cn/", policy.initialUrl)

        for (url in listOf(
            policy.initialUrl,
            "https://news.citizenwiki.cn:443/challenge",
            "HTTPS://NEWS.CITIZENWIKI.CN:443/check%2Fstep?q=a&q=b#visible",
            "https://news.citizenwiki.cn/next?continue=https%3A%2F%2Fexample.test#part",
        )) {
            assertTrue(policy.allowsTopLevel(url), url)
        }
    }

    @Test fun productionRejectsOtherOriginsAndAmbiguousTargets() {
        val policy = NewsVerificationPolicy.production()
        for (url in listOf(
            "http://news.citizenwiki.cn/",
            "http://news.citizenwiki.cn:443/",
            "https://news.citizenwiki.cn:80/",
            "https://news.citizenwiki.cn:444/",
            "https://news.citizenwiki.cn:4294967739/",
            "https://news.citizenwiki.cn:invalid/",
            "https://news.citizenwiki.cn.evil.test/",
            "https://fake-news.citizenwiki.cn/",
            "https://news.citizenwiki.cn./",
            "https://%6eews.citizenwiki.cn/",
            "https://elsewhere.test/news.citizenwiki.cn/",
            "https://news.citizenwiki.cn@evil.test/",
            "https://someone@news.citizenwiki.cn/",
            "https://someone:secret@news.citizenwiki.cn/",
            "https://@news.citizenwiki.cn/",
            "https://:secret@news.citizenwiki.cn/",
            "//news.citizenwiki.cn/",
            "https:/news.citizenwiki.cn/",
            "/relative",
            " news.citizenwiki.cn",
            " https://news.citizenwiki.cn/",
            "https://news.citizenwiki.cn/path with spaces",
            "https://news.citizenwiki.cn/\u0000",
            "https://news.citizenwiki.cn/\n",
            "https://news.citizenwiki.cn/\u00a0",
            "https://news.citizenwiki.cn\\@evil.test/",
            "https://news.citizenwiki.cn/path\\part",
            "javascript:alert(1)",
            "file://news.citizenwiki.cn/",
            "data:text/html,hello",
            "http://127.0.0.1:8765/",
        )) {
            assertFalse(policy.allowsTopLevel(url), url)
        }
    }

    @Test fun acceptanceIsRestrictedToOneExplicitLoopbackOrigin() {
        val policy = NewsVerificationPolicy.loopbackForAcceptance(8765)
        assertEquals("http://127.0.0.1:8765/__codex_news_verification/start", policy.initialUrl)
        assertTrue(policy.allowsTopLevel(policy.initialUrl))
        assertTrue(policy.allowsTopLevel("HTTP://127.0.0.1:8765/other?step=2#verify"))

        for (url in listOf(
            "http://127.0.0.1/",
            "http://127.0.0.1:8766/",
            "https://127.0.0.1:8765/",
            "http://localhost:8765/",
            "http://[::1]:8765/",
            "http://127.0.0.2:8765/",
            "http://127.1:8765/",
            "http://2130706433:8765/",
            "http://127.0.0.1.evil.test:8765/",
            "http://@127.0.0.1:8765/",
            "https://news.citizenwiki.cn/",
        )) {
            assertFalse(policy.allowsTopLevel(url), url)
        }

        val port80 = NewsVerificationPolicy.loopbackForAcceptance(80)
        assertTrue(port80.allowsTopLevel("http://127.0.0.1:80/path"))
        assertFalse(port80.allowsTopLevel("http://127.0.0.1/path"))
    }

    @Test fun acceptanceRequiresAValidPortIncludingBothBounds() {
        for (port in listOf(1, 65535)) {
            val policy = NewsVerificationPolicy.loopbackForAcceptance(port)
            assertTrue(policy.allowsTopLevel(policy.initialUrl))
        }
        for (port in listOf(Int.MIN_VALUE, -1, 0, 65536, Int.MAX_VALUE)) {
            assertFailsWith<IllegalArgumentException> { NewsVerificationPolicy.loopbackForAcceptance(port) }
        }
    }
}
