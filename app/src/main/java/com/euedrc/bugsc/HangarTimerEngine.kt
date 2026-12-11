package com.euedrc.bugsc

import com.euedrc.bugsc.timer.HangarTimerEngine as SharedEngine
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor
import com.euedrc.bugsc.timer.HangarTimerEngine.Phase

/** Android compatibility facade; the timing rules live in the multiplatform shared module. */
object HangarTimerEngine {
    data class TimerState(val lights: List<String>, val phase: Char, val remainingSeconds: Long)

    fun computeStateByElapsed(
        anchors: List<String>, elapsed: Long, redToGreenSeconds: Long,
        greenToGraySeconds: Long, allGrayHoldSeconds: Long, defaultLights: List<String>,
    ): TimerState = SharedEngine.computeStateByElapsed(
        anchors.map(::toShared), elapsed, redToGreenSeconds, greenToGraySeconds,
        allGrayHoldSeconds, defaultLights.map(::toShared),
    ).let { TimerState(it.lights.map(::toLegacy), toLegacy(it.phase), it.remainingSeconds) }

    fun nextOpenAtSeconds(
        anchors: List<String>, anchorAt: Long, nowSeconds: Long, redToGreenSeconds: Long,
        greenToGraySeconds: Long, allGrayHoldSeconds: Long, defaultLights: List<String>,
    ): Long = SharedEngine.nextOpenAtSeconds(
        anchors.map(::toShared), anchorAt, nowSeconds, redToGreenSeconds,
        greenToGraySeconds, allGrayHoldSeconds, defaultLights.map(::toShared),
    )

    fun resolvePhase(lights: List<String>): Char =
        toLegacy(SharedEngine.resolvePhase(lights.map(::toShared)))

    fun phaseTotalSeconds(
        lights: List<String>, phase: Char, redToGreenSeconds: Long,
        greenToGraySeconds: Long, allGrayHoldSeconds: Long,
    ): Long = SharedEngine.phaseTotalSeconds(
        lights.map(::toShared), if (phase == 'A') Phase.CLOSED else Phase.OPEN,
        redToGreenSeconds, greenToGraySeconds, allGrayHoldSeconds,
    )

    fun advanceWholePhase(lights: MutableList<String>, phase: Char, defaultLights: List<String>): MutableList<String> =
        SharedEngine.advanceWholePhase(
            lights.map(::toShared).toMutableList(),
            if (phase == 'A') Phase.CLOSED else Phase.OPEN,
            defaultLights.map(::toShared),
        ).map(::toLegacy).toMutableList()

    fun applyTransitions(lights: MutableList<String>, from: String, to: String, steps: Int): MutableList<String> =
        SharedEngine.applyTransitions(
            lights.map(::toShared).toMutableList(), toShared(from), toShared(to), steps,
        ).map(::toLegacy).toMutableList()

    private fun toShared(value: String) = when (value) {
        "green" -> LightColor.GREEN
        "gray" -> LightColor.GRAY
        else -> LightColor.RED
    }

    private fun toLegacy(value: LightColor) = value.name.lowercase()
    private fun toLegacy(value: Phase) = if (value == Phase.CLOSED) 'A' else 'B'
}
