package com.euedrc.bugsc.blueprint

import kotlinx.serialization.json.*

@kotlinx.serialization.Serializable
data class MissionPrerequisites(
    val crimeStatMin: Int?,
    val crimeStatMax: Int?,
    val includeCrimeStatWhenSharing: Boolean?,
    val requiredContractTags: List<String>,
    val excludedContractTags: List<String>,
    val locationNames: List<String>,
    val otherConditionKeys: List<String>,
    val requiredContractCount: Int? = null,
    val contractTitlesByTag: Map<String, List<String>> = emptyMap(),
) {
    val isEmpty: Boolean
        get() = crimeStatMin == null && crimeStatMax == null && includeCrimeStatWhenSharing == null &&
            requiredContractTags.isEmpty() && excludedContractTags.isEmpty() &&
            locationNames.isEmpty() && otherConditionKeys.isEmpty() && requiredContractCount == null

    /** Known conditions are independent; opaque contract tags never become guessed task names. */
    fun displayLines(): List<String> = buildList {
        if (crimeStatMin != null || crimeStatMax != null) {
            add("罪值要求：${crimeStatMin ?: "未提供"} ~ ${crimeStatMax ?: "未提供"}")
        }
        includeCrimeStatWhenSharing?.let {
            add(if (it) "共享任务时也检查罪值" else "共享任务时不检查罪值")
        }
        if (requiredContractTags.isNotEmpty() || requiredContractCount != null) {
            val count = requiredContractCount?.let {
                if (requiredContractTags.isNotEmpty()) "${requiredContractTags.size} 项内部标记中至少满足 $it 项" else "至少 $it 项"
            } ?: "${requiredContractTags.size} 项标记"
            add("前置合约：$count。" + contractNames(requiredContractTags))
        }
        if (excludedContractTags.isNotEmpty()) {
            add("需不具备特定完成标记 ${excludedContractTags.size} 项。" + contractNames(excludedContractTags))
        }
        if (locationNames.isNotEmpty()) add("地点条件：${locationNames.joinToString(" / ")}")
        if (otherConditionKeys.isNotEmpty()) add("还有 ${otherConditionKeys.size} 项来源条件，暂未提供可读说明")
        if (isEmpty) add("来源未提供前置条件")
    }

    private fun contractNames(tags: List<String>): String {
        val names = tags.flatMap { contractTitlesByTag[it].orEmpty() }.distinct()
        if (names.isEmpty()) return "来源仅提供内部标签，可读任务名暂不可用"
        val missing = tags.count { contractTitlesByTag[it].isNullOrEmpty() }
        val suffix = if (missing > 0) "。另有 ${missing} 项标记的可读任务名暂不可用" else ""
        return "关联任务：" + names.joinToString("、") + suffix
    }

    companion object {
        val EMPTY = MissionPrerequisites(null, null, null, emptyList(), emptyList(), emptyList(), emptyList())
        fun parseJson(text: String) = parse(Json.parseToJsonElement(text).jsonObject)

        internal fun parse(value: JsonObject): MissionPrerequisites {
            val crime = value.obj("crimeStat")
            val completed = value.obj("completedContractTags")
            val locationKeys = setOf("locality", "location", "locations", "resolvedLocations", "locationProperty", "tagSearchLocations", "subLocationVariants", "propertyLocations")
            val knownKeys = locationKeys + setOf("crimeStat", "completedContractTags", "contractTitlesByTag")
            val locations = linkedSetOf<String>()
            locationKeys.forEach { key -> value[key]?.let { collectLocationNames(it, locations) } }
            fun strings(key: String) = completed.array(key).mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            return MissionPrerequisites(
                crimeStatMin = (crime["min"] as? JsonPrimitive)?.intOrNull,
                crimeStatMax = (crime["max"] as? JsonPrimitive)?.intOrNull,
                includeCrimeStatWhenSharing = (crime["includeWhenSharing"] as? JsonPrimitive)?.booleanOrNull,
                requiredContractTags = strings("tags"),
                excludedContractTags = strings("excludedTags"),
                locationNames = locations.toList(),
                otherConditionKeys = value.keys.filterNot(knownKeys::contains).sorted(),
                contractTitlesByTag = value.obj("contractTitlesByTag").mapValues { (_, raw) ->
                    (raw as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
                },
                requiredContractCount = (completed["requiredCountValue"] as? JsonPrimitive)?.intOrNull,
            )
        }

        private fun collectLocationNames(value: JsonElement, output: MutableSet<String>) {
            when (value) {
                is JsonArray -> value.forEach { collectLocationNames(it, output) }
                is JsonObject -> {
                    listOf("name", "system", "planet", "moon").forEach { key -> value.text(key).takeIf(String::isNotBlank)?.let(output::add) }
                    value.values.forEach { collectLocationNames(it, output) }
                }
                else -> Unit
            }
        }
    }
}
