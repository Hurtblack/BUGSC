package com.euedrc.bugsc

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.euedrc.bugsc.data.OnlineCatalogCard

object OnlineCatalogCardView {
    fun create(context: Context, card: OnlineCatalogCard): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.card_bg)
        setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = context.dp(8) }
        addView(text(context, "线上 · ${card.title}", "#21d4ff", 15f, bold = true))
        card.subtitle?.takeIf(String::isNotBlank)?.let { addView(text(context, it, "#7c95a8", 11f, 5)) }
        card.body.takeIf(String::isNotBlank)?.let { addView(text(context, it, "#d8eaf2", 12f, 7)) }
        addView(text(context, card.id, "#4a6377", 9f, 7, monospace = true))
    }

    private fun text(
        context: Context,
        value: String,
        color: String,
        size: Float,
        top: Int = 0,
        bold: Boolean = false,
        monospace: Boolean = false,
    ) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(Color.parseColor(color))
        typeface = when {
            bold -> Typeface.DEFAULT_BOLD
            monospace -> Typeface.MONOSPACE
            else -> Typeface.DEFAULT
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = context.dp(top) }
    }

    private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
