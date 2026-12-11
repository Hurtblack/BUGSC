package com.euedrc.bugsc.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.news.NewsItem
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiIconButton
import com.euedrc.bugsc.ui.MobiSearchField
import com.euedrc.bugsc.ui.MobiText
import com.euedrc.bugsc.ui.MobiTopBar

/*
 * 资讯首页的改版组件。
 *
 * 结构：顶栏 → 检索栏 → 来源说明行 → 资讯行。资讯行按契约完整换行显示标题（含尾随版本号），
 * 行内给出发布者与发布时间；带图条目保留独立图片预览入口，纯文字条目占满整行宽度；
 * 摘要只出现在阅读器里。
 */

/** 资讯行的上下留白；图片预览入口与文字区共用同一基线。 */
internal val NewsHomeRowPadding = 14.dp

/** 资讯页顶栏：标题保留，右侧是刷新动作。 */
@Composable
internal fun NewsHomeTopBar(onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    MobiTopBar(
        "资讯",
        modifier = modifier,
        trailing = { MobiIconButton("refresh", "刷新", onRefresh) },
    )
}

/** 检索栏：标题与摘要检索，附明确的提交动作。 */
@Composable
internal fun NewsHomeSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MobiSearchField(
            value = value,
            onValueChange = onValueChange,
            placeholder = "搜索新闻标题 / 摘要",
            modifier = Modifier.weight(1f),
            onSubmit = onSubmit,
            showGo = isIosClient,
        )
        if (!isIosClient) {
            Spacer(Modifier.width(8.dp))
            MobiIconButton("arrow", "搜索", onSubmit)
        }
    }
}

/** 来源说明行：实时或缓存来源、更新时间、当前查询与页码。 */
@Composable
internal fun NewsHomeCaptionRow(source: String, updatedAt: String, page: Int?, query: String?) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, top = 8.dp, end = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            MobiText("$source · $updatedAt", size = 12.sp, color = Mobi.T3, maxLines = 1)
            if (query != null) MobiText(query, size = 12.sp, color = Mobi.T3, maxLines = 1)
        }
        if (page != null) MobiText("第 $page 页", size = 12.sp, color = Mobi.T3, mono = true)
    }
}

/**
 * 资讯行。
 *
 * 标题原地换行完整显示；行内给出发布者与发布时间，来源标签只在署名没有回退到来源时补充。
 * 文字区是整行的打开动作（标签即标题），图片预览入口保持独立，不被行点击吞掉。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewsHomeRow(owner: NewsFeedOwner, item: NewsItem, active: Boolean, onOpen: () -> Unit) {
    val thumbnail = @Composable {
        Box(Modifier.width(96.dp).padding(vertical = NewsHomeRowPadding)) {
            NewsCardGallery(owner, item, active)
        }
    }
    Row(Modifier.fillMaxWidth()) {
        if (isIosClient && item.imageUrls.isNotEmpty()) {
            thumbnail()
            Spacer(Modifier.width(12.dp))
        }
        Column(
            Modifier
                .weight(1f)
                .semantics(mergeDescendants = false) { contentDescription = item.title }
                .clickable(role = Role.Button, onClick = onOpen)
                .padding(vertical = NewsHomeRowPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MobiText(item.title, size = 16.sp, weight = FontWeight.SemiBold)
            val byline = newsByline(item)
            val tag = item.tag.trim()
            if (byline.isNotEmpty() || tag.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (byline.isNotEmpty()) MobiText(byline, size = 12.sp, color = Mobi.T3)
                    if (tag.isNotEmpty() && !byline.contains(tag)) {
                        MobiText(tag, size = 11.sp, color = Mobi.Green)
                    }
                }
            }
        }
        if (!isIosClient && item.imageUrls.isNotEmpty()) thumbnail()
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .padding(horizontal = 2.dp)
            .background(Mobi.Line),
    )
}
