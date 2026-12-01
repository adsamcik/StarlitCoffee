package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.work.BagDraftField
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldCheckpoint
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDecision
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDiagnostic
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldReason
import com.adsamcik.starlitcoffee.scan.observability.ScanOcrPass
import com.adsamcik.starlitcoffee.scan.observability.ScanPhotoScope
import com.adsamcik.starlitcoffee.scan.observability.ScanPipelineDiagnostics
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoProcessingResult
import com.adsamcik.starlitcoffee.util.BagPhotoScanSupport
import kotlinx.coroutines.currentCoroutineContext

internal typealias GroundingObserver = (String, BagFieldSourceType, ScanFieldDecision, ScanFieldReason?) -> Unit

internal fun GroundingObserver.reportDecision(candidate: BagFieldCandidate, grounded: BagFieldCandidate?, rejection: ScanFieldReason) {
    val decision = if (grounded == null) ScanFieldDecision.REJECTED else ScanFieldDecision.GROUNDED
    val reason = when {
        grounded == null -> rejection
        candidate.fieldName == "name" && grounded.value != candidate.value -> ScanFieldReason.REPAIRED_JOINED_TITLE
        else -> null
    }
    invoke(candidate.fieldName, candidate.sourceType, decision, reason)
}

internal suspend fun observeGrounding(
    checkpoint: ScanFieldCheckpoint,
    candidates: List<BagFieldCandidate>,
    expected: Collection<String>,
    hasResponse: Boolean,
    ground: (GroundingObserver?) -> List<BagFieldCandidate>,
): List<BagFieldCandidate> {
    val context = currentCoroutineContext()[ScanDiagnosticContext] ?: return ground(null)
    fun observe(fieldName: String, source: BagFieldSourceType, decision: ScanFieldDecision, reason: ScanFieldReason?) {
        val field = BagDraftField.fromWireName(fieldName) ?: return
        ScanPipelineDiagnostics.recordField(ScanFieldDiagnostic(context, checkpoint, field, decision, reason, source))
    }
    if (hasResponse) {
        val returned = candidates.mapTo(mutableSetOf(), BagFieldCandidate::fieldName)
        for (missing in expected - returned) {
            observe(missing, BagFieldSourceType.LLM, ScanFieldDecision.MISSING, ScanFieldReason.NO_PARSED_CANDIDATE)
        }
    }
    return ground(::observe)
}

internal suspend fun recordFieldFiltering(
    checkpoint: ScanFieldCheckpoint,
    proposed: List<BagFieldCandidate>,
    kept: List<BagFieldCandidate>,
    rejection: ScanFieldReason,
    reportKept: Boolean = true,
) {
    val context = currentCoroutineContext()[ScanDiagnosticContext] ?: return
    val keys = kept.mapTo(mutableSetOf()) { it.fieldName to it.value }
    for (candidate in proposed) {
        val field = BagDraftField.fromWireName(candidate.fieldName) ?: continue
        val accepted = (candidate.fieldName to candidate.value) in keys
        if (!accepted || reportKept) {
            ScanPipelineDiagnostics.recordField(
                ScanFieldDiagnostic(context, checkpoint, field,
                    if (accepted) ScanFieldDecision.SELECTED else ScanFieldDecision.REJECTED,
                    rejection.takeUnless { accepted }, candidate.sourceType),
            )
        }
    }
}

internal fun recordOcrPassFields(
    context: ScanDiagnosticContext,
    ordinal: Int,
    label: String,
    readings: List<BagOcrDraftFields.Reading>,
) {
    val pass = ScanOcrPass.entries.firstOrNull { it.name.equals(label, ignoreCase = true) } ?: return
    val scope = ScanPhotoScope(ordinal, pass)
    val fields = readings.mapNotNull { BagDraftField.fromWireName(it.field) }.toSet()
    // Report sparse positive readings and an explicit gap for the critical field.
    for (field in fields + BagDraftField.NAME) {
        val found = field in fields
        ScanPipelineDiagnostics.recordField(
            ScanFieldDiagnostic(
                context, ScanFieldCheckpoint.OCR_PASS, field,
                if (found) ScanFieldDecision.CANDIDATE else ScanFieldDecision.MISSING,
                reason = ScanFieldReason.NO_CAPTIONED_CANDIDATE.takeUnless { found },
                source = BagFieldSourceType.OCR, count = if (found) 1 else 0, photo = scope,
            ),
        )
    }
}

internal suspend fun recordFieldResolution(
    checkpoint: ScanFieldCheckpoint,
    evidence: Map<String, BagFieldEvidence>,
    expected: List<String>,
    layoutTitle: Boolean = false,
    lookup: BagPhotoProcessingResult? = null,
    emit: (ScanFieldDiagnostic) -> Unit = ScanPipelineDiagnostics::recordField,
) {
    val context = currentCoroutineContext()[ScanDiagnosticContext] ?: return
    val sanitized = BagPhotoScanSupport.sanitizeFieldEvidence(evidence)
    for (fieldName in expected) {
        val field = BagDraftField.fromWireName(fieldName) ?: continue
        val before = evidence[fieldName]
        val after = sanitized[fieldName]
        if (before != null && after == null) {
            emit(ScanFieldDiagnostic(context, checkpoint, field, ScanFieldDecision.REJECTED,
                ScanFieldReason.SANITIZATION_REMOVED, before.sourceType))
        }
        val source = after?.sourceType ?: when {
            field == BagDraftField.NAME && !lookup?.offLookupName.isNullOrBlank() -> BagFieldSourceType.BARCODE_LOOKUP
            field == BagDraftField.ROASTER && !lookup?.offLookupRoaster.isNullOrBlank() -> BagFieldSourceType.BARCODE_LOOKUP
            else -> null
        }
        val reason = when {
            source == null -> ScanFieldReason.NO_CANDIDATE
            field == BagDraftField.NAME && layoutTitle -> ScanFieldReason.LAYOUT_TITLE
            after != null && after.value != before?.value -> ScanFieldReason.SANITIZATION_CHANGED
            else -> null
        }
        val decision = if (source == null) ScanFieldDecision.MISSING else ScanFieldDecision.SELECTED
        emit(ScanFieldDiagnostic(context, checkpoint, field, decision, reason, source))
    }
}
