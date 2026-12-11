package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.data.*
import com.euedrc.bugsc.shipfit.flattenSlots

@Composable
internal fun OnlineCatalogSelectedShip(
    owner: OnlineCatalogShipOwner,
    hit: CatalogHit,
    catalog: PackagedDiskCatalog?,
    editors: ShipFitEditorOwner,
    modifier: Modifier,
) {
    val view = owner.detail?.takeIf { it.record.identity.id == hit.id }
    var fitting by rememberSaveable(hit.id) { mutableStateOf(false) }
    val state = rememberLazyListState()
    if (fitting && view?.fittingShip != null && catalog != null) {
        ShipLoadoutPage(catalog, view.fittingShip, editors, { fitting = false }, modifier)
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = owner.available && !owner.detailLoading, onClick = { owner.select(hit, forceRefresh = true) }) { Text("刷新在线详情") }
        owner.detailMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (owner.detailLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            view == null && owner.detailLoading -> Text("正在加载在线详情")
            view == null -> Text("暂无可用在线详情或本地缓存，可重试刷新")
            else -> {
                val record = view.record
                val facts = remember(record) { onlineCatalogShipFacts(record) }
                val slots = remember(record.loadout.slots) { record.loadout.slots.flattenSlots() }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(record.identity.nameCn?.takeIf(String::isNotBlank) ?: record.identity.name, style = MaterialTheme.typography.titleLarge) }
                    if (!record.identity.nameCn.isNullOrBlank()) item { Text(record.identity.name) }
                    item { Text(when (record.source) {
                        ShipDataSource.ONLINE -> "在线目录数据"
                        ShipDataSource.CACHED_ONLINE -> "已缓存在线数据"
                        ShipDataSource.LOCAL, ShipDataSource.LOCAL_FALLBACK -> "本地打包数据（在线查询回退）"
                    }, style = MaterialTheme.typography.bodySmall) }
                    if (record.localSupplemented) item { Text("缺失静态字段由同一飞船的本地快照补充；在线商业字段保持原值。", style = MaterialTheme.typography.bodySmall) }
                    item { CatalogImage(listOfNotNull(record.identity.imageUrl, record.identity.backupImageUrl), "${record.identity.name} 飞船图片", Modifier.fillMaxWidth().height(180.dp), maxEdge = 1024) }
                    record.identity.officialUrl?.takeIf(String::isNotBlank)?.let { url -> item {
                        if (onlineCatalogOfficialUrlAllowed(url)) ShipOfficialAction(url)
                        else Text("来源提供的官网链接不符合当前安全打开规则，未打开。", style = MaterialTheme.typography.bodySmall)
                    } }
                    items(facts) { (label, value) -> Text("$label：$value") }
                    item {
                        Button(enabled = catalog != null && view.fittingShip != null, onClick = { fitting = true }) { Text("打开本地配装") }
                        Text("在线槽位、锁定状态与默认装备只读；配装编辑仍使用本地快照与本地预设，不把在线定义冒充本地兼容模板。", style = MaterialTheme.typography.bodySmall)
                        if (view.fittingShip == null) Text("没有相同稳定ID的本地飞船，暂不能进入本地配装。", style = MaterialTheme.typography.bodySmall)
                    }
                    if (record.equipmentSummary.isNotEmpty()) {
                        item { Text("来源提供的原始装备摘要", style = MaterialTheme.typography.titleMedium) }
                        items(record.equipmentSummary) { equipment ->
                            Text("${equipment.category} · ${equipment.nameCn ?: equipment.name} (${equipment.name}) · ${equipment.itemType} · S${equipment.size?.toString() ?: "未知"} × ${equipment.count}")
                        }
                    }
                    item { Text("来源槽位（${slots.size}）", style = MaterialTheme.typography.titleMedium) }
                    if (slots.isEmpty()) item { Text("来源未提供可用槽位资料") }
                    items(slots) { slot ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${slot.portName} · ${slot.key}")
                                Text("${slot.compatibleTypes.joinToString(" / ")} · S${slot.minSize ?: slot.size ?: "未知"} – S${slot.maxSize ?: slot.size ?: "未知"} × ${slot.count}")
                                Text(if (slot.locked) "来源标记：锁定" else "来源标记：未锁定")
                                slot.defaultComponentId?.let { Text("默认组件ID：$it") }
                                slot.controlledBy?.let { Text("控制关联：$it") }
                                slot.parentKey?.let { Text("父槽位：$it") }
                            }
                        }
                    }
                    if (record.loadout.defaultComponents.isNotEmpty()) {
                        item { Text("来源默认装配映射", style = MaterialTheme.typography.titleMedium) }
                        items(record.loadout.defaultComponents.entries.toList()) { entry -> Text("${entry.key} → ${entry.value}") }
                    }
                    if (record.loadout.components.isNotEmpty()) {
                        item { Text("来源组件资料", style = MaterialTheme.typography.titleMedium) }
                        items(record.loadout.components) { component ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${component.nameCn ?: component.name} (${component.name}) · ${component.id}")
                                Text("类型：${component.type} · 资源：${component.resource} · 尺寸：${component.size?.let { "S$it" } ?: "未知"}")
                                component.grade?.let { Text("等级：$it") }; component.manufacturer?.let { Text("制造商：$it") }
                                component.powerValue?.let { Text("功耗源值：$it") }; component.health?.let { Text("耐久：$it") }
                                component.priceUec?.let { Text("价格：$it aUEC") }
                                if (component.purchaseLocations.isNotEmpty()) Text("购买地点：${component.purchaseLocations.joinToString("、")}")
                                component.gameVersion?.let { Text("组件版本：$it") }
                                Text(if (component.detailLoaded) "来源已加载组件详情" else "来源仅提供轻量组件资料", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    item { Text("在线飞船详情结束", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

internal fun onlineCatalogOfficialUrlAllowed(url: String): Boolean = platformIsNewsImageUrl(url) &&
    (url.startsWith("https://robertsspaceindustries.com/", true) || url.startsWith("https://www.robertsspaceindustries.com/", true))

/** Render directly from the complete record; the local ShipCard projection would lose fields. */
internal fun onlineCatalogShipFacts(record: ShipRecord): List<Pair<String, String>> = buildList {
    fun value(label: String, v: Any?) { v?.toString()?.takeIf(String::isNotBlank)?.let { add(label to it) } }
    fun flag(label: String, v: Boolean?) { v?.let { add(label to if (it) "是" else "否") } }
    fun money(label: String, cents: Long?) { cents?.let { value(label, "USD ${onlineCatalogMoney(it)}") } }
    fun list(label: String, values: List<String>) { if (values.isNotEmpty()) value(label, values.joinToString("、")) }
    value("稳定ID", record.identity.id)
    value("制造商", record.identity.manufacturer); value("定位", record.identity.role); value("船员", record.identity.crew)
    record.identity.cargoScu?.let { value("货舱", "$it SCU") }
    record.gameVersion?.let { value("来源游戏版本", it) }
    record.dimensions?.let { value("长（m）", it.length); value("宽（m）", it.beam); value("高（m）", it.height) }
    record.commerce?.let {
        money("商店价格", it.storePriceCents); money("CCU参考价", it.ccuPriceCents); money("当前Warbond价", it.currentWarbondPriceCents); money("历史Warbond价", it.historicalWarbondPriceCents)
        flag("可购买CCU", it.ccuPurchasable); value("游戏币价格（aUEC）", it.uecPrice); flag("可用游戏币购买", it.uecPurchasable); list("游戏币购买地点", it.uecPurchaseLocations)
        value("租赁价格（aUEC）", it.rentalPrice); flag("可租赁", it.rentable); list("租赁地点", it.rentalLocations); flag("已交付", it.delivered); list("代用载具", it.loanVehicles)
    }
    record.durability?.let { value("船体耐久", it.bodyHp); value("装甲耐久", it.armorHp); value("氢燃料（SCU）", it.hydrogenFuelScu); value("量子燃料（SCU）", it.quantumFuelScu) }
    record.flight?.let {
        value("SCM速度", it.scmSpeed); value("NAV速度", it.navSpeed); value("前向加力", it.forwardBoost); value("后向加力", it.reverseBoost)
        it.pitch?.let { axis -> value("俯仰默认", axis.default); value("俯仰加力", axis.boost) }
        it.roll?.let { axis -> value("滚转默认", axis.default); value("滚转加力", axis.boost) }
        it.yaw?.let { axis -> value("偏航默认", axis.default); value("偏航加力", axis.boost) }
    }
    record.insurance?.let { value("制造商索赔时间（秒）", it.manufacturerClaimTimeSeconds); value("制造商索赔费用（aUEC）", it.manufacturerClaimCostUec); value("保险索赔时间（秒）", it.insuredClaimTimeSeconds) }
    record.protection?.let {
        it.armorLayer.forEach { (k, v) -> value("装甲层 $k", v) }; it.body.forEach { (k, v) -> value("船体防护 $k", v) }; it.signalMultipliers.forEach { (k, v) -> value("信号乘数 $k", v) }
    }
    record.crossSection?.let { value("截面积模式", it.mode); value("截面积X", it.x); value("截面积Y", it.y); value("截面积Z", it.z) }
    record.combat?.let { value("导弹总伤害", it.missileTotalDamage); value("点防御DPS", it.pdcDps); value("武器电容量", it.weaponCapacitor) }
}

internal fun onlineCatalogMoney(cents: Long): String {
    val units = cents / 100
    val remainder = kotlin.math.abs(cents % 100)
    val sign = if (cents < 0 && units == 0L) "-" else ""
    return "$sign$units.${remainder.toString().padStart(2, '0')}"
}
