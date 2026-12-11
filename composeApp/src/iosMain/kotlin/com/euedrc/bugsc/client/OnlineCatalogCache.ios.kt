@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import platform.CoreCrypto.CC_SHA256
import platform.Foundation.*
import platform.posix.*

internal actual fun platformOnlineCatalogShipCache(): OnlineCatalogShipCache {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
    val namespace = IosSessionHooks.newsCacheNamespaceForAcceptance
    if (namespace != null && !Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(namespace)) return object : OnlineCatalogShipCache {
        override suspend fun read(id: String): OnlineCatalogCachedShip? = error("目录缓存空间无效")
        override suspend fun prepareWrite(id: String, value: OnlineCatalogCachedShip): OnlineCatalogCacheWrite = error("目录缓存空间无效")
    }
    return IosOnlineCatalogShipCache("$base/SCMobiGlas/online_ship_records" + namespace?.let { "/acceptance-${it.lowercase()}" }.orEmpty())
}

internal class IosOnlineCatalogShipCache(private val directory: String) : OnlineCatalogShipCache {
    private fun target(id: String): String {
        val bytes = id.encodeToByteArray()
        require(bytes.isNotEmpty())
        val digest = ByteArray(32)
        bytes.usePinned { input -> digest.usePinned { output -> CC_SHA256(input.addressOf(0), bytes.size.toUInt(), output.addressOf(0).reinterpret()) } }
        return "$directory/${digest.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }}.json"
    }
    override suspend fun read(id: String): OnlineCatalogCachedShip? = withContext(Dispatchers.Default) {
        val file = open(target(id), O_RDONLY or O_NONBLOCK)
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
            OnlineCatalogShipCodec.decode(raw).also { require(it.record.identity.id == id) }
        } finally { close(file) }
    }
    override suspend fun prepareWrite(id: String, value: OnlineCatalogCachedShip): OnlineCatalogCacheWrite {
        var temporary: String? = null
        try {
            return withContext(Dispatchers.Default) {
                require(value.record.identity.id == id)
                val destination = target(id)
                val bytes = OnlineCatalogShipCodec.encode(value).encodeToByteArray()
                val files = NSFileManager.defaultManager
                check(files.createDirectoryAtPath(directory, true, null, null))
                val temp = "$directory/ship-${NSUUID.UUID().UUIDString}.tmp"
                temporary = temp
                val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
                check(data.writeToFile(temp, false))
                object : OnlineCatalogCacheWrite {
                    override fun commit() { check(rename(temp, destination) == 0) }
                    override suspend fun discard() { withContext(Dispatchers.Default) { files.removeItemAtPath(temp, null); Unit } }
                }
            }
        } catch (failure: Exception) {
            withContext(NonCancellable + Dispatchers.Default) { temporary?.let { NSFileManager.defaultManager.removeItemAtPath(it, null) } }
            throw failure
        }
    }
}
