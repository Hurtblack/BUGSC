package com.euedrc.bugsc.client

import com.euedrc.bugsc.timer.HangarTimerAnchor
import com.euedrc.bugsc.timer.HangarTimerEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class TimerReminderTest {
    private val anchor = HangarTimerAnchor(HangarTimerEngine.defaultLights, 1_800_000_000L)

    private class Service : TimerReminderService {
        override var available = true
        var authorization = TimerReminderPermission.NOT_DETERMINED
        var stored: TimerReminderPlan? = null
        var requests = 0
        var replacements = 0
        var cancellations = 0
        var failReplace = false
        var failCancel = false
        var omitPendingAfterReplace = false
        var request: suspend () -> TimerReminderPermission = { authorization = TimerReminderPermission.AUTHORIZED; authorization }
        override suspend fun permission() = authorization
        override suspend fun requestPermission(): TimerReminderPermission { requests++; return request() }
        override suspend fun pending() = stored
        override suspend fun replace(plan: TimerReminderPlan) {
            replacements++
            if (failReplace) error("fixture-only-private-error")
            if (!omitPendingAfterReplace) stored = plan
        }
        override suspend fun cancel() {
            cancellations++
            if (failCancel) error("fixture-only-private-error")
            stored = null
        }
    }

    @Test fun planUsesTheCurrentAnchorNextOpeningAndNonnegativeAndroidLeadRange() {
        val expected = HangarTimerEngine.nextOpenAtSeconds(anchor.lights, anchor.anchorAtSeconds, anchor.anchorAtSeconds)
        val plan = timerReminderPlan(anchor, 5, anchor.anchorAtSeconds)
        assertEquals(expected, plan.nextOpenAtSeconds)
        assertEquals(expected - 300, plan.fireAtSeconds)
        assertEquals(anchor.anchorAtSeconds, plan.anchorAtSeconds)
        assertEquals(0, timerReminderPlan(anchor, 0, anchor.anchorAtSeconds).leadMinutes)
        assertEquals(TimerReminderStatus.INVALID_LEAD, assertFailsWith<TimerReminderException> { timerReminderPlan(anchor, -1, anchor.anchorAtSeconds) }.status)
        assertEquals(TimerReminderStatus.EXPIRED, assertFailsWith<TimerReminderException> { timerReminderPlan(anchor, Int.MAX_VALUE, anchor.anchorAtSeconds) }.status)
        assertEquals(TimerReminderStatus.CLOCK_INVALID, assertFailsWith<TimerReminderException> { timerReminderPlan(anchor, 5, anchor.anchorAtSeconds - 1) }.status)
    }

    @Test fun merelyReadingStatusDoesNotRequestPermissionOrModifyPending() = runBlocking {
        val service = Service()
        val owner = TimerReminderOwner(service) { anchor.anchorAtSeconds }
        assertEquals(0, service.requests)
        owner.refresh()
        assertEquals(TimerReminderStatus.NONE, owner.state.status)
        assertEquals(TimerReminderPermission.NOT_DETERMINED, owner.state.permission)
        assertEquals(0, service.requests)
        assertEquals(0, service.replacements)
        assertEquals(0, service.cancellations)
    }

    @Test fun explicitSchedulingRequestsPermissionThenConfirmsTheActualPendingPlan() = runBlocking {
        val service = Service()
        val owner = TimerReminderOwner(service) { anchor.anchorAtSeconds }
        owner.schedule(anchor, 5)
        assertEquals(1, service.requests)
        assertEquals(1, service.replacements)
        assertEquals(TimerReminderStatus.SCHEDULED, owner.state.status)
        assertEquals(service.stored, owner.state.pending)
        owner.schedule(anchor, 30)
        assertEquals(1, service.requests)
        assertEquals(2, service.replacements)
        assertEquals(30, owner.state.pending?.leadMinutes)
    }

    @Test fun deniedPermissionAndTargetsThatExpiredDuringThePromptNeverSchedule() = runBlocking {
        var now = anchor.anchorAtSeconds
        val service = Service().apply { authorization = TimerReminderPermission.DENIED }
        val owner = TimerReminderOwner(service) { now }
        owner.schedule(anchor, 5)
        assertEquals(TimerReminderStatus.DENIED, owner.state.status)
        assertEquals(0, service.requests)
        assertEquals(0, service.replacements)
        service.authorization = TimerReminderPermission.NOT_DETERMINED
        service.request = { now += 7200; service.authorization = TimerReminderPermission.AUTHORIZED; service.authorization }
        owner.schedule(anchor, 5)
        assertEquals(TimerReminderStatus.EXPIRED, owner.state.status)
        assertEquals(0, service.replacements)
    }

    @Test fun failuresKeepTheLastKnownReminderAndNeverReportSuccessWithoutPendingEvidence() = runBlocking {
        val service = Service().apply { authorization = TimerReminderPermission.AUTHORIZED }
        val owner = TimerReminderOwner(service) { anchor.anchorAtSeconds }
        owner.schedule(anchor, 5)
        val saved = owner.state.pending
        service.failReplace = true
        owner.schedule(anchor, 30)
        assertEquals(TimerReminderStatus.FAILED, owner.state.status)
        assertEquals(saved, owner.state.pending)
        service.failReplace = false
        service.stored = null
        service.omitPendingAfterReplace = true
        owner.schedule(anchor, 30)
        assertEquals(TimerReminderStatus.FAILED, owner.state.status)
        assertNull(owner.state.pending)
    }

    @Test fun cancellationChecksActualPendingAndFailureRemainsRetryable() = runBlocking {
        val service = Service().apply { authorization = TimerReminderPermission.AUTHORIZED }
        val owner = TimerReminderOwner(service) { anchor.anchorAtSeconds }
        owner.schedule(anchor, 5)
        service.failCancel = true
        owner.cancel()
        assertEquals(TimerReminderStatus.FAILED, owner.state.status)
        assertNotNull(owner.state.pending)
        service.failCancel = false
        owner.cancel()
        assertEquals(TimerReminderStatus.CANCELLED, owner.state.status)
        assertNull(owner.state.pending)
    }

    @Test fun cancellingWhileAuthorizationIsPendingCannotEnqueueANotification() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val wait = CompletableDeferred<TimerReminderPermission>()
        val service = Service().apply { request = { entered.complete(Unit); wait.await() } }
        val owner = TimerReminderOwner(service) { anchor.anchorAtSeconds }
        val work = launch { owner.schedule(anchor, 5) }
        entered.await()
        work.cancelAndJoin()
        wait.complete(TimerReminderPermission.AUTHORIZED)
        assertEquals(0, service.replacements)
        assertFalse(owner.state.busy)
    }

    @Test fun aLaterCalibrationDoesNotSilentlyReplaceAnExistingReminder() = runBlocking {
        val service = Service().apply { authorization = TimerReminderPermission.AUTHORIZED }
        val owner = TimerReminderOwner(service) { anchor.anchorAtSeconds }
        owner.schedule(anchor, 5)
        val saved = service.stored
        val changed = anchor.copy(anchorAtSeconds = anchor.anchorAtSeconds + 50)
        assertNotEquals(saved?.nextOpenAtSeconds, HangarTimerEngine.nextOpenAtSeconds(changed.lights, changed.anchorAtSeconds, changed.anchorAtSeconds))
        owner.refresh()
        assertEquals(saved, service.stored)
        assertEquals(1, service.replacements)
    }

    @Test fun unsupportedPlatformsAndInvalidAcceptanceNamespacesFailClosed() = runBlocking {
        val service = Service().apply { available = false }
        val owner = TimerReminderOwner(service) { anchor.anchorAtSeconds }
        owner.schedule(anchor, 5)
        assertEquals(TimerReminderStatus.UNAVAILABLE, owner.state.status)
        assertEquals(0, service.requests)
        val normal = timerReminderRequestId(null)
        val one = timerReminderRequestId("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee")
        val other = timerReminderRequestId("ffffffff-bbbb-cccc-dddd-eeeeeeeeeeee")
        assertNotEquals(normal, one)
        assertNotEquals(one, other)
        assertEquals(one, timerReminderRequestId("AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE"))
        assertFailsWith<IllegalArgumentException> { timerReminderRequestId("invalid") }
        Unit
    }

    @Test fun quietAuthorizationIsRetainedWithoutPretendingAnAudibleAlertWasGranted() = runBlocking {
        val service = Service().apply { authorization = TimerReminderPermission.QUIET }
        val owner = TimerReminderOwner(service) { anchor.anchorAtSeconds }
        owner.schedule(anchor, 5)
        assertEquals(TimerReminderStatus.SCHEDULED, owner.state.status)
        assertEquals(TimerReminderPermission.QUIET, owner.state.permission)
        assertEquals(0, service.requests)
    }
}
