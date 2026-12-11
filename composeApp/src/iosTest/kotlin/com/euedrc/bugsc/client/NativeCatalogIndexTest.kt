@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import kotlinx.coroutines.runBlocking
import platform.Foundation.*
import kotlin.test.*

class NativeCatalogIndexTest {
    @Test fun realDriverReopensIsolatedDatabase() = runBlocking {
        val directory = NSTemporaryDirectory() + "/catalog-" + NSUUID().UUIDString
        check(NSFileManager.defaultManager.createDirectoryAtPath(directory, true, null, null))
        try {
            val path = "$directory/index.sqlite"
            val rows = listOf(CatalogIndexRow("one", "summary", "detail"))
            assertEquals(listOf("summary"), CatalogDiskIndex(path).summaries("missions", "sig") { rows })
            assertEquals("detail", CatalogDiskIndex(path).detail("missions", "sig", "one") { error("source read") })
            Unit
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(directory, null)
        }
    }
}
