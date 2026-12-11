package com.euedrc.bugsc.client

import com.euedrc.bugsc.auth.*
import kotlinx.coroutines.*
import kotlin.coroutines.*
import kotlin.test.*

class AccountProfileCacheTest {
    private class Pending<T> {
        lateinit var continuation: Continuation<T>
        suspend fun wait(): T = suspendCoroutine { continuation = it }
    }
    private class Snapshots : AccountSnapshotStore {
        var raw: String? = null
        var failSave = false
        var readGate: Pending<String?>? = null
        override suspend fun read(): String? = readGate?.wait() ?: raw
        override suspend fun replace(value: String?) { check(!failSave); raw = value }
    }
    private class Credentials : AccountCredentialStore {
        var raw: String? = null
        var failClear = false
        override suspend fun read(scope: ServiceScope) = raw
        override suspend fun save(scope: ServiceScope, value: String) { raw = value }
        override suspend fun clear(scope: ServiceScope) { check(!failClear); raw = null }
    }
    private class Official : RsiAccountService {
        var pending: Pending<RsiCitizenProfile?>? = null
        var failProfile = false
        var profileFailure: Exception? = null
        var profileValue = RsiCitizenProfile(displayName = "Citizen", handle = "Pilot")
        var failInventory = false
        var inventoryValue = item
        override val assetActionsAvailable = true
        var assetCalls = 0
        var assetPending: Pending<RsiAssetResult>? = null
        override suspend fun login(input: RsiLoginInput) = RsiLoginOutcome.Success("ok", session(input.session.username))
        override suspend fun captcha(session: RsiSession) = byteArrayOf()
        override suspend fun inventoryPage(session: RsiSession, page: Int): RsiInventoryPage {
            check(!failInventory)
            return RsiInventoryPage(listOf(inventoryValue), false)
        }
        override suspend fun profile(session: RsiSession): RsiCitizenProfile? {
            pending?.let { return it.wait() }
            profileFailure?.let { throw it }
            check(!failProfile)
            return profileValue
        }
        override suspend fun assetAction(session: RsiSession, action: RsiAssetAction): RsiAssetResult {
            assetCalls++
            return assetPending?.wait() ?: RsiAssetResult(true, "SUCCESS", "操作已成功")
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val service = Official()
    private val snapshots = Snapshots()
    private val credentials = Credentials()
    private val pendingClears = PendingAccountClears()
    private val owner = makeOwner()
    private fun makeOwner() = AccountSessionOwner(scope, service, ClientOnlineServices.Disabled, credentials, {}, pendingClears = pendingClears, snapshotStore = snapshots)
    @AfterTest fun close() = scope.cancel()

    @Test fun snapshotCodecRoundTripsOnlyAccountFacts() {
        val snapshot = AccountSnapshot("pilot", RsiCitizenProfile(displayName = "Citizen"), listOf(item), true)
        assertEquals(snapshot, AccountSnapshotCodec.decode(AccountSnapshotCodec.encode(snapshot)))
    }

    @Test fun profileResultAfterLogoutCannotRestoreCitizenOrSnapshot() {
        owner.loginRsi("pilot", "fixture", "", "")
        val pending = Pending<RsiCitizenProfile?>().also { service.pending = it }
        owner.refreshProfile()
        assertTrue(owner.rsi.profileLoading)
        owner.logoutRsi()
        pending.continuation.resume(RsiCitizenProfile(displayName = "obsolete"))
        assertNull(owner.rsi.profile)
        assertFalse(owner.rsi.profileLoading)
        assertNull(snapshots.raw)
    }

    @Test fun successfulSnapshotRestoresOnlyForSameAccountAndContainsNoCredentials() = runBlocking {
        owner.loginRsi("pilot", "fixture", "", "")
        owner.refreshInventory()
        owner.refreshProfile()
        await { snapshots.raw?.contains("Citizen") == true }
        val raw = assertNotNull(snapshots.raw)
        assertFalse(raw.contains("fixture-secret-token"))
        assertFalse(raw.contains("password"))
        val restored = makeOwner()
        restored.restore()
        await { restored.rsi.profile != null }
        assertEquals("Citizen", restored.rsi.profile?.displayName)
        assertEquals(listOf(item), restored.rsi.inventory)
        assertTrue(restored.rsi.inventoryStatus.orEmpty().contains("缓存"))
        credentials.raw = RsiSessionCodec.encode(session("other"))
        val other = makeOwner()
        other.restore()
        await { other.rsi.session.isLoggedIn }
        assertNull(other.rsi.profile)
        assertTrue(other.rsi.inventory.isEmpty())
    }

    @Test fun failedRefreshRetainsCachedProfileAndFailedSaveIsVisible() = runBlocking {
        owner.loginRsi("pilot", "fixture", "", "")
        owner.refreshProfile()
        await { snapshots.raw != null }
        service.failProfile = true
        owner.refreshProfile()
        assertEquals("Citizen", owner.rsi.profile?.displayName)
        assertTrue(owner.rsi.profileStatus.orEmpty().contains("失败"))
        snapshots.failSave = true
        owner.refreshInventory()
        await { owner.rsi.cacheStatus != null }
        assertEquals(listOf(item), owner.rsi.inventory)
        assertTrue(owner.rsi.cacheStatus.orEmpty().contains("失败"))
    }

    @Test fun corruptSnapshotDoesNotInvalidateSecureLoginAndLogoutClearsSnapshot() = runBlocking {
        credentials.raw = RsiSessionCodec.encode(session("pilot"))
        snapshots.raw = "invalid json"
        owner.restore()
        await { owner.rsi.cacheStatus != null }
        assertTrue(owner.rsi.session.isLoggedIn)
        assertTrue(owner.rsi.inventory.isEmpty())
        assertNotNull(owner.rsi.cacheStatus)
        owner.logoutRsi()
        assertNull(snapshots.raw)
    }

    @Test fun assetActionRequiresFreshInventoryAndRechecksPermissions() = runBlocking {
        owner.loginRsi("pilot", "fixture", "", "")
        owner.performAssetAction(RsiAssetAction.Reclaim(item.id, "temporary-password"))
        assertEquals(0, service.assetCalls)
        owner.refreshInventory()
        await { owner.rsi.inventoryFresh }
        owner.performAssetAction(RsiAssetAction.Reclaim(item.id, "temporary-password"))
        assertEquals(0, service.assetCalls) // Source item explicitly cannot be reclaimed.
    }

    @Test fun slowCacheRestoreCannotOverwriteNewInventoryOrProfile() = runBlocking {
        val old = AccountSnapshotCodec.encode(AccountSnapshot("pilot", RsiCitizenProfile(displayName = "Old"), listOf(item), true))
        credentials.raw = RsiSessionCodec.encode(session("pilot"))
        snapshots.raw = old
        val gate = Pending<String?>().also { snapshots.readGate = it }
        owner.restore()
        service.inventoryValue = item.copy(id = "fresh-item")
        owner.refreshInventory()
        owner.refreshProfile()
        gate.continuation.resume(old)
        await { snapshots.raw?.contains("fresh-item") == true }
        assertEquals("fresh-item", owner.rsi.inventory.single().id)
        assertEquals("Citizen", owner.rsi.profile?.displayName)
        assertTrue(owner.rsi.inventoryFresh)
    }

    @Test fun missingSecureSessionRetriesOrphanSnapshotDeletionAcrossOwnerRecreation() = runBlocking {
        owner.loginRsi("pilot", "fixture", "", "")
        owner.refreshInventory()
        await { snapshots.raw != null }
        snapshots.failSave = true
        owner.logoutRsi()
        assertTrue(owner.rsi.cacheClearPending)
        snapshots.failSave = false
        val replacement = makeOwner()
        replacement.restore()
        await { snapshots.raw == null }
        assertFalse(replacement.rsi.cacheClearPending)
    }

    @Test fun failedInventoryRefreshDoesNotLoseCompleteSnapshotOnProfileRefresh() = runBlocking {
        credentials.raw = RsiSessionCodec.encode(session("pilot"))
        snapshots.raw = AccountSnapshotCodec.encode(AccountSnapshot("pilot", null, listOf(item), true))
        owner.restore()
        await { owner.rsi.inventoryComplete }
        service.failInventory = true
        owner.refreshInventory()
        owner.refreshProfile()
        await { snapshots.raw?.contains("Citizen") == true }
        assertTrue(AccountSnapshotCodec.decode(assertNotNull(snapshots.raw)).inventoryComplete)
        assertEquals(listOf(item), AccountSnapshotCodec.decode(assertNotNull(snapshots.raw)).inventory)
    }

    @Test fun actionCompletionAfterLogoutCannotPublishOrRefreshInventory() = runBlocking {
        owner.loginRsi("pilot", "fixture", "", "")
        service.inventoryValue = item.copy(canGift = true)
        owner.refreshInventory()
        val gate = Pending<RsiAssetResult>().also { service.assetPending = it }
        owner.performAssetAction(RsiAssetAction.Gift(item.id, "temporary-password", "fixture@example.test", "Fixture"))
        assertTrue(owner.rsi.assetBusy)
        owner.logoutRsi()
        gate.continuation.resume(RsiAssetResult(true, "SUCCESS", "obsolete"))
        assertFalse(owner.rsi.session.isLoggedIn)
        assertFalse(owner.rsi.assetBusy)
        assertTrue(owner.rsi.inventory.isEmpty())
        assertNull(owner.rsi.assetStatus)
    }

    @Test fun citizenSupplementFailurePreservesSavedFieldsAndShowsPartialFailure() = runBlocking {
        owner.loginRsi("pilot", "fixture", "", "")
        service.profileValue = RsiCitizenProfile(displayName = "Old", handle = "Pilot", enlistedAt = "2020", location = "Earth", fluency = "中文")
        owner.refreshProfile()
        await { snapshots.raw != null }
        service.profileFailure = PartialRsiProfile(RsiCitizenProfile(displayName = "Updated", handle = "Pilot"))
        owner.refreshProfile()
        assertEquals("Updated", owner.rsi.profile?.displayName)
        assertEquals("2020", owner.rsi.profile?.enlistedAt)
        assertEquals("Earth", owner.rsi.profile?.location)
        assertEquals("中文", owner.rsi.profile?.fluency)
        assertTrue(owner.rsi.profileStatus.orEmpty().contains("部分"))
    }

    @Test fun failedLiveRequestsDuringRestoreStillPermitCachedFacts() = runBlocking {
        val old = AccountSnapshotCodec.encode(AccountSnapshot("pilot", RsiCitizenProfile(displayName = "Cached"), listOf(item), true))
        credentials.raw = RsiSessionCodec.encode(session("pilot"))
        snapshots.raw = old
        val gate = Pending<String?>().also { snapshots.readGate = it }
        service.failInventory = true
        service.failProfile = true
        owner.restore()
        owner.refreshInventory()
        owner.refreshProfile()
        gate.continuation.resume(old)
        await { owner.rsi.inventoryComplete }
        assertEquals(listOf(item), owner.rsi.inventory)
        assertEquals("Cached", owner.rsi.profile?.displayName)
        assertTrue(owner.rsi.inventoryStatus.orEmpty().contains("失败"))
        assertTrue(owner.rsi.profileStatus.orEmpty().contains("失败"))
        assertFalse(owner.rsi.inventoryFresh)
    }

    @Test fun pendingCredentialDeletionAlsoRetriesFailedSnapshotDeletion() = runBlocking {
        owner.loginRsi("pilot", "fixture", "", "")
        owner.refreshInventory()
        await { snapshots.raw != null }
        credentials.failClear = true
        snapshots.failSave = true
        owner.logoutRsi()
        assertNotNull(pendingClears.ticket(ServiceScope.RSI))
        credentials.failClear = false
        snapshots.failSave = false
        val replacement = makeOwner()
        replacement.restore()
        await { snapshots.raw == null }
        assertNull(credentials.raw)
        assertNull(pendingClears.ticket(ServiceScope.RSI))
    }

    @Test fun partialLiveProfileDuringRestoreMergesCachedSupplementWithoutLosingNewIdentity() = runBlocking {
        val profile = RsiCitizenProfile(displayName = "Old", handle = "Pilot", enlistedAt = "2020", location = "Earth", fluency = "中文")
        val old = AccountSnapshotCodec.encode(AccountSnapshot("pilot", profile, listOf(item), true))
        credentials.raw = RsiSessionCodec.encode(session("pilot"))
        snapshots.raw = old
        val gate = Pending<String?>().also { snapshots.readGate = it }
        service.profileFailure = PartialRsiProfile(RsiCitizenProfile(displayName = "Updated", handle = "Pilot"))
        owner.restore()
        owner.refreshProfile()
        gate.continuation.resume(old)
        await { owner.rsi.profile?.location == "Earth" }
        assertEquals("Updated", owner.rsi.profile?.displayName)
        assertEquals("2020", owner.rsi.profile?.enlistedAt)
        assertTrue(owner.rsi.profileStatus.orEmpty().contains("部分"))
        await { snapshots.raw?.contains("Updated") == true }
        assertEquals("Earth", AccountSnapshotCodec.decode(assertNotNull(snapshots.raw)).profile?.location)
    }

    @Test fun secureRestoreExposesItsCacheTransactionAndLogoutInvalidatesItImmediately() {
        credentials.raw = RsiSessionCodec.encode(session("pilot"))
        val gate = Pending<String?>().also { snapshots.readGate = it }
        owner.restore()
        assertTrue(owner.rsi.cacheLoading)
        assertTrue(owner.rsi.session.isLoggedIn)
        owner.logoutRsi()
        assertFalse(owner.rsi.cacheLoading)
        assertFalse(owner.rsi.session.isLoggedIn)
        gate.continuation.resume(null)
        assertFalse(owner.rsi.cacheLoading)
        assertFalse(owner.rsi.session.isLoggedIn)
    }

    private suspend fun await(condition: () -> Boolean) = withTimeout(5_000) {
        while (!condition()) delay(1)
    }

    companion object {
        private fun session(name: String) = RsiSession(username = name, token = "fixture-secret-token", authenticated = true)
        private val item = RsiHangarItem("opaque-1", "Fixture ship", 12345, "active", "LTI", 1, false, false, false)
    }
}
