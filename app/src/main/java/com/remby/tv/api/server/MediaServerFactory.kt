package com.remby.tv.api.server

import com.remby.tv.api.EmbyClient
import com.remby.tv.api.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.util.concurrent.TimeUnit

object MediaServerFactory {

    private const val PROBE_TRIES = 2
    private const val PROBE_TIMEOUT_SEC = 4L

    suspend fun detectKind(
        baseUrl: String,
        token: String?,
        deviceId: String,
        deviceName: String = "remby",
    ): ServerProfile.Kind = withContext(Dispatchers.IO) {
        val client = EmbyClient(baseUrl, token, deviceId, deviceName)
        repeat(PROBE_TRIES) { attempt ->
            val product = probeProduct(client, attempt) ?: return@repeat
            return@withContext if (product.contains("jellyfin", true)) {
                ServerProfile.Kind.JELLYFIN
            } else {
                ServerProfile.Kind.EMBY
            }
        }
        ServerProfile.Kind.UNKNOWN
    }

    private fun probeProduct(client: EmbyClient, attempt: Int): String? {
        val timeout = PROBE_TIMEOUT_SEC + attempt * 3L
        val probeClient = client.http.newBuilder()
            .connectTimeout(timeout, TimeUnit.SECONDS)
            .readTimeout(timeout, TimeUnit.SECONDS)
            .callTimeout(timeout + 1, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(client.absolute("/System/Info/Public"))
            .header("User-Agent", Net.UA)
            .get()
            .build()
        return runCatching {
            probeClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val text = resp.body?.string().orEmpty()
                runCatching {
                    Json.parseToJsonElement(text).jsonObject["ProductName"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()
            }
        }.getOrNull()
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
