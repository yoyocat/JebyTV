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

    companion object {
        const val EXTRA_ADD = "add_account"
        const val EXTRA_EXPIRED = "auth_expired"
    }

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
    private var addMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        addMode = intent?.getBooleanExtra(EXTRA_ADD, false) == true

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
        etUser.setText(if (addMode) "" else App.session.lastUserName)

        etServer.autoIme()
        etUser.autoIme()
        etPass.autoIme()

        btnLogin.tvFocusScale(1.04f)
        btnLogin.setOnClickListener { doLogin() }
        etPass.setOnEditorActionListener { _, _, _ ->
            doLogin()
            true
        }

        if (addMode) setStatus(getString(R.string.login_add_hint))

        when {
            App.session.server.isEmpty() -> etServer.requestFocus()
            addMode -> etUser.requestFocus()
            etPass.text.isEmpty() && etUser.text.isNotEmpty() -> etPass.requestFocus()
            else -> etUser.requestFocus()
        }

        if (intent?.getBooleanExtra(EXTRA_EXPIRED, false) == true) {
            setStatus(getString(R.string.login_expired_hint))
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
                    setStatus(getString(R.string.login_signing_in))
                } else {
                    toast(getString(R.string.login_synced))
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
            setStatus(getString(R.string.login_need_server))
            etServer.requestFocus()
            etServer.showIme(0L)
            return
        }
        if (user.isEmpty()) {
            setStatus(getString(R.string.login_need_user))
            etUser.requestFocus()
            etUser.showIme(0L)
            return
        }

        etPass.hideIme()
        setBusy(true, getString(R.string.login_connecting))

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val deviceId = App.session.deviceId
                    val detected = MediaServerFactory.detectKind(
                        baseUrl = server,
                        token = null,
                        deviceId = deviceId,
                    )
                    withContext(Dispatchers.Main) { setStatus(getString(R.string.login_signing_in)) }
                    signIn(detected, server, user, pass, deviceId)
                }

                val (token, uid, deviceNote, serverKind) = result
                App.session.saveLogin(server, token, uid, user, serverKind.name)
                App.repo.invalidate()

                if (deviceNote != null) {
                    setBusy(false, getString(R.string.login_device_note, deviceNote, App.session.deviceId))
                    btnLogin.postDelayed({ leave() }, 1600L)
                } else {
                    setBusy(false, getString(R.string.login_ok))
                    leave()
                }
            } catch (e: Throwable) {
                setBusy(false, friendlyError(e))
                if (e is EmbyException && e.status == 401) {
                    etPass.requestFocus()
                    etPass.selectAll()
                    etPass.showIme(200L)
                } else {
                    btnLogin.requestFocus()
                }
            }
        }
    }

    private suspend fun signIn(
        detected: ServerProfile.Kind,
        server: String,
        user: String,
        pass: String,
        deviceId: String,
    ): LoginResult {
        val candidates = if (detected == ServerProfile.Kind.UNKNOWN) {
            listOf(ServerProfile.Kind.EMBY, ServerProfile.Kind.JELLYFIN)
        } else {
            listOf(detected)
        }
        var last: EmbyException? = null
        for (kind in candidates) {
            try {
                return signInAs(kind, server, user, pass, deviceId)
            } catch (e: EmbyException) {
                if (e.status != 400 && e.status != 401 && e.status != 404) throw e
                last = e
            }
        }
        throw last ?: IllegalStateException(getString(R.string.login_no_token))
    }

    private suspend fun signInAs(
        kind: ServerProfile.Kind,
        server: String,
        user: String,
        pass: String,
        deviceId: String,
    ): LoginResult {
        val api = MediaServerFactory.create(kind, server, null, deviceId)
        val auth = api.authenticate(user, pass)
        val token = auth.accessToken
        val uid = auth.user?.id
        if (token.isNullOrEmpty() || uid.isNullOrEmpty()) {
            throw IllegalStateException(getString(R.string.login_no_token))
        }
        var deviceNote: String? = null
        runCatching { api.resume(uid, 1) }.onFailure { e ->
            if (e is EmbyException && e.isDeviceRejected) deviceNote = e.message
        }
        return LoginResult(token, uid, deviceNote, kind)
    }

    private fun leave() {
        if (addMode) finish() else goHome()
    }

    private fun goHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun setBusy(value: Boolean, text: String) {
        busy = value
        btnLogin.text = if (value) getString(R.string.login_signing_in) else getString(R.string.login_action)
        btnLogin.alpha = if (value) 0.55f else 1f
        if (value) pbStatus.show() else pbStatus.hide()
        setStatus(text)
    }

    private fun setStatus(text: String) {
        tvStatus.text = text
        if (text.isEmpty()) tvStatus.hide() else tvStatus.show()
    }

    private fun friendlyError(e: Throwable): String = when {
        e is EmbyException && e.status == 401 -> getString(R.string.login_bad_credentials)
        e is EmbyException -> e.message
        e is java.net.UnknownHostException -> getString(R.string.login_host_not_found)
        e is java.net.SocketTimeoutException -> getString(R.string.login_no_route)
        e is javax.net.ssl.SSLException -> getString(R.string.login_tls_failed)
        else -> getString(R.string.login_failed, e.message ?: e.javaClass.simpleName)
    }
}
