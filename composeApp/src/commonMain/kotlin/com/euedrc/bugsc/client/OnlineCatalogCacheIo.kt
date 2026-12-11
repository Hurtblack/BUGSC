package com.euedrc.bugsc.client

/** Fixed maximum allocation; reject excess bytes and malformed UTF-8 before parsing. */
internal fun readOnlineCatalogCache(read: (ByteArray, Int, Int) -> Int): String {
    val chunks = mutableListOf<ByteArray>()
    val buffer = ByteArray(8192)
    var size = 0
    while (true) {
        val count = read(buffer, 0, buffer.size)
        if (count < 0) break
        require(count in 1..buffer.size && count <= ONLINE_CATALOG_CACHE_MAX_BYTES - size)
        size += count
        chunks += buffer.copyOf(count)
    }
    val bytes = ByteArray(size)
    var offset = 0
    for (chunk in chunks) { chunk.copyInto(bytes, offset); offset += chunk.size }
    return bytes.decodeToString(throwOnInvalidSequence = true)
}
