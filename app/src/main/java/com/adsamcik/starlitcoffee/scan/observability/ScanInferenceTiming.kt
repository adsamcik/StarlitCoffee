package com.adsamcik.starlitcoffee.scan.observability

import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmPassDiagnostic
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanInferenceMilestone
import dev.tracebox.api.LogLevel
import dev.tracebox.api.LogTemplate
import dev.tracebox.api.TraceboxLogger
import dev.tracebox.api.argument
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.TimeSource

/** Numeric milestones for one inference attempt, including cleanup after the caller has returned. */
internal class ScanInferenceTiming(
    private val context: ScanDiagnosticContext,
    private val pass: LlmPassDiagnostic.Pass,
    private val logger: TraceboxLogger,
) {
    private val request = requests.incrementAndGet()
    private val start = TimeSource.Monotonic.markNow()

    fun record(milestone: ScanInferenceMilestone) {
        val elapsedMs = start.elapsedNow().inWholeMilliseconds
        ScanStageCapture.recordRequest(context, pass, request, milestone, elapsedMs)
        runCatching {
            logger.log(
                LogLevel.INFO, REQUEST, argument(pass), argument(milestone), argument(elapsedMs), argument(request),
                argument(context.sessionKey), argument(context.generationKey), argument(context.workKey),
            )
        }
    }

    private companion object {
        val requests = AtomicLong()
        val REQUEST = LogTemplate.of("AI request pass={} at={} ms={} seq={} session={} generation={} work={}")
    }
}
