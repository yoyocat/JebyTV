package com.remby.tv.ui.login

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.widget.EditText
import android.widget.TextView
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.EmbyException
import com.remby.tv.ui.common.autoIme
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.ui.home.HomeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LoginActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var etServer: EditText
    private lateinit var etUser: EditText
    private lateinit var etPass: EditText
    private lateinit var btnLogin: TextView
    private lateinit var tvStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        etServer = findViewById(R.id.etServer)
        etUser = findViewById(R.id.etUser)
        etPass = findViewById(R.id.etPass)
        btnLogin = findViewById(R.id.btnLogin)
        tvStatus = findViewById(R.id.tvStatus)

        etServer.setText(App.session.server)
        etUser.setText(App.session.userName.orEmpty())

        // 电视上聚焦输入框不会自动弹键盘，必须显式要一次
        etServer.autoIme()
        etUser.autoIme()
        etPass.autoIme()

        btnLogin.tvFocusScale(1.04f)
        btnLogin.setOnClickListener { doLogin() }
        etPass.setOnEditorActionListener { _, _, _ ->
            doLogin()
            true
        }

        // 服务器地址空着 = 第一次用，焦点给第一格；否则直接跳到密码
        when {
            App.session.server.isEmpty() -> etServer.requestFocus()
            etPass.text.isEmpty() && etUser.text.isNotEmpty() -> etPass.requestFocus()
            else -> etUser.requestFocus()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun doLogin() {
        val server = normalizeServer(etServer.text.toString())
        val user = etUser.text.toString().trim()
        val pass = etPass.text.toString()

        if (server.isEmpty()) {
            setStatus("请填写服务器地址")
            etServer.requestFocus()
            return
        }
        if (user.isEmpty()) {
            setStatus("请填写用户名")
            etUser.requestFocus()
            return
        }
        if (pass.isEmpty()) {
            setStatus("请填写密码")
            etPass.requestFocus()
            return
        }

        setBusy(true, "正在登录…")

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val api = App.repo.api
                    val auth = api.authenticate(user, pass)
                    val token = auth.accessToken
                    val uid = auth.user?.id
                    if (token.isNullOrEmpty() || uid.isNullOrEmpty()) {
                        throw IllegalStateException("服务器没有返回登录凭证")
                    }
                    // 顺手验证一下设备是否在白名单里（失败的账号密码是对的，但设备没授权）
                    var deviceNote: String? = null
                    runCatching { api.resume(uid, 1) }.onFailure { e ->
                        if (e is EmbyException && e.isDeviceRejected) deviceNote = e.message
                    }
                    Triple(token, uid, deviceNote)
                }

                val (token, uid, deviceNote) = result
                App.session.saveLogin(server, token, uid, user)
                App.session.userName = user
                App.repo.invalidate()

                if (deviceNote != null) {
                    // 登录本身没问题，但设备没开通。先让他进去，首页会给明确提示
                    setStatus(deviceNote)
                    btnLogin.postDelayed({ goHome() }, 1600L)
                } else {
                    setStatus("登录成功")
                    goHome()
                }
            } catch (e: Throwable) {
                setBusy(false, friendlyError(e))
                etPass.requestFocus()
            }
        }
    }

    private fun goHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun setBusy(busy: Boolean, text: String) {
        btnLogin.isEnabled = !busy
        btnLogin.alpha = if (busy) 0.5f else 1f
        setStatus(text)
    }

    private fun setStatus(text: String) {
        tvStatus.text = text
        if (text.isEmpty()) tvStatus.hide() else tvStatus.show()
    }

    private fun normalizeServer(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) {
            s = "https://$s"
        }
        return s.trimEnd('/')
    }

    private fun friendlyError(e: Throwable): String = when {
        e is EmbyException && e.status == 401 -> "用户名或密码不对"
        e is EmbyException -> e.message
        e is java.net.UnknownHostException -> "找不到服务器，检查地址和网络"
        e is java.net.SocketTimeoutException -> "连不上服务器，检查网络"
        e is javax.net.ssl.SSLException -> "安全连接失败，检查网络或服务器地址"
        else -> "登录失败：${e.message ?: e.javaClass.simpleName}"
    }
}
