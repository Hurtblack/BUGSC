@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import com.euedrc.bugsc.timer.HangarTimerSync
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.*
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

actual suspend fun platformFetchTimerScript(): String = suspendCancellableCoroutine { continuation ->
    val url = NSURL.URLWithString("https://exec.xyxyll.com/app.js")!!
    val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
        HTTPCookieStorage = null
        HTTPShouldSetCookies = false
        URLCache = null
        timeoutIntervalForRequest = 30.0
        timeoutIntervalForResource = 30.0
    }
    IosSessionHooks.configure?.invoke(configuration)
    val session = NSURLSession.sessionWithConfiguration(configuration)
    val request = NSMutableURLRequest.requestWithURL(url).apply { HTTPShouldHandleCookies = false }
    val task = session.dataTaskWithRequest(request) { data, response, error ->
        session.finishTasksAndInvalidate()
        if (error != null) IosSessionHooks.completionFailure?.invoke("timer", error.domain.orEmpty(), error.code)
        if (continuation.isActive) {
            try {
                check(error == null) { error?.localizedDescription ?: "同步请求失败" }
                check(response is NSHTTPURLResponse && response.statusCode in 200L..299L) { "同步源响应无效" }
                check(data == null || data.length <= HangarTimerSync.MAX_SCRIPT_BYTES.toULong()) { "同步源响应过大" }
                val bytes = data?.let { source -> ByteArray(source.length.toInt()).also { result ->
                    if (result.isNotEmpty()) result.usePinned { memcpy(it.addressOf(0),source.bytes,source.length) }
                } } ?: ByteArray(0)
                continuation.resume(bytes.decodeToString(throwOnInvalidSequence = true))
            } catch (e: Exception) { if (continuation.isActive) continuation.resumeWithException(e) }
        }
    }
    continuation.invokeOnCancellation { task.cancel(); session.invalidateAndCancel() }
    task.resume()
}
