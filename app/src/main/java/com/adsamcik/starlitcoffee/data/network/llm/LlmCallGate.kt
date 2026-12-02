package com.adsamcik.starlitcoffee.data.network.llm

import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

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

    override suspend fun <T> withPermit(block: suspend () -> T): T {
        val caller = currentCoroutineContext()
        caller.ensureActive()
        // Keep diagnostic context. The process scope owns the blocking SDK work
        // so the caller can return at its deadline while the permit stays held.
        val request = scope.async(caller.minusKey(Job).minusKey(ContinuationInterceptor)) {
            withLease {
                // A queued request can acquire the lease before its timed-out caller resumes and cancels it.
                caller.ensureActive()
                block()
            }
        }
        return try {
            request.await()
        } finally {
            request.cancel()
        }
    }

    suspend fun <T> withLease(block: suspend () -> T): T = mutex.withLock {
        currentCoroutineContext().ensureActive()
        block()
    }

    /** Limits the wait to acquire the lease. Once admitted, [block] holds the lease until it exits. */
    suspend fun <T> withLeaseWithin(timeoutMs: Long, block: suspend () -> T): T? {
        var acquired = false
        return try {
            val admitted = withTimeoutOrNull(timeoutMs) {
                mutex.lock()
                acquired = true
            }
            if (admitted == null) return null
            currentCoroutineContext().ensureActive()
            block()
        } finally {
            if (acquired) mutex.unlock()
        }
    }
}

internal val mindlayerInferenceGate = MindlayerInferenceGate(CoroutineScope(SupervisorJob() + Dispatchers.IO))
