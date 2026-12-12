package com.remby.tv.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmbyClientTest {

    @Test
    fun `emby keeps the legacy header set`() {
        val request = EmbyClient("https://example.invalid", "tok", "dev").builder("/Items").build()

        assertNull(request.header("Authorization"))
        assertEquals("tok", request.header("X-Emby-Token"))
        assertEquals(
            "MediaBrowser Client=\"Emby\", Device=\"remby\", DeviceId=\"dev\", Version=\"4.8.0.80\", Token=\"tok\"",
            request.header("X-Emby-Authorization"),
        )
    }

    @Test
    fun `modern auth also sends the standard header`() {
        val request = EmbyClient(
            baseUrl = "https://example.invalid",
            token = "tok",
            deviceId = "dev",
            clientName = "JebyTV",
            clientVersion = "9.9",
            modernAuth = true,
        ).builder("/Items").build()

        assertEquals(
            "MediaBrowser Client=\"JebyTV\", Device=\"remby\", DeviceId=\"dev\", Version=\"9.9\", Token=\"tok\"",
            request.header("Authorization"),
        )
        assertNotNull(request.header("X-Emby-Authorization"))
    }

    @Test
    fun `anonymous request carries no token`() {
        val request = EmbyClient("https://example.invalid", null, "dev")
            .builder("/System/Info/Public")
            .build()

        assertNull(request.header("X-Emby-Token"))
        assertEquals(
            "MediaBrowser Client=\"Emby\", Device=\"remby\", DeviceId=\"dev\", Version=\"4.8.0.80\"",
            request.header("X-Emby-Authorization"),
        )
    }

    @Test
    fun `stream url uses the requested token parameter name`() {
        val client = EmbyClient("https://example.invalid", "tok", "dev")

        val legacy = client.streamUrl("item", "src", "mkv", "sess", "tok")
        val modern = client.streamUrl("item", "src", "mkv", "sess", "tok", tokenQueryParam = "ApiKey")

        assertTrue(legacy.endsWith("api_key=tok"))
        assertTrue(modern.endsWith("ApiKey=tok"))
    }

    @Test
    fun `subtitle url points at the stream endpoint`() {
        val client = EmbyClient("https://example.invalid", "tok", "dev")

        assertEquals(
            "https://example.invalid/Videos/item/src/Subtitles/3/Stream.srt?api_key=tok",
            client.subtitleUrl("item", "src", 3, "srt", "tok"),
        )
    }

    @Test
    fun `subtitle url honours the token parameter name`() {
        val client = EmbyClient("https://example.invalid", "tok", "dev")

        val modern = client.subtitleUrl("item", "src", 3, "ass", "tok", tokenQueryParam = "ApiKey")

        assertEquals("https://example.invalid/Videos/item/src/Subtitles/3/Stream.ass?ApiKey=tok", modern)
    }

    @Test
    fun `subtitle url drops the query when there is no token`() {
        val client = EmbyClient("https://example.invalid", null, "dev")

        assertEquals(
            "https://example.invalid/Videos/item/src/Subtitles/1/Stream.vtt",
            client.subtitleUrl("item", "src", 1, "vtt", null),
        )
    }
}
