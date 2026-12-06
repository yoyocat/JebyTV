package com.remby.tv.net

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import kotlin.concurrent.thread

class LanBridge {

    enum class Mode { LOGIN, SEARCH }

    @Volatile private var socket: ServerSocket? = null
    @Volatile private var running = false

    var mode: Mode = Mode.LOGIN
        private set

    var token: String = ""
        private set

    var port: Int = 0
        private set

    var serverIp: String? = null
        private set

    private var prefillServer = ""

    @Volatile var onSubmit: ((Map<String, String>) -> Unit)? = null

    val url: String?
        get() {
            val ip = serverIp ?: return null
            if (port <= 0 || token.isEmpty()) return null
            return "http://$ip:$port/$token"
        }

    val active: Boolean get() = running && port > 0

    @Synchronized
    fun start(mode: Mode, prefillServer: String = ""): Boolean {
        stop()
        this.mode = mode
        this.prefillServer = prefillServer

        val ip = lanIp() ?: return false
        serverIp = ip
        token = randomToken()

        val ss = try {
            ServerSocket(0, 4, InetAddress.getByName(ip))
        } catch (e: Throwable) {
            runCatching { ServerSocket(0) }.getOrNull() ?: return false
        }
        socket = ss
        port = ss.localPort
        running = true

        thread(name = "lan-bridge", isDaemon = true) {
            while (running) {
                val c = try {
                    ss.accept()
                } catch (e: Throwable) {
                    break
                }
                try {
                    handle(c)
                } catch (e: Throwable) {
                } finally {
                    runCatching { c.close() }
                }
            }
        }
        return true
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { socket?.close() }
        socket = null
        port = 0
    }

    private fun handle(c: Socket) {
        c.soTimeout = 8000
        val inp = c.getInputStream()
        val out = c.getOutputStream()

        val head = readHead(inp) ?: return respond(out, 400, page("出错了", errorBody("请求不完整")))
        val lines = head.split("\r\n")
        val parts = lines.firstOrNull()?.split(" ") ?: return
        if (parts.size < 2) return respond(out, 400, page("出错了", errorBody("请求格式不对")))

        val method = parts[0].uppercase()
        val path = parts[1].substringBefore('?')

        if (path == "/") {
            return respond(out, 404, page("请扫码", errorBody("请用电视上显示的二维码打开这个页面")))
        }
        if (path != "/$token") {
            return respond(out, 404, page("链接已失效", errorBody("回电视上重新扫一次二维码")))
        }

        if (method == "POST") {
            val len = headerValue(lines, "content-length")?.toIntOrNull() ?: 0
            if (len > 64 * 1024) return respond(out, 413, page("出错了", errorBody("内容太长")))
            val form = parseForm(readBody(inp, len))

            respond(out, 200, donePage())
            runCatching { onSubmit?.invoke(form) }
            return
        }

        val html = when (mode) {
            Mode.LOGIN -> loginPage()
            Mode.SEARCH -> searchPage()
        }
        respond(out, 200, html)
    }

    private fun donePage(): String = when (mode) {
        Mode.LOGIN -> page(
            "已发送",
            """
            <h1>已发送</h1>
            <p class="sub">电视正在登录，可以关掉这个页面了。</p>
            <p class="tip">如果电视提示账号密码不对，<a href="/$token">点这里重填</a>。</p>
            """.trimIndent()
        )

        Mode.SEARCH -> page(
            "已发送",
            """
            <h1>已发送</h1>
            <p class="sub">电视上正在搜索，可以关掉这个页面了。</p>
            <p class="tip"><a href="/$token">再搜一个</a></p>
            """.trimIndent()
        )
    }

    private fun loginPage(): String = page(
        "RembyTV 账号",
        buildString {
            append("<h1>RembyTV</h1>")
            append("<p class=\"sub\">在手机上填好，电视上直接登录</p>")
            append("<form method=\"post\" action=\"/$token\">")

            append("<label>服务器地址</label>")
            append("<input name=\"server\" value=\"${esc(prefillServer)}\" ")
            append("autocapitalize=\"off\" autocorrect=\"off\" spellcheck=\"false\">")

            append("<label>用户名</label>")
            append("<input name=\"user\" ")
            append("autocapitalize=\"off\" autocorrect=\"off\" spellcheck=\"false\">")

            append("<label>密码</label>")
            append("<input id=\"p\" name=\"pass\" type=\"password\" ")
            append("autocapitalize=\"off\" autocorrect=\"off\" spellcheck=\"false\">")

            append("<div class=\"row\">")
            append("<input id=\"show\" type=\"checkbox\" ")
            append("onchange=\"document.getElementById('p').type=this.checked?'text':'password'\">")
            append("<label for=\"show\" class=\"inline\">显示密码</label></div>")

            append("<button>发送到电视</button>")
            append("</form>")
        }
    )

    private fun searchPage(): String = page(
        "在电视上搜索",
        buildString {
            append("<h1>在电视上搜索</h1>")
            append("<p class=\"sub\">打片名，拼音也行</p>")
            append("<form method=\"post\" action=\"/$token\">")
            append("<label>片名</label>")
            append("<input name=\"q\" autofocus ")
            append("autocapitalize=\"off\" autocorrect=\"off\" spellcheck=\"false\">")
            append("<button>在电视上搜索</button>")
            append("</form>")
        }
    )

    private fun errorBody(msg: String) =
        "<h1>打不开</h1><p class=\"sub\">${esc(msg)}</p>"

    private fun readHead(inp: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var tail = 0
        while (true) {
            val b = inp.read()
            if (b < 0) return null
            buf.write(b)
            tail = (tail shl 8) or b
            if (buf.size() >= 4 && tail == 0x0D0A0D0A) {
                return String(buf.toByteArray(), Charsets.UTF_8)
            }
            if (buf.size() > 16384) return null
        }
    }

    private fun readBody(inp: InputStream, len: Int): String {
        if (len <= 0) return ""
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val r = inp.read(buf, off, len - off)
            if (r < 0) break
            off += r
        }
        return String(buf, 0, off, Charsets.UTF_8)
    }

    private fun headerValue(lines: List<String>, name: String): String? {
        for (l in lines) {
            val i = l.indexOf(':')
            if (i <= 0) continue
            if (l.substring(0, i).trim().equals(name, ignoreCase = true)) {
                return l.substring(i + 1).trim()
            }
        }
        return null
    }

    private fun parseForm(body: String): Map<String, String> {
        val map = HashMap<String, String>()
        if (body.isEmpty()) return map
        for (pair in body.split('&')) {
            if (pair.isEmpty()) continue
            val i = pair.indexOf('=')
            val k = if (i < 0) pair else pair.substring(0, i)
            val v = if (i < 0) "" else pair.substring(i + 1)
            map[decode(k)] = decode(v)
        }
        return map
    }

    private fun decode(s: String): String =
        runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun respond(out: OutputStream, code: Int, html: String) {
        val body = html.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason(code)).append("\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        out.write(head.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    private fun reason(code: Int): String = when (code) {
        200 -> "OK"
        400 -> "Bad Request"
        404 -> "Not Found"
        413 -> "Payload Too Large"
        else -> "Error"
    }

    private fun randomToken(): String {
        val b = ByteArray(6)
        SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    private fun lanIp(): String? = try {
        val candidates = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { nif ->
                nif.inetAddresses.toList()
                    .filterIsInstance<Inet4Address>()
                    .filter { it.isSiteLocalAddress }
                    .map { nif.name.orEmpty() to it.hostAddress }
            }
        val real = candidates.firstOrNull { (name, _) ->
            name.startsWith("wlan") || name.startsWith("eth")
        }
        (real ?: candidates.firstOrNull())?.second
    } catch (e: Throwable) {
        null
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun page(title: String, body: String): String = """
<!doctype html>
<html lang="zh">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>$title</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;padding:26px 18px 48px;background:#141414;color:#EDEDED;
     font:16px/1.55 -apple-system,"PingFang SC","Microsoft YaHei",sans-serif}
h1{font-size:21px;margin:0 0 4px;color:#FFD24A}
.sub{color:#9A9A9A;font-size:14px;margin:0 0 20px}
label{display:block;font-size:14px;color:#9A9A9A;margin:18px 0 6px}
label.inline{margin:0;color:#EDEDED;font-size:15px}
input{width:100%;padding:15px 14px;font-size:17px;color:#EDEDED;background:#1F1F1F;
      border:1px solid #3A3A3A;border-radius:10px}
input:focus{outline:none;border-color:#FFD24A}
button{width:100%;margin-top:28px;padding:17px;font-size:18px;font-weight:600;
       color:#141414;background:#FFD24A;border:0;border-radius:12px}
button:active{background:#E0B840}
.row{display:flex;align-items:center;gap:10px;margin-top:14px}
.row input[type=checkbox]{width:22px;height:22px;flex:0 0 auto}
.tip{margin-top:20px;font-size:13px;color:#6E6E6E}
a{color:#FFD24A}
</style>
</head>
<body>
$body
</body>
</html>
""".trimIndent()
}
