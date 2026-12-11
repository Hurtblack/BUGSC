package com.euedrc.bugsc.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor
import com.euedrc.bugsc.timer.HangarTimerEngine.TimerState
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiText

/*
 * 行政机库计时器页面的改版控件。
 *
 * 阶段头由共享的 HangarCountdown 提供（全宽、16dp 内边距、底部细线），本文件只补
 * 阶段头下方的阶段说明与可编辑灯序，保证调用方不再叠加横向内边距。
 */

/** 下一盏将要变化的灯：关闭阶段取第一盏红灯，开放阶段取第一盏绿灯。 */
internal fun timerHomeTransitionTarget(lights: List<LightColor>): Pair<Int, LightColor>? {
    val red = lights.indexOfFirst { it == LightColor.RED }
    if (red >= 0) return red to lights[red]
    val green = lights.indexOfFirst { it == LightColor.GREEN }
    if (green >= 0) return green to lights[green]
    return null
}

/** 阶段说明行：当前阶段与锚点时间。 */
@Composable
internal fun TimerHomePhaseFoot(
    state: TimerState,
    anchorAtSeconds: Long,
    modifier: Modifier = Modifier,
) {
    val target = timerHomeTransitionTarget(state.lights)
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiText(
            text = if (target == null) "当前阶段 · 全部保持" else "当前阶段 ${target.first + 1} · ${timerHomeLampLabel(target.second)}",
            size = 12.sp,
            color = Mobi.T3,
            modifier = Modifier.weight(1f),
        )
        MobiText(
            text = "锚点时间：${formatTimerReminderTime(anchorAtSeconds)}",
            size = 12.sp,
            color = Mobi.T3,
            mono = true,
            maxLines = 1,
        )
    }
}

/** 可编辑灯序：点选切换灯色，保留既有的无障碍描述。 */
@Composable
internal fun TimerHomeLampRow(
    lights: List<LightColor>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: (Int) -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        lights.forEachIndexed { index, light ->
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Mobi.RoundedSm))
                    .background(Color(0x0DFFFFFF))
                    .border(1.dp, Mobi.Line2, RoundedCornerShape(Mobi.RoundedSm))
                    .clickable(enabled = enabled, role = Role.Button) { onClick(index) }
                    .semantics {
                        contentDescription = "校准第${index + 1}盏灯：${timerHomeLampLabel(light)}，点击切换"
                    }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(timerHomeLampColor(light)),
                )
                Spacer(Modifier.height(6.dp))
                MobiText("${index + 1}", size = 12.sp, color = Mobi.T2, mono = true, weight = FontWeight.Medium)
                MobiText(timerHomeLampLabel(light), size = 12.sp, color = Mobi.T3)
            }
        }
    }
}

/** 灯色文本，与共享倒计时的「红 / 绿 / 灰」保持一致。 */
internal fun timerHomeLampLabel(color: LightColor): String = when (color) {
    LightColor.RED -> "红色"
    LightColor.GREEN -> "绿色"
    LightColor.GRAY -> "灰色"
}

/** 灯色取值，与共享倒计时的机库灯色保持一致。 */
internal fun timerHomeLampColor(color: LightColor): Color = when (color) {
    LightColor.RED -> Mobi.LampRed
    LightColor.GREEN -> Mobi.LampGreen
    LightColor.GRAY -> Mobi.LampGray
}
