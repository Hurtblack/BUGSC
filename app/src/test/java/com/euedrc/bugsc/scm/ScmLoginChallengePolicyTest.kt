package com.euedrc.bugsc.scm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScmLoginChallengePolicyTest {
    @Test
    fun recognizesDocumentedAndLegacyCaptchaCodes() {
        assertTrue(ScmLoginChallengePolicy.requiresCaptcha(1004021002, ""))
        assertTrue(ScmLoginChallengePolicy.requiresCaptcha(1004003012, "验证码不正确，原因：验证码不能为空"))
    }

    @Test
    fun recognizesGatewayWrappedCaptchaMessage() {
        assertTrue(ScmLoginChallengePolicy.requiresCaptcha(1002000004, "验证码不能为空"))
    }

    @Test
    fun doesNotConfuseEmailVerificationWithImageCaptcha() {
        assertFalse(ScmLoginChallengePolicy.requiresCaptcha(1004023003, "邮箱验证码不正确或已过期"))
    }

    @Test
    fun leavesOrdinaryLoginFailuresUntouched() {
        assertFalse(ScmLoginChallengePolicy.requiresCaptcha(1004001001, "账号或密码错误"))
    }
}
