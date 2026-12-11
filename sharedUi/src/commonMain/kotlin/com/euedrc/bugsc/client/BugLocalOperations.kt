package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.data.Bug
import com.euedrc.bugsc.data.BugSession
import com.euedrc.bugsc.data.BugSubmission
import com.euedrc.bugsc.data.BugImportPreview

@OptIn(kotlin.time.ExperimentalTime::class)
internal fun bugNow(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

@Composable
internal fun BugLocalOperation(
    operation: String,
    session: BugSession,
    modifier: Modifier,
    onCancel: () -> Unit,
    onSaved: (Bug, String) -> Unit,
) {
    val focus = LocalFocusManager.current
    Column(modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            TextButton(onClick = onCancel) { Text("取消") }
            Text(if (operation == "submit") "本地投稿" else "导入分享码", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { focus.clearFocus() }) { Text("收起键盘") }
        }
        Text("仅保存在本机，不会上传或发布到 Issue Council。")
        if (operation == "submit") BugSubmissionForm(session, onSaved) else BugImportForm(session, onSaved)
    }
}

@Composable
private fun BugSubmissionForm(session: BugSession, onSaved: (Bug, String) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var summary by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var steps by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var tags by rememberSaveable { mutableStateOf("") }
    var severity by rememberSaveable { mutableStateOf("medium") }
    var gpu by rememberSaveable { mutableStateOf("Any") }
    var cpu by rememberSaveable { mutableStateOf("Any") }
    var vram by rememberSaveable { mutableStateOf("") }
    var ram by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            focus.clearFocus()
            runCatching {
                session.createLocalBug(BugSubmission.build(
                    title = title, summary = summary, description = description, notes = notes,
                    stepsText = steps, tagsText = tags, severity = severity, gpu = gpu, cpu = cpu,
                    vramText = vram, ramText = ram,
                ), bugNow())
            }.onSuccess { onSaved(it, "已保存到本机") }
                .onFailure { error = it.message ?: "保存失败，请重试；输入内容已保留" }
        }) { Text("保存到本机") }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BugInput("标题（必填）", title, { title = it }, singleLine = true)
            BugInput("摘要（必填）", summary, { summary = it })
            BugInput("解决步骤（每行一条，必填）", steps, { steps = it })
            BugInput("详细描述", description, { description = it })
            BugInput("注意事项", notes, { notes = it })
            BugInput("标签（逗号或空格分隔）", tags, { tags = it })
            BugChoice("严重程度", severity, listOf("low", "medium", "high")) { severity = it }
            BugChoice("GPU", gpu, listOf("Any", "NVIDIA", "AMD", "Intel")) { gpu = it }
            BugChoice("CPU", cpu, listOf("Any", "Intel", "AMD")) { cpu = it }
            BugInput("最低显存 GB（留空不限）", vram, { vram = it }, singleLine = true)
            BugInput("最低内存 GB（留空不限）", ram, { ram = it }, singleLine = true)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun BugImportForm(session: BugSession, onSaved: (Bug, String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<BugImportPreview?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("请粘贴 BUG| 开头的分享码；不会自动读取剪贴板。")
        OutlinedTextField(code, onValueChange = { code = it; preview = null; error = null },
            label = { Text("分享码") }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 200.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            focus.clearFocus()
            runCatching { session.previewImport(code) }.onSuccess { preview = it; error = null }
                .onFailure { error = it.message ?: "分享码无效" }
        }) { Text("预览导入") }
        preview?.let { pending ->
            Text(pending.incoming.title, style = MaterialTheme.typography.titleLarge)
            Text(pending.incoming.summary)
            Text("${pending.incoming.steps.size} 条解决步骤 · ${pending.incoming.severity}")
            if (pending.existing != null) {
                Text("本机已有同 ID 投稿：${pending.existing!!.title}。确认后将覆盖其内容，收藏保留。", color = MaterialTheme.colorScheme.error)
            } else {
                Text("将新增本地条目；内置条目不会被覆盖。")
            }
            Button(onClick = {
                runCatching { session.importBug(pending, bugNow(), overwriteConfirmed = pending.existing != null) }
                    .onSuccess { onSaved(it.bug, if (it.created) "已导入到本机" else "已覆盖本地投稿") }
                    .onFailure { error = it.message ?: "导入保存失败，请重试" }
            }) { Text(if (pending.existing != null) "确认覆盖" else "确认导入") }
        }
    }
}

@Composable
internal fun BugShareExport(code: String, copyText: ((String) -> Boolean)?, onDismiss: () -> Unit) {
    var status by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("BUG 分享码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("包含此条目的内容和硬件条件。复制后可自行发送给他人，支持 Android 与 iOS 导入。")
                OutlinedTextField(code, onValueChange = {}, readOnly = true, label = { Text("导出的分享码") },
                    modifier = Modifier.fillMaxWidth().height(150.dp))
                status?.let { Text(it) }
            }
        },
        confirmButton = {
            if (copyText != null) TextButton(onClick = {
                status = if (runCatching { copyText(code) }.getOrDefault(false)) "分享码已复制" else "复制失败，请重试"
            }) { Text("复制分享码") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun BugInput(label: String, value: String, onChange: (String) -> Unit, singleLine: Boolean = false) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = singleLine,
        modifier = Modifier.fillMaxWidth(), minLines = if (singleLine) 1 else 2)
}

@Composable
private fun BugChoice(label: String, value: String, choices: List<String>, onChange: (String) -> Unit) {
    Column {
        Text(label)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            choices.forEach { choice ->
                FilterChip(value == choice, onClick = { onChange(choice) }, label = { Text(choice) })
            }
        }
    }
}
