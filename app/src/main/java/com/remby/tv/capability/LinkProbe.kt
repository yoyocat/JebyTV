package com.remby.tv.capability

import android.util.Log
import com.remby.tv.api.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException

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
 */
object LinkProbe {

    private const val TAG = "RembyTV"
    private const val PROBE_BYTES = 256 * 1024

    private val probeClient by lazy {
        Net.http.newBuilder()
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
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

        val start = System.nanoTime()
        try {
            probeClient.newCall(request).execute().use { resp ->
                val elapsedMs = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
                if (!resp.isSuccessful) {
                    Log.w(TAG, "link probe http=${resp.code} url=$safeUrl")
                    return@withContext LinkResult(0.0, elapsedMs, false)
                }
                var bytes = 0L
                resp.body?.byteStream()?.use { stream ->
                    val buf = ByteArray(16 * 1024)
                    while (isActive) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        bytes += n
                        if (bytes >= PROBE_BYTES) break
                    }
                }
                val seconds = elapsedMs / 1000.0
                val mbps = if (bytes > 0 && seconds > 0) bytes * 8.0 / seconds / 1_000_000.0 else 0.0
                Log.i(TAG, "link probe ${mbps.format()} Mbps rtt=${elapsedMs}ms bytes=$bytes url=$safeUrl")
                LinkResult(mbps, elapsedMs, mbps > 0.0)
            }
        } catch (e: IOException) {
            Log.w(TAG, "link probe failed ${e.javaClass.simpleName}: ${e.message} url=$safeUrl")
            LinkResult(0.0, 0L, false)
        }
    }

    private fun Double.format(): String = String.format(java.util.Locale.US, "%.1f", this)
}
