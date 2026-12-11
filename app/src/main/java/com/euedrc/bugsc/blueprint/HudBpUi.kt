package com.euedrc.bugsc.blueprint

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.euedrc.bugsc.R

/**
 * 蓝图 / 任务页改版共用的排版构件。
 *
 * 只负责把改版设计系统的「面、紧凑行、键值行、筹码」落成 View，
 * 不含任何业务逻辑；数据与行为仍由各自的 Fragment / Sheet 负责。
 */
internal object HudBpUi {

    fun selectableForeground(context: Context): Drawable? {
        val attributes = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        return try {
            attributes.getDrawable(0)
        } finally {
            attributes.recycle()
        }
    }

    fun text(
        context: Context,
        value: String,
        colorRes: Int,
        sizeSp: Float,
        bold: Boolean = false,
        mono: Boolean = false,
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(ContextCompat.getColor(context, colorRes))
        typeface = when {
            mono -> Typeface.MONOSPACE
            bold -> Typeface.DEFAULT_BOLD
            else -> Typeface.DEFAULT
        }
        includeFontPadding = false
    }

    fun divider(context: Context): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            context.hudDp(1),
        ).apply {
            topMargin = context.hudDp(10)
            bottomMargin = context.hudDp(10)
        }
        setBackgroundColor(ContextCompat.getColor(context, R.color.hud_line))
    }

    /** 列表行之间的细分隔线。 */
    fun rowDivider(context: Context): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            context.hudDp(1),
        )
        setBackgroundColor(ContextCompat.getColor(context, R.color.hud_line))
    }

    /** 分组卡片：标题行 + 内容容器（返回卡片与内容容器）。 */
    fun groupCard(context: Context, title: String, note: String? = null): Pair<LinearLayout, LinearLayout> {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.hud_tools_card_bg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = context.hudDp(12) }
        }
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.hudDp(14), context.hudDp(12), context.hudDp(14), context.hudDp(4))
        }
        head.addView(text(context, title, R.color.hud_text_1, 14f, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (!note.isNullOrBlank()) {
            head.addView(text(context, note, R.color.hud_text_3, 12f))
        }
        card.addView(head)
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addView(body)
        return card to body
    }

    /** 紧凑行：左侧图标 + 标题 + 右侧标签。 */
    fun miniRow(context: Context, iconRes: Int, title: String, tag: String? = null): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.hudDp(44)
            setPadding(context.hudDp(14), context.hudDp(6), context.hudDp(14), context.hudDp(6))
            if (iconRes != 0) {
                addView(ImageView(context).apply {
                    setImageResource(iconRes)
                    layoutParams = LinearLayout.LayoutParams(context.hudDp(16), context.hudDp(16))
                })
            }
            addView(text(context, title, R.color.hud_text_1, 14f).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = context.hudDp(10) }
            })
            if (!tag.isNullOrBlank()) {
                addView(text(context, tag, R.color.hud_text_3, 12f, mono = true).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = context.hudDp(10) }
                })
            }
        }

    /** 展开行：箭头 + 说明文字，点击后展开全部条目。 */
    fun moreRow(context: Context, label: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.hudDp(44)
            setPadding(context.hudDp(14), context.hudDp(6), context.hudDp(14), context.hudDp(6))
            foreground = selectableForeground(context)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            addView(ImageView(context).apply {
                setImageResource(R.drawable.hud_bp_ic_chevdown)
                layoutParams = LinearLayout.LayoutParams(context.hudDp(16), context.hudDp(16))
            })
            addView(text(context, label, R.color.sc_accent, 14f).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = context.hudDp(10) }
            })
        }

    /** 键值行：左侧键 + 右侧值，键在上、值右对齐；可选行间细分隔线。 */
    fun kvRow(
        context: Context,
        key: String,
        value: String,
        mono: Boolean = false,
        topDivider: Boolean = true,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        if (topDivider) {
            addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    context.hudDp(1),
                )
                setBackgroundColor(ContextCompat.getColor(context, R.color.hud_line))
            })
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(context.hudDp(14), context.hudDp(9), context.hudDp(14), context.hudDp(9))
            addView(text(context, key, R.color.hud_text_2, 13f).apply {
                layoutParams = LinearLayout.LayoutParams(
                    context.hudDp(96),
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            })
            addView(text(context, value, R.color.hud_text_1, 14f, bold = !mono, mono = mono).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                gravity = Gravity.END
            })
        })
    }

    /** 筹码：可选中的材料 / 分类项。 */
    fun chip(context: Context, label: String, selected: Boolean): TextView = text(
        context, label, if (selected) R.color.hud_cyan_2 else R.color.hud_text_1, 13f,
    ).apply {
        gravity = Gravity.CENTER
        minimumHeight = context.hudDp(30)
        setPadding(context.hudDp(12), 0, context.hudDp(12), 0)
        setBackgroundResource(if (selected) R.drawable.hud_bp_chip_on_bg else R.drawable.hud_ui_chip_bg)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            context.hudDp(30),
        ).apply { marginEnd = context.hudDp(8) }
    }
}

/** 改版页面专用的 dp 换算，避免与各页面已有的 Int.dp 成员重名。 */
internal fun Context.hudDp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
