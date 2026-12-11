@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun NewsVerificationPage(
    owner: NewsVerificationOwner,
    attempt: NewsVerificationOwner.Attempt,
    modifier: Modifier,
) {
    val message = when (owner.status ?: return) {
        NewsVerificationStatus.Loading -> "正在打开验证页"
        NewsVerificationStatus.Loaded -> "网页已加载"
        NewsVerificationStatus.Failed -> "无法打开验证页"
        NewsVerificationStatus.Blocked -> "已阻止此次网页导航"
        NewsVerificationStatus.SystemAccepted -> "系统浏览器已接收打开请求"
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("资讯验证页", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { owner.cancel(attempt) }) { Text("取消验证") }
            Button(onClick = { owner.retry(attempt) }) { Text("重试资讯请求") }
        }
        Text(message)
        Text("在网页中完成操作后，请手动重试原资讯请求。结果以资讯源的响应为准。", style = MaterialTheme.typography.bodySmall)
        key(attempt) {
            PlatformNewsVerificationSurface(owner, attempt, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
internal expect fun PlatformNewsVerificationSurface(
    owner: NewsVerificationOwner,
    attempt: NewsVerificationOwner.Attempt,
    modifier: Modifier,
)
