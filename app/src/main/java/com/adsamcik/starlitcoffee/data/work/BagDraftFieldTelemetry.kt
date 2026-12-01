package com.adsamcik.starlitcoffee.data.work

import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldCheckpoint
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDecision
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDiagnostic
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldReason
import com.adsamcik.starlitcoffee.util.BagPhotoProcessingResult

/** Project committed draft state into closed codes. Values never enter a diagnostic. */
internal fun bagDraftMergeFieldDiagnostics(
    before: BagScanDraft,
    after: BagScanDraft,
    result: BagPhotoProcessingResult,
    focusedFields: Set<BagDraftField>,
    terminal: Boolean,
): List<ScanFieldDiagnostic> {
    if (!before.isActive || before == after) return emptyList()
    val context = after.fieldDiagnosticContext(before.workId)
    val incoming = result.toDraftFieldValues()
    val resultChanged = before.resultJson != after.resultJson
    val terminalOutcome = terminal && (resultChanged || before.recognitionRunState != after.recognitionRunState ||
        before.generationId != after.generationId)
    return buildList {
        incoming.forEach { (field, candidate) ->
            val prior = before.field(field)
            val merged = after.field(field)
            val decision = mergeFieldDecision(prior, merged, candidate, field in focusedFields, resultChanged || terminalOutcome)
                ?: return@forEach
            val source = result.fieldEvidence[field.wireName]?.takeIf { it.value == candidate.value }?.sourceType
            add(ScanFieldDiagnostic(context, ScanFieldCheckpoint.DRAFT_MERGE, field, decision.first, decision.second, source))
        }
        if (terminalOutcome && BagDraftField.NAME !in incoming) {
            val prior = before.field(BagDraftField.NAME)
            val merged = after.field(BagDraftField.NAME)
            val decision = when {
                prior.pendingSuggestion != null && merged.pendingSuggestion == null -> ScanFieldDecision.REJECTED
                merged.value.isNullOrBlank() -> ScanFieldDecision.MISSING
                else -> ScanFieldDecision.PRESERVED
            }
            add(ScanFieldDiagnostic(
                context, ScanFieldCheckpoint.DRAFT_MERGE, BagDraftField.NAME, decision, ScanFieldReason.NO_CANDIDATE,
            ))
        }
    }
}

private fun mergeFieldDecision(
    prior: BagDraftFieldValue,
    after: BagDraftFieldValue,
    candidate: BagDraftFieldValue,
    focused: Boolean,
    recordSuppression: Boolean,
): Pair<ScanFieldDecision, ScanFieldReason?>? = when {
    after.source == BagDraftFieldSource.RECOGNITION && after.value != prior.value && after.value == candidate.value ->
        ScanFieldDecision.APPLIED to null
    after.pendingSuggestion != null && after.pendingSuggestion.value != prior.pendingSuggestion?.value ->
        ScanFieldDecision.PENDING to pendingReason(prior)
    recordSuppression && focused && candidate.value != prior.value -> ScanFieldDecision.PRESERVED to ScanFieldReason.FOCUSED
    recordSuppression && candidate.value != null && candidate.value == prior.rejectedSuggestionValue ->
        ScanFieldDecision.REJECTED to ScanFieldReason.PREVIOUSLY_REJECTED
    else -> null
}

private fun pendingReason(prior: BagDraftFieldValue): ScanFieldReason = when {
    prior.source == BagDraftFieldSource.USER || prior.userRevision > 0L -> ScanFieldReason.USER_OWNED
    !prior.value.isNullOrBlank() -> ScanFieldReason.EXISTING_VALUE
    else -> ScanFieldReason.REVIEW_REQUIRED
}

internal fun bagDraftReviewFieldDiagnostic(
    before: BagScanDraft,
    after: BagScanDraft,
    field: BagDraftField,
    acceptedSuggestion: Boolean = false,
): ScanFieldDiagnostic? {
    if (!before.isActive || before == after) return null
    val prior = before.field(field)
    val reviewed = after.field(field)
    val keptOwnValue = prior.value.orEmpty().trim() == reviewed.value.orEmpty().trim() && prior.pendingSuggestion != null &&
        reviewed.rejectedSuggestionValue == prior.pendingSuggestion.value
    val decision = when {
        acceptedSuggestion -> ScanFieldDecision.ACCEPTED
        keptOwnValue -> ScanFieldDecision.REJECTED
        !prior.value.isNullOrBlank() && reviewed.value.isNullOrBlank() -> ScanFieldDecision.CLEARED
        prior.value.isNullOrBlank() && !reviewed.value.isNullOrBlank() -> ScanFieldDecision.MANUAL_ENTRY
        prior.source != BagDraftFieldSource.USER && !reviewed.value.isNullOrBlank() && prior.value != reviewed.value ->
            ScanFieldDecision.EDITED
        else -> return null
    }
    val reason = when (decision) {
        ScanFieldDecision.MANUAL_ENTRY -> if (prior.pendingSuggestion == null) {
            ScanFieldReason.NO_CANDIDATE
        } else {
            ScanFieldReason.REVIEW_REQUIRED
        }
        ScanFieldDecision.REJECTED -> ScanFieldReason.USER_OWNED
        else -> null
    }
    return ScanFieldDiagnostic(after.fieldDiagnosticContext(), ScanFieldCheckpoint.REVIEW, field, decision, reason)
}

internal fun bagDraftSavedFieldDiagnostics(draft: BagScanDraft): List<ScanFieldDiagnostic> {
    // Rescan saves a separately selected inventory delta, so its draft alone
    // cannot establish which individual fields were committed.
    if (draft.reviewContext.mode != BagReviewMode.ADD_NEW) return emptyList()
    val context = draft.fieldDiagnosticContext()
    return BagDraftField.entries.mapNotNull { field ->
        val saved = draft.field(field)
        if (saved.value.isNullOrBlank()) return@mapNotNull null
        val reason = ScanFieldReason.USER_OWNED.takeIf { saved.source == BagDraftFieldSource.USER }
        ScanFieldDiagnostic(context, ScanFieldCheckpoint.REVIEW, field, ScanFieldDecision.SAVED, reason)
    }
}

private fun BagScanDraft.fieldDiagnosticContext(previousWorkId: String? = null): ScanDiagnosticContext =
    bagScanDiagnosticContext(sessionId, generationId, workId ?: previousWorkId, photoUris.joinToString(","), reviewContext)

/** Diagnostics are best effort and must never fail a completed draft write. */
internal fun emitBagDraftFieldDiagnostics(emit: () -> Unit) {
    runCatching(emit)
}
