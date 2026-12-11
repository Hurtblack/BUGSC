@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import platform.Foundation.*

internal actual fun catalogDatabasePath(): String {
    val cache = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
    val directory = "$cache/SCMobiGlas/catalog"
    NSFileManager.defaultManager.createDirectoryAtPath(directory, true, null, null)
    return "$directory/catalog.sqlite"
}

internal actual fun Throwable.isCatalogDriverLinkageError(): Boolean = false
