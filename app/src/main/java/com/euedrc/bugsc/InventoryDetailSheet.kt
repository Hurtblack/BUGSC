package com.euedrc.bugsc

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class InventoryDetailActions(
    val onReclaim: () -> Unit,
    val onGift: () -> Unit,
    val onCancelGift: () -> Unit,
    val onUpgrade: () -> Unit,
    val onBuyBack: () -> Unit,
    val onLog: () -> Unit,
    val onOfficial: () -> Unit,
)

/** Bottom-sheet detail with source facts, value metrics and a bottom action bar. */
internal object InventoryDetailSheet {

    fun show(fragment: Fragment, row: InventoryRow, actions: InventoryDetailActions): BottomSheetDialog {
        val context = fragment.requireContext()
        val density = context.resources.displayMetrics.density
        val dp: (Int) -> Int = { value -> (value * density).toInt() }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.hud_ui_sheet_bg)
            clipToOutline = true
        }

        val scroll = NestedScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        scroll.addView(content)

        val image = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(180))
            setBackgroundColor(Color.parseColor("#0a1420"))
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = row.display.title
        }
        content.addView(image)
        ImageLoader.load(
            fragment,
            image,
            row.display.imageUrl,
            mapOf("Referer" to "https://robertsspaceindustries.com/"),
            context.resources.displayMetrics.widthPixels,
            dp(180),
        )

        content.addView(text(context, row.display.title, 18f, "#f2fbff", bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
        })
        if (row.display.subtitle.isNotBlank()) {
            content.addView(text(context, row.display.subtitle, 12f, "#8fb3c4").apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(2)
                }
            })
        }
        content.addView(text(
            context,
            listOf(row.display.status.ifBlank { "未知状态" }, "ID ${row.item.id}").joinToString(" · "),
            12f,
            "#7c95a8",
        ).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            }
        })

        content.addView(metricRow(context, dp, listOf(
            "可融($)" to if (row.item.priceAvailable) InventoryListModel.money(row.item.priceCents.toLong()) else "--",
            "当前($)" to (row.currentValueCents?.let(InventoryListModel::money) ?: "--"),
            "节约($)" to (row.savingCents?.let(InventoryListModel::money) ?: "--"),
        )))

        row.ccu?.let { ccu ->
            content.addView(panel(context, dp, "CCU 价格分析").apply {
                addView(text(
                    context,
                    "${ccu.fromShipName}（${money(ccu.fromShipPriceCents)}） → ${ccu.toShipName}（${money(ccu.toShipPriceCents)}）",
                    13f,
                    "#f2fbff",
                ))
                addView(text(context, "标准差价 ${money(ccu.standardUpgradeValueCents)}", 12f, "#7c95a8").apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(4)
                    }
                })
            })
        }

        content.addView(panel(context, dp, "基本信息").apply {
            if (row.item.name != row.display.title) addView(line(context, dp, "官网名称", row.item.name))
            addView(line(context, dp, "状态", row.display.status.ifBlank { "-" }))
            addView(line(context, dp, "创建时间", row.item.date.ifBlank { "-" }))
            if (row.item.insurance.isNotBlank()) addView(line(context, dp, "保险", row.display.insurance))
            if (row.display.detail.isNotBlank()) addView(line(context, dp, "包含", row.display.detail.removePrefix("包含：")))
            if (row.item.upgradeData.isNotBlank()) addView(line(context, dp, "升级数据", "已识别 CCU 数据"))
        })

        if (row.display.children.isNotEmpty()) {
            content.addView(panel(context, dp, "子物品 · ${row.display.children.size} 项").apply {
                row.display.children.forEach { child ->
                    val subtitle = listOf(child.kind, child.subtitle).filter { it.isNotBlank() }.joinToString(" · ")
                    addView(line(context, dp, child.title, subtitle.ifBlank { "详情项" }))
                }
            })
        }

        root.addView(scroll)
        val dialog = BottomSheetDialog(context)
        root.addView(actionBar(context, dp, row, actions, dialog::dismiss))
        dialog.setContentView(root)
        dialog.show()
        return dialog
    }

    private fun actionBar(
        context: android.content.Context,
        dp: (Int) -> Int,
        row: InventoryRow,
        actions: InventoryDetailActions,
        dismiss: () -> Unit,
    ): View {
        val item = row.item
        val cancelGiftAllowed = item.status.contains("gift", ignoreCase = true) &&
            !item.status.contains("giftable", ignoreCase = true)
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(context.getColor(R.color.sc_panel))
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(chip(context, dp, "回收", item.canReclaim, actions.onReclaim))
        bar.addView(chip(context, dp, "礼物", item.canGift, actions.onGift))
        bar.addView(chip(context, dp, "撤回", cancelGiftAllowed, actions.onCancelGift))
        bar.addView(chip(context, dp, "升级", true, actions.onUpgrade))
        bar.addView(chip(context, dp, "回购", true) {
            dismiss()
            actions.onBuyBack()
        })
        bar.addView(chip(context, dp, "日志", true, actions.onLog))
        bar.addView(chip(context, dp, "官网", true, actions.onOfficial))
        scroll.addView(bar)
        return scroll
    }

    private fun chip(
        context: android.content.Context,
        dp: (Int) -> Int,
        label: String,
        enabled: Boolean,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(context.getColor(if (enabled) R.color.hud_text_1 else R.color.hud_text_3))
        setBackgroundResource(R.drawable.hud_ui_btn_secondary)
        minHeight = dp(48)
        isFocusable = enabled
        setPadding(dp(14), dp(8), dp(14), dp(8))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(6)
        }
        isEnabled = enabled
        setOnClickListener { if (enabled) onClick() }
    }

    private fun metricRow(
        context: android.content.Context,
        dp: (Int) -> Int,
        metrics: List<Pair<String, String>>,
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
        }
        metrics.forEach { (label, value) ->
            row.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(8).toFloat()
                    setColor(Color.parseColor("#102234"))
                    setStroke(dp(1), Color.parseColor("#203a4a"))
                }
                setPadding(dp(8), dp(8), dp(8), dp(8))
                addView(text(context, label, 11f, "#7c95a8"))
                addView(text(context, value, 15f, "#21d4ff", bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(2)
                    }
                })
            })
        }
        return row
    }

    private fun panel(context: android.content.Context, dp: (Int) -> Int, title: String): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#0b1724"))
                setStroke(dp(1), Color.parseColor("#1e3545"))
            }
            setPadding(dp(10), dp(10), dp(10), dp(10))
            addView(text(context, title, 13f, "#21d4ff", bold = true))
        }

    private fun line(context: android.content.Context, dp: (Int) -> Int, label: String, value: String): TextView =
        text(context, "$label：$value", 13f, "#d8eaf2").apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            }
        }

    private fun text(
        context: android.content.Context,
        value: String,
        size: Float,
        color: String,
        bold: Boolean = false,
    ): TextView = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(Color.parseColor(color))
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun money(cents: Int): String =
        if (cents > 0) InventoryListModel.money(cents.toLong()) else "--"
}

/** Local record of hangar operations; never contains credentials or recipient addresses. */
internal object InventoryLogSheet {

    fun show(fragment: Fragment, entries: List<InventoryLogEntry>, onClear: () -> Unit): BottomSheetDialog {
        val context = fragment.requireContext()
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()
        val format = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.hud_ui_sheet_bg)
            clipToOutline = true
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        root.addView(TextView(context).apply {
            text = "本机操作记录"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#f2fbff"))
        })
        root.addView(TextView(context).apply {
            text = "仅记录动作、物品、结果与时间，不含密码、邮箱或登录凭据。"
            textSize = 12f
            setTextColor(Color.parseColor("#7c95a8"))
            setPadding(0, dp(4), 0, dp(8))
        })

        val scroll = NestedScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, if (entries.isEmpty()) dp(64) else dp(320))
        }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (entries.isEmpty()) {
            list.addView(TextView(context).apply {
                text = "暂无记录"
                textSize = 13f
                setTextColor(Color.parseColor("#7c95a8"))
            })
        } else {
            entries.forEach { entry ->
                list.addView(TextView(context).apply {
                    text = "${format.format(Date(entry.timeMillis))} · ${entry.action} · ${entry.itemName}\n${entry.outcome}"
                    textSize = 12f
                    setTextColor(Color.parseColor("#d8eaf2"))
                    setPadding(0, dp(6), 0, dp(6))
                })
            }
        }
        scroll.addView(list)
        root.addView(scroll)

        val dialog = BottomSheetDialog(context)
        val clear = TextView(context).apply {
            text = "清空记录"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#ff5a66"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener {
                onClear()
                dialog.dismiss()
            }
        }
        root.addView(clear)

        dialog.setContentView(root)
        dialog.show()
        return dialog
    }
}
