package com.euedrc.bugsc.client

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.euedrc.bugsc.blueprint.BlueprintSummary
import com.euedrc.bugsc.blueprint.IndexedBlueprint
import com.euedrc.bugsc.blueprint.MissionSummary
import com.euedrc.bugsc.blueprint.ScCraftLabels
import com.euedrc.bugsc.blueprint.ScCraftSlot
import com.euedrc.bugsc.blueprint.ScCraftStatPresenter
import com.euedrc.bugsc.blueprint.ScCraftStatRow
import com.euedrc.bugsc.blueprint.affectedAttributeNames
import com.euedrc.bugsc.blueprint.options
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiCard
import com.euedrc.bugsc.ui.MobiDivider
import com.euedrc.bugsc.ui.MobiHero
import com.euedrc.bugsc.ui.MobiIcon
import com.euedrc.bugsc.ui.MobiPill
import com.euedrc.bugsc.ui.MobiPillKind
import com.euedrc.bugsc.ui.MobiText

/*
 * 蓝图图鉴与蓝图详情共用的改版控件。
 *
 * 版式对齐预览稿：Hero 一块、材料槽位一组、属性结果一组、获取任务一组。
 * 面用「内描边 + 顶边受光」，圆角 12–16dp，不叠投影，页面横向内边距 16dp；
 * 等宽字体只用于品质、SCU 与属性数值；图标取自统一图标表，不使用 emoji。
 *
 * 既有状态、事件、埋点与数据源调用保持不变：品质草稿仍由页面持有，
 * 槽位切换仍保留已选品质，无障碍文案沿用既有形态。
 */

/** 搜索结果先显示的条数，更多结果由「展开全部」给出。 */
internal const val BLUEPRINT_HOME_PREVIEW_ROWS = 5

/** 搜索框：沿用 Material3 文本框，只替换配色与圆角，保留既有输入与键盘语义。 */
@Composable
internal fun BlueprintHomeSearchField(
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

/**
 * 分类筹码：选中态为青色实底。
 * 选中项文案带「✓」前缀，与既有分类按钮的无障碍文案保持一致。
 */
@Composable
internal fun BlueprintHomeChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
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

/** 弱操作：只有文字与图标，用于返回与次级动作。 */
@Composable
internal fun BlueprintHomeGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String? = null,
    enabled: Boolean = true,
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
        MobiText(text, size = 14.sp, color = if (enabled) Mobi.Cyan else Mobi.T3, weight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** 次操作：透明面加内描边。 */
@Composable
internal fun BlueprintHomeSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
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
        MobiText(
            text,
            size = if (compact) 14.sp else 15.sp,
            color = if (enabled) Mobi.T1 else Mobi.T3,
            weight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** 提示条语义。 */
internal enum class BlueprintHomeTone { Info, Success, Warn, Error }

/** 状态提示条：用于读取失败等需要留痕的文案。 */
@Composable
internal fun BlueprintHomeNotice(
    text: String,
    modifier: Modifier = Modifier,
    tone: BlueprintHomeTone = BlueprintHomeTone.Info,
) {
    val color = when (tone) {
        BlueprintHomeTone.Info -> Mobi.T2
        BlueprintHomeTone.Success -> Mobi.Green
        BlueprintHomeTone.Warn -> Mobi.Amber
        BlueprintHomeTone.Error -> Mobi.Red
    }
    val icon = when (tone) {
        BlueprintHomeTone.Info -> "info"
        BlueprintHomeTone.Success -> "check"
        BlueprintHomeTone.Warn, BlueprintHomeTone.Error -> "warning"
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

/** 分组面：一个面承载一组信息，面内不再嵌套面。 */
@Composable
internal fun BlueprintHomeGroup(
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
 * 蓝图结果行：分类与获取任务信息在名称之上，材料命中说明在名称之下。
 * 行内仍按「信息 → 名称 → 命中说明」三段呈现，既有无障碍文案不变。
 */
@Composable
internal fun BlueprintHomeResultRow(
    blueprint: BlueprintSummary,
    query: String,
    onClick: () -> Unit,
) {
    val hit = remember(blueprint, query) { blueprint.matchingMaterialsLabel(query) }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // The metadata line always carries a value so the row keeps a stable leading line.
        val meta = blueprint.listMetadata(showCategory = hit == null)
            .ifBlank { blueprint.category.substringAfter('/').trim() }
        val duration = blueprint.craftTimeLabel()
        if (meta.isNotEmpty() || duration != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (meta.isNotEmpty()) MobiText(meta, size = 12.sp, color = Mobi.T3)
                if (duration != null) MobiText(duration, size = 12.sp, color = Mobi.T3)
            }
        }
        MobiText(
            blueprint.displayName,
            size = 16.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (blueprint.displayName != blueprint.nameEn) {
            MobiText(
                blueprint.nameEn,
                size = 13.sp,
                color = Mobi.T2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hit != null) MobiText(hit, size = 13.sp, color = Mobi.Cyan)
    }
    MobiDivider(indent = 0.dp)
}

/** 蓝图 Hero：名称、英文名、分类路径与关键信息签，每屏只用一个。 */
@Composable
private fun BlueprintHomeHero(catalog: IndexedBlueprint, modifier: Modifier = Modifier) {
    val blueprint = catalog.blueprint
    val name = catalog.displayName(blueprint.nameEn)
    MobiHero(modifier.fillMaxWidth()) {
        MobiText(name, size = 20.sp, weight = FontWeight.SemiBold)
        if (name != blueprint.nameEn) {
            MobiText(blueprint.nameEn, size = 13.sp, color = Mobi.T2, modifier = Modifier.padding(top = 2.dp))
        }
        MobiText(
            blueprint.category,
            size = 12.sp,
            color = Mobi.T3,
            mono = true,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(
            Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            blueprint.craftTimeSeconds.takeIf { it > 0 }?.let {
                MobiPill("制作 ${blueprintCraftTime(it)}", MobiPillKind.Cyan)
            }
            MobiPill("${blueprint.slots.size} 槽位", MobiPillKind.Muted)
            blueprint.tiers.takeIf { it > 0 }?.let { MobiPill("$it 阶", MobiPillKind.Muted) }
        }
    }
}

/** 制作时间：与预览稿一致用分钟表述，秒级余量单独给出。 */
private fun blueprintCraftTime(seconds: Int): String {
    val minutes = seconds / 60
    val rest = seconds % 60
    return when {
        minutes <= 0 -> "${seconds} 秒"
        rest == 0 -> "$minutes 分钟"
        else -> "$minutes 分钟 $rest 秒"
    }
}

/**
 * 蓝图详情的全部内容：Hero、材料槽位、属性结果与获取任务。
 *
 * 品质草稿与材料选择仍由调用方持有，切换材料保留已选品质；
 * 每个属性的基础值、强化值与变化值放在同一格里，手机宽度下可读。
 */
internal fun LazyListScope.blueprintItems(
    catalog: IndexedBlueprint,
    missions: List<MissionSummary>,
    draft: (String, Int) -> Int,
    setDraft: (String, Int) -> Unit,
    onOpen: (String) -> Unit,
) {
    val blueprint = catalog.blueprint
    fun qualityKey(slot: String) = "${blueprint.nameEn}|q|$slot"
    fun optionKey(slot: String) = "${blueprint.nameEn}|o|$slot"

    item(key = "bp:hero", contentType = "hero") { BlueprintHomeHero(catalog) }

    item(key = "bp:slots", contentType = "group") {
        MobiCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MobiText("材料槽位", size = 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                MobiText("拖动滑块查看属性变化", size = 12.sp, color = Mobi.T2)
            }
            if (blueprint.slots.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MobiText("全部调至", size = 13.sp, color = Mobi.T2)
                    listOf(0, 500, 1000).forEach { quality ->
                        val active = blueprint.slots.all { draft(qualityKey(it.slot), 500) == quality }
                        TextButton(
                            onClick = { blueprint.slots.forEach { setDraft(qualityKey(it.slot), quality) } },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 2.dp),
                        ) {
                            Text(
                                quality.toString(),
                                Modifier.clearAndSetSemantics { contentDescription = "全部品质 $quality" },
                                color = if (active) Mobi.Cyan else Mobi.T2,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }
            Column(
                Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
            ) {
                if (blueprint.slots.isEmpty()) {
                    MobiText("暂无材料数据", size = 13.sp, color = Mobi.T2, modifier = Modifier.padding(vertical = 6.dp))
                } else {
                    blueprint.slots.forEachIndexed { index, slot ->
                        if (index > 0) MobiDivider(indent = 0.dp)
                        BlueprintHomeSlot(
                            catalog = catalog,
                            slot = slot,
                            quality = draft(qualityKey(slot.slot), 500),
                            selectedOption = draft(optionKey(slot.slot), 0),
                            onQuality = { setDraft(qualityKey(slot.slot), it) },
                            onOption = { setDraft(optionKey(slot.slot), it) },
                        )
                    }
                }
            }
        }
    }

    val qualities = blueprint.slots.associate { it.slot to draft(qualityKey(it.slot), 500) }
    val rows = ScCraftStatPresenter.rows(blueprint, catalog.stats, qualities)
    item(key = "bp:stats", contentType = "group") {
        BlueprintHomeGroup("属性结果", note = "随滑块实时更新") {
            if (blueprint.slots.any { slot ->
                    slot.qualityEffects.any { it.modifierAtMin > it.modifierAtMax }
                }
            ) {
                MobiText(
                    "部分属性越小越好（后坐力/温度/燃料消耗等），负值修正为有利效果",
                    size = 12.sp,
                    color = Mobi.Amber,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (rows.isEmpty()) {
                MobiText("无品质影响数据", size = 13.sp, color = Mobi.T2)
            } else {
                rows.chunked(2).forEachIndexed { index, pair ->
                    if (index > 0) MobiDivider(indent = 0.dp)
                    Row(Modifier.fillMaxWidth()) {
                        pair.forEach { row -> BlueprintHomeStatCell(row, Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    item(key = "bp:missions", contentType = "group") {
        MobiCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MobiText("获取任务", size = 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                MobiText("${missions.size} 个", size = 12.sp, color = Mobi.T2)
            }
            Column(
                Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
            ) {
                if (missions.isEmpty()) {
                    MobiText("暂无关联任务", size = 13.sp, color = Mobi.T2, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                } else {
                    missions.forEach { mission ->
                        BlueprintHomeMissionRow(mission) { onOpen("M|${mission.guid}") }
                        MobiDivider(indent = 0.dp)
                    }
                }
            }
        }
    }
}

/**
 * 单个材料槽位：槽位名、来源标识、所选材料与译名、用量与最低品质、品质滑块与影响说明。
 * 品质控件的无障碍文案同时给出槽位、材料名、译名、用量与来源最低品质。
 */
@Composable
private fun BlueprintHomeSlot(
    catalog: IndexedBlueprint,
    slot: ScCraftSlot,
    quality: Int,
    selectedOption: Int,
    onQuality: (Int) -> Unit,
    onOption: (Int) -> Unit,
) {
    val options = slot.options()
    val optionIndex = selectedOption.coerceIn(options.indices)
    val option = options[optionIndex]
    val slotName = ScCraftLabels.localizeSlot(slot.slot)
    val material = catalog.displayName(option.name)
    val hasEffects = slot.qualityEffects.isNotEmpty()
    val affected = slot.affectedAttributeNames()

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            MobiText(
                slotName,
                size = 15.sp,
                weight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            MobiText(slot.slot, size = 11.sp, color = Mobi.Cyan2, mono = true, letterSpacing = 0.06.sp)
        }
        MobiText(
            material,
            size = 13.sp,
            color = Mobi.T2,
            modifier = Modifier.padding(top = 1.dp),
        )
        if (material != option.name) {
            MobiText(option.name, size = 12.sp, color = Mobi.T3, modifier = Modifier.padding(top = 1.dp))
        }
        if (options.size > 1) {
            FlowRow(
                Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                options.forEachIndexed { index, candidate ->
                    BlueprintHomeChip(
                        (if (index == optionIndex) "✓ " else "") + catalog.displayName(candidate.name),
                        index == optionIndex,
                        onClick = { onOption(index) },
                    )
                }
            }
        }
        Row(
            Modifier.padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BlueprintHomeQualitySlider(
                value = quality,
                enabled = hasEffects,
                description = "$slotName $material ${option.name} ${option.quantityScu} SCU，最低品质 ${option.minQuality}，材料品质",
                onValueChange = onQuality,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            MobiText(
                quality.toString(),
                size = 15.sp,
                mono = true,
                weight = FontWeight.Medium,
                color = if (hasEffects) Mobi.Cyan else Mobi.T3,
                modifier = Modifier.clearAndSetSemantics { contentDescription = "材料品质：$quality" },
            )
        }
        MobiText(
            "${option.quantityScu} SCU · 最低品质 ${option.minQuality}",
            size = 12.sp,
            color = Mobi.T2,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (affected.isNotEmpty()) {
            MobiText(
                "影响：" + affected.joinToString("、"),
                size = 12.sp,
                color = Mobi.T2,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        if (!hasEffects) {
            MobiText(
                "该槽位无品质修正，不影响属性结果",
                size = 12.sp,
                color = Mobi.T2,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

/** 品质滑块：与预览稿一致的白点青色轨道，无品质效果的槽位不可调。 */
@Composable
private fun BlueprintHomeQualitySlider(
    value: Int,
    enabled: Boolean,
    description: String,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Slider(
        value = value.toFloat(),
        onValueChange = { onValueChange(it.toInt()) },
        valueRange = 0f..1000f,
        enabled = enabled,
        modifier = modifier
            .height(22.dp)
            .semantics { this.contentDescription = description },
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Mobi.Cyan,
            inactiveTrackColor = Color(0x2494C4E0),
        ),
    )
}

/**
 * 单个属性结果：基础值、强化值与变化值放在同一格内。
 * 缺少基准的相对趋势与「已确认无变化」保持可区分，无障碍文案沿用既有形态。
 */
@Composable
private fun BlueprintHomeStatCell(row: ScCraftStatRow, modifier: Modifier = Modifier) {
    val text = "${row.name}：基础${row.base}，强化${row.enhanced}，${row.changeLabel.replace("：", "")}"
    Column(
        modifier
            .padding(top = 9.dp, bottom = 9.dp)
            .semantics { contentDescription = text },
    ) {
        MobiText(row.name, size = 12.sp, color = Mobi.T2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        MobiText(
            if (row.base == row.enhanced) row.base else "${row.base} → ${row.enhanced}",
            size = 15.sp,
            mono = true,
            weight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(top = 1.dp),
        )
        MobiText(
            row.changeLabel,
            size = 12.sp,
            mono = true,
            color = if (row.change != ".") Mobi.Green else Mobi.T3,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
}

/** 获取任务行：旗标图标、任务名称与进入箭头，整行可点。 */
@Composable
private fun BlueprintHomeMissionRow(mission: MissionSummary, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobiIcon("flag", size = 16.dp, color = Mobi.T3)
        Spacer(Modifier.width(10.dp))
        MobiText(
            mission.displayTitle,
            size = 14.sp,
            color = Mobi.T1,
            modifier = Modifier.weight(1f),
        )
        MobiIcon("chevron", size = 18.dp, color = Mobi.T3)
    }
}
