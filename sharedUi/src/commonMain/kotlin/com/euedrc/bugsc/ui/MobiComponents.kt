package com.euedrc.bugsc.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 改版通用组件（工具页以外的页面共用）。
 * 规则：面统一「内描边 + 顶边受光」，不叠投影；标签去描边盒降为着色小字；
 * 等宽字体只用于数据与测量；图标同一描边与字重，不使用 emoji 或 Unicode 符号。
 */

// ---------------------------------------------------------------- 文本

@Composable
fun MobiText(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 14.sp,
    color: Color = Mobi.T1,
    weight: FontWeight = FontWeight.Normal,
    mono: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    letterSpacing: TextUnit = 0.sp,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = weight,
        fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
        maxLines = maxLines,
        overflow = overflow,
        letterSpacing = letterSpacing,
    )
}

// ---------------------------------------------------------------- 图标

@Composable
fun MobiIcon(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    color: Color = Mobi.T1,
) {
    val spec = MobiIcons.get(name) ?: return
    val path = remember(spec.d) { PathParser().parsePathString(spec.d).toPath() }
    Canvas(modifier.size(size)) {
        val scale = this.size.width / spec.vb
        withTransform({ scale(scale, scale, pivot = Offset.Zero) }) {
            if (spec.stroke > 0f) {
                drawPath(
                    path, color,
                    style = Stroke(width = spec.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            } else {
                drawPath(path, color)
            }
        }
    }
}

// ---------------------------------------------------------------- 面

/** 面：内描边 + 顶边受光，不叠投影。 */
@Composable
fun MobiSurface(
    modifier: Modifier = Modifier,
    radius: Dp = Mobi.RoundedLg,
    stroke: Color = Mobi.Line,
    top: Color = Mobi.SurfaceTop,
    bottom: Color = Mobi.SurfaceBottom,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .border(1.dp, stroke, RoundedCornerShape(radius)),
    ) {
        content()
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .align(Alignment.TopCenter)
                .background(Mobi.Hi),
        )
    }
}

@Composable
fun MobiCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    MobiSurface(modifier) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** Hero：每屏只用一个，带四角角标。 */
@Composable
fun MobiHero(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    MobiSurface(modifier) {
        Box(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, top = 16.dp, end = 14.dp, bottom = 12.dp),
                content = content,
            )
            MobiTicks()
        }
    }
}

@Composable
fun MobiTicks(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        val inset = 6.dp.toPx()
        val len = 11.dp.toPx()
        val r = 7.dp.toPx()
        val paint = Mobi.Cyan.copy(alpha = 0.9f)
        val w = size.width
        val h = size.height
        drawPath(cornerPath(inset, inset, 1f, 1f, len, r), paint, style = Stroke(1.5.dp.toPx()))
        drawPath(cornerPath(w - inset, inset, -1f, 1f, len, r), paint, style = Stroke(1.5.dp.toPx()))
        drawPath(cornerPath(inset, h - inset, 1f, -1f, len, r), paint, style = Stroke(1.5.dp.toPx()))
        drawPath(cornerPath(w - inset, h - inset, -1f, -1f, len, r), paint, style = Stroke(1.5.dp.toPx()))
    }
}

private fun cornerPath(x: Float, y: Float, dx: Float, dy: Float, len: Float, r: Float): Path = Path().apply {
    moveTo(x + dx * len, y)
    lineTo(x + dx * r, y)
    quadraticTo(x, y, x, y + dy * r)
    lineTo(x, y + dy * len)
}

// ---------------------------------------------------------------- 页面骨架

@Composable
fun MobiTopBar(
    title: String,
    modifier: Modifier = Modifier,
    count: String? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            MobiText(title, size = 28.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
            if (count != null) {
                Spacer(Modifier.width(8.dp))
                MobiText(count, size = 12.sp, color = Mobi.T3, mono = true, letterSpacing = 0.04.sp)
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun MobiSectionRow(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 2.dp, top = 6.dp, end = 2.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiText(title, size = 13.sp, color = Mobi.T2, weight = FontWeight.SemiBold, letterSpacing = 0.04.sp)
        Spacer(Modifier.weight(1f))
        if (action != null) {
            MobiText(
                action,
                size = 13.sp,
                color = Mobi.Cyan,
                modifier = if (onAction != null) Modifier.clickable(onClick = onAction) else Modifier,
            )
        }
    }
}

@Composable
fun MobiGroupTitle(title: String, modifier: Modifier = Modifier, note: String? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiText(title, size = 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (note != null) MobiText(note, size = 12.sp, color = Mobi.T3)
    }
}

@Composable
fun MobiCaption(text: String, modifier: Modifier = Modifier) {
    MobiText(text, modifier, size = 12.sp, color = Mobi.T3)
}

@Composable
fun MobiHint(text: String, modifier: Modifier = Modifier) {
    MobiText(text, modifier.padding(top = 8.dp, bottom = 2.dp), size = 12.sp, color = Mobi.T3)
}

// ---------------------------------------------------------------- 标签与状态小签

enum class MobiPillKind { Red, Green, Amber, Cyan, Muted }

@Composable
fun MobiTag(text: String, modifier: Modifier = Modifier, color: Color = Mobi.Cyan2) {
    MobiText(text, modifier, size = 11.sp, color = color, mono = true, letterSpacing = 0.06.sp)
}

@Composable
fun MobiPill(text: String, kind: MobiPillKind = MobiPillKind.Muted, modifier: Modifier = Modifier) {
    val (fg, bg) = when (kind) {
        MobiPillKind.Red -> Mobi.PillRedText to Mobi.PillRedBg
        MobiPillKind.Green -> Mobi.PillGreenText to Mobi.PillGreenBg
        MobiPillKind.Amber -> Mobi.PillAmberText to Mobi.PillAmberBg
        MobiPillKind.Cyan -> Mobi.Cyan2 to Mobi.PillCyanBg
        MobiPillKind.Muted -> Mobi.T2 to Mobi.PillMutedBg
    }
    Box(
        modifier
            .height(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        MobiText(text, size = 12.sp, color = fg, weight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ---------------------------------------------------------------- 按钮

@Composable
fun MobiIconButton(
    icon: String,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ghost: Boolean = false,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(40.dp)
            .clip(CircleShape)
            .then(if (ghost) Modifier else Modifier.background(Color(0x0BFFFFFF)))
            .then(if (ghost) Modifier else Modifier.border(1.dp, Mobi.Line, CircleShape))
            .semantics {
                if (contentDescription != null) this.contentDescription = contentDescription
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MobiIcon(icon, size = 20.dp, color = if (enabled) Mobi.T1 else Mobi.T3)
    }
}

enum class MobiButtonKind { Primary, Secondary, Ghost, Danger }

@Composable
fun MobiButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: MobiButtonKind = MobiButtonKind.Secondary,
    icon: String? = null,
    small: Boolean = false,
    enabled: Boolean = true,
) {
    val (bg, fg, stroke) = when (kind) {
        MobiButtonKind.Primary -> Triple(Mobi.Cyan, Mobi.Ink, null)
        MobiButtonKind.Secondary -> Triple(Color(0x0FFFFFFF), Mobi.T1, Mobi.Line2)
        MobiButtonKind.Ghost -> Triple(Color.Transparent, Mobi.Cyan, null)
        MobiButtonKind.Danger -> Triple(Color(0x21FF5C74), Mobi.PillRedText, Color(0x52FF5C74))
    }
    Row(
        modifier
            .height(if (small) 40.dp else 48.dp)
            .clip(RoundedCornerShape(if (small) Mobi.RoundedMd else 14.dp))
            .background(bg)
            .then(if (stroke != null) Modifier.border(1.dp, stroke, RoundedCornerShape(if (small) Mobi.RoundedMd else 14.dp)) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (small) 14.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            MobiIcon(icon, size = 18.dp, color = fg)
            Spacer(Modifier.width(8.dp))
        }
        MobiText(text, size = if (small) 14.sp else 16.sp, color = fg, weight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun MobiFab(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String = "add") {
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Mobi.Cyan)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiIcon(icon, size = 20.dp, color = Mobi.Ink)
        Spacer(Modifier.width(8.dp))
        MobiText(text, size = 15.sp, color = Mobi.Ink, weight = FontWeight.SemiBold)
    }
}

// ---------------------------------------------------------------- 搜索与筹码

@Composable
fun MobiSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSubmit: () -> Unit = {},
    showGo: Boolean = false,
    large: Boolean = false,
    trailingActions: @Composable () -> Unit = {},
) {
    MobiSurface(modifier, stroke = Mobi.Line2) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(if (large) 54.dp else 52.dp)
                .padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobiIcon("search", size = 20.dp, color = Mobi.T2)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) MobiText(placeholder, size = 15.sp, color = Mobi.T3, maxLines = 1)
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(color = Mobi.T1, fontSize = 15.sp),
                    cursorBrush = SolidColor(Mobi.Cyan),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            trailingActions()
            if (showGo) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(Mobi.RoundedMd))
                        .background(Mobi.Cyan)
                        .semantics { contentDescription = "搜索" }
                        .clickable(role = Role.Button, onClick = onSubmit),
                    contentAlignment = Alignment.Center,
                ) {
                    MobiIcon("arrow", size = 18.dp, color = Mobi.Ink)
                }
            }
        }
    }
}

@Composable
fun MobiChip(text: String, modifier: Modifier = Modifier, icon: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x0DFFFFFF))
            .border(1.dp, Mobi.Line, RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            MobiIcon(icon, size = 14.dp, color = Mobi.T3)
            Spacer(Modifier.width(5.dp))
        }
        MobiText(text, size = 13.sp, color = Mobi.T1, maxLines = 1)
    }
}

// ---------------------------------------------------------------- 列表行

@Composable
fun MobiDivider(modifier: Modifier = Modifier, indent: Dp = 64.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = indent)
            .height(1.dp)
            .background(Mobi.Line),
    )
}

@Composable
fun MobiTile(icon: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(40.dp)
            .clip(RoundedCornerShape(Mobi.RoundedMd))
            .background(Brush.verticalGradient(listOf(Mobi.TileTop, Mobi.TileBottom)))
            .border(1.dp, Mobi.TileStroke, RoundedCornerShape(Mobi.RoundedMd)),
        contentAlignment = Alignment.Center,
    ) {
        MobiIcon(icon, size = 22.dp, color = Mobi.Cyan)
    }
}

/**
 * 通用行：图标方块/小图标 + 标题 + 右侧标签或小签 + 描述 + 尾部。
 * [mini] 为紧凑行（任务地点、获取任务等），[plain] 为无图标方块的普通行。
 */
@Composable
fun MobiRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    miniIcon: String? = null,
    desc: String? = null,
    tag: String? = null,
    tagColor: Color = Mobi.Cyan2,
    pill: String? = null,
    pillKind: MobiPillKind = MobiPillKind.Muted,
    trailing: @Composable (() -> Unit)? = null,
    chevron: Boolean = true,
    mini: Boolean = false,
    plain: Boolean = false,
    divider: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        if (divider) MobiDivider(indent = if (mini) 38.dp else 64.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = when {
                    mini -> 44.dp
                    plain -> 52.dp
                    else -> 58.dp
                })
                .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
                .padding(horizontal = 12.dp, vertical = if (mini) 8.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                MobiTile(icon)
                Spacer(Modifier.width(12.dp))
            } else if (miniIcon != null) {
                MobiIcon(miniIcon, size = 16.dp, color = Mobi.T3)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MobiText(
                        title,
                        size = if (mini) 14.sp else if (plain) 15.sp else 16.sp,
                        weight = if (mini || plain) FontWeight.Medium else FontWeight.SemiBold,
                        maxLines = if (mini) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (tag != null) {
                        Spacer(Modifier.width(8.dp))
                        MobiTag(tag, color = tagColor)
                    }
                    if (pill != null) {
                        Spacer(Modifier.width(8.dp))
                        MobiPill(pill, pillKind)
                    }
                }
                if (desc != null) {
                    MobiText(desc, size = 13.sp, color = Mobi.T2, modifier = Modifier.padding(top = 1.dp))
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            } else if (chevron && onClick != null) {
                Spacer(Modifier.width(8.dp))
                MobiIcon("chevron", size = 18.dp, color = Mobi.T3)
            }
        }
    }
}

/**
 * 可点击的整行入口：触摸走 [pointerInput]，无障碍上整行仍是一个按钮，
 * 但**不合并子节点** —— 标题与说明保持独立 StaticText，可以按标题单独寻址。
 *
 * 不能用 `clickable(role = Role.Button)`：它带 `mergeDescendants = true`，
 * iOS 会把整行并成一个 Button，外部只能拿到「标题\n标签\n说明」这样的拼接标签。
 */
fun Modifier.mobiTappableRow(label: String, action: () -> Unit): Modifier = this
    .pointerInput(label) { detectTapGestures { action() } }
    .semantics {
        role = Role.Button
        contentDescription = label
        onClick { action(); true }
    }

// ---------------------------------------------------------------- 键值、事实格、指标

@Composable
fun MobiKvRow(key: String, value: String, modifier: Modifier = Modifier, numeric: Boolean = false) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiText(key, size = 13.sp, color = Mobi.T2)
        Spacer(Modifier.weight(1f))
        MobiText(
            value,
            size = 14.sp,
            weight = if (numeric) FontWeight.Medium else FontWeight.SemiBold,
            mono = numeric,
        )
    }
}

@Composable
fun MobiKvGroup(title: String, rows: List<Pair<String, String>>, modifier: Modifier = Modifier, numeric: Set<Int> = emptySet()) {
    MobiCard(modifier) {
        MobiGroupTitle(title)
        Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp)) {
            rows.forEachIndexed { index, (k, v) ->
                if (index > 0) MobiDivider(indent = 0.dp)
                MobiKvRow(k, v, numeric = numeric.contains(index))
            }
        }
    }
}

@Composable
fun MobiFactGrid(items: List<Triple<String, String, String?>>, modifier: Modifier = Modifier) {
    MobiCard(modifier) {
        items.chunked(2).forEachIndexed { rowIndex, row ->
            if (rowIndex > 0) MobiDivider(indent = 0.dp)
            Row(Modifier.fillMaxWidth()) {
                row.forEachIndexed { index, (k, v, unit) ->
                    if (index > 0) Box(Modifier.width(1.dp).height(48.dp).background(Mobi.Line))
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(start = 14.dp, top = 11.dp, end = 14.dp, bottom = 12.dp),
                    ) {
                        MobiText(k, size = 12.sp, color = Mobi.T3)
                        Row(Modifier.padding(top = 1.dp), verticalAlignment = Alignment.Bottom) {
                            MobiText(v, size = 17.sp, mono = true, weight = FontWeight.Medium, maxLines = 1)
                            if (unit != null) {
                                Spacer(Modifier.width(4.dp))
                                MobiText(unit, size = 12.sp, color = Mobi.T2)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MobiMetricRow(items: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    MobiCard(modifier) {
        Row(Modifier.fillMaxWidth()) {
            items.forEachIndexed { index, (k, v) ->
                if (index > 0) Box(Modifier.width(1.dp).height(48.dp).background(Mobi.Line))
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 13.dp),
                ) {
                    MobiText(k, size = 11.sp, color = Mobi.T3, maxLines = 1)
                    MobiText(v, size = 16.sp, mono = true, weight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp), maxLines = 1)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 进度条与滑块

@Composable
fun MobiBarTrack(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0x1F94C4E0)),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0.02f, 1f))
                .clip(RoundedCornerShape(2.dp))
                .background(Brush.horizontalGradient(listOf(Mobi.CyanDim, Mobi.Cyan))),
        )
    }
}

@Composable
fun MobiSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1000f,
    label: String? = null,
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        modifier = modifier.height(22.dp),
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Mobi.Cyan,
            inactiveTrackColor = Color(0x2494C4E0),
        ),
    )
}

// ---------------------------------------------------------------- 表单

@Composable
fun MobiField(
    label: String,
    modifier: Modifier = Modifier,
    required: Boolean = false,
    divider: Boolean = false,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (divider) MobiDivider(indent = 0.dp)
        Column(Modifier.padding(vertical = 10.dp)) {
            Row {
                MobiText(label, size = 12.sp, color = Mobi.T2)
                if (required) MobiText(" *", size = 12.sp, color = Mobi.Red)
            }
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

@Composable
fun MobiFieldCtl(
    modifier: Modifier = Modifier,
    value: String? = null,
    placeholder: String? = null,
    numeric: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(Mobi.RoundedMd))
            .background(Color(0x0AFFFFFF))
            .border(1.dp, Mobi.Line2, RoundedCornerShape(Mobi.RoundedMd))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            value != null -> MobiText(value, size = 15.sp, mono = numeric, modifier = Modifier.weight(1f))
            placeholder != null -> MobiText(placeholder, size = 14.sp, color = Mobi.T3, modifier = Modifier.weight(1f))
            else -> Spacer(Modifier.weight(1f))
        }
        trailing?.invoke()
    }
}

@Composable
fun MobiStepper(
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier,
    minusDescription: String = "减少",
    plusDescription: String = "增加",
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        MobiIconButton("minus", minusDescription, onMinus, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(8.dp))
        MobiIconButton("add", plusDescription, onPlus, modifier = Modifier.size(32.dp))
    }
}

@Composable
fun MobiTotalRow(key: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiText(key, size = 13.sp, color = Mobi.T2, modifier = Modifier.weight(1f))
        MobiText(value, size = 20.sp, mono = true, weight = FontWeight.Medium)
    }
}

// ---------------------------------------------------------------- 底部动作条与吸底结果条

@Composable
fun MobiActionBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .background(Brush.verticalGradient(listOf(Color(0x0005090F), Color(0xF505090F)))),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .background(Mobi.Bg0)
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 30.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
fun MobiDock(
    head: String,
    live: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .background(Brush.verticalGradient(listOf(Color(0x0005090F), Color(0xF505090F)))),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .background(Mobi.Bg0)
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 30.dp),
        ) {
            MobiSurface(stroke = Color(0x4D21D4FF), top = Color(0xF7172838), bottom = Color(0xFA0F1A25)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        MobiText(head, size = 12.sp, color = Mobi.T3, modifier = Modifier.weight(1f))
                        MobiText(live, size = 12.sp, color = Mobi.Cyan)
                    }
                    Spacer(Modifier.height(7.dp))
                    content()
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 机库灯

@Composable
fun MobiLampRow(
    colors: List<Color>,
    modifier: Modifier = Modifier,
    names: List<String> = colors.map { lampName(it) },
    currentIndex: Int = -1,
    editable: Boolean = false,
    onClick: (Int) -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        colors.forEachIndexed { index, color ->
            val isNow = index == currentIndex
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Mobi.RoundedSm))
                    .background(if (isNow) Color(0x1721D4FF) else if (editable) Color(0x0DFFFFFF) else Mobi.CellFill)
                    .border(
                        width = if (isNow) 1.5.dp else 1.dp,
                        color = when {
                            isNow -> Mobi.Cyan
                            editable -> Mobi.Line2
                            else -> Mobi.Line
                        },
                        shape = RoundedCornerShape(Mobi.RoundedSm),
                    )
                    .then(if (editable) Modifier.clickable(role = Role.Button) { onClick(index) } else Modifier)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(color),
                )
                Spacer(Modifier.height(6.dp))
                MobiText((index + 1).toString(), size = 12.sp, color = Mobi.T2, mono = true)
                MobiText(names.getOrElse(index) { "" }, size = 12.sp, color = if (isNow) Mobi.Cyan2 else Mobi.T3)
            }
        }
    }
}

fun lampName(color: Color): String = when (color) {
    Mobi.LampGreen -> "绿"
    Mobi.LampRed -> "红"
    else -> "灰"
}
