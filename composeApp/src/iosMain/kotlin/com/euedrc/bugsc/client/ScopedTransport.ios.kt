@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.*
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val registryLock = NSRecursiveLock()
private val sessions = mutableMapOf<ServiceScope, IosSession>()

private inline fun <T> locked(block: () -> T): T {
    registryLock.lock()
    return try { block() } finally { registryLock.unlock() }
}

private class PendingTransfer(
    val continuation: CancellableContinuation<BinaryHttpResult>,
    maxBytes: Int,
) {
    val limit = TransportReceiveLimit(maxBytes)
    val body = NSMutableData()
    var status: Int? = null
    var newsVerificationRequired = false

    fun result(): BinaryHttpResult {
        val code = status ?: throw TransportException(TransportFailure.NETWORK)
        val bytes = ByteArray(body.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), body.bytes, body.length) }
        return BinaryHttpResult(code, bytes, newsVerificationRequired)
    }
}

private class IosSession(private val scope: ServiceScope) : NSObject(), NSURLSessionDataDelegateProtocol {
    val pending = mutableMapOf<ULong, PendingTransfer>()
    private val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
        IosSessionHooks.configure?.invoke(this)
        if (!scope.usesCookies) HTTPCookieStorage = null
        HTTPShouldSetCookies = scope.usesCookies
        URLCache = null
        URLCredentialStorage = null
    }
    val cookies = configuration.HTTPCookieStorage
    val client = NSURLSession.sessionWithConfiguration(configuration, this, null)

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, willPerformHTTPRedirection: NSHTTPURLResponse,
                            newRequest: NSURLRequest, completionHandler: (NSURLRequest?) -> Unit) {
        completionHandler(null)
    }

    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveResponse: NSURLResponse,
                            completionHandler: (NSURLSessionResponseDisposition) -> Unit) {
        // Foundation delivers delegate events on this session's serial queue.
        val transfer = locked { pending[dataTask.taskIdentifier] }
        if (transfer == null) {
            completionHandler(NSURLSessionResponseCancel)
            return
        }
        try {
            val response = didReceiveResponse as? NSHTTPURLResponse ?: throw TransportException(TransportFailure.NETWORK)
            transfer.limit.checkDeclared(response.expectedContentLength)
            transfer.status = response.statusCode.toInt()
            transfer.newsVerificationRequired = scope.requiresNewsVerification { response.valueForHTTPHeaderField(it) }
            completionHandler(NSURLSessionResponseAllow)
        } catch (error: TransportException) {
            val removed = locked { pending.remove(dataTask.taskIdentifier) }
            completionHandler(NSURLSessionResponseCancel)
            removed?.continuation?.resumeWithException(error)
        }
    }

    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
        val transfer = locked { pending[dataTask.taskIdentifier] } ?: return
        try {
            transfer.limit.accept(didReceiveData.length.toLong())
            transfer.body.appendData(didReceiveData)
        } catch (error: TransportException) {
            val removed = locked { pending.remove(dataTask.taskIdentifier) }
            dataTask.cancel()
            removed?.continuation?.resumeWithException(error)
        }
    }

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
        val transfer = locked { pending.remove(task.taskIdentifier) } ?: return
        if (didCompleteWithError != null) {
            val failure = if (didCompleteWithError.domain == NSURLErrorDomain && didCompleteWithError.code == NSURLErrorTimedOut)
                TransportFailure.TIMEOUT else TransportFailure.NETWORK
            transfer.continuation.resumeWithException(TransportException(failure))
        } else {
            val result = runCatching { transfer.result() }
            transfer.continuation.resumeWith(result)
        }
    }
}

internal actual fun platformClearScope(scope: ServiceScope) {
    val retired = locked {
        val session = sessions.remove(scope) ?: return
        val active = session.pending.values.toList()
        session.pending.clear()
        session to active
    }
    retired.first.client.invalidateAndCancel()
    retired.second.forEach { it.continuation.cancel(CancellationException("会话已关闭")) }
}

internal actual fun platformSessionCookies(scope: ServiceScope, url: String): Map<String, String> = locked {
    val target = NSURL.URLWithString(url) ?: return@locked emptyMap()
    val cookies = sessions[scope]?.cookies?.cookiesForURL(target).orEmpty().filterIsInstance<NSHTTPCookie>()
    buildMap {
        for (cookie in cookies.sortedByDescending { it.path.length }) {
            if (cookie.name !in this) put(cookie.name, cookie.value)
        }
    }
}

internal actual suspend fun executeScopedRequest(request: TransportRequest, limits: TransportLimits): BinaryHttpResult {
    val session = locked { sessions.getOrPut(request.scope) { IosSession(request.scope) } }
    val target = NSURL.URLWithString(request.url) ?: throw TransportException(TransportFailure.INVALID_REQUEST)
    request.validateTarget(target.scheme, target.host, target.user, limits)
    val http = NSMutableURLRequest.requestWithURL(target).apply {
        HTTPMethod = request.method
        HTTPShouldHandleCookies = request.scope.usesCookies
        for ((name, value) in request.resolvedHeaders()) setValue(value, forHTTPHeaderField = name)
        (request.binaryBody ?: request.body?.encodeToByteArray())?.let { bytes ->
            HTTPBody = if (bytes.isEmpty()) NSData() else bytes.usePinned { pinned ->
                NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong())
            }
        }
    }
    return suspendCancellableCoroutine { continuation ->
        val task = locked {
            if (sessions[request.scope] !== session || !continuation.isActive) return@locked null
            session.client.dataTaskWithRequest(http).also {
                session.pending[it.taskIdentifier] = PendingTransfer(continuation, limits.maxBytes)
            }
        }
        if (task == null) {
            continuation.cancel(CancellationException("会话已关闭"))
            return@suspendCancellableCoroutine
        }
        continuation.invokeOnCancellation {
            locked { session.pending.remove(task.taskIdentifier) }
            task.cancel()
        }
        locked {
            if (session.pending.containsKey(task.taskIdentifier)) task.resume()
        }
    }
}
