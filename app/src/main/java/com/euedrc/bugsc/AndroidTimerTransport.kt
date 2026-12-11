package com.euedrc.bugsc

import com.euedrc.bugsc.timer.HangarTimerSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import com.euedrc.bugsc.timer.HangarTimerSync
import java.io.ByteArrayOutputStream
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Separate client: timer sync never sends signed-in cookies. */
internal object AndroidTimerTransport {
    private val client = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()
    suspend fun sync(session: HangarTimerSession, expectedRevision: Long): Boolean = withTimeout(30_000) {
        val script = fetchScript()
        val candidate = withContext(Dispatchers.Default) {
            HangarTimerSync.chooseClosestToNow(System.currentTimeMillis() / 1000, listOf(HangarTimerSync.candidate(script)))
        }
        withContext(Dispatchers.IO) { session.applySync(candidate, expectedRevision) }
    }

    private suspend fun fetchScript(url: String = "https://exec.xyxyll.com/app.js"): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).get().build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        check(it.isSuccessful) { "HTTP ${it.code}" }
                        val body = it.body?.let { body ->
                            check(body.contentLength() <= HangarTimerSync.MAX_SCRIPT_BYTES) { "同步源响应过大" }
                            body.byteStream().use { input ->
                                val output = ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    check(output.size() + count <= HangarTimerSync.MAX_SCRIPT_BYTES) { "同步源响应过大" }
                                    output.write(buffer,0,count)
                                }
                                output.toByteArray().decodeToString(throwOnInvalidSequence = true)
                            }
                        }.orEmpty()
                        if (continuation.isActive) continuation.resume(body)
                    } catch (e: Exception) { if (continuation.isActive) continuation.resumeWithException(e) }
                }
            }
        })
    }
}
