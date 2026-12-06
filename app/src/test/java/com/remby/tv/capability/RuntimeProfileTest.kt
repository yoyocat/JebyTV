package com.remby.tv.capability

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RuntimeProfileTest {

    private fun caps(
        api: Int,
        is64Bit: Boolean,
        memoryMb: Int,
    ) = DeviceCapabilities(
        apiLevel = api,
        is64Bit = is64Bit,
        memoryClassMb = memoryMb,
        codecsProvider = { setOf("video/hevc", "audio/mp4a-latm") },
    )

    @Test
    fun `old 32 bit device gets lite profile`() {
        val profile = RuntimeProfile.decide(caps(api = 23, is64Bit = false, memoryMb = 128))
        assertEquals(RuntimeProfile.LITE, profile)
        assertEquals(0.10, profile.imageCachePercent)
    }

    @Test
    fun `modern 64 bit device gets standard profile`() {
        val profile = RuntimeProfile.decide(caps(api = 30, is64Bit = true, memoryMb = 256))
        assertEquals(RuntimeProfile.STANDARD, profile)
        assertTrue(profile.bufferMaxMs > RuntimeProfile.LITE.bufferMaxMs)
    }

    @Test
    fun `low memory device stays lite even on newer api`() {
        val profile = RuntimeProfile.decide(caps(api = 33, is64Bit = true, memoryMb = 96))
        assertEquals(RuntimeProfile.LITE, profile)
    }

    @Test
    fun `codec enumeration is deferred until first use`() {
        var called = 0
        val caps = DeviceCapabilities(
            apiLevel = 23,
            is64Bit = false,
            memoryClassMb = 96,
            codecsProvider = {
                called++
                setOf("video/avc", "video/hevc", "audio/mp4a-latm")
            },
        )

        RuntimeProfile.decide(caps)
        assertEquals(0, called)

        assertEquals(2, caps.videoCodecs.size)
        assertEquals(1, caps.audioCodecs.size)
        assertEquals(2, caps.videoCodecs.size)
        assertEquals(1, called)
    }

    @Test
    fun `hdr needs hevc and enough heap`() {
        val small = DeviceCapabilities(23, false, 96) { setOf("video/hevc") }
        assertFalse(small.supportsHdr)

        val big = DeviceCapabilities(30, true, 256) { setOf("video/hevc") }
        assertTrue(big.supportsHdr)
    }

    @Test
    fun `buffer budget follows real ram size`() {
        val tiny = RuntimeProfile.LITE.bufferBudgetBytes(256)
        val small = RuntimeProfile.LITE.bufferBudgetBytes(1024)
        val mid = RuntimeProfile.LITE.bufferBudgetBytes(1667)
        val large = RuntimeProfile.LITE.bufferBudgetBytes(4096)

        assertEquals(64L * 1024 * 1024, tiny.toLong())
        assertEquals(128L * 1024 * 1024, small.toLong())
        assertEquals(208, mid / 1024 / 1024)
        assertEquals(256L * 1024 * 1024, large.toLong())
        assertTrue(mid > small)
        assertTrue(large >= mid)
    }

    @Test
    fun `buffer budget falls back when ram is unknown`() {
        val profile = RuntimeProfile.LITE
        assertEquals(profile.defaultBufferBudgetBytes, profile.bufferBudgetBytes(0))
    }
}
