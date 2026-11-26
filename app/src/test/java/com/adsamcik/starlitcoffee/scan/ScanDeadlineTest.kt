package com.adsamcik.starlitcoffee.scan

import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanDeadlineTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `enrichment stops with time to finalize before the original deadline`() = runTest {
        val deadline = ScanDeadline.startingNow(budgetMillis = 12_000L, nowEpochMs = { 1 + testScheduler.currentTime })

        deadline.run {
            assertNull(deadline.runEnrichment { delay(11_000L); "too late" })
            assertEquals(5_000L, deadline.remainingMillis)
            delay(1_000L)
        }
    }

    @Test
    fun `deadline uses the original persisted scan start`() {
        var now = 1_200L
        val deadline = ScanDeadline.fromStartedAt(
            startedAtEpochMs = 1_000L,
            budgetMillis = 500L,
            nowEpochMs = { now },
        )

        assertEquals(300L, deadline.remainingMillis)
        now = 1_600L
        assertEquals(0L, deadline.remainingMillis)
    }

    @Test
    fun `expired deadline fails before starting another stage`() = runTest {
        val deadline = ScanDeadline.fromStartedAt(
            startedAtEpochMs = 1L,
            budgetMillis = 1L,
            nowEpochMs = { 3L },
        )

        var failedAtDeadline = false
        try {
            deadline.run { delay(1); "late" }
        } catch (_: ScanDeadlineExceededException) {
            failedAtDeadline = true
        }
        assertTrue(failedAtDeadline)
    }
}
