package com.euedrc.bugsc.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import androidx.core.widget.NestedScrollView
import com.euedrc.bugsc.R
import kotlin.math.roundToInt

internal fun hudDialogForm(content: View): View =
    (LayoutInflater.from(content.context).inflate(R.layout.hud_dialog_form, null) as NestedScrollView)
        .apply { addView(content) }

internal fun <T : EditText> T.hudDialogField(): T = apply {
    val density = resources.displayMetrics.density
    val side = (12 * density).roundToInt()
    val vertical = (8 * density).roundToInt()
    minHeight = (48 * density).roundToInt()
    backgroundTintList = null
    setBackgroundResource(R.drawable.hud_dialog_field)
    setPadding(side, vertical, side, vertical)
    setTextColor(context.getColor(R.color.hud_text_1))
    setHintTextColor(context.getColor(R.color.hud_text_2))
    textSize = 15f
}
