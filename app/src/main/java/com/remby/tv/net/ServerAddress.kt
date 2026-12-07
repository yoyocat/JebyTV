package com.remby.tv.net

import java.util.Locale

object ServerAddress {

    /**
     * 补全协议头，去掉结尾斜杠。
     *
     * 没写协议头时不能一律补 https：家里跑的 Emby / Jellyfin 默认就是 `http://IP:8096`，
     * 补成 https 会直接 SSL 失败，而用户只是少打了几个字符。
     */
    fun normalize(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) {
            s = (if (isPrivateHost(s)) "http://" else "https://") + s
        }
        return s.trimEnd('/')
    }

    fun isPrivateHost(raw: String): Boolean {
        val host = raw.substringAfter("://", raw)
            .substringBefore('/')
            .substringBefore(':')
            .lowercase(Locale.US)
        if (host == "localhost" || host == "127.0.0.1") return true
        if (host.startsWith("192.168.") || host.startsWith("10.")) return true
        if (host.startsWith("172.")) {
            val second = host.split('.').getOrNull(1)?.toIntOrNull() ?: return false
            return second in 16..31
        }
        return false
    }
}
