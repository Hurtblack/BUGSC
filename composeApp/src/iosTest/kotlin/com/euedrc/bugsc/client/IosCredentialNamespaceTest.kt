package com.euedrc.bugsc.client

import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class IosCredentialNamespaceTest {
    @Test fun ordinaryServicesRetainTheirExistingNames() {
        val ordinary = IosCredentialNamespace(null)

        assertEquals("com.euedrc.scmobiglas.rsi", ordinary.service("rsi"))
        assertEquals("com.euedrc.scmobiglas.scm", ordinary.service("scm"))
    }

    @Test fun acceptanceServicesAreDistinctByUuidAndAccount() {
        val firstId = "8c13622d-09af-4d8e-a811-13ee8786fd0c"
        val secondId = "d558a8ee-ef9a-4aed-bdf7-707943271fe7"
        val first = isolatedNamespace(firstId)
        val second = isolatedNamespace(secondId)
        val uppercase = isolatedNamespace(firstId.uppercase())

        val services = setOf(
            first.service("rsi"),
            first.service("scm"),
            second.service("rsi"),
            second.service("scm"),
        )
        assertEquals(4, services.size)
        assertEquals(first.service("rsi"), uppercase.service("rsi"))
        assertEquals(first.service("scm"), uppercase.service("scm"))
    }

    @Test fun invalidAcceptanceNamespacesAreRejected() {
        val malformed = listOf(
            "",
            "../",
            "junk",
            " 8c13622d-09af-4d8e-a811-13ee8786fd0c",
            "8c13622d-09af-4d8e-a811-13ee8786fd0c\n",
        )

        for (value in malformed) {
            assertFailsWith<IllegalArgumentException> { IosCredentialNamespace(value) }
        }
    }

    @Test fun unsupportedAccountCannotSelectAService() {
        val namespace = IosCredentialNamespace("8c13622d-09af-4d8e-a811-13ee8786fd0c")

        assertFailsWith<IllegalStateException> { namespace.service("com.euedrc.scmobiglas.rsi") }
    }

    @Test fun keychainRoundTripIsIsolatedByAcceptanceUuidAndAccount() {
        val firstId = NSUUID().UUIDString
        val secondId = NSUUID().UUIDString
        assertNotEquals(firstId, secondId)
        val first = IosCredentialStore(isolatedNamespace(firstId))
        val second = IosCredentialStore(isolatedNamespace(secondId))
        val reopened = IosCredentialStore(isolatedNamespace(firstId.lowercase()))

        try {
            first.write("rsi", "fixture-first-rsi")
            first.write("scm", "fixture-first-scm")

            assertTrue(first.read("rsi") == "fixture-first-rsi", "RSI should round trip in its scope")
            assertTrue(reopened.read("rsi") == "fixture-first-rsi", "RSI should survive reopening its scope")
            assertTrue(reopened.read("scm") == "fixture-first-scm", "SCM should survive reopening its scope")
            assertTrue(second.read("rsi") == null, "Second scope should begin without RSI credentials")
            assertTrue(second.read("scm") == null, "Second scope should begin without SCM credentials")

            second.write("rsi", "fixture-second-rsi")
            reopened.clear("rsi")

            assertTrue(first.read("rsi") == null, "Clear should remove RSI from the first scope")
            assertTrue(first.read("scm") == "fixture-first-scm", "Clear should preserve SCM in the first scope")
            assertTrue(second.read("rsi") == "fixture-second-rsi", "Clear should preserve RSI in the second scope")
        } finally {
            try {
                clearScope(first)
            } finally {
                clearScope(second)
            }
        }
    }

    private fun isolatedNamespace(id: String): IosCredentialNamespace {
        val namespace = IosCredentialNamespace(id)
        assertEquals("com.euedrc.scmobiglas.rsi.acceptance-${id.lowercase()}", namespace.service("rsi"))
        assertEquals("com.euedrc.scmobiglas.scm.acceptance-${id.lowercase()}", namespace.service("scm"))
        return namespace
    }

    private fun clearScope(store: IosCredentialStore) {
        try {
            store.clear("rsi")
        } finally {
            store.clear("scm")
        }
    }
}
