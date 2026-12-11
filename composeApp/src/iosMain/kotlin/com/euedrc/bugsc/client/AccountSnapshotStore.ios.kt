@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.*
import platform.posix.memcpy

internal actual fun platformAccountSnapshotStore(): AccountSnapshotStore = object : AccountSnapshotStore {
    private fun directory(): String {
        val namespace = IosSessionHooks.credentialNamespaceForAcceptance
        require(namespace == null || Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(namespace))
        val suffix = namespace?.let { "/acceptance-${it.lowercase()}" }.orEmpty()
        return (NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String) + "/SCMobiGlas/accounts$suffix"
    }
    override suspend fun read(): String? = withContext(Dispatchers.Default) {
        val path = "${directory()}/rsi-snapshot.json"
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return@withContext null
        val data = NSData.dataWithContentsOfFile(path) ?: error("Cannot read account snapshot")
        check(data.length <= 4uL * 1024uL * 1024uL)
        val bytes = ByteArray(data.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        bytes.decodeToString(throwOnInvalidSequence = true)
    }
    override suspend fun replace(value: String?): Unit = withContext(Dispatchers.Default) {
        val path = "${directory()}/rsi-snapshot.json"
        if (value == null) {
            if (NSFileManager.defaultManager.fileExistsAtPath(path)) check(NSFileManager.defaultManager.removeItemAtPath(path, null))
        } else {
            check(NSFileManager.defaultManager.createDirectoryAtPath(directory(), true, null, null))
            @Suppress("CAST_NEVER_SUCCEEDS")
            check((value as NSString).writeToFile(path, true, NSUTF8StringEncoding, null))
        }
    }
}
