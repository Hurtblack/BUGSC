package com.euedrc.bugsc.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.sign

/** 底部栏的一个选项数据 */
data class MobiGlasItem(val label: String, val icon: ImageVector)

/**
 * 单个模块在当前选中项下的目标姿态。
 *
 * [distance] 是该模块与选中项之间隔了几个模块，0 表示自身被选中。
 * 未选中模块的框比槽宽窄，模块之间因此保留固定间隔；选中模块的框吃掉两侧间隔，
 * 相邻模块再各自收窄并下沉，形成"抬起 + 让位"的空间关系。
 */
data class MobiGlasTabPose(
    val focus: Float,
    val frameInset: Dp,
    val shiftDown: Dp,
    val shiftOut: Dp,
    val contentScale: Float,
    val contentAlpha: Float,
    /** 弹簧刚度：离选中项越远越软。所有模块同时起步、依次到位，不用硬延迟。 */
    val stiffness: Float,
)

/** 选中模块：框吃掉两侧间隔，只留 1dp。 */
private val MobiGlasFrameInsetSelected = 1.dp
/** 相邻模块：框单侧内缩 8dp，再让 2dp。 */
private val MobiGlasFrameInsetNear = 8.dp
/** 其余未选中模块：框单侧内缩 6dp。 */
private val MobiGlasFrameInsetFar = 6.dp

/** 弹簧刚度：选中项利落收束，远处更软，形成连锁让位而不是"停顿后再动"。 */
private const val MobiGlasStiffnessSelected = 420f
private const val MobiGlasStiffnessNear = 320f
private const val MobiGlasStiffnessFar = 240f

fun mobiGlasTabPose(distance: Int): MobiGlasTabPose = when {
    distance <= 0 -> MobiGlasTabPose(
        focus = 1f,
        frameInset = MobiGlasFrameInsetSelected,
        shiftDown = 0.dp,
        shiftOut = 0.dp,
        contentScale = 1f,
        contentAlpha = 1f,
        stiffness = MobiGlasStiffnessSelected,
    )
    distance == 1 -> MobiGlasTabPose(
        focus = 0f,
        frameInset = MobiGlasFrameInsetNear,
        shiftDown = 4.dp,
        shiftOut = 2.dp,
        contentScale = 0.92f,
        contentAlpha = 0.72f,
        stiffness = MobiGlasStiffnessNear,
    )
    else -> MobiGlasTabPose(
        focus = 0f,
        frameInset = MobiGlasFrameInsetFar,
        shiftDown = 2.dp,
        shiftOut = 1.dp,
        contentScale = 0.96f,
        contentAlpha = 0.85f,
        stiffness = MobiGlasStiffnessFar,
    )
}

// 配色：栏体面板 + 亮边 + 投影渐变把底栏与内容区明确分层
private val Accent = Color(0xFFFFFFFF)
private val IconIdle = Color(0xFF7A7A7A)
private val FrameFillIdle = Color(0x0A5A8CB0)
private val FrameLineIdle = Color(0x295A8CB0)
private val FrameFillSelected = Color(0x3878B4DC)
private val FrameLineSelected = Color(0x8094C4E0)
private val AccentLine = Color(0xFFFF9A3C)
private val HaloColor = Color(0x52A0DCFF)
private val PanelTop = Color(0xF20E1B28)
private val PanelBottom = Color(0xFA070E16)
private val EdgeLine = Color(0x4D94C4E0)
private val Scrim = Color(0x9E03070C)

// 尺寸与角度
private val MobiGlasBarHorizontalPadding = 12.dp
private val MobiGlasTabMaxWidth = 78.dp
private val MobiGlasTabHeight = 54.dp
private val MobiGlasRowHeight = 90.dp
private val MobiGlasRowPaddingTop = 16.dp
private val MobiGlasRowPaddingBottom = 10.dp
private val MobiGlasScrimHeight = 14.dp
private val MobiGlasIconSize = 24.dp
private val MobiGlasFrameRadius = 14.dp
private val MobiGlasAccentHalfWidth = 10.dp
private val MobiGlasAccentInset = 4.dp
private val MobiGlasHaloSize = 44.dp
private val MobiGlasFrameElevation = 8.dp
private val MobiGlasFrameLift = 12.dp
private const val MobiGlasBarTilt = 26f
private const val MobiGlasIdleTilt = 20f
private const val MobiGlasSelectedTilt = -14f
private const val MobiGlasIdleLift = -4f
private const val MobiGlasSelectedLift = -16f
private const val MobiGlasSelectedScale = 1.18f

// 阻尼：选中项留一点回弹，让位量临界阻尼不过冲
private const val MobiGlasFocusDamping = 0.82f
private const val MobiGlasYieldDamping = 1f

/**
 * mobiGlas 风格底部栏：整条后仰透视，模块之间保留固定间隔；
 * 选中模块抬起、放大并吃掉两侧间隔，其余模块下沉让位。
 * 纯 Compose，可被任意 Activity / Fragment 通过 ComposeView 使用。
 */
@Composable
fun MobiGlasBottomBar(
    items: List<MobiGlasItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    badgeIndices: Set<Int> = emptySet(),
    reduceMotion: Boolean = false,
    showTopScrim: Boolean = true,
) {
    val density = LocalDensity.current
    val activeIndex = if (items.isEmpty()) -1 else selectedIndex.coerceIn(0, items.lastIndex)
    // 面板自己延伸进系统导航栏：底栏下方不再露出页面的旧底色
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Surface(color = Color.Transparent, tonalElevation = 0.dp, modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showTopScrim) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(MobiGlasScrimHeight)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Scrim))),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(PanelTop, PanelBottom))),
            ) {
                // 面板顶边亮线：底栏与内容区的明确分界
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(EdgeLine),
                )
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val tabWidth = calculateMobiGlasTabWidth(maxWidth, items.size)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                            .height(MobiGlasRowHeight)
                            // 整条 bar 后仰透视，像低头看手腕上的手环 (顶边后退)
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(0.5f, 1f)
                                rotationX = MobiGlasBarTilt
                                cameraDistance = 9f * density.density
                            }
                            .padding(
                                start = MobiGlasBarHorizontalPadding,
                                end = MobiGlasBarHorizontalPadding,
                                top = MobiGlasRowPaddingTop,
                                bottom = MobiGlasRowPaddingBottom,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items.forEachIndexed { index, item ->
                            val delta = index - activeIndex
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                MobiGlasTab(
                                    item = item,
                                    selected = index == activeIndex,
                                    distance = if (delta < 0) -delta else delta,
                                    direction = delta.sign,
                                    showBadge = index in badgeIndices,
                                    tabWidth = tabWidth,
                                    reduceMotion = reduceMotion,
                                    onClick = { onSelect(index) },
                                )
                            }
                        }
                    }
                }
                if (bottomInset > 0.dp) {
                    Spacer(modifier = Modifier.fillMaxWidth().height(bottomInset))
                }
            }
        }
    }
}

@Composable
private fun MobiGlasTab(
    item: MobiGlasItem,
    selected: Boolean,
    distance: Int,
    direction: Int,
    showBadge: Boolean,
    tabWidth: Dp,
    reduceMotion: Boolean,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val pose = mobiGlasTabPose(distance)
    val stiffness = pose.stiffness

    val focus = animateMobiGlas(pose.focus, stiffness, MobiGlasFocusDamping, reduceMotion)
    val frameInset = animateMobiGlas(pose.frameInset.value, stiffness, MobiGlasYieldDamping, reduceMotion)
    val shiftDown = animateMobiGlas(pose.shiftDown.value, stiffness, MobiGlasYieldDamping, reduceMotion)
    val shiftOut = animateMobiGlas(
        pose.shiftOut.value * direction,
        stiffness,
        MobiGlasYieldDamping,
        reduceMotion,
    )
    val squeezeScale = animateMobiGlas(pose.contentScale, stiffness, MobiGlasYieldDamping, reduceMotion)
    val contentAlpha = animateMobiGlas(pose.contentAlpha, stiffness, MobiGlasYieldDamping, reduceMotion)

    val tilt = lerp(MobiGlasIdleTilt, MobiGlasSelectedTilt, focus)
    val lift = lerp(MobiGlasIdleLift, MobiGlasSelectedLift, focus)
    val scale = lerp(squeezeScale, MobiGlasSelectedScale, focus)
    val iconColor = lerpColor(IconIdle, Accent, focus)
    val frameWidth = (tabWidth - (frameInset * 2f).dp).coerceAtLeast(0.dp)

    Box(
        modifier = Modifier
            .width(tabWidth)
            .height(MobiGlasTabHeight)
            // 模块整体让位：相邻模块下沉并向远离选中项的一侧外推
            .graphicsLayer {
                translationX = shiftOut.dp.toPx()
                translationY = shiftDown.dp.toPx()
            }
            .selectable(
                selected = selected,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        MobiGlasTabFrame(
            width = frameWidth,
            height = MobiGlasTabHeight,
            lift = MobiGlasFrameLift * focus,
            fillColor = lerpColor(FrameFillIdle, FrameFillSelected, focus),
            strokeColor = lerpColor(FrameLineIdle, FrameLineSelected, focus),
            accentAlpha = focus,
            elevation = MobiGlasFrameElevation * focus,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    rotationX = tilt
                    translationY = lift.dp.toPx()
                    scaleX = scale
                    scaleY = scale
                    alpha = contentAlpha
                    cameraDistance = 4.5f * density.density
                },
        ) {
            Box(
                modifier = Modifier
                    .size(MobiGlasIconSize)
                    // 选中时的图标光晕：以图标为中心向外画，不参与布局、不裁剪
                    .drawBehind {
                        if (focus > 0f) {
                            val haloRadius = MobiGlasHaloSize.toPx() / 2f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(HaloColor, Color.Transparent),
                                    radius = haloRadius,
                                ),
                                radius = haloRadius,
                                alpha = focus,
                            )
                        }
                    },
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(MobiGlasIconSize),
                )
                if (showBadge) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 3.dp, y = (-3).dp)
                            .size(8.dp)
                            .background(Color(0xFFFF5B5B), CircleShape),
                    )
                }
            }
            Text(
                text = item.label,
                color = iconColor,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * 弹簧值：所有模块同一帧起步，靠刚度差形成"依次到位"的连锁让位。
 * 不用硬延迟，避免动画开始前的那一下停顿。Reduce Motion 开启时直接到位。
 */
@Composable
private fun animateMobiGlas(
    target: Float,
    stiffness: Float,
    dampingRatio: Float,
    reduceMotion: Boolean,
): Float {
    val animatable = remember { Animatable(target) }
    LaunchedEffect(target, stiffness, reduceMotion) {
        if (reduceMotion) {
            animatable.snapTo(target)
        } else {
            animatable.animateTo(target, spring(dampingRatio = dampingRatio, stiffness = stiffness))
        }
    }
    return animatable.value
}

/** 模块框：圆角矩形；选中时整体上抬、加投影，底部橙色指示线随 focus 淡入。 */
@Composable
private fun MobiGlasTabFrame(
    width: Dp,
    height: Dp,
    lift: Dp,
    fillColor: Color,
    strokeColor: Color,
    accentAlpha: Float,
    elevation: Dp,
) {
    Canvas(
        modifier = Modifier
            .width(width)
            .height(height)
            .graphicsLayer { translationY = -lift.toPx() }
            .shadow(elevation = elevation, shape = RoundedCornerShape(MobiGlasFrameRadius), clip = false),
    ) {
        val frameWidth = size.width
        val frameHeight = size.height
        val framePath = roundedFramePath(
            width = frameWidth,
            height = frameHeight,
            radius = MobiGlasFrameRadius.toPx(),
        )
        drawPath(path = framePath, color = fillColor)
        drawPath(path = framePath, color = strokeColor, style = Stroke(width = 1.dp.toPx()))

        if (accentAlpha > 0f) {
            val center = frameWidth / 2f
            val accentY = frameHeight - MobiGlasAccentInset.toPx()
            val accentHalf = MobiGlasAccentHalfWidth.toPx()
            drawLine(
                color = AccentLine.copy(alpha = AccentLine.alpha * accentAlpha),
                start = Offset(center - accentHalf, accentY),
                end = Offset(center + accentHalf, accentY),
                strokeWidth = 1.8.dp.toPx(),
            )
        }
    }
}

fun calculateMobiGlasTabWidth(
    maxWidth: Dp,
    itemCount: Int,
    horizontalPadding: Dp = MobiGlasBarHorizontalPadding,
    maxTabWidth: Dp = MobiGlasTabMaxWidth,
): Dp {
    if (itemCount <= 0) return 0.dp
    val available = maxWidth - (horizontalPadding * 2)
    return (available / itemCount).coerceAtMost(maxTabWidth).coerceAtLeast(0.dp)
}

private fun roundedFramePath(
    width: Float,
    height: Float,
    radius: Float,
): Path {
    val path = Path()
    val left = 0f
    val right = width
    val bottom = height
    // 顶边为平直线；「弹起」的空间感由整框上移动画体现
    val top = 0f

    path.moveTo(left + radius, top)
    path.lineTo(right - radius, top)
    path.quadraticTo(right, top, right, top + radius)
    path.lineTo(right, bottom - radius)
    path.quadraticTo(right, bottom, right - radius, bottom)
    path.lineTo(left + radius, bottom)
    path.quadraticTo(left, bottom, left, bottom - radius)
    path.lineTo(left, top + radius)
    path.quadraticTo(left, top, left + radius, top)
    path.close()
    return path
}

private fun lerpColor(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t,
)
