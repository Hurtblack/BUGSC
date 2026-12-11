package com.euedrc.bugsc.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class RsiLoginProtocolTest {
    @Test fun keepsSessionForSecondStep() {
        val result = RsiLoginProtocol.parse("""{"code":"ErrMultiStepRequired","data":{"session_id":"token","device_id":"device"}}""", RsiSession(username = "a"))
        assertIs<RsiLoginOutcome.NeedCode>(result)
        assertEquals("token", result.session.token)
    }

    @Test fun sessionCodecRoundTripsCredentialsWithoutPassword() {
        val original = RsiSession("pilot@example.com", "token", "device", "auth", "upgrade", true)
        assertEquals(original, RsiSessionCodec.decode(RsiSessionCodec.encode(original)))
    }
}
