package com.euedrc.bugsc.client

import kotlin.test.*

class IosOnlineCatalogEntryCacheTest {
    @Test fun acceptanceCacheNeverFallsBackToAnOrdinaryDirectoryForInvalidNamespace() {
        assertEquals("/base/SCMobiGlas/online_catalog_entries", iosOnlineCatalogEntryDirectory("/base", null))
        assertEquals("/base/SCMobiGlas/online_catalog_entries/acceptance-00000000-0000-0000-0000-00000000000a", iosOnlineCatalogEntryDirectory("/base", "00000000-0000-0000-0000-00000000000A"))
        assertNull(iosOnlineCatalogEntryDirectory("/base", "../ordinary"))
        assertNull(iosOnlineCatalogEntryDirectory("/base", ""))
    }
}
