@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.*
import platform.posix.memcpy

internal actual fun clientBuildInfo(): ClientBuildInfo {
    fun value(key: String) = NSBundle.mainBundle.objectForInfoDictionaryKey(key) as? String ?: "unknown"
    return ClientBuildInfo("iOS", value("CFBundleShortVersionString"), value("CFBundleVersion"))
}
internal actual fun localDiagnosticDay(): String = NSDateFormatter().apply {
    locale = NSLocale("en_US_POSIX")
    timeZone = NSTimeZone.localTimeZone
    dateFormat = "yyyy-MM-dd"
}.stringFromDate(NSDate())

internal actual fun platformDiagnosticStorage(): DiagnosticStorage = object : DiagnosticStorage {
    private fun directory(): String {
        val root = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
        return "$root/SCMobiGlas/diagnostics"
    }
    override suspend fun read(day: String): String? = withContext(Dispatchers.Default) {
        val path = "${directory()}/$day.json"
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return@withContext null
        val data = NSData.dataWithContentsOfFile(path) ?: error("Cannot read diagnostic log")
        check(data.length <= 128uL * 1024uL)
        val bytes = ByteArray(data.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        bytes.decodeToString(throwOnInvalidSequence = true)
    }
    override suspend fun replace(day: String, text: String): Unit = withContext(Dispatchers.Default) {
        check(NSFileManager.defaultManager.createDirectoryAtPath(directory(), true, null, null))
        @Suppress("CAST_NEVER_SUCCEEDS")
        check((text as NSString).writeToFile("${directory()}/$day.json", true, NSUTF8StringEncoding, null))
    }
    override suspend fun prune(day: String): Unit = withContext(Dispatchers.Default) {
        val directory = directory()
        if (!NSFileManager.defaultManager.fileExistsAtPath(directory)) return@withContext
        val names = NSFileManager.defaultManager.contentsOfDirectoryAtPath(directory, null) ?: error("Cannot list diagnostic logs")
        for (name in names.filterIsInstance<String>()) {
            if (Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}\\.json").matches(name) && name != "$day.json") {
                check(NSFileManager.defaultManager.removeItemAtPath("$directory/$name", null))
            }
        }
    }
}
internal actual fun platformShareSupportText(text: String): Boolean = IosUserServices().share(text)

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
internal actual val showBugTool get() = kotlin.native.Platform.isDebugBinary && "--test-retained-bug-tool" in platform.Foundation.NSProcessInfo.processInfo.arguments
internal actual val isIosClient = true
