package com.euedrc.bugsc.client

/** Reject before allocating/copying a chunk, even when Content-Length is absent or wrong. */
internal class ShipImageReceivePolicy(private val limit: Int = SHIP_IMAGE_MAX_BYTES) {
    init { require(limit >= 0) }
    var receivedBytes: Int = 0
        private set
    fun acceptDeclaredLength(length: Long): Boolean = length == -1L || length in 0..limit.toLong()
    fun acceptChunk(size: Long): Boolean {
        if (size < 0 || size > limit.toLong() - receivedBytes) return false
        receivedBytes += size.toInt()
        return true
    }
}

/** Redirects are deliberately declined, so no unvalidated next hop is ever requested. */
internal fun shipImageTargetAllowed(scheme: String?, host: String?, user: String?, redirect: Boolean): Boolean =
    !redirect && scheme == "https" && host?.lowercase() in shipImageHosts && user == null
