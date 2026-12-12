package com.remby.tv.api.server

import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JellyfinAdapterTest {

    @Test
    fun `profile describes jellyfin semantics`() {
        val adapter = JellyfinAdapter(baseUrl = "https://example.invalid", deviceId = "dev")

        assertEquals(ServerProfile.Kind.JELLYFIN, adapter.profile.kind)
        assertFalse(adapter.profile.imageTagRequired)
        assertEquals("ApiKey", adapter.profile.tokenQueryParam)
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

        assertTrue(url.startsWith("https://example.invalid/Videos/item/stream.mkv?static=true"))
        assertTrue(url.contains("MediaSourceId=src"))
        assertTrue(url.contains("DeviceId=dev"))
        assertTrue(url.contains("PlaySessionId=sess"))
        assertTrue(url.contains("ApiKey=tok"))
        assertFalse(url.contains("api_key="))
    }

    @Test
    fun `stream url omits unknown container instead of guessing mkv`() {
        val adapter = JellyfinAdapter(baseUrl = "https://example.invalid", deviceId = "dev")

        val url = adapter.streamUrl(
            itemId = "item",
            mediaSourceId = "src",
            container = null,
            playSessionId = null,
            token = null,
        )

        assertTrue(url.startsWith("https://example.invalid/Videos/item/stream?static=true"))
    }

    @Test
    fun `source url prefers server value then falls back`() {
        val adapter = JellyfinAdapter(baseUrl = "https://example.invalid", deviceId = "dev")

        val fromServer = MediaSource(id = "src", directStreamUrl = "/Videos/src/stream.mp4")
        assertEquals(
            "/Videos/src/stream.mp4",
            adapter.sourceUrl(fromServer, itemId = "item", playSessionId = null, token = null),
        )

        val constructed = adapter.sourceUrl(
            MediaSource(id = "src", container = "mp4"),
            itemId = "item",
            playSessionId = null,
            token = null,
        )
        assertTrue(constructed.startsWith("https://example.invalid/Videos/item/stream.mp4"))
    }

    @Test
    fun `subtitle url uses the jellyfin token parameter`() {
        val adapter = JellyfinAdapter(
            baseUrl = "https://example.invalid",
            token = "tok",
            deviceId = "dev",
        )

        val url = adapter.subtitleUrl(
            itemId = "item",
            mediaSourceId = "src",
            index = 4,
            format = "srt",
            token = "tok",
        )

        assertEquals("https://example.invalid/Videos/item/src/Subtitles/4/Stream.srt?ApiKey=tok", url)
    }

    @Test
    fun `poster url works without image tag`() {
        val adapter = JellyfinAdapter(baseUrl = "https://example.invalid", deviceId = "dev")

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
