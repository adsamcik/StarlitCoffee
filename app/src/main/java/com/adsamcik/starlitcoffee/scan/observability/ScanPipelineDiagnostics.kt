package com.adsamcik.starlitcoffee.scan.observability

import com.adsamcik.starlitcoffee.data.work.BagDraftField
import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmPassDiagnostic
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import dev.tracebox.Tracebox
import dev.tracebox.api.LogLevel
import dev.tracebox.api.LogTemplate
import dev.tracebox.api.TraceboxLogger
import dev.tracebox.api.argument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.TimeSource

internal enum class ScanStep {
    DECODE, ALIGN, ENHANCE, OCR_PASS, OCR_PROVIDER_READY, OCR_PROVIDER, OCR_ENGINE, OCR_REFINEMENT,
    BARCODE_DETECT, BARCODE_LOOKUP, QR_LOOKUP, OCR_FIELDS, VISION_CROP,
    NAME_SHORTLIST_BUILD, MODEL_TEXT, MODEL_VISION, MODEL_COMBINE, MODEL_REFINE,
}

internal enum class ScanStepOutcome { OK, EMPTY, UNAVAILABLE, ERROR, CANCELLED, TIMED_OUT, SKIPPED, CACHE_HIT }
internal enum class ScanStepReason { NO_TEXT, NO_GEOMETRY, NO_MATCH, NOT_NEEDED, CAPABILITY_UNAVAILABLE, MISSING_INPUT, AI_DISABLED }
internal enum class ScanOcrPass { ORIGINAL, ALIGNED, ENHANCED }
internal enum class ScanOcrProvider { MINDLAYER, ML_KIT }

/** The ordinal is one-based within the input list. The scope contains no photo identity. */
internal class ScanPhotoScope(val ordinal: Int, val pass: ScanOcrPass? = null) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ScanPhotoScope>
}

internal data class ScanStepResult(
    val outcome: ScanStepOutcome,
    val blocks: Int? = null,
    val lines: Int? = null,
    val chars: Int? = null,
    val reason: ScanStepReason? = null,
)

internal data class ScanStepDiagnostic(
    val context: ScanDiagnosticContext,
    val step: ScanStep,
    val result: ScanStepResult,
    val elapsedMs: Long,
    val photo: ScanPhotoScope?,
    val provider: ScanOcrProvider?,
    val attempt: Int?,
    val budgetMs: Long? = null,
)

internal enum class ScanFieldCheckpoint {
    OCR_PASS, OCR_RESOLUTION, TEXT_PARSE, VISION_PARSE, COMBINE_PARSE, REFINE_PARSE,
    NAME_SHORTLIST, NAME_SHORTLIST_CORROBORATION, TEXT_GROUNDING, VISION_GROUNDING, COMBINE, REFINE, FINAL_RESOLUTION, DRAFT_MERGE, REVIEW,
}

internal enum class ScanFieldDecision {
    MISSING, CANDIDATE, SELECTED, GROUNDED, REJECTED, APPLIED, PENDING, PRESERVED, MANUAL_ENTRY, EDITED, CLEARED, ACCEPTED, SAVED,
}

internal enum class ScanFieldReason {
    NO_CANDIDATE, NO_CAPTIONED_CANDIDATE, UNSUPPORTED_EVIDENCE, PRINTED_VALUE_PREFERRED, PRODUCT_DESCRIPTION, CONFLICTING_ROLE,
    INVALID_OR_AMBIGUOUS, LOWER_PRIORITY, USER_OWNED, FOCUSED, PREVIOUSLY_REJECTED,
    DUPLICATE_EVIDENCE, LAYOUT_TITLE, REPAIRED_JOINED_TITLE, FAILED_GROUNDING, REVIEW_REQUIRED, EXISTING_VALUE,
    SANITIZATION_REMOVED, SANITIZATION_CHANGED,
    MODEL_ABSTAINED, MALFORMED_FIELD, MISSING_REQUIRED_EVIDENCE, NO_PARSED_CANDIDATE, INVALID_SHORTLIST_ID,
}

internal typealias ModelFieldParseObserver = (String, ScanFieldDecision, ScanFieldReason?) -> Unit

internal suspend fun modelFieldParseObserver(pass: LlmPassDiagnostic.Pass): ModelFieldParseObserver? {
    val context = currentCoroutineContext()[ScanDiagnosticContext] ?: return null
    val checkpoint = when (pass) {
        LlmPassDiagnostic.Pass.TEXT -> ScanFieldCheckpoint.TEXT_PARSE
        LlmPassDiagnostic.Pass.VISION -> ScanFieldCheckpoint.VISION_PARSE
        LlmPassDiagnostic.Pass.COMBINE -> ScanFieldCheckpoint.COMBINE_PARSE
        LlmPassDiagnostic.Pass.REFINE -> ScanFieldCheckpoint.REFINE_PARSE
        LlmPassDiagnostic.Pass.TRANSLATE -> return null
    }
    return { name, decision, reason ->
        BagDraftField.fromWireName(name)?.let { field ->
            ScanPipelineDiagnostics.recordField(
                ScanFieldDiagnostic(context, checkpoint, field, decision, reason, BagFieldSourceType.LLM),
            )
        }
    }
}

internal data class ScanFieldDiagnostic(
    val context: ScanDiagnosticContext,
    val checkpoint: ScanFieldCheckpoint,
    val field: BagDraftField,
    val decision: ScanFieldDecision,
    val reason: ScanFieldReason? = null,
    val source: BagFieldSourceType? = null,
    val count: Int? = null,
    val photo: ScanPhotoScope? = null,
)

/** Only closed enums, numeric correlation and counts cross the recorder boundary. */
internal class TraceboxPipelineDiagnosticsRecorder(private val logger: TraceboxLogger) {
    fun record(event: ScanStepDiagnostic) {
        logger.log(
            LogLevel.INFO,
            STEP,
            argument(event.step), argument(event.result.outcome), argument(event.elapsedMs.coerceAtLeast(0)),
            argument(event.context.sessionKey), argument(event.context.generationKey), argument(event.context.workKey),
            argument(event.photo?.ordinal), argument(event.photo?.pass), argument(event.provider),
            argument(event.result.blocks), argument(event.result.lines), argument(event.result.chars),
            argument(event.result.reason), argument(event.attempt),
        )
    }

    fun record(event: ScanFieldDiagnostic) {
        logger.log(
            LogLevel.INFO,
            FIELD,
            argument(event.field), argument(event.checkpoint), argument(event.decision), argument(event.reason),
            argument(event.source), argument(event.count), argument(event.context.sessionKey),
            argument(event.context.generationKey), argument(event.context.workKey), argument(event.photo?.ordinal),
            argument(event.photo?.pass),
        )
    }

    private companion object {
        val STEP = LogTemplate.of(
            "Scan step={} outcome={} ms={} session={} gen={} work={} photo={} pass={} provider={} blocks={} lines={} chars={} reason={} attempt={}",
        )
        val FIELD = LogTemplate.of(
            "Scan field={} at={} decision={} reason={} source={} count={} session={} gen={} work={} photo={} pass={}",
        )
    }
}

internal object ScanPipelineDiagnostics {
    fun recordField(event: ScanFieldDiagnostic) {
        runCatching { TraceboxPipelineDiagnosticsRecorder(Tracebox.log).record(event) }
    }

    fun recordStep(event: ScanStepDiagnostic) {
        ScanStageCapture.record(event)
        runCatching { TraceboxPipelineDiagnosticsRecorder(Tracebox.log).record(event) }
    }
}

internal suspend fun recordScanStepOutcome(step: ScanStep, outcome: ScanStepOutcome, reason: ScanStepReason? = null) {
    val coroutine = currentCoroutineContext()
    val context = coroutine[ScanDiagnosticContext] ?: return
    ScanPipelineDiagnostics.recordStep(ScanStepDiagnostic(context, step, ScanStepResult(outcome, reason = reason), 0L,
        coroutine[ScanPhotoScope], null, null))
}

/** Includes failures and cancellation without changing the wrapped operation's outcome. */
internal suspend fun <T> observeScanStep(
    step: ScanStep,
    photo: ScanPhotoScope? = null,
    provider: ScanOcrProvider? = null,
    attempt: Int? = null,
    budgetMs: Long? = null,
    describe: (T) -> ScanStepResult = { ScanStepResult(ScanStepOutcome.OK) },
    emit: (ScanStepDiagnostic) -> Unit = ScanPipelineDiagnostics::recordStep,
    block: suspend () -> T,
): T {
    val coroutine = currentCoroutineContext()
    val context = coroutine[ScanDiagnosticContext] ?: return block()
    val scope = photo ?: coroutine[ScanPhotoScope]
    val start = TimeSource.Monotonic.markNow()
    var summary = ScanStepResult(ScanStepOutcome.ERROR)
    var elapsedMs: Long? = null
    try {
        val value = block()
        elapsedMs = start.elapsedNow().inWholeMilliseconds
        summary = runCatching { describe(value) }.getOrDefault(summary)
        return value
    } catch (error: TimeoutCancellationException) {
        summary = ScanStepResult(ScanStepOutcome.TIMED_OUT)
        throw error
    } catch (error: CancellationException) {
        summary = ScanStepResult(ScanStepOutcome.CANCELLED)
        throw error
    } finally {
        runCatching {
            val duration = elapsedMs ?: start.elapsedNow().inWholeMilliseconds
            emit(ScanStepDiagnostic(context, step, summary, duration, scope, provider, attempt, budgetMs))
        }
    }
}
