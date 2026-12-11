package com.euedrc.bugsc.blueprint

import com.euedrc.bugsc.data.MissionBlueprintEntity
import org.json.JSONObject

/** Navigation is an independent source relation, never inferred from actual reward drops. */
internal fun missionBlueprintLinks(root: JSONObject, availableMissionGuids: Set<String>): List<MissionBlueprintEntity> {
    val relationships = root.optJSONObject("blueprintMissions") ?: return emptyList()
    return buildList {
        for (name in relationships.keys()) {
            val guids = relationships.optJSONArray(name) ?: continue
            val seen = mutableSetOf<String>()
            for (index in 0 until guids.length()) {
                val guid = guids.optString(index)
                if (guid in availableMissionGuids && seen.add(guid)) {
                    add(MissionBlueprintEntity(guid, name, index, null))
                }
            }
        }
    }
}
