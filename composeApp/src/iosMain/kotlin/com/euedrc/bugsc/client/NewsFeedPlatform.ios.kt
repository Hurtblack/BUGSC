@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.NewsCacheStorage
import com.euedrc.bugsc.news.NewsCacheWrite
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.*
import platform.posix.EINTR
import platform.posix.ENOENT
import platform.posix.O_NONBLOCK
import platform.posix.O_RDONLY
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.close
import platform.posix.fstat
import platform.posix.open
import platform.posix.posix_errno
import platform.posix.read
import platform.posix.rename
import platform.posix.stat

private val acceptanceUuid = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

internal actual fun platformNewsCacheStorage(): NewsCacheStorage =
    IosNewsCacheStorage(iosNewsCacheDirectory(IosSessionHooks.newsCacheNamespaceForAcceptance))

internal fun iosNewsCacheDirectory(acceptanceNamespace: String?): String {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
    val directory = "$base/SCMobiGlas/news"
    return acceptanceNamespace?.takeIf(acceptanceUuid::matches)
        ?.let { "$directory/acceptance-${it.lowercase()}" } ?: directory
}

internal class IosNewsCacheStorage(private val directory: String) : NewsCacheStorage {
    private val target = "$directory/first_page.json"

    override suspend fun readCache(): String? = withContext(Dispatchers.Default) {
        val file = open(target, O_RDONLY or O_NONBLOCK)
        if (file < 0) {
            if (posix_errno() == ENOENT) return@withContext null
            error("无法读取资讯缓存")
        }
        try {
            memScoped {
                val info = alloc<stat>()
                check(fstat(file, info.ptr) == 0 && (info.st_mode.toInt() and S_IFMT) == S_IFREG) {
                    "无法读取资讯缓存"
                }
            }
            readNewsCache { buffer, offset, count ->
                val received = buffer.usePinned { bytes ->
                    var result: Long
                    do {
                        result = read(file, bytes.addressOf(offset), count.toULong())
                    } while (result < 0 && posix_errno() == EINTR)
                    result
                }
                check(received >= 0) { "无法读取资讯缓存" }
                if (received == 0L) -1 else received.toInt()
            }
        } finally {
            close(file)
        }
    }

    override suspend fun prepareWrite(raw: String): NewsCacheWrite = withContext(Dispatchers.Default) {
        val bytes = encodeNewsCache(raw)
        val fileManager = NSFileManager.defaultManager
        check(fileManager.createDirectoryAtPath(directory, true, null, null)) { "无法创建资讯缓存目录" }
        val temporary = "$directory/first_page-${NSUUID.UUID().UUIDString}.tmp"
        val data = if (bytes.isEmpty()) NSData() else bytes.usePinned {
            NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong())
        }
        if (!data.writeToFile(temporary, false)) {
            fileManager.removeItemAtPath(temporary, null)
            error("无法写入资讯缓存")
        }
        object : NewsCacheWrite {
            override fun commit() {
                check(rename(temporary, target) == 0) { "无法替换资讯缓存" }
            }

            override suspend fun discard() {
                withContext(Dispatchers.Default) { fileManager.removeItemAtPath(temporary, null) }
            }
        }
    }
}

internal actual fun formatNewsTimestamp(epochMillis: Long): String = NSDateFormatter().apply {
    dateFormat = "yyyy-MM-dd HH:mm"
}.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMillis / 1_000.0))
