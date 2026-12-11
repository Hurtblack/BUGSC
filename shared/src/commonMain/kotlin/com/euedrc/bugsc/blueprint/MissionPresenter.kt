package com.euedrc.bugsc.blueprint

/** Platform-neutral task display; preserve exact currency and source probability/time precision. */
object MissionPresenter {
    fun integer(value: Long): String {
        val text = value.toString()
        val negative = text.startsWith('-')
        return (if (negative) "-" else "") + text.removePrefix("-").reversed().chunked(3).joinToString(",").reversed()
    }
    fun listReward(amount: Long?): String = amount?.let { "报酬 ${integer(it)} aUEC" } ?: "报酬未提供"

    fun listSharing(shared: Boolean?): String = when (shared) {
        true -> "可共享"
        false -> "不可共享"
        null -> "共享状态未知"
    }

    fun listContext(secondary: String, flags: List<String>) =
        (listOf(secondary).filter(String::isNotBlank) + flags).joinToString(" · ")

    fun decimal(value: Double) = value.toString().removeSuffix(".0")
    fun probability(value: Double) = "${decimal(kotlin.math.round(value * 100000000.0) / 1000000.0)}%"
    fun location(value: MissionLocation) = value.displayName + (value.context?.let { " · $it" } ?: "")
    fun pool(value: MissionBlueprintReward) = listOfNotNull(value.poolName ?: "暂无奖励池名称", value.chance?.let(::probability), value.trigger).joinToString(" · ")
    fun factionReward(value: MissionFactionReward): String = listOfNotNull(
        value.amount?.let { (if (it >= 0) "+" else "") + integer(it) } ?: "数值未提供",
        value.displayScope ?: "声望", value.displayFaction,
    ).joinToString(" · ")
    fun standing(value: MissionStanding): String = listOfNotNull(
        value.displayName ?: "名称未提供", value.minReputation?.let(::integer), value.displayScope,
        value.includeWhenSharing?.let { if (it) "共享时检查" else "共享时不检查" },
    ).joinToString(" · ")

    /** Complete informational fields; repeated rewards and locations are separate, unbounded lists. */
    fun entryCost(m: RewardMission): String? = m.buyIn?.let { "${integer(it)} aUEC" }

    fun monetaryReward(m: RewardMission): String = m.rewardUec?.let { "${integer(it)} aUEC" } ?: "未提供"

    fun information(m: RewardMission): List<Pair<String, String>> = buildList {
        add("赏金报酬" to monetaryReward(m))
        entryCost(m)?.let { add("接单成本" to it) }
        add("共享状态" to listSharing(m.canBeShared))
        addAll(otherInformation(m))
    }

    fun otherInformation(m: RewardMission): List<Pair<String, String>> = buildList {
        fun field(label: String, value: String?) { if (!value.isNullOrBlank()) add(label to value) }
        fun boolean(label: String, value: Boolean?, yes: String = "是", no: String = "否") { value?.let { field(label, if (it) yes else no) } }
        field("类型", m.typeLabel ?: "未知")
        boolean("战斗任务", m.isCombat)
        field("合法性", when(m.illegal) { true -> "非法"; false -> "合法"; null -> "来源未提供" })
        boolean("一次性", m.onceOnly)
        field("派系", m.displayFaction ?: "暂无派系信息")
        field("星系", m.displaySystems)
        field("派罗区域", m.pyroRegion.joinToString(" / "))
        field("人数上限", m.maxPlayersPerInstance?.toString())
        field("数据分类", m.category)
        boolean("监狱可用", m.availableInPrison)
        boolean("放弃后重接", m.canReacceptAfterAbandoning, "可以", "不可")
        boolean("失败后重接", m.canReacceptAfterFailing, "可以", "不可")
        field("蓝图掉率", m.rewardChance?.let(::probability))
        field("限时", m.timeToComplete?.let { "${decimal(it)} 分钟" })
        boolean("个人冷却启用", m.hasPersonalCooldown)
        field("个人冷却", m.personalCooldownTime?.let { "$it 分钟" })
        field("放弃冷却", m.abandonedCooldownTime?.let { "$it 分钟" })
        field("最低声望", m.minStanding?.let(::standing))
        field("最高声望", m.maxStanding?.let(::standing))
    }
}
