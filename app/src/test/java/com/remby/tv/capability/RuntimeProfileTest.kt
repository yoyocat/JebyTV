package com.remby.tv.capability

import kotlin.test.Test
import kotlin.test.assertEquals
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
        videoCodecs = setOf("video/hevc"),
        audioCodecs = setOf("audio/mp4a-latm"),
        supportsHdr = false,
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
}
