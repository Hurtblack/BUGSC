package com.euedrc.bugsc.client

import kotlin.test.*

class ClientScmWorkflowContractTest {
    @Test fun captchaCoordinatesUseTheOriginalImageAndRejectLetterboxTouches() {
        assertEquals(ClientScmCaptchaPoint(155, 77), ClientScmCaptchaGeometry.toOriginal(200f, 150f, 400, 300, 310, 155))
        assertNull(ClientScmCaptchaGeometry.toOriginal(200f, 20f, 400, 300, 310, 155))
        assertNull(ClientScmCaptchaGeometry.toOriginal(10f, 10f, 0, 300, 310, 155))
        assertNull(ClientScmCaptchaGeometry.toOriginal(Float.NaN, 10f, 400, 300, 310, 155))
    }

    @Test fun mailPurposesRetainThePublicAndroidValuesAndOpaqueVerificationIsNotPrintable() {
        assertEquals(0, ClientScmMailPurpose.REGISTER.apiValue)
        assertEquals(1, ClientScmMailPurpose.RESET_PASSWORD.apiValue)
        val verified = ClientScmVerification.Verified("fixture-opaque-proof")
        assertEquals("fixture-opaque-proof", verified.verification)
        assertFalse(verified.toString().contains("fixture-opaque-proof"))
    }
}
