package com.euedrc.bugsc.client

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics

@Composable
internal fun HudChoice(label: String, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    DropdownMenuItem(
        text = { Text(label) },
        modifier = if (isIosClient) modifier.semantics { selected = active } else modifier,
        trailingIcon = if (isIosClient && active) ({ Text("✓", color = MaterialTheme.colorScheme.primary) }) else null,
        onClick = onClick,
    )
}
