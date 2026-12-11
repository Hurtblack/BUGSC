@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
package com.euedrc.bugsc.client

import com.euedrc.bugsc.agent.MobiGuideProtocol
import com.euedrc.bugsc.blueprint.MissionSpecialFilter
import com.euedrc.bugsc.mining.MiningCatalog
import com.euedrc.bugsc.mining.MiningPresenter
import com.euedrc.bugsc.shipfit.ShipSearchResolver
import com.euedrc.bugsc.wikelo.WikeloCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import scmobiglas.composeapp.generated.resources.Res

/** Actual packaged repositories only; this adapter cannot reach SCM or submit actions. */
internal class PackagedGuideTools(
    private val openCatalog: suspend () -> PackagedDiskCatalog = { PackagedDiskCatalog.open() },
    private val read: suspend (String) -> String = { path -> Res.readBytes("files/$path").decodeToString(throwOnInvalidSequence = true) },
) : GuideLocalTools {
    private val lock = Mutex()
    private var catalog: PackagedDiskCatalog? = null
    private var mining: MiningCatalog? = null
    private var wikelo: WikeloCatalog? = null
    private suspend fun catalog() = catalog ?: openCatalog().also { catalog = it }
    private suspend fun mining() = mining ?: MiningCatalog.parse(
        read("mining/mining_data.json"), read("mining/element_translations.json"),
        read("mining/location_translations.json"), read("mining/manifest.json"),
    ).also { mining = it }
    private suspend fun wikelo() = wikelo ?: WikeloCatalog.parse(read("wikelo/banu_trades.json"), read("wikelo/banu_materials.json"))
        .also { wikelo = it }

    override suspend fun search(name: String, term: String): GuideToolResult = withContext(Dispatchers.Default) {
        require(name in MobiGuideProtocol.localTools && term.isNotBlank() && term.length <= 512)
        lock.withLock {
            currentCoroutineContext().ensureActive()
            val (count, rows) = when (name) {
                "search_ship" -> {
                    val found = ShipSearchResolver.search(term, catalog().ships())
                    found.size to found.take(5).map { row ->
                        val ship = catalog().ship(row.id) ?: row
                        buildList {
                            add(ShipSearchResolver.displayLabel(ship))
                            ship.manufacturer?.let { add("制造商：$it") }
                            ship.crew?.let { add("船员：$it") }
                            ship.cargo?.let { add("货仓：$it") }
                            ship.sizeClass?.let { add("尺寸级别：$it") }
                            ship.salePriceCents?.takeIf { it > 0 }?.let { add("本地参考商城价：USD ${it / 100}.${(it % 100).toString().padStart(2, '0')}") }
                            add("本地已知装备槽位：${ship.slots.size}；不代表原厂配装")
                        }.joinToString("；")
                    }
                }
                "search_blueprint" -> {
                    val found = catalog().blueprints().filter { it.matches(term, "All") }.sortedBy { it.displayName }
                    found.size to found.take(5).map { summary ->
                        val detail = catalog().blueprint(summary.nameEn)
                        buildList {
                            add(summary.displayName)
                            add("类别：${summary.category}")
                            detail?.blueprint?.let { blueprint ->
                                add("制作时间：${blueprint.craftTimeSeconds}秒")
                                blueprint.slots.forEach { slot -> add("材料：${detail.displayName(slot.material)}，${slot.quantityScu} SCU") }
                            } ?: add("材料选项：${summary.materials.joinToString("、")}")
                            add("品质曲线和完整材料选项请打开蓝图图鉴")
                        }.joinToString("；")
                    }
                }
                "search_mission" -> {
                    val found = catalog().missions().filter { it.matches(term, "__all__", "__all__", MissionSpecialFilter.ALL) }.sortedByDescending { it.rewardUec }
                    found.size to found.take(5).map { mission ->
                        buildList {
                            add(mission.displayTitle)
                            add(mission.cardSecondaryLine)
                            mission.rewardUec?.let { add("奖励：$it aUEC") }
                            mission.illegal?.let { add(if (it) "非法任务" else "合法任务") }
                            add("星系：${mission.availableSystems.joinToString("、").ifBlank { "未知" }}")
                            add("完整前置、地点和奖励池请打开任务搜索")
                        }.filter(String::isNotBlank).joinToString("；")
                    }
                }
                "search_mining" -> {
                    val data = mining()
                    val found = data.search(term)
                    found.size to found.take(5).map { mineral ->
                        val occurrences = data.occurrences(mineral.guid)
                        buildList {
                            add(mineral.displayName)
                            add("稀有度：${MiningPresenter.rarity(mineral.rarity)}")
                            add(MiningPresenter.properties(mineral).joinToString("；") { "${it.first}：${it.second}" })
                            add("已知产地共${occurrences.size}处，以下列出前5处；完整列表请打开矿物查询")
                            occurrences.take(5).forEach { row -> add("${row.location.systemDisplay} / ${row.location.displayName}：${MiningPresenter.occurrence(row)}") }
                        }.joinToString("\n")
                    }
                }
                else -> {
                    val data = wikelo()
                    val found = data.search(term)
                    found.size to found.take(5).map { trade ->
                        buildList {
                            add("${trade.nameCn} (${trade.nameEn})")
                            add("快照状态：${if (trade.available) "标记可用" else "标记不可用"}，不是实时服务检查")
                            trade.rewardItem?.let { add("获得：$it") }
                            trade.favorCost?.let { add("人情花费：$it") }
                            trade.materials.forEach { material -> add("材料：${material.nameCn} × ${material.qty?.toString() ?: "未知"} ${material.unit ?: "个"}") }
                            trade.notes?.let { add("备注：$it") }
                        }.joinToString("；")
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            val title = MobiGuideProtocol.localTools.getValue(name)
            val text = if (count == 0) "$title：本地快照没有匹配资料，可换中文或英文关键词；这不代表实时服务无数据。"
                else "$title：本地快照命中${count}项，返回前${rows.size}项。\n${rows.joinToString("\n\n")}"
            GuideToolResult(
                if (text.length <= 12_000) text else text.take(11_800) + "\n资料超过本轮长度限制，以上仅为部分结果；完整内容请进入对应查询页。",
                "本地打包数据", count > 0,
            )
        }
    }
}
