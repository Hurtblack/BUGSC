package com.euedrc.bugsc.blueprint

import org.json.JSONObject

fun MissionPrerequisites.Companion.fromJson(value: JSONObject?): MissionPrerequisites =
    if (value == null) EMPTY else parseJson(value.toString())
