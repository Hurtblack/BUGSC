package com.euedrc.bugsc.client

import com.euedrc.bugsc.auth.*

internal data class RsiLoginInput(
    val session: RsiSession,
    val password: String,
    val code: String?,
    val captcha: String?,
)

internal data class RsiInventoryPage(val items: List<RsiHangarItem>, val hasMore: Boolean)
internal class PartialRsiProfile(val account: RsiCitizenProfile) : Exception("部分公民资料不可用")

internal interface RsiAccountService {
    suspend fun login(input: RsiLoginInput): RsiLoginOutcome
    suspend fun captcha(session: RsiSession): ByteArray
    suspend fun inventoryPage(session: RsiSession, page: Int): RsiInventoryPage
    suspend fun buybackHtml(session: RsiSession, page: Int): String = error("回购服务不可用")
    suspend fun profile(session: RsiSession): RsiCitizenProfile? = null
    val assetActionsAvailable: Boolean get() = false
    suspend fun assetAction(session: RsiSession, action: RsiAssetAction): RsiAssetResult =
        RsiAssetResult(false, "UNAVAILABLE", "当前服务未启用机库操作")
}

internal object OfficialRsiAccountService : RsiAccountService {
    override val assetActionsAvailable = true
    private fun headers(current: RsiSession): Map<String, String> = buildMap {
        put("User-Agent", "SCMobiGlas-iOS")
        put("Referer", "https://robertsspaceindustries.com/")
        if (current.token.isNotBlank()) put("x-rsi-token", current.token)
        if (current.device.isNotBlank()) put("x-rsi-device", current.device)
        val cookies = listOf(
            "Rsi-Token" to current.token, "_rsi_device" to current.device,
            "Rsi-Account-Auth" to current.accountAuth, "Rsi-ShipUpgrades-Context" to current.upgradeContext,
        ).filter { it.second.isNotBlank() }.joinToString("; ") { "${it.first}=${it.second}" }
        if (cookies.isNotBlank()) put("Cookie", cookies)
    }

    override suspend fun login(input: RsiLoginInput): RsiLoginOutcome {
        val url = if (input.code != null) RsiLoginProtocol.multiStepUrl else RsiLoginProtocol.signInUrl
        val body = input.code?.let(RsiLoginProtocol::codeBody)
            ?: RsiLoginProtocol.credentialsBody(input.session.username, input.password, input.captcha)
        val response = platformPost(ServiceScope.RSI, url, body, headers(input.session), DiagnosticStage.LOGIN)
        check(response.status in 200..299)
        val outcome = RsiLoginProtocol.parse(response.body, input.session)
        val cookies = platformSessionCookies(ServiceScope.RSI, url)
        fun merged(s: RsiSession) = s.copy(
            accountAuth = cookies["Rsi-Account-Auth"] ?: s.accountAuth,
            upgradeContext = cookies["Rsi-ShipUpgrades-Context"] ?: s.upgradeContext,
            token = cookies["Rsi-Token"] ?: s.token, device = cookies["_rsi_device"] ?: s.device,
        )
        return when (outcome) {
            is RsiLoginOutcome.Success -> outcome.copy(session = merged(outcome.session))
            is RsiLoginOutcome.NeedCode -> outcome.copy(session = merged(outcome.session))
            is RsiLoginOutcome.NeedCaptcha -> outcome.copy(session = merged(outcome.session))
            is RsiLoginOutcome.Failure -> outcome.copy(session = merged(outcome.session))
        }
    }

    override suspend fun captcha(session: RsiSession): ByteArray {
        val response = platformPostBytes(ServiceScope.RSI, "https://robertsspaceindustries.com/api/launcher/v3/signin/captcha", "{}", headers(session), DiagnosticStage.CAPTCHA)
        check(response.status in 200..299 && response.body.isNotEmpty())
        return response.body
    }

    override suspend fun inventoryPage(session: RsiSession, page: Int): RsiInventoryPage {
        val response = platformGet(ServiceScope.RSI, "https://robertsspaceindustries.com/en/account/pledges?page=$page", headers(session), DiagnosticStage.INVENTORY)
        val decoded = RsiHangarParser.decodeResponse(response.status, response.body, page)
        return RsiInventoryPage(decoded.items, decoded.hasMore)
    }

    override suspend fun buybackHtml(session: RsiSession, page: Int): String {
        require(session.isLoggedIn && page > 0)
        val response = platformGet(ServiceScope.RSI, RsiBuybackParser.pageUrl(page), headers(session), DiagnosticStage.INVENTORY)
        check(response.status in 200..299)
        return response.body
    }

    override suspend fun profile(session: RsiSession): RsiCitizenProfile {
        val requestHeaders = headers(session)
        val home = platformGet(ServiceScope.RSI, "https://robertsspaceindustries.com/", requestHeaders, DiagnosticStage.PROFILE)
        check(home.status in 200..299)
        val csrf = Regex("""csrf-token["']\s+content=["']([^"']+)["']""").find(home.body)?.groupValues?.get(1)
        val response = platformPost(ServiceScope.RSI, "https://robertsspaceindustries.com/graphql",
            """{"query":"query account { account { isAnonymous ... on RsiAuthenticatedAccount { avatar displayname nickname referral_code } } }","variables":{}}""",
            requestHeaders + if (csrf == null) emptyMap() else mapOf("x-csrf-token" to csrf), DiagnosticStage.PROFILE)
        check(response.status in 200..299)
        val account = RsiCitizenProfileParser.parseAccount(response.body)
        // A handle occupies exactly one path segment; source data cannot select another route.
        if (account.handle.isBlank() || !Regex("[A-Za-z0-9_-]{1,128}").matches(account.handle)) throw PartialRsiProfile(account)
        return try {
            val citizen = platformGet(ServiceScope.RSI, "https://robertsspaceindustries.com/citizens/${account.handle}", requestHeaders, DiagnosticStage.PROFILE)
            check(citizen.status in 200..299)
            RsiCitizenProfileParser.merge(account, RsiCitizenProfileParser.parseCitizen(citizen.body))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { throw PartialRsiProfile(account) }
    }

    override suspend fun assetAction(session: RsiSession, action: RsiAssetAction): RsiAssetResult {
        val request = RsiAssetProtocol.request(action)
        val requestHeaders = headers(session)
        val home = platformGet(ServiceScope.RSI, "https://robertsspaceindustries.com/", requestHeaders, DiagnosticStage.ASSET_ACTION)
        check(home.status in 200..299)
        val csrf = RsiAssetProtocol.csrf(home.body)
        // This is a single non-idempotent submission. Transport failures must never trigger a retry here.
        val response = platformPost(ServiceScope.RSI, request.url, request.body, requestHeaders + mapOf("x-csrf-token" to csrf), DiagnosticStage.ASSET_ACTION)
        return RsiAssetProtocol.parseResponse(response.status, response.body)
    }
}
