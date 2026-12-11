@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import kotlinx.coroutines.*
import platform.Foundation.*
import platform.UIKit.*
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private var activeMarketPicker: MarketPickerDelegate? = null

internal actual suspend fun platformPickMarketImage(): ClientMarketImage? = withContext(Dispatchers.Main.immediate) {
    if (activeMarketPicker != null) return@withContext null
    val selected = suspendCancellableCoroutine<ClientMarketImage?> { continuation ->
        var presenter = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (presenter?.presentedViewController != null) presenter = presenter.presentedViewController
        if (presenter == null) { continuation.resume(null); return@suspendCancellableCoroutine }
        val picker = UIDocumentPickerViewController(documentTypes = listOf("public.png", "public.jpeg", "org.webmproject.webp"), inMode = UIDocumentPickerMode.UIDocumentPickerModeOpen)
        val delegate = MarketPickerDelegate(picker, continuation)
        activeMarketPicker = delegate
        picker.delegate = delegate
        picker.allowsMultipleSelection = false
        presenter.presentViewController(picker, animated = true, completion = null)
        continuation.invokeOnCancellation {
            CoroutineScope(Dispatchers.Main.immediate).launch { delegate.cancel() }
        }
    }
    if (selected != null) require(platformDecodeNewsImage(selected.bytes, 384) != null) { "图片无法解码，请重新选择" }
    selected
}

private class MarketPickerDelegate(
    private val picker: UIDocumentPickerViewController,
    private val continuation: CancellableContinuation<ClientMarketImage?>,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    fun cancel() { picker.dismissViewControllerAnimated(true, completion = null); finish(null) }
    private fun finish(value: ClientMarketImage?) {
        if (activeMarketPicker === this) activeMarketPicker = null
        if (continuation.isActive) continuation.resume(value)
    }
    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = finish(null)
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        val url = didPickDocumentsAtURLs.singleOrNull() as? NSURL ?: return finish(null)
        val access = url.startAccessingSecurityScopedResource()
        try {
            val path = url.path ?: error("图片无法读取")
            val handle = NSFileHandle.fileHandleForReadingAtPath(path) ?: error("图片无法读取")
            val bytes = try {
                val data = handle.readDataOfLength((8 * 1024 * 1024 + 1).toULong())
                require(data.length in 1UL..(8 * 1024 * 1024).toULong()) { "图片不能超过 8 MiB" }
                ByteArray(data.length.toInt()).also { result -> result.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) } }
            } finally { handle.closeFile() }
            finish(ClientMarketImage(bytes, marketImageMime(bytes), url.lastPathComponent ?: "item-image"))
        } catch (_: Exception) {
            if (activeMarketPicker === this) activeMarketPicker = null
            if (continuation.isActive) continuation.resumeWithException(IllegalStateException("图片无法读取，请选择不超过 8 MiB 的 PNG、JPEG 或 WebP"))
        } finally { if (access) url.stopAccessingSecurityScopedResource() }
    }
}
