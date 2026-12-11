package com.euedrc.bugsc.client

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.euedrc.bugsc.ui.Mobi
import org.jetbrains.compose.resources.painterResource
import scmobiglas.composeapp.generated.resources.Res
import scmobiglas.composeapp.generated.resources.bg_planet_horizon

private const val PlanetWidthScale = 2.1f
private const val PlanetHeightToWidth = 512f / 1536f

/**
 * 页面背景：深空底 + 顶边青/琥珀辉光 + 36dp 网格（向下淡出）+ 可选顶部星球地平线（向下淡出）。
 * 与 Android 端 HudSpaceBackdropView 同一套参数。
 *
 * @param ambient 是否叠加星球地平线（工具页用顶部对齐，个人信息页用低位）
 * @param ambientLow 低位模式：整体上移 18dp、带高 330dp
 */
@Composable
fun MobiBackdrop(
    modifier: Modifier = Modifier,
    ambient: Boolean = false,
    ambientLow: Boolean = false,
) {
    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color(0xFF0C1C2B),
                    0.38f to Color(0xFF08111B),
                    1f to Color(0xFF05090F),
                )
            ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // 顶边青色辉光：椭圆 130% × 42%，中心在顶边中点，64% 处淡到 0
            drawOvalGlow(centerX = w * 0.5f, centerY = 0f, rx = w * 1.3f, ry = h * 0.42f,
                color = Mobi.Cyan, alpha = 0.14f, fadeAt = 0.64f)
            // 右上琥珀辉光：椭圆 70% × 30%，中心在右上角，72% 处淡到 0
            drawOvalGlow(centerX = w, centerY = 0f, rx = w * 0.7f, ry = h * 0.30f,
                color = Mobi.Amber, alpha = 0.085f, fadeAt = 0.72f)

            // 网格：36dp 一格，线色青 3.6%，向下 64% 处淡到 0
            val step = 36.dp.toPx()
            val fadeEnd = h * 0.64f
            if (step > 0f && fadeEnd > 0f) {
                val line = Brush.verticalGradient(
                    0f to Mobi.Cyan.copy(alpha = 0.036f * 0.8f),
                    0.4f to Mobi.Cyan.copy(alpha = 0.036f * 0.18f),
                    0.64f to Mobi.Cyan.copy(alpha = 0f),
                    startY = 0f,
                    endY = h,
                )
                val stroke = 1.dp.toPx()
                var x = 0f
                while (x <= w) {
                    drawLine(line, Offset(x, 0f), Offset(x, fadeEnd), strokeWidth = stroke)
                    x += step
                }
                var y = 0f
                while (y <= fadeEnd) {
                    drawLine(line, Offset(0f, y), Offset(w, y), strokeWidth = stroke)
                    y += step
                }
            }
        }

        if (ambient || ambientLow) {
            val bandHeight = if (ambientLow) 330.dp else 300.dp
            val topOffset = if (ambientLow) (-18).dp else 0.dp
            val position = if (ambientLow) 0.78f else 0.7f
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .height(bandHeight)
                    .offset(y = topOffset)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // Shorter artwork on narrow phones must fade before its bottom edge.
                        val fadeEnd = if (isIosClient) minOf(size.height, size.width * PlanetWidthScale * PlanetHeightToWidth) else size.height
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Black,
                                0.52f to Color.Black,
                                1f to Color.Transparent,
                                startY = 0f,
                                endY = fadeEnd,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                val containerWidth = maxWidth
                val imageWidth = containerWidth * PlanetWidthScale
                val imageHeight = imageWidth * PlanetHeightToWidth
                Image(
                    painter = painterResource(Res.drawable.bg_planet_horizon),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        // The iPhone viewport crops the enlarged artwork after positioning it.
                        .then(if (isIosClient) Modifier.wrapContentSize(Alignment.TopStart, unbounded = true) else Modifier)
                        .offset(x = (containerWidth - imageWidth) * position)
                        .width(imageWidth)
                        .height(imageHeight)
                        .graphicsLayer { alpha = 0.95f },
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawOvalGlow(
    centerX: Float,
    centerY: Float,
    rx: Float,
    ry: Float,
    color: Color,
    alpha: Float,
    fadeAt: Float,
) {
    if (rx <= 0f || ry <= 0f) return
    val brush = Brush.radialGradient(
        colors = listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)),
        center = Offset.Zero,
        radius = 1f,
    )
    drawContext.canvas.save()
    drawContext.canvas.translate(centerX, centerY)
    drawContext.canvas.scale(rx, ry)
    drawCircle(brush = brush, radius = 1f, center = Offset.Zero)
    drawContext.canvas.restore()
}
