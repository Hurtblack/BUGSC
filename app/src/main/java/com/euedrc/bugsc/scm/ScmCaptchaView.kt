package com.euedrc.bugsc.scm

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.euedrc.bugsc.data.AppCaptchaPrompt
import com.euedrc.bugsc.data.AppCaptchaPoint
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.diagnostics.DiagnosticLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Text-click captcha view. Public builds keep only the UI shell; backend-specific
 * verification generation and checking live in private AuthDataSource implementations.
 */
class ScmCaptchaView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    /** 集齐点击后回调最终的 captchaVerification。 */
    var onVerified: ((String) -> Unit)? = null
    /** 用户点击「换一张」时回调，由外部重新取图。 */
    var onRequestRefresh: (() -> Unit)? = null

    private val prompt: TextView
    private val image: CaptchaImageView
    private val hint: TextView

    private var challenge: AppCaptchaPrompt? = null
    private val points = mutableListOf<CaptchaCoord.Point>()
    private var wordsPrompt: String = ""

    init {
        orientation = VERTICAL
        val pad = dp(8)
        setPadding(pad, pad, pad, pad)

        prompt = TextView(context).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#d8eaf2"))
            typeface = Typeface.DEFAULT_BOLD
            text = "加载验证码中…"
        }
        addView(prompt)

        image = CaptchaImageView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(160)).apply {
                topMargin = dp(6)
            }
            setBackgroundColor(Color.parseColor("#0a1420"))
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            onTap = { vx, vy -> handleTap(vx, vy) }
        }
        addView(image)

        hint = TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            }
            textSize = 12f
            setTextColor(Color.parseColor("#21d4ff"))
            gravity = Gravity.END
            text = "看不清？换一张"
            setOnClickListener {
                showLoading()
                onRequestRefresh?.invoke()
            }
        }
        addView(hint)
    }

    fun showLoading() {
        challenge = null
        points.clear()
        image.clearMarks()
        image.setImageDrawable(null)
        prompt.text = "加载验证码中…"
    }

    fun showError(message: String) {
        // 验证挑战在提交后即被消费。失败时停在错误态，等待用户明确换图，
        // 不能继续使用旧挑战，也不能自动刷新后诱导用户无限点选。
        challenge = null
        prompt.text = message
    }

    /** 当前验证码流程已经完成；保留图片作为结果反馈，但不再接受重复点击。 */
    fun showCompleted(message: String) {
        challenge = null
        prompt.text = message
    }

    fun setChallenge(challenge: AppCaptchaPrompt) {
        this.challenge = challenge
        points.clear()
        image.clearMarks()
        wordsPrompt = if (challenge.wordList.isEmpty()) {
            "请点击验证码"
        } else {
            "请依次点击：" + challenge.wordList.joinToString("、")
        }
        prompt.text = wordsPrompt
        val raw = challenge.originalImageBase64.substringAfter("base64,", challenge.originalImageBase64)
        val bytes = runCatching { Base64.decode(raw, Base64.DEFAULT) }.getOrNull()
        val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        if (bmp != null) image.setImageBitmap(bmp) else prompt.text = "验证码图片解析失败"
    }

    private fun handleTap(viewX: Float, viewY: Float) {
        val ch = challenge ?: return
        if (points.size >= ch.wordList.size) return
        // 触摸点在原图坐标系
        val p = CaptchaCoord.toOriginal(viewX, viewY, image.width, image.height)
        points.add(p)
        image.addMark(viewX, viewY, points.size)

        // 保留提示词，进度附在后面；只有换验证码（setChallenge）时才重置。
        prompt.text = "$wordsPrompt（已点 ${points.size}/${ch.wordList.size}）"
        if (points.size == ch.wordList.size) {
            verifyWithDataSource(ch)
        }
    }

    private fun verifyWithDataSource(challenge: AppCaptchaPrompt) {
        val owner = findViewTreeLifecycleOwner()
        if (owner == null) {
            showError("验证码页面状态异常，请换一张重试")
            return
        }
        val selected = points.map { AppCaptchaPoint(it.x, it.y) }
        prompt.text = "校验中…"
        DiagnosticLog.event("scm_captcha", "verify", "started", mapOf("point_count" to selected.size.toString()))
        owner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    AppServices.auth.verifyCaptcha(challenge.challengeId, selected)
                }
            }
            val verification = result.getOrNull()
            when {
                !verification.isNullOrBlank() -> {
                    DiagnosticLog.event("scm_captcha", "verify", "success")
                    prompt.text = "验证通过"
                    onVerified?.invoke(verification)
                }
                // 校验请求本身失败（如服务端「系统异常」重试仍不可用）：显示真实错误，
                // 不自动换图，避免用户陷入「点完就换、永远点不完」的循环。用户可手动「换一张」。
                result.isFailure -> {
                    DiagnosticLog.event(
                        "scm_captcha",
                        "verify",
                        "failed",
                        mapOf("error" to (result.exceptionOrNull()?.javaClass?.simpleName ?: "Unknown")),
                    )
                    showError(result.exceptionOrNull()?.message ?: "验证码服务暂时不可用，请稍后重试")
                }
                // 拿到明确的「点错」结果：停住并等待用户主动换图。
                // 自动换图会让用户进入“点完立即换一张”的无限循环，也掩盖坐标或后端问题。
                else -> {
                    DiagnosticLog.event("scm_captcha", "verify", "rejected")
                    showError("验证未通过，请点击“换一张”后重试")
                }
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** 内部图片视图：在点击处画序号标记。 */
    private class CaptchaImageView @JvmOverloads constructor(
        context: Context,
        attrs: AttributeSet? = null,
    ) : AppCompatImageView(context, attrs) {

        var onTap: ((Float, Float) -> Unit)? = null
        private val marks = mutableListOf<Pair<Float, Float>>()

        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#cc21d4ff")
            style = Paint.Style.FILL
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0a1420")
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }

        fun addMark(x: Float, y: Float, index: Int) {
            marks.add(x to y)
            invalidate()
        }

        fun clearMarks() {
            marks.clear()
            invalidate()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_DOWN) {
                performClick()
                onTap?.invoke(event.x, event.y)
                return true
            }
            return super.onTouchEvent(event)
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val radius = 22f
            textPaint.textSize = 26f
            marks.forEachIndexed { i, (x, y) ->
                canvas.drawCircle(x, y, radius, circlePaint)
                canvas.drawText((i + 1).toString(), x, y + 9f, textPaint)
            }
        }
    }
}
