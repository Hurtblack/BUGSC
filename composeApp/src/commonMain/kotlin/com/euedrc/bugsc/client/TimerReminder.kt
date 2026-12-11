package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.euedrc.bugsc.timer.HangarTimerAnchor
import com.euedrc.bugsc.timer.HangarTimerEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class TimerReminderPermission { NOT_DETERMINED, DENIED, AUTHORIZED, QUIET }
internal enum class TimerReminderStatus { UNKNOWN, NONE, LOADED, SCHEDULED, CANCELLED, DENIED, UNAVAILABLE, INVALID_LEAD, EXPIRED, CLOCK_INVALID, FAILED }
internal class TimerReminderException(val status: TimerReminderStatus) : Exception(status.name)

internal data class TimerReminderPlan(
    val fireAtSeconds: Long,
    val nextOpenAtSeconds: Long,
    val leadMinutes: Int,
    val anchorAtSeconds: Long,
) {
    init { require(fireAtSeconds > 0 && nextOpenAtSeconds >= fireAtSeconds && leadMinutes >= 0 && anchorAtSeconds > 0) }
}

/** A notification uses the anchor captured on the user's explicit scheduling action. */
internal fun timerReminderPlan(anchor: HangarTimerAnchor, leadMinutes: Int, now: Long): TimerReminderPlan {
    if (leadMinutes < 0) throw TimerReminderException(TimerReminderStatus.INVALID_LEAD)
    if (anchor.anchorAtSeconds > now) throw TimerReminderException(TimerReminderStatus.CLOCK_INVALID)
    val next = HangarTimerEngine.nextOpenAtSeconds(anchor.lights, anchor.anchorAtSeconds, now)
    val fire = next - leadMinutes * 60L
    if (fire <= now) throw TimerReminderException(TimerReminderStatus.EXPIRED)
    return TimerReminderPlan(fire, next, leadMinutes, anchor.anchorAtSeconds)
}

internal fun timerReminderRequestId(acceptanceNamespace: String?): String {
    val base = "com.euedrc.scmobiglas.hangar-reminder"
    if (acceptanceNamespace == null) return base
    require(Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(acceptanceNamespace)) { "提醒配置无效" }
    return "$base.acceptance-${acceptanceNamespace.lowercase()}"
}

internal interface TimerReminderService {
    val available: Boolean
    suspend fun permission(): TimerReminderPermission
    /** Call only in response to the user's explicit scheduling action. */
    suspend fun requestPermission(): TimerReminderPermission
    suspend fun pending(): TimerReminderPlan?
    /** Replace this feature's one request without removing an old request before acceptance. */
    suspend fun replace(plan: TimerReminderPlan)
    /** Remove only this feature's current request. */
    suspend fun cancel()
}

internal object UnsupportedTimerReminderService : TimerReminderService {
    override val available = false
    override suspend fun permission() = TimerReminderPermission.DENIED
    override suspend fun requestPermission() = TimerReminderPermission.DENIED
    override suspend fun pending(): TimerReminderPlan? = null
    override suspend fun replace(plan: TimerReminderPlan) { throw TimerReminderException(TimerReminderStatus.UNAVAILABLE) }
    override suspend fun cancel() { throw TimerReminderException(TimerReminderStatus.UNAVAILABLE) }
}

internal data class TimerReminderState(
    val permission: TimerReminderPermission = TimerReminderPermission.NOT_DETERMINED,
    val pending: TimerReminderPlan? = null,
    val busy: Boolean = false,
    val status: TimerReminderStatus = TimerReminderStatus.UNKNOWN,
)

/** Mutations are serialized; status is published only from the actual service result. */
internal class TimerReminderOwner(private val service: TimerReminderService, private val clock: () -> Long) {
    var state by mutableStateOf(TimerReminderState())
        private set
    private val operations = Mutex()

    private suspend fun operation(block: suspend () -> Unit) = operations.withLock {
        if (!service.available) {
            state = state.copy(status = TimerReminderStatus.UNAVAILABLE)
            return@withLock
        }
        state = state.copy(busy = true)
        try { block() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: TimerReminderException) { state = state.copy(status = error.status) }
        catch (_: Exception) { state = state.copy(status = TimerReminderStatus.FAILED) }
        finally { state = state.copy(busy = false) }
    }

    suspend fun refresh() = operation {
        val permission = service.permission()
        val pending = service.pending()
        currentCoroutineContext().ensureActive()
        state = state.copy(permission = permission, pending = pending,
            status = if (pending == null) TimerReminderStatus.NONE else TimerReminderStatus.LOADED)
    }

    suspend fun schedule(anchor: HangarTimerAnchor, leadMinutes: Int) = operation {
        // Reject impossible input before asking for notification permission.
        val plan = timerReminderPlan(anchor, leadMinutes, clock())
        var permission = service.permission()
        if (permission == TimerReminderPermission.NOT_DETERMINED) permission = service.requestPermission()
        currentCoroutineContext().ensureActive()
        state = state.copy(permission = permission)
        if (permission == TimerReminderPermission.DENIED || permission == TimerReminderPermission.NOT_DETERMINED) {
            state = state.copy(status = TimerReminderStatus.DENIED)
            return@operation
        }
        // A long authorization dialog must not silently switch the notification to another cycle.
        if (plan.fireAtSeconds <= clock()) throw TimerReminderException(TimerReminderStatus.EXPIRED)
        service.replace(plan)
        val actual = service.pending()
        val currentPermission = service.permission()
        currentCoroutineContext().ensureActive()
        val permitted = currentPermission == TimerReminderPermission.AUTHORIZED || currentPermission == TimerReminderPermission.QUIET
        state = state.copy(pending = actual, permission = currentPermission,
            status = when {
                !permitted -> TimerReminderStatus.DENIED
                actual == plan -> TimerReminderStatus.SCHEDULED
                else -> TimerReminderStatus.FAILED
            })
    }

    suspend fun cancel() = operation {
        service.cancel()
        val actual = service.pending()
        currentCoroutineContext().ensureActive()
        state = state.copy(pending = actual, status = if (actual == null) TimerReminderStatus.CANCELLED else TimerReminderStatus.FAILED)
    }
}

internal expect fun platformTimerReminderService(): TimerReminderService
internal expect fun formatTimerReminderTime(epochSeconds: Long): String
