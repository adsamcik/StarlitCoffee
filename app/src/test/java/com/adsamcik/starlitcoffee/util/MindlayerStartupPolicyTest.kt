package com.adsamcik.starlitcoffee.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MindlayerStartupPolicyTest {
    @Test
    fun `requires at least eight gigabytes exactly`() {
        assertFalse(MindlayerAvailability.meetsMemoryRequirement(7_999_999_999L))
        assertTrue(MindlayerAvailability.meetsMemoryRequirement(8_000_000_000L))
        assertTrue(MindlayerAvailability.meetsMemoryRequirement(10_000_000_000L))
    }

    @Test
    fun `unknown or smaller device memory is unsupported`() {
        assertFalse(MindlayerAvailability.meetsMemoryRequirement(0L))
        assertFalse(MindlayerAvailability.meetsMemoryRequirement(4_102_328_320L))
    }

    @Test
    fun `uses the public Mindlayer Play Store URI`() {
        assertEquals(
            "market://details?id=com.adsamcik.mindlayer",
            MindlayerInstallLink.PLAY_STORE_URI,
        )
    }
}
