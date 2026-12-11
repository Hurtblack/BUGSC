package com.euedrc.bugsc.blueprint

import kotlin.math.abs

data class ScCraftStatRow(
    val statKey: String,
    val name: String,
    val base: String,
    val enhanced: String,
    val change: String,
    val baseValue: Double? = null,
    val enhancedValue: Double? = null,
) {
    val changeLabel: String get() = when {
        change != "." -> "变化：$change"
        baseValue != null -> "无变化"
        else -> "变化：—"
    }
}

object ScCraftStatPresenter {
    /** Decimal HALF_UP, matching Android's Formatter without a JVM dependency. */
    fun fixed(value: Double, places: Int): String {
        require(places >= 0)
        if (!value.isFinite()) return value.toString()
        val parts = abs(value).toString().lowercase().split('e')
        val mantissa = parts[0]
        val exponent = parts.getOrNull(1)?.toInt() ?: 0
        val digits = mantissa.replace(".", "")
        val decimalPosition = mantissa.substringBefore('.').length + exponent
        val whole = if (decimalPosition <= 0) "0" else digits.padEnd(decimalPosition, '0').take(decimalPosition)
        val fraction = if (decimalPosition < 0) "0".repeat(-decimalPosition) + digits
            else digits.drop(decimalPosition)
        val padded = fraction.padEnd(places + 1, '0')
        var kept = (whole + padded.take(places)).trimStart('0').ifEmpty { "0" }
        if (padded[places] >= '5') {
            val incremented = kept.toCharArray()
            var carry = true
            for (i in incremented.lastIndex downTo 0) {
                if (incremented[i] == '9') incremented[i] = '0'
                else { incremented[i]++; carry = false; break }
            }
            kept = (if (carry) "1" else "") + incremented.concatToString()
        }
        kept = kept.padStart(places + 1, '0')
        val sign = if (value < 0) "-" else ""
        return sign + kept.dropLast(places) + if (places == 0) "" else "." + kept.takeLast(places)
    }
    fun signedFixed(value: Double, places: Int) = (if (value >= 0) "+" else "") + fixed(value, places)
    private fun percent(value: Double) = signedFixed(value * 100, 2) + "%"

    fun value(value: Double): String = when {
        value == 0.0 -> "0"
        abs(value) >= 1000 -> fixed(value, 0).let { raw ->
            val sign = if (raw.startsWith('-')) "-" else ""
            sign + raw.removePrefix("-").reversed().chunked(3).joinToString(",").reversed()
        }
        abs(value) >= 10 -> fixed(value, 1)
        abs(value) >= 1 -> fixed(value, 2)
        else -> fixed(value, 4)
    }

    private fun change(delta: Double, absolute: Boolean): String = when {
        abs(delta) < 1e-9 -> "."
        absolute -> (if (delta >= 0) "+" else "") + delta.toInt()
        else -> percent(delta)
    }

    fun rows(
        blueprint: ScCraftBlueprint,
        bases: Map<String, Double>,
        qualities: Map<String, Int> = emptyMap(),
    ): List<ScCraftStatRow> {
        val effects = blueprint.slots.flatMap { slot ->
            slot.qualityEffects.map { it to it.deltaAt(qualities[slot.slot] ?: 500) }
        }
        val deltas = effects.groupBy { it.first.statLocKey }.mapValues { (_, values) -> values.sumOf { it.second } }
        val result = mutableListOf<ScCraftStatRow>()
        val damageKey = "statname_gpp_weapon_damage"
        val rpmKey = "statname_gpp_weapon_firerate"
        val damage = bases[damageKey]
        val rpm = bases[rpmKey]
        if (damage != null && rpm != null) {
            val base = damage * rpm / 60
            val enhanced = base * (1 + (deltas[damageKey] ?: 0.0)) * (1 + (deltas[rpmKey] ?: 0.0))
            result += ScCraftStatRow(
                "derived_dps", "武器 DPS", fixed(base, 2), fixed(enhanced, 2),
                change(if (base == 0.0) 0.0 else enhanced / base - 1, false), base, enhanced,
            )
        }
        effects.map { it.first }.distinctBy { it.statLocKey }.sortedBy { it.stat }.forEach { effect ->
            val key = effect.statLocKey
            val delta = deltas.getValue(key)
            if (key == "statname_gpp_armor_damagemitigation") {
                val armorTypes = listOf(
                    "" to "物理减伤", "_energy" to "能量减伤", "_distortion" to "畸变减伤",
                    "_thermal" to "热减伤", "_biochemical" to "生化减伤", "_stun" to "眩晕减伤",
                )
                val available = armorTypes.filter { bases[key + it.first] != null }
                if (available.isEmpty()) {
                    result += ScCraftStatRow(key, "护甲减伤", "暂无基准", "暂无基准", change(delta, false))
                }
                available.forEach { (suffix, label) ->
                    val base = bases.getValue(key + suffix)
                    val enhanced = base * (1 + delta)
                    result += ScCraftStatRow(key + suffix, label, percent(base), percent(enhanced), change(delta, false), base, enhanced)
                }
            } else {
                val base = bases[key]
                val absolute = effect.isAbsoluteStepStat()
                val enhanced = base?.let { if (absolute) it + delta else it * (1 + delta) }
                val recoil = key in setOf(
                    "statname_gpp_weapon_recoil_smoothness", "statname_gpp_weapon_recoil_handling", "statname_gpp_weapon_recoil_kick",
                )
                result += ScCraftStatRow(
                    key, ScCraftLabels.localizeStatName(effect.stat, key),
                    base?.let(::value) ?: if (recoil) "+0.00%" else "暂无基准",
                    enhanced?.let(::value) ?: if (recoil) percent(delta) else "暂无基准",
                    if (base == null && recoil) "." else change(delta, absolute), base, enhanced,
                )
            }
        }
        return result
    }
}
