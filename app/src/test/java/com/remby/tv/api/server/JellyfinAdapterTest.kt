package com.remby.tv.api.server

import com.remby.tv.api.model.BaseItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JellyfinAdapterTest {

    @Test
    fun `profile describes jellyfin semantics`() {
        val adapter = JellyfinAdapter(baseUrl = "https://example.invalid")

        assertEquals(ServerProfile.Kind.JELLYFIN, adapter.profile.kind)
        assertFalse(adapter.profile.imageTagRequired)
        assertEquals(
            ServerProfile.DirectStreamUrl.PREFER_SERVER_THEN_CONSTRUCT,
            adapter.profile.directStreamUrl,
        )
    }

    @Test
    fun `stream url uses jellyfin static path`() {
        val adapter = JellyfinAdapter(
            baseUrl = "https://example.invalid",
            token = "tok",
            deviceId = "dev",
        )

        val url = adapter.streamUrl(
            itemId = "item",
            mediaSourceId = "src",
            container = "mkv",
            playSessionId = "sess",
            token = "tok",
        )

        assertTrue(url.startsWith("https://example.invalid/Videos/item/stream.mkv?Static=true"))
        assertTrue(url.contains("MediaSourceId=src"))
        assertTrue(url.contains("DeviceId=dev"))
        assertTrue(url.contains("PlaySessionId=sess"))
        assertTrue(url.contains("api_key=tok"))
    }

    @Test
    fun `poster url works without image tag`() {
        val adapter = JellyfinAdapter(baseUrl = "https://example.invalid")

        assertEquals(
            "https://example.invalid/Items/i/Images/Primary?quality=88&maxHeight=320",
            adapter.posterUrl(BaseItem(id = "i"), maxHeight = 320),
        )
    }

    @Test
    fun `factory creates requested adapter`() {
        assertTrue(
            MediaServerFactory.create(
                kind = ServerProfile.Kind.JELLYFIN,
                baseUrl = "https://example.invalid",
                token = null,
                deviceId = "dev",
            ) is JellyfinAdapter,
        )
        assertTrue(
            MediaServerFactory.create(
                kind = ServerProfile.Kind.EMBY,
                baseUrl = "https://example.invalid",
                token = null,
                deviceId = "dev",
            ) is EmbyAdapter,
        )
        assertTrue(
            MediaServerFactory.create(
                kind = ServerProfile.Kind.UNKNOWN,
                baseUrl = "https://example.invalid",
                token = null,
                deviceId = "dev",
            ) is EmbyAdapter,
        )
    }
}
