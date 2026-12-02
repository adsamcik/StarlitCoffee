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
            withLease(block)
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
}

internal val mindlayerInferenceGate = MindlayerInferenceGate(CoroutineScope(SupervisorJob() + Dispatchers.IO))
