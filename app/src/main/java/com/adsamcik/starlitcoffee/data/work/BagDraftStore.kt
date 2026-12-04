package com.adsamcik.starlitcoffee.data.work

import android.content.Context
import com.adsamcik.starlitcoffee.data.model.DecafProcess
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanLifecycleDiagnostic
import com.adsamcik.starlitcoffee.scan.observability.ScanAnalyticsTracker
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDiagnostic
import com.adsamcik.starlitcoffee.scan.observability.ScanPipelineDiagnostics
import com.adsamcik.starlitcoffee.util.AndroidDirectorySync
import com.adsamcik.starlitcoffee.util.AndroidFileSync
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagPhotoProcessingResult
import com.adsamcik.starlitcoffee.util.BagPhotoScanSupport
import com.adsamcik.starlitcoffee.util.DirectorySync
import com.adsamcik.starlitcoffee.util.FileSync
import com.adsamcik.starlitcoffee.util.LlmEnrichmentStatus
import com.adsamcik.starlitcoffee.util.RecognitionCapability
import com.adsamcik.starlitcoffee.util.RecognitionPreference
import com.adsamcik.starlitcoffee.util.RecognitionRunState
import dev.tracebox.Tracebox
import dev.tracebox.api.LogTemplate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private object BagDraftStoreTraceboxTemplates {
    val FAILED_TO_READ_BAG_DRAFT = LogTemplate.of("Failed to read bag draft")
}

@Serializable
enum class BagDraftPhase {
    CAPTURING,
    REVIEWING,
    BACKGROUND,
    SAVED,
    DISCARDED,
}

@Serializable
enum class BagDraftField(val wireName: String) {
    NAME("name"),
    ROASTER("roaster"),
    ORIGIN("origin"),
    REGION("region"),
    FARM("farm"),
    ALTITUDE("altitude"),
    ROAST_LEVEL("roastLevel"),
    BARCODE("barcode"),
    WEIGHT("weight"),
    NOTES("notes"),
    VARIETY("variety"),
    PROCESS_TYPE("processType"),
    TASTING_NOTES("tastingNotes"),
    IS_DECAF("isDecaf"),
    DECAF_PROCESS("decafProcess"),
    ROAST_DATE("roastDate"),
    EXPIRY_DATE("expiryDate"),
    ;

    companion object {
        fun fromWireName(value: String): BagDraftField? = entries.firstOrNull { it.wireName == value }
    }
}

@Serializable
enum class BagDraftFieldSource {
    EMPTY,
    RECOGNITION,
    USER,
    EXISTING_BAG,
}

@Serializable
enum class BagDraftReviewState {
    ACCEPTED,
    NEEDS_REVIEW,
    MISSING,
}

@Serializable
data class BagDraftSuggestion(
    val value: String,
    val sourceRevision: Long,
)

@Serializable
data class BagDraftFieldValue(
    val value: String? = null,
    val source: BagDraftFieldSource = BagDraftFieldSource.EMPTY,
    val sourceRevision: Long = 0L,
    val userRevision: Long = 0L,
    val reviewState: BagDraftReviewState = BagDraftReviewState.MISSING,
    val pendingSuggestion: BagDraftSuggestion? = null,
    // A repeated pass over the same photos must not undo Keep mine / Leave blank.
    val rejectedSuggestionValue: String? = null,
)

@Serializable
data class BagDraftReviewLocation(
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0,
    val expandedFields: List<String> = emptyList(),
    val showMoreDetails: Boolean = false,
)

@Serializable
data class BagScanDraft(
    val schemaVersion: Int = BAG_DRAFT_SCHEMA_VERSION,
    val sessionId: String,
    val generationId: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val phase: BagDraftPhase = BagDraftPhase.CAPTURING,
    val photoUris: List<String> = emptyList(),
    val fields: Map<String, BagDraftFieldValue> = emptyMap(),
    val recognitionCapability: RecognitionCapability = RecognitionCapability.READY,
    val recognitionRunState: RecognitionRunState = RecognitionRunState.IDLE,
    val recognitionPreference: RecognitionPreference = RecognitionPreference.UNDECIDED,
    val workId: String? = null,
    val reviewContext: BagReviewContext = BagReviewContext.addNew(),
    val resultJson: String? = null,
    val pendingExternalSetupReason: String? = null,
    val reviewLocation: BagDraftReviewLocation = BagDraftReviewLocation(),
) {
    val isActive: Boolean
        get() = phase != BagDraftPhase.SAVED && phase != BagDraftPhase.DISCARDED

    fun field(field: BagDraftField): BagDraftFieldValue = fields[field.wireName] ?: BagDraftFieldValue()
}

const val BAG_DRAFT_SCHEMA_VERSION = 1

/** Process-local focus guard used by worker partials while the review is visible. */
object BagDraftFocusRegistry {
    private val focused = ConcurrentHashMap<String, Set<BagDraftField>>()

    fun update(sessionId: String, field: BagDraftField, hasFocus: Boolean) {
        focused.compute(sessionId) { _, current ->
            val next = if (hasFocus) current.orEmpty() + field else current.orEmpty() - field
            next.takeIf { it.isNotEmpty() }
        }
    }

    fun fields(sessionId: String): Set<BagDraftField> = focused[sessionId].orEmpty()

    fun clear(sessionId: String) {
        focused.remove(sessionId)
    }
}

internal fun newBagScanDraft(
    sessionId: String,
    photoUris: List<String>,
    reviewContext: BagReviewContext,
    preference: RecognitionPreference,
    nowMillis: Long,
): BagScanDraft = BagScanDraft(
    sessionId = UUID.fromString(sessionId).toString(),
    createdAtMillis = nowMillis,
    updatedAtMillis = nowMillis,
    photoUris = photoUris.distinct(),
    recognitionPreference = preference,
    reviewContext = reviewContext,
)

internal fun recoveredBagReviewSessionId(sessionId: String, workId: String): String =
    runCatching { UUID.fromString(sessionId).toString() }
        .getOrElse { UUID.fromString(workId).toString() }

/** Adopt retained completed work without restarting recognition or replacing an existing owner. */
internal fun recoverBagScanDraft(
    existing: BagScanDraft?,
    sessionId: String,
    generationId: String,
    workId: String,
    reviewContext: BagReviewContext?,
    preference: RecognitionPreference,
    result: BagPhotoProcessingResult,
    nowMillis: Long = System.currentTimeMillis(),
    focusedFields: Set<BagDraftField> = emptySet(),
): BagScanDraft {
    if (existing != null) {
        if (!existing.isActive || existing.generationId != null && existing.generationId != generationId) return existing
        val isRunning = existing.recognitionRunState == RecognitionRunState.RUNNING ||
            existing.recognitionRunState == RecognitionRunState.PARTIAL
        if (!isRunning && existing.resultJson == result.encodeToStoredJson()) return existing
    }
    val draft = existing ?: newBagScanDraft(
        sessionId = recoveredBagReviewSessionId(sessionId, workId),
        photoUris = result.capturedPhotoUris?.split(',')?.map(String::trim)?.filter(String::isNotBlank).orEmpty(),
        reviewContext = reviewContext ?: BagReviewContext.addNew(),
        preference = preference,
        nowMillis = nowMillis,
    )
    return draft.applyRecognitionResult(
        result, nowMillis.coerceAtLeast(draft.updatedAtMillis + 1L), generationId, workId,
        focusedFields = focusedFields, terminal = true,
    )
}

internal fun BagScanDraft.applyRecognitionResult(
    incoming: BagPhotoProcessingResult,
    sourceRevision: Long,
    generationId: String,
    workId: String?,
    focusedFields: Set<BagDraftField> = emptySet(),
    terminal: Boolean,
): BagScanDraft {
    if (!isActive || this.generationId != null && this.generationId != generationId) return this
    val reviewableDraft = withReviewSafeFields()
    val incomingFields = incoming.toDraftFieldValues()
    return reviewableDraft.copy(
        generationId = generationId,
        updatedAtMillis = sourceRevision,
        phase = if (phase == BagDraftPhase.CAPTURING) BagDraftPhase.REVIEWING else phase,
        photoUris = incoming.updatedPhotoUrisOr(photoUris),
        fields = reviewableDraft.mergeRecognitionFields(incomingFields, sourceRevision, focusedFields, terminal),
        recognitionRunState = incoming.resolveRecognitionRunState(incomingFields, terminal, recognitionPreference),
        recognitionCapability = incoming.updatedRecognitionCapabilityOr(recognitionCapability),
        workId = if (terminal && incoming.capturedPhotoUris?.isBlank() == true) null else workId ?: this.workId,
        resultJson = incoming.encodeToStoredJson(),
    )
}

/** Removing a source invalidates only machine values that cannot be traced to a retained photo. */
internal fun BagScanDraft.withPhotoUris(photoUris: List<String>): BagScanDraft {
    val distinctUris = photoUris.distinct()
    if (!isActive || this.photoUris == distinctUris) return this
    val removedSource = this.photoUris.any { it !in distinctUris }
    if (!removedSource) {
        return copy(
            photoUris = distinctUris,
            fields = fields.mapValues { (_, field) -> field.copy(rejectedSuggestionValue = null) },
        )
    }
    val previousResult = resultJson?.let { runCatching { decodeBagExtractionResult(it) }.getOrNull() }
    val retainedEvidence = previousResult?.fieldEvidence.orEmpty().filterValues { evidence ->
        evidence.previewUri != null && evidence.previewUri in distinctUris
    }
    val retainedResult = previousResult?.takeIf { retainedEvidence.isNotEmpty() }?.copy(
        capturedPhotoUris = distinctUris.joinToString(","),
        ocrPrefill = BagPhotoScanSupport.buildPrefill(retainedEvidence),
        fieldEvidence = retainedEvidence,
        detectedBarcode = retainedEvidence["barcode"]?.value,
        detectedQrUrl = null,
        offLookupName = null,
        offLookupRoaster = null,
        thumbnailFocus = null,
        reviewHints = emptyList(),
    )
    val retainedFields = retainedResult?.toDraftFieldValues().orEmpty().mapKeys { it.key.wireName }
    return copy(
        photoUris = distinctUris,
        // Reject late results from the former source set even before another scan is queued.
        generationId = UUID.randomUUID().toString(),
        workId = null,
        recognitionRunState = RecognitionRunState.IDLE,
        resultJson = retainedResult?.encodeToStoredJson(),
        fields = fields.mapValues { (name, field) ->
            val candidate = retainedFields[name]
            val retainedValue = candidate != null && candidate.value == field.value
            val protectedValue = field.source == BagDraftFieldSource.USER ||
                field.source == BagDraftFieldSource.EXISTING_BAG || field.userRevision > 0L
            if (protectedValue || retainedValue) {
                field.copy(
                    pendingSuggestion = field.pendingSuggestion?.takeIf { it.value == candidate?.value },
                    rejectedSuggestionValue = null,
                )
            } else {
                BagDraftFieldValue(
                    pendingSuggestion = field.pendingSuggestion?.takeIf { it.value == candidate?.value },
                    reviewState = if (candidate != null) BagDraftReviewState.NEEDS_REVIEW else BagDraftReviewState.MISSING,
                )
            }
        },
    )
}

private fun BagScanDraft.mergeRecognitionFields(
    incomingFields: Map<BagDraftField, BagDraftFieldValue>,
    sourceRevision: Long,
    focusedFields: Set<BagDraftField>,
    terminal: Boolean,
): Map<String, BagDraftFieldValue> = fields.toMutableMap().also { merged ->
    val name = field(BagDraftField.NAME)
    val pendingNameRevision = name.pendingSuggestion?.sourceRevision ?: Long.MAX_VALUE
    if (terminal && BagDraftField.NAME !in incomingFields && sourceRevision > pendingNameRevision) {
        merged[BagDraftField.NAME.wireName] = name.copy(
            pendingSuggestion = null,
            reviewState = if (name.value.isNullOrBlank()) BagDraftReviewState.MISSING else name.reviewState,
        )
    }
    incomingFields.forEach { (draftField, candidate) ->
        val current = field(draftField)
        merged[draftField.wireName] = when {
            draftField in focusedFields || sourceRevision <= current.sourceRevision -> current
            candidate.value == current.value || candidate.value == current.rejectedSuggestionValue -> current
            current.userRevision == 0L && current.value.isNullOrBlank() &&
                candidate.reviewState == BagDraftReviewState.ACCEPTED -> current.copy(
                value = candidate.value,
                source = BagDraftFieldSource.RECOGNITION,
                sourceRevision = sourceRevision,
                reviewState = candidate.reviewState,
                pendingSuggestion = null,
            )
            candidate.value != null -> current.copy(
                pendingSuggestion = BagDraftSuggestion(candidate.value, sourceRevision),
                reviewState = if (current.value.isNullOrBlank()) {
                    BagDraftReviewState.NEEDS_REVIEW
                } else {
                    current.reviewState
                },
            )
            else -> current
        }
    }
}

private fun BagPhotoProcessingResult.updatedPhotoUrisOr(
    currentPhotoUris: List<String>,
): List<String> = capturedPhotoUris
    ?.split(',')
    ?.map(String::trim)
    ?.filter(String::isNotBlank)
    ?.distinct()
    ?: currentPhotoUris

private fun BagPhotoProcessingResult.resolveRecognitionRunState(
    incomingFields: Map<BagDraftField, BagDraftFieldValue>,
    terminal: Boolean,
    preference: RecognitionPreference,
): RecognitionRunState = when {
    terminal && capturedPhotoUris?.isBlank() == true -> RecognitionRunState.IDLE
    terminal && (
        llmStatus == LlmEnrichmentStatus.AUTHORIZATION_REQUIRED ||
            llmStatus == LlmEnrichmentStatus.SETUP_REQUIRED
        ) -> RecognitionRunState.IDLE
    terminal && llmStatus == LlmEnrichmentStatus.UNAVAILABLE -> when {
        preference == RecognitionPreference.ENABLED -> RecognitionRunState.RETRIABLE_FAILURE
        incomingFields.isNotEmpty() -> RecognitionRunState.COMPLETE
        else -> RecognitionRunState.IDLE
    }
    terminal && (
        llmStatus == LlmEnrichmentStatus.FAILED ||
            llmStatus == LlmEnrichmentStatus.TIMED_OUT ||
            incomingFields.isEmpty()
        ) -> RecognitionRunState.RETRIABLE_FAILURE
    terminal -> RecognitionRunState.COMPLETE
    incomingFields.isNotEmpty() -> RecognitionRunState.PARTIAL
    else -> RecognitionRunState.RUNNING
}

private fun BagPhotoProcessingResult.updatedRecognitionCapabilityOr(
    currentCapability: RecognitionCapability,
): RecognitionCapability = when (llmStatus) {
    LlmEnrichmentStatus.AUTHORIZATION_REQUIRED -> RecognitionCapability.AUTHORIZATION_REQUIRED
    LlmEnrichmentStatus.SETUP_REQUIRED -> RecognitionCapability.ASSET_SETUP_REQUIRED
    LlmEnrichmentStatus.UNAVAILABLE -> RecognitionCapability.TEMPORARILY_UNAVAILABLE
    LlmEnrichmentStatus.SUCCEEDED,
    LlmEnrichmentStatus.FAILED,
    LlmEnrichmentStatus.TIMED_OUT,
    -> RecognitionCapability.READY
    else -> currentCapability
}

internal fun BagScanDraft.applyUserEdit(
    field: BagDraftField,
    value: String?,
    nowMillis: Long,
): BagScanDraft {
    if (!isActive) return this
    val current = this.field(field)
    if (current.value == value && current.source == BagDraftFieldSource.USER && current.pendingSuggestion == null) return this
    return copy(
        updatedAtMillis = nowMillis,
        fields = fields + (
            field.wireName to current.copy(
                value = value,
                source = BagDraftFieldSource.USER,
                userRevision = current.userRevision + 1L,
                reviewState = if (value.isNullOrBlank()) {
                    BagDraftReviewState.MISSING
                } else {
                    BagDraftReviewState.ACCEPTED
                },
                pendingSuggestion = null,
                rejectedSuggestionValue = current.pendingSuggestion?.value?.takeUnless { it == value }
                    ?: current.rejectedSuggestionValue,
            )
        ),
    )
}

internal fun BagScanDraft.acceptPendingSuggestion(
    field: BagDraftField,
    nowMillis: Long,
    expectedSuggestionValue: String? = null,
): BagScanDraft {
    if (!isActive) return this
    val current = this.field(field)
    val suggestion = current.pendingSuggestion ?: return this
    if (expectedSuggestionValue != null && suggestion.value != expectedSuggestionValue) return this
    return copy(
        updatedAtMillis = nowMillis,
        fields = fields + (
            field.wireName to current.copy(
                value = suggestion.value,
                source = BagDraftFieldSource.USER,
                sourceRevision = suggestion.sourceRevision,
                userRevision = current.userRevision + 1L,
                reviewState = BagDraftReviewState.ACCEPTED,
                pendingSuggestion = null,
                rejectedSuggestionValue = null,
            )
        ),
    )
}

/** Older active drafts stored uncertain machine readings directly in their saved values. */
internal fun BagScanDraft.withReviewSafeFields(): BagScanDraft {
    if (!isActive) return this
    return copy(fields = fields.mapValues { (_, field) ->
        val value = field.value?.takeIf(String::isNotBlank)
        val unacceptedRecognition = field.source == BagDraftFieldSource.RECOGNITION &&
            field.userRevision == 0L && field.reviewState == BagDraftReviewState.NEEDS_REVIEW
        if (unacceptedRecognition && value != null) {
            field.copy(
                value = null,
                source = BagDraftFieldSource.EMPTY,
                pendingSuggestion = field.pendingSuggestion ?: BagDraftSuggestion(value, field.sourceRevision),
            )
        } else {
            field
        }
    })
}

internal fun BagScanDraft.withReviewLocation(location: BagDraftReviewLocation): BagScanDraft =
    if (!isActive || reviewLocation == location) this else copy(reviewLocation = location)

fun BagDraftStore.updateReviewLocation(
    context: Context,
    sessionId: String,
    location: BagDraftReviewLocation,
): BagScanDraft? = synchronized(this) {
    val current = read(context, sessionId) ?: return@synchronized null
    val next = current.withReviewLocation(location)
    if (next !== current) write(context, next)
    next
}

internal fun BagScanDraft.closeAsTombstone(
    phase: BagDraftPhase,
    nowMillis: Long,
): BagScanDraft {
    require(phase == BagDraftPhase.SAVED || phase == BagDraftPhase.DISCARDED)
    return copy(
        updatedAtMillis = nowMillis,
        phase = phase,
        photoUris = emptyList(),
        fields = emptyMap(),
        recognitionCapability = RecognitionCapability.READY,
        recognitionRunState = RecognitionRunState.IDLE,
        reviewContext = BagReviewContext.addNew(),
        resultJson = null,
        pendingExternalSetupReason = null,
        reviewLocation = BagDraftReviewLocation(),
    )
}

internal fun BagPhotoProcessingResult.toDraftFieldValues(): Map<BagDraftField, BagDraftFieldValue> {
    // Retained results can carry a sanitized prefill beside the original evidence.
    val evidenceByField = BagPhotoScanSupport.sanitizeFieldEvidence(fieldEvidence)
    val prefill = ocrPrefill
    val values = mapOf(
        BagDraftField.NAME to (prefill?.name ?: offLookupName),
        BagDraftField.ROASTER to (prefill?.roaster ?: offLookupRoaster),
        BagDraftField.ORIGIN to prefill?.origin,
        BagDraftField.REGION to prefill?.region,
        BagDraftField.FARM to prefill?.farm,
        BagDraftField.ALTITUDE to prefill?.altitude,
        BagDraftField.ROAST_LEVEL to prefill?.roastLevel,
        BagDraftField.BARCODE to detectedBarcode,
        BagDraftField.WEIGHT to prefill?.weight,
        BagDraftField.VARIETY to prefill?.variety,
        BagDraftField.PROCESS_TYPE to prefill?.processType,
        BagDraftField.TASTING_NOTES to prefill?.tastingNotes,
        BagDraftField.IS_DECAF to prefill?.isDecaf?.toString(),
        BagDraftField.DECAF_PROCESS to evidenceByField[BagDraftField.DECAF_PROCESS.wireName]?.value
            ?.takeIf { prefill?.isDecaf == true && DecafProcess.fromStorageKey(it) == DecafProcess.EA_SUGARCANE },
        BagDraftField.ROAST_DATE to prefill?.roastDate,
        BagDraftField.EXPIRY_DATE to prefill?.expiryDate,
    )
    return values.mapNotNull { (field, rawValue) ->
        val value = rawValue?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val confidence = evidenceByField[field.wireName]?.takeIf { it.value == value }?.confidence
        val reviewState = if (confidence == BagFieldConfidence.HIGH) {
            BagDraftReviewState.ACCEPTED
        } else {
            BagDraftReviewState.NEEDS_REVIEW
        }
        field to BagDraftFieldValue(value = value, reviewState = reviewState)
    }.toMap()
}

private val BagDraftJson = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
}

/** Private, no-backup, atomic persistence for resumable coffee drafts. */
object BagDraftStore {
    private const val DIRECTORY_NAME = "bag_scan_drafts"
    private val changes = MutableStateFlow(0L)

    fun observeActive(context: Context): Flow<List<BagScanDraft>> = changes
        .onStart { emit(changes.value) }
        .map { readActive(context) }

    @Synchronized
    fun ensure(
        context: Context,
        sessionId: String,
        photoUris: List<String>,
        reviewContext: BagReviewContext,
        preference: RecognitionPreference,
        nowMillis: Long = System.currentTimeMillis(),
    ): BagScanDraft {
        val current = read(context, sessionId)
        val next = when {
            current == null -> newBagScanDraft(sessionId, photoUris, reviewContext, preference, nowMillis)
            !current.isActive -> current
            else -> current.withPhotoUris(photoUris).copy(
                updatedAtMillis = nowMillis,
                reviewContext = reviewContext,
                recognitionPreference = preference,
            )
        }
        if (next != current) write(context, next)
        return next
    }

    @Synchronized
    fun beginGeneration(
        context: Context,
        sessionId: String,
        generationId: String,
        workId: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
    ): BagScanDraft? = update(directory(context), sessionId) { draft ->
        if (!draft.isActive) draft else draft.copy(
            generationId = generationId,
            workId = workId ?: draft.workId,
            updatedAtMillis = nowMillis,
            recognitionRunState = RecognitionRunState.RUNNING,
        )
    }

    @Synchronized
    fun attachWork(
        context: Context,
        sessionId: String,
        generationId: String,
        workId: String,
    ): BagScanDraft? = update(directory(context), sessionId) { draft ->
        if (!draft.isActive || draft.generationId != generationId) draft else draft.copy(workId = workId)
    }

    /** Persist the new review owner before former rescan work is cancelled. */
    @Synchronized
    fun convertRescanToNewBag(
        context: Context,
        sessionId: String,
        expectedGenerationId: String?,
        nowMillis: Long = System.currentTimeMillis(),
    ): BagScanDraft? = update(directory(context), sessionId) { draft ->
        draft.convertRescanToNewBag(expectedGenerationId, UUID.randomUUID().toString(), nowMillis)
    }

    @Synchronized
    fun applyResult(
        context: Context,
        sessionId: String,
        generationId: String,
        workId: String?,
        result: BagPhotoProcessingResult,
        terminal: Boolean,
        focusedFields: Set<BagDraftField> = emptySet(),
        nowMillis: Long = System.currentTimeMillis(),
    ): BagScanDraft? {
        var protectedFields = focusedFields
        return update(directory(context), sessionId, afterWrite = { before, after ->
            bagDraftMergeFieldDiagnostics(before, after, result, protectedFields, terminal)
                .forEach(ScanPipelineDiagnostics::recordField)
        }) { draft ->
            protectedFields = focusedFields + BagDraftFocusRegistry.fields(sessionId)
            draft.applyRecognitionResult(
                incoming = result,
                sourceRevision = nowMillis.coerceAtLeast(draft.updatedAtMillis + 1L),
                generationId = generationId,
                workId = workId,
                focusedFields = protectedFields,
                terminal = terminal,
            )
        }
    }

    @Synchronized
    fun applyUserEdit(
        context: Context,
        sessionId: String,
        field: BagDraftField,
        value: String?,
        nowMillis: Long = System.currentTimeMillis(),
    ): BagScanDraft? = update(directory(context), sessionId, afterWrite = { before, after ->
        bagDraftReviewFieldDiagnostic(before, after, field)?.let(ScanPipelineDiagnostics::recordField)
    }) { draft ->
        draft.applyUserEdit(field, value, nowMillis.coerceAtLeast(draft.updatedAtMillis + 1L))
    }

    @Synchronized
    fun acceptSuggestion(
        context: Context,
        sessionId: String,
        field: BagDraftField,
        nowMillis: Long = System.currentTimeMillis(),
        expectedSuggestionValue: String? = null,
    ): BagScanDraft? = update(directory(context), sessionId, afterWrite = { before, after ->
        bagDraftReviewFieldDiagnostic(before, after, field, acceptedSuggestion = true)
            ?.let(ScanPipelineDiagnostics::recordField)
    }) { draft ->
        draft.acceptPendingSuggestion(
            field,
            nowMillis.coerceAtLeast(draft.updatedAtMillis + 1L),
            expectedSuggestionValue,
        )
    }

    @Synchronized
    fun markPhase(
        context: Context,
        sessionId: String,
        phase: BagDraftPhase,
        nowMillis: Long = System.currentTimeMillis(),
    ): BagScanDraft? = markPhase(directory(context), sessionId, phase, nowMillis)

    @Synchronized
    internal fun markPhase(
        directory: File,
        sessionId: String,
        phase: BagDraftPhase,
        nowMillis: Long = System.currentTimeMillis(),
        fileSync: FileSync = AndroidFileSync,
        directorySync: DirectorySync = AndroidDirectorySync,
        emit: (ScanLifecycleDiagnostic) -> Unit = ScanAnalyticsTracker::trackLifecycle,
        emitField: (ScanFieldDiagnostic) -> Unit = ScanPipelineDiagnostics::recordField,
    ): BagScanDraft? {
        val current = read(directory, sessionId)
        if (current == null) {
            clearFocusForClosedPhase(sessionId, phase)
            return null
        }
        val next = when {
            !current.isActive -> current
            phase == BagDraftPhase.SAVED || phase == BagDraftPhase.DISCARDED ->
                current.closeAsTombstone(phase, nowMillis)
            else -> current.copy(phase = phase, updatedAtMillis = nowMillis)
        }
        if (next != current) {
            write(directory, next, fileSync, directorySync)
            changes.value += 1L
            bagDraftPhaseDiagnostic(current, next)?.let { recordBagScanLifecycle(it, emit) }
            if (next.phase == BagDraftPhase.SAVED) {
                emitBagDraftFieldDiagnostics { bagDraftSavedFieldDiagnostics(current).forEach(emitField) }
            }
        }
        clearFocusForClosedPhase(sessionId, phase)
        return next
    }

    private fun clearFocusForClosedPhase(sessionId: String, phase: BagDraftPhase) {
        if (phase == BagDraftPhase.SAVED || phase == BagDraftPhase.DISCARDED) {
            BagDraftFocusRegistry.clear(sessionId)
        }
    }

    fun isAcceptingResult(context: Context, sessionId: String, generationId: String): Boolean =
        read(context, sessionId)?.let { draft ->
            draft.isActive && (draft.generationId == null || draft.generationId == generationId)
        } == true

    fun read(context: Context, sessionId: String): BagScanDraft? =
        read(directory(context), sessionId)

    fun readActive(context: Context): List<BagScanDraft> =
        readAll(directory(context)).filter(BagScanDraft::isActive).sortedByDescending { it.updatedAtMillis }

    fun findByWorkId(context: Context, workId: String): BagScanDraft? =
        readAll(directory(context)).firstOrNull { it.workId == workId }

    @Synchronized
    fun write(context: Context, draft: BagScanDraft) {
        write(directory(context), draft)
        changes.value += 1L
    }

    @Synchronized
    internal fun update(
        directory: File,
        sessionId: String,
        fileSync: FileSync = AndroidFileSync,
        directorySync: DirectorySync = AndroidDirectorySync,
        afterWrite: ((BagScanDraft, BagScanDraft) -> Unit)? = null,
        transform: (BagScanDraft) -> BagScanDraft,
    ): BagScanDraft? {
        val current = read(directory, sessionId) ?: return null
        val next = transform(current)
        if (next != current) {
            write(directory, next, fileSync, directorySync)
            changes.value += 1L
            if (afterWrite != null) emitBagDraftFieldDiagnostics { afterWrite(current, next) }
        }
        return next
    }

    internal fun write(
        directory: File,
        draft: BagScanDraft,
        fileSync: FileSync = AndroidFileSync,
        directorySync: DirectorySync = AndroidDirectorySync,
    ) {
        val destination = draftFile(directory, draft.sessionId)
        val temporary = File(destination.parentFile, ".${destination.name}.tmp")
        check(destination.parentFile?.exists() == true || destination.parentFile?.mkdirs() == true) {
            "Could not create bag draft directory"
        }
        try {
            requireSafeDestination(destination)
            require(!Files.isSymbolicLink(temporary.toPath())) {
                "Bag draft temporary file cannot be a symbolic link"
            }
            FileOutputStream(temporary).use { output ->
                output.write(BagDraftJson.encodeToString(draft).toByteArray(Charsets.UTF_8))
                output.flush()
            }
            fileSync.sync(temporary)
            Files.move(
                temporary.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            directorySync.sync(directory)
        } finally {
            temporary.delete()
        }
    }

    internal fun read(directory: File, sessionId: String): BagScanDraft? {
        val file = draftFile(directory, sessionId).takeIf(::isSafeRegularFile) ?: return null
        return runCatching { BagDraftJson.decodeFromString<BagScanDraft>(file.readText()) }
            .onFailure { error -> Tracebox.log.error(error, BagDraftStoreTraceboxTemplates.FAILED_TO_READ_BAG_DRAFT) }
            .getOrNull()
            ?.takeIf { it.schemaVersion <= BAG_DRAFT_SCHEMA_VERSION }
            ?.withReviewSafeFields()
    }

    internal fun readAll(directory: File): List<BagScanDraft> {
        if (!directory.isDirectory || Files.isSymbolicLink(directory.toPath())) return emptyList()
        return directory.listFiles()
            .orEmpty()
            .filter { it.name.startsWith("draft_") && it.name.endsWith(".json") }
            .mapNotNull { file ->
                val sessionId = file.name.removePrefix("draft_").removeSuffix(".json")
                runCatching { read(directory, sessionId) }.getOrNull()
            }
    }

    private fun directory(context: Context): File = File(context.noBackupFilesDir, DIRECTORY_NAME)

    private fun draftFile(directory: File, sessionId: String): File {
        val normalizedSessionId = UUID.fromString(sessionId).toString()
        return directory.toPath().toAbsolutePath().normalize()
            .resolve("draft_$normalizedSessionId.json")
            .toFile()
    }

    private fun requireSafeDestination(destination: File) {
        if (!Files.exists(destination.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        require(isSafeRegularFile(destination)) {
            "Bag draft destination must be a non-symlink regular file"
        }
    }

    private fun isSafeRegularFile(file: File): Boolean =
        !Files.isSymbolicLink(file.toPath()) &&
            Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)
}
