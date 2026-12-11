package com.euedrc.bugsc.scm

/** 兼容后端新旧业务码及网关包装后的验证码错误文案。 */
object ScmLoginChallengePolicy {
    private val captchaCodes = setOf(
        1004021002, // 当前登录状态机：需要人机验证
        1004003012, // 旧验证码校验器：验证码为空/不正确
    )

    fun requiresCaptcha(code: Int, message: String): Boolean {
        if (code in captchaCodes) return true
        val normalized = message.trim()
        if (normalized.contains("邮箱验证码")) return false
        return normalized.contains("人机验证") ||
            normalized.contains("图片验证码") ||
            normalized.contains("图形验证码") ||
            (normalized.contains("验证码") && (
                normalized.contains("不能为空") ||
                    normalized.contains("不正确") ||
                    normalized.contains("校验失败")
                ))
    }
}
