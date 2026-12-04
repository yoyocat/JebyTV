package com.remby.tv.ui.login

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.EmbyException
import com.remby.tv.api.server.MediaServerFactory
import com.remby.tv.api.server.ServerProfile
import com.remby.tv.net.LanBridge
import com.remby.tv.ui.common.autoIme
import com.remby.tv.ui.common.dp
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.qrBitmap
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.toast
import com.remby.tv.ui.common.tvFocusScale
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
    private lateinit var qrBlock: View
    private lateinit var ivQr: ImageView
    private lateinit var tvQrUrl: TextView

    /** 手机扫码那条路：电视上起个小服务，等手机把账号发过来 */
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
        qrBlock = findViewById(R.id.qrBlock)
        ivQr = findViewById(R.id.ivQr)
        tvQrUrl = findViewById(R.id.tvQrUrl)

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

        setupQrBridge()
    }

    override fun onResume() {
        super.onResume()
        startQr()
    }

    override fun onPause() {
        // 离开这个页面就把服务关掉，别让它在后台一直开着
        qrJob?.cancel()
        bridge.stop()
        super.onPause()
    }

    // ------------------------------------------------------------ 手机扫码

    private fun setupQrBridge() {
        bridge.onSubmit = { form ->
            // ★ 回调在后台线程，改 UI 必须切回来
            runOnUiThread {
                val s = form["server"].orEmpty().trim()
                val u = form["user"].orEmpty().trim()
                val p = form["pass"].orEmpty()

                if (s.isNotEmpty()) etServer.setText(normalizeServer(s))
                if (u.isNotEmpty()) etUser.setText(u)
                if (p.isNotEmpty()) etPass.setText(p)

                if (busy) {
                    // 电视这边正在登录，手机上又发了一次，忽略就好
                    setStatus("正在登录…")
                } else {
                    // 二维码不藏起来：密码错了还要能再扫一次，
                    // 而且藏掉之后左边表单会突然变宽，看着像界面跳了一下
                    toast("手机上填的账号已同步，正在登录")
                    doLogin()
                }
            }
        }
    }

    private fun startQr() {
        // 起服务要枚举网卡（NetworkInterface 是慢调用），生成二维码要跑一遍编码，
        // 都别压在主线程 —— 登录页是冷启动第一屏，这里顿一下最明显
        val prefill = normalizeServer(etServer.text.toString())
        val size = dp(196)
        qrJob?.cancel()
        qrJob = scope.launch {
            val url = try {
                withContext(Dispatchers.IO) {
                    if (bridge.start(LanBridge.Mode.LOGIN, prefillServer = prefill)) bridge.url else null
                }
            } catch (e: CancellationException) {
                // 取消时 start() 可能已经把端口打开了，补一刀
                bridge.stop()
                throw e
            }

            val bmp = if (url != null) {
                withContext(Dispatchers.Default) { qrBitmap(url, size) }
            } else {
                null
            }
            if (bmp == null) {
                // 拿不到内网 IP（没连网 / 只有虚拟网卡）就整块藏掉，表单自己会变宽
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
                    // 先用这次输入的服务端地址探测方言，不能复用 Repo 里可能过期的 adapter。
                    // 探测失败会回退 Emby，不会把用户卡在登录页。
                    val deviceId = App.session.deviceId
                    val kind = MediaServerFactory.detectKind(
                        baseUrl = server,
                        token = null,
                        deviceId = deviceId,
                    )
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
                    // 顺手验证一下设备是否在白名单里（失败的账号密码是对的，但设备没授权）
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
                    // 登录本身没问题，但设备没开通。先把 ID 亮出来 —— 老人找不到设置里的那一项，
                    // 让他照着屏幕念给服务商听就行
                    setStatus("$deviceNote\n设备 ID：${App.session.deviceId}")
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

    private fun setBusy(value: Boolean, text: String) {
        busy = value
        btnLogin.isEnabled = !value
        btnLogin.alpha = if (value) 0.5f else 1f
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
