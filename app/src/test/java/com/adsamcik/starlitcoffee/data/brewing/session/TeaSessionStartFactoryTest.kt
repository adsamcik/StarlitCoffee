package com.adsamcik.starlitcoffee.data.brewing.session

import com.adsamcik.starlitcoffee.domain.brewing.TeaPreset
import org.junit.Assert.assertEquals
import org.junit.Test

class TeaSessionStartFactoryTest {
    @Test
    fun `herbal infusion defaults to five minutes at boiling temperature`() {
        val request = TeaSessionStartFactory.create(TeaPreset.HERBAL, steepSeconds = TeaPreset.HERBAL.steepSeconds)

        assertEquals(100, request.recipe.temperatureC)
        assertEquals(300_000L, request.physicalClock?.reminderDurationMillis)
    }

    @Test
    fun `herbal infusion can follow a package's shorter steep time`() {
        val request = TeaSessionStartFactory.create(TeaPreset.HERBAL, steepSeconds = 180)

        assertEquals(180_000L, request.physicalClock?.reminderDurationMillis)
    }
}
