@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.*
import platform.posix.memcpy
import platform.UIKit.UIApplication
import platform.Security.*
import platform.CoreFoundation.*
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFTypeRefVar
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

actual fun platformOpenUrl(url: String): Boolean {
    val target = NSURL.URLWithString(url) ?: return false
    return UIApplication.sharedApplication.openURL(target)
}

actual suspend fun platformOpenUrlAwait(url: String): Boolean = suspendCancellableCoroutine { continuation ->
    val target = NSURL.URLWithString(url)
    if (target == null || (!target.scheme.equals("https", true) && !target.scheme.equals("http", true)) || target.host.isNullOrBlank()) {
        continuation.resume(false)
    } else {
        UIApplication.sharedApplication.openURL(target, options = emptyMap<Any?, Any>(), completionHandler = { opened ->
            IosSessionHooks.originalOpenResult?.invoke(opened)
            if (continuation.isActive) continuation.resume(opened)
        })
    }
}

private const val KEYCHAIN_ACCOUNT = "session"

actual fun secureLoadRsiSession(): String? {
    if (IosSessionHooks.failCredentialReadsForAcceptance) error("Credential read unavailable")
    return IosCredentialStore().read("rsi")
}
actual fun secureSaveRsiSession(value: String) = IosCredentialStore().write("rsi", value)
actual fun secureClearRsiSession() = IosCredentialStore().clear("rsi")
actual fun secureLoadScmSession(): String? = IosCredentialStore().read("scm")
actual fun secureSaveScmSession(value: String) = IosCredentialStore().write("scm", value)
actual fun secureClearScmSession() = IosCredentialStore().clear("scm")
actual fun platformNewDeviceId(): String = NSUUID.UUID().UUIDString

internal fun securityObject(value: CFTypeRef?): Any = CFBridgingRelease(CFRetain(value))!!

internal inline fun <T> withSecurityDictionary(values: Map<Any, Any>, block: (CFDictionaryRef) -> T): T {
    val dictionary: CFDictionaryRef = CFBridgingRetain(values)!!.reinterpret()
    return try { block(dictionary) } finally { CFRelease(dictionary) }
}

private fun sessionQuery(service: String): Map<Any, Any> = mapOf(
    securityObject(kSecClass) to securityObject(kSecClassGenericPassword),
    securityObject(kSecAttrService) to service,
    securityObject(kSecAttrAccount) to KEYCHAIN_ACCOUNT,
)

private fun loadSecureSession(service: String): String? = memScoped {
    val result = alloc<CFTypeRefVar>()
    result.value = null
    val query = sessionQuery(service) + mapOf(
        securityObject(kSecMatchLimit) to securityObject(kSecMatchLimitOne),
    )
    val status = withSecurityDictionary(query) { base ->
        val nativeQuery = CFDictionaryCreateMutableCopy(null, 0, base)
            ?: error("Keychain query allocation failed")
        try {
            // Kotlin's Objective-C bridge boxes Boolean as NSNumber, not CFBoolean.
            // Insert the original CF constant after crossing the bridge.
            CFDictionarySetValue(nativeQuery, kSecReturnData, kCFBooleanTrue)
            SecItemCopyMatching(nativeQuery, result.ptr)
        } finally { CFRelease(nativeQuery) }
    }
    if (status == errSecItemNotFound) return@memScoped null
    check(status == errSecSuccess) { "Keychain read failed: $status" }
    val data = CFBridgingRelease(result.value) as? NSData ?: error("Keychain data invalid")
    data.toUtf8()
}

private fun saveSecureSession(service: String, value: String) {
    val attributes = mapOf(securityObject(kSecValueData) to value.encodeToByteArray().toNSData())
    val status = withSecurityDictionary(sessionQuery(service)) { query ->
        withSecurityDictionary(attributes) { SecItemUpdate(query, it) }
    }
    if (status == errSecItemNotFound) {
        val added = withSecurityDictionary(sessionQuery(service) + attributes) { SecItemAdd(it, null) }
        check(added == errSecSuccess) { "Keychain write failed: $added" }
    } else check(status == errSecSuccess) { "Keychain update failed: $status" }
}

private fun clearSecureSession(service: String) {
    val status = withSecurityDictionary(sessionQuery(service)) { SecItemDelete(it) }
    check(status == errSecSuccess || status == errSecItemNotFound) { "Keychain delete failed: $status" }
}

internal fun ByteArray.toNSData(): NSData = if (isEmpty()) NSData() else usePinned { pinned ->
    NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
}

private fun NSData.toUtf8(): String {
    return decodeCredentialUtf8(toByteArraySafe())
}

private fun NSData.toByteArraySafe(): ByteArray = ByteArray(length.toInt()).also { output ->
    if (output.isNotEmpty()) output.usePinned { memcpy(it.addressOf(0), bytes, length) }
}

/** Namespaced adapter; only known session accounts can access these Keychain services. */
class IosCredentialStore internal constructor(
    private val namespace: IosCredentialNamespace,
) : com.euedrc.bugsc.data.CredentialStore {
    constructor() : this(IosCredentialNamespace(IosSessionHooks.credentialNamespaceForAcceptance))

    override fun read(account: String) = loadSecureSession(namespace.service(account))
    override fun write(account: String, value: String) = saveSecureSession(namespace.service(account), value)
    override fun clear(account: String) = clearSecureSession(namespace.service(account))
}
