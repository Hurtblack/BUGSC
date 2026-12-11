package com.euedrc.bugsc.scm

import com.euedrc.bugsc.R
import android.content.Context
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView

/** 只保存最近使用的 SCM 邮箱；密码和验证码不做持久化。 */
object ScmEmailStore {
    private const val PREFS = "scm_account_input"
    private const val KEY_EMAIL = "email"
    private const val KEY_HISTORY = "email_history"
    private const val MAX_HISTORY = 5

    fun load(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_EMAIL, "")
            .orEmpty()

    fun loadAll(context: Context): List<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getString(KEY_EMAIL, "").orEmpty()
        val history = prefs.getString(KEY_HISTORY, "").orEmpty().lineSequence()
        return sequenceOf(last).plus(history)
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .take(MAX_HISTORY)
            .toList()
    }

    fun bind(context: Context, view: AutoCompleteTextView) {
        val history = loadAll(context)
        view.setAdapter(ArrayAdapter(context, R.layout.hud_option_row, history))
        view.threshold = 0
        view.setText(history.firstOrNull().orEmpty(), false)
        view.setOnClickListener { if (history.isNotEmpty()) view.showDropDown() }
        view.setOnFocusChangeListener { _, focused ->
            if (focused && history.isNotEmpty()) view.showDropDown()
        }
    }

    fun save(context: Context, email: String) {
        val normalized = email.trim()
        if (normalized.isEmpty()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val history = sequenceOf(normalized).plus(loadAll(context).asSequence())
            .distinct()
            .take(MAX_HISTORY)
            .joinToString("\n")
        prefs
            .edit()
            .putString(KEY_EMAIL, normalized)
            .putString(KEY_HISTORY, history)
            .apply()
    }
}
