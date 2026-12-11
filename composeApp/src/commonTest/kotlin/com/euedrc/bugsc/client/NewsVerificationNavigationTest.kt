package com.euedrc.bugsc.client

import kotlin.test.Test
import kotlin.test.assertEquals

class NewsVerificationNavigationTest {
    @Test fun allowedSameDocumentActionLeavesLoadedStatusAlone() {
        val updates = mutableListOf<NewsVerificationStatus>()
        val navigation = NewsVerificationNavigation<Any>(updates::add)
        val document = Any()
        navigation.started(document)
        navigation.finished(document)
        // An allowed fragment action has no matching provisional start.
        navigation.decided(allow = true)
        assertEquals(listOf(NewsVerificationStatus.Loading, NewsVerificationStatus.Loaded), updates)
    }

    @Test fun onlyTheNewestProvisionalNavigationCanFinishOrFail() {
        val updates = mutableListOf<NewsVerificationStatus>()
        val navigation = NewsVerificationNavigation<Any>(updates::add)
        data class Load(val label: String)
        val first = Load("same destination")
        val next = Load("same destination")
        navigation.started(first)
        navigation.started(next)
        navigation.finished(first)
        navigation.failed(first, policyCancellation = false)
        assertEquals(NewsVerificationStatus.Loading, updates.last())
        navigation.finished(next)
        navigation.failed(next, policyCancellation = false)
        assertEquals(NewsVerificationStatus.Loaded, updates.last())
    }

    @Test fun policyCancellationKeepsBlockedAndTheNextRealFailureRemainsVisible() {
        val updates = mutableListOf<NewsVerificationStatus>()
        val navigation = NewsVerificationNavigation<Any>(updates::add)
        val denied = Any()
        navigation.started(denied)
        navigation.decided(allow = false)
        navigation.failed(denied, policyCancellation = true)
        assertEquals(NewsVerificationStatus.Blocked, updates.last())
        val next = Any()
        navigation.started(next)
        navigation.failed(next, policyCancellation = false)
        assertEquals(NewsVerificationStatus.Failed, updates.last())
    }
}
