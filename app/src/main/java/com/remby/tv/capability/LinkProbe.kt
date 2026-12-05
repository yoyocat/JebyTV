package com.remby.tv.capability

import android.util.Log
import com.remby.tv.api.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class LinkResult(
    val throughputMbps: Double,
    val rttMs: Long,
    val usable: Boolean,
)

/**
 * 端到端链路探测。
 *
 * 不测通用网速，而是向真实媒体地址发一个 Range 请求，
 * 得到对这条播放链路更有意义的吞吐与延迟估计。
 *
 * ★ 吞吐只统计「首字节之后」的传输时间。
 *   面板在海外，RTT 实测 205ms；如果把建连和 TTFB 算进分母，
 *   256KB 在千兆链路上也会被测成 9Mbps —— 于是缓冲被降到低带宽档、
 *   码率上限被压到探测值，好网络反而播得更差。这个坑踩过，别改回去。
 */
object LinkProbe {

    private const val TAG = "RembyTV"
    private const val PROBE_BYTES = 256 * 1024

    /** 传输时间过短时读数会被调度抖动放大，用一个下限兜住 */
    private const val MIN_TRANSFER_MS = 15L

    /** 局域网直连可能测出离谱的高值，夹一下再交给上层 */
    private const val MAX_MBPS = 1_000.0

    private val probeClient by lazy {
        Net.http.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            // 只测 256KB，8 秒够慢速链路读完；超时就当探测失败
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun probe(url: String, token: String?): LinkResult = withContext(Dispatchers.IO) {
        if (!isActive || url.isEmpty()) return@withContext LinkResult(0.0, 0L, false)

        val safeUrl = url.substringBefore('?')
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-${PROBE_BYTES - 1}")
            .header("User-Agent", Net.UA)
            .apply { token?.takeIf { it.isNotEmpty() }?.let { header("X-Emby-Token", it) } }
            .get()
            .build()

        try {
            probeClient.newCall(request).execute().use { resp ->
                // 建连 + 请求 + 首字节：这才是"延迟"，不进吞吐的分母
                val ttfbMs = (resp.receivedResponseAtMillis - resp.sentRequestAtMillis)
                    .coerceAtLeast(1L)
                if (!resp.isSuccessful) {
                    Log.w(TAG, "link probe http=${resp.code} ttfb=${ttfbMs}ms url=$safeUrl")
                    return@withContext LinkResult(0.0, ttfbMs, false)
                }
                val body = resp.body
                if (body == null) {
                    Log.w(TAG, "link probe empty body ttfb=${ttfbMs}ms url=$safeUrl")
                    return@withContext LinkResult(0.0, ttfbMs, false)
                }

                val startedAt = System.nanoTime()
                var bytes = 0L
                body.byteStream().use { stream ->
                    val buf = ByteArray(16 * 1024)
                    while (isActive) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        bytes += n
                        if (bytes >= PROBE_BYTES) break
                    }
                }
                val transferMs = ((System.nanoTime() - startedAt) / 1_000_000L)
                    .coerceAtLeast(MIN_TRANSFER_MS)
                val mbps = (bytes * 8.0 / (transferMs / 1000.0) / 1_000_000.0)
                    .coerceIn(0.0, MAX_MBPS)

                Log.i(
                    TAG,
                    "link probe ${mbps.format()} Mbps ttfb=${ttfbMs}ms " +
                        "transfer=${transferMs}ms bytes=$bytes url=$safeUrl",
                )
                LinkResult(mbps, ttfbMs, bytes > 0)
            }
        } catch (e: IOException) {
            Log.w(TAG, "link probe failed ${e.javaClass.simpleName}: ${e.message} url=$safeUrl")
            LinkResult(0.0, 0L, false)
        }
    }

    private fun Double.format(): String = String.format(Locale.US, "%.1f", this)
}
