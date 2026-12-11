package com.euedrc.bugsc

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.Manifest
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spannable
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warehouse
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.navOptions
import com.euedrc.bugsc.analytics.AnalyticsNames
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.chat.ChatClient
import com.euedrc.bugsc.chat.ChatInboxSocket
import com.euedrc.bugsc.chat.ChatLauncherBadgeNotifier
import com.euedrc.bugsc.chat.ChatReconnectPolicy
import com.euedrc.bugsc.chat.ChatUnreadStore
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.diagnostics.DiagnosticLog
import com.euedrc.bugsc.ui.MobiGlasBottomBar
import com.euedrc.bugsc.ui.MobiGlasItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
    private var inboxSocket: ChatInboxSocket? = null
    private var inboxReconnectJob: Job? = null
    private var inboxConnecting = false
    private var foreground = false
    private var reconnectAttempt = 0
    private val reconnectPolicy = ChatReconnectPolicy()

    companion object {
        private const val PREFS_NAME = "scmobiglas_prefs"
        private const val KEY_CONSENT_VERSION = "legal_consent_version"
        private const val KEY_IGNORED_VERSION = "ignored_update_version"
        private const val REQUEST_NOTIFICATIONS = 91

        /** 协议版本号：协议有重大变更时 +1，触发重新征求同意 */
        private const val LEGAL_VERSION = 3
    }

    // 底部栏五个顶层目的地，顺序与 items 一致
    private val topLevel = listOf(
        R.id.ToolsFragment,
        R.id.NewsFragment,
        R.id.InventoryFragment,
        R.id.QueryFragment,
        R.id.ProfileFragment,
    )

    private val items = listOf(
        MobiGlasItem("工具", Icons.Filled.Build),
        MobiGlasItem("资讯", Icons.AutoMirrored.Filled.Article),
        MobiGlasItem("机库", Icons.Filled.Warehouse),
        MobiGlasItem("查询", Icons.Filled.Search),
        MobiGlasItem("个人信息", Icons.Filled.Person),
    )

    // 未读角标挂在「个人信息」上，插入「机库」后下标变为 4
    private val badgeIndex = items.indexOfFirst { it.label == "个人信息" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val navHost = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        val navController = navHost.navController
        val contentShadow = requireNotNull(ContextCompat.getDrawable(this, R.drawable.hud_bottom_bar_shadow)).mutate()
        contentShadow.alpha = 0
        findViewById<View>(R.id.nav_host_fragment).foreground = contentShadow

        val composeView = findViewById<ComposeView>(R.id.bottom_bar)

        // 选中项 & 显隐由目的地变化驱动
        var selectedIndex by mutableIntStateOf(0)
        var barVisible by mutableStateOf(true)
        var lastTrackedDestinationId by mutableIntStateOf(-1)

        navController.addOnDestinationChangedListener { _, destination, _ ->
            val idx = topLevel.indexOf(destination.id)
            if (idx >= 0) {
                selectedIndex = idx
                barVisible = true
            } else {
                // 钻进二级页时隐藏底部栏，避免遮挡
                barVisible = false
            }
            if (destination.id != lastTrackedDestinationId) {
                AnalyticsNames.pageNameForDestination(destination.id)?.let { analytics().trackPageView(it) }
                lastTrackedDestinationId = destination.id
            }
        }

        composeView.setContent {
            val unread by ChatUnreadStore.count.collectAsState()
            // 系统关闭动画时，底栏直接到位，不做位移
            val reduceMotion = remember {
                Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            }
            MaterialTheme(colorScheme = darkColorScheme()) {
                // 钻进二级页时底栏淡出，返回时淡入，不再硬切
                AnimatedVisibility(
                    visible = barVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    val shadowOpacity by transition.animateFloat(label = "底栏阴影") {
                        if (it == EnterExitState.Visible) 1f else 0f
                    }
                    val shadowAlpha = (shadowOpacity * 255).toInt()
                    SideEffect { contentShadow.alpha = shadowAlpha }
                    DisposableEffect(contentShadow) { onDispose { contentShadow.alpha = 0 } }
                    MobiGlasBottomBar(
                        items = items,
                        selectedIndex = selectedIndex,
                        onSelect = { idx ->
                            if (topLevel[idx] != navController.currentDestination?.id) {
                                navController.navigateTab(topLevel[idx])
                            }
                        },
                        badgeIndices = if (unread > 0) setOf(badgeIndex) else emptySet(),
                        reduceMotion = reduceMotion,
                        showTopScrim = false,
                    )
                }
            }
        }

        // 顶部 status bar 留白给内容，底部 navigation bar 留白给底栏
        val root = findViewById<android.view.View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(bars.left, bars.top, bars.right, 0)
            // 面板自己延伸进系统导航栏，底栏下方不再露出页面的旧底色
            composeView.setPadding(0, 0, 0, 0)
            insets
        }

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getInt(KEY_CONSENT_VERSION, 0) >= LEGAL_VERSION) {
            DiagnosticLog.initialize(applicationContext)
            autoCheckUpdate(prefs)
        } else {
            showConsentDialog(prefs)
        }

        lifecycleScope.launch {
            ChatUnreadStore.count.collectLatest { count ->
                ChatLauncherBadgeNotifier.sync(this@MainActivity, count)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        foreground = true
        if (AppServices.auth.isLoggedIn()) {
            ensureChatNotificationPermission()
            lifecycleScope.launch(Dispatchers.IO) { runCatching { ChatUnreadStore.refresh() } }
            startInboxSocket()
        }
    }

    override fun onStop() {
        foreground = false
        stopInboxSocket()
        super.onStop()
    }

    private fun startInboxSocket() {
        if (!foreground || !AppServices.auth.isLoggedIn() || inboxSocket != null || inboxConnecting) return
        inboxConnecting = true
        inboxReconnectJob?.cancel()
        lifecycleScope.launch {
            val connection = withContext(Dispatchers.IO) {
                runCatching {
                    val ticket = ChatClient.wsTicket() ?: return@runCatching null
                    ChatClient.resolveWsBaseUrl() to ticket
                }.getOrNull()
            } ?: run {
                inboxConnecting = false
                scheduleInboxReconnect()
                return@launch
            }
            if (!foreground || !AppServices.auth.isLoggedIn()) {
                inboxConnecting = false
                return@launch
            }
            inboxSocket = ChatInboxSocket(
                onMessage = {
                    lifecycleScope.launch(Dispatchers.IO) { runCatching { ChatUnreadStore.refresh() } }
                },
                onStatus = { connected ->
                    if (connected) {
                        reconnectAttempt = 0
                    } else {
                        inboxConnecting = false
                        inboxSocket = null
                        scheduleInboxReconnect()
                    }
                },
            ).also { socket ->
                inboxConnecting = false
                socket.connect(connection.first, connection.second)
            }
        }
    }

    private fun scheduleInboxReconnect() {
        if (!reconnectPolicy.shouldReconnect(
                foreground = foreground,
                loggedIn = AppServices.auth.isLoggedIn(),
                attempt = reconnectAttempt,
            )
        ) return
        val delayMillis = reconnectPolicy.delayMillis(reconnectAttempt++)
        inboxReconnectJob?.cancel()
        inboxReconnectJob = lifecycleScope.launch {
            delay(delayMillis)
            startInboxSocket()
        }
    }

    private fun stopInboxSocket() {
        inboxReconnectJob?.cancel()
        inboxReconnectJob = null
        inboxSocket?.close()
        inboxSocket = null
        inboxConnecting = false
        reconnectAttempt = 0
    }

    private fun ensureChatNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_NOTIFICATIONS,
        )
    }

    /** 首次启动（或协议版本升级后）弹出，同意前不发起任何网络请求 */
    private fun showConsentDialog(prefs: SharedPreferences) {
        val message = SpannableStringBuilder(
            "欢迎使用 SCMobiGlas。\n\n本应用不收集、不上传任何个人信息，" +
                "RSI 账号登录仅在您的设备本地完成，登录信息仅作本地缓存。" +
                "同时，本应用会上传匿名使用统计（如页面访问、功能点击、应用版本与随机安装标识），" +
                "不包含账号、Cookie、搜索内容等个人敏感信息，用于改进功能。\n\n使用前请阅读并同意 ",
        )
        appendLegalLink(message, "《用户协议》", LegalDocs.AGREEMENT, "用户协议")
        message.append(" 与 ")
        appendLegalLink(message, "《隐私政策》", LegalDocs.PRIVACY, "隐私政策")
        message.append("。")

        val textView = TextView(this).apply {
            text = message
            movementMethod = LinkMovementMethod.getInstance()
            setTextColor(0xFFC9D1D9.toInt())
            textSize = 14f
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("用户协议与隐私政策")
            .setView(textView)
            .setCancelable(false)
            .setPositiveButton("同意并继续") { _, _ ->
                prefs.edit().putInt(KEY_CONSENT_VERSION, LEGAL_VERSION).apply()
                DiagnosticLog.initialize(applicationContext)
                autoCheckUpdate(prefs)
            }
            .setNegativeButton("不同意") { _, _ -> finish() }
            .show()
    }

    private fun appendLegalLink(
        sb: SpannableStringBuilder,
        label: String,
        doc: String,
        title: String,
    ) {
        val start = sb.length
        sb.append(label)
        sb.setSpan(
            object : ClickableSpan() {
                override fun onClick(widget: View) {
                    LegalDocs.showDialog(this@MainActivity, doc, title)
                }
            },
            start,
            sb.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
    }

    /** 启动后台静默检查更新，失败静默忽略；新版本且未被忽略时弹窗 */
    private fun autoCheckUpdate(prefs: SharedPreferences) {
        lifecycleScope.launch {
            analytics().trackAppOpen()
            val release = withContext(Dispatchers.IO) {
                runCatching { AppUpdateClient().fetchLatestRelease() }.getOrNull()
            } ?: return@launch
            val current = runCatching {
                packageManager.getPackageInfo(packageName, 0).versionName
            }.getOrNull().orEmpty()
            val ignored = prefs.getString(KEY_IGNORED_VERSION, null)
            if (!UpdatePrompt.shouldPrompt(current, release.versionName, ignored)) return@launch
            if (isFinishing || isDestroyed) return@launch
            AppUpdateNotifier.showUpdateDialog(this@MainActivity, current, release) {
                prefs.edit().putString(KEY_IGNORED_VERSION, release.versionName).apply()
            }
        }
    }

    private fun analytics(): AnalyticsTracker = AnalyticsTracker.get(this)
}

/** 底部栏切 Tab：保留各 Tab 返回栈状态，避免重复入栈 */
internal fun NavController.navigateTab(destId: Int) {
    navigate(
        destId,
        null,
        navOptions {
            launchSingleTop = true
            restoreState = true
            popUpTo(graph.startDestinationId) { saveState = true }
        },
    )
}
