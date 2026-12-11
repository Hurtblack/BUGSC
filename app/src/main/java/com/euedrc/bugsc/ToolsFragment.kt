package com.euedrc.bugsc

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor
import com.euedrc.bugsc.timer.HangarTimerEngine.Phase
import com.euedrc.bugsc.timer.HangarTimerSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 底部栏「工具」落地页 */
class ToolsFragment : Fragment() {

    private val statusClient = RsiStatusClient()
    private lateinit var statusCache: RsiStatusCache
    private var cardBug: View? = null
    private var cardAgent: View? = null
    private var cardTimer: View? = null
    private var cardWb: View? = null
    private var cardRepair: View? = null
    private var cardComing: View? = null
    private var tvStatusPlatformDot: View? = null
    private var tvStatusPuDot: View? = null
    private var tvStatusAcDot: View? = null
    private var tvStatusPlatformLabel: TextView? = null
    private var tvStatusPuLabel: TextView? = null
    private var tvStatusAcLabel: TextView? = null
    private var btnStatusRefresh: ImageView? = null
    private var statusJob: Job? = null

    private var timerSession: HangarTimerSession? = null
    private var timerLoad: Job? = null
    private var manualRefresh: Job? = null
    private var timerConfirmed = false
    private val timerHandler = Handler(Looper.getMainLooper())
    private var timerRunnable: Runnable? = null
    private var timerLamps: List<View> = emptyList()
    private var timerLampRow: View? = null
    private var timerLiveLine: View? = null
    private var tvTimerPill: TextView? = null
    private var tvTimerNum: TextView? = null
    private var tvTimerCap: TextView? = null
    private var tvTimerNote: TextView? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_tools, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        cardAgent = view.findViewById(R.id.card_agent)
        cardBug = view.findViewById(R.id.card_bug)
        cardTimer = view.findViewById(R.id.card_timer)
        cardWb = view.findViewById(R.id.card_wb)
        cardRepair = view.findViewById(R.id.card_repair)
        cardComing = view.findViewById(R.id.card_coming)
        tvStatusPlatformDot = view.findViewById(R.id.tv_status_platform_dot)
        tvStatusPuDot = view.findViewById(R.id.tv_status_pu_dot)
        tvStatusAcDot = view.findViewById(R.id.tv_status_ac_dot)
        tvStatusPlatformLabel = view.findViewById(R.id.tv_status_platform_label)
        tvStatusPuLabel = view.findViewById(R.id.tv_status_pu_label)
        tvStatusAcLabel = view.findViewById(R.id.tv_status_ac_label)
        btnStatusRefresh = view.findViewById(R.id.btn_status_refresh)
        timerLiveLine = view.findViewById(R.id.timer_live_line)
        timerLampRow = view.findViewById(R.id.timer_lamps)
        timerLamps = listOf(R.id.lamp_1, R.id.lamp_2, R.id.lamp_3, R.id.lamp_4, R.id.lamp_5)
            .map { view.findViewById<View>(it) }
        tvTimerPill = view.findViewById(R.id.tv_timer_pill)
        tvTimerNum = view.findViewById(R.id.tv_timer_num)
        tvTimerCap = view.findViewById(R.id.tv_timer_cap)
        tvTimerNote = view.findViewById(R.id.tv_timer_note)
        statusCache = RsiStatusCache(requireContext())
        timerSession = HangarTimerSession(
            AndroidHangarTimerStore(
                requireContext().getSharedPreferences(TIMER_PREFS, Context.MODE_PRIVATE)
            )
        ) { System.currentTimeMillis() / 1000 }

        cardAgent?.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("tools", "agent_assistant")
            findNavController().navigate(R.id.AgentChatFragment)
        }
        cardBug?.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("tools", "bug_list")
            findNavController().navigate(R.id.BugListFragment)
        }
        cardTimer?.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("tools", "hangar_timer")
            findNavController().navigate(R.id.HangarTimerFragment)
        }
        cardWb?.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("tools", "daily_wb")
            findNavController().navigate(R.id.WbFragment)
        }
        cardRepair?.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("tools", "character_repair")
            findNavController().navigate(R.id.CharacterRepairFragment)
        }
        cardComing?.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("tools", "more_tools")
            if (!AndroidUserServices(requireContext()).open(getString(R.string.scm_home_url))) {
                Toast.makeText(requireContext(), "无法打开 SCM 官网，请检查是否已安装浏览器", Toast.LENGTH_SHORT).show()
            }
        }

        btnStatusRefresh?.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("tools", "status_refresh")
            if (manualRefresh?.isActive == true) return@setOnClickListener
            setRefreshEnabled(false)
            loadServerStatus(manual = true)
            manualRefresh = viewLifecycleOwner.lifecycleScope.launch {
                syncTimer(view.findViewById(R.id.timer_sync_status))
                statusJob?.join()
                setRefreshEnabled(true)
            }
        }

        loadServerStatus()
    }

    override fun onResume() {
        super.onResume()
        loadTimer()
    }

    override fun onPause() {
        stopTimerTick()
        super.onPause()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        stopTimerTick()
        cardAgent = null
        cardBug = null
        cardTimer = null
        cardWb = null
        cardRepair = null
        cardComing = null
        tvStatusPlatformDot = null
        tvStatusPuDot = null
        tvStatusAcDot = null
        tvStatusPlatformLabel = null
        tvStatusPuLabel = null
        tvStatusAcLabel = null
        btnStatusRefresh = null
        statusJob = null
        timerSession = null
        timerLoad = null
        manualRefresh = null
        timerLamps = emptyList()
        timerLampRow = null
        timerLiveLine = null
        tvTimerPill = null
        tvTimerNum = null
        tvTimerCap = null
        tvTimerNote = null
    }

    private fun loadServerStatus(manual: Boolean = false) {
        if (statusJob?.isActive == true) return
        val sourceView = requireView().findViewById<TextView>(R.id.service_status_source)
        val noteView = requireView().findViewById<TextView>(R.id.service_status_note)
        val cached = statusCache.load()
        fun show(status: ToolHeaderStatus?, source: String, stamp: String) {
            sourceView.text = source
            noteView.text = if (stamp.isBlank()) FEED_DISCLOSURE else stamp + " · " + FEED_DISCLOSURE
            renderServerStatus(status)
        }
        if (manual) {
            // 手动刷新：保留当前读数与时间戳，只把来源换成「刷新中」
            sourceView.text = "刷新中"
        } else {
            show(
                cached?.status,
                if (cached == null) "读取中" else "上次 RSI 公告",
                cached?.let { "已保存 " + formatClock(it.updatedAt) }.orEmpty(),
            )
        }
        statusJob = viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { statusClient.fetchStatus() } }
            result.onSuccess { fresh ->
                statusCache.save(fresh)
                show(fresh, "据 RSI 公告", "已刷新 " + formatClock(System.currentTimeMillis()))
            }.onFailure {
                show(
                    cached?.status,
                    if (cached == null) "暂不可用" else "刷新失败，显示上次公告",
                    cached?.let { "上次保存 " + formatClock(it.updatedAt) }.orEmpty(),
                )
            }
        }
    }

    private fun setRefreshEnabled(enabled: Boolean) {
        btnStatusRefresh?.isEnabled = enabled
        btnStatusRefresh?.alpha = if (enabled) 1f else 0.4f
    }

    private fun renderServerStatus(status: ToolHeaderStatus?) {
        tvStatusPlatformDot?.setBackgroundResource(statusDot(status?.platform))
        tvStatusPuDot?.setBackgroundResource(statusDot(status?.persistentUniverse))
        tvStatusAcDot?.setBackgroundResource(statusDot(status?.arenaCommander))
        tvStatusPlatformLabel?.let { applyStatus(it, status?.platform) }
        tvStatusPuLabel?.let { applyStatus(it, status?.persistentUniverse) }
        tvStatusAcLabel?.let { applyStatus(it, status?.arenaCommander) }
    }

    private fun applyStatus(label: TextView, level: ServiceStatusLevel?) {
        label.text = statusLabel(level)
        label.setTextColor(ContextCompat.getColor(requireContext(), statusTextColor(level)))
    }

    private fun statusLabel(level: ServiceStatusLevel?): String = when (level) {
        null -> "未知"
        ServiceStatusLevel.OPERATIONAL -> "正常"
        ServiceStatusLevel.DEGRADED -> "降级"
        ServiceStatusLevel.OUTAGE -> "中断"
    }

    private fun statusDot(level: ServiceStatusLevel?): Int = when (level) {
        null -> R.drawable.hud_dot_unknown
        ServiceStatusLevel.OPERATIONAL -> R.drawable.hud_dot_ok
        ServiceStatusLevel.DEGRADED -> R.drawable.hud_dot_warn
        ServiceStatusLevel.OUTAGE -> R.drawable.hud_dot_down
    }

    private fun statusTextColor(level: ServiceStatusLevel?): Int = when (level) {
        null -> R.color.hud_text_3
        ServiceStatusLevel.OPERATIONAL -> R.color.hud_text_1
        ServiceStatusLevel.DEGRADED -> R.color.sc_warn
        ServiceStatusLevel.OUTAGE -> R.color.sc_danger
    }

    private fun formatClock(millis: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

    /** 只读本地已保存的校准；未校准或读取失败时不显示灯序与倒计时。 */
    private fun loadTimer() {
        val session = timerSession ?: return
        if (manualRefresh?.isActive == true) {
            startTimerTick()
            return
        }
        if (timerLoad?.isActive == true) return
        stopTimerTick()
        timerLoad = viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { session.load() }.isSuccess }
            timerConfirmed = loaded && session.confirmed
            renderTimer()
            if (isResumed) startTimerTick()
        }
    }

    private suspend fun syncTimer(status: TextView) {
        val session = timerSession ?: return
        status.visibility = View.VISIBLE
        status.text = "正在同步机库时间…"
        timerLoad?.join()
        try {
            // Re-read before writing so a failed local read cannot replace an unreadable calibration.
            withContext(Dispatchers.IO) { session.load() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status.text = "读取校准失败，请进入计时页重试"
            return
        }
        status.text = try {
            if (AndroidTimerTransport.sync(session, session.revision)) "机库时间已同步"
            else "已保留更新的校准"
        } catch (_: TimeoutCancellationException) {
            "机库校时超时，可点刷新重试"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "机库校时失败，可点刷新重试"
        }
        timerConfirmed = session.confirmed
        renderTimer()
        if (isResumed) startTimerTick()
    }

    private fun renderTimer() {
        val session = timerSession ?: return
        val live = timerLiveLine ?: return
        val pill = tvTimerPill ?: return
        val note = tvTimerNote ?: return
        if (!timerConfirmed) {
            showTimerNote(live, note, pill, "点右上角刷新同步，或进入计时页校准", "未校准")
            return
        }
        if (session.clockBehindAnchor) {
            showTimerNote(live, note, pill, "设备时间早于校准锚点，请检查系统时间", "时间异常")
            return
        }
        val state = session.current()
        val open = state.phase == Phase.OPEN
        live.visibility = View.VISIBLE
        note.visibility = View.GONE
        state.lights.forEachIndexed { index, color ->
            timerLamps.getOrNull(index)?.setBackgroundResource(lampDrawable(color))
        }
        timerLampRow?.contentDescription =
            "当前灯序：" + state.lights.joinToString("") { lampName(it) }
        tvTimerNum?.text = formatCountdown(state.remainingSeconds)
        tvTimerCap?.text = if (open) "后关闭" else "后开启"
        pill.text = if (open) "开启中" else "关闭中"
        pill.setBackgroundResource(if (open) R.drawable.hud_pill_green else R.drawable.hud_pill_red)
        pill.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (open) R.color.hud_pill_green_text else R.color.hud_pill_red_text,
            )
        )
    }

    private fun showTimerNote(live: View, note: TextView, pill: TextView, message: String, tag: String) {
        live.visibility = View.GONE
        note.visibility = View.VISIBLE
        note.text = message
        pill.text = tag
        pill.setBackgroundResource(R.drawable.hud_pill_muted)
        pill.setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_text_2))
    }

    private fun startTimerTick() {
        stopTimerTick()
        if (!timerConfirmed) return
        val runnable = object : Runnable {
            override fun run() {
                if (view == null) return
                renderTimer()
                timerHandler.postDelayed(this, 1000L)
            }
        }
        timerRunnable = runnable
        timerHandler.postDelayed(runnable, 1000L)
    }

    private fun stopTimerTick() {
        timerRunnable?.let { timerHandler.removeCallbacks(it) }
        timerRunnable = null
    }

    private fun formatCountdown(seconds: Long): String {
        val value = maxOf(0L, seconds)
        return listOf(value / 3600, value / 60 % 60, value % 60)
            .joinToString(":") { it.toString().padStart(2, '0') }
    }

    private fun lampDrawable(color: LightColor): Int = when (color) {
        LightColor.GREEN -> R.drawable.hud_lamp_green
        LightColor.RED -> R.drawable.hud_lamp_red
        LightColor.GRAY -> R.drawable.hud_lamp_gray
    }

    private fun lampName(color: LightColor): String = when (color) {
        LightColor.GREEN -> "绿"
        LightColor.RED -> "红"
        LightColor.GRAY -> "灰"
    }

    private companion object {
        const val TIMER_PREFS = "hangar_timer"
        const val FEED_DISCLOSURE = "依据 RSI 事件订阅推断"
    }
}
