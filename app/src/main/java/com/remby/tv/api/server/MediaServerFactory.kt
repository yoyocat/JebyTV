package com.remby.tv.api.server

import android.util.Log
import com.remby.tv.api.EmbyClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 服务端方言探测与适配器创建。
 *
 * 探测失败一律回退 Emby，避免把用户卡在启动阶段。
 */
object MediaServerFactory {

    private const val TAG = "RembyTV"

    suspend fun detectKind(
        baseUrl: String,
        token: String?,
        deviceId: String,
        deviceName: String = "remby",
    ): ServerProfile.Kind = withContext(Dispatchers.IO) {
        val client = EmbyClient(baseUrl, token, deviceId, deviceName)
        val probeClient = client.http.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(client.absolute("/System/Info/Public"))
            .header("User-Agent", com.remby.tv.api.Net.UA)
            .get()
            .build()
        runCatching {
            probeClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val text = resp.body?.string().orEmpty()
                val product = runCatching {
                    Json.parseToJsonElement(text).jsonObject["ProductName"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                product
            }
        }.getOrNull().let { product ->
            Log.i(TAG, "server product=${product ?: "unknown"}")
            if (product?.contains("jellyfin", true) == true) {
                ServerProfile.Kind.JELLYFIN
            } else {
                ServerProfile.Kind.EMBY
            }
        }
    }

    fun create(
        kind: ServerProfile.Kind,
        baseUrl: String,
        token: String?,
        deviceId: String,
        deviceName: String = "remby",
    ): MediaServer = when (kind) {
        ServerProfile.Kind.JELLYFIN -> JellyfinAdapter(baseUrl, token, deviceId, deviceName)
        else -> EmbyAdapter(baseUrl, token, deviceId, deviceName)
    }
}
