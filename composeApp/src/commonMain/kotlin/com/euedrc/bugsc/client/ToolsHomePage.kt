package com.euedrc.bugsc.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor
import com.euedrc.bugsc.timer.HangarTimerEngine.Phase
import com.euedrc.bugsc.timer.HangarTimerSession
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiIcon
import com.euedrc.bugsc.ui.MobiIconButton
import com.euedrc.bugsc.ui.MobiPill
import com.euedrc.bugsc.ui.MobiPillKind
import com.euedrc.bugsc.ui.MobiRow
import com.euedrc.bugsc.ui.MobiSurface
import com.euedrc.bugsc.ui.MobiTag
import com.euedrc.bugsc.ui.MobiText
import com.euedrc.bugsc.ui.MobiTile
import com.euedrc.bugsc.ui.MobiTopBar
import com.euedrc.bugsc.ui.mobiTappableRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * 工具首页的改版实现。
 *
 * 结构与预览稿一致：标题行 → 服务状态 Hero → 行政机库倒计时 → 常用工具分组 →
 * MobiGuide 专属启动卡 → 其余工具分组。页面底色用 MobiBackdrop（与 Android
 * HudSpaceBackdropView 同参数），入口不叠成同尺寸卡片堆叠，组内用行与分隔线。
 */

private data class ToolsHomeEntry(
    val title: String,
    val description: String,
    val tag: String,
    val tagColor: Color,
    val icon: String,
)

private val toolsHomeEntries = listOf(
    ToolsHomeEntry("每日 WB", "官网限时 warbond 折扣船一览", "ONLINE", Mobi.Green, "tool_wb"),
    ToolsHomeEntry("BUG 分享/解决", "PC 游戏常见问题与解决方案", "ONLINE", Mobi.Green, "tool_bug"),
    ToolsHomeEntry("角色修复", "打开 RSI Character Repair，由你在官方页面确认", "RSI", Mobi.Cyan2, "tool_repair"),
)

/** 底部栏「工具」落地页。 */
@Composable
fun ToolsHome(onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val status = rememberToolsStatusState()
    val scope = rememberCoroutineScope()
    var linkFailed by remember { mutableStateOf(false) }
    Box(modifier.fillMaxSize()) {
        if (!isIosClient) MobiBackdrop(Modifier.matchParentSize(), ambient = true)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = clientPagePadding).padding(bottom = if (isIosClient) 12.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(Mobi.Gap),
        ) {
            MobiTopBar("工具")
            ToolStatusPanel(status)
            ToolsHomeTimerRow(status, onOpen = { onOpen("行政机库倒计时") })
            MobiText("常用工具", size = 13.sp, color = Mobi.T2, weight = FontWeight.SemiBold, letterSpacing = 0.04.sp, modifier = Modifier.padding(start = 2.dp, top = 6.dp))
            ToolsHomeGuideCard(onOpen = { onOpen("MobiGuide") })
            ToolsHomeEntryGroup(if (!showBugTool) toolsHomeEntries.filterNot { it.icon == "tool_bug" } else toolsHomeEntries, onOpen)
            if (isIosClient) {
                MobiSurface {
                    MobiRow(title = "更多工具", desc = "前往 SCM 官网", icon = "hud_module",
                        modifier = Modifier.mobiTappableRow("更多工具") {
                            scope.launch { linkFailed = !platformOpenUrlAwait("https://flowcld.xyz/") }
                        },
                        trailing = { MobiIcon("chevron", size = 18.dp, color = Mobi.T3) })
                }
                if (linkFailed) MobiText("无法打开 SCM 官网，请点更多工具重试", size = 12.sp, color = Mobi.Red)
            }
            if (!isIosClient) Spacer(Modifier.height(24.dp))
        }
    }
}

/** 行政机库倒计时：只显示本地已保存的校准，未校准时不给读数。 */
@Composable
private fun ToolsHomeTimerRow(status: ToolsStatusState, onOpen: () -> Unit) {
    val refresh = if (isIosClient) status.attempt else 0
    val session = remember { HangarTimerSession(platformTimerStore(), ::currentEpochSeconds) }
    var confirmed by remember { mutableStateOf(false) }
    var unreadable by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(currentEpochSeconds()) }
    var syncMessage by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableLongStateOf(0L) }
    LaunchedEffect(refresh) {
        try {
            if (!confirmed) {
                withContext(Dispatchers.Default) { session.load() }
                unreadable = false
                confirmed = session.confirmed
            }
            if (refresh > 0) {
                syncMessage = "正在同步行政机库时间…"
                syncHangarTimer(session, session.revision)
                confirmed = session.confirmed
                revision = session.revision
                syncMessage = "行政机库时间已同步"
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            syncMessage = "行政机库校时超时，请重试"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (refresh == 0) unreadable = true
            else syncMessage = if (confirmed) "行政机库校时失败，保留已保存的校准" else "行政机库校时失败，请重试"
        } finally {
            if (refresh == status.attempt && refresh > 0) status.syncingTimer = false
        }
    }
    LaunchedEffect(confirmed, revision) {
        while (confirmed) {
            now = currentEpochSeconds()
            delay(1000)
        }
    }
    val behind = confirmed && session.clockBehindAnchor
    val state = if (confirmed && !behind) session.current(now) else null
    val open = state?.phase == Phase.OPEN
    val pillText = when {
        unreadable -> "读取失败"
        !confirmed -> "未校准"
        behind -> "时间异常"
        open -> "开启中"
        else -> "关闭中"
    }
    val pillKind = when {
        !confirmed || unreadable -> MobiPillKind.Muted
        behind -> MobiPillKind.Amber
        open -> MobiPillKind.Green
        else -> MobiPillKind.Red
    }
    MobiSurface {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .mobiTappableRow("行政机库倒计时\n$pillText", onOpen)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobiTile("tool_timer")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MobiText(
                        "行政机库倒计时",
                        size = 16.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    MobiPill(pillText, pillKind)
                }
                syncMessage?.let { MobiText(it, size = 12.sp, color = Mobi.T2) }
                if (state != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ToolsHomeLamps(
                            state.lights.map { toolsLampColor(it) },
                            Modifier.semantics {
                                contentDescription = "当前灯序：" + state.lights.joinToString("") { toolsLampName(it) }
                            },
                        )
                        Spacer(Modifier.width(5.dp))
                        MobiText(formatToolsCountdown(state.remainingSeconds), size = 17.sp, color = Mobi.T1, mono = true)
                        Spacer(Modifier.width(9.dp))
                        MobiText(
                            if (open) "后关闭" else "后开启",
                            size = 12.sp,
                            color = Mobi.T2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Spacer(Modifier.height(2.dp))
                    MobiText(
                        when {
                            unreadable -> "读取本地校准失败，请进入计时页重试"
                            behind -> "设备时间早于校准锚点，请检查系统时间"
                            else -> "进入计时页同步或校准后显示灯序"
                        },
                        size = 13.sp,
                        color = Mobi.T2,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            MobiIcon("chevron", size = 18.dp, color = Mobi.T3)
        }
    }
}

/** MobiGuide：专属启动动作，不与其它入口混在同一个列表组里。 */
@Composable
private fun ToolsHomeGuideCard(onOpen: () -> Unit) {
    val compact = LocalCompactIos.current
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Mobi.RoundedLg))
            .background(
                Brush.linearGradient(
                    listOf(Color(0x2E21D4FF), Color(0x0D21D4FF), Color(0xCC152331)),
                )
            )
            .border(1.dp, Color(0x4421D4FF), RoundedCornerShape(Mobi.RoundedLg))
            .clickable(role = Role.Button, onClickLabel = "启动 MobiGuide", onClick = onOpen)
            .padding(start = 14.dp, top = 12.dp, end = 12.dp, bottom = 13.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MobiTile("sparkles")
                Spacer(Modifier.width(12.dp))
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    MobiText(
                        if (compact) "MobiGuide" else "MobiGuide (AI 助手)",
                        size = 16.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    MobiTag(if (compact) "AI 助手" else "AI")
                }
                Spacer(Modifier.width(8.dp))
                if (compact) {
                    MobiIconButton("arrow", "启动 MobiGuide", onOpen)
                } else Row(
                    Modifier
                        .clip(RoundedCornerShape(Mobi.RoundedMd))
                        .background(Mobi.Cyan)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MobiText("启动 MobiGuide", size = 13.sp, color = Mobi.Ink, weight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            MobiText("资料检索 · 交易 · 每日 WB · 行动建议", size = 13.sp, color = Mobi.T2)
        }
    }
}

/** 常用工具：组内用行与分隔线，不再把每个入口做成一张卡片。 */
@Composable
private fun ToolsHomeEntryGroup(entries: List<ToolsHomeEntry>, onOpen: (String) -> Unit) {
    MobiSurface {
        Column(Modifier.fillMaxWidth()) {
            entries.forEachIndexed { index, entry ->
                // 整行仍是无障碍按钮（标签为「标题\n标签\n说明」），但不合并子节点：
                // 标题保持独立 StaticText，外部既能按标题寻址，也能按整行按钮寻址。
                MobiRow(
                    title = entry.title,
                    desc = entry.description,
                    icon = entry.icon,
                    tag = entry.tag,
                    tagColor = entry.tagColor,
                    divider = index > 0,
                    modifier = Modifier.mobiTappableRow("${entry.title}\n${entry.tag}\n${entry.description}") { onOpen(entry.title) },
                    trailing = { MobiIcon("chevron", size = 18.dp, color = Mobi.T3) },
                )
            }
        }
    }
}

/** 五盏灯：只表示当前灯序，不额外承载数据。 */
@Composable
private fun ToolsHomeLamps(colors: List<Color>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        colors.forEach { color ->
            Box(
                Modifier
                    .size(width = 14.dp, height = 6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color),
            )
        }
    }
}

private fun toolsLampColor(color: LightColor): Color = when (color) {
    LightColor.GREEN -> Mobi.LampGreen
    LightColor.RED -> Mobi.LampRed
    LightColor.GRAY -> Mobi.LampGray
}

private fun toolsLampName(color: LightColor): String = when (color) {
    LightColor.GREEN -> "绿"
    LightColor.RED -> "红"
    LightColor.GRAY -> "灰"
}

private fun formatToolsCountdown(seconds: Long): String {
    val value = maxOf(0L, seconds)
    return listOf(value / 3600, value / 60 % 60, value % 60)
        .joinToString(":") { it.toString().padStart(2, '0') }
}
