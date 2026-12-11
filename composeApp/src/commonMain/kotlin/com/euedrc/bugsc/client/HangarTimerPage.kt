package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.timer.*
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor
import com.euedrc.bugsc.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/*
 * 行政机库计时器页面的改版实现。
 *
 * 阶段头使用共享的 HangarCountdown（全宽、自带 16dp 内边距与底部细线，调用方不再叠加
 * 横向内边距）；其下依次是提醒、同步、灯序校准与分享，既有校准、导入导出与提醒能力
 * 全部保留，提示文案与无障碍标签不变。
 */

@Composable
fun HangarTimerPage(modifier: Modifier = Modifier) {
    val session = remember { HangarTimerSession(platformTimerStore(), ::currentEpochSeconds) }
    var now by remember { mutableStateOf(currentEpochSeconds()) }
    var revision by remember { mutableStateOf(0L) }
    var ready by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    var recoveryDraft by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("正在读取校准…") }
    var messageTone by remember { mutableStateOf(MarketHomeTone.Info) }
    var draft by rememberSaveable { mutableStateOf("red,red,red,red,red") }
    var code by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val canEdit = (ready || recoveryDraft) && !loading && !writing
    suspend fun sync() {
        if (syncing) return
        syncing = true
        val expected = session.revision
        message = "正在同步…"
        messageTone = MarketHomeTone.Info
        try {
            val applied = syncHangarTimer(session, expected)
            revision = session.revision
            message = if (applied && session.revision == expected + 1) "已同步 exec.xyxyll.com" else "已保留更新的校准"
            messageTone = MarketHomeTone.Success
        } catch (e: TimeoutCancellationException) {
            message = "同步超时，继续使用当前锚点"
            messageTone = MarketHomeTone.Warn
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = "同步失败，继续使用当前锚点"
            messageTone = MarketHomeTone.Error
        } finally {
            syncing = false
        }
    }
    suspend fun load() {
        loading = true
        var loaded = false
        try {
            withContext(Dispatchers.Default) { session.load() }
            revision = session.revision
            ready = true
            recoveryDraft = false
            loaded = true
            message = if (session.confirmed) "已读取保存的校准" else "当前为默认基准，请同步或手动校准"
            messageTone = MarketHomeTone.Success
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = "读取校准失败，请重试"
            messageTone = MarketHomeTone.Error
        } finally {
            loading = false
        }
        if (loaded) sync()
    }
    suspend fun save(action: suspend () -> Unit) {
        if (writing) return
        writing = true
        try {
            withContext(Dispatchers.Default) {
                currentCoroutineContext().ensureActive()
                action()
            }
            revision = session.revision
            now = currentEpochSeconds()
            ready = true
            recoveryDraft = false
            message = "校准已保存"
            messageTone = MarketHomeTone.Success
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = "保存失败，继续使用原校准：${e.message.orEmpty()}"
            messageTone = MarketHomeTone.Error
        } finally {
            writing = false
        }
    }
    fun copyCalibration() {
        try {
            val exported = session.exportCode()
            code = exported
            val copied = platformCopyText(exported)
            message = if (copied) "校准码已复制" else "复制失败，请重试"
            messageTone = if (copied) MarketHomeTone.Success else MarketHomeTone.Error
        } catch (e: Exception) {
            message = e.message ?: "校准码导出失败"
            messageTone = MarketHomeTone.Error
        }
    }
    LaunchedEffect(Unit) { load() }
    DisposableEffect(Unit) {
        val remove = observeTimerForeground { now = currentEpochSeconds() }
        onDispose { remove() }
    }
    LaunchedEffect(Unit) { while (true) { now = currentEpochSeconds(); delay(1000) } }
    val state = remember(now, revision) { session.current(now) }
    val draftLights = draft.split(',').map { LightColor.valueOf(it.uppercase()) }
    Column(modifier.imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HangarCountdown(state, session.confirmed)
        TimerHomePhaseFoot(state, session.anchor.anchorAtSeconds)
        MarketHomeNotice(message, tone = messageTone)
        if (session.clockBehindAnchor) {
            MarketHomeNotice("设备时间早于校准锚点，请检查系统时间", tone = MarketHomeTone.Warn)
        }
        if (!ready) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketHomePrimaryButton(
                    "重试读取校准",
                    { scope.launch { load() } },
                    compact = true,
                    enabled = !loading && !writing && !syncing,
                )
                Spacer(Modifier.width(8.dp))
                MarketHomeGhostButton(
                    "重新校准（覆盖原记录）",
                    {
                        recoveryDraft = true
                        message = "请设置灯序并保存校准；保存前保留原记录"
                        messageTone = MarketHomeTone.Info
                    },
                    enabled = !loading && !writing,
                )
            }
        }
        TimerReminderCard(session.anchor, ready && session.confirmed && !loading && !writing && !syncing)
        TimerHomeRowGroup {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MobiTile("refresh")
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    MobiText("同步时间", size = 15.sp, weight = FontWeight.SemiBold)
                    MobiText("与服务器时间对齐，校准倒计时", size = 13.sp, color = Mobi.T2)
                }
                Spacer(Modifier.width(10.dp))
                MarketHomeSecondaryButton(
                    if (syncing) "同步中…" else "重新同步",
                    { scope.launch { sync() } },
                    compact = true,
                    enabled = ready && !loading && !writing && !syncing,
                )
            }
        }
        TimerHomeRowGroup {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MobiText("灯序校准", size = 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                MobiPill("手动校准", MobiPillKind.Muted)
            }
            TimerHomeLampRow(draftLights, canEdit) { index ->
                val next = draft.split(',').toMutableList()
                next[index] = draftLights[index].next().name.lowercase()
                draft = next.joinToString(",")
            }
            MobiText(
                "点选灯色，保存后按 24/12/5 分钟规则推演。",
                size = 12.sp,
                color = Mobi.T3,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(12.dp))
            MarketHomeTextField(
                code,
                { code = it },
                "校准码",
                enabled = !loading && !writing,
                singleLine = false,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); focus.clearFocus() }),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketHomeGhostButton("收起键盘", { keyboard?.hide(); focus.clearFocus() })
                MarketHomeGhostButton(
                    "清空校准码",
                    {
                        code = ""
                        keyboard?.hide()
                        focus.clearFocus()
                    },
                    enabled = !loading && !writing,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketHomePrimaryButton(
                    "应用校准码",
                    { scope.launch { save { session.importCode(code) } } },
                    compact = true,
                    enabled = canEdit,
                )
                Spacer(Modifier.width(8.dp))
                MarketHomeSecondaryButton(
                    "复制校准码",
                    { copyCalibration() },
                    compact = true,
                    enabled = ready && !loading && !writing && session.confirmed,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketHomePrimaryButton(
                    "保存校准",
                    { scope.launch { save { session.calibrate(draft.split(',').map { LightColor.valueOf(it.uppercase()) }) } } },
                    compact = true,
                    enabled = canEdit,
                )
                Spacer(Modifier.width(8.dp))
                MarketHomeGhostButton(
                    "取消",
                    { draft = session.current().lights.joinToString(",") { it.name.lowercase() } },
                    enabled = canEdit,
                )
            }
        }
        TimerHomeRowGroup {
            MarketHomeSecondaryButton(
                "分享倒计时",
                {
                    var failure: String? = null
                    val exported = try {
                        session.exportCode()
                    } catch (e: Exception) {
                        failure = e.message ?: "校准码导出失败"
                        null
                    }
                    if (exported == null) {
                        message = failure ?: "校准码导出失败"
                        messageTone = MarketHomeTone.Error
                    } else {
                    code = exported
                    val seconds = state.remainingSeconds
                    val countdown = listOf(seconds / 3600, seconds / 60 % 60, seconds % 60)
                        .joinToString(":") { it.toString().padStart(2, '0') }
                    val shared = platformShareSupportText(
                        buildString {
                            append(if (state.phase == HangarTimerEngine.Phase.OPEN) "行政机库开启" else "行政机库关闭")
                            append(" · 倒计时 ")
                            append(countdown)
                            append("\n灯序：")
                            append(state.lights.joinToString("") { timerHomeLampLabel(it).take(1) })
                            append("\n")
                            append(exported)
                        },
                    )
                    message = if (shared) {
                        if (clientBuildInfo().platform == "iOS") "已打开系统分享，请自行选择接收方" else "倒计时已复制到剪贴板"
                    } else {
                        "分享失败，请重试"
                    }
                    messageTone = if (shared) MarketHomeTone.Success else MarketHomeTone.Error
                    }
                },
                icon = "share",
                modifier = Modifier.fillMaxWidth(),
                enabled = ready && !loading && !writing && session.confirmed,
            )
        }
    }
}

/** 无标题分组：一个面承载一组同类的行。 */
@Composable
internal fun TimerHomeRowGroup(content: @Composable ColumnScope.() -> Unit) {
    MobiCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
            content = content,
        )
    }
}

private fun LightColor.next(): LightColor = LightColor.entries[(ordinal + 1) % 3]

internal suspend fun syncHangarTimer(session: HangarTimerSession, expected: Long): Boolean {
    val candidate = withTimeout(30_000) {
        val script = platformFetchTimerScript()
        withContext(Dispatchers.Default) {
            HangarTimerSync.chooseClosestToNow(currentEpochSeconds(), listOf(HangarTimerSync.candidate(script)))
        }
    }
    currentCoroutineContext().ensureActive()
    return withContext(Dispatchers.Default) {
        currentCoroutineContext().ensureActive()
        session.applySync(candidate, expected)
    }
}
