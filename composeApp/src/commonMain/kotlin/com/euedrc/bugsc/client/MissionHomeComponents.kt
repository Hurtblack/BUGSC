package com.euedrc.bugsc.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.blueprint.MissionPresenter
import com.euedrc.bugsc.blueprint.RewardMission
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiCard
import com.euedrc.bugsc.ui.MobiDivider
import com.euedrc.bugsc.ui.MobiHero
import com.euedrc.bugsc.ui.MobiIcon
import com.euedrc.bugsc.ui.MobiPill
import com.euedrc.bugsc.ui.MobiPillKind
import com.euedrc.bugsc.ui.MobiText

/*
 * 任务查询页与任务详情共用的改版控件。
 *
 * 版式对齐预览稿：Hero 一块（身份、报酬与共享状态同屏）、键值分组、任务简介与长列表分组。
 * 面用「内描边 + 顶边受光」，圆角 12–16dp，不叠投影，页面横向内边距 16dp；
 * 等宽字体只用于报酬、数量与时限；图标取自统一图标表。
 *
 * 键值行把「标签：取值」渲染成同一个文本节点，无障碍文案与既有形态一致。
 */

/** 搜索框：沿用 Material3 文本框，只替换配色与圆角，保留既有输入与键盘语义。 */
@Composable
internal fun MissionHomeSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    editing: Boolean = false,
    onEditingChange: (Boolean) -> Unit = {},
    onHideKeyboard: () -> Unit = {},
    onSubmit: () -> Unit = {},
) {
    if (LocalCompactIos.current) {
        CompactCatalogSearchField(value, onValueChange, label, onHideKeyboard, onSubmit, modifier)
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
        trailingIcon = if (editing) {
            { TextButton(onClick = onHideKeyboard) { Text("收起键盘", color = Mobi.Cyan) } }
        } else {
            null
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

/** 分组面：一个面承载一组信息，面内不再嵌套面。 */
@Composable
internal fun MissionHomeGroup(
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
            if (note != null) MobiText(note, size = 12.sp, color = Mobi.T2)
        }
        Column(
            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
            content = content,
        )
    }
}

/**
 * 键值行：「标签：取值」渲染成同一个文本节点。
 * 既有无障碍文案保持不变，改版只调整颜色与字重。
 */
@Composable
internal fun MissionHomeKvText(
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
    Text(text, modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** 紧凑行：地点、目的地等长列表条目，整行可点。 */
@Composable
internal fun MissionHomeMiniRow(
    text: String,
    modifier: Modifier = Modifier,
    icon: String = "place",
    tag: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiIcon(icon, size = 16.dp, color = Mobi.T3)
        Spacer(Modifier.width(10.dp))
        MobiText(text, size = 14.sp, color = Mobi.T1, modifier = Modifier.weight(1f))
        if (tag != null) MobiText(tag, size = 12.sp, color = Mobi.T2)
    }
}

/**
 * 任务详情的全部内容：身份与报酬、前置与接取条件、任务信息、声望奖励、简介与长列表。
 *
 * 报酬与共享状态紧跟任务身份呈现；长列表不做固定截断，全部条目保持可达。
 */
internal fun LazyListScope.missionItems(
    labels: Map<String, String>,
    available: Set<String>,
    mission: RewardMission,
    onOpen: (String) -> Unit,
) {
    item(key = "mission:hero", contentType = "hero") { MissionHomeHero(mission) }

    item(key = "mission:entry", contentType = "group") {
        MissionHomeGroup("前置与接取条件") {
            MissionPresenter.entryCost(mission)?.let { cost ->
                MissionHomeKvText("接单成本", cost, numeric = true)
            }
            mission.prerequisites.displayLines().forEach { line ->
                MobiText(line, size = 14.sp, color = Mobi.T1, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }

    item(key = "mission:info", contentType = "group") {
        MissionHomeGroup("任务信息") {
            MissionPresenter.otherInformation(mission).forEach { (label, value) ->
                MissionHomeKvText(label, value)
            }
        }
    }

    item(key = "mission:faction", contentType = "group") {
        MissionHomeGroup("声望奖励（${mission.factionRewards.size}）") {
            if (mission.factionRewards.isEmpty()) {
                MobiText("暂无声望奖励信息", size = 13.sp, color = Mobi.T2)
            } else {
                mission.factionRewards.forEach { reward ->
                    MobiText(
                        MissionPresenter.factionReward(reward),
                        size = 14.sp,
                        color = Mobi.T1,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }

    item(key = "mission:description", contentType = "group") {
        MissionHomeGroup("任务简介") {
            MobiText(mission.displayDescription ?: "暂无任务简介", size = 14.sp, color = Mobi.T1)
        }
    }

    item(key = "mission:locations", contentType = "group") {
        MissionHomeGroup("任务地点（${mission.locations.size}）") {
            if (mission.locations.isEmpty()) {
                MobiText("暂无任务地点信息", size = 13.sp, color = Mobi.T2)
            } else {
                mission.locations.forEach { location ->
                    MissionHomeMiniRow(MissionPresenter.location(location))
                    MobiDivider(indent = 34.dp)
                }
            }
        }
    }

    item(key = "mission:destinations", contentType = "group") {
        MissionHomeGroup("目的地（${mission.destinations.size}）") {
            if (mission.destinations.isEmpty()) {
                MobiText("暂无目的地信息", size = 13.sp, color = Mobi.T2)
            } else {
                mission.destinations.forEach { destination ->
                    MissionHomeMiniRow(MissionPresenter.location(destination))
                    MobiDivider(indent = 34.dp)
                }
            }
        }
    }

    item(key = "mission:pools", contentType = "group") {
        MissionHomeGroup("蓝图奖励池（${mission.blueprintRewards.size}）") {
            if (mission.blueprintRewards.isEmpty()) {
                MobiText("暂无蓝图奖励池信息", size = 13.sp, color = Mobi.T2)
            } else {
                mission.blueprintRewards.forEach { pool ->
                    MobiText(
                        MissionPresenter.pool(pool),
                        size = 14.sp,
                        color = Mobi.T1,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }

    item(key = "mission:blueprints", contentType = "group") {
        MissionHomeGroup("可获得蓝图（${mission.blueprints.size}）") {
            if (mission.blueprints.isEmpty()) {
                MobiText("暂无具体蓝图奖励信息", size = 13.sp, color = Mobi.T2)
            } else {
                mission.blueprints.forEach { reward ->
                    val name = reward.nameEn
                    val translated = labels[name]?.takeIf { it.isNotBlank() && it != name }
                    val title = translated?.let { "$it · $name" } ?: name
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = name in available, role = Role.Button) { onOpen("B|$name") }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MobiText(
                            title,
                            size = 14.sp,
                            color = if (name in available) Mobi.Cyan else Mobi.T2,
                            modifier = Modifier.weight(1f),
                        )
                        if (name in available) MobiIcon("chevron", size = 18.dp, color = Mobi.T3)
                    }
                    reward.dropChance?.let { chance ->
                        MobiText(
                            "掉落概率：${MissionPresenter.probability(chance)}",
                            size = 12.sp,
                            color = Mobi.T2,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    if (name !in available) {
                        MobiText("暂无本地蓝图详情", size = 12.sp, color = Mobi.T2, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    MobiDivider(indent = 0.dp)
                }
            }
        }
    }
}

/**
 * 任务 Hero：任务身份、信息签、报酬与共享状态同屏呈现，每屏只用一个。
 * 报酬与共享状态紧跟身份，缺省值与零值保持可区分。
 */
@Composable
private fun MissionHomeHero(mission: RewardMission, modifier: Modifier = Modifier) {
    val title = mission.displayTitle
    val qualifier = title.indexOf("\n[").takeIf { it >= 0 } ?: title.length
    val sharing = mission.canBeShared
    MobiHero(modifier.fillMaxWidth()) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(title.substring(0, qualifier)) }
                withStyle(SpanStyle(fontSize = 13.sp, color = Mobi.T2)) { append(title.substring(qualifier)) }
            },
            fontSize = 20.sp,
            color = Mobi.T1,
        )
        mission.title?.takeIf { it != mission.displayTitle }?.let {
            MobiText(it, size = 13.sp, color = Mobi.T2, modifier = Modifier.padding(top = 2.dp))
        }
        Row(
            Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            mission.typeLabel?.takeIf { it.isNotBlank() }?.let { MobiPill(it, MobiPillKind.Cyan) }
            mission.displaySystems?.takeIf { it.isNotBlank() }?.let { MobiPill(it, MobiPillKind.Muted) }
            MobiPill(
                when (mission.illegal) {
                    true -> "非法"
                    false -> "合法"
                    null -> "来源未提供"
                },
                MobiPillKind.Muted,
            )
        }
        MobiDivider(Modifier.padding(top = 12.dp), indent = 0.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Mobi.T2, fontSize = 12.sp)) { append("赏金报酬：") }
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(MissionPresenter.monetaryReward(mission)) }
                },
                fontSize = 18.sp,
                color = Mobi.T1,
                modifier = Modifier.weight(1f),
            )
            MobiPill(
                MissionPresenter.listSharing(sharing),
                when (sharing) {
                    true -> MobiPillKind.Green
                    false -> MobiPillKind.Amber
                    null -> MobiPillKind.Muted
                },
            )
        }
    }
}
