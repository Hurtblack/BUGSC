package com.euedrc.bugsc.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.tools.ToolServiceLevel
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiSurface
import com.euedrc.bugsc.ui.MobiHero
import com.euedrc.bugsc.ui.MobiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * 工具首页的服务状态。
 *
 * 数据源、刷新、来源详情与失败重试沿用改版前的实现：读数不可用时只报「暂不可用」，
 * 不伪造健康状态。这里只把呈现改成改版样式：每屏一个 Hero，三项读数在同一行并列。
 */

/** 服务状态的可变状态：读数、加载、失败、来源详情展开与刷新计数。 */
@Stable
internal class ToolsStatusState {
    var reading by mutableStateOf<ToolStatusReading?>(null)
    var loading by mutableStateOf(false)
    var syncingTimer by mutableStateOf(false)
    var failure by mutableStateOf<String?>(null)
    var details by mutableStateOf(false)
    var attempt by mutableStateOf(0)

    /** 手动刷新：重新拉取一次状态源，失败时保留当前读数。 */
    fun refresh() {
        if (loading || syncingTimer) return
        syncingTimer = isIosClient
        attempt++
    }
}

/** 读取服务状态：先用缓存垫底，再用状态源刷新。 */
@Composable
internal fun rememberToolsStatusState(): ToolsStatusState {
    val repository = remember { ToolStatusRepository(platformQueryToolSettings()) }
    val state = remember { ToolsStatusState() }
    LaunchedEffect(repository, state.attempt) {
        state.loading = true
        state.failure = null
        try {
            if (state.reading == null) {
                try {
                    state.reading = withContext(Dispatchers.Default) { repository.loadCache() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    state.failure = "服务状态缓存无法读取"
                }
            }
            state.reading = withContext(Dispatchers.Default) { repository.refresh() }
            state.failure = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            state.failure = if (state.reading == null) "服务状态暂不可用" else "刷新失败，保留上次服务状态"
        } finally {
            state.loading = false
        }
    }
    return state
}

/** 服务状态 Hero：标题行、三项读数、失败提示与来源详情。 */
@Composable
internal fun ToolStatusPanel(state: ToolsStatusState, modifier: Modifier = Modifier) {
    val snapshot = state.reading?.snapshot
    val refreshing = state.loading || state.syncingTimer
    val content: @Composable ColumnScope.() -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MobiText("服务状态", size = 13.sp, color = Mobi.T2, weight = FontWeight.SemiBold, letterSpacing = 0.04.sp)
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { state.details = !state.details },
                colors = ButtonDefaults.textButtonColors(contentColor = Mobi.Cyan),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(if (state.details) "收起" else "来源详情", color = Mobi.Cyan, fontSize = 13.sp)
            }
            TextButton(
                onClick = { state.refresh() },
                enabled = !refreshing,
                colors = ButtonDefaults.textButtonColors(contentColor = Mobi.Cyan, disabledContentColor = Mobi.T2),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(if (refreshing) "刷新中" else "刷新", color = if (refreshing) Mobi.T2 else Mobi.Cyan, fontSize = 13.sp)
            }
        }
        if (!isIosClient) Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolsStatusCell("平台", snapshot?.platform, Modifier.weight(1f))
            ToolsStatusCell("宇宙", snapshot?.persistentUniverse, Modifier.weight(1f))
            ToolsStatusCell("竞技场", snapshot?.arenaCommander, Modifier.weight(1f))
        }
        if (isIosClient && state.attempt > 0 && !state.loading && state.failure == null) {
            MobiText("服务状态已刷新", size = 12.sp, color = Mobi.Green)
        }
        state.failure?.let { failure ->
            Spacer(Modifier.height(10.dp))
            MobiText(failure, size = 12.sp, color = Mobi.Red)
        }
        Spacer(Modifier.height(if (isIosClient) 3.dp else 10.dp))
        Column(Modifier.fillMaxWidth()) {
            if (state.details) {
                state.reading?.let { reading ->
                    MobiText(
                        "${if (reading.source == ToolStatusSource.CACHE) "已缓存" else "已刷新"} · ${formatNewsTimestamp(reading.snapshot.updatedAt * 1000)}",
                        size = 12.sp,
                        color = Mobi.T2,
                    )
                }
                MobiText("依据 RSI 事件订阅推断，未报告事件不代表实时连通。", size = 12.sp, color = Mobi.T2)
            } else {
                MobiText("${statusSourceLabel(state)} · 依据 RSI 事件订阅推断", size = 12.sp, color = Mobi.T2)
            }
        }
    }
    if (isIosClient) {
        MobiSurface(modifier) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp), content = content)
        }
    } else {
        MobiHero(modifier, content)
    }
}

/** 读数来源：区分读取中、暂不可用、缓存读数与最新读数。 */
private fun statusSourceLabel(state: ToolsStatusState): String {
    val reading = state.reading
    return when {
        state.loading && reading == null -> "读取中"
        reading == null -> "暂不可用"
        reading.source == ToolStatusSource.CACHE -> "上次 RSI 公告"
        else -> "据 RSI 公告"
    }
}

/** 一项服务读数：名称、状态点与文字状态。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsStatusCell(title: String, level: ToolServiceLevel?, modifier: Modifier = Modifier) {
    val dot = when (level) {
        ToolServiceLevel.OPERATIONAL -> Mobi.Green
        ToolServiceLevel.DEGRADED -> Mobi.Amber
        ToolServiceLevel.OUTAGE -> Mobi.Red
        null -> Mobi.LampGray
    }
    val stateColor = when (level) {
        ToolServiceLevel.OPERATIONAL -> Mobi.T1
        ToolServiceLevel.DEGRADED -> Mobi.Amber
        ToolServiceLevel.OUTAGE -> Mobi.Red
        null -> Mobi.T2
    }
    if (isIosClient) {
        FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(dot, CircleShape))
                Spacer(Modifier.width(4.dp))
                MobiText(title, size = 13.sp, color = Mobi.T2)
            }
            MobiText(level?.label ?: "未知", size = 13.sp, color = stateColor, weight = FontWeight.SemiBold)
        }
        return
    }
    Column(
        modifier
            .clip(RoundedCornerShape(Mobi.RoundedMd))
            .background(Color(0x09FFFFFF))
            .border(1.dp, Mobi.Line, RoundedCornerShape(Mobi.RoundedMd))
            .padding(start = 11.dp, top = 9.dp, end = 11.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).background(dot, CircleShape))
            Spacer(Modifier.width(6.dp))
            MobiText(title, size = 12.sp, color = Mobi.T2, maxLines = 1)
        }
        Spacer(Modifier.height(3.dp))
        MobiText(level?.label ?: "未知", size = 16.sp, color = stateColor, weight = FontWeight.SemiBold, maxLines = 1)
    }
}
