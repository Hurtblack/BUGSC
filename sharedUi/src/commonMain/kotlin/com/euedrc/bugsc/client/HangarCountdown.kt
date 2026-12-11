
package com.euedrc.bugsc.client

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor
import com.euedrc.bugsc.timer.HangarTimerEngine.Phase
import com.euedrc.bugsc.timer.HangarTimerEngine.TimerState
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiPill
import com.euedrc.bugsc.ui.MobiPillKind
import com.euedrc.bugsc.ui.MobiText

/**
 * 行政机库阶段头：状态 + 校准小签 + 倒计时 + 五盏灯。
 *
 * 全宽呈现，自带 16dp 横向内边距与底部细线，调用方不要再套横向内边距。
 * 无障碍标签保持不变：倒计时为 ${HH:mm:ss} 文本，每盏灯为「当前第N盏灯：X色」，
 * 且灯位于倒计时下方。
 */
@Composable
fun HangarCountdown(state: TimerState, confirmed: Boolean, modifier: Modifier = Modifier) {
    val open = state.phase == Phase.OPEN
    // 阶段区分色：开启=灯绿，关闭=灯红（稳定需求要求阶段头有 distinct colors）。
    val phaseInk = if (open) Mobi.LampGreen else Mobi.LampRed
    val seconds = state.remainingSeconds
    val countdown = listOf(seconds / 3600, seconds / 60 % 60, seconds % 60)
        .joinToString(":") { it.toString().padStart(2, '0') }

    Column(
        modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Mobi.Cyan.copy(alpha = 0.10f),
                    0.72f to Color.Transparent,
                )
            )
            .drawWithContent {
                drawContent()
                drawLine(
                    color = Mobi.Line,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 卷帘门：开启=升起（1 条横档），关闭=降下（4 条横档），灰度下也能区分阶段。
                Canvas(Modifier.size(20.dp)) {
                    val w = size.width
                    val h = size.height
                    val stroke = 2.dp.toPx()
                    drawLine(phaseInk, Offset(w * .1f, h * .85f), Offset(w * .1f, h * .15f), stroke)
                    drawLine(phaseInk, Offset(w * .9f, h * .85f), Offset(w * .9f, h * .15f), stroke)
                    drawLine(phaseInk, Offset(w * .06f, h * .15f), Offset(w * .94f, h * .15f), stroke)
                    val slats = if (open) 1 else 4
                    for (i in 1..slats) {
                        val y = h * (.15f + .16f * i)
                        drawLine(phaseInk, Offset(w * .1f, y), Offset(w * .9f, y), stroke)
                    }
                }
                MobiText(
                    if (open) "行政机库开启" else "行政机库关闭",
                    size = 17.sp,
                    color = phaseInk,
                    weight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            MobiPill(
                if (confirmed) "已校准" else "默认基准",
                if (confirmed) MobiPillKind.Green else MobiPillKind.Muted,
            )
        }
        MobiText(
            if (open) "距离本轮状态结束" else "距离下一次开启",
            Modifier.padding(top = 2.dp),
            size = 12.sp,
            color = Mobi.T2,
        )
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            val fit = with(LocalDensity.current) { (maxWidth / 5f).toSp() }
            MobiText(
                countdown,
                size = minOf(52f, fit.value).sp,
                color = Mobi.T1,
                weight = FontWeight.Medium,
                mono = true,
                letterSpacing = (-0.04f).em,
                maxLines = 1,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            state.lights.forEachIndexed { index, light ->
                val (name, color) = when (light) {
                    LightColor.RED -> "红" to Mobi.LampRed
                    LightColor.GREEN -> "绿" to Mobi.LampGreen
                    LightColor.GRAY -> "灰" to Mobi.LampGray
                }
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Mobi.CellFill)
                        .border(1.dp, Mobi.Line, RoundedCornerShape(10.dp))
                        .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 7.dp)
                        .clearAndSetSemantics {
                            contentDescription = "当前第${index + 1}盏灯：${name}色"
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(
                        Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(color)
                    )
                    Spacer(Modifier.height(6.dp))
                    MobiText(
                        "${index + 1}",
                        size = 12.sp,
                        color = Mobi.T2,
                        weight = FontWeight.Medium,
                        mono = true,
                    )
                    MobiText(name, size = 12.sp, color = Mobi.T3)
                }
            }
        }
    }
}
