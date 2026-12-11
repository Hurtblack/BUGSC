package com.euedrc.bugsc.ui

import android.content.Context
import android.widget.ArrayAdapter
import com.euedrc.bugsc.R

/** The field stays on one line. The menu gives each full label its own touch target. */
internal fun <T> hudSpinnerAdapter(context: Context, items: List<T>) =
    ArrayAdapter(context, R.layout.hud_spinner_value, items).apply {
        setDropDownViewResource(R.layout.hud_choice_single)
    }
