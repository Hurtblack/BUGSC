@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.euedrc.bugsc.client

import com.euedrc.bugsc.news.InvalidNewsCacheEncoding
import com.euedrc.bugsc.news.NewsCacheTooLarge
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.writeToFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosNewsCacheStorageTest {
    @Test fun isolatedCacheStagesAndReopensWithoutChangingThePreviousRecordOnFailure(): Unit = runBlocking {
        val uuid = NSUUID.UUID().UUIDString
        val defaultDirectory = iosNewsCacheDirectory(null)
        val fixture = iosNewsCacheDirectory(uuid)
        assertEquals("$defaultDirectory/acceptance-${uuid.lowercase()}", fixture)
        assertEquals(defaultDirectory, iosNewsCacheDirectory("../unowned-directory"))
        val storage = IosNewsCacheStorage(fixture)
        val reopened = IosNewsCacheStorage(fixture)
        val first = """{"cachedAt":1,"items":[]}"""
        val second = """{"cachedAt":2,"items":[]}"""
        try {
            assertNull(storage.readCache())
            val initial = storage.prepareWrite(first)
            assertNull(reopened.readCache())
            initial.commit()
            initial.discard()
            assertEquals(first, reopened.readCache())

            val abandoned = storage.prepareWrite(second)
            abandoned.discard()
            assertFails { abandoned.commit() }
            assertEquals(first, reopened.readCache())

            val next = storage.prepareWrite(second)
            assertEquals(first, reopened.readCache())
            next.commit()
            next.discard()
            assertEquals(second, reopened.readCache())
            assertEquals(listOf("first_page.json"), NSFileManager.defaultManager.contentsOfDirectoryAtPath(fixture, null))

            val target = "$fixture/first_page.json"
            writeBytes(target, byteArrayOf(0xC3.toByte()))
            assertFailsWith<InvalidNewsCacheEncoding> { reopened.readCache() }
            assertTrue(NSFileManager.defaultManager.removeItemAtPath(target, null))
            assertTrue(NSFileManager.defaultManager.createDirectoryAtPath(target, false, null, null))
            assertFalse(assertFails { reopened.readCache() } is InvalidNewsCacheEncoding)
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(fixture, null)
        }
    }

    @Test fun boundsCacheReadsByUtf8Bytes(): Unit = runBlocking {
        val fixture = iosNewsCacheDirectory(NSUUID.UUID().UUIDString)
        val target = "$fixture/first_page.json"
        val storage = IosNewsCacheStorage(fixture)
        val bytesAtLimit = ByteArray(8 * 1024 * 1024) { 'a'.code.toByte() }
        try {
            assertTrue(NSFileManager.defaultManager.createDirectoryAtPath(fixture, true, null, null))
            writeBytes(target, bytesAtLimit)
            assertEquals(bytesAtLimit.size, storage.readCache()?.length)
            writeBytes(target, bytesAtLimit + 'b'.code.toByte())
            assertFailsWith<NewsCacheTooLarge> { storage.readCache() }
            assertTrue(NSFileManager.defaultManager.fileExistsAtPath(target))
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(fixture, null)
        }
    }

    @Test fun rejectsOversizeUtf8WritesBeforeStagingAndKeepsThePreviousFile(): Unit = runBlocking {
        val fixture = iosNewsCacheDirectory(NSUUID.UUID().UUIDString)
        val target = "$fixture/first_page.json"
        val previous = """{"cachedAt":2,"items":[]}"""
        val tooLarge = "界".repeat(8 * 1024 * 1024 / 3 + 1)
        val storage = IosNewsCacheStorage(fixture)
        try {
            assertTrue(NSFileManager.defaultManager.createDirectoryAtPath(fixture, true, null, null))
            writeBytes(target, previous.encodeToByteArray())
            assertFailsWith<NewsCacheTooLarge> { storage.prepareWrite(tooLarge) }
            assertEquals(previous, storage.readCache())
            assertEquals(listOf("first_page.json"), NSFileManager.defaultManager.contentsOfDirectoryAtPath(fixture, null))
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(fixture, null)
        }
    }

    private fun writeBytes(path: String, bytes: ByteArray) {
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        assertTrue(data.writeToFile(path, false))
    }
}
