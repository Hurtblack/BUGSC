package com.euedrc.bugsc.client

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiCard
import com.euedrc.bugsc.ui.MobiDivider
import com.euedrc.bugsc.ui.MobiIcon
import com.euedrc.bugsc.ui.MobiText

/*
 * 飞船目录与配装页共用的改版控件。
 *
 * 规则与工具页、市场页保持一致：面用「内描边 + 顶边受光」，圆角 12–16dp，不叠投影；
 * 页面横向内边距 16dp；等宽字体只用于数据与测量；图标取自统一图标表。
 *
 * 键值行把「标签：取值」渲染成同一个文本节点（AnnotatedString 分段着色），
 * 这样改版只换外观，不改既有无障碍文案。
 */

/** 主操作：青色实心，无投影。 */
@Composable
internal fun ShipHomePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
    compact: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(Mobi.RoundedMd),
        contentPadding = PaddingValues(
            horizontal = if (compact) 14.dp else 18.dp,
            vertical = if (compact) 8.dp else 12.dp,
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = Mobi.Cyan,
            contentColor = Mobi.Ink,
            disabledContainerColor = Color(0x1F21D4FF),
            disabledContentColor = Mobi.T3,
        ),
        elevation = null,
    ) {
        if (icon != null) {
            MobiIcon(icon, size = 18.dp, color = if (enabled) Mobi.Ink else Mobi.T3)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = if (compact) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** 次操作：透明面加内描边。 */
@Composable
internal fun ShipHomeSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
    compact: Boolean = false,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(Mobi.RoundedMd),
        contentPadding = PaddingValues(
            horizontal = if (compact) 14.dp else 16.dp,
            vertical = if (compact) 8.dp else 11.dp,
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = Mobi.T1,
            disabledContentColor = Mobi.T3,
        ),
        border = BorderStroke(1.dp, Mobi.Line2),
    ) {
        if (icon != null) {
            MobiIcon(icon, size = 18.dp, color = if (enabled) Mobi.T1 else Mobi.T3)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = if (compact) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** 弱操作：只有文字与图标，用于次级动作。 */
@Composable
internal fun ShipHomeGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(Mobi.RoundedMd),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        colors = ButtonDefaults.textButtonColors(
            contentColor = Mobi.Cyan,
            disabledContentColor = Mobi.T3,
        ),
    ) {
        if (icon != null) {
            MobiIcon(icon, size = 16.dp, color = if (enabled) Mobi.Cyan else Mobi.T3)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** 提示条语义。 */
internal enum class ShipHomeTone { Info, Success, Warn, Error }

/** 状态提示条：读取失败、校验失败等需要留痕的文案。 */
@Composable
internal fun ShipHomeNotice(text: String, modifier: Modifier = Modifier, tone: ShipHomeTone = ShipHomeTone.Info) {
    val color = when (tone) {
        ShipHomeTone.Info -> Mobi.T2
        ShipHomeTone.Success -> Mobi.Green
        ShipHomeTone.Warn -> Mobi.Amber
        ShipHomeTone.Error -> Mobi.Red
    }
    val icon = when (tone) {
        ShipHomeTone.Info -> "info"
        ShipHomeTone.Success -> "check"
        ShipHomeTone.Warn, ShipHomeTone.Error -> "warning"
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Mobi.RoundedSm))
            .background(Color(0x0AFFFFFF))
            .border(1.dp, Mobi.Line, RoundedCornerShape(Mobi.RoundedSm))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiIcon(icon, size = 16.dp, color = color)
        Spacer(Modifier.width(8.dp))
        MobiText(text, size = 13.sp, color = color, modifier = Modifier.weight(1f))
    }
}

/** 分组卡片：一个面承载一组信息，面内不再嵌套面。 */
@Composable
internal fun ShipHomeGroup(
    title: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    MobiCard(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobiText(title, size = 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (note != null) MobiText(note, size = 12.sp, color = Mobi.T3)
        }
        Column(
            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
            content = content,
        )
    }
}

/** 事实格的一格：键与取值同属一个文本节点，取值按数据/测量用等宽字体。 */
internal data class ShipHomeFact(val label: String, val value: String, val numeric: Boolean = false)

/** 2 列事实格：只在有真实读数时出现，不补默认值。 */
@Composable
internal fun ShipHomeFactGrid(cells: List<ShipHomeFact>, modifier: Modifier = Modifier) {
    if (cells.isEmpty()) return
    MobiCard(modifier) {
        cells.chunked(2).forEachIndexed { rowIndex, row ->
            if (rowIndex > 0) MobiDivider(indent = 0.dp)
            Row(Modifier.fillMaxWidth()) {
                row.forEachIndexed { index, cell ->
                    if (index > 0) Box(Modifier.width(1.dp).height(52.dp).background(Mobi.Line))
                    ShipHomeFactCell(
                        cell,
                        Modifier
                            .weight(1f)
                            .padding(start = 14.dp, top = 11.dp, end = 14.dp, bottom = 12.dp),
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ShipHomeFactCell(fact: ShipHomeFact, modifier: Modifier = Modifier) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = Mobi.T2, fontSize = 12.sp)) {
            append(fact.label)
            append("：")
        }
        withStyle(
            SpanStyle(
                color = Mobi.T1,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = if (fact.numeric) FontFamily.Monospace else FontFamily.Default,
            ),
        ) { append(fact.value) }
    }
    Text(text, modifier = modifier, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/**
 * 键值行：「标签：取值」渲染成同一个文本节点。
 * 无障碍文案保持既有形态，改版只调整颜色与字重。
 */
@Composable
internal fun ShipHomeKvText(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = Mobi.T2, fontSize = 13.sp)) {
            append(label)
            append("：")
        }
        withStyle(
            SpanStyle(
                color = Mobi.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = if (numeric) FontFamily.Monospace else FontFamily.Default,
            ),
        ) { append(value) }
    }
    Text(text, modifier = modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/**
 * 搜索框：沿用 Material3 文本框，只替换配色与圆角，保留既有输入与键盘语义。
 */
@Composable
internal fun ShipHomeSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    editing: Boolean = false,
    onEditingChange: (Boolean) -> Unit = {},
    onHideKeyboard: () -> Unit = {},
    onClear: () -> Unit = {},
    onSubmit: () -> Unit = {},
) {
    if (LocalCompactIos.current) {
        CompactCatalogSearchField(value, onValueChange, label, onHideKeyboard, onSubmit, modifier, onClear = onClear)
        return
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { onEditingChange(it.isFocused) },
        singleLine = true,
        label = { Text(label) },
        leadingIcon = { MobiIcon("search", size = 20.dp, color = Mobi.T2) },
        trailingIcon = when {
            editing -> ({ TextButton(onClick = onHideKeyboard) { Text("收起键盘", color = Mobi.Cyan) } })
            value.isNotEmpty() -> ({ TextButton(onClick = onClear) { Text("清空搜索", color = Mobi.Cyan) } })
            else -> null
        },
        shape = RoundedCornerShape(Mobi.RoundedMd),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Mobi.Cyan,
            unfocusedBorderColor = Mobi.Line2,
            focusedLabelColor = Mobi.Cyan2,
            unfocusedLabelColor = Mobi.T2,
            focusedTextColor = Mobi.T1,
            unfocusedTextColor = Mobi.T1,
            cursorColor = Mobi.Cyan,
            focusedContainerColor = Color(0x0AFFFFFF),
            unfocusedContainerColor = Color(0x0AFFFFFF),
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
    )
}

/** 分类筹码：选中态青色实底，未选中态内描边面。 */
@Composable
internal fun ShipHomeChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Mobi.Cyan else Color(0x0DFFFFFF))
            .border(1.dp, if (selected) Mobi.CyanDim else Mobi.Line, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiText(
            text,
            size = 13.sp,
            color = if (selected) Mobi.Ink else Mobi.T1,
            weight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 列表分组标题：制造商或槽位来源等分段标记。 */
@Composable
internal fun ShipHomeGroupLabel(text: String, modifier: Modifier = Modifier) {
    MobiText(
        text,
        modifier
            .fillMaxWidth()
            .padding(start = 2.dp, top = 4.dp, end = 2.dp, bottom = 4.dp),
        size = 12.sp,
        color = Mobi.T2,
        weight = FontWeight.SemiBold,
        letterSpacing = 0.04.sp,
    )
}

/** 段落说明：数据来源与口径提示。 */
@Composable
internal fun ShipHomeCaption(text: String, modifier: Modifier = Modifier) {
    MobiText(text, modifier.fillMaxWidth(), size = 12.sp, color = Mobi.T3)
}
