package com.adsamcik.starlitcoffee.scan.observability

import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmPassDiagnostic
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanInferenceMilestone
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.TimeSource

@Serializable
internal data class ScanStageSample(
    val kind: String,
    val name: String,
    val ms: Long,
    val session: Long,
    val generation: Long?,
    val work: Long?,
    val atMs: Long = 0,
    val outcome: String? = null,
    val reason: String? = null,
    val photo: Int? = null,
    val pass: String? = null,
    val provider: String? = null,
    val request: Long? = null,
    val attempt: Int? = null,
    val budgetMs: Long? = null,
    val promptChars: Int? = null,
    val outputChars: Int? = null,
    val errorCode: Int? = null,
)

@Serializable
internal data class ScanStageSnapshot(val events: List<ScanStageSample>, val dropped: Int, val pendingRequests: List<Long>)

/** An explicit, session-scoped instrumentation capture of the typed stage sources. */
internal class ScanStageCapture private constructor(private val sessionKey: Long) : AutoCloseable {
    private val start = TimeSource.Monotonic.markNow()
    private val events = ArrayList<ScanStageSample>()
    private var dropped = 0
    private var closed = false

    fun snapshot(): ScanStageSnapshot = synchronized(events) {
        val pending = linkedSetOf<Long>()
        events.forEach { event ->
            val request = event.request ?: return@forEach
            when (event.name) {
                ScanInferenceMilestone.SLOT_ACQUIRED.name -> pending.add(request)
                ScanInferenceMilestone.TEARDOWN_FINISHED.name -> pending.remove(request)
            }
        }
        ScanStageSnapshot(events.toList(), dropped, pending.toList())
    }

    override fun close() {
        captures.remove(sessionKey, this)
        synchronized(events) { closed = true }
    }

    private fun append(sample: ScanStageSample) = synchronized(events) {
        if (closed) return@synchronized
        if (events.size >= MAX_EVENTS) {
            dropped++
        } else {
            events.add(sample.copy(atMs = start.elapsedNow().inWholeMilliseconds))
        }
    }

    companion object {
        private const val MAX_EVENTS = 512
        private const val MAX_CAPTURES = 8
        private val captures = ConcurrentHashMap<Long, ScanStageCapture>()

        fun open(sessionKey: Long): ScanStageCapture = synchronized(captures) {
            check(captures.size < MAX_CAPTURES) { "Too many active stage captures" }
            val capture = ScanStageCapture(sessionKey)
            check(captures.putIfAbsent(sessionKey, capture) == null) { "A stage capture is already open for this session" }
            capture
        }

        fun record(event: ScanStepDiagnostic) {
            val session = event.context.sessionKey ?: return
            val capture = captures[session] ?: return
            capture.append(ScanStageSample(
                "step", event.step.name, event.elapsedMs, session, event.context.generationKey, event.context.workKey,
                outcome = event.result.outcome.name, reason = event.result.reason?.name,
                photo = event.photo?.ordinal, pass = event.photo?.pass?.name, provider = event.provider?.name,
                attempt = event.attempt, budgetMs = event.budgetMs,
            ))
        }

        fun record(event: LlmPassDiagnostic) {
            val session = event.sessionKey ?: return
            val capture = captures[session] ?: return
            capture.append(ScanStageSample(
                "ai", event.pass.name, event.elapsedMs, session, event.generationKey, event.workKey,
                outcome = event.status.name, reason = event.failureReason?.name ?: event.readinessCode?.name,
                promptChars = event.promptCharLen, outputChars = event.outputCharLen, errorCode = event.errorCode,
            ))
        }

        fun recordRequest(
            context: ScanDiagnosticContext,
            pass: LlmPassDiagnostic.Pass,
            request: Long,
            milestone: ScanInferenceMilestone,
            elapsedMs: Long,
        ) {
            val session = context.sessionKey ?: return
            val capture = captures[session] ?: return
            capture.append(ScanStageSample(
                "request", milestone.name, elapsedMs, session, context.generationKey, context.workKey,
                pass = pass.name, request = request,
            ))
        }
    }
}
