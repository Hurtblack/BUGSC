package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession
import com.euedrc.bugsc.scm.ScmLoginOutcome

enum class ClientScmWorkflowRoute { LOGIN, REGISTER, RESET_PASSWORD, CHANGE_PASSWORD, PROFILE }
enum class ClientScmMailPurpose(val apiValue: Int) { REGISTER(0), RESET_PASSWORD(1) }
data class ClientScmWorkflowResult(val success: Boolean, val code: Int = if (success) 0 else -1)

/** UI contract only; challenge generation/verification remains inside the supplied provider. */
data class ClientScmCaptcha(
    val challengeId: String,
    val originalImageBase64: String,
    val wordList: List<String>,
    val imageWidth: Int = 310,
    val imageHeight: Int = 155,
)
data class ClientScmCaptchaPoint(val x: Int, val y: Int)

sealed interface ClientScmVerification {
    class Verified(val verification: String) : ClientScmVerification {
        override fun toString() = "ClientScmVerification.Verified([redacted])"
    }
    data class Rejected(val code: Int = -1) : ClientScmVerification
}

sealed interface ClientScmRegistration {
    class Created(val session: ScmClientSession? = null) : ClientScmRegistration {
        override fun toString() = "ClientScmRegistration.Created([redacted])"
    }
    data object NeedEmailCode : ClientScmRegistration
    data class Failure(val code: Int = -1) : ClientScmRegistration
}

data class ClientScmProfile(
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
    val createTime: Long = 0,
    val reputationPoint: Int = 0,
    val orderLimit: Int = 0,
    val groups: List<String> = emptyList(),
)
data class ClientScmSignInSummary(val totalDay: Int, val continuousDay: Int, val todaySignIn: Boolean)

/** Public app-facing operations, independent of HTTP addresses, encryption and wire protocols. */
interface ClientScmWorkflows {
    val available: Boolean
    /** Optional provider-owned media adapter; no private media host is added to generic clients. */
    suspend fun media(session: ScmClientSession, url: String): ByteArray? = null
    suspend fun captchaRequired(email: String): Boolean = true
    suspend fun captcha(): ClientScmCaptcha?
    suspend fun verifyCaptcha(challengeId: String, points: List<ClientScmCaptchaPoint>): ClientScmVerification
    suspend fun login(session: ScmClientSession, email: String, password: String, code: String?, verification: String?): ScmLoginOutcome
    suspend fun sendEmailCode(email: String, purpose: ClientScmMailPurpose, verification: String): ClientScmWorkflowResult
    suspend fun register(email: String, password: String, code: String, verification: String?): ClientScmRegistration
    suspend fun resetPassword(email: String, code: String, newPassword: String): ClientScmWorkflowResult
    suspend fun changePassword(session: ScmClientSession, oldPassword: String, newPassword: String): ClientScmWorkflowResult
    suspend fun profile(session: ScmClientSession): ClientScmProfile?
    suspend fun signInSummary(session: ScmClientSession): ClientScmSignInSummary?
    suspend fun signIn(session: ScmClientSession): ClientScmWorkflowResult
    suspend fun logout(session: ScmClientSession): ClientScmWorkflowResult
}

object ClientScmCaptchaGeometry {
    /** The displayed image uses fit-center; touches on its surrounding margins are not points. */
    fun toOriginal(touchX: Float, touchY: Float, viewWidth: Int, viewHeight: Int,
                   imageWidth: Int = 310, imageHeight: Int = 155): ClientScmCaptchaPoint? {
        if (!touchX.isFinite() || !touchY.isFinite() || viewWidth <= 0 || viewHeight <= 0 || imageWidth <= 0 || imageHeight <= 0) return null
        val scale = minOf(viewWidth.toFloat() / imageWidth, viewHeight.toFloat() / imageHeight)
        val left = (viewWidth - imageWidth * scale) / 2f
        val top = (viewHeight - imageHeight * scale) / 2f
        val x = (touchX - left) / scale
        val y = (touchY - top) / scale
        if (x < 0 || y < 0 || x > imageWidth || y > imageHeight) return null
        return ClientScmCaptchaPoint(x.toInt().coerceIn(0, imageWidth), y.toInt().coerceIn(0, imageHeight))
    }
}
