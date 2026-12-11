package com.euedrc.bugsc.timer

object HangarTimerEngine {
    const val RED_TO_GREEN_SECONDS = 24L * 60L
    const val GREEN_TO_GRAY_SECONDS = 12L * 60L
    const val ALL_GRAY_HOLD_SECONDS = 5L * 60L
    val defaultLights = List(5) { LightColor.RED }

    enum class LightColor { RED, GREEN, GRAY }

    data class TimerState(
        val lights: List<LightColor>,
        val phase: Phase,
        val remainingSeconds: Long,
    )

    enum class Phase { CLOSED, OPEN }

    fun computeStateByElapsed(
        anchors: List<LightColor>,
        elapsed: Long,
        redToGreenSeconds: Long = RED_TO_GREEN_SECONDS,
        greenToGraySeconds: Long = GREEN_TO_GRAY_SECONDS,
        allGrayHoldSeconds: Long = ALL_GRAY_HOLD_SECONDS,
        defaultLights: List<LightColor> = this.defaultLights,
    ): TimerState {
        require(anchors.isNotEmpty() && defaultLights.isNotEmpty())
        require(redToGreenSeconds > 0 && greenToGraySeconds > 0 && allGrayHoldSeconds > 0)
        var current = anchors.toMutableList()
        var remaining = maxOf(0L, elapsed)
        while (true) {
            // Only the canonical reset is a complete-cycle boundary. Initial mixed
            // legacy states must finish their own phases before skipping cycles.
            if (current == defaultLights && defaultLights.all { it == LightColor.RED }) {
                val cycle = defaultLights.size * redToGreenSeconds + defaultLights.size * greenToGraySeconds + allGrayHoldSeconds
                if (remaining >= cycle) remaining %= cycle
            }
            val phase = resolvePhase(current)
            val phaseTotal = phaseTotalSeconds(current, phase, redToGreenSeconds, greenToGraySeconds, allGrayHoldSeconds)
            if (remaining >= phaseTotal) {
                current = advanceWholePhase(current, phase, defaultLights)
                remaining -= phaseTotal
                continue
            }
            if (phase == Phase.CLOSED) {
                current = applyTransitions(current, LightColor.RED, LightColor.GREEN, (remaining / redToGreenSeconds).toInt())
            } else {
                val greenCount = current.count { it == LightColor.GREEN }
                val passed = minOf(greenCount, (remaining / greenToGraySeconds).toInt())
                current = applyTransitions(current, LightColor.GREEN, LightColor.GRAY, passed)
            }
            return TimerState(current, resolvePhase(current), phaseTotal - remaining)
        }
    }

    fun nextOpenAtSeconds(
        anchors: List<LightColor>,
        anchorAt: Long,
        nowSeconds: Long,
        redToGreenSeconds: Long = RED_TO_GREEN_SECONDS,
        greenToGraySeconds: Long = GREEN_TO_GRAY_SECONDS,
        allGrayHoldSeconds: Long = ALL_GRAY_HOLD_SECONDS,
        defaultLights: List<LightColor> = this.defaultLights,
    ): Long {
        val current = computeStateByElapsed(
            anchors, maxOf(0L, nowSeconds - anchorAt), redToGreenSeconds,
            greenToGraySeconds, allGrayHoldSeconds, defaultLights,
        )
        val phaseStartsAt = maxOf(nowSeconds, anchorAt)
        return if (current.phase == Phase.CLOSED) {
            phaseStartsAt + current.remainingSeconds
        } else {
            phaseStartsAt + current.remainingSeconds + defaultLights.count { it == LightColor.RED } * redToGreenSeconds
        }
    }

    fun resolvePhase(lights: List<LightColor>): Phase =
        if (lights.any { it == LightColor.RED }) Phase.CLOSED else Phase.OPEN

    fun phaseTotalSeconds(
        lights: List<LightColor>, phase: Phase, redToGreenSeconds: Long,
        greenToGraySeconds: Long, allGrayHoldSeconds: Long,
    ): Long = if (phase == Phase.CLOSED) {
        lights.count { it == LightColor.RED } * redToGreenSeconds
    } else {
        lights.count { it == LightColor.GREEN } * greenToGraySeconds + allGrayHoldSeconds
    }

    fun advanceWholePhase(
        lights: MutableList<LightColor>, phase: Phase, defaultLights: List<LightColor>,
    ): MutableList<LightColor> = if (phase == Phase.CLOSED) {
        applyTransitions(lights, LightColor.RED, LightColor.GREEN, lights.count { it == LightColor.RED })
    } else defaultLights.toMutableList()

    fun applyTransitions(
        lights: MutableList<LightColor>, from: LightColor, to: LightColor, steps: Int,
    ): MutableList<LightColor> {
        val result = lights.toMutableList()
        var changed = 0
        for (index in result.indices) {
            if (changed >= steps) break
            if (result[index] == from) {
                result[index] = to
                changed++
            }
        }
        return result
    }
}
