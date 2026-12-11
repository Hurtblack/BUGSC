package com.euedrc.bugsc.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.R
import com.euedrc.bugsc.client.MobiTheme

@Composable
internal fun AndroidHudTheme(content: @Composable () -> Unit) {
    MobiTheme {
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(
                surfaceContainer = colorResource(R.color.sc_panel2),
                surfaceContainerHigh = colorResource(R.color.sc_panel2),
                onSurfaceVariant = colorResource(R.color.hud_text_2),
                outline = colorResource(R.color.sc_line2),
                onPrimary = colorResource(R.color.sc_ink),
            ),
            shapes = MaterialTheme.shapes.copy(
                extraSmall = RoundedCornerShape(12.dp),
                extraLarge = RoundedCornerShape(16.dp),
            ),
            content = content,
        )
    }
}
