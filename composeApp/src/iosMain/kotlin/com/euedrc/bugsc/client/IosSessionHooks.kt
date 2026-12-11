@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import platform.Foundation.NSURLSessionConfiguration

/** Optional host injection, installed before creating sessions. No-op in ordinary hosts. */
object IosSessionHooks {
    var businessAcceptanceEvent: ((String, Int) -> Unit)? = null
    var failCredentialReadsForAcceptance: Boolean = false
    var credentialNamespaceForAcceptance: String? = null
    var timerNamespaceForAcceptance: String? = null
    var newsCacheNamespaceForAcceptance: String? = null
    var newsVerificationPortForAcceptance: Int? = null
    var newsVerificationNavigationForAcceptance: ((String, Boolean, Boolean, Boolean) -> Unit)? = null
    var originalOpenResult: ((Boolean) -> Unit)? = null
    var readerVisibleLine: ((String, Int, Int) -> Unit)? = null
    var configure: ((NSURLSessionConfiguration) -> Unit)? = null
    var completionFailure: ((String, String, Long) -> Unit)? = null
}
