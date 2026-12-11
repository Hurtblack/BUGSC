package com.euedrc.bugsc.client

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException

internal enum class ServiceScope(val usesCookies: Boolean) {
    RSI(true), SCM(true), CATALOG(true), MARKET_MEDIA(false), NEWS(false), MODEL(false),
}

internal inline fun ServiceScope.requiresNewsVerification(headerValue: (String) -> String?): Boolean =
    this == ServiceScope.NEWS && headerValue("cf-mitigated") == "challenge"

internal class TransportRequest(
    val scope: ServiceScope,
    val method: String,
    val url: String,
    private val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    private val defaultHeaders: Map<String, String> = emptyMap(),
    val diagnosticStage: DiagnosticStage = DiagnosticStage.TRANSPORT,
    val binaryBody: ByteArray? = null,
) {
    init { require(body == null || binaryBody == null) }
    fun resolvedHeaders(): Map<String, String> = defaultHeaders + headers
}

internal class TransportLimits(
    val maxBytes: Int = 8 * 1024 * 1024,
    val deadlineMillis: Long = 30_000,
    val allowLoopbackHttp: Boolean = false,
)

internal enum class TransportFailure(val description: String) {
    INVALID_REQUEST("请求地址或参数无效"), NETWORK("网络请求失败"), TIMEOUT("网络请求超时"), TOO_LARGE("响应超过大小限制"),
}

internal class TransportException(val failure: TransportFailure) : Exception(failure.description)

internal class TransportReceiveLimit(private val maximum: Int) {
    private var received = 0L
    fun checkDeclared(length: Long) {
        if (length > maximum) throw TransportException(TransportFailure.TOO_LARGE)
    }
    fun accept(count: Long) {
        if (count < 0 || count > maximum - received) throw TransportException(TransportFailure.TOO_LARGE)
        received += count
    }
}

internal fun TransportRequest.validateTarget(scheme: String?, host: String?, user: String?, limits: TransportLimits) {
    val httpAllowed = scope == ServiceScope.MODEL || scope == ServiceScope.NEWS ||
        (limits.allowLoopbackHttp && host == "127.0.0.1")
    if (host.isNullOrBlank() || user != null || !(scheme.equals("https", true) || (scheme.equals("http", true) && httpAllowed))) {
        throw TransportException(TransportFailure.INVALID_REQUEST)
    }
}

internal suspend fun platformExecute(
    request: TransportRequest,
    limits: TransportLimits = TransportLimits(deadlineMillis = if (request.scope == ServiceScope.MODEL) 60_000 else 30_000),
): BinaryHttpResult {
    fun record(outcome: DiagnosticOutcome, code: DiagnosticCode, httpStatus: Int? = null) {
        if (request.scope == ServiceScope.RSI || request.scope == ServiceScope.SCM) {
            ClientDiagnostics.record(DiagnosticEvent(request.scope, outcome, code, request.diagnosticStage, httpStatus?.takeIf { it in 100..599 }))
        }
    }
    try {
        val response = withTimeoutOrNull(limits.deadlineMillis) { executeScopedRequest(request, limits) }
            ?: throw TransportException(TransportFailure.TIMEOUT)
        record(if (response.status in 200..299) DiagnosticOutcome.SUCCESS else DiagnosticOutcome.FAILURE, DiagnosticCode.HTTP, response.status)
        return response
    } catch (cancelled: CancellationException) {
        record(DiagnosticOutcome.CANCELLED, DiagnosticCode.CANCELLED)
        throw cancelled
    } catch (failure: TransportException) {
        record(DiagnosticOutcome.FAILURE, when (failure.failure) {
            TransportFailure.INVALID_REQUEST -> DiagnosticCode.INVALID_REQUEST
            TransportFailure.NETWORK -> DiagnosticCode.NETWORK
            TransportFailure.TIMEOUT -> DiagnosticCode.TIMEOUT
            TransportFailure.TOO_LARGE -> DiagnosticCode.TOO_LARGE
        })
        throw failure
    } catch (failure: Exception) {
        record(DiagnosticOutcome.FAILURE, DiagnosticCode.NETWORK)
        throw failure
    }
}

internal expect suspend fun executeScopedRequest(request: TransportRequest, limits: TransportLimits): BinaryHttpResult
internal expect fun platformClearScope(scope: ServiceScope)
internal expect fun platformSessionCookies(scope: ServiceScope, url: String): Map<String, String>

private fun BinaryHttpResult.text() = HttpResult(status, body.decodeToString(), newsVerificationRequired)

internal suspend fun platformPostJson(url: String, apiKey: String, body: String) = platformExecute(
    TransportRequest(ServiceScope.MODEL, "POST", url, mapOf("Content-Type" to "application/json", "Authorization" to "Bearer $apiKey"), body),
).text()

internal suspend fun platformGet(scope: ServiceScope, url: String, headers: Map<String, String> = emptyMap(), stage: DiagnosticStage = DiagnosticStage.TRANSPORT) =
    platformExecute(TransportRequest(scope, "GET", url, headers, diagnosticStage = stage)).text()

internal suspend fun platformPost(scope: ServiceScope, url: String, body: String, headers: Map<String, String>, stage: DiagnosticStage = DiagnosticStage.TRANSPORT) =
    platformExecute(TransportRequest(scope, "POST", url, headers, body, jsonPostHeaders, stage)).text()

internal suspend fun platformPostBytes(scope: ServiceScope, url: String, body: String, headers: Map<String, String>, stage: DiagnosticStage = DiagnosticStage.TRANSPORT) =
    platformExecute(TransportRequest(scope, "POST", url, headers, body, jsonBodyHeaders, stage))

private val jsonBodyHeaders = mapOf("Content-Type" to "application/json")
private val jsonPostHeaders = jsonBodyHeaders + ("Accept" to "application/json")
