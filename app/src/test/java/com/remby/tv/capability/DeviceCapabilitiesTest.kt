package com.remby.tv.capability

import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceCapabilitiesTest {

    private fun caps(
        memoryMb: Int,
        declaredMb: Int,
        runtimeMb: Int,
    ) = DeviceCapabilities(
        apiLevel = 23,
        is64Bit = false,
        memoryClassMb = memoryMb,
        largeMemoryClassMb = declaredMb,
        runtimeMaxMb = runtimeMb,
    )

    @Test
    fun `granted large heap reports the declared ceiling`() {
        assertEquals(512, caps(128, 512, runtimeMb = 512).heapLimitMb)
    }

    @Test
    fun `rom that ignores the grant is pulled back to the runtime ceiling`() {
        assertEquals(128, caps(128, 512, runtimeMb = 128).heapLimitMb)
    }

    @Test
    fun `partial grant wins over the declared ceiling`() {
        assertEquals(256, caps(128, 512, runtimeMb = 256).heapLimitMb)
    }

    @Test
    fun `declared ceiling never exceeds the default tier on its own`() {
        assertEquals(128, caps(128, 128, runtimeMb = 512).heapLimitMb)
    }

    @Test
    fun `unreadable runtime ceiling falls back to the default tier`() {
        assertEquals(128, caps(128, 512, runtimeMb = 0).heapLimitMb)
    }
}
