package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.NewsFetchError
import com.euedrc.bugsc.news.NewsFetchException
import com.euedrc.bugsc.news.NewsPageInfo
import com.euedrc.bugsc.news.NewsProtocol
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NewsResponseTest {
    @Test fun ordinaryHtmlAndMalformedSuccessfulResponsesAreInvalid() {
        val maintenance = "<!DOCTYPE html><html><title>Scheduled maintenance</title></html>"
        assertEquals(NewsFetchError.InvalidResponse, errorFor(200, maintenance))
        assertEquals(NewsFetchError.InvalidResponse, errorFor(200, """{"total":0}"""))
    }

    @Test fun plainHttpDenialsRetainTheirStatus() {
        assertEquals(
            NewsFetchError.HttpStatus(403),
            errorFor(403, """<?xml version="1.0"?><Error><Code>AccessDenied</Code></Error>"""),
        )
        assertEquals(
            NewsFetchError.HttpStatus(403),
            errorFor(403, "<html><title>Forbidden</title></html>"),
        )
    }

    @Test fun cloudflareChallengeRequiresEvidenceInAnHtmlResponse() {
        val challenge = """
            <!DOCTYPE html>
            <html><head><title>Just a moment...</title></head>
            <body><script src="/cdn-cgi/challenge-platform/h/g/orchestrate/chl_page/v1"></script></body>
            </html>
        """.trimIndent()
        assertEquals(NewsFetchError.Verification, errorFor(403, challenge))
        assertEquals(NewsFetchError.Verification, errorFor(200, challenge))
        assertEquals(
            NewsPageInfo(0, 0),
            decodeNewsResponse(
                200,
                """{"total":0,"totalPages":0,"text":"/cdn-cgi/challenge-platform/"}""",
                NewsProtocol::parsePageInfo,
            ),
        )
    }

    @Test fun responseMarkerDistinguishesAChallengeFromOrdinaryMaintenance() {
        val maintenance = "<html><title>Service unavailable</title></html>"
        val challenge = assertFailsWith<NewsFetchException> {
            decodeNewsResponse(
                503,
                maintenance,
                NewsProtocol::parsePageInfo,
                newsVerificationRequired = true,
            )
        }
        assertEquals(NewsFetchError.Verification, challenge.error)
        assertEquals(NewsFetchError.HttpStatus(403), errorFor(403, maintenance))
        assertEquals(NewsFetchError.HttpStatus(503), errorFor(503, maintenance))
    }

    @Test fun responseMarkerTakesPrecedenceOverSuccessfulJson() {
        val json = """{"total":0,"totalPages":0,"text":"cf-mitigated: challenge"}"""
        assertEquals(NewsPageInfo(0, 0), decodeNewsResponse(200, json, NewsProtocol::parsePageInfo))
        val challenge = assertFailsWith<NewsFetchException> {
            decodeNewsResponse(200, json, NewsProtocol::parsePageInfo, newsVerificationRequired = true)
        }
        assertEquals(NewsFetchError.Verification, challenge.error)
    }

    private fun errorFor(status: Int, body: String): NewsFetchError =
        assertFailsWith<NewsFetchException> {
            decodeNewsResponse(status, body, NewsProtocol::parsePageInfo)
        }.error
}
