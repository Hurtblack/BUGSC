@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
package com.euedrc.bugsc.client

import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.*
import platform.posix.*

internal actual fun platformGuideStore(): GuideStore {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
    val namespace = IosSessionHooks.newsCacheNamespaceForAcceptance
    if (namespace != null && !Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(namespace)) {
        return object : GuideStore {
            override suspend fun read(): String? = error("验收历史空间无效")
            override suspend fun write(text: String): Unit = error("验收历史空间无效")
        }
    }
    val suffix = namespace?.let { "/acceptance-${it.lowercase()}" }.orEmpty()
    return IosGuideStore("$base/SCMobiGlas/mobiguide$suffix")
}

internal class IosGuideStore(private val directory: String) : GuideStore {
    private val target = "$directory/history.json"

    override suspend fun read(): String? = withContext(Dispatchers.Default) {
        val file = open(target, O_RDONLY or O_NONBLOCK)
        if (file < 0) {
            if (posix_errno() == ENOENT) return@withContext null
            error("历史读取失败")
        }
        try {
            memScoped {
                val info = alloc<stat>()
                check(fstat(file, info.ptr) == 0 && (info.st_mode.toInt() and S_IFMT) == S_IFREG)
            }
            readGuideHistory { bytes, offset, count ->
                val received = bytes.usePinned {
                    var result: Long
                    do { result = read(file, it.addressOf(offset), count.toULong()) } while (result < 0 && posix_errno() == EINTR)
                    result
                }
                check(received >= 0)
                if (received == 0L) -1 else received.toInt()
            }
        } finally { close(file) }
    }

    override suspend fun write(text: String): Unit = withContext(Dispatchers.Default) {
        val bytes = text.encodeToByteArray()
        require(bytes.size <= GUIDE_HISTORY_MAX_BYTES)
        val files = NSFileManager.defaultManager
        check(files.createDirectoryAtPath(directory, true, null, null))
        val temporary = "$directory/history-${NSUUID.UUID().UUIDString}.tmp"
        try {
            val data = if (bytes.isEmpty()) NSData() else bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
            check(data.writeToFile(temporary, false))
            check(rename(temporary, target) == 0)
        } finally { files.removeItemAtPath(temporary, null) }
    }
}
