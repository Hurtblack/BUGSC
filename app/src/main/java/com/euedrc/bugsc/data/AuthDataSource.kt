package com.euedrc.bugsc.data

import com.euedrc.bugsc.scm.ScmResult
import com.euedrc.bugsc.scm.ScmRegisterOutcome
import com.euedrc.bugsc.scm.SignInSummary

data class AppUserProfile(
    val userId: Long,
    val nickname: String,
    val avatarUrl: String,
    val email: String = "",
    val mark: String = "",
    val rsiAccurate: Int? = null,
    val sponsorLevel: Int = 0,
    val sellOrderCount: Int = 0,
    val buyOrderCount: Int = 0,
    val organization: String = "",
    val createTime: Long = 0L,
    val reputationPoint: Int = 0,
    val orderLimit: Int = 0,
    val groups: List<String> = emptyList(),
)

data class AppCaptchaPrompt(
    val challengeId: String,
    val originalImageBase64: String,
    val wordList: List<String>,
)

data class AppCaptchaPoint(val x: Int, val y: Int)

sealed class AppLoginResult {
    data class Success(val userId: Long) : AppLoginResult()
    data class NeedEmailCode(val message: String, val invalidOrExpired: Boolean = false) : AppLoginResult()
    data class NeedCaptcha(val message: String) : AppLoginResult()
    data class Failure(val message: String, val code: Int = -1) : AppLoginResult()
}

interface AuthDataSource {
    companion object {
        const val MAIL_TYPE_REGISTER = 0
        const val MAIL_TYPE_RESET = 1
    }

    fun isLoggedIn(): Boolean
    fun currentUserId(): Long
    suspend fun login(
        email: String,
        password: String,
        captchaVerification: String,
        emailCode: String? = null,
    ): AppLoginResult
    /** 该邮箱登录是否需要图片验证码。后端按账号/风控动态决定；无法确定时默认需要（安全侧）。 */
    suspend fun isLoginCaptchaRequired(email: String): Boolean = true
    suspend fun getCaptcha(): AppCaptchaPrompt? = null
    suspend fun verifyCaptcha(challengeId: String, points: List<AppCaptchaPoint>): String? = null
    suspend fun sendEmailCode(email: String, mailType: Int, captchaVerification: String): ScmResult =
        ScmResult(false, "当前构建未启用 SCM 邮箱验证码", -1)
    suspend fun register(
        email: String,
        password: String,
        emailCode: String,
        captchaVerification: String?,
    ): ScmRegisterOutcome = ScmRegisterOutcome.Failure(-1, "当前构建未启用 SCM 注册")
    suspend fun changePassword(oldPassword: String, newPassword: String): ScmResult =
        ScmResult(false, "当前构建未启用 SCM 改密", -1)
    suspend fun resetPassword(email: String, emailCode: String, newPassword: String): ScmResult =
        ScmResult(false, "当前构建未启用 SCM 重置密码", -1)
    suspend fun signInSummary(): SignInSummary? = null
    suspend fun signIn(): ScmResult = ScmResult(false, "当前构建未启用 SCM 签到", -1)
    suspend fun logout()
    suspend fun getUserInfo(): AppUserProfile?
}
