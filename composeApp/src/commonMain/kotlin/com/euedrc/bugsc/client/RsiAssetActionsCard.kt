package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.euedrc.bugsc.auth.*

internal enum class AssetForm(val label: String) { RECLAIM("融解为 Store Credit"), GIFT("赠送给邮箱"), CANCEL_GIFT("撤回未领取礼物") }

/** Owned by the stable detail composition, never by a lazily visible row or saved state. */
internal class RsiAssetInteraction {
    val gate = RsiAssetConfirmationGate()
    var form by mutableStateOf<AssetForm?>(null)
    var password by mutableStateOf("")
    var email by mutableStateOf("")
    var name by mutableStateOf("SCMobiGlas 用户")
    var failure by mutableStateOf<String?>(null)
    var ticket by mutableStateOf<RsiAssetConfirmation?>(null)
    var reviewed by mutableStateOf<RsiAssetAction?>(null)

    fun open(form: AssetForm) { clear(); this.form = form }
    fun clear() {
        gate.cancel()
        ticket = null
        reviewed = null
        password = ""
        email = ""
        name = "SCMobiGlas 用户"
        failure = null
        form = null
    }
}

/** No input is saveable. Showing the form or its review never submits an operation. */
@Composable
internal fun RsiAssetActionsCard(
    item: RsiHangarItem,
    enabled: Boolean,
    busy: Boolean,
    status: String?,
    onConfirm: ((RsiAssetAction) -> Unit)?,
    onOpen: (AssetForm) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val available = enabled && !busy && onConfirm != null
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("机库物品操作", style = MaterialTheme.typography.titleMedium)
            when {
                onConfirm == null -> Text("当前服务未接入机库资产操作")
                !enabled -> Text("请先在线刷新机库，核对当前物品状态后再操作")
                busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            status?.let { Text(it) }
            if (onConfirm != null) {
                if (item.canReclaim) OutlinedButton(enabled = available, onClick = { keyboard?.hide(); onOpen(AssetForm.RECLAIM) }) { Text(AssetForm.RECLAIM.label) }
                if (item.canGift) OutlinedButton(enabled = available, onClick = { keyboard?.hide(); onOpen(AssetForm.GIFT) }) { Text(AssetForm.GIFT.label) }
                if (RsiAssetProtocol.allowed(item, RsiAssetAction.CancelGift(item.id))) {
                    OutlinedButton(enabled = available, onClick = { keyboard?.hide(); onOpen(AssetForm.CANCEL_GIFT) }) { Text(AssetForm.CANCEL_GIFT.label) }
                }
            }
        }
    }
}

/** The dialog remains composed when the lazy action row is remeasured or recycled. */
@Composable
internal fun RsiAssetActionDialog(
    item: RsiHangarItem,
    enabled: Boolean,
    busy: Boolean,
    onConfirm: ((RsiAssetAction) -> Unit)?,
    state: RsiAssetInteraction,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    fun clear() { keyboard?.hide(); state.clear() }
    val current = state.form ?: return
    val currentTicket = state.ticket
    val available = enabled && !busy && onConfirm != null
    AlertDialog(
        onDismissRequest = ::clear,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
        title = { Text(if (currentTicket == null) current.label else "最后确认：${current.label}") },
        text = {
            val dialogFocus = LocalFocusManager.current
            val dialogKeyboard = LocalSoftwareKeyboardController.current
            fun dismissKeyboard() { dialogFocus.clearFocus(force = true); dialogKeyboard?.hide() }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(item.name)
                Text("物品 ID：${item.id}")
                Text("可融价值：${rsiHangarMoney(item)}")
                Text(when (current) {
                    AssetForm.RECLAIM -> "融解后此 pledge 将从机库移除并转换为 RSI Store Credit。此操作通常不可逆。"
                    AssetForm.GIFT -> "收件人领取后无法撤回。请仔细核对目标邮箱与物品 ID。"
                    AssetForm.CANCEL_GIFT -> "仅尚未被收件人领取的礼物可以撤回。请核对物品 ID。"
                })
                if (currentTicket == null) {
                    if (current == AssetForm.GIFT) {
                        OutlinedTextField(state.name, { state.name = it }, label = { Text("目标称呼") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { dialogFocus.moveFocus(FocusDirection.Down) }),
                            modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(state.email, { state.email = it }, label = { Text("目标邮箱") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { dialogFocus.moveFocus(FocusDirection.Down) }),
                            modifier = Modifier.fillMaxWidth())
                    }
                    if (current != AssetForm.CANCEL_GIFT) OutlinedTextField(state.password, { state.password = it }, label = { Text("RSI 当前密码") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { dismissKeyboard() }),
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    if (current != AssetForm.CANCEL_GIFT) TextButton(onClick = ::dismissKeyboard) { Text("收起操作键盘") }
                    Text("密码和收件人输入仅在本次操作页面暂存，不会保存到设置或诊断日志。", style = MaterialTheme.typography.bodySmall)
                } else {
                    (state.reviewed as? RsiAssetAction.Gift)?.let { Text("收件人：${it.name}\n目标邮箱：${it.email}") }
                    Text("点击下方确认按钮才会向 RSI 提交一次操作。")
                }
                state.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            val dialogFocus = LocalFocusManager.current
            val dialogKeyboard = LocalSoftwareKeyboardController.current
            Button(enabled = available, colors = if (isIosClient && currentTicket != null)
                ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
                else ButtonDefaults.buttonColors(), onClick = {
                if (!available) return@Button
                dialogFocus.clearFocus(force = true)
                dialogKeyboard?.hide()
                if (currentTicket == null) {
                    val action = when (current) {
                        AssetForm.RECLAIM -> RsiAssetAction.Reclaim(item.id, state.password)
                        AssetForm.GIFT -> RsiAssetAction.Gift(item.id, state.password, state.email.trim(), state.name.ifBlank { "SCMobiGlas 用户" })
                        AssetForm.CANCEL_GIFT -> RsiAssetAction.CancelGift(item.id)
                    }
                    try {
                        state.ticket = state.gate.prepare(item, action)
                        state.reviewed = action
                        state.failure = null
                    } catch (error: IllegalArgumentException) { state.failure = error.message ?: "请核对本次操作输入" }
                } else {
                    val action = state.gate.confirm(currentTicket, item)
                    clear()
                    if (action != null) onConfirm?.invoke(action)
                }
            }) { Text(if (currentTicket == null) "核对操作" else when (current) {
                AssetForm.RECLAIM -> "确认融解"
                AssetForm.GIFT -> "确认赠送"
                AssetForm.CANCEL_GIFT -> "确认撤回"
            }) }
        },
        dismissButton = { TextButton(onClick = ::clear) { Text("取消") } },
    )
}
