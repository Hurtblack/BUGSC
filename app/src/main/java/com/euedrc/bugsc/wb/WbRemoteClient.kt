package com.euedrc.bugsc.wb

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Anonymous WB refresh never uses the application's signed-in RSI networking client. */
class WbRemoteClient {
    class WbFetchException(message: String) : Exception(message)

    fun fetchCatalog(): WbCatalog = runBlocking { fetchCatalogSuspending() }
    suspend fun fetchCatalogSuspending(): WbCatalog = try {
        withTimeout(60_000) {
            WbRemoteProtocol(AndroidWbTransport).fetch(System.currentTimeMillis() / 1000, SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date()))
        }
    } catch (_: TimeoutCancellationException) { throw WbFetchException("刷新超时") }
    fun fetch(): JSONObject = JSONObject(WbCatalogCodec.encode(fetchCatalog()))
}

internal object AndroidWbTransport : WbTransport {
    private val client = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    override suspend fun execute(request: WbHttpRequest): WbHttpResponse = suspendCancellableCoroutine { continuation ->
        val native = Request.Builder().url(request.url).apply {
            request.headers.forEach { (name, value) -> header(name, value) }
            method(request.method, request.body?.toRequestBody("application/json".toMediaType()))
        }.build()
        val call = client.newCall(native)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        val result = WbHttpResponse(it.code, it.body?.string().orEmpty(), it.headers.values("Set-Cookie"))
                        if (continuation.isActive) continuation.resume(result)
                    } catch (error: Exception) { if (continuation.isActive) continuation.resumeWithException(error) }
                }
            }
        })
    }
}
