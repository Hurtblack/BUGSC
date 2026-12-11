package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CharacterRepairPage(modifier: Modifier = Modifier) {
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("RSI // ACCOUNT RESET", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Text("角色修复由 RSI 官方网站处理，请在官方页面登录、阅读说明并自行确认。")
        Button(enabled = !opening, onClick = {
            opening = true
            scope.launch {
                try {
                    message = if (platformOpenUrlAwait("https://robertsspaceindustries.com/en/account/reset"))
                        "已请求打开 RSI 角色修复页面，请在浏览器继续；尚未执行角色修复"
                    else "无法打开角色修复页面，请重试"
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { message = "无法打开角色修复页面，请重试" }
                finally { opening = false }
            }
        }) { Text(if (opening) "正在打开" else "打开 RSI 角色修复") }
        message?.let { Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant) { Text(it, Modifier.padding(12.dp)) } }
    }
}
