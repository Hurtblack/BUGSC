package com.euedrc.bugsc.auth

import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RsiAssetActionsTest {
    private val item = RsiHangarItem("opaque-42", "Fixture Ship", 12345, "Gift pending", "LTI", 1, true, true, false)

    @Test fun requestsRetainTheEstablishedAndroidOfficialEndpointsAndBodies() {
        val reclaim = RsiAssetProtocol.request(RsiAssetAction.Reclaim("opaque-42", "fixture-password"))
        assertEquals("https://robertsspaceindustries.com/api/account/reclaimPledge", reclaim.url)
        assertEquals("fixture-password", Json.parseToJsonElement(reclaim.body).jsonObject["current_password"]?.jsonPrimitive?.content)
        val gift = RsiAssetProtocol.request(RsiAssetAction.Gift("opaque-42", "fixture-password", "target@example.test", "收件人"))
        val body = Json.parseToJsonElement(gift.body).jsonObject
        assertEquals("opaque-42", body["pledge_id"]?.jsonPrimitive?.content)
        assertEquals("target@example.test", body["email"]?.jsonPrimitive?.content)
        assertEquals("收件人", body["name"]?.jsonPrimitive?.content)
        assertEquals("https://robertsspaceindustries.com/api/account/giftPledge", gift.url)
        val cancel = RsiAssetProtocol.request(RsiAssetAction.CancelGift("opaque-42"))
        assertEquals("https://robertsspaceindustries.com/api/account/cancelGift", cancel.url)
        assertEquals(setOf("pledge_id"), Json.parseToJsonElement(cancel.body).jsonObject.keys)
        assertFalse(reclaim.toString().contains("fixture-password"))
        assertFalse(RsiAssetAction.Gift("opaque-42", "fixture-password", "target@example.test", "name").toString().contains("target@"))
    }

    @Test fun csrfIsReadFromAnActiveMetaRegardlessOfAttributeOrderAndNoBodyIsExposed() {
        assertEquals("fixture-csrf", RsiAssetProtocol.csrf("""<html><head><meta content="fixture-csrf" name="csrf-token"></head></html>"""))
        assertFailsWith<IllegalArgumentException> { RsiAssetProtocol.csrf("""<script><meta name="csrf-token" content="fake"></script>""") }
        assertFailsWith<IllegalArgumentException> { RsiAssetProtocol.csrf("""{"html":"<meta name='csrf-token' content='fake'>"}""") }
        assertFailsWith<IllegalArgumentException> { RsiAssetProtocol.csrf("<html>private-response</html>") }.also {
            assertFalse(it.toString().contains("private-response"))
        }
    }

    @Test fun responseRequiresExplicitSuccessAndDoesNotEchoUpstreamMessages() {
        assertTrue(RsiAssetProtocol.parseResponse(200, """{"success":1,"msg":"fixture-sensitive-body"}""").success)
        val denied = RsiAssetProtocol.parseResponse(200, """{"success":0,"code":"ErrRejected","msg":"fixture-sensitive-body"}""")
        assertFalse(denied.success)
        assertEquals("ErrRejected", denied.code)
        assertFalse(denied.message.contains("fixture-sensitive-body"))
        assertFalse(RsiAssetProtocol.parseResponse(403, "private-response").success)
        assertFailsWith<IllegalArgumentException> { RsiAssetProtocol.parseResponse(200, """{"success":true}""") }
        assertFailsWith<IllegalArgumentException> { RsiAssetProtocol.parseResponse(200, """{"msg":"success"}""") }
    }

    @Test fun confirmationsAreBoundToTheItemPermissionsAndConsumedOnce() {
        val gate = RsiAssetConfirmationGate()
        val action = RsiAssetAction.Reclaim(item.id, "fixture-password")
        val ticket = gate.prepare(item, action)
        assertEquals(action, gate.confirm(ticket, item))
        assertNull(gate.confirm(ticket, item))
        val second = gate.prepare(item, action)
        gate.cancel()
        assertNull(gate.confirm(second, item))
        assertFailsWith<IllegalArgumentException> { gate.prepare(item.copy(canReclaim = false), action) }
        assertFailsWith<IllegalArgumentException> { gate.prepare(item, RsiAssetAction.CancelGift("another")) }
    }

    @Test fun newerConfirmationOrChangedPermissionsInvalidatesOldApproval() {
        val gate = RsiAssetConfirmationGate()
        val old = gate.prepare(item, RsiAssetAction.Reclaim(item.id, "fixture-password"))
        val current = gate.prepare(item, RsiAssetAction.Gift(item.id, "fixture-password", "target@example.test", "Fixture"))
        assertNull(gate.confirm(old, item))
        assertNull(gate.confirm(current, item.copy(canGift = false)))
        assertNull(gate.confirm(current, item))
    }

    @Test fun invalidIdentifiersAndIncompleteGiftInputCannotCreateRequests() {
        for (action in listOf(RsiAssetAction.CancelGift(""), RsiAssetAction.Reclaim("id", ""),
            RsiAssetAction.Gift("id", "pass", "", "name"))) {
            assertFailsWith<IllegalArgumentException> { RsiAssetProtocol.request(action) }
        }
    }

    @Test fun giftableTextIsNotEvidenceOfAnUnclaimedGift() {
        assertFalse(RsiAssetProtocol.allowed(item.copy(status = "Giftable"), RsiAssetAction.CancelGift(item.id)))
        assertTrue(RsiAssetProtocol.allowed(item.copy(status = "Gift pending"), RsiAssetAction.CancelGift(item.id)))
    }
}
