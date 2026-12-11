package com.euedrc.bugsc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.roundToInt

/**
 * 主入口首页背景：深空底 + 顶边青/琥珀辉光 + 36dp 网格（向下淡出）+ 顶部星球地平线（向下淡出）。
 * 四个主入口首页（工具 / 资讯 / 查询 / 个人信息）与已改版的详情页共用；其余页面仍用 hud_screen_bg。
 */
class HudSpaceBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        alpha = (0.95f * 255f).roundToInt()
    }
    private val planetRect = RectF()
    private val planet: Bitmap? = runCatching {
        BitmapFactory.decodeResource(resources, R.drawable.bg_planet_horizon)
    }.getOrNull()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFF0C1C2B.toInt(), 0xFF08111B.toInt(), 0xFF05090F.toInt()),
            floatArrayOf(0f, 0.38f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, fillPaint)

        drawOvalGlow(canvas, w * 0.5f, 0f, w * 1.3f, h * 0.42f, CYAN, 0.14f, 0.64f)
        drawOvalGlow(canvas, w, 0f, w * 0.7f, h * 0.30f, AMBER, 0.085f, 0.72f)

        drawGrid(canvas, w, h)
        drawPlanet(canvas, w)
    }

    private fun drawOvalGlow(
        canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float,
        color: Int, alpha: Float, fadeAt: Float,
    ) {
        if (rx <= 0f || ry <= 0f) return
        fillPaint.shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(withAlpha(color, alpha), withAlpha(color, 0f)),
            floatArrayOf(0f, fadeAt),
            Shader.TileMode.CLAMP,
        )
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(rx, ry)
        canvas.drawCircle(0f, 0f, 1f, fillPaint)
        canvas.restore()
    }

    private fun drawGrid(canvas: Canvas, w: Float, h: Float) {
        val step = 36f * density
        val fadeEnd = h * 0.64f
        if (step <= 0f || fadeEnd <= 0f) return
        linePaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                withAlpha(CYAN, GRID_ALPHA * 0.8f),
                withAlpha(CYAN, GRID_ALPHA * 0.18f),
                withAlpha(CYAN, 0f),
            ),
            floatArrayOf(0f, 0.4f, 0.64f),
            Shader.TileMode.CLAMP,
        )
        var x = 0f
        while (x <= w) {
            canvas.drawLine(x, 0f, x, fadeEnd, linePaint)
            x += step
        }
        var y = 0f
        while (y <= fadeEnd) {
            canvas.drawLine(0f, y, w, y, linePaint)
            y += step
        }
    }

    private fun drawPlanet(canvas: Canvas, w: Float) {
        val bitmap = planet ?: return
        val bandHeight = 300f * density
        if (bandHeight <= 0f) return
        val imageWidth = w * 2.1f
        val imageHeight = imageWidth * bitmap.height / bitmap.width
        val left = (w - imageWidth) * 0.7f
        planetRect.set(left, 0f, left + imageWidth, imageHeight)
        canvas.saveLayer(0f, 0f, w, bandHeight, null)
        canvas.drawBitmap(bitmap, null, planetRect, imagePaint)
        maskPaint.shader = LinearGradient(
            0f, 0f, 0f, bandHeight,
            intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0x00000000),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, bandHeight, maskPaint)
        canvas.restore()
    }

    private fun withAlpha(color: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    private companion object {
        const val CYAN = 0xFF21D4FF.toInt()
        const val AMBER = 0xFFFF9A3C.toInt()
        const val GRID_ALPHA = 0.036f
    }
}
