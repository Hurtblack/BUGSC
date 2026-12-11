package com.euedrc.bugsc.client

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import com.euedrc.bugsc.ui.MobiIconButton
import com.euedrc.bugsc.ui.MobiSearchField

@Composable
internal fun CompactCatalogSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit = onDismiss,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
    submitLabel: String? = null,
    submitEnabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    MobiSearchField(
        value, onValueChange, label,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus },
        onSubmit = { if (submitEnabled) onSubmit() },
        trailingActions = {
            if (focused) {
                MobiIconButton("chevdown", "收起键盘", onDismiss, ghost = true)
            } else if (onClear != null && value.isNotEmpty()) {
                MobiIconButton("close", "清空搜索", onClear, ghost = true)
            }
            if (submitLabel != null) MobiIconButton("arrow", submitLabel, onSubmit, enabled = submitEnabled)
        },
    )
}
