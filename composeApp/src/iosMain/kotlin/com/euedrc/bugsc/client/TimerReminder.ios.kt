@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.Foundation.*
import platform.UserNotifications.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

private val reminderMutations = Mutex()

internal actual fun platformTimerReminderService(): TimerReminderService {
    val id = runCatching { timerReminderRequestId(IosSessionHooks.credentialNamespaceForAcceptance) }.getOrNull()
        ?: return UnsupportedTimerReminderService
    return IosTimerReminderService(id)
}

internal actual fun formatTimerReminderTime(epochSeconds: Long): String = NSDateFormatter().apply {
    dateFormat = "yyyy-MM-dd HH:mm:ss"
}.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochSeconds.toDouble()))

private class IosTimerReminderService(private val identifier: String) : TimerReminderService {
    override val available = true
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    override suspend fun permission(): TimerReminderPermission = suspendCancellableCoroutine { continuation ->
        center.getNotificationSettingsWithCompletionHandler { settings ->
            if (continuation.isActive) continuation.resume(when (settings?.authorizationStatus) {
                UNAuthorizationStatusAuthorized -> TimerReminderPermission.AUTHORIZED
                UNAuthorizationStatusProvisional, UNAuthorizationStatusEphemeral -> TimerReminderPermission.QUIET
                UNAuthorizationStatusNotDetermined -> TimerReminderPermission.NOT_DETERMINED
                else -> TimerReminderPermission.DENIED
            })
        }
    }

    override suspend fun requestPermission(): TimerReminderPermission {
        suspendCancellableCoroutine<Unit> { continuation ->
            center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { _, error ->
                if (continuation.isActive) {
                    if (error == null) continuation.resume(Unit)
                    else continuation.resumeWithException(TimerReminderException(TimerReminderStatus.FAILED))
                }
            }
        }
        currentCoroutineContext().ensureActive()
        return permission()
    }

    override suspend fun pending(): TimerReminderPlan? = suspendCancellableCoroutine { continuation ->
        center.getPendingNotificationRequestsWithCompletionHandler { requests ->
            if (continuation.isActive) {
                try {
                    val request = requests.orEmpty().filterIsInstance<UNNotificationRequest>().singleOrNull { it.identifier == identifier }
                    continuation.resume(request?.let(::readPlan))
                } catch (_: Exception) { continuation.resumeWithException(TimerReminderException(TimerReminderStatus.FAILED)) }
            }
        }
    }

    override suspend fun replace(plan: TimerReminderPlan) = reminderMutations.withLock {
        currentCoroutineContext().ensureActive()
        val calendar = checkNotNull(NSCalendar.calendarWithIdentifier(NSCalendarIdentifierGregorian)).apply {
            timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
        }
        val components = calendar.components(NSCalendarUnitYear or NSCalendarUnitMonth or NSCalendarUnitDay or
            NSCalendarUnitHour or NSCalendarUnitMinute or NSCalendarUnitSecond,
            fromDate = NSDate.dateWithTimeIntervalSince1970(plan.fireAtSeconds.toDouble())).apply {
            this.calendar = calendar
            timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
        }
        val content = UNMutableNotificationContent().apply {
            setTitle("行政机库开放提醒")
            setBody(if (plan.leadMinutes == 0) "按设置时的校准，行政机库预计现在开放。" else "按设置时的校准，行政机库预计 ${plan.leadMinutes} 分钟后开放。")
            setSound(UNNotificationSound.defaultSound())
            setUserInfo(mapOf("version" to "1", "fireAt" to plan.fireAtSeconds.toString(),
                "openAt" to plan.nextOpenAtSeconds.toString(), "lead" to plan.leadMinutes.toString(), "anchorAt" to plan.anchorAtSeconds.toString()))
        }
        val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(components, repeats = false)
        val request = UNNotificationRequest.requestWithIdentifier(identifier, content, trigger)
        // An accepted add can outlive navigation cancellation. Hold the mutation lane until its
        // completion so an old add cannot race a later explicit cancellation or replacement.
        withContext(NonCancellable) {
            suspendCoroutine<Unit> { continuation ->
                center.addNotificationRequest(request) { error ->
                    if (error == null) continuation.resume(Unit)
                    else continuation.resumeWithException(TimerReminderException(TimerReminderStatus.FAILED))
                }
            }
        }
    }

    override suspend fun cancel() = reminderMutations.withLock {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            center.removePendingNotificationRequestsWithIdentifiers(listOf(identifier))
            if (pending() != null) throw TimerReminderException(TimerReminderStatus.FAILED)
        }
    }

    private fun readPlan(request: UNNotificationRequest): TimerReminderPlan {
        val info = request.content.userInfo
        check(info["version"] == "1")
        fun number(key: String) = (info[key] as? String)?.toLongOrNull() ?: error("Invalid reminder")
        val fire = number("fireAt")
        val lead = number("lead")
        check(lead in 0L..Int.MAX_VALUE.toLong())
        val trigger = request.trigger as? UNCalendarNotificationTrigger ?: error("Invalid reminder")
        check(!trigger.repeats)
        val actual = trigger.nextTriggerDate()?.timeIntervalSince1970?.toLong() ?: error("Invalid reminder")
        check(actual == fire)
        return TimerReminderPlan(actual, number("openAt"), lead.toInt(), number("anchorAt"))
    }
}
