@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUUID
import kotlin.test.*

class IosShipFitStoreTest {
    @Test fun dedicatedPreferencesReopenAndReportWrongTypeWithoutTouchingOtherSettings() {
        val suite = "test.shipfit." + NSUUID().UUIDString
        val defaults = NSUserDefaults(suiteName = suite)
        try {
            defaults.setObject("unrelated", forKey = "favorites")
            val first = IosShipFitStore(defaults)
            assertTrue(first.conditionalReplace("a", null, "record-a"))
            assertTrue(first.conditionalReplace("b", null, "record-b"))
            val reopened = IosShipFitStore(NSUserDefaults(suiteName = suite))
            assertEquals("record-a", reopened.read("a"))
            assertFalse(reopened.conditionalReplace("a", null, "stale"))
            val prefKey = defaults.dictionaryRepresentation().entries.single { it.value == "record-a" }.key as String
            assertNotEquals("a", prefKey)
            defaults.setInteger(7, forKey = prefKey)
            assertTrue(defaults.synchronize())
            assertFails { first.read("a") }
            assertEquals(7L, defaults.integerForKey(prefKey))
            assertTrue(first.conditionalReplace("b", "record-b", null))
            assertNull(reopened.read("b"))
            assertEquals("unrelated", defaults.stringForKey("favorites"))
        } finally {
            defaults.removePersistentDomainForName(suite)
        }
    }
}
