package com.euedrc.bugsc.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.auth.RsiCitizenProfile
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiHero
import com.euedrc.bugsc.ui.MobiIcon
import com.euedrc.bugsc.ui.MobiTile
import com.euedrc.bugsc.ui.MobiText

/*
 * 个人信息首页的改版组件。
 *
 * 结构：身份卡（Hero）→ 账号连接 → 我的资产 → SCM 服务 → 系统。分组用面 + 分隔线，
 * 不用同尺寸卡片堆叠；行是图标 + 标题 + 状态 + 箭头的单行结构。
 */

/** 分区标题：独立一行，颜色与字距对齐预览稿的 `.sec h2`。 */
@Composable
internal fun ProfileHomeSectionTitle(title: String, modifier: Modifier = Modifier) {
    MobiText(
        title,
        modifier
            .padding(start = 2.dp, top = 6.dp, bottom = 7.dp)
            .semantics { heading() },
        size = 13.sp,
        color = Mobi.T2,
        weight = FontWeight.SemiBold,
        letterSpacing = 0.04.sp,
    )
}

/**
 * 分组行：图标 + 标题 + 右侧状态 + 箭头。
 *
 * [actionLabel] 是无障碍动作名（与 iOS 验收一致），[trailing] 是可见的右侧状态，
 * [detail] 是标题下方的补充说明。
 */
@Composable
internal fun ProfileHomeRow(
    title: String,
    actionLabel: String = title,
    trailing: String? = null,
    icon: String? = null,
    accent: Boolean = false,
    detail: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = actionLabel
                val status = detail ?: trailing?.takeUnless { accent }
                if (status != null) stateDescription = status
                onClick { onClick(); true }
            }
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            MobiTile(icon)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            MobiText(title, size = 15.sp, weight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) MobiText(detail, size = 13.sp, color = Mobi.T2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            MobiText(trailing, size = 13.sp, color = if (accent) Mobi.Cyan2 else Mobi.T3, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        MobiIcon("chevron", size = 18.dp, color = Mobi.T3)
    }
}

/**
 * 身份卡：当前公民身份。
 *
 * 未登录时给出占位身份与登录提示；资料未就绪时不显示任何测量读数。
 */
@Composable
internal fun ProfileHomeHero(
    profile: RsiCitizenProfile?,
    signedIn: Boolean,
    username: String,
    modifier: Modifier = Modifier,
) {
    val name = profile?.displayName?.takeIf(String::isNotBlank)
        ?: profile?.handle?.takeIf(String::isNotBlank)
        ?: username.takeIf { signedIn && it.isNotBlank() } ?: "星际公民"
    val identity = if (!signedIn) "尚未登录 RSI 账号"
    else profile?.handle?.takeIf(String::isNotBlank)?.let { "@$it" } ?: "已登录 RSI 账号"
    val enlistedAt = profile?.enlistedAt?.takeIf(String::isNotBlank)
    val location = profile?.location?.takeIf(String::isNotBlank)
    val fluency = profile?.fluency?.takeIf(String::isNotBlank)
    MobiHero(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            profile?.avatarUrl?.takeIf(String::isNotBlank)?.let {
                CatalogImage(listOf(it), "RSI 公民头像", Modifier.size(52.dp).clip(CircleShape))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MobiText(name, size = 20.sp, weight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MobiText(
                    identity,
                    modifier = Modifier,
                    size = 12.sp, color = Mobi.T2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (enlistedAt != null || location != null || fluency != null) {
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (enlistedAt != null) {
                    ProfileHomeFactCell("加入时间", enlistedAt, numeric = true, modifier = Modifier.weight(1.25f))
                }
                if (location != null) {
                    ProfileHomeFactCell("地区", location, modifier = Modifier.weight(1f))
                }
                if (fluency != null) {
                    ProfileHomeFactCell("语言", fluency, modifier = Modifier.weight(0.8f))
                }
            }
        }
    }
}

/** 身份卡里的测量格：键 + 值，日期用等宽字体。 */
@Composable
internal fun ProfileHomeFactCell(
    key: String,
    value: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(Mobi.RoundedSm))
            .background(Mobi.CellFill)
            .border(1.dp, Mobi.Line, RoundedCornerShape(Mobi.RoundedSm))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        MobiText(key, size = 11.sp, color = Mobi.T3, maxLines = 1)
        Spacer(Modifier.height(1.dp))
        MobiText(value, size = 13.sp, color = Mobi.T1, mono = numeric, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
