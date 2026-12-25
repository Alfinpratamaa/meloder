package com.meloder.app.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceMemoryProfileTest {

    @Test
    fun `effectiveMaxConcurrency caps low-RAM devices to 1`() {
        assertEquals(1, DeviceMemoryProfile.effectiveMaxConcurrency(requested = 1, isLowRam = true))
        assertEquals(1, DeviceMemoryProfile.effectiveMaxConcurrency(requested = 2, isLowRam = true))
        assertEquals(1, DeviceMemoryProfile.effectiveMaxConcurrency(requested = 3, isLowRam = true))
        assertEquals(2, DeviceMemoryProfile.effectiveMaxConcurrency(requested = 2, isLowRam = false))
        assertEquals(3, DeviceMemoryProfile.effectiveMaxConcurrency(requested = 5, isLowRam = false))
        assertEquals(1, DeviceMemoryProfile.effectiveMaxConcurrency(requested = 0, isLowRam = false))
    }

    @Test
    fun `gifMaxWidth caps output width tightly on low-RAM devices`() {
        assertEquals(360, DeviceMemoryProfile.gifMaxWidth(requestedWidth = 480, isLowRam = true))
        assertEquals(240, DeviceMemoryProfile.gifMaxWidth(requestedWidth = 240, isLowRam = true))
        assertEquals(120, DeviceMemoryProfile.gifMaxWidth(requestedWidth = 64, isLowRam = true))
        assertEquals(480, DeviceMemoryProfile.gifMaxWidth(requestedWidth = 720, isLowRam = false))
        assertEquals(320, DeviceMemoryProfile.gifMaxWidth(requestedWidth = 320, isLowRam = false))
    }
}
