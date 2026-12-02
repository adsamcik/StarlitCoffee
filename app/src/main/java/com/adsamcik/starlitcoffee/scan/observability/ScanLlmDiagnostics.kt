package com.adsamcik.starlitcoffee.scan.observability

import android.content.Context
import com.adsamcik.starlitcoffee.data.work.BagDraftField
import com.adsamcik.starlitcoffee.domain.scandiagnostics.InferenceMilestoneObserver
import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmDiagnosticsRecorder
import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmPassDiagnostic
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ModelFieldParseObserver
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ModelFieldParseOutcome
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import dev.tracebox.Tracebox
import dev.tracebox.api.LogLevel
import dev.tracebox.api.LogTemplate
import dev.tracebox.api.TraceboxLogger
import dev.tracebox.api.argument

/** Retired raw-sample storage. Never read or write it; retry deletion on each startup. */
object LegacyLlmDiagnosticsStore {
    internal const val PREFS_NAME = "scan_llm_diagnostics"

    fun clear(context: Context): Boolean = try {
        // Deletes the whole preferences file and its backup, including unknown legacy keys.
        context.deleteSharedPreferences(PREFS_NAME)
    } catch (_: Exception) {
        false
    }
}

/** One policy-controlled sink for AI diagnostics, containing no raw text or throwable. */
class TraceboxLlmDiagnosticsRecorder(
    private val logger: TraceboxLogger = Tracebox.log,
) : LlmDiagnosticsRecorder {
    private val fieldRecorder = TraceboxPipelineDiagnosticsRecorder(logger)

    override fun record(diagnostic: LlmPassDiagnostic) {
        ScanStageCapture.record(diagnostic)
        val level = when (diagnostic.status) {
            LlmPassDiagnostic.Status.SUCCESS, LlmPassDiagnostic.Status.NO_RESULT -> LogLevel.INFO
            else -> LogLevel.WARN
        }
        logger.log(
            level,
            LogTemplate.of(
                "AI pass={} status={} ms={} tokens={} prompt={} out={} error_code={} reason={} session={} generation={} work={} photos={} mode={} ready={}",
            ),
            argument(diagnostic.pass),
            argument(diagnostic.status),
            argument(diagnostic.elapsedMs),
            argument(diagnostic.maxTokens),
            argument(diagnostic.promptCharLen),
            argument(diagnostic.outputCharLen),
            argument(diagnostic.errorCode),
            argument(diagnostic.failureReason),
            argument(diagnostic.sessionKey),
            argument(diagnostic.generationKey),
            argument(diagnostic.workKey),
            argument(diagnostic.photoCount),
            argument(diagnostic.mode),
            argument(diagnostic.readinessCode),
        )
    }

    override fun inferenceMilestoneObserver(
        pass: LlmPassDiagnostic.Pass,
        context: ScanDiagnosticContext,
    ): InferenceMilestoneObserver = ScanInferenceTiming(context, pass, logger)::record

    override fun modelFieldObserver(
        pass: LlmPassDiagnostic.Pass,
        context: ScanDiagnosticContext,
    ): ModelFieldParseObserver? {
        val checkpoint = when (pass) {
            LlmPassDiagnostic.Pass.TEXT -> ScanFieldCheckpoint.TEXT_PARSE
            LlmPassDiagnostic.Pass.VISION -> ScanFieldCheckpoint.VISION_PARSE
            LlmPassDiagnostic.Pass.COMBINE -> ScanFieldCheckpoint.COMBINE_PARSE
            LlmPassDiagnostic.Pass.REFINE -> ScanFieldCheckpoint.REFINE_PARSE
            LlmPassDiagnostic.Pass.TRANSLATE -> return null
        }
        return observe@{ name, outcome ->
            val field = BagDraftField.fromWireName(name) ?: return@observe
            val (decision, reason) = when (outcome) {
                ModelFieldParseOutcome.CANDIDATE -> ScanFieldDecision.CANDIDATE to null
                ModelFieldParseOutcome.NO_CANDIDATE -> ScanFieldDecision.MISSING to ScanFieldReason.NO_CANDIDATE
                ModelFieldParseOutcome.MODEL_ABSTAINED -> ScanFieldDecision.MISSING to ScanFieldReason.MODEL_ABSTAINED
                ModelFieldParseOutcome.MALFORMED_FIELD -> ScanFieldDecision.REJECTED to ScanFieldReason.MALFORMED_FIELD
                ModelFieldParseOutcome.INVALID_OR_AMBIGUOUS -> ScanFieldDecision.REJECTED to ScanFieldReason.INVALID_OR_AMBIGUOUS
                ModelFieldParseOutcome.MISSING_REQUIRED_EVIDENCE -> ScanFieldDecision.REJECTED to ScanFieldReason.MISSING_REQUIRED_EVIDENCE
            }
            runCatching {
                fieldRecorder.record(ScanFieldDiagnostic(context, checkpoint, field, decision, reason, BagFieldSourceType.LLM))
            }
        }
    }
}
