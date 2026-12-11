package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.euedrc.bugsc.timer.HangarTimerAnchor
import com.euedrc.bugsc.ui.*
import kotlinx.coroutines.launch

/*
 * 行政机库提醒分组。
 *
 * 提醒控件排在灯序校准与分享之前；提醒依赖的校准、权限与系统状态文案保持原样，
 * 排期仍然需要用户显式点击，且只在排期动作中申请通知权限。
 */

@Composable
internal fun TimerReminderCard(
    anchor: HangarTimerAnchor,
    calibrated: Boolean,
    service: TimerReminderService = remember { platformTimerReminderService() },
) {
    val owner = remember(service) { TimerReminderOwner(service, ::currentEpochSeconds) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val leadFocus = remember { FocusRequester() }
    var lead by rememberSaveable { mutableStateOf("5") }
    var inputError by remember { mutableStateOf(false) }
    val state = owner.state
    LifecycleResumeEffect(owner) {
        val query = scope.launch { owner.refresh() }
        onPauseOrDispose { query.cancel() }
    }
    MarketHomeGroup(
        title = "提醒",
        action = "添加闹钟",
        onAction = { focus.clearFocus(); leadFocus.requestFocus() },
    ) {
        if (state.status == TimerReminderStatus.UNAVAILABLE) {
            MobiText("当前平台未提供本地通知提醒。", size = 13.sp, color = Mobi.T2)
        } else {
            TimerHomeReminderRow("bell", "提前 5 分钟", "行政机库开启前 5 分钟提醒") {
                lead = "5"
                inputError = false
                focus.clearFocus()
            }
            MobiDivider(indent = 52.dp)
            TimerHomeReminderRow("bell", "提前 30 分钟", "行政机库开启前 30 分钟提醒") {
                lead = "30"
                inputError = false
                focus.clearFocus()
            }
            MobiDivider(indent = 52.dp)
            TimerHomeReminderRow("clock", "自定义分钟数", "输入任意提前量") {
                focus.clearFocus()
                leadFocus.requestFocus()
            }
            Spacer(Modifier.height(12.dp))
            MarketHomeTextField(
                lead,
                { lead = it; inputError = false },
                "提前分钟数（0 表示开放时）",
                modifier = Modifier.focusRequester(leadFocus),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
            Spacer(Modifier.height(10.dp))
            MarketHomePrimaryButton(
                "设置本地通知提醒",
                {
                    focus.clearFocus()
                    val minutes = lead.trim().toIntOrNull()
                    if (minutes == null || minutes < 0) {
                        inputError = true
                    } else {
                        inputError = false
                        scope.launch { owner.schedule(anchor, minutes) }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = calibrated && !state.busy,
            )
            if (!calibrated) {
                MobiText("请先同步或保存一次校准，再设置提醒。", size = 13.sp, color = Mobi.T2)
            }
            Spacer(Modifier.height(10.dp))
            MobiText(
                "通知权限：${when (state.permission) {
                    TimerReminderPermission.NOT_DETERMINED -> "尚未请求"
                    TimerReminderPermission.DENIED -> "未允许，请在系统设置中允许通知后重试"
                    TimerReminderPermission.AUTHORIZED -> "已允许"
                    TimerReminderPermission.QUIET -> "静默或临时授权，通知展示受系统限制"
                }}",
                size = 13.sp,
                color = Mobi.T2,
            )
            if (inputError) {
                MarketHomeNotice("请输入有效的非负整数分钟数", tone = MarketHomeTone.Error)
            }
            state.pending?.let { pending ->
                MobiText(
                    "最近确认的提醒时间：${formatTimerReminderTime(pending.fireAtSeconds)}",
                    size = 13.sp,
                    color = Mobi.T2,
                )
                MobiText(
                    "预计开放时间：${formatTimerReminderTime(pending.nextOpenAtSeconds)} · 提前 ${pending.leadMinutes} 分钟",
                    size = 13.sp,
                    color = Mobi.T2,
                )
            }
            MobiText(
                when (state.status) {
                    TimerReminderStatus.UNKNOWN -> "正在读取系统提醒状态"
                    TimerReminderStatus.NONE -> "系统中没有待发送的机库提醒"
                    TimerReminderStatus.LOADED -> "已读取系统中待发送的机库提醒"
                    TimerReminderStatus.SCHEDULED -> "已安排本地通知，请保持系统通知权限开启"
                    TimerReminderStatus.CANCELLED -> "已确认取消待发送的机库提醒"
                    TimerReminderStatus.DENIED -> "通知未获授权，请在系统设置中允许通知后重试"
                    TimerReminderStatus.INVALID_LEAD -> "请输入有效的非负整数分钟数"
                    TimerReminderStatus.EXPIRED -> "提前时间过长或操作期间已错过本次提醒，请调整后重新设置"
                    TimerReminderStatus.CLOCK_INVALID -> "设备时间早于校准锚点，请校正系统时间后重试"
                    TimerReminderStatus.FAILED -> "提醒操作或状态读取失败，请重新查询系统状态后重试"
                    TimerReminderStatus.UNAVAILABLE -> "当前平台未提供本地通知提醒"
                },
                size = 13.sp,
                color = Mobi.T2,
            )
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mobi.Cyan)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketHomeGhostButton(
                    "查询提醒状态",
                    { focus.clearFocus(); scope.launch { owner.refresh() } },
                    enabled = !state.busy,
                )
                MarketHomeGhostButton(
                    "取消本地通知提醒",
                    { focus.clearFocus(); scope.launch { owner.cancel() } },
                    enabled = !state.busy,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        MobiText(
            "提醒通过系统本地通知安排，实际显示与声音取决于通知权限和系统设置。应用前台请直接查看当前倒计时。",
            size = 12.sp,
            color = Mobi.T3,
        )
        MobiText(
            "已设置的提醒使用设置时的校准；之后同步或手动校准不会自动修改它。需要更改时请重新设置，系统会替换本功能原有的一条提醒。",
            size = 12.sp,
            color = Mobi.T3,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** 提醒快捷行：图标、标题与说明，点击后写入提前分钟数。 */
@Composable
private fun TimerHomeReminderRow(
    icon: String,
    title: String,
    desc: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .mobiTappableRow(title, onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiTile(icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            MobiText(title, size = 15.sp, weight = FontWeight.SemiBold)
            MobiText(desc, size = 13.sp, color = Mobi.T2)
        }
    }
}
