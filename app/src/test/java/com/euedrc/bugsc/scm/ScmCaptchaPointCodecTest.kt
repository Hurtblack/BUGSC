package com.euedrc.bugsc.scm

import com.euedrc.bugsc.data.AppCaptchaPoint
import org.junit.Assert.assertEquals
import org.junit.Test

class ScmCaptchaPointCodecTest {
    @Test
    fun `encode emits compact point json accepted by backend`() {
        val encoded = ScmCaptchaPointCodec.encode(
            listOf(
                AppCaptchaPoint(48, 83),
                AppCaptchaPoint(87, 127),
                AppCaptchaPoint(241, 109),
            ),
        )

        assertEquals(
            "[{\"x\":48,\"y\":83},{\"x\":87,\"y\":127},{\"x\":241,\"y\":109}]",
            encoded,
        )
    }
}
