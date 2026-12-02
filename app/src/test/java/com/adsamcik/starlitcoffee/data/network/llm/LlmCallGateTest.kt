package com.adsamcik.starlitcoffee.data.network.llm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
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
        val cleanupStarted = CompletableDeferred<Unit>()
        val finishCleanup = CompletableDeferred<Unit>()
        val first = async {
            withTimeoutOrNull(15_000) {
                gate.withPermit {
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
        } finally {
            finishCleanup.complete(Unit)
        }
    }

    @Test
    fun `request that times out waiting for the permit never starts inference`() = runTest {
        val gate = MindlayerInferenceGate(backgroundScope)
        val finishActive = CompletableDeferred<Unit>()
        val active = async { gate.withLease { finishActive.await() } }
        var expiredStarted = false
        val expired = async {
            withTimeoutOrNull(30_000) {
                gate.withPermit {
                    expiredStarted = true
                    "expired result"
                }
            }
        }
        try {
            runCurrent()
            advanceTimeBy(30_000)
            runCurrent()
            assertTrue(expired.isCompleted)
            assertNull(expired.await())
            finishActive.complete(Unit)
            active.await()
            gate.withPermit { assertFalse(expiredStarted) }
        } finally {
            finishActive.complete(Unit)
        }
    }

    private suspend fun enterGate(block: suspend () -> Unit) {
        MindlayerLlmCallGate.withPermit(block)
    }
}
