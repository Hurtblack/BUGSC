package com.euedrc.bugsc.blueprint

import org.json.JSONObject

/** Android JSON adapter; domain parsing and curves are shared. */
fun ScCraftBlueprint.Companion.fromJson(nameEn: String, json: JSONObject): ScCraftBlueprint =
    parseJson(nameEn, json.toString())
