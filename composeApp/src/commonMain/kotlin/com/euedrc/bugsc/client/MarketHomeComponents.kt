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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiCard
import com.euedrc.bugsc.ui.MobiIcon
import com.euedrc.bugsc.ui.MobiSurface
import com.euedrc.bugsc.ui.MobiText

/*
 * 市场、交易与计时器页面共用的改版控件。
 *
 * 规则沿用工具页改版：面用「内描边 + 顶边受光」且不叠投影，圆角 12-16dp，
 * 页面横向内边距 16dp；等宽字体只用于价格、数量、金额与倒计时；
 * 图标统一取自 Mobi 图标表，不使用 emoji 或 Unicode 符号充当图标。
 */

/** 主操作：青色实心按钮，无投影。 */
@Composable
internal fun MarketHomePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
    compact: Boolean = false,
    destructive: Boolean = false,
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
            containerColor = if (isIosClient && destructive) Mobi.Red else Mobi.Cyan,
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
        Text(
            text,
            fontSize = if (compact) 14.sp else 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** 次操作：透明面加内描边。 */
@Composable
internal fun MarketHomeSecondaryButton(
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
        Text(
            text,
            fontSize = if (compact) 14.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** 弱操作：只有文字与图标，用于次级动作。 */
@Composable
internal fun MarketHomeGhostButton(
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

/** 悬浮主操作：圆形端头的青色药丸。 */
@Composable
internal fun MarketHomeFab(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String = "add",
) {
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (enabled) Mobi.Cyan else Color(0x1F21D4FF))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiIcon(icon, size = 20.dp, color = if (enabled) Mobi.Ink else Mobi.T3)
        Spacer(Modifier.width(8.dp))
        MobiText(
            text,
            size = 15.sp,
            color = if (enabled) Mobi.Ink else Mobi.T3,
            weight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** 分段控件：同一行内互斥选择，用于范围与类型切换。 */
@Composable
internal fun MarketHomeSegmented(
    labels: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Mobi.RoundedMd))
            .background(Color(0x0AFFFFFF))
            .border(1.dp, Mobi.Line, RoundedCornerShape(Mobi.RoundedMd))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) Mobi.Cyan else Color.Transparent)
                    .clickable(enabled = enabled, role = Role.Button) { onSelect(index) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) Mobi.Ink else Mobi.T2,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 提示条语义。 */
internal enum class MarketHomeTone { Info, Success, Warn, Error }

/** 状态提示条：用于读取失败、校验失败与未知结果等需要留痕的文案。 */
@Composable
internal fun MarketHomeNotice(
    text: String,
    modifier: Modifier = Modifier,
    tone: MarketHomeTone = MarketHomeTone.Info,
) {
    val color = when (tone) {
        MarketHomeTone.Info -> Mobi.T2
        MarketHomeTone.Success -> Mobi.Green
        MarketHomeTone.Warn -> Mobi.Amber
        MarketHomeTone.Error -> Mobi.Red
    }
    val icon = when (tone) {
        MarketHomeTone.Info -> "info"
        MarketHomeTone.Success -> "check"
        MarketHomeTone.Warn, MarketHomeTone.Error -> "warning"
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

/** 键值行：键在左，值在右；数值用等宽字体。 */
@Composable
internal fun MarketHomeFieldRow(
    key: String,
    value: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiText(key, size = 13.sp, color = Mobi.T2)
        Spacer(Modifier.weight(1f))
        MobiText(
            value,
            size = 14.sp,
            color = Mobi.T1,
            mono = numeric,
            weight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/** 分组卡片：一个面承载一组信息，面内不再嵌套面。 */
@Composable
internal fun MarketHomeGroup(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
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
            trailing?.invoke()
            if (action != null) {
                MobiText(
                    action,
                    size = 13.sp,
                    color = Mobi.Cyan,
                    modifier = if (onAction != null) {
                        Modifier.clickable(role = Role.Button, onClick = onAction)
                    } else {
                        Modifier
                    },
                )
            }
        }
        Column(
            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
            content = content,
        )
    }
}

/**
 * 表单输入：沿用 Material3 文本框，保留标签点击聚焦与平台键盘行为，
 * 只替换配色与圆角，避免改变既有输入语义。
 */
@Composable
internal fun MarketHomeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        maxLines = maxLines,
        label = { Text(label) },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Mobi.T1),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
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
            disabledTextColor = Mobi.T3,
            disabledLabelColor = Mobi.T3,
            disabledBorderColor = Mobi.Line,
        ),
    )
}

/** 图片占位面：统一缩略图圆角与描边。 */
@Composable
internal fun MarketHomeThumb(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Mobi.RoundedMd),
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .clip(shape)
            .background(Color(0xFF101C24))
            .border(1.dp, Mobi.Line, shape),
        contentAlignment = Alignment.Center,
        content = { content() },
    )
}

/** 列表外壳：一个面承载整组列表行，行间以细线分隔。 */
@Composable
internal fun MarketHomeListSurface(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    MobiSurface(modifier) { content() }
}
