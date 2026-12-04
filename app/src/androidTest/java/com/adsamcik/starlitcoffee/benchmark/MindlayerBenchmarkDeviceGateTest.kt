package com.adsamcik.starlitcoffee.benchmark

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Device-only check before the benchmark stages inputs or enables debug consent. */
@RunWith(AndroidJUnit4::class)
class MindlayerBenchmarkDeviceGateTest {
    @Test
    fun deviceIsEligibleForMindlayerValidation() {
        assumeTrue("Run this check through scanBenchmark or the required quality lane.", QualityTestSupport.isRequiredMode())
        QualityTestSupport.requireMindlayerDevice(InstrumentationRegistry.getInstrumentation().targetContext)
    }
}
