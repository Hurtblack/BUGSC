package com.euedrc.bugsc.scm

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.AuthDataSource
import com.euedrc.bugsc.diagnostics.DiagnosticLog
import com.euedrc.bugsc.finishLogin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** SCM 邮箱验证码注册：取图→点选→发码（60s 倒计时）→校验注册（成功带 token 自动登录）。 */
class ScmRegisterFragment : Fragment() {
    private val auth get() = AppServices.auth

    private lateinit var etEmail: AutoCompleteTextView
    private lateinit var etEmailCode: EditText
    private lateinit var etPassword: EditText
    private lateinit var captchaView: ScmCaptchaView
    private lateinit var btnSendCode: Button
    private lateinit var btnRegister: Button
    private lateinit var tvStatus: TextView
    private lateinit var tvError: TextView

    private var pendingVerification: String? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_scm_register, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        etEmail = view.findViewById(R.id.et_email)
        etEmailCode = view.findViewById(R.id.et_email_code)
        etPassword = view.findViewById(R.id.et_password)
        captchaView = view.findViewById(R.id.captcha_view)
        btnSendCode = view.findViewById(R.id.btn_send_code)
        btnRegister = view.findViewById(R.id.btn_register)
        tvStatus = view.findViewById(R.id.tv_status)
        tvError = view.findViewById(R.id.tv_error)
        ScmEmailStore.bind(requireContext(), etEmail)

        captchaView.onRequestRefresh = {
            track("refresh_captcha")
            loadCaptcha()
        }
        captchaView.onVerified = {
            pendingVerification = it
            tvStatus.text = "验证码已采集，可发送邮箱验证码"
        }
        loadCaptcha()

        btnSendCode.setOnClickListener {
            track("send_email_code")
            sendCode()
        }
        btnRegister.setOnClickListener {
            track("register")
            register()
        }
    }

    private fun loadCaptcha() {
        pendingVerification = null
        captchaView.showLoading()
        DiagnosticLog.event("scm_register", "captcha_load", "started")
        viewLifecycleOwner.lifecycleScope.launch {
            val challenge = withContext(Dispatchers.IO) {
                runCatching { auth.getCaptcha() }.onFailure {
                    Log.e(TAG, "SCM captcha request failed", it)
                }.getOrNull()
            }
            if (challenge != null) {
                DiagnosticLog.event("scm_register", "captcha_load", "success")
                captchaView.setChallenge(challenge)
            } else {
                DiagnosticLog.event("scm_register", "captcha_load", "failed")
                captchaView.showError("验证码加载失败，点击换一张重试")
            }
        }
    }

    private fun sendCode() {
        val email = etEmail.text.toString().trim()
        if (email.isEmpty()) { showError("请输入邮箱"); return }
        ScmEmailStore.save(requireContext(), email)
        val verification = pendingVerification
        if (verification.isNullOrEmpty()) {
            showError("请先完成图片验证码")
            loadCaptcha()
            return
        }

        tvError.visibility = View.GONE
        btnSendCode.isEnabled = false
        tvStatus.text = "正在发送验证码…"
        DiagnosticLog.event("scm_register", "send_email_code", "started")
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    auth.sendEmailCode(email, AuthDataSource.MAIL_TYPE_REGISTER, verification)
                }.getOrElse {
                    ScmResult(false, it.message ?: "网络错误", -1)
                }
            }
            if (result.success) {
                DiagnosticLog.event("scm_register", "send_email_code", "success")
                pendingVerification = null
                captchaView.showCompleted("邮箱验证码已发送，无需再次完成图片验证")
                tvStatus.text = "验证码已发送，请查收邮箱"
                startCountdown()
            } else {
                DiagnosticLog.event("scm_register", "send_email_code", "failed", mapOf("code" to result.code.toString()))
                btnSendCode.isEnabled = true
                showError(result.msg.ifBlank { "发送失败" })
                loadCaptcha()
            }
        }
    }

    private fun startCountdown() {
        viewLifecycleOwner.lifecycleScope.launch {
            for (s in 60 downTo 1) {
                btnSendCode.text = "重新发送(${s}s)"
                delay(1000)
            }
            btnSendCode.text = "发送邮箱验证码"
            btnSendCode.isEnabled = true
        }
    }

    private fun register() {
        val email = etEmail.text.toString().trim()
        val code = etEmailCode.text.toString().trim()
        val password = etPassword.text.toString()
        if (email.isEmpty() || code.isEmpty() || password.isEmpty()) {
            showError("邮箱、验证码、密码不能为空"); return
        }
        ScmEmailStore.save(requireContext(), email)
        tvError.visibility = View.GONE
        tvStatus.text = "正在注册…"
        btnRegister.isEnabled = false
        DiagnosticLog.event("scm_register", "submit", "started")
        viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    auth.register(email, password, code, pendingVerification)
                }.getOrElse {
                    ScmRegisterOutcome.Failure(-1, it.message ?: "网络错误")
                }
            }
            btnRegister.isEnabled = true
            when (outcome) {
                is ScmRegisterOutcome.Success -> {
                    DiagnosticLog.event("scm_register", "submit", "success", mapOf("logged_in" to outcome.loggedIn.toString()))
                    if (outcome.loggedIn) finishLogin() else findNavController().popBackStack()
                }
                is ScmRegisterOutcome.NeedEmailCode -> {
                    DiagnosticLog.event("scm_register", "submit", "need_email_code")
                    showError(outcome.msg.ifBlank { "请输入邮箱验证码" })
                }
                is ScmRegisterOutcome.Failure -> {
                    DiagnosticLog.event("scm_register", "submit", "failed", mapOf("code" to outcome.code.toString()))
                    showError(outcome.msg.ifBlank { "注册失败" })
                }
            }
        }
    }

    private fun showError(message: String) {
        tvError.text = message
        tvError.visibility = View.VISIBLE
    }

    private fun track(feature: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("scm_register", feature)
    }

    private companion object {
        const val TAG = "ScmRegister"
    }
}
