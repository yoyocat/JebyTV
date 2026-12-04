package com.remby.tv.api.server

import com.remby.tv.api.model.BaseItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmbyAdapterTest {

    @Test
    fun `default profile describes current behavior`() {
        val profile = ServerProfile()
        assertEquals(ServerProfile.Kind.EMBY, profile.kind)
        assertFalse(profile.supportsTranscoding)
        assertTrue(profile.imageTagRequired)
    }

    @Test
    fun `stream url keeps existing construction rules`() {
        val adapter = EmbyAdapter(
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

        assertTrue(url.contains("/emby/videos/item/original.mkv"))
        assertTrue(url.contains("DeviceId=dev"))
        assertTrue(url.contains("MediaSourceId=src"))
        assertTrue(url.contains("PlaySessionId=sess"))
        assertTrue(url.contains("api_key=tok"))
    }

    @Test
    fun `poster url still requires image tag`() {
        val adapter = EmbyAdapter(baseUrl = "https://example.invalid")

        assertNull(adapter.posterUrl(BaseItem(id = "i")))

        val url = adapter.posterUrl(
            item = BaseItem(id = "i", imageTags = mapOf("Primary" to "t")),
            maxHeight = 320,
        )
        assertEquals(
            "https://example.invalid/Items/i/Images/Primary?tag=t&quality=88&maxHeight=320",
            url,
        )
    }
}
