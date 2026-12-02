package com.adsamcik.starlitcoffee.data.network.llm

import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanInferenceMilestone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LlmCallGateTest {

    // --- Serialization ---

    @Test
    fun `gate serializes overlapping calls`() = runTest {
        var active = 0
        var maxActive = 0

        val first = async { enterGate { active++; maxActive = maxOf(maxActive, active); delay(50); active-- } }
        val second = async { enterGate { active++; maxActive = maxOf(maxActive, active); delay(50); active-- } }

        first.await()
        second.await()

        assertEquals(1, maxActive)
    }

    @Test
    fun `timeout returns while SDK cleanup retains the native permit`() = runTest {
        val gate = MindlayerInferenceGate(backgroundScope)
        val milestones = mutableListOf<ScanInferenceMilestone>()
        val cleanupStarted = CompletableDeferred<Unit>()
        val finishCleanup = CompletableDeferred<Unit>()
        val first = async {
            withTimeoutOrNull(15_000) {
                gate.withPermit({ milestones += it }) {
                    try {
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) {
                            cleanupStarted.complete(Unit)
                            finishCleanup.await()
                        }
                    }
                }
            }
        }
        try {
            runCurrent()
            advanceTimeBy(15_000)
            runCurrent()
            assertTrue(first.isCompleted)
            assertNull(first.await())
            assertTrue(cleanupStarted.isCompleted)
            assertEquals(
                listOf(ScanInferenceMilestone.SUBMITTED, ScanInferenceMilestone.SLOT_ACQUIRED, ScanInferenceMilestone.CALLER_CANCELLED),
                milestones,
            )

            var nextStarted = false
            val next = async {
                gate.withPermit {
                    nextStarted = true
                    "next result"
                }
            }
            runCurrent()
            assertFalse(nextStarted)
            finishCleanup.complete(Unit)
            assertEquals("next result", next.await())
            assertEquals(ScanInferenceMilestone.TEARDOWN_FINISHED, milestones.last())
        } finally {
            finishCleanup.complete(Unit)
        }
    }

    @Test
    fun `timed out request cannot start before caller propagates cancellation`() = runTest {
        val gate = MindlayerInferenceGate(backgroundScope)
        val events = mutableListOf<String>()
        val milestones = mutableListOf<ScanInferenceMilestone>()
        val timeoutMs = 30_000L
        // Schedule the lease release first. At this tick, release queues the native waiter,
        // then the timeout cancels its actual caller before the caller's finally can run.
        val active = async(start = CoroutineStart.UNDISPATCHED) {
            gate.withLease {
                delay(timeoutMs)
                events += "lease released"
            }
        }
        val expired = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(timeoutMs) {
                val timedCaller = currentCoroutineContext().job
                try {
                    gate.withPermit({ milestones += it }) {
                        events += "inference started with caller active=${timedCaller.isActive}"
                        "expired result"
                    }
                } finally {
                    events += "caller cleanup"
                }
            }
        }

        runCurrent()
        advanceTimeBy(timeoutMs)
        runCurrent()
        active.await()
        assertNull(expired.await())
        assertEquals(listOf("lease released", "caller cleanup"), events)
        assertEquals(listOf(ScanInferenceMilestone.SUBMITTED, ScanInferenceMilestone.CALLER_CANCELLED), milestones)
        assertEquals("next result", gate.withPermit { "next result" })
    }

    @Test
    fun `admission timeout releases its place and leaves later execution unbounded by it`() = runTest {
        val gate = MindlayerInferenceGate(backgroundScope)
        val timeoutMs = 10L
        val active = async(start = CoroutineStart.UNDISPATCHED) { gate.withLease { delay(timeoutMs) } }
        var expiredStarted = false
        val expired = async(start = CoroutineStart.UNDISPATCHED) {
            gate.withLeaseWithin(timeoutMs) {
                expiredStarted = true
                "expired result"
            }
        }

        assertNull(expired.await())
        assertFalse(expiredStarted)
        active.await()
        assertEquals("next result", gate.withLeaseWithin(timeoutMs) {
            delay(timeoutMs * 2)
            "next result"
        })
    }

    private suspend fun enterGate(block: suspend () -> Unit) {
        MindlayerLlmCallGate.withPermit(block)
    }
}
