package com.euedrc.bugsc.client

/** Sniff the selected file; its extension and supplied MIME are not trusted. */
internal fun marketImageMime(bytes: ByteArray): String {
    fun starts(vararg values: Int) = bytes.size >= values.size && values.indices.all { bytes[it].toInt() and 255 == values[it] }
    return when {
        starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) -> "image/png"
        starts(0xff, 0xd8, 0xff) -> "image/jpeg"
        bytes.size >= 12 && bytes.copyOfRange(0, 4).decodeToString() == "RIFF" && bytes.copyOfRange(8, 12).decodeToString() == "WEBP" -> "image/webp"
        else -> error("请选择 PNG、JPEG 或 WebP 图片")
    }
}
