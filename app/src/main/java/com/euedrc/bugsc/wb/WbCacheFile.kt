package com.euedrc.bugsc.wb

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Same-directory rename is atomic on Android. A failed rename never overwrites the old snapshot. */
internal class WbCacheFile(
    private val target: File,
    private val rename: (File, File) -> Boolean = { source, destination -> source.renameTo(destination) },
) {
    fun writeAtomically(text: String) {
        val parent = target.parentFile ?: throw IOException("WB 缓存目录无效")
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("无法创建 WB 缓存目录")
        val temporary = File.createTempFile("daily_wb-", ".tmp", parent)
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
                stream.flush()
                stream.fd.sync()
            }
            if (!rename(temporary, target)) throw IOException("无法替换 WB 缓存")
        } finally { temporary.delete() }
    }
}
