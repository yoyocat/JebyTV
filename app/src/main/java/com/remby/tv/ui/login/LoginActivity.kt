package com.remby.tv.ui.login

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.EmbyException
import com.remby.tv.api.server.MediaServerFactory
import com.remby.tv.api.server.ServerProfile
import com.remby.tv.net.LanBridge
import com.remby.tv.net.ServerAddress
import com.remby.tv.ui.common.autoIme
import com.remby.tv.ui.common.dp
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.hideIme
import com.remby.tv.ui.common.qrBitmap
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.showIme
import com.remby.tv.ui.common.toast
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.ui.common.Version
import com.remby.tv.ui.home.HomeActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class LoginResult(
    val token: String,
    val userId: String,
    val deviceNote: String?,
    val serverKind: ServerProfile.Kind,
)

class LoginActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var etServer: EditText
    private lateinit var etUser: EditText
    private lateinit var etPass: EditText
    private lateinit var btnLogin: TextView
    private lateinit var tvStatus: TextView
    private lateinit var pbStatus: ProgressBar
    private lateinit var qrBlock: View
    private lateinit var ivQr: ImageView
    private lateinit var tvQrUrl: TextView

    private val bridge = LanBridge()
    private var qrJob: Job? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        etServer = findViewById(R.id.etServer)
        etUser = findViewById(R.id.etUser)
        etPass = findViewById(R.id.etPass)
        btnLogin = findViewById(R.id.btnLogin)
        tvStatus = findViewById(R.id.tvStatus)
        pbStatus = findViewById(R.id.pbStatus)
        qrBlock = findViewById(R.id.qrBlock)
        ivQr = findViewById(R.id.ivQr)
        tvQrUrl = findViewById(R.id.tvQrUrl)
        findViewById<TextView>(R.id.tvVersion).text = Version.label

        etServer.setText(App.session.server)
        etUser.setText(App.session.userName.orEmpty())

        etServer.autoIme()
        etUser.autoIme()
        etPass.autoIme()

        btnLogin.tvFocusScale(1.04f)
        btnLogin.setOnClickListener { doLogin() }
        etPass.setOnEditorActionListener { _, _, _ ->
            doLogin()
            true
        }

        when {
            App.session.server.isEmpty() -> etServer.requestFocus()
            etPass.text.isEmpty() && etUser.text.isNotEmpty() -> etPass.requestFocus()
            else -> etUser.requestFocus()
        }

        setupQrBridge()
    }

    override fun onResume() {
        super.onResume()
        startQr()
    }

    override fun onPause() {
        qrJob?.cancel()
        bridge.stop()
        super.onPause()
    }

    private fun setupQrBridge() {
        bridge.onSubmit = { form ->
            runOnUiThread {
                val s = form["server"].orEmpty().trim()
                val u = form["user"].orEmpty().trim()
                val p = form["pass"].orEmpty()

                if (s.isNotEmpty()) etServer.setText(ServerAddress.normalize(s))
                if (u.isNotEmpty()) etUser.setText(u)
                if (p.isNotEmpty()) etPass.setText(p)

                if (busy) {
                    setStatus("正在登录…")
                } else {
                    toast("手机上填的账号已同步，正在登录")
                    doLogin()
                }
            }
        }
    }

    private fun startQr() {
        val prefill = ServerAddress.normalize(etServer.text.toString())
        val size = dp(196)
        qrJob?.cancel()
        qrJob = scope.launch {
            val url = try {
                withContext(Dispatchers.IO) {
                    if (bridge.start(LanBridge.Mode.LOGIN, prefillServer = prefill)) bridge.url else null
                }
            } catch (e: CancellationException) {
                bridge.stop()
                throw e
            }

            val bmp = if (url != null) {
                withContext(Dispatchers.Default) { qrBitmap(url, size) }
            } else {
                null
            }
            if (bmp == null) {
                qrBlock.hide()
                return@launch
            }
            ivQr.setImageBitmap(bmp)
            tvQrUrl.text = url
            qrBlock.show()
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
        if (busy) return
        val server = ServerAddress.normalize(etServer.text.toString())
        val user = etUser.text.toString().trim()
        val pass = etPass.text.toString()

        if (server.isEmpty()) {
            setStatus("请填写服务器地址")
            etServer.requestFocus()
            etServer.showIme(0L)
            return
        }
        if (user.isEmpty()) {
            setStatus("请填写用户名")
            etUser.requestFocus()
            etUser.showIme(0L)
            return
        }
        if (pass.isEmpty()) {
            setStatus("请填写密码")
            etPass.requestFocus()
            etPass.showIme(0L)
            return
        }

        // 键盘会盖住按钮和状态行，提交后立刻收起来，否则用户看不到任何变化。
        etPass.hideIme()
        setBusy(true, "正在连接服务器…")

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val deviceId = App.session.deviceId
                    val kind = MediaServerFactory.detectKind(
                        baseUrl = server,
                        token = null,
                        deviceId = deviceId,
                    )
                    withContext(Dispatchers.Main) { setStatus("正在登录…") }
                    val api = MediaServerFactory.create(
                        kind = kind,
                        baseUrl = server,
                        token = null,
                        deviceId = deviceId,
                    )
                    val auth = api.authenticate(user, pass)
                    val token = auth.accessToken
                    val uid = auth.user?.id
                    if (token.isNullOrEmpty() || uid.isNullOrEmpty()) {
                        throw IllegalStateException("服务器没有返回登录凭证")
                    }
                    var deviceNote: String? = null
                    runCatching { api.resume(uid, 1) }.onFailure { e ->
                        if (e is EmbyException && e.isDeviceRejected) deviceNote = e.message
                    }
                    LoginResult(token, uid, deviceNote, kind)
                }

                val (token, uid, deviceNote, serverKind) = result
                App.session.saveLogin(server, token, uid, user, serverKind.name)
                App.repo.invalidate()

                if (deviceNote != null) {
                    setBusy(false, "$deviceNote\n设备 ID：${App.session.deviceId}")
                    btnLogin.postDelayed({ goHome() }, 1600L)
                } else {
                    setBusy(false, "登录成功")
                    goHome()
                }
            } catch (e: Throwable) {
                setBusy(false, friendlyError(e))
                etPass.requestFocus()
                etPass.showIme(200L)
            }
        }
    }

    private fun goHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun setBusy(value: Boolean, text: String) {
        busy = value
        // 不用 isEnabled=false：按钮这时正拿着焦点，禁用它会把焦点甩给密码框，
        // autoIme 立刻又把键盘弹回来，刚收起来的键盘白收了。
        btnLogin.text = if (value) "正在登录…" else "登录"
        btnLogin.alpha = if (value) 0.55f else 1f
        if (value) pbStatus.show() else pbStatus.hide()
        setStatus(text)
    }

    private fun setStatus(text: String) {
        tvStatus.text = text
        if (text.isEmpty()) tvStatus.hide() else tvStatus.show()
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
