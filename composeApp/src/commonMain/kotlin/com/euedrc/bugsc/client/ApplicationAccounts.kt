package com.euedrc.bugsc.client

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex

// Host entry points run on the UI thread. An activity/view-controller recreation attaches to
// the same process-lifetime account owner and queue, including a pending logout or failed clear.
internal object ApplicationAccounts {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val rsiStoreQueue = Mutex()
    private val scmStoreQueue = Mutex()
    private val pendingClears = PendingAccountClears()
    private val snapshotQueue = Mutex()
    private val snapshots by lazy { platformAccountSnapshotStore() }
    private var active: AccountSessionOwner? = null
    /** Presentation only; never creates/restores an account or gates an anonymous request. */
    fun scmSignedIn(catalog: ClientCatalogService): Boolean =
        active?.takeIf { it.services.catalog === catalog }?.scm?.session?.isLoggedIn == true

    fun forServices(services: ClientOnlineServices): AccountSessionOwner {
        active?.let { previous ->
            if (previous.services === services) return previous
            previous.retire()
        }
        return AccountSessionOwner(scope, OfficialRsiAccountService, services, PlatformAccountCredentials,
            ::platformClearScope, rsiStoreQueue, scmStoreQueue, pendingClears, snapshots, snapshotQueue).also {
            active = it
            it.restore()
        }
    }
}
