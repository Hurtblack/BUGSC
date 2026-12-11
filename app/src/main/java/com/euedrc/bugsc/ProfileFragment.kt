package com.euedrc.bugsc

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.core.content.FileProvider
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.chat.ChatUnreadStore
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.AppUserProfile
import com.euedrc.bugsc.databinding.FragmentProfileBinding
import com.euedrc.bugsc.diagnostics.DiagnosticLog
import com.euedrc.bugsc.scm.ScmPasswordFragment
import androidx.core.view.isVisible
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 底部栏「个人信息」落地页：RSI 账号卡 + SCM 账号卡 + 关于卡。 */
class ProfileFragment : Fragment() {

    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!
    private val auth get() = AppServices.auth

    private var rsiJob: Job? = null
    private val inventoryPrefs get() = requireContext().getSharedPreferences(RsiCookieStore.PREFS, Context.MODE_PRIVATE)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        fun showScmDetails(expanded: Boolean) {
            binding.containerScmDetailRows.isVisible = expanded
            binding.tvScmDetailToggle.text = if (expanded) "收起" else "展开"
        }
        fun showLegal(expanded: Boolean) {
            binding.containerLegal.isVisible = expanded
            binding.tvAboutToggle.text = if (expanded) "收起" else "展开"
        }
        showScmDetails(savedInstanceState?.getBoolean("scmDetails", true) ?: true)
        showLegal(savedInstanceState?.getBoolean("profileLegal") == true)
        binding.btnScmDetails.setOnClickListener { showScmDetails(!binding.containerScmDetailRows.isVisible) }
        binding.btnAbout.setOnClickListener { showLegal(!binding.containerLegal.isVisible) }
        binding.btnRsiDetails.setOnClickListener {
            val fields = listOf("加入时间" to "inventoryProfileEnlisted", "地区" to "inventoryProfileLocation",
                "语言" to "inventoryProfileFluency")
            val message = fields.joinToString("\n") { (label, key) ->
                "$label　${inventoryPrefs.getString(key, null).orEmpty().ifBlank { "暂未获取" }}"
            }
            MaterialAlertDialogBuilder(requireContext()).setTitle("RSI 账号资料")
                .setMessage(message).setPositiveButton("关闭", null).show()
        }
        binding.btnRsiLogin.setOnClickListener {
            track("rsi_login")
            findNavController().navigate(R.id.RsiLoginFragment, bundleOf(ARG_RETURN_DEST to 0))
        }
        binding.btnRsiLogout.setOnClickListener {
            track("rsi_logout")
            logoutRsi()
        }
        binding.btnRsiCopy.setOnClickListener {
            track("copy_rsi_referral")
            copyRsiReferral()
        }

        binding.btnScmLogin.setOnClickListener {
            track("scm_login")
            findNavController().navigate(R.id.ScmLoginFragment, bundleOf(ARG_RETURN_DEST to 0))
        }
        binding.btnScmRegister.setOnClickListener {
            track("scm_register")
            findNavController().navigate(R.id.ScmRegisterFragment, bundleOf(ARG_RETURN_DEST to 0))
        }
        binding.btnScmChangepw.setOnClickListener {
            track("scm_change_password")
            findNavController().navigate(R.id.ScmPasswordFragment, bundleOf("mode" to ScmPasswordFragment.MODE_CHANGE))
        }
        binding.btnScmLogout.setOnClickListener {
            track("scm_logout")
            logoutScm()
        }
        binding.btnScmSignin.setOnClickListener {
            track("scm_sign_in")
            doSignIn()
        }
        binding.btnScmOrders.setOnClickListener {
            track("open_my_orders")
            findNavController().navigate(R.id.MyMarketOrdersFragment)
        }
        binding.btnScmTransactions.setOnClickListener {
            track("open_transactions")
            findNavController().navigate(R.id.TransactionListFragment)
        }
        binding.btnScmMessages.setOnClickListener {
            track("open_messages")
            findNavController().navigate(R.id.ChatConversationListFragment)
        }
        binding.btnProfileHangar.setOnClickListener {
            track("open_rsi_hangar")
            findNavController().navigateTab(R.id.InventoryFragment)
        }
        binding.btnProfileWarehouse.setOnClickListener {
            track("open_scm_warehouse")
            findNavController().navigate(R.id.WarehouseFragment)
        }
        viewLifecycleOwner.lifecycleScope.launch {
            ChatUnreadStore.count.collect { count ->
                if (_binding != null) {
                    binding.tvScmMessagesBadge.isVisible = count > 0
                    binding.tvScmMessagesBadge.text = "$count 条未读"
                    binding.btnScmMessages.contentDescription =
                        if (count > 0) "交易消息，$count 条未读" else "交易消息"
                }
            }
        }

        binding.tvVersion.text = "v${currentVersionName()}"
        binding.rowPrivacy.setOnClickListener {
            track("open_privacy")
            navigateLegal(LegalDocs.PRIVACY, "隐私政策")
        }
        binding.rowAgreement.setOnClickListener {
            track("open_agreement")
            navigateLegal(LegalDocs.AGREEMENT, "用户协议")
        }
        binding.rowDisclaimer.setOnClickListener {
            track("open_disclaimer")
            navigateLegal(LegalDocs.DISCLAIMER, "免责声明")
        }
        binding.rowExportDiagnostics.setOnClickListener {
            track("export_diagnostics")
            exportDiagnostics()
        }
        binding.btnCheckUpdate.setOnClickListener {
            track("check_update")
            checkForUpdates()
        }
    }

    override fun onResume() {
        super.onResume()
        // 从登录/登出页返回后刷新两张卡。
        renderRsiCard()
        renderScmCard()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        _binding?.let {
            outState.putBoolean("scmDetails", it.containerScmDetailRows.isVisible)
            outState.putBoolean("profileLegal", it.containerLegal.isVisible)
        }
    }

    private fun renderRsiCard() {
        rsiJob?.cancel()
        val prefs = inventoryPrefs
        val session = RsiCookieStore.loadSession(requireContext())
        binding.rowRsiLoggedOut.isVisible = !session.isLoggedIn
        binding.tvRsiState.isVisible = session.isLoggedIn
        binding.containerRsiProfile.isVisible = session.isLoggedIn
        binding.tvProfileHangarCount.isVisible = false
        binding.tvRsiPledgeNote.isVisible = false
        binding.tvRsiPledge.text = "--"
        binding.tvRsiSpent.text = "--"
        binding.ivRsiAvatar.tag = null
        binding.ivRsiAvatar.setImageResource(R.drawable.avatar_placeholder)
        if (!session.isLoggedIn) return

        // 先显示缓存
        val name = prefs.getString("inventoryProfileName", "")?.takeIf { it.isNotBlank() }
            ?: prefs.getString("inventoryUsername", "")?.takeIf { it.isNotBlank() }
            ?: "RSI 账号"
        val handle = prefs.getString("inventoryProfileHandle", "").orEmpty()
        binding.tvRsiName.text = name
        binding.tvRsiHandle.text = if (handle.isNotBlank()) "@$handle" else ""
        val cachedAvatar = prefs.getString("inventoryProfileAvatar", "").orEmpty()
        val cachedReferral = prefs.getString("inventoryReferralCode", "").orEmpty()
        loadAvatarInto(cachedAvatar, binding.ivRsiAvatar)
        bindRsiReferral(cachedReferral)
        rsiJob = viewLifecycleOwner.lifecycleScope.launch {
            launch { loadHangarSummary(session) }
            launch {
                val spent = withContext(Dispatchers.IO) {
                    runCatching { RsiInventoryClient(session).fetchTotalSpentCents() }.getOrNull()
                }
                if (isCurrentSession(session)) binding.tvRsiSpent.text = spent?.let(InventoryListModel::money) ?: "--"
            }
            val profile = withContext(Dispatchers.IO) {
                runCatching { RsiInventoryClient(session).fetchUserProfile() }.getOrNull()
            } ?: return@launch
            if (!isCurrentSession(session)) return@launch
            prefs.edit()
                .putString("inventoryProfileName", profile.displayName)
                .putString("inventoryProfileHandle", profile.handle)
                .putString("inventoryProfileAvatar", profile.avatarUrl)
                .putString("inventoryReferralCode", profile.referralCode)
                .putString("inventoryProfileEnlisted", profile.enlistedAt)
                .putString("inventoryProfileLocation", profile.location)
                .putString("inventoryProfileFluency", profile.fluency)
                .apply()
            if (profile.displayName.isNotBlank()) binding.tvRsiName.text = profile.displayName
            if (profile.handle.isNotBlank()) binding.tvRsiHandle.text = "@${profile.handle}"
            loadAvatarInto(profile.avatarUrl, binding.ivRsiAvatar)
            bindRsiReferral(profile.referralCode)
        }
    }

    private fun isCurrentSession(session: RsiSession) =
        _binding != null && RsiCookieStore.loadSession(requireContext()).token == session.token

    private fun bindRsiReferral(code: String) {
        binding.tvRsiReferral.text = code.ifBlank { "暂未获取" }
        binding.btnRsiCopy.isEnabled = code.isNotBlank()
    }

    private fun copyRsiReferral() {
        val code = binding.tvRsiReferral.text?.toString().orEmpty()
        if (code.isBlank()) return
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("RSI 邀请码", code))
        toast("已复制邀请码：$code")
    }

    private fun logoutRsi() {
        requireContext().getSharedPreferences("inventory", Context.MODE_PRIVATE).edit().clear().apply()
        DiagnosticLog.event("rsi_login", "logout", "success")
        renderRsiCard()
        toast("已退出 RSI 登录")
    }

    // ---- SCM 账号卡 ----

    private fun renderScmCard() {
        val loggedIn = auth.isLoggedIn()
        binding.rowScmLoggedOut.isVisible = !loggedIn
        binding.tvScmState.isVisible = loggedIn
        binding.containerScmProfile.isVisible = loggedIn
        binding.containerScmBusiness.isVisible = loggedIn
        binding.tvScmMark.isVisible = false
        if (!loggedIn) return

        val cached = loadCachedScmInfo()
        if (cached != null) {
            bindScmInfo(cached)
        } else {
            binding.tvScmNickname.text = "SCM 用户"
            binding.tvScmEmail.text = ""
            binding.ivScmAvatar.tag = null
            binding.ivScmAvatar.setImageResource(R.drawable.avatar_placeholder)
            binding.containerScmMetricCells.removeAllViews()
            binding.containerScmDetailRows.removeAllViews()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val info = withContext(Dispatchers.IO) { runCatching { auth.getUserInfo() }.getOrNull() }
            if (_binding == null) return@launch
            if (info == null) {
                if (!auth.isLoggedIn()) renderScmCard()
                return@launch
            }
            if (!auth.isLoggedIn() || auth.currentUserId() != info.userId) return@launch
            saveCachedScmInfo(info)
            bindScmInfo(info)
        }
        loadSignInSummary()
    }

    private fun loadSignInSummary() {
        val userId = auth.currentUserId()
        binding.tvScmSignin.text = "签到信息加载中…"
        viewLifecycleOwner.lifecycleScope.launch {
            val s = withContext(Dispatchers.IO) { runCatching { auth.signInSummary() }.getOrNull() }
            if (_binding == null || !auth.isLoggedIn() || auth.currentUserId() != userId) return@launch
            if (s == null) {
                binding.tvScmSignin.text = "连续签到 —"
                binding.btnScmSignin.isEnabled = true
                binding.btnScmSignin.text = "签到"
                return@launch
            }
            binding.tvScmSignin.text = "连续签到 ${s.continuousDay} 天   ·   累计 ${s.totalDay} 天"
            if (s.todaySignIn) {
                binding.btnScmSignin.isEnabled = false
                binding.btnScmSignin.text = "已签到"
                binding.btnScmSignin.setBackgroundResource(R.drawable.hud_pill_green)
                binding.btnScmSignin.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.hud_pill_green_text),
                )
            } else {
                binding.btnScmSignin.isEnabled = true
                binding.btnScmSignin.text = "签到"
                binding.btnScmSignin.setBackgroundResource(R.drawable.hud_ui_btn_secondary)
                binding.btnScmSignin.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.hud_text_1),
                )
            }
        }
    }

    private fun doSignIn() {
        val userId = auth.currentUserId()
        binding.btnScmSignin.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    auth.signIn()
                }.getOrElse {
                    com.euedrc.bugsc.scm.ScmResult(false, it.message ?: "网络错误", -1)
                }
            }
            if (_binding == null || !auth.isLoggedIn() || auth.currentUserId() != userId) return@launch
            if (result.success) {
                toast("签到成功")
            } else {
                toast(result.msg.ifBlank { "签到失败" })
                binding.btnScmSignin.isEnabled = true
            }
            loadSignInSummary()
        }
    }

    private fun bindScmInfo(info: AppUserProfile) {
        binding.tvScmNickname.text = info.nickname.ifBlank { "SCM 用户" }
        binding.tvScmEmail.text = info.email.ifBlank { "ID: ${info.userId}" }

        if (info.mark.isNotBlank()) {
            binding.tvScmMark.text = info.mark
            binding.tvScmMark.visibility = View.VISIBLE
        } else {
            binding.tvScmMark.visibility = View.GONE
        }

        val rsi = when (info.rsiAccurate) {
            1 -> "有效"
            0 -> "失效"
            else -> "未验证"
        }
        val metrics = binding.containerScmMetricCells
        metrics.removeAllViews()
        listOf(
            "信誉积分" to "${info.reputationPoint}",
            "订单上限" to "${info.orderLimit}",
            "出售挂单" to "${info.sellOrderCount}",
            "收购挂单" to "${info.buyOrderCount}",
        ).forEachIndexed { index, metric ->
            if (index > 0) {
                metrics.addView(View(requireContext()).apply {
                    setBackgroundColor(ContextCompat.getColor(context, R.color.hud_line))
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        dp(1),
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    )
                })
            }
            metrics.addView(metricCell(metric.first, metric.second))
        }

        val details = binding.containerScmDetailRows
        details.removeAllViews()
        addDetailRow(details, "赞助等级", "L${info.sponsorLevel}")
        addDetailRow(details, "RSI 验证", rsi)
        if (info.groups.isNotEmpty()) addDetailRow(details, "用户分组", info.groups.joinToString(" · "))
        if (info.organization.isNotBlank()) addDetailRow(details, "所属舰队", info.organization)
        if (info.createTime > 0) addDetailRow(details, "注册时间", formatDate(info.createTime))

        loadAvatarInto(info.avatarUrl, binding.ivScmAvatar)
    }

    private fun loadCachedScmInfo(): AppUserProfile? = runCatching {
        val raw = requireContext().getSharedPreferences(SCM_PROFILE_PREFS, Context.MODE_PRIVATE)
            .getString(SCM_PROFILE_KEY, null)
            ?: return null
        val json = JSONObject(raw)
        val userId = json.optLong("userId")
        if (userId <= 0 || userId != auth.currentUserId()) return null
        val groupsJson = json.optJSONArray("groups") ?: JSONArray()
        AppUserProfile(
            userId = userId,
            nickname = json.optString("nickname"),
            avatarUrl = json.optString("avatarUrl"),
            email = json.optString("email"),
            mark = json.optString("mark"),
            rsiAccurate = json.optInt("rsiAccurate").takeIf { json.has("rsiAccurate") },
            sponsorLevel = json.optInt("sponsorLevel"),
            sellOrderCount = json.optInt("sellOrderCount"),
            buyOrderCount = json.optInt("buyOrderCount"),
            organization = json.optString("organization"),
            createTime = json.optLong("createTime"),
            reputationPoint = json.optInt("reputationPoint"),
            orderLimit = json.optInt("orderLimit"),
            groups = List(groupsJson.length()) { groupsJson.optString(it) }.filter(String::isNotBlank),
        )
    }.getOrNull()

    private fun saveCachedScmInfo(info: AppUserProfile) {
        val json = JSONObject()
            .put("userId", info.userId)
            .put("nickname", info.nickname)
            .put("avatarUrl", info.avatarUrl)
            .put("email", info.email)
            .put("mark", info.mark)
            .put("sponsorLevel", info.sponsorLevel)
            .put("sellOrderCount", info.sellOrderCount)
            .put("buyOrderCount", info.buyOrderCount)
            .put("organization", info.organization)
            .put("createTime", info.createTime)
            .put("reputationPoint", info.reputationPoint)
            .put("orderLimit", info.orderLimit)
            .put("groups", JSONArray(info.groups))
        info.rsiAccurate?.let { json.put("rsiAccurate", it) }
        requireContext().getSharedPreferences(SCM_PROFILE_PREFS, Context.MODE_PRIVATE)
            .edit().putString(SCM_PROFILE_KEY, json.toString()).apply()
    }

    /** 指标条：同一面内的等宽数字格，格间只用细分隔。 */
    private fun metricCell(key: String, value: String): View {
        val ctx = requireContext()
        return android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(4), dp(8))
            layoutParams = android.widget.LinearLayout.LayoutParams(
                0,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            )
            addView(android.widget.TextView(ctx).apply {
                text = key
                textSize = 11f
                maxLines = 1
                setTextColor(ContextCompat.getColor(ctx, R.color.hud_text_3))
            })
            addView(android.widget.TextView(ctx).apply {
                text = value
                textSize = 16f
                maxLines = 1
                typeface = android.graphics.Typeface.MONOSPACE
                setTextColor(ContextCompat.getColor(ctx, R.color.hud_text_1))
            })
        }
    }

    /** 次要资料允许值换行；行间使用细分隔而不是大量固定高度空白。 */
    private fun addDetailRow(container: android.widget.LinearLayout, label: String, value: String) {
        val ctx = container.context
        if (container.childCount > 0) {
            container.addView(View(ctx).apply {
                setBackgroundColor(ContextCompat.getColor(ctx, R.color.hud_line))
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1),
                )
            })
        }
        val row = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(9), dp(14), dp(9))
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        row.addView(android.widget.TextView(ctx).apply {
            text = label
            textSize = 13f
            setTextColor(ContextCompat.getColor(ctx, R.color.hud_text_2))
        })
        row.addView(android.widget.TextView(ctx).apply {
            text = value
            textSize = 14f
            setTextColor(ContextCompat.getColor(ctx, R.color.hud_text_1))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.END
            layoutParams = android.widget.LinearLayout.LayoutParams(
                0,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply { marginStart = dp(14) }
        })
        container.addView(row)
    }

    /** createTime 为秒级时间戳（兼容毫秒）。 */
    private fun formatDate(ts: Long): String {
        val millis = if (ts < 100_000_000_000L) ts * 1000 else ts
        return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(java.util.Date(millis))
    }

    private suspend fun loadHangarSummary(session: RsiSession) {
        val prefs = inventoryPrefs
        val result = withContext(Dispatchers.IO) {
            val cached = InventorySnapshotCache.read(prefs)
            val items = cached ?: runCatching { RsiInventoryClient(session).fetchInventory() }.getOrNull()
                ?: return@withContext null
            val encoded = if (cached == null) InventoryCacheCodec.encodeItems(items) else null
            Triple(items.size, InventoryListModel.pledgeSummary(items), encoded)
        } ?: return
        if (!isCurrentSession(session)) return
        val (count, summary, encoded) = result
        if (encoded != null) {
            val synced = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date())
            InventorySnapshotCache.write(prefs, encoded, synced)
        }
        binding.tvRsiPledge.text = summary.cents?.let(InventoryListModel::money) ?: "--"
        binding.tvRsiPledgeNote.isVisible = summary.missing > 0
        binding.tvRsiPledgeNote.text = "机库价值缺 ${summary.missing} 项"
        binding.tvProfileHangarCount.text = "$count 项"
        binding.tvProfileHangarCount.isVisible = true
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun loadAvatarInto(url: String, target: android.widget.ImageView) {
        if (url.isBlank()) return
        val avatarSize = (96 * resources.displayMetrics.density).toInt()
        ImageLoader.load(
            fragment = this,
            imageView = target,
            url = url,
            headers = mapOf("Referer" to "https://robertsspaceindustries.com/"),
            requestedWidth = avatarSize,
            requestedHeight = avatarSize,
        )
    }

    private fun logoutScm() {
        binding.btnScmLogout.isEnabled = false
        DiagnosticLog.event("scm_login", "logout", "started")
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { auth.logout() } }
            DiagnosticLog.event(
                "scm_login",
                "logout",
                if (result.isSuccess) "success" else "failed",
                result.exceptionOrNull()?.let { mapOf("error" to it.javaClass.simpleName) }.orEmpty(),
            )
            if (_binding == null) return@launch
            requireContext().getSharedPreferences(SCM_PROFILE_PREFS, Context.MODE_PRIVATE)
                .edit().clear().apply()
            binding.btnScmLogout.isEnabled = true
            ChatUnreadStore.clear()
            renderScmCard()
            toast("已退出 SCM 登录")
        }
    }

    // ---- 关于 ----

    private fun checkForUpdates() {
        binding.btnCheckUpdate.isEnabled = false
        binding.btnCheckUpdate.text = "检查中..."
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { AppUpdateClient().fetchLatestRelease() }
            }
            if (_binding == null) return@launch
            binding.btnCheckUpdate.isEnabled = true
            binding.btnCheckUpdate.text = "检查更新"
            result.onSuccess { release ->
                if (release == null) { toast("未获取到可用版本信息"); return@onSuccess }
                val currentVersion = currentVersionName()
                if (!AppUpdateClient.isNewerVersion(currentVersion, release.versionName)) {
                    toast("当前已是最新版本"); return@onSuccess
                }
                AppUpdateNotifier.showUpdateDialog(requireContext(), currentVersion, release)
            }.onFailure {
                toast("检查更新失败：${it.message ?: "网络错误"}")
            }
        }
    }

    private fun exportDiagnostics() {
        runCatching {
            DiagnosticLog.event("support", "export", "requested")
            val file = DiagnosticLog.exportCurrentDay(requireContext())
            val uri = FileProvider.getUriForFile(
                requireContext(),
                "${BuildConfig.APPLICATION_ID}.diagnostics",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "SCMobiGlas 诊断日志")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "导出诊断日志"))
        }.onFailure {
            DiagnosticLog.event("support", "export", "failed", mapOf("error" to it.javaClass.simpleName))
            toast("日志导出失败：${it.message ?: "未知错误"}")
        }
    }

    private fun navigateLegal(doc: String, title: String) {
        findNavController().navigate(
            R.id.LegalFragment,
            bundleOf(LegalFragment.ARG_DOC to doc, LegalFragment.ARG_TITLE to title),
        )
    }

    private fun currentVersionName(): String =
        runCatching {
            requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName
        }.getOrNull().orEmpty()

    private fun toast(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }

    private fun track(feature: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("profile", feature)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val SCM_PROFILE_PREFS = "scm_profile_cache"
        private const val SCM_PROFILE_KEY = "profile"
    }
}
