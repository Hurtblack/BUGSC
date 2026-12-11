@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.euedrc.bugsc.client

import com.euedrc.bugsc.data.ClipboardAccess
import com.euedrc.bugsc.data.DiagnosticExport
import com.euedrc.bugsc.data.ExternalLinks
import com.euedrc.bugsc.data.UserSharing
import platform.Foundation.NSBundle
import platform.Foundation.NSThread
import platform.UIKit.*

actual fun platformCopyText(text: String): Boolean = IosUserServices().copy(text)

/** UI entry points; no credentials or service configuration enter a share payload implicitly. */
class IosUserServices : ExternalLinks, ClipboardAccess, UserSharing, DiagnosticExport {
    override fun open(url: String): Boolean = platformOpenUrl(url)
    override fun copy(text: String): Boolean {
        check(NSThread.isMainThread) { "Clipboard requires the main thread" }
        UIPasteboard.generalPasteboard.string = text
        return true
    }
    override fun share(text: String): Boolean {
        check(NSThread.isMainThread) { "Sharing requires the main thread" }
        var presenter = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return false
        while (presenter.presentedViewController != null) presenter = presenter.presentedViewController!!
        val controller = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
        controller.popoverPresentationController?.sourceView = presenter.view
        presenter.presentViewController(controller, animated = true, completion = null)
        return true
    }
    override suspend fun export(): ByteArray {
        val version = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "unknown"
        return "SCMobiGlas iOS\nVersion: $version\nNo account or service data included.\n".encodeToByteArray()
    }
}
