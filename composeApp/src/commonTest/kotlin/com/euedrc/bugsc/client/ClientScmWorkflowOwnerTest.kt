package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession
import com.euedrc.bugsc.scm.ScmLoginOutcome
import kotlinx.coroutines.*
import kotlin.test.*

class ClientScmWorkflowOwnerTest {
    private class Service : ClientScmWorkflows {
        override var available = true
        var calls = mutableListOf<String>()
        var lastVerification: String? = null
        var profileBlock: suspend (ScmClientSession) -> ClientScmProfile? = { ClientScmProfile(it.userId, "Fixture", "") }
        override suspend fun captchaRequired(email: String): Boolean { calls += "required"; return true }
        override suspend fun captcha(): ClientScmCaptcha? { calls += "captcha"; return ClientScmCaptcha("fixture", "AA==", listOf("星")) }
        override suspend fun verifyCaptcha(challengeId: String, points: List<ClientScmCaptchaPoint>): ClientScmVerification {
            calls += "verify"; return ClientScmVerification.Verified("fixture-proof")
        }
        var loginBlock: suspend () -> ScmLoginOutcome? = { null }
        var mailBlock: suspend () -> ClientScmWorkflowResult = { ClientScmWorkflowResult(true) }
        override suspend fun login(session: ScmClientSession, email: String, password: String, code: String?, verification: String?): ScmLoginOutcome {
            calls += "login"; lastVerification = verification
            return loginBlock() ?: ScmLoginOutcome.Success("", session.copy(email = email, accessToken = "fixture-token", userId = 42))
        }
        override suspend fun sendEmailCode(email: String, purpose: ClientScmMailPurpose, verification: String): ClientScmWorkflowResult {
            calls += "mail"; lastVerification = verification; return mailBlock()
        }
        override suspend fun register(email: String, password: String, code: String, verification: String?): ClientScmRegistration {
            calls += "register"; return ClientScmRegistration.Created()
        }
        override suspend fun resetPassword(email: String, code: String, newPassword: String) = ClientScmWorkflowResult(true).also { calls += "reset" }
        override suspend fun changePassword(session: ScmClientSession, oldPassword: String, newPassword: String) = ClientScmWorkflowResult(true).also { calls += "change" }
        override suspend fun profile(session: ScmClientSession) = profileBlock(session).also { calls += "profile" }
        override suspend fun signInSummary(session: ScmClientSession): ClientScmSignInSummary? = ClientScmSignInSummary(9, 3, false)
        override suspend fun signIn(session: ScmClientSession) = ClientScmWorkflowResult(true).also { calls += "sign" }
        var logoutBlock: suspend (ScmClientSession) -> ClientScmWorkflowResult = { ClientScmWorkflowResult(true) }
        override suspend fun logout(session: ScmClientSession) = logoutBlock(session).also { calls += "logout" }
    }

    @Test fun absentOrUnavailableProvidersNeverReceiveRequests() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val service = Service().apply { available = false }
        val owner = ClientScmWorkflowOwner(scope, service, ScmClientSession(), ClientScmWorkflowRoute.REGISTER)
        owner.start()?.join()
        owner.email = "fixture@example.invalid"; owner.password = "temporary-password"; owner.code = "123456"
        owner.submit()?.join(); owner.sendCode()?.join()
        assertTrue(service.calls.isEmpty())
        assertTrue(owner.state.status.contains("未接入"))
        scope.cancel()
    }

    @Test fun loginCannotSkipThePointChallengeAndPassesOnlyItsVerifiedProof() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val service = Service()
        var authenticated: ScmClientSession? = null
        val owner = ClientScmWorkflowOwner(scope, service, ScmClientSession(), ClientScmWorkflowRoute.LOGIN, onAuthenticated = { authenticated = it })
        owner.email = "fixture@example.invalid"; owner.password = "temporary-password"
        owner.submit()?.join()
        assertFalse("login" in service.calls)
        assertNotNull(owner.state.captcha)
        owner.tapCaptchaPoint(ClientScmCaptchaPoint(20, 20))?.join()
        owner.submit()?.join()
        assertEquals("fixture-proof", service.lastVerification)
        assertEquals(42L, authenticated?.userId)
        assertEquals("", owner.password)
        scope.cancel()
    }

    @Test fun emailCodeUsesTheVerifiedChallengeOnceAndTheActualCooldown() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        var now = 1000L
        val service = Service()
        val owner = ClientScmWorkflowOwner(scope, service, ScmClientSession(), ClientScmWorkflowRoute.REGISTER, clock = { now })
        owner.email = "fixture@example.invalid"
        owner.start()?.join()
        owner.sendCode()?.join()
        assertFalse("mail" in service.calls)
        owner.tapCaptchaPoint(ClientScmCaptchaPoint(20, 20))?.join()
        owner.sendCode()?.join()
        assertEquals(1, service.calls.count { it == "mail" })
        owner.sendCode()?.join()
        assertEquals(1, service.calls.count { it == "mail" })
        assertEquals(60, owner.cooldownRemaining(now))
        now += 61
        owner.loadCaptcha()?.join()
        owner.tapCaptchaPoint(ClientScmCaptchaPoint(20, 20))?.join()
        owner.sendCode()?.join()
        assertEquals(2, service.calls.count { it == "mail" })
        owner.close(); scope.cancel()
    }

    @Test fun replacingTheAccountOrClosingThePageRejectsOldProfileCompletionAndClearsInput() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val service = Service().apply { profileBlock = { session -> started.complete(Unit); withContext(NonCancellable) { release.await() }; ClientScmProfile(session.userId, "obsolete", "") } }
        val old = ScmClientSession(email = "old@example.invalid", accessToken = "old-token", userId = 1)
        val owner = ClientScmWorkflowOwner(scope, service, old, ClientScmWorkflowRoute.PROFILE)
        val load = owner.start()
        started.await()
        owner.password = "temporary-password"; owner.code = "123456"
        owner.replaceSession(old.copy(email = "new@example.invalid", accessToken = "new-token", userId = 2))
        release.complete(Unit); load?.join()
        assertNull(owner.state.profile)
        assertEquals("", owner.password)
        assertEquals("", owner.code)
        owner.close(); scope.cancel()
    }
    @Test fun logoutInvalidatesLocallyBeforeRemoteCompletionAndSurvivesPageClose() = runBlocking {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val service = Service().apply { logoutBlock = { started.complete(Unit); release.await(); ClientScmWorkflowResult(false, 503) } }
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        var localSignouts = 0
        val owner = ClientScmWorkflowOwner(scope, service, ScmClientSession(accessToken = "fixture", userId = 7), ClientScmWorkflowRoute.PROFILE, onLoggedOut = { localSignouts++ })
        val remote = owner.logout()
        try {
            assertEquals(1, localSignouts, "Local session clearing must not wait for the network")
            withTimeout(5_000) { started.await() }; owner.close(); release.complete(Unit); remote?.join()
            assertEquals(1, localSignouts)
        } finally {
            release.complete(Unit)
            withContext(NonCancellable) { remote?.join() }
            scope.cancel()
        }
    }
    @Test fun loginConsumesProofBeforeSubmissionAndNeverReusesItAfterFailureOrException() = runBlocking {
        for (throws in listOf(false, true)) {
            val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val service = Service().apply { loginBlock = {
                entered.complete(Unit); release.await()
                if (throws) error("untrusted upstream failure")
                com.euedrc.bugsc.scm.ScmLoginOutcome.Failure("", 401)
            } }
            val scope = CoroutineScope(coroutineContext + SupervisorJob())
            var submission: Job? = null
            try {
                val owner = ClientScmWorkflowOwner(scope, service, ScmClientSession(), ClientScmWorkflowRoute.LOGIN)
                owner.email = "fixture@example.invalid"; owner.password = "temporary-password"
                owner.submit()?.join(); owner.tapCaptchaPoint(ClientScmCaptchaPoint(20, 20))?.join()
                assertTrue(owner.state.captchaVerified)
                submission = owner.submit(); withTimeout(5_000) { entered.await() }
                val consumedBeforeCompletion = !owner.state.captchaVerified
                release.complete(Unit); submission?.join()
                assertTrue(consumedBeforeCompletion, "Submitting consumes proof before the provider suspends")
                assertFalse(owner.state.captchaVerified)
                owner.submit()?.join()
                assertEquals(1, service.calls.count { it == "login" }, "Failed proof must not be replayed")
                assertFalse(owner.state.status.contains("upstream"))
                owner.close()
            } finally {
                release.complete(Unit)
                withContext(NonCancellable) { submission?.join() }
                scope.cancel()
            }
        }
    }

    @Test fun mailConsumesProofBeforeSubmissionAndNeverReusesItAfterFailureOrException() = runBlocking {
        for (throws in listOf(false, true)) {
            val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val service = Service().apply { mailBlock = {
                entered.complete(Unit); release.await()
                if (throws) error("untrusted upstream failure")
                ClientScmWorkflowResult(false, 503)
            } }
            val scope = CoroutineScope(coroutineContext + SupervisorJob())
            var submission: Job? = null
            try {
                val owner = ClientScmWorkflowOwner(scope, service, ScmClientSession(), ClientScmWorkflowRoute.REGISTER)
                owner.email = "fixture@example.invalid"
                owner.start()?.join(); owner.tapCaptchaPoint(ClientScmCaptchaPoint(20, 20))?.join()
                assertTrue(owner.state.captchaVerified)
                submission = owner.sendCode(); withTimeout(5_000) { entered.await() }
                val consumedBeforeCompletion = !owner.state.captchaVerified
                release.complete(Unit); submission?.join()
                assertTrue(consumedBeforeCompletion, "Submitting consumes proof before the provider suspends")
                assertFalse(owner.state.captchaVerified)
                owner.sendCode()?.join()
                assertEquals(1, service.calls.count { it == "mail" }, "Failed proof must not be replayed")
                assertFalse(owner.state.status.contains("upstream"))
                owner.close()
            } finally {
                release.complete(Unit)
                withContext(NonCancellable) { submission?.join() }
                scope.cancel()
            }
        }
    }

    @Test fun logoutIsAvailableDuringBusyProfileAndRejectsItsLateResult() = runBlocking {
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val service = Service().apply { profileBlock = { session ->
            entered.complete(Unit)
            withContext(NonCancellable) { release.await() }
            ClientScmProfile(session.userId, "obsolete", "")
        } }
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        var localSignouts = 0
        var oldRead: Job? = null
        var remote: Job? = null
        try {
            val owner = ClientScmWorkflowOwner(scope, service, ScmClientSession(accessToken = "fixture", userId = 7), ClientScmWorkflowRoute.PROFILE, onLoggedOut = { localSignouts++ })
            oldRead = owner.refreshProfile(); withTimeout(5_000) { entered.await() }
            assertTrue(owner.state.busy)
            remote = owner.logout()
            val localSignoutsBeforeRelease = localSignouts
            release.complete(Unit); oldRead?.join(); remote?.join()
            assertEquals(1, localSignoutsBeforeRelease, "Busy remote work cannot block local signout")
            assertNull(owner.state.profile)
            assertFalse(owner.state.busy)
            owner.close()
        } finally {
            release.complete(Unit)
            withContext(NonCancellable) { oldRead?.join(); remote?.join() }
            scope.cancel()
        }
    }

    @Test fun mainAccountInvalidationClosesOldWorkflowBeforeRecomposition() = runBlocking {
        for (switchAccount in listOf(false, true)) {
            val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val provider = Service().apply { profileBlock = { session ->
                entered.complete(Unit)
                withContext(NonCancellable) { release.await() }
                ClientScmProfile(session.userId, "obsolete", "")
            } }
            val scm = object : ScmAccountService {
                override val available = true
                override val workflows = provider
                override suspend fun login(session: ScmClientSession, email: String, password: String, code: String) = com.euedrc.bugsc.scm.ScmAccountUnavailable
            }
            val store = object : AccountCredentialStore {
                override suspend fun read(scope: ServiceScope): String? = null
                override suspend fun save(scope: ServiceScope, value: String) = Unit
                override suspend fun clear(scope: ServiceScope) = Unit
            }
            val scope = CoroutineScope(coroutineContext + SupervisorJob())
            val main = AccountSessionOwner(scope, OfficialRsiAccountService, ClientOnlineServices(scm, ClientOnlineServices.Disabled.catalog), store, {})
            val initial = ScmClientSession(email = "old@example.invalid", accessToken = "fixture-old", userId = 7)
            main.acceptScmSession(main.beginScmWorkflow(), initial)
            val owner = ClientScmWorkflowOwner(scope, provider, initial, ClientScmWorkflowRoute.PROFILE)
            var oldRead: Job? = null
            try {
                oldRead = owner.refreshProfile(); withTimeout(5_000) { entered.await() }
                owner.password = "temporary-password"
                if (switchAccount) main.acceptScmSession(main.beginScmWorkflow(), initial.copy(email = "next@example.invalid", userId = 8))
                else main.logoutScm()
                val clearedBeforeRecomposition = owner.password.isEmpty()
                release.complete(Unit); oldRead?.join()
                assertTrue(clearedBeforeRecomposition, "Main session invalidation must synchronously clear the old page")
                assertNull(owner.state.profile, "Late old-account data must never publish")
                val readsBefore = provider.calls.count { it == "profile" }
                owner.refreshProfile()?.join()
                assertEquals(readsBefore, provider.calls.count { it == "profile" })
            } finally {
                release.complete(Unit)
                withContext(NonCancellable) { oldRead?.join() }
                owner.close(); main.retire(); scope.cancel()
            }
        }
    }

}
