package com.euedrc.bugsc.mining

import com.euedrc.bugsc.blueprint.ScCraftStatPresenter.fixed

object MiningPresenter {
    fun rarity(value: String?): String = when (value) {
        "legendary" -> "传说"; "epic" -> "史诗"; "rare" -> "稀有"; "uncommon" -> "罕见"; "common" -> "普通"; null -> "FPS 手持"; else -> value
    }
    fun occurrence(row: ElementOccurrence) = "含量 ${fixed(row.minPercent, 0)}-${fixed(row.maxPercent, 0)}% · 组合概率 ${fixed(row.part.probability * 100, 0)}% · 出现权重 ${fixed(row.probabilityInGroup * 100, 1)}%"
    fun properties(e: MiningElement): List<Pair<String, String>> = buildList {
        add("密度" to fixed(e.density, 2)); add("不稳定度" to fixed(e.instability, 0)); add("抗性" to fixed(e.resistance, 2))
        add("最佳窗口中点" to e.optimalWindowMidpoint.toString()); add("最佳窗口随机度" to e.optimalWindowRandomness.toString())
        add("最佳窗口厚度" to e.optimalWindowThinness.toString()); add("爆炸倍率" to e.explosionMultiplier.toString()); add("聚集系数" to e.clusterFactor.toString())
        e.scanSignature?.let { add("飞船扫描签名" to it.toString()) }; e.fpsScanSignature?.let { add("FPS 扫描签名" to it.toString()) }; e.groundScanSignature?.let { add("地面扫描签名" to it.toString()) }
    }
}
