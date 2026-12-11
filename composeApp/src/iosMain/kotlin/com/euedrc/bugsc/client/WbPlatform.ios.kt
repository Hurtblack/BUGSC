@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
package com.euedrc.bugsc.client

import com.euedrc.bugsc.wb.*
import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.*
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private fun anonymousSession(): NSURLSession = NSURLSession.sessionWithConfiguration(
    NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
        HTTPCookieStorage = null
        HTTPShouldSetCookies = false
        URLCache = null
        timeoutIntervalForRequest = 20.0
        timeoutIntervalForResource = 20.0
        IosSessionHooks.configure?.invoke(this)
    }
)
actual fun platformWbTransport(): WbTransport = WbTransport { request ->
    val (response, data) = wbRequest(request)
    val rawCookies = response.allHeaderFields.entries.filter { it.key.toString().equals("Set-Cookie", true) }.map { it.value.toString() }
    // Foundation may coalesce Set-Cookie. Split only at the next cookie name, never at Expires commas.
    val cookies = rawCookies.flatMap { it.split(Regex(",(?=\\s*[^;,=\\s]+=)")) }
    WbHttpResponse(response.statusCode.toInt(), data.decodeToString(), cookies)
}
private suspend fun wbRequest(request: WbHttpRequest, observerSource: String = "wb"): Pair<NSHTTPURLResponse, ByteArray> = suspendCancellableCoroutine { continuation ->
    val target = NSURL.URLWithString(request.url)
    if (target == null) { continuation.resumeWithException(IllegalArgumentException("RSI 地址无效")); return@suspendCancellableCoroutine }
    val native = NSMutableURLRequest.requestWithURL(target).apply {
        HTTPMethod = request.method
        HTTPShouldHandleCookies = false
        request.headers.forEach { (name, value) -> setValue(value, forHTTPHeaderField = name) }
        HTTPBody = request.body?.encodeToByteArray()?.wbNSData()
    }
    val session = anonymousSession()
    val task = session.dataTaskWithRequest(native) { data, response, error ->
        session.finishTasksAndInvalidate()
        if (error != null) IosSessionHooks.completionFailure?.invoke(observerSource, error.domain.orEmpty(), error.code)
        if (continuation.isActive) {
            if (error != null) continuation.resumeWithException(IllegalStateException(error.localizedDescription))
            else if (response !is NSHTTPURLResponse) continuation.resumeWithException(IllegalStateException("RSI 响应无效"))
            else continuation.resume(response to (data?.wbBytes() ?: ByteArray(0)))
        }
    }
    continuation.invokeOnCancellation { task.cancel(); session.invalidateAndCancel() }
    task.resume()
}
private fun wbDirectory(): String {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
    return "$base/SCMobiGlas/wb"
}
actual suspend fun platformReadWbCache(): String? = withContext(Dispatchers.Default) {
    NSData.dataWithContentsOfFile("${wbDirectory()}/daily_wb.json")?.wbBytes()?.decodeToString()
}
actual suspend fun platformWriteWbCache(text: String): Unit = withContext(Dispatchers.Default) {
    val directory = wbDirectory()
    check(NSFileManager.defaultManager.createDirectoryAtPath(directory, true, null, null)) { "无法创建 WB 缓存目录" }
    check(text.encodeToByteArray().wbNSData().writeToFile("$directory/daily_wb.json", true)) { "无法保存 WB 缓存" }
}
actual fun wbGeneratedAt(): String = NSDateFormatter().apply {
    locale = NSLocale("en_US_POSIX")
    timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
    dateFormat = "yyyy-MM-dd'T'HH:mm:ss'Z'"
}.stringFromDate(NSDate())
actual suspend fun platformWbThumbnail(url: String): ByteArray {
    require(url.startsWith("https://robertsspaceindustries.com/"))
    // Dedicated anonymous, streaming-limited media adapter; redirects are not followed.
    return platformCatalogImage(url, "https://robertsspaceindustries.com/")
}
private fun ByteArray.wbNSData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
private fun NSData.wbBytes(): ByteArray = ByteArray(length.toInt()).also { result -> if (result.isNotEmpty()) result.usePinned { memcpy(it.addressOf(0), bytes, length) } }
