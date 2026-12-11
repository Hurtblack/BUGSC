@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.euedrc.bugsc.client

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.euedrc.bugsc.ui.MobiGlasBottomBar
import com.euedrc.bugsc.ui.MobiGlasItem
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIAccessibilityReduceMotionStatusDidChangeNotification

@Composable
internal actual fun CompactSectionBar(selected: AppSection, onSelect: (AppSection) -> Unit) {
    var reduceMotion by remember { mutableStateOf(UIAccessibilityIsReduceMotionEnabled()) }
    LifecycleResumeEffect(Unit) {
        reduceMotion = UIAccessibilityIsReduceMotionEnabled()
        onPauseOrDispose {}
    }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            UIAccessibilityReduceMotionStatusDidChangeNotification, null, NSOperationQueue.mainQueue,
        ) { reduceMotion = UIAccessibilityIsReduceMotionEnabled() }
        onDispose { center.removeObserver(observer) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // A landscape keyboard on a small phone can leave less than two normal bar heights.
        if (maxHeight < 240.dp) {
            Row(Modifier.fillMaxWidth().background(MobiPanel).selectableGroup()) {
                primarySections.forEach { section ->
                    val active = selected == section
                    Box(
                        Modifier.weight(1f).selectable(selected = active, role = Role.Tab) { onSelect(section) }
                            .heightIn(min = 44.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            section.label, modifier = Modifier.padding(vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) Color.White else Color.LightGray,
                        )
                        if (active) {
                            Box(Modifier.align(Alignment.BottomCenter).width(20.dp).height(2.dp)
                                .background(Color(0xFFFF9A3C)))
                        }
                    }
                }
            }
        } else {
            MobiGlasBottomBar(
                items = phoneTabs,
                selectedIndex = selected.ordinal,
                onSelect = { onSelect(AppSection.entries[it]) },
                reduceMotion = reduceMotion,
                showTopScrim = false,
            )
        }
    }
}

// Material Filled paths used by the Android primary tabs. Include only the primary glyphs.
private val phoneTabs = AppSection.entries.map { section ->
    val path = when (section) {
        AppSection.TOOLS -> "M22.7 19 l-9.1 -9.1 c0.9 -2.3 0.4 -5 -1.5 -6.9 c-2 -2 -5 -2.4 -7.4 -1.3 " +
            "L9 6 L6 9 L1.6 4.7 C0.4 7.1 0.9 10.1 2.9 12.1 c1.9 1.9 4.6 2.4 6.9 1.5 l9.1 9.1 " +
            "c0.4 0.4 1 0.4 1.4 0 l2.3 -2.3 c0.5 -0.4 0.5 -1.1 0.1 -1.4 Z"
        AppSection.NEWS -> "M19 3 L5 3 c-1.1 0 -2 0.9 -2 2 v14 c0 1.1 0.9 2 2 2 h14 c1.1 0 2 -0.9 2 -2 L21 5 " +
            "c0 -1.1 -0.9 -2 -2 -2 Z M14 17 L7 17 v-2 h7 v2 Z M17 13 L7 13 v-2 h10 v2 Z M17 9 L7 9 L7 7 h10 v2 Z"
        AppSection.HANGAR -> "M2 21V7l10 -4 10 4v14h-6v-9H8v9H2z M10 14h4v3h-4z M10 18h4v3h-4z"
        AppSection.QUERY -> "M15.5 14 h-0.79 l-0.28 -0.27 C15.41 12.59 16 11.11 16 9.5 C16 5.91 13.09 3 9.5 3 " +
            "S3 5.91 3 9.5 S5.91 16 9.5 16 c1.61 0 3.09 -0.59 4.23 -1.57 l0.27 0.28 v0.79 l5 4.99 " +
            "L20.49 19 l-4.99 -5 Z M9.5 14 C7.01 14 5 11.99 5 9.5 S7.01 5 9.5 5 S14 7.01 14 9.5 S11.99 14 9.5 14 Z"
        AppSection.PROFILE -> "M12 12 c2.21 0 4 -1.79 4 -4 s-1.79 -4 -4 -4 s-4 1.79 -4 4 s1.79 4 4 4 Z " +
            "M12 14 c-2.67 0 -8 1.34 -8 4 v2 h16 v-2 c0 -2.66 -5.33 -4 -8 -4 Z"
    }
    val icon = ImageVector.Builder(
        name = section.name, defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f, autoMirror = section == AppSection.NEWS,
    ).addPath(pathData = PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black)).build()
    MobiGlasItem(section.label, icon)
}
