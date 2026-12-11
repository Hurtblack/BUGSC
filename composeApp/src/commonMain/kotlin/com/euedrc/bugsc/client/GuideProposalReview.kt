package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** First user action builds the business-owner preview; the second consumes its opaque ticket. */
@Composable
internal fun GuideProposalReview(owner: GuideSessionOwner) {
    val proposal = owner.pendingProposal ?: return
    val scope = rememberCoroutineScope()
    val coordinator = remember(proposal) { owner.proposalReviewCoordinator() }
    var ticket by remember(proposal) { mutableStateOf<GuidePreparedAction?>(null) }
    var working by remember(proposal) { mutableStateOf(false) }
    var error by remember(proposal) { mutableStateOf<String?>(null) }
    DisposableEffect(coordinator) { onDispose { coordinator?.close() } }
    AlertDialog(onDismissRequest = { if (!working) owner.dismissProposal() },
        title = { Text(if (ticket == null) "待确认业务草稿 · 尚未提交" else "最后确认 · 将提交真实操作") },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(ticket?.preview ?: proposal.title)
            Text("模型不能授权提交。请检查账号、操作对象、数量、价格和地点；提交结果不明确时须到业务页核对，禁止自动重试。")
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        } },
        confirmButton = { TextButton(enabled = !working && coordinator != null && owner.accountSharingAllowed, onClick = {
            scope.launch {
                working = true; error = null
                try {
                    val current = ticket
                    if (current == null) {
                        ticket = coordinator?.prepare(proposal)
                        if (ticket == null) error = "无法准备有效预览：请先进入对应业务页核对数据、权限和上次未确认操作。没有提交。"
                    } else {
                        val job = coordinator?.commit(current)
                        if (job == null) error = "预览已失效，未提交；请取消并重新生成草稿"
                        else {
                            job.join()
                            currentCoroutineContext().ensureActive()
                            coordinator?.outcome?.let(owner::recordActionOutcome)
                                ?: run { error = "没有取得当前会话的可靠回执，请进入业务页核对；勿重复提交" }
                        }
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { error = "未取得可靠结果，请进入业务页核对；没有自动重试" }
                finally { working = false }
            }
        }) { Text(if (ticket == null) "查看完整预览" else "确认提交此操作") } },
        dismissButton = { TextButton(enabled = !working, onClick = owner::dismissProposal) { Text("取消草稿") } },
    )
}
