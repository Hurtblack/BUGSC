package com.euedrc.bugsc.client

import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class IosQueryToolSettingsTest {
    @Test fun prefixKeepsOrdinarySettingsAndCanonicalizesOnlyValidAcceptanceUuid() {
        val namespace = "12345678-ABCD-1234-ABCD-123456789ABC"
        assertEquals("scmobiglas_query_tools_", iosQueryToolSettingsPrefix(null))
        assertEquals(iosQueryToolSettingsPrefix(namespace.lowercase()), iosQueryToolSettingsPrefix(namespace))
        assertNotEquals(iosQueryToolSettingsPrefix(null), iosQueryToolSettingsPrefix(namespace))
        for (invalid in listOf("", "../../ordinary", "123", "$namespace-extra")) {
            assertFailsWith<IllegalArgumentException> { iosQueryToolSettingsPrefix(invalid) }
        }
    }

    @Test fun independentAcceptanceSettingsCaptureTheirNamespaceAndNeverFallback() {
        val previous = IosSessionHooks.newsCacheNamespaceForAcceptance
        val first = NSUUID.UUID().UUIDString
        val second = NSUUID.UUID().UUIDString
        val key = "settings-test-${NSUUID.UUID().UUIDString}"
        val defaults = NSUserDefaults.standardUserDefaults
        try {
            IosSessionHooks.newsCacheNamespaceForAcceptance = first
            val a = platformQueryToolSettings()
            a.write(key, "first-value")
            IosSessionHooks.newsCacheNamespaceForAcceptance = second
            val b = platformQueryToolSettings()
            assertNull(b.read(key))
            b.write(key, "second-value")
            assertEquals("first-value", a.read(key))
            assertEquals("second-value", b.read(key))
            IosSessionHooks.newsCacheNamespaceForAcceptance = "invalid"
            // Creating the factory is safe for composition; operations report the invalid configuration.
            val invalid = platformQueryToolSettings()
            assertFailsWith<IllegalStateException> { invalid.read(key) }
            assertFailsWith<IllegalStateException> { invalid.write(key, "must-not-save") }
            assertEquals("first-value", a.read(key))
            assertEquals("second-value", b.read(key))
        } finally {
            defaults.removeObjectForKey(iosQueryToolSettingsPrefix(first) + key)
            defaults.removeObjectForKey(iosQueryToolSettingsPrefix(second) + key)
            defaults.synchronize()
            IosSessionHooks.newsCacheNamespaceForAcceptance = previous
        }
    }
}
