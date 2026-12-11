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
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.euedrc.bugsc.ARG_RETURN_ARGS
import com.euedrc.bugsc.ARG_RETURN_DEST
import com.euedrc.bugsc.R
import com.euedrc.bugsc.analytics.AnalyticsTracker
import com.euedrc.bugsc.data.AppLoginResult
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.diagnostics.DiagnosticLog
import com.euedrc.bugsc.finishLogin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** SCM 邮箱密码登录 + 文字点选验证码，含"去注册 / 忘密"入口。 */
class ScmLoginFragment : Fragment() {
    private val auth get() = AppServices.auth

    private lateinit var etEmail: AutoCompleteTextView
    private lateinit var etPassword: EditText
    private lateinit var etEmailCode: EditText
    private lateinit var tvEmailCodeLabel: TextView
    private lateinit var captchaView: ScmCaptchaView
    private lateinit var tvStatus: TextView
    private lateinit var tvError: TextView
    private lateinit var btnLogin: Button

    private var pendingVerification: String? = null
    private var newDeviceMode = false
    // null=未查询；true/false=后端是否要求该账号登录用图片验证码。
    private var captchaRequired: Boolean? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_scm_login, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        etEmail = view.findViewById(R.id.et_email)
        etPassword = view.findViewById(R.id.et_password)
        etEmailCode = view.findViewById(R.id.et_email_code)
        tvEmailCodeLabel = view.findViewById(R.id.tv_email_code_label)
        captchaView = view.findViewById(R.id.captcha_view)
        tvStatus = view.findViewById(R.id.tv_status)
        tvError = view.findViewById(R.id.tv_error)
        btnLogin = view.findViewById(R.id.btn_login)
        ScmEmailStore.bind(requireContext(), etEmail)

        captchaView.onRequestRefresh = {
            track("refresh_captcha")
            loadCaptcha()
        }
        captchaView.onVerified = {
            pendingVerification = it
            tvStatus.text = "验证码已采集，点击登录"
        }
        // 不再进页就强制加载验证码：先由 attemptLogin 判断该账号是否需要验证码。

        btnLogin.setOnClickListener {
            track(if (newDeviceMode) "login_new_device" else "login")
            attemptLogin()
        }
        view.findViewById<View>(R.id.btn_register).setOnClickListener {
            track("open_register")
            findNavController().navigate(
                R.id.action_ScmLogin_to_ScmRegister,
                bundleOf(ARG_RETURN_DEST to returnDestId()).apply {
                    arguments?.getBundle(ARG_RETURN_ARGS)?.let { putBundle(ARG_RETURN_ARGS, it) }
                },
            )
        }
        view.findViewById<View>(R.id.btn_forgot).setOnClickListener {
            track("open_reset_password")
            findNavController().navigate(
                R.id.action_ScmLogin_to_ScmPassword,
                bundleOf("mode" to "reset"),
            )
        }
    }

    private fun returnDestId(): Int = arguments?.getInt(ARG_RETURN_DEST, 0) ?: 0

    private fun loadCaptcha() {
        pendingVerification = null
        captchaView.showLoading()
        DiagnosticLog.event("scm_login", "captcha_load", "started")
        viewLifecycleOwner.lifecycleScope.launch {
            val challenge = withContext(Dispatchers.IO) {
                runCatching { auth.getCaptcha() }.onFailure {
                    Log.e(TAG, "SCM captcha request failed", it)
                }.getOrNull()
            }
            if (challenge != null) {
                DiagnosticLog.event("scm_login", "captcha_load", "success")
                captchaView.setChallenge(challenge)
            } else {
                DiagnosticLog.event("scm_login", "captcha_load", "failed")
                captchaView.showError("验证码加载失败，点击换一张重试")
            }
        }
    }

    private fun attemptLogin() {
        val email = etEmail.text.toString().trim()
        val password = etPassword.text.toString()
        if (email.isEmpty() || password.isEmpty()) {
            showError("请输入邮箱和密码"); return
        }
        ScmEmailStore.save(requireContext(), email)
        val emailCode = if (newDeviceMode) etEmailCode.text.toString().trim().ifEmpty { null } else null
        if (newDeviceMode && emailCode == null) {
            showError("请输入邮箱验证码")
            return
        }

        val verification = pendingVerification
        // 已完成图片验证码，或本账号无需验证码：直接登录。
        if (!verification.isNullOrEmpty() || captchaRequired == false) {
            doLogin(email, password, verification.orEmpty(), emailCode)
            return
        }

        // 尚未确定是否需要验证码：先查询后端。
        tvError.visibility = View.GONE
        tvStatus.text = "正在检查登录方式…"
        btnLogin.isEnabled = false
        DiagnosticLog.event("scm_login", "captcha_requirement", "started")
        viewLifecycleOwner.lifecycleScope.launch {
            val check = withContext(Dispatchers.IO) {
                runCatching { auth.isLoginCaptchaRequired(email) }
            }
            val required = check.getOrDefault(true)
            DiagnosticLog.event(
                "scm_login",
                "captcha_requirement",
                if (check.isSuccess) "success" else "failed_safe",
                mapOf("required" to required.toString()),
            )
            captchaRequired = required
            btnLogin.isEnabled = true
            if (!required) {
                doLogin(email, password, "", emailCode)
            } else {
                revealCaptcha()
                showError("请先完成图片验证码")
            }
        }
    }

    private fun doLogin(email: String, password: String, verification: String, emailCode: String?) {
        tvError.visibility = View.GONE
        tvStatus.text = "正在登录…"
        btnLogin.isEnabled = false
        DiagnosticLog.event(
            "scm_login",
            "sign_in",
            "started",
            mapOf(
                "captcha_provided" to verification.isNotBlank().toString(),
                "email_code_provided" to (emailCode != null).toString(),
            ),
        )
        viewLifecycleOwner.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    auth.login(email, password, verification, emailCode)
                }.getOrElse {
                    AppLoginResult.Failure(it.message ?: "网络错误")
                }
            }
            when (outcome) {
                is AppLoginResult.Success -> {
                    DiagnosticLog.event("scm_login", "sign_in", "success")
                    finishLogin()
                }
                is AppLoginResult.NeedEmailCode -> {
                    DiagnosticLog.event(
                        "scm_login",
                        "sign_in",
                        "need_email_code",
                        mapOf("invalid_or_expired" to outcome.invalidOrExpired.toString()),
                    )
                    if (outcome.invalidOrExpired || (newDeviceMode && emailCode != null)) {
                        etEmailCode.text?.clear()
                        showError(outcome.message.ifBlank { "邮箱验证码无效或已过期，请重新输入" })
                        if (captchaRequired == true) loadCaptcha()
                    } else {
                        enterNewDeviceMode(outcome.message)
                    }
                }
                is AppLoginResult.NeedCaptcha -> {
                    DiagnosticLog.event("scm_login", "sign_in", "need_captcha")
                    revealCaptcha()
                    showError(outcome.message.ifBlank { "请先完成人机验证" })
                }
                is AppLoginResult.Failure -> {
                    DiagnosticLog.event(
                        "scm_login",
                        "sign_in",
                        "failed",
                        mapOf("code" to outcome.code.toString()),
                    )
                    if (ScmLoginChallengePolicy.requiresCaptcha(outcome.code, outcome.message)) {
                        revealCaptcha()
                        showError(outcome.message.ifBlank { "请先完成人机验证" })
                    } else {
                        showError(outcome.message.ifBlank { "登录失败" })
                        // 仅当确实走验证码时才刷新验证码；否则清掉旧验证码等待重试。
                        if (captchaRequired == true) loadCaptcha() else pendingVerification = null
                    }
                }
            }
            btnLogin.isEnabled = true
        }
    }

    /** 显示图片验证码控件并加载一张（仅当后端要求验证码时调用）。 */
    private fun revealCaptcha() {
        captchaRequired = true
        captchaView.visibility = View.VISIBLE
        loadCaptcha()
    }

    private fun enterNewDeviceMode(msg: String) {
        newDeviceMode = true
        tvEmailCodeLabel.visibility = View.VISIBLE
        etEmailCode.visibility = View.VISIBLE
        tvStatus.text = msg.ifBlank {
            if (captchaRequired == true) "新设备：邮箱验证码已发送。输入邮箱码并完成新的图片验证后登录"
            else "新设备：邮箱验证码已发送，请输入邮箱验证码后登录"
        }
        // 仅当该账号确实需要图片验证码时才重新加载，否则输入邮箱码即可。
        if (captchaRequired == true) loadCaptcha() else pendingVerification = null
    }

    private fun showError(message: String) {
        tvError.text = message
        tvError.visibility = View.VISIBLE
    }

    private fun track(feature: String) {
        AnalyticsTracker.get(requireContext()).trackFeatureClick("scm_login", feature)
    }

    private companion object {
        const val TAG = "ScmLogin"
    }
}
