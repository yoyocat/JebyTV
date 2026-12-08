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
        assertEquals(24 * 1024 * 1024, profile.imageCacheBytes)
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
    fun `buffer budget is capped by heap not just ram`() {
        val profile = RuntimeProfile.LITE
        assertEquals(170, profile.bufferBudgetBytes(4096, 512) / 1024 / 1024)
        assertEquals(128, profile.bufferBudgetBytes(1024, 512) / 1024 / 1024)
        assertEquals(170, profile.bufferBudgetBytes(1628, 512) / 1024 / 1024)
    }

    @Test
    fun `buffer budget stays inside the absolute bounds`() {
        val profile = RuntimeProfile.LITE
        assertEquals(256L * 1024 * 1024, profile.bufferBudgetBytes(16384, 1024).toLong())
        assertEquals(32L * 1024 * 1024, profile.bufferBudgetBytes(256, 128).toLong())
    }

    @Test
    fun `heap limit follows the largeHeap grant`() {
        val granted = DeviceCapabilities(23, false, 128, 1628, 512, largeHeapEnabled = true)
        assertEquals(512, granted.heapLimitMb)

        val denied = DeviceCapabilities(23, false, 128, 1628, 512, largeHeapEnabled = false)
        assertEquals(128, denied.heapLimitMb)
        assertEquals(42, RuntimeProfile.LITE.bufferBudgetBytes(1628, denied.heapLimitMb) / 1024 / 1024)
    }

    @Test
    fun `buffer budget falls back when everything is unknown`() {
        val profile = RuntimeProfile.LITE
        assertEquals(profile.defaultBufferBudgetBytes, profile.bufferBudgetBytes(0, 0))
    }
}
