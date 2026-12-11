package com.euedrc.bugsc.blueprint

import org.json.JSONObject

/** Android JSONObject boundary; all parsing and domain rules remain shared. */
fun RewardMission.Companion.fromJson(guid: String, value: JSONObject, blueprints: List<DroppedBlueprint> = emptyList()): RewardMission =
    parseJson(guid, value.toString(), blueprints)
