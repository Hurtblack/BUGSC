package com.euedrc.bugsc.blueprint

/** 任务文案里的模板占位符 → 通用中文词；未收录的占位符直接清除。 */
private val PLACEHOLDER_CN = mapOf(
    "LOCATION" to "指定地点",
    "DESTINATION" to "目的地",
    "DESTINATIONS" to "目的地",
    "TARGET" to "目标",
    "SYSTEM" to "指定星系",
    "SHIP" to "指定飞船",
    "CARGO_GRADE" to "货物",
    "OBJECTS" to "货物",
    "RANK" to "等级",
    "MULTITOOL" to "多功能工具",
)

/** 匹配 `[LOCATION]`、`[MAX_SCU]` 这类全大写模板占位符（中文方括号如 `[蓝图]` 不受影响）。 */
private val PLACEHOLDER_RE = Regex("\\[[A-Z][A-Z0-9_]*]")

/** 是否为游戏未完成数据里的占位文案（如派系名 `<= PLACEHOLDER =>`）。 */
fun String.isPlaceholderText(): Boolean =
    contains("PLACEHOLDER", ignoreCase = true) || (startsWith("<=") && endsWith("=>"))

/**
 * 把任务标题/简介里残留的英文模板占位符替换为可读中文（未收录的清除），
 * 并清理因删除占位符遗留的多余空格与标点前空格。
 */
fun cleanMissionPlaceholders(text: String): String =
    text.replace(PLACEHOLDER_RE) { m -> PLACEHOLDER_CN[m.value.trim('[', ']')] ?: "" }
        .replace(Regex("[ \\t]{2,}"), " ")
        .replace(Regex(" ([，。！？、；：）」』])"), "$1")
        .replace(Regex("([（「『]) "), "$1")
        .trim()
