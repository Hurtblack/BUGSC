package com.euedrc.bugsc

import com.euedrc.bugsc.ui.hudDialogForm
import com.euedrc.bugsc.ui.hudDialogField
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.appcompat.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.euedrc.bugsc.client.HangarCountdown
import com.euedrc.bugsc.client.MobiTheme
import com.euedrc.bugsc.timer.HangarTimerEngine.LightColor
import com.euedrc.bugsc.timer.HangarTimerEngine.TimerState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.widget.EditText
import android.provider.AlarmClock
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.timer.HangarTimerSession
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HangarTimerFragment : Fragment() {

    private var countdown by mutableStateOf<TimerState?>(null)
    private var anchorLights = listOf("red", "red", "red", "red", "red")
    private var anchorAt: Long = 0
    private var hasConfirmed by mutableStateOf(false)
    private var confirmedAt: Long = 0

    private val handler = Handler(Looper.getMainLooper())
    private var timerRunnable: Runnable? = null
    private var timerResumed = false

    private lateinit var session: HangarTimerSession
    private lateinit var prefs: SharedPreferences
    private lateinit var tvHelper: TextView
    private lateinit var tvSyncInfo: TextView
    private lateinit var btnAlarm: Button
    private lateinit var btnSync: View
    private lateinit var etCalibrationInput: EditText
    private lateinit var btnShareCal: Button
    private lateinit var btnApplyCal: Button

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_hangar_timer, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = requireContext().getSharedPreferences("hangar_timer", Context.MODE_PRIVATE)

        view.findViewById<ComposeView>(R.id.hangar_countdown).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { MobiTheme { countdown?.let { HangarCountdown(it, hasConfirmed) } } }
        }
        tvHelper = view.findViewById(R.id.tv_helper)
        tvSyncInfo = view.findViewById(R.id.tv_sync_info)
        btnAlarm = view.findViewById(R.id.btn_main)
        btnSync = view.findViewById(R.id.btn_sync)
        etCalibrationInput = view.findViewById(R.id.et_calibration_input)
        btnShareCal = view.findViewById(R.id.btn_share_cal)
        btnApplyCal = view.findViewById(R.id.btn_apply_cal)

        btnAlarm.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("hangar_timer", "set_alarm")
            showAlarmOptions()
        }
        btnSync.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("hangar_timer", "sync_remote")
            syncFromRemoteSources()
        }
        view.findViewById<View>(R.id.btn_back).setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("hangar_timer", "back")
            findNavController().popBackStack()
        }
        view.findViewById<View>(R.id.row_alarm_5).setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("hangar_timer", "set_alarm")
            setHangarAlarm(5)
        }
        view.findViewById<View>(R.id.row_alarm_30).setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("hangar_timer", "set_alarm")
            setHangarAlarm(30)
        }
        view.findViewById<View>(R.id.row_alarm_custom).setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("hangar_timer", "set_alarm")
            showCustomAlarmDialog()
        }
        btnShareCal.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("hangar_timer", "share_calibration")
            shareCalibration()
        }
        btnApplyCal.setOnClickListener {
            AnalyticsTracker.get(requireContext()).trackFeatureClick("hangar_timer", "apply_calibration")
            applyCalibration()
        }

        val manual = view.findViewById<Button>(R.id.btn_manual)
        manual.setOnClickListener { showManualCalibration() }
        manual.isEnabled = false
        session = HangarTimerSession(AndroidHangarTimerStore(prefs)) { System.currentTimeMillis() / 1000 }
        val sessionForView = session
        btnApplyCal.isEnabled = false
        setSyncEnabled(false)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { sessionForView.load() }
                setAnchor(sessionForView.anchor.lights.map { it.name.lowercase() }, sessionForView.anchor.anchorAtSeconds, sessionForView.confirmed)
                btnApplyCal.isEnabled = true
                manual.isEnabled = true
                syncFromRemoteSources(showSuccessToast = false)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                manual.isEnabled = true
                tvSyncInfo.text = "读取校准失败，请重新进入重试"
                MaterialAlertDialogBuilder(requireContext(), R.style.HudDialogTheme_Danger).setTitle("读取校准失败")
                    .setMessage("原记录仍保留。可以重新进入重试，或设置灯序后显式保存覆盖原记录。")
                    .setPositiveButton("重新校准（覆盖原记录）") { _, _ -> showManualCalibration() }
                    .setNegativeButton("取消", null).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        timerResumed = true
        refreshByNow()
        startTimer()
    }

    override fun onPause() {
        timerResumed = false
        super.onPause()
        stopTimer()
    }

    private fun setAnchor(anchorLights: List<String>, anchorAt: Long, hasConfirmed: Boolean) {
        stopTimer()
        this.anchorLights = anchorLights.toList()
        this.anchorAt = anchorAt
        this.hasConfirmed = hasConfirmed
        if (hasConfirmed) {
            this.confirmedAt = anchorAt
        }
        refreshByNow()
        startTimer()
    }

    private fun startTimer() {
        stopTimer()
        if (!timerResumed || view == null) return
        val runnable = object : Runnable {
            override fun run() {
                if (!timerResumed || view == null) return
                refreshByNow()
                handler.postDelayed(this, 1000)
            }
        }
        timerRunnable = runnable
        handler.postDelayed(runnable, 1000)
    }

    private fun stopTimer() {
        timerRunnable?.let { handler.removeCallbacks(it) }
        timerRunnable = null
    }

    private fun refreshByNow() {
        val now = System.currentTimeMillis() / 1000
        countdown = session.current(now)
        tvHelper.text = if (hasConfirmed) {
            "锚点时间：${formatTimestamp(confirmedAt)}" + if (now < anchorAt) "，设备时间早于校准锚点，请检查系统时间" else ""
        } else {
            "请同步时间，或手动校准当前灯序。"
        }
    }

    private fun lightLabel(light: LightColor): String = when (light) {
        LightColor.RED -> "红色"
        LightColor.GREEN -> "绿色"
        else -> "灰色"
    }

    private fun lampDrawable(light: LightColor): Int = when (light) {
        LightColor.RED -> R.drawable.hud_mkt_lamp_red
        LightColor.GREEN -> R.drawable.hud_mkt_lamp_green
        else -> R.drawable.hud_mkt_lamp_gray
    }

    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    private fun setSyncEnabled(enabled: Boolean) {
        btnSync.isEnabled = enabled
        btnSync.alpha = if (enabled) 1f else 0.5f
    }

    private fun showManualCalibration() {
        val draft = session.current().lights.toMutableList()
        val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        draft.forEachIndexed { index, _ ->
            val bar = View(requireContext())
            val num = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                typeface = Typeface.MONOSPACE
                textSize = 12f
                setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_text_2))
            }
            val name = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                textSize = 12f
                setTextColor(ContextCompat.getColor(requireContext(), R.color.hud_text_3))
            }
            val cell = LinearLayout(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index < draft.lastIndex) marginEnd = 6.dp
                }
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, 8.dp, 0, 7.dp)
                setBackgroundResource(R.drawable.hud_ui_cell_bg)
                isClickable = true
                isFocusable = true
                addView(bar.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        8.dp,
                    ).apply { bottomMargin = 6.dp }
                })
                addView(num)
                addView(name)
            }
            fun render() {
                val current = draft[index]
                val label = lightLabel(current)
                bar.setBackgroundResource(lampDrawable(current))
                num.text = "${index + 1}"
                name.text = label
                cell.contentDescription = "校准第${index + 1}盏灯：$label，点击切换"
            }
            render()
            cell.setOnClickListener {
                val values = LightColor.entries
                draft[index] = values[(draft[index].ordinal + 1) % values.size]
                render()
            }
            row.addView(cell)
        }
        val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle("手动校准")
            .setMessage("灯序为草稿，保存校准后才生效")
            .setView(row).setPositiveButton("保存校准", null).setNegativeButton("取消", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                val sessionForRequest = session
                val selectedLights = draft.toList()
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            currentCoroutineContext().ensureActive()
                            sessionForRequest.calibrate(selectedLights)
                        }
                        setAnchor(sessionForRequest.anchor.lights.map { it.name.lowercase() }, sessionForRequest.anchor.anchorAtSeconds, true)
                        btnApplyCal.isEnabled = true
                        setSyncEnabled(true)
                        tvSyncInfo.text = "校准已保存"
                        dialog.dismiss()
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { tvSyncInfo.text = "保存失败，继续使用原校准：${e.message.orEmpty()}" }
                    finally { dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true }
                }
            }
        }
        dialog.show()
    }

    private fun shareCalibration() {
        if (!hasConfirmed) {
            Toast.makeText(requireContext(), "请先确认一次灯状态后再分享", Toast.LENGTH_SHORT).show()
            return
        }

        val code = try { session.exportCode() } catch (e: Exception) {
            Toast.makeText(requireContext(), e.message ?: "校准码导出失败", Toast.LENGTH_SHORT).show()
            return
        }
        etCalibrationInput.setText(code)

        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("calibration", code))
        Toast.makeText(requireContext(), "校准码已复制", Toast.LENGTH_SHORT).show()
    }

    private fun applyCalibration() {
        val raw = etCalibrationInput.text.toString()
        val sessionForRequest = session
        btnApplyCal.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    currentCoroutineContext().ensureActive()
                    sessionForRequest.importCode(raw)
                }
                setAnchor(sessionForRequest.anchor.lights.map { it.name.lowercase() }, sessionForRequest.anchor.anchorAtSeconds, true)
                btnSync.isEnabled = true
                tvSyncInfo.text = "校准已保存"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { tvSyncInfo.text = "保存失败，继续使用原校准：${e.message.orEmpty()}" }
            finally { if (currentCoroutineContext().isActive) btnApplyCal.isEnabled = true }
        }
    }

    private fun syncFromRemoteSources(showSuccessToast: Boolean = true) {
        btnSync.isEnabled = false
        tvSyncInfo.text = "正在同步..."
        val sessionForRequest = session
        val expectedRevision = sessionForRequest.revision
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val applied = AndroidTimerTransport.sync(sessionForRequest, expectedRevision)
                if (!applied || sessionForRequest.revision != expectedRevision + 1) {
                    tvSyncInfo.text = "已保留更新的校准"
                } else {
                    val value = sessionForRequest.anchor
                    setAnchor(value.lights.map { it.name.lowercase() }, value.anchorAtSeconds, true)
                    tvSyncInfo.text = "已同步：exec.xyxyll.com，按最近锚点 ${formatTimestamp(value.anchorAtSeconds)} 对齐"
                    if (showSuccessToast) Toast.makeText(requireContext(), "同步成功", Toast.LENGTH_SHORT).show()
                }
            } catch (e: TimeoutCancellationException) {
                tvSyncInfo.text = "同步超时，继续使用当前锚点"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                tvSyncInfo.text = "同步失败，继续使用当前锚点：${e.message.orEmpty()}"
                if (showSuccessToast) Toast.makeText(requireContext(), "同步失败，继续使用当前锚点", Toast.LENGTH_SHORT).show()
            } finally { if (currentCoroutineContext().isActive) btnSync.isEnabled = true }
        }
    }

    private fun validateLights(lights: List<String>): Boolean {
        val hasRed = lights.contains("red")
        val hasGreen = lights.contains("green")
        val hasGray = lights.contains("gray")
        val kinds = listOf(hasRed, hasGreen, hasGray).count { it }
        if (kinds == 1) return true
        if (kinds != 2) return false
        if (hasRed && hasGreen) return true
        if (hasGreen && hasGray) return true
        return false
    }

    private fun showAlarmOptions() {
        val options = arrayOf("提前 5 分钟", "提前 30 分钟", "自定义分钟数")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("行政机库闹钟")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> setHangarAlarm(5)
                    1 -> setHangarAlarm(30)
                    else -> showCustomAlarmDialog()
                }
            }
            .show()
    }

    private fun showCustomAlarmDialog() {
        val input = EditText(requireContext()).hudDialogField().apply {
            hint = "输入提前分钟数"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("自定义提前时间")
            .setView(hudDialogForm(input))
            .setPositiveButton("确定") { _, _ ->
                val minutes = input.text.toString().trim().toIntOrNull()
                if (minutes == null || minutes < 0) {
                    Toast.makeText(requireContext(), "请输入有效分钟数", Toast.LENGTH_SHORT).show()
                } else {
                    setHangarAlarm(minutes)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun setHangarAlarm(leadMinutes: Int) {
        val nowSeconds = System.currentTimeMillis() / 1000
        val nextOpenAt = HangarTimerEngine.nextOpenAtSeconds(
            anchors = anchorLights,
            anchorAt = anchorAt,
            nowSeconds = nowSeconds,
            redToGreenSeconds = RED_TO_GREEN_SECONDS,
            greenToGraySeconds = GREEN_TO_GRAY_SECONDS,
            allGrayHoldSeconds = ALL_GRAY_HOLD_SECONDS,
            defaultLights = DEFAULT_LIGHTS,
        )
        val alarmAt = nextOpenAt - leadMinutes * 60L
        if (alarmAt <= nowSeconds) {
            Toast.makeText(requireContext(), "提前时间过长，已错过本次闹钟", Toast.LENGTH_SHORT).show()
            return
        }
        val date = Date(alarmAt * 1000)
        val hour = SimpleDateFormat("H", Locale.getDefault()).format(date).toInt()
        val minute = SimpleDateFormat("m", Locale.getDefault()).format(date).toInt()
        val alarmIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_MESSAGE, "行政机库闹钟")
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        runCatching { startActivity(alarmIntent) }
            .onSuccess {
                Toast.makeText(requireContext(), "已发送闹钟设置：提前${leadMinutes}分钟，请在时钟中确认", Toast.LENGTH_SHORT).show()
            }
            .onFailure {
                Toast.makeText(requireContext(), "无法打开系统闹钟：${it.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun formatTimestamp(ts: Long): String {
        if (ts <= 0) return "-"
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return sdf.format(Date(ts * 1000))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        stopTimer()
        countdown = null
    }


    companion object {
        private const val RULE_VERSION = 1
        private const val RED_TO_GREEN_MINUTES = 24
        private const val GREEN_TO_GRAY_MINUTES = 12
        private const val ALL_GRAY_HOLD_MINUTES = 5

        private val RED_TO_GREEN_SECONDS = RED_TO_GREEN_MINUTES * 60L
        private val GREEN_TO_GRAY_SECONDS = GREEN_TO_GRAY_MINUTES * 60L
        private val ALL_GRAY_HOLD_SECONDS = ALL_GRAY_HOLD_MINUTES * 60L

        private val DEFAULT_LIGHTS = listOf("red", "red", "red", "red", "red")

        private const val KEY_LIGHTS = "confirmedLights"
        private const val KEY_CONFIRMED_AT = "confirmedAt"
        private const val KEY_RULE_VERSION = "ruleVersion"

    }
}
