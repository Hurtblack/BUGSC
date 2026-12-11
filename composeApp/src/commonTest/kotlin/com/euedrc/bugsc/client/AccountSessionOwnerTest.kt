package com.euedrc.bugsc.client

import com.euedrc.bugsc.auth.RsiHangarItem
import com.euedrc.bugsc.auth.RsiHangarException
import com.euedrc.bugsc.auth.RsiHangarFailure
import com.euedrc.bugsc.auth.RsiLoginOutcome
import com.euedrc.bugsc.auth.RsiSession
import com.euedrc.bugsc.auth.RsiSessionCodec
import com.euedrc.bugsc.scm.ScmAccountUnavailable
import com.euedrc.bugsc.scm.ScmClientSession
import com.euedrc.bugsc.scm.ScmLoginOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.test.*

class AccountSessionOwnerTest {
    // Deliberately resumes even after cancellation, like an already-enqueued platform callback.
    private class Pending<T> {
        private lateinit var continuation: Continuation<T>
        suspend fun await(): T = suspendCoroutine { continuation = it }
        fun succeed(value: T) = continuation.resume(value)
        fun fail(error: Throwable = IllegalStateException("fixture failure")) = continuation.resumeWithException(error)
    }

    private class RsiFake : RsiAccountService {
        val attempts = mutableListOf<Pending<RsiLoginOutcome>>()
        val images = mutableListOf<Pending<ByteArray>>()
        val pages = mutableListOf<Pair<Int, Pending<RsiInventoryPage>>>()
        val buybacks = mutableListOf<Pending<String>>()
        override suspend fun buybackHtml(session: RsiSession, page: Int) =
            Pending<String>().also(buybacks::add).await()

        override suspend fun login(input: RsiLoginInput): RsiLoginOutcome =
            Pending<RsiLoginOutcome>().also(attempts::add).await()

        override suspend fun captcha(session: RsiSession): ByteArray =
            Pending<ByteArray>().also(images::add).await()

        override suspend fun inventoryPage(session: RsiSession, page: Int): RsiInventoryPage =
            Pending<RsiInventoryPage>().also { pages += page to it }.await()
    }

    private class StoreFake : AccountCredentialStore {
        val values = mutableMapOf<ServiceScope, String>()
        val reads = mutableListOf<ServiceScope>()
        val writes = mutableListOf<String>()
        val persistedUsers = mutableListOf<String?>()
        var readGate: Pending<String?>? = null
        var writeGate: Pending<Unit>? = null
        var failRead = false
        var failWrite = false
        var failClear = false

        override suspend fun read(scope: ServiceScope): String? {
            reads += scope
            check(!failRead)
            val gate = readGate
            return if (gate == null) values[scope] else gate.await()
        }

        override suspend fun save(scope: ServiceScope, value: String) {
            check(!failWrite)
            val gate = writeGate
            writeGate = null
            gate?.await()
            writes += value
            values[scope] = value
            if (scope == ServiceScope.RSI) persistedUsers += RsiSessionCodec.decode(value)?.username
        }

        override suspend fun clear(scope: ServiceScope) {
            check(!failClear)
            values.remove(scope)
            if (scope == ServiceScope.RSI) persistedUsers += null
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val service = RsiFake()
    private val store = StoreFake()
    private val clears = mutableListOf<ServiceScope>()
    private val owner = AccountSessionOwner(scope, service, ClientOnlineServices.Disabled, store, clears::add)

    @AfterTest fun close() = scope.cancel()

    private fun session(name: String) = RsiSession(username = name, token = "fixture-$name", authenticated = true)
    private fun start(name: String) = owner.loginRsi(name, "fixture-password", "", "")
    private fun success(name: String) = RsiLoginOutcome.Success("ok", session(name))

    @Test fun lateBuybackResponseCannotCrossAccountReplacement() = runBlocking {
        start("first")
        service.attempts.single().succeed(success("first"))
        val first = owner.rsiGeneration
        val pending = scope.async { owner.readBuybackPage(1, first) }
        owner.logoutRsi()
        start("second")
        service.attempts.last().succeed(success("second"))
        service.buybacks.single().succeed("obsolete")
        assertFailsWith<CancellationException> { pending.await() }
        assertFailsWith<CancellationException> { owner.readBuybackPage(2, first) }
        assertEquals(1, service.buybacks.size)
    }

    @Test fun malformedRsiFieldTypesCannotAuthenticateAndMissingOptionalFieldsRemainCompatible() {
        for (invalid in listOf(
            """{"token":null,"authenticated":true}""",
            """{"token":123,"authenticated":true}""",
            """{"token":"fixture","authenticated":"true"}""",
        )) {
            store.values[ServiceScope.RSI] = invalid
            owner.restore()
            assertEquals(AccountStorageFailure.CORRUPT, owner.rsi.storageFailure)
            assertFalse(owner.rsi.session.isLoggedIn)
            assertEquals(invalid, store.values[ServiceScope.RSI])
        }
        store.values[ServiceScope.RSI] = """{"token":"fixture","authenticated":true}"""
        owner.retryRsiStorage()
        assertTrue(owner.rsi.session.isLoggedIn)
        assertNull(owner.rsi.storageFailure)
    }

    @Test fun malformedScmTokenCannotAuthenticateAndMissingOptionalFieldsRemainCompatible() {
        val scmService = object : ScmAccountService {
            override val available = true
            override suspend fun login(session: ScmClientSession, email: String, password: String, code: String): ScmLoginOutcome =
                error("Restore must not call the network")
        }
        val full = AccountSessionOwner(scope, service, ClientOnlineServices(scmService, ClientOnlineServices.Disabled.catalog), store, clears::add)
        for (invalid in listOf("""{"accessToken":123}""", """{"accessToken":null}""")) {
            store.values[ServiceScope.SCM] = invalid
            full.restore()
            assertEquals(AccountStorageFailure.CORRUPT, full.scm.storageFailure)
            assertFalse(full.scm.session.isLoggedIn)
            assertEquals(invalid, store.values[ServiceScope.SCM])
        }
        store.values[ServiceScope.SCM] = """{"accessToken":"fixture"}"""
        full.retryScmStorage()
        assertTrue(full.scm.session.isLoggedIn)
        assertNull(full.scm.storageFailure)
    }

    @Test fun obsoleteLoginCannotResurrectSignedOutAccount() {
        start("A")
        val before = clears.size
        owner.logoutRsi()
        assertEquals(listOf(ServiceScope.RSI), clears.drop(before))
        service.attempts.single().succeed(success("A"))
        assertFalse(owner.rsi.session.isLoggedIn)
        assertTrue(store.writes.isEmpty())
    }

    @Test fun oldFailureCannotFinishNewLoginOrReplaceItsStatus() {
        start("A")
        start("B")
        val before = owner.rsi
        service.attempts.first().fail()
        assertEquals(before, owner.rsi)
        assertTrue(owner.rsi.busy)
        service.attempts.last().succeed(success("B"))
        assertEquals("B", owner.rsi.session.username)
        assertEquals(listOf("B"), store.writes.map { RsiSessionCodec.decode(it)?.username })
        assertFalse(store.writes.single().contains("fixture-password"))
    }

    @Test fun lateFirstAccountSuccessCannotOverwriteSecondAccount() {
        start("A")
        start("B")
        service.attempts.last().succeed(success("B"))
        service.attempts.first().succeed(success("A"))
        assertEquals(session("B"), owner.rsi.session)
        assertEquals(listOf("B"), store.writes.map { RsiSessionCodec.decode(it)?.username })
    }

    @Test fun explicitCancellationDoesNotBecomeLoginFailure() {
        val job = start("A")
        service.attempts.single().fail(CancellationException("fixture cancellation"))
        assertTrue(job.isCancelled)
        assertFalse(owner.rsi.session.isLoggedIn)
        assertTrue(store.writes.isEmpty())
    }

    @Test fun lateImageCannotRestoreChallengeAfterLogout() {
        start("A")
        service.attempts.single().succeed(RsiLoginOutcome.NeedCaptcha("captcha", RsiSession(username = "A")))
        val image = service.images.single()
        owner.logoutRsi()
        val signedOut = owner.rsi
        image.succeed(byteArrayOf(1, 2))
        assertEquals(signedOut, owner.rsi)
        assertTrue(store.values.isEmpty())
    }

    @Test fun obsoletePageCannotPublishItemsOrStartAnotherRequest() {
        start("A")
        service.attempts.single().succeed(success("A"))
        owner.refreshInventory()
        val page = service.pages.last()
        val count = service.pages.size
        owner.logoutRsi()
        val signedOut = owner.rsi
        page.second.succeed(RsiInventoryPage(listOf(RsiHangarItem("A1", "item", 0, "", "", 1, false, false, false)), true))
        assertEquals(count, service.pages.size)
        assertEquals(signedOut, owner.rsi)
    }

    @Test fun latestInventoryRetryWinsWithinAccount() {
        start("A")
        service.attempts.single().succeed(success("A"))
        owner.refreshInventory()
        val first = service.pages.last().second
        owner.refreshInventory()
        val second = service.pages.last().second
        assertNotSame(first, second)
        second.succeed(RsiInventoryPage(emptyList(), false))
        val latest = owner.rsi
        first.fail()
        assertEquals(latest, owner.rsi)
    }

    private fun item(id: String, page: Int) = RsiHangarItem(id, id, 0, "", "", page, false, false, false)

    private fun commitTwoPageInventory(): List<RsiHangarItem> {
        start("A")
        service.attempts.single().succeed(success("A"))
        owner.refreshInventory()
        val items = listOf(item("A1", 1), item("A2", 2))
        service.pages.last().second.succeed(RsiInventoryPage(listOf(items[0]), true))
        service.pages.last().second.succeed(RsiInventoryPage(listOf(items[1]), false))
        assertEquals(items, owner.rsi.inventory)
        return items
    }

    @Test fun secondPageDenialPreservesCommittedInventoryAndRetryRestartsFromPageOne() {
        val committed = commitTwoPageInventory()
        val writes = store.persistedUsers.toList()
        val cleared = clears.toList()
        owner.refreshInventory()
        service.pages.last().second.succeed(RsiInventoryPage(listOf(item("B1", 1)), true))
        assertEquals(committed, owner.rsi.inventory)
        service.pages.last().second.fail(RsiHangarException(RsiHangarFailure.ACCESS_DENIED))
        assertEquals(committed, owner.rsi.inventory)
        assertFalse(owner.rsi.inventoryLoading)
        assertEquals(session("A"), owner.rsi.session)
        val message = owner.rsi.inventoryStatus.orEmpty()
        for (term in listOf("拒绝", "网络", "VPN", "代理", "DNS")) assertContains(message, term)
        assertFalse(message.contains("登录"))
        assertEquals(writes, store.persistedUsers)
        assertEquals(cleared, clears)
        assertEquals(listOf(1, 2, 1, 2), service.pages.map { it.first })

        owner.refreshInventory()
        assertEquals(1, service.pages.last().first)
        val replacement = listOf(item("C", 1))
        service.pages.last().second.succeed(RsiInventoryPage(replacement, false))
        assertEquals(replacement, owner.rsi.inventory)
        assertFalse(owner.rsi.inventoryLoading)
    }

    @Test fun pageCapWithContinuationPreservesTheLastCompleteInventory() {
        val committed = commitTwoPageInventory()
        owner.refreshInventory()
        for (page in 1..30) {
            assertEquals(page, service.pages.last().first)
            service.pages.last().second.succeed(RsiInventoryPage(listOf(item("new-$page", page)), true))
        }
        assertEquals((1..30).toList(), service.pages.drop(2).map { it.first })
        assertEquals(committed, owner.rsi.inventory)
        assertFalse(owner.rsi.inventoryLoading)
        assertContains(owner.rsi.inventoryStatus.orEmpty(), "完整")
    }

    @Test fun continuingPagesWithoutNewIdsPreserveCommittedInventory() {
        val committed = commitTwoPageInventory()
        for (stalled in listOf(emptyList(), listOf(item("B", 2)))) {
            val count = service.pages.size
            owner.refreshInventory()
            service.pages.last().second.succeed(RsiInventoryPage(listOf(item("B", 1)), true))
            service.pages.last().second.succeed(RsiInventoryPage(stalled, true))
            assertEquals(listOf(1, 2), service.pages.drop(count).map { it.first })
            assertEquals(committed, owner.rsi.inventory)
            assertFalse(owner.rsi.inventoryLoading)
            assertContains(owner.rsi.inventoryStatus.orEmpty(), "完整")
        }
    }

    @Test fun trustedEmptyFinalPageCanReplaceCommittedInventory() {
        commitTwoPageInventory()
        owner.refreshInventory()
        service.pages.last().second.succeed(RsiInventoryPage(emptyList(), false))
        assertTrue(owner.rsi.inventory.isEmpty())
        assertFalse(owner.rsi.inventoryLoading)
        assertEquals("已同步 0 项", owner.rsi.inventoryStatus)
    }

    @Test fun pendingSaveFinishesBeforeClearAndNewAccountSave() {
        val save = Pending<Unit>()
        store.writeGate = save
        start("A")
        service.attempts.single().succeed(success("A"))
        owner.logoutRsi()
        assertFalse(owner.rsi.session.isLoggedIn)
        start("B")
        service.attempts.last().succeed(success("B"))
        save.succeed(Unit)
        assertEquals("B", owner.rsi.session.username)
        assertEquals(session("B"), RsiSessionCodec.decode(store.values.getValue(ServiceScope.RSI)))
        val commits = store.persistedUsers.dropWhile { it != "A" }
        assertEquals("B", commits.last())
        assertTrue(null in commits.drop(1).dropLast(1))
    }

    @Test fun disabledScmDoesNotReadCredentialsAndLateRsiRestoreCannotSignIn() {
        val read = Pending<String?>()
        store.readGate = read
        owner.restore()
        owner.logoutRsi()
        read.succeed(RsiSessionCodec.encode(session("A")))
        assertEquals(listOf(ServiceScope.RSI), store.reads)
        assertFalse(owner.rsi.session.isLoggedIn)
        assertTrue(store.values.isEmpty())
    }

    @Test fun missingAndCorruptCredentialsHaveDistinctOutcomesAndReadCanRetry() {
        owner.restore()
        assertNull(owner.rsi.storageFailure)
        store.values[ServiceScope.RSI] = "broken"
        owner.restore()
        assertEquals(AccountStorageFailure.CORRUPT, owner.rsi.storageFailure)
        store.failRead = true
        owner.restore()
        assertEquals(AccountStorageFailure.READ, owner.rsi.storageFailure)
        store.failRead = false
        store.values[ServiceScope.RSI] = RsiSessionCodec.encode(session("B"))
        owner.retryRsiStorage()
        assertEquals(session("B"), owner.rsi.session)
        assertNull(owner.rsi.storageFailure)
    }

    @Test fun failedSaveAndFailedClearRemainRetryable() {
        store.failWrite = true
        start("A")
        service.attempts.single().succeed(success("A"))
        assertEquals(AccountStorageFailure.SAVE, owner.rsi.storageFailure)
        store.failWrite = false
        owner.retryRsiStorage()
        assertEquals(session("A"), RsiSessionCodec.decode(store.values.getValue(ServiceScope.RSI)))
        store.failClear = true
        owner.logoutRsi()
        assertFalse(owner.rsi.session.isLoggedIn)
        assertEquals(AccountStorageFailure.CLEAR, owner.rsi.storageFailure)
        store.failClear = false
        owner.retryRsiStorage()
        assertTrue(store.values.isEmpty())
        assertNull(owner.rsi.storageFailure)
    }

    @Test fun replacementHostRetriesFailedLogoutBeforeReadingDisk() {
        val queue = Mutex()
        val intents = PendingAccountClears()
        fun host() = AccountSessionOwner(scope, service, ClientOnlineServices.Disabled, store,
            clears::add, rsiMutex = queue, pendingClears = intents)
        val old = host()
        old.loginRsi("A", "fixture", "", "")
        service.attempts.single().succeed(success("A"))
        store.failClear = true
        old.logoutRsi()
        old.retire()
        val replacement = host()
        replacement.restore()
        assertEquals(AccountStorageFailure.CLEAR, replacement.rsi.storageFailure)
        assertTrue(store.reads.isEmpty())
        assertFalse(replacement.rsi.session.isLoggedIn)
        store.failClear = false
        replacement.retryRsiStorage()
        assertTrue(store.values.isEmpty())
    }

    @Test fun disabledServicesExposeUnavailableWithoutAnAccountOrCatalogResult() = runBlocking {
        val disabled = ClientOnlineServices.Disabled
        assertFalse(disabled.scm.available)
        assertFalse(disabled.catalog.available)
        assertEquals(ScmAccountUnavailable, disabled.scm.login(ScmClientSession(), "A", "fixture", ""))
        assertEquals(ShipCatalogDetail.Unavailable, disabled.catalog.shipDetail("1"))
        assertEquals(CatalogSearchResult.Unavailable, disabled.catalog.search("ships", "test", 1))
        owner.loginScm("A", "fixture", "")
        assertFalse(owner.scm.session.isLoggedIn)
        assertTrue(store.reads.isEmpty())
        assertTrue(store.writes.isEmpty())
        assertTrue(clears.isEmpty())
        assertTrue(service.attempts.isEmpty())
    }

    @Test fun workflowAuthenticationUsesCredentialLaneAndInvalidatesOlderLogin() {
        val attempts = mutableListOf<Pending<ScmLoginOutcome>>()
        val scm = object : ScmAccountService {
            override val available = true
            override suspend fun login(session: ScmClientSession, email: String, password: String, code: String): ScmLoginOutcome =
                Pending<ScmLoginOutcome>().also(attempts::add).await()
        }
        val both = AccountSessionOwner(scope, service, ClientOnlineServices(scm, ClientOnlineServices.Disabled.catalog), store, clears::add)
        both.loginScm("old", "fixture", "")
        val next = ScmClientSession(email = "new", accessToken = "synthetic-session", userId = 7)
        val attempt = both.beginScmWorkflow()
        both.acceptScmSession(attempt, next)
        attempts.single().succeed(ScmLoginOutcome.Success("late", ScmClientSession(accessToken = "obsolete", userId = 1)))
        assertEquals(next, both.scm.session)
        assertEquals(next, com.euedrc.bugsc.scm.ScmSessionCodec.decode(store.values.getValue(ServiceScope.SCM)))
        owner.acceptScmSession(owner.beginScmWorkflow(), next)
        assertFalse(owner.scm.session.isLoggedIn, "Disabled public host cannot receive an SCM credential")
        both.retire(); both.acceptScmSession(attempt, next.copy(email = "retired"))
        assertFalse(both.scm.session.isLoggedIn)
    }
    @Test fun anOldWorkflowCallbackCannotResurrectTheMainSessionAfterLogout() {
        val scm = object : ScmAccountService {
            override val available = true
            override suspend fun login(session: ScmClientSession, email: String, password: String, code: String) = ScmAccountUnavailable
        }
        val both = AccountSessionOwner(scope, service, ClientOnlineServices(scm, ClientOnlineServices.Disabled.catalog), store, clears::add)
        val next = ScmClientSession(email = "old", accessToken = "fixture", userId = 7)
        val attempt = both.beginScmWorkflow()
        val staleDelivery = { both.acceptScmSession(attempt, next) }
        both.logoutScm()
        staleDelivery()
        assertFalse(both.scm.session.isLoggedIn)
        assertFalse(ServiceScope.SCM in store.values)
    }
    @Test fun workflowAttemptsAreOwnerBoundLatestOnlyAndSingleUse() {
        val scm = object : ScmAccountService {
            override val available = true
            override suspend fun login(session: ScmClientSession, email: String, password: String, code: String) = ScmAccountUnavailable
        }
        val services = ClientOnlineServices(scm, ClientOnlineServices.Disabled.catalog)
        val first = AccountSessionOwner(scope, service, services, store, clears::add)
        val second = AccountSessionOwner(scope, service, services, store, clears::add)
        val result = ScmClientSession(email = "fixture", accessToken = "fixture", userId = 7)
        val previous = first.beginScmWorkflow()
        val latest = first.beginScmWorkflow()
        assertFalse(first.acceptScmSession(second.beginScmWorkflow(), result))
        assertFalse(first.acceptScmSession(previous, result))
        assertTrue(first.acceptScmSession(latest, result))
        assertFalse(first.acceptScmSession(latest, result.copy(refreshToken = "second-use")))
        first.retire(); second.retire()
    }

    @Test fun injectedServicesAreIndependentAndScmLogoutRejectsLateLogin() = runBlocking {
        val attempts = mutableListOf<Pending<ScmLoginOutcome>>()
        val scm = object : ScmAccountService {
            override val available = true
            override suspend fun login(
                session: ScmClientSession, email: String, password: String, code: String,
            ): ScmLoginOutcome = Pending<ScmLoginOutcome>().also(attempts::add).await()
        }
        val queries = mutableListOf<String>()
        val catalog = object : ClientCatalogService {
            override val available = true
            override suspend fun shipDetail(id: String) = ShipCatalogDetail.NotFound
            override suspend fun search(resource: String, query: String, limit: Int): CatalogSearchResult {
                queries += query
                return CatalogSearchResult.Success(emptyList())
            }
        }
        val services = ClientOnlineServices(scm, catalog)
        val both = AccountSessionOwner(scope, service, services, store, clears::add)
        both.loginRsi("R", "fixture", "", "")
        service.attempts.single().succeed(success("R"))
        both.loginScm("A", "fixture", "")
        assertTrue(queries.isEmpty())
        val before = clears.size
        both.logoutScm()
        assertEquals(listOf(ServiceScope.SCM), clears.drop(before))
        attempts.single().succeed(ScmLoginOutcome.Success("ok", ScmClientSession(email = "A", accessToken = "fixture")))
        assertFalse(both.scm.session.isLoggedIn)
        assertEquals(session("R"), both.rsi.session)
        assertFalse(ServiceScope.SCM in store.values)
        assertEquals(CatalogSearchResult.Success(emptyList()), services.catalog.search("ships", "test", 1))
        assertEquals(listOf("test"), queries)
        assertEquals(1, attempts.size)
    }
}
