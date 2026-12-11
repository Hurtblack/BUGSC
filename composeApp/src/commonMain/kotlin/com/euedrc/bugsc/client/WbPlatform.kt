package com.euedrc.bugsc.client

import com.euedrc.bugsc.wb.WbTransport

expect fun platformWbTransport(): WbTransport
expect suspend fun platformReadWbCache(): String?
expect suspend fun platformWriteWbCache(text: String)
expect fun wbGeneratedAt(): String
expect suspend fun platformWbThumbnail(url: String): ByteArray
