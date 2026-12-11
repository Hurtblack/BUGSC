package com.euedrc.bugsc.client

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import scmobiglas.composeapp.generated.resources.Res
import scmobiglas.composeapp.generated.resources.bg_planet_horizon

private val HomePanel = Color(0xFF0D1C27)
private val HomePanelDisabled = Color(0xFF0A151E)
private val HomeCyan = Color(0xFF5DE7FF)
private val HomeMuted = Color(0xFF7C95A8)

private data class ModuleEntry(
    val title: String,
    val description: String,
    val status: String,
    val enabled: Boolean = false,
    val iconPath: String? = null,
)

private val queryEntries = listOf(
    ModuleEntry("蓝图图鉴", "配方、品质与材料计算", "可用", enabled = true),
    ModuleEntry("任务搜索", "按任务名、类型和奖励检索", "可用", enabled = true),
    ModuleEntry("飞船查找", "本地飞船资料与完整槽位", "可用", enabled = true),
    ModuleEntry("维克洛兑换", "兑换清单与材料反查", "可用", enabled = true),
    ModuleEntry("SCM 市场", "出售、求购和订单详情", "待接入"),
    ModuleEntry("SCM 仓库", "库存和出入库操作", "待接入"),
    ModuleEntry("矿物查询", "矿石分布、概率与含量", "可用", enabled = true),
    ModuleEntry("RSI 机库库存", "登录后查询飞船、装备和 CCU", "可用", enabled = true),
)

@Composable
fun QueryHome(onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    ModuleGrid(entries = queryEntries, onOpen = { onOpen(it.title) }, modifier = modifier)
}

@Composable
private fun ModuleGrid(
    entries: List<ModuleEntry>,
    onOpen: (ModuleEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= 1100.dp -> 3
            maxWidth >= 620.dp -> 2
            else -> 1
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(entries, key = ModuleEntry::title) { entry ->
                ModuleCard(entry = entry, onClick = { if (entry.enabled) onOpen(entry) })
            }
        }
    }
}

@Composable
private fun ModuleCard(entry: ModuleEntry, onClick: () -> Unit) {
    val guide = entry.title == "MobiGuide"
    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = entry.enabled, role = Role.Button,
            onClickLabel = if (guide) "启动 MobiGuide" else "打开${entry.title}", onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = if (entry.enabled) HomePanel else HomePanelDisabled),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFF244655)),
    ) {
        if (guide) {
            Box(Modifier.fillMaxWidth().heightIn(min = 170.dp)) {
                Image(painterResource(Res.drawable.bg_planet_horizon), contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0x44203E52), HomePanel.copy(alpha = .65f))))
                    .padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("MobiGuide (AI 助手)", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("AI", color = HomeCyan, style = MaterialTheme.typography.labelMedium)
                    }
                    Text(entry.description, color = Color(0xFFB5CCD9), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(30.dp))
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(HomeCyan).padding(12.dp), contentAlignment = Alignment.Center) {
                        Text("启动 MobiGuide", color = Color(0xFF03131C), fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                entry.iconPath?.let { data ->
                    val path = remember(data) { PathParser().parsePathString(data).toPath() }
                    Canvas(Modifier.size(24.dp)) {
                        withTransform({ scale(size.width / 24f, size.height / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) }) { drawPath(path, HomeCyan) }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text(entry.description, color = HomeMuted, style = MaterialTheme.typography.bodySmall)
                }
                Text(entry.status, color = if (entry.enabled) HomeCyan else HomeMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun SectionPlaceholder(title: String, description: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
        Card(
            colors = CardDefaults.cardColors(containerColor = HomePanel),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, fontWeight = FontWeight.Bold)
                Text(description, color = HomeMuted)
            }
        }
    }
}
