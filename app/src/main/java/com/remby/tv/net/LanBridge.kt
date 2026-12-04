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

/**
 * 局域网小桥：在电视上起一个**只服务一个页面**的 HTTP 服务，
 * 手机扫二维码打开这个页面，填完提交，数据就回到电视上。
 *
 * 为什么要在电视上起服务：遥控器输入密码、输片名是这套 UI 最难受的地方。
 * 手机有键盘，而且是大家熟悉的东西。不走公网、不需要装 App，
 * 手机浏览器打开就行。
 *
 * 安全边界：
 *  - 只监听局域网（拿不到内网 IP 就不启动，二维码也不显示）
 *  - URL 里带一次性随机 token，路径不对一律 404。别人在同一个 WiFi 下
 *    猜不到这个地址
 *  - 生命周期跟着界面走：离开登录页 / 搜索页就关掉
 *
 * 这是家用局域网，不是公网服务，别拿它存东西。
 */
class LanBridge {

    enum class Mode { LOGIN, SEARCH }

    @Volatile private var socket: ServerSocket? = null
    @Volatile private var running = false

    var mode: Mode = Mode.LOGIN
        private set

    /** 一次性随机令牌，拼在 URL 里当路径 */
    var token: String = ""
        private set

    var port: Int = 0
        private set

    /** 电视的局域网 IP；null = 这台机器没有可用内网地址，二维码不该显示 */
    var serverIp: String? = null
        private set

    private var prefillServer = ""

    /**
     * 收到表单的回调：字段名 → 值。
     *
     * ★ 在**后台线程**调用，改 UI 要自己切回主线程。
     */
    @Volatile var onSubmit: ((Map<String, String>) -> Unit)? = null

    /** 二维码要编码的地址；拿不到就返回 null */
    val url: String?
        get() {
            val ip = serverIp ?: return null
            if (port <= 0 || token.isEmpty()) return null
            return "http://$ip:$port/$token"
        }

    /** 服务是不是真的在监听。界面用它判断要不要重新起一个 */
    val active: Boolean get() = running && port > 0

    /** 同步：界面线程 stop() 和 IO 线程 start() 会撞车（见 HomeActivity 的二维码协程） */
    @Synchronized
    fun start(mode: Mode, prefillServer: String = ""): Boolean {
        stop()
        this.mode = mode
        this.prefillServer = prefillServer

        val ip = lanIp() ?: return false
        serverIp = ip
        token = randomToken()

        // 端口交给系统分配：不跟别的 App 抢，也不会出现"8765 被占用"这种坑。
        // 绑具体的内网地址而不是 0.0.0.0 —— 后者会把 4G / 热点这类网卡也一起监听
        val ss = try {
            ServerSocket(0, 4, InetAddress.getByName(ip))
        } catch (e: Throwable) {
            // 有些电视的网卡不允许绑具体地址，退回通配，功能优先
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
                    // 单个请求出错不能把整个服务带崩：手机那边重试一次就好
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

    // ------------------------------------------------------------ 请求处理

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

        // 路径必须带 token。打开根路径的人多半是手动输 IP，给一句人话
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

            // 先把页面回给手机，再去处理 —— 手机不用等电视登录完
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
        // 密码错了要能就地改，别逼着回电视重新扫码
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

    // ------------------------------------------------------------ HTTP 细节

    /**
     * 读到 \r\n\r\n 为止。
     *
     * ★ 不能每读一个字节就 toByteArray() —— 那是 O(n²)：一个 16KB 的头要复制
     *   约 128MB 内存，而这是每个手机请求都要走一遍的热路径。
     *   用一个 4 字节的滚动窗口判断结尾就行。
     */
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
            // 状态行别一律写 OK：404 响应写 "404 OK" 是自相矛盾的，
            // 手机浏览器的开发者工具里看着像服务端坏了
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

    // ------------------------------------------------------------ 杂项

    private fun randomToken(): String {
        val b = ByteArray(6)
        SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    /**
     * 找电视的局域网地址。
     * 优先 wlan / eth 这类真实网卡 —— 电视上常有一堆虚拟网卡（p2p、rmnet），
     * 取错了手机就连不上。
     */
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
