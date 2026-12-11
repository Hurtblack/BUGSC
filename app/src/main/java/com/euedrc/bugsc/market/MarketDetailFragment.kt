package com.euedrc.bugsc.market

import com.euedrc.bugsc.ui.hudSpinnerAdapter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import android.graphics.Color
import androidx.navigation.fragment.findNavController
import com.euedrc.bugsc.ImageLoader
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.requireScmLogin
import com.euedrc.bugsc.market.transaction.AddressBranch
import com.euedrc.bugsc.market.transaction.AddressChoice
import com.euedrc.bugsc.market.transaction.AddressTree
import com.euedrc.bugsc.market.transaction.TransactionContractException
import com.euedrc.bugsc.market.transaction.TransactionDraft
import com.euedrc.bugsc.market.transaction.TransactionRules
import com.euedrc.bugsc.ui.ImagePreviewDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.math.BigDecimal
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*

class MarketDetailFragment : Fragment() {

    private val marketOrders get() = AppServices.marketOrders
    private val transactions get() = AppServices.transactions
    private var selectedLocationId: Long? = null
    private var selectedLocationName: String? = null

    /** 冻结预览：一次确认对应一次写入草稿。 */
    private var pendingDraft: TransactionDraft? = null
    private var pendingOrder: MarketOrder? = null

    private lateinit var confirmTitle: TextView
    private lateinit var confirmScrim: View
    private lateinit var confirmSheet: View
    private lateinit var confirmItem: TextView
    private lateinit var confirmPrice: TextView
    private lateinit var confirmQty: TextView
    private lateinit var confirmSeller: TextView
    private lateinit var confirmPlace: TextView
    private lateinit var confirmFee: TextView
    private lateinit var confirmTotal: TextView

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_market_detail, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        confirmTitle = view.findViewById(R.id.confirm_title)
        confirmScrim = view.findViewById(R.id.confirm_scrim)
        confirmSheet = view.findViewById(R.id.confirm_sheet)
        confirmItem = view.findViewById(R.id.confirm_item)
        confirmPrice = view.findViewById(R.id.confirm_price)
        confirmQty = view.findViewById(R.id.confirm_qty)
        confirmSeller = view.findViewById(R.id.confirm_seller)
        confirmPlace = view.findViewById(R.id.confirm_place)
        confirmFee = view.findViewById(R.id.confirm_fee)
        confirmTotal = view.findViewById(R.id.confirm_total)

        view.findViewById<View>(R.id.btn_back).setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("market_detail", "back")
            findNavController().popBackStack()
        }
        confirmScrim.setOnClickListener { dismissConfirm() }
        view.findViewById<Button>(R.id.btn_confirm_back).setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("market_detail", "cancel_confirm")
            dismissConfirm()
        }
        view.findViewById<Button>(R.id.btn_confirm_submit).setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("market_detail", "confirm_transaction")
            val order = pendingOrder
            val draft = pendingDraft
            // 确认只消费一次
            pendingOrder = null
            pendingDraft = null
            dismissConfirm()
            if (order == null || draft == null) return@setOnClickListener
            createTransaction(order, draft, view.findViewById(R.id.btn_go_market))
        }

        val orderNumber = arguments?.getString("orderNumber") ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val order = withContext(Dispatchers.IO) {
                runCatching { marketOrders.fetchDetail(orderNumber) }.getOrNull()
            }
            if (order == null) {
                Toast.makeText(context, "加载订单详情失败", Toast.LENGTH_SHORT).show()
                return@launch
            }
            bindOrder(view, order)
        }
    }

    private fun bindOrder(view: View, order: MarketOrder) {
        val ivItem = view.findViewById<ImageView>(R.id.iv_item)
        val tvItemName = view.findViewById<TextView>(R.id.tv_item_name)
        val tvOrderType = view.findViewById<TextView>(R.id.tv_order_type)
        val tvPrice = view.findViewById<TextView>(R.id.tv_price)
        val tvQuantity = view.findViewById<TextView>(R.id.tv_quantity)
        val ivAvatar = view.findViewById<ImageView>(R.id.iv_avatar)
        val tvNickname = view.findViewById<TextView>(R.id.tv_nickname)
        val tvUserStatus = view.findViewById<TextView>(R.id.tv_user_status)
        val dotUserStatus = view.findViewById<View>(R.id.dot_user_status)
        val tvPoint = view.findViewById<TextView>(R.id.tv_point)
        val tvLocation = view.findViewById<TextView>(R.id.tv_location)
        val tvTradeDays = view.findViewById<TextView>(R.id.tv_trade_days)
        val tvTradeTime = view.findViewById<TextView>(R.id.tv_trade_time)
        val containerItems = view.findViewById<LinearLayout>(R.id.container_items)
        val tvCreateTime = view.findViewById<TextView>(R.id.tv_create_time)
        val tvExpireTime = view.findViewById<TextView>(R.id.tv_expire_time)
        val tvRemark = view.findViewById<TextView>(R.id.tv_remark)
        val rowRemark = view.findViewById<View>(R.id.row_remark)
        val btnGoMarket = view.findViewById<Button>(R.id.btn_go_market)
        val actionBar = view.findViewById<View>(R.id.action_bar_container)

        tvItemName.text = order.itemName

        if (order.isSell) {
            tvOrderType.text = "出售"
            tvOrderType.setBackgroundResource(R.drawable.hud_ui_pill_cyan)
            tvOrderType.setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_cyan_2))
        } else {
            tvOrderType.text = "求购"
            tvOrderType.setBackgroundResource(R.drawable.hud_ui_pill_amber)
            tvOrderType.setTextColor(Color.parseColor("#FFFFB067"))
        }

        tvPrice.text = "¤${formatPrice(order.unitPrice)}"
        tvQuantity.text = "剩余数量：${order.remainingQuantity}"

        tvNickname.text = order.nickname
        val (statusText, statusColor, statusDot) = when (order.creatorStatus) {
            1 -> Triple("在线", R.color.sc_ok, R.drawable.hud_ui_dot_online)
            2 -> Triple("游戏中", R.color.sc_warn, R.drawable.hud_mkt_dot_busy)
            3 -> Triple("隐身", R.color.hud_text_2, R.drawable.hud_ui_dot_offline)
            else -> Triple("离线", R.color.hud_text_2, R.drawable.hud_ui_dot_offline)
        }
        tvUserStatus.text = statusText
        tvUserStatus.setTextColor(resources.getColor(statusColor, null))
        dotUserStatus.setBackgroundResource(statusDot)
        tvPoint.text = order.point.toString()

        if (order.locationUrl.isNotBlank()) {
            tvLocation.text = "交易地点 ${order.locationName} ↗"
            tvLocation.setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_cyan_2))
            tvLocation.isClickable = true
            tvLocation.setOnClickListener {
                AnalyticsTracker.get(requireContext()).trackFeatureClick("market_detail", "open_location")
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(order.locationUrl))) }
            }
        } else {
            tvLocation.text = "交易地点 ${order.locationName}"
            tvLocation.setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_text_2))
            tvLocation.isClickable = false
            tvLocation.setOnClickListener(null)
        }
        formatTradeDays(order.tradeTime)?.let {
            tvTradeDays.text = it
            (tvTradeDays.parent as? View)?.visibility = View.VISIBLE
        } ?: run {
            tvTradeDays.text = ""
            (tvTradeDays.parent as? View)?.visibility = View.GONE
        }
        tvTradeTime.text = "${order.tradeStartTime} - ${order.tradeEndTime}"

        bindItemDetails(containerItems, order)

        tvCreateTime.text = formatDate(order.createTime)
        tvExpireTime.text = formatDate(order.expireTime)

        if (order.remark.isNotBlank()) {
            tvRemark.text = order.remark
            rowRemark.visibility = View.VISIBLE
        }

        val btnContact = view.findViewById<Button>(R.id.btn_contact)
        val myId = if (AppServices.auth.isLoggedIn()) AppServices.auth.currentUserId() else 0L
        if (order.creatorId <= 0 || (myId != 0L && order.creatorId == myId)) {
            btnContact.visibility = View.GONE
            view.findViewById<View>(R.id.container_transaction_form).visibility = View.GONE
            btnGoMarket.visibility = View.GONE
            actionBar.visibility = View.GONE
        } else {
            btnContact.setOnClickListener {
                AnalyticsTracker.get(requireContext()).trackFeatureClick("market_detail", "contact")
                requireScmLogin {
                    findNavController().navigate(
                        R.id.ChatFragment,
                        androidx.core.os.bundleOf(
                            com.euedrc.bugsc.chat.ChatFragment.ARG_OTHER_ID to order.creatorId,
                            com.euedrc.bugsc.chat.ChatFragment.ARG_OTHER_NICK to order.nickname,
                        ),
                    )
                }
            }
            bindTransactionForm(view, order, btnGoMarket)
        }

        val itemImageUrl = order.thumbnailUrlHd.ifBlank { order.thumbnailUrl }
        loadImage(ivItem, itemImageUrl)
        bindImagePreview(ivItem, itemImageUrl)
        loadImage(ivAvatar, order.avatar)
    }

    private fun bindTransactionForm(view: View, order: MarketOrder, submit: Button) {
        val quantity = view.findViewById<EditText>(R.id.et_transaction_quantity)
        val shippingFee = view.findViewById<EditText>(R.id.et_shipping_fee)
        val total = view.findViewById<TextView>(R.id.tv_transaction_total)
        val hint = view.findViewById<TextView>(R.id.tv_trade_window_hint)
        val quantityLabel = view.findViewById<TextView>(R.id.tv_quantity_label)
        quantityLabel.text = "交易数量（最多 ${order.remainingQuantity} 个）"

        fun updateTotal() {
            val count = quantity.text.toString().toIntOrNull() ?: 0
            val amount = TransactionRules.total(BigDecimal.valueOf(order.unitPrice), count)
            total.text = NumberFormat.getNumberInstance(Locale.US).format(amount)
        }
        quantity.addTextChangedListener { updateTotal() }
        updateTotal()
        bindQuantityStepper(view, quantity, order.remainingQuantity)

        val open = currentTradeWindow(order)
        hint.text = when (open) {
            true -> "当前在交易时间内"
            false -> "当前不在创建者交易时间内，建议先联系交易者"
            null -> "建议先确认创建者交易时间后再提交"
        }
        hint.setTextColor(resources.getColor(if (open == true) R.color.sc_ok else R.color.sc_warn, null))

        loadAddressSpinners(view)
        submit.text = if (order.isSell) "创建购买交易" else "创建出售交易"
        submit.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("market_detail", "create_transaction")
            requireScmLogin {
                val validation = TransactionRules.validate(
                    quantityText = quantity.text.toString(),
                    maxQuantity = order.remainingQuantity,
                    locationId = selectedLocationId,
                    shippingFeeText = shippingFee.text.toString(),
                )
                quantity.error = validation.quantityError
                shippingFee.error = validation.shippingFeeError
                if (validation.locationError != null) {
                    view.findViewById<TextView>(R.id.tv_selected_location).apply {
                        text = validation.locationError
                        setTextColor(resources.getColor(R.color.sc_danger, null))
                    }
                }
                if (!validation.isValid) return@requireScmLogin
                val draft = TransactionDraft(
                    orderNumber = order.orderNumber,
                    number = validation.quantity!!,
                    locationId = selectedLocationId!!,
                    shippingFee = validation.shippingFee!!,
                )
                val amount = TransactionRules.total(BigDecimal.valueOf(order.unitPrice), draft.number)
                pendingOrder = order
                pendingDraft = draft
                showConfirm(order, draft, amount)
            }
        }
    }

    /** 数量步进：只改写输入框，校验与合计仍由原有监听器计算。 */
    private fun bindQuantityStepper(view: View, quantity: EditText, maxQuantity: Int) {
        val minus = view.findViewById<ImageView>(R.id.btn_qty_minus)
        val plus = view.findViewById<ImageView>(R.id.btn_qty_plus)
        fun step(delta: Int) {
            val current = quantity.text.toString().trim().toIntOrNull() ?: 0
            val next = (current + delta).coerceIn(1, maxQuantity)
            quantity.setText(next.toString())
            quantity.setSelection(quantity.text.length)
        }
        minus.setOnClickListener { step(-1) }
        plus.setOnClickListener { step(1) }
    }

    /** 冻结预览：展示已校验的数据，确认后才真正创建交易。 */
    private fun showConfirm(order: MarketOrder, draft: TransactionDraft, amount: BigDecimal) {
        val delivery = view?.findViewById<TextView>(R.id.tv_delivery_method)?.text?.toString().orEmpty()
        confirmTitle.text = if (order.isSell) "确认购买" else "确认出售"
        confirmItem.text = order.itemName
        confirmPrice.text = "¤${formatPrice(order.unitPrice)}"
        confirmQty.text = draft.number.toString()
        confirmSeller.text = "${order.nickname} · 信用分 ${order.point}"
        confirmPlace.text = listOfNotNull(
            selectedLocationName?.takeIf { it.isNotBlank() },
            delivery.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        confirmFee.text = "${draft.shippingFee.stripTrailingZeros().toPlainString()} UEC"
        confirmTotal.text = NumberFormat.getNumberInstance(Locale.US).format(amount)
        confirmScrim.visibility = View.VISIBLE
        confirmSheet.visibility = View.VISIBLE
    }

    private fun dismissConfirm() {
        pendingOrder = null
        pendingDraft = null
        if (view == null) return
        confirmScrim.visibility = View.GONE
        confirmSheet.visibility = View.GONE
    }

    private fun loadAddressSpinners(view: View) {
        val system = view.findViewById<Spinner>(R.id.spinner_system)
        val planet = view.findViewById<Spinner>(R.id.spinner_planet)
        val station = view.findViewById<Spinner>(R.id.spinner_station)
        val selected = view.findViewById<TextView>(R.id.tv_selected_location)
        selectedLocationId = null
        showLocationPrompt(selected, "请选择收货位置")
        bindSpinner(planet, "请先选择星系", emptyList()) {}
        bindSpinner(station, "请先选择星体", emptyList()) {}
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { AddressTree.build(transactions.addressList()) }
            }
            result.onFailure {
                selectedLocationId = null
                selected.text = "收货位置加载失败，点击重试"
                selected.setTextColor(resources.getColor(R.color.sc_danger, null))
                selected.setOnClickListener { loadAddressSpinners(view) }
            }.onSuccess { tree ->
                selected.setOnClickListener(null)
                bindSpinner(system, "请选择星系", tree.roots) { systemBranch ->
                    selectedLocationId = null
                    bindSpinner(station, "请先选择星体", emptyList()) {}
                    if (systemBranch.children.isEmpty()) {
                        selectedLocationId = systemBranch.node.id
                        showSelectedLocation(selected, systemBranch)
                    } else {
                        showLocationPrompt(selected, "请选择星体")
                    }
                    bindSpinner(planet, "请选择星体", systemBranch.children) { planetBranch ->
                        selectedLocationId = null
                        if (planetBranch.children.isEmpty()) {
                            selectedLocationId = planetBranch.node.id
                            showSelectedLocation(selected, planetBranch)
                        } else {
                            showLocationPrompt(selected, "请选择站点")
                        }
                        bindSpinner(station, "请选择站点", planetBranch.children) { stationBranch ->
                            selectedLocationId = stationBranch.node.id
                            showSelectedLocation(selected, stationBranch)
                        }
                    }
                }
            }
        }
    }

    private fun showLocationPrompt(selected: TextView, text: String) {
        selectedLocationName = null
        selected.text = text
        selected.setTextColor(resources.getColor(R.color.hud_text_3, null))
    }

    private fun showSelectedLocation(selected: TextView, branch: AddressBranch) {
        selectedLocationName = branch.node.name
        selected.text = branch.node.name
        selected.setTextColor(resources.getColor(R.color.sc_text, null))
    }

    private fun bindSpinner(
        spinner: Spinner,
        prompt: String,
        branches: List<AddressBranch>,
        onSelected: (AddressBranch) -> Unit,
    ) {
        val choices = AddressChoice.withPrompt(prompt, branches)
        spinner.adapter = hudSpinnerAdapter(
            requireContext(),
            choices.map { it.label },
        )
        spinner.isEnabled = branches.isNotEmpty()
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                choices.getOrNull(position)?.branch?.let(onSelected)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun createTransaction(order: MarketOrder, draft: TransactionDraft, submit: Button) {
        submit.isEnabled = false
        submit.text = "正在提交..."
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (transactions.checkOngoing(order.orderNumber)) {
                        val existing = transactions.page(1, orderNumber = order.orderNumber).items.firstOrNull()
                        ExistingTransaction(existing?.transactionNumber.orEmpty())
                    } else {
                        CreatedTransaction(transactions.create(draft).identifier)
                    }
                }
            }
            submit.isEnabled = true
            submit.text = if (order.isSell) "创建购买交易" else "创建出售交易"
            result.onFailure {
                if (it is TransactionContractException) {
                    showTransactionDialog(
                        title = "交易已提交",
                        message = it.message ?: "后台未返回交易编号，请前往“我的交易”查看",
                        transactionNumber = "",
                    )
                } else {
                    Toast.makeText(requireContext(), it.message ?: "创建交易失败", Toast.LENGTH_LONG).show()
                }
            }.onSuccess { outcome ->
                when (outcome) {
                    is ExistingTransaction -> showTransactionDialog(
                        title = "已有进行中的交易",
                        message = if (outcome.number.isBlank()) {
                            "该订单已有进行中的交易，无需重复创建。请前往“我的交易”查看"
                        } else {
                            "该订单已有进行中的交易，无需重复创建。\n交易编号：${outcome.number}"
                        },
                        transactionNumber = outcome.number,
                    )
                    is CreatedTransaction -> showTransactionDialog(
                        title = "交易创建成功",
                        message = "交易编号：${outcome.number}",
                        transactionNumber = outcome.number,
                    )
                }
            }
        }
    }

    private fun showTransactionDialog(title: String, message: String, transactionNumber: String) {
        val builder = MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton("留在当前页", null)
        if (transactionNumber.isNotBlank()) {
            builder.setPositiveButton("查看详情") { _, _ ->
                AnalyticsTracker.get(requireContext()).trackFeatureClick("market_detail", "open_transaction_detail")
                findNavController().navigate(
                    R.id.TransactionDetailFragment,
                    bundleOf("transactionNumber" to transactionNumber),
                )
            }
        } else {
            builder.setPositiveButton("我的交易") { _, _ ->
                AnalyticsTracker.get(requireContext()).trackFeatureClick("market_detail", "open_transactions")
                findNavController().navigate(R.id.TransactionListFragment)
            }
        }
        builder.show()
    }

    private fun currentTradeWindow(order: MarketOrder): Boolean? {
        val days = runCatching {
            val array = JSONArray(order.tradeTime)
            (0 until array.length()).map { array.optInt(it) == 1 }
        }.getOrNull() ?: return null
        return runCatching {
            val now = Calendar.getInstance(TimeZone.getTimeZone("GMT+08:00"))
            val dayIndex = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7
            com.euedrc.bugsc.market.transaction.TradeWindow.isOpen(
                days,
                order.tradeStartTime,
                order.tradeEndTime,
                dayIndex,
                now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
            )
        }.getOrNull()
    }

    private fun loadImage(iv: ImageView, url: String) {
        if (url.isBlank()) return
        ImageLoader.load(this, iv, url)
    }

    private fun bindImagePreview(iv: ImageView, url: String) {
        if (url.isBlank()) {
            iv.isClickable = false
            iv.setOnClickListener(null)
            return
        }
        iv.isClickable = true
        iv.isFocusable = true
        iv.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("market_detail", "preview_image")
            ImagePreviewDialog.show(this, listOf(url))
        }
    }

    private fun bindItemDetails(container: LinearLayout, order: MarketOrder) {
        if (order.itemDetails.isEmpty()) return
        container.removeAllViews()
        container.addView(TextView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setPadding(14.dp, 12.dp, 14.dp, 4.dp)
            text = if (order.itemDetails.size == 1) "商品详情" else "包含商品（${order.itemDetails.size}）"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_text_1))
        })
        order.itemDetails.forEach { item ->
            val row = LinearLayout(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                orientation = LinearLayout.VERTICAL
                setPadding(14.dp, 8.dp, 14.dp, 8.dp)
            }
            val titleRow = LinearLayout(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            titleRow.addView(TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = item.itemName
                textSize = 13f
                setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_text_2))
            })
            item.quality?.let { quality ->
                titleRow.addView(TextView(requireContext()).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                    text = "品质 $quality"
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_text_3))
                })
            }
            row.addView(titleRow)

            val amountRow = LinearLayout(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            amountRow.addView(TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                text = "×${item.quantity}  ¤${formatPrice(item.unitPrice)}"
                textSize = 13f
                typeface = Typeface.MONOSPACE
                setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_text_1))
            })
            amountRow.addView(TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                text = " aUEC"
                textSize = 11f
                setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_text_3))
            })
            row.addView(amountRow)

            container.addView(row)
        }
        container.visibility = View.VISIBLE
    }

    // tradeTime 形如 "[1, 1, 1, 1, 1, 1, 1]"，下标 0-6 对应周一到周日
    private fun formatTradeDays(tradeTime: String): String? {
        val flags = runCatching {
            org.json.JSONArray(tradeTime).let { arr -> (0 until arr.length()).map { arr.getInt(it) == 1 } }
        }.getOrNull() ?: return null
        if (flags.size != 7) return null
        if (flags.all { it }) return "每天"
        val names = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        val days = names.filterIndexed { i, _ -> flags[i] }
        return if (days.isEmpty()) null else days.joinToString("、")
    }

    private fun formatDate(millis: Long): String =
        if (millis <= 0) "—"
        else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

    private fun formatPrice(price: Double): String =
        NumberFormat.getNumberInstance(Locale.US).format(price.toLong())

    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    private sealed interface CreateOutcome
    private data class CreatedTransaction(val number: String) : CreateOutcome
    private data class ExistingTransaction(val number: String) : CreateOutcome
}
