@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.*
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal actual suspend fun platformShipImage(url: String): ByteArray = platformCatalogImage(url, null)

internal suspend fun platformCatalogImage(url: String, referer: String?): ByteArray = suspendCancellableCoroutine { continuation ->
    require(referer == null || referer == "https://robertsspaceindustries.com/")
    val target = NSURL.URLWithString(url)
    require(target != null && shipImageTargetAllowed(target.scheme, target.host, target.user, redirect = false))
    val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
        HTTPCookieStorage = null
        HTTPShouldSetCookies = false
        URLCache = null
        timeoutIntervalForRequest = 20.0
        timeoutIntervalForResource = 20.0
        IosSessionHooks.configure?.invoke(this)
    }
    val receiver = ShipImageReceiver(continuation)
    val session = NSURLSession.sessionWithConfiguration(configuration, receiver, null)
    receiver.session = session
    val request = NSMutableURLRequest.requestWithURL(target).apply {
        HTTPShouldHandleCookies = false
        HTTPMethod = "GET"
        setValue("image/*", forHTTPHeaderField = "Accept")
        referer?.let { setValue(it, forHTTPHeaderField = "Referer") }
    }
    val task = session.dataTaskWithRequest(request)
    continuation.invokeOnCancellation { task.cancel(); session.invalidateAndCancel() }
    task.resume()
}

/** Foundation serializes delegate callbacks on its private queue. Cancellation only cancels I/O. */
private class ShipImageReceiver(private val continuation: CancellableContinuation<ByteArray>) : NSObject(), NSURLSessionDataDelegateProtocol {
    var session: NSURLSession? = null
    private val policy = ShipImageReceivePolicy()
    private val chunks = mutableListOf<ByteArray>()

    private fun fail(message: String) {
        if (continuation.isActive) continuation.resumeWithException(IllegalStateException(message))
        session?.invalidateAndCancel()
    }

    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveResponse: NSURLResponse,
                            completionHandler: (NSURLSessionResponseDisposition) -> Unit) {
        val response = didReceiveResponse as? NSHTTPURLResponse
        val target = response?.URL
        if (response == null || response.statusCode !in 200L..299L ||
            !shipImageTargetAllowed(target?.scheme, target?.host, target?.user, redirect = false) ||
            !policy.acceptDeclaredLength(response.expectedContentLength)) {
            completionHandler(NSURLSessionResponseCancel)
            fail("图片响应无效或过大")
        } else completionHandler(NSURLSessionResponseAllow)
    }

    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
        if (!continuation.isActive) return
        if (!policy.acceptChunk(didReceiveData.length.toLong())) {
            fail("图片过大")
            return
        }
        val bytes = ByteArray(didReceiveData.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), didReceiveData.bytes, didReceiveData.length) }
        chunks += bytes
    }

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, willPerformHTTPRedirection: NSHTTPURLResponse,
                            newRequest: NSURLRequest, completionHandler: (NSURLRequest?) -> Unit) {
        val target = newRequest.URL
        completionHandler(if (shipImageTargetAllowed(target?.scheme, target?.host, target?.user, redirect = true)) newRequest else null)
    }

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
        session.finishTasksAndInvalidate()
        this.session = null
        val error = didCompleteWithError
        if (error != null) IosSessionHooks.completionFailure?.invoke("ship-image", error.domain.orEmpty(), error.code)
        if (continuation.isActive) {
            if (error != null) continuation.resumeWithException(IllegalStateException(error.localizedDescription))
            else {
                val bytes = ByteArray(policy.receivedBytes)
                var offset = 0
                for (chunk in chunks) { chunk.copyInto(bytes, offset); offset += chunk.size }
                continuation.resume(bytes)
            }
        }
        chunks.clear()
    }
}
