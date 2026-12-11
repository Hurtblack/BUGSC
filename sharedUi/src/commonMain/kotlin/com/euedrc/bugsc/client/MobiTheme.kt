package com.euedrc.bugsc.client

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color

/** Tokens from Android colors.xml, kept explicit during incremental XML migration. */
@Composable
fun MobiTheme(hudOverlays: Boolean = false, content: @Composable () -> Unit) {
    val base = darkColorScheme(
        primary = Color(0xFF21D4FF),
        background = Color(0xFF060A10),
        surface = Color(0xFF0D1620),
        onSurface = Color(0xFFD8EAF2),
        onBackground = Color(0xFFD8EAF2),
        error = Color(0xFFFF4565),
    )
    val hudPanel = Color(0xFF10202E)
    MaterialTheme(
        colorScheme = if (hudOverlays) base.copy(
            surfaceContainer = hudPanel, surfaceContainerHigh = hudPanel, surfaceContainerHighest = Color(0xFF192D3B),
            onSurfaceVariant = Color(0xFFB5CAD4), outline = Color(0xFF557789),
            secondary = Color(0xFF88D5EA), secondaryContainer = Color(0xFF193A4B),
            onSecondaryContainer = Color(0xFFD8F4FF), onPrimary = Color(0xFF03212B),
        ) else base,
        shapes = if (hudOverlays) androidx.compose.material3.Shapes(
            extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
            extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        ) else androidx.compose.material3.Shapes(),
        content = content,
    )
}
