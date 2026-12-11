@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import kotlinx.coroutines.*
import platform.Foundation.*
import platform.posix.*

internal fun iosOnlineCatalogEntryDirectory(base: String, namespace: String?): String? {
    if (namespace != null && !Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(namespace)) return null
    return "$base/SCMobiGlas/online_catalog_entries" + namespace?.let { "/acceptance-${it.lowercase()}" }.orEmpty()
}

internal actual fun platformOnlineCatalogEntryCache(): OnlineCatalogEntryCache {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String
    val namespace = IosSessionHooks.newsCacheNamespaceForAcceptance
    val directory = base?.let { iosOnlineCatalogEntryDirectory(it, namespace) }
    if (directory == null) return object : OnlineCatalogEntryCache {
        override suspend fun read(kind: OnlineCatalogEntryKind): OnlineCatalogEntrySnapshot? = error("在线目录缓存空间无效")
        override suspend fun prepareWrite(kind: OnlineCatalogEntryKind, value: OnlineCatalogEntrySnapshot): OnlineCatalogCacheWrite = error("在线目录缓存空间无效")
    }
    return IosOnlineCatalogEntryCache(directory)
}

internal class IosOnlineCatalogEntryCache(private val directory: String) : OnlineCatalogEntryCache {
    private fun target(kind: OnlineCatalogEntryKind) = "$directory/${kind.name}.json"
    override suspend fun read(kind: OnlineCatalogEntryKind): OnlineCatalogEntrySnapshot? = withContext(Dispatchers.Default) {
        val file = open(target(kind), O_RDONLY or O_NONBLOCK)
        if (file < 0) { if (posix_errno() == ENOENT) return@withContext null; error("目录缓存读取失败") }
        try {
            memScoped {
                val info = alloc<stat>()
                check(fstat(file, info.ptr) == 0 && (info.st_mode.toInt() and S_IFMT) == S_IFREG)
            }
            val raw = readOnlineCatalogCache { buffer, offset, count ->
                val received = buffer.usePinned {
                    var result: Long
                    do { result = read(file, it.addressOf(offset), count.toULong()) } while (result < 0 && posix_errno() == EINTR)
                    result
                }
                check(received >= 0)
                if (received == 0L) -1 else received.toInt()
            }
            OnlineCatalogEntryCodec.decode(kind, raw)
        } finally { close(file) }
    }
    override suspend fun prepareWrite(kind: OnlineCatalogEntryKind, value: OnlineCatalogEntrySnapshot): OnlineCatalogCacheWrite {
        var temporary: String? = null
        try {
            return withContext(Dispatchers.Default) {
                val bytes = OnlineCatalogEntryCodec.encode(kind, value).encodeToByteArray()
                val files = NSFileManager.defaultManager
                check(files.createDirectoryAtPath(directory, true, null, null))
                val temp = "$directory/entry-${NSUUID.UUID().UUIDString}.tmp"
                temporary = temp
                val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
                check(data.writeToFile(temp, false))
                object : OnlineCatalogCacheWrite {
                    override fun commit() { check(rename(temp, target(kind)) == 0) }
                    override suspend fun discard() { withContext(Dispatchers.Default) { files.removeItemAtPath(temp, null); Unit } }
                }
            }
        } catch (failure: Exception) {
            withContext(NonCancellable + Dispatchers.Default) { temporary?.let { NSFileManager.defaultManager.removeItemAtPath(it, null) } }
            throw failure
        }
    }
}
