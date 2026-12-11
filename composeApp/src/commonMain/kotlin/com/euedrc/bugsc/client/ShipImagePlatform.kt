package com.euedrc.bugsc.client

internal const val SHIP_IMAGE_MAX_BYTES = 8 * 1024 * 1024
internal val shipImageHosts = setOf("robertsspaceindustries.com", "media.robertsspaceindustries.com", "cdn.uexcorp.space", "assets.uexcorp.space")
internal expect suspend fun platformShipImage(url: String): ByteArray
