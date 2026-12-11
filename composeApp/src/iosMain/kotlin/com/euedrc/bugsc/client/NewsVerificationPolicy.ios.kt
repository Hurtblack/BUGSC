@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.euedrc.bugsc.client

import kotlinx.cinterop.useContents
import platform.Foundation.NSURLComponents

internal actual fun platformNewsVerificationOrigin(raw: String): NewsVerificationOrigin? {
    val url = NSURLComponents.componentsWithString(raw) ?: return null
    val scheme = url.scheme ?: return null
    val host = url.percentEncodedHost ?: return null
    if (url.percentEncodedUser != null || url.percentEncodedPassword != null) return null
    val port = url.port?.let { it.stringValue.toIntOrNull() ?: return null }
    if (port == null && url.rangeOfPort.useContents { length > 0uL }) return null
    return NewsVerificationOrigin(scheme, host, port)
}
