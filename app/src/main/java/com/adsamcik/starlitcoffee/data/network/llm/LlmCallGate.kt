package com.adsamcik.starlitcoffee.data.network.llm

import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmPassDiagnostic
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.scan.observability.ScanInferenceMilestone
import com.adsamcik.starlitcoffee.scan.observability.ScanInferenceTiming
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface LlmCallGate {
    suspend fun <T> withPermit(block: suspend () -> T): T
}

/**
 * Serializes complete recognition stages across scans. Native requests also
 * hold their own permit through SDK cleanup after a stage stops waiting.
 */
object MindlayerLlmCallGate : LlmCallGate {
    private val mutex = Mutex()

    override suspend fun <T> withPermit(block: suspend () -> T): T = mutex.withLock {
        block()
    }
}

/** Keeps one native inference in flight, including its SDK cancellation and session teardown. */
internal class MindlayerInferenceGate(private val scope: CoroutineScope) : LlmCallGate {
    private val mutex = Mutex()

    override suspend fun <T> withPermit(block: suspend () -> T): T = runOwned(null, block)

    suspend fun <T> withPermit(pass: LlmPassDiagnostic.Pass, block: suspend (ScanInferenceTiming?) -> T): T {
        val context = currentCoroutineContext()[ScanDiagnosticContext]
        val timing = context?.let { ScanInferenceTiming(it, pass) }
        return runOwned(timing) { block(timing) }
    }

    private suspend fun <T> runOwned(timing: ScanInferenceTiming?, block: suspend () -> T): T {
        val caller = currentCoroutineContext()
        caller.ensureActive()
        timing?.record(ScanInferenceMilestone.SUBMITTED)
        // Keep diagnostic context. The process scope owns the blocking SDK work
        // so the caller can return at its deadline while the permit stays held.
        val request = scope.async(caller.minusKey(Job).minusKey(ContinuationInterceptor)) {
            withLease {
                timing?.record(ScanInferenceMilestone.SLOT_ACQUIRED)
                try {
                    block()
                } finally {
                    timing?.record(ScanInferenceMilestone.TEARDOWN_FINISHED)
                }
            }
        }
        return try {
            request.await()
        } catch (error: CancellationException) {
            if (!caller.isActive) timing?.record(ScanInferenceMilestone.CALLER_CANCELLED)
            throw error
        } finally {
            request.cancel()
        }
    }

    suspend fun <T> withLease(block: suspend () -> T): T = mutex.withLock {
        currentCoroutineContext().ensureActive()
        block()
    }
}

internal val mindlayerInferenceGate = MindlayerInferenceGate(CoroutineScope(SupervisorJob() + Dispatchers.IO))
