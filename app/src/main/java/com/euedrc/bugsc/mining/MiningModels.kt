package com.euedrc.bugsc.mining

/** ───── 装备 (mining_equipment.json) ───── */

data class MiningLaser(
    val name: String,
    val size: Int?,                      // 1/2/...
    val grade: Int?,                     // 1=A 2=B ...
    val manufacturer: String?,
    val raw: org.json.JSONObject,        // 原始 JSON, UI 按需读字段
)

data class MiningModule(val name: String, val raw: org.json.JSONObject)
data class MiningGadget(val name: String, val raw: org.json.JSONObject)
