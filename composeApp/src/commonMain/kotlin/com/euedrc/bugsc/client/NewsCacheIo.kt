package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.InvalidNewsCacheEncoding
import com.euedrc.bugsc.news.NEWS_FIRST_PAGE_CACHE_MAX_BYTES
import com.euedrc.bugsc.news.NewsCacheTooLarge

/** [read] reads into the requested slice or returns -1 at EOF. Read at most one byte past the budget. */
internal fun readNewsCache(read: (buffer: ByteArray, offset: Int, byteCount: Int) -> Int): String {
    val maximum = NEWS_FIRST_PAGE_CACHE_MAX_BYTES
    var data = ByteArray(8 * 1024)
    var size = 0
    while (true) {
        if (size == data.size) data = data.copyOf(minOf(maximum + 1, size * 2))
        val count = read(data, size, data.size - size)
        if (count == -1) break
        check(count in 1..(data.size - size)) { "资讯缓存读取无效" }
        size += count
        if (size > maximum) throw NewsCacheTooLarge()
    }
    return try {
        data.decodeToString(endIndex = size, throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        throw InvalidNewsCacheEncoding()
    }
}

internal fun encodeNewsCache(raw: String): ByteArray {
    if (raw.length > NEWS_FIRST_PAGE_CACHE_MAX_BYTES) throw NewsCacheTooLarge()
    val bytes = raw.encodeToByteArray()
    if (bytes.size > NEWS_FIRST_PAGE_CACHE_MAX_BYTES) throw NewsCacheTooLarge()
    return bytes
}
