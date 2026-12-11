@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.euedrc.bugsc.client

import platform.Foundation.NSURL

internal actual fun platformIsNewsOriginalUrl(raw: String): Boolean {
    val url = NSURL.URLWithString(raw) ?: return false
    return url.absoluteString == raw && (url.scheme.equals("https", true) || url.scheme.equals("http", true)) &&
        !url.host.isNullOrBlank() && url.user == null && url.password == null &&
        '@' !in raw.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }
}

internal actual fun reportNewsReaderVisibleLine(blockKey: String, start: Int, end: Int) {
    IosSessionHooks.readerVisibleLine?.invoke(blockKey, start, end)
}
