package com.euedrc.bugsc.wb

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class WbCacheFileTest {
    @Test fun failedRenamePreservesOldSnapshotAndCleansTemporaryFile() {
        val directory = Files.createTempDirectory("wb-cache-test").toFile()
        try {
            val target = File(directory, "daily_wb.json").apply { writeText("old snapshot") }
            val cache = WbCacheFile(target) { _, _ -> false }
            try { cache.writeAtomically("new snapshot"); fail("write should fail") }
            catch (_: IOException) { }
            assertEquals("old snapshot", target.readText())
            assertEquals(listOf("daily_wb.json"), directory.list()!!.toList())
        } finally { directory.deleteRecursively() }
    }
    @Test fun successfulWriteSurvivesReopening() {
        val directory = Files.createTempDirectory("wb-cache-test").toFile()
        try {
            val target = File(directory, "wb/daily_wb.json")
            WbCacheFile(target).writeAtomically("new snapshot")
            assertEquals("new snapshot", target.readText())
        } finally { directory.deleteRecursively() }
    }
}
