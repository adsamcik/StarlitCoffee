package com.adsamcik.starlitcoffee.data.work

import com.adsamcik.starlitcoffee.domain.scandiagnostics.scanCorrelationKey
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldCheckpoint
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDecision
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDiagnostic
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldReason
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoProcessingResult
import com.adsamcik.starlitcoffee.util.DirectorySync
import com.adsamcik.starlitcoffee.util.FileSync
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrExtractionResult
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BagDraftFieldTelemetryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `blank terminal name and autofilled OCR name have different outcomes`() {
        val before = draft()
        val blank = BagPhotoProcessingResult()
        val missing = bagDraftMergeFieldDiagnostics(before, apply(before, blank), blank, emptySet(), true).single()
        assertEquals(BagDraftField.NAME, missing.field)
        assertEquals(ScanFieldCheckpoint.DRAFT_MERGE, missing.checkpoint)
        assertEquals(ScanFieldDecision.MISSING, missing.decision)
        assertEquals(ScanFieldReason.NO_CANDIDATE, missing.reason)

        val result = nameResult(BagFieldConfidence.HIGH)
        val applied = apply(before, result)
        val recognized = bagDraftMergeFieldDiagnostics(before, applied, result, emptySet(), true).single()
        assertEquals(ScanFieldDecision.APPLIED, recognized.decision)
        assertEquals(BagFieldSourceType.OCR, recognized.source)
        assertEquals(scanCorrelationKey(WORK), recognized.context.workKey)
        assertEquals(1, recognized.context.photoCount)
        assertTrue(bagDraftMergeFieldDiagnostics(applied, apply(applied, result, now = 300), result, emptySet(), true).isEmpty())
    }

    @Test
    fun `uncertain and user-owned names remain suggestions and repeat partials stay quiet`() {
        val before = draft()
        val result = nameResult(BagFieldConfidence.MEDIUM)
        val pending = apply(before, result, terminal = false)
        val automatic = bagDraftMergeFieldDiagnostics(before, pending, result, emptySet(), false).single()
        assertEquals(ScanFieldDecision.PENDING, automatic.decision)
        assertEquals(ScanFieldReason.REVIEW_REQUIRED, automatic.reason)
        assertTrue(bagDraftMergeFieldDiagnostics(
            pending, apply(pending, result, terminal = false, now = 300), result, emptySet(), false,
        ).isEmpty())

        val edited = before.applyUserEdit(BagDraftField.NAME, "User entry", 110)
        val outcome = bagDraftMergeFieldDiagnostics(edited, apply(edited, result), result, emptySet(), true).single()
        assertEquals(ScanFieldDecision.PENDING, outcome.decision)
        assertEquals(ScanFieldReason.USER_OWNED, outcome.reason)
    }

    @Test
    fun `focus and prior rejection explain a withheld name while stale or closed work emits nothing`() {
        val before = draft()
        val result = nameResult(BagFieldConfidence.HIGH)
        val focus = setOf(BagDraftField.NAME)
        val deferred = bagDraftMergeFieldDiagnostics(before, apply(before, result, focus = focus), result, focus, true).single()
        assertEquals(ScanFieldDecision.PRESERVED, deferred.decision)
        assertEquals(ScanFieldReason.FOCUSED, deferred.reason)

        val rejected = before.copy(fields = mapOf("name" to BagDraftFieldValue(rejectedSuggestionValue = "Fixture title")))
        val suppressed = bagDraftMergeFieldDiagnostics(rejected, apply(rejected, result), result, emptySet(), true).single()
        assertEquals(ScanFieldReason.PREVIOUSLY_REJECTED, suppressed.reason)
        assertEquals(ScanFieldDecision.REJECTED, suppressed.decision)

        val stale = apply(before, result, generation = STALE_GENERATION)
        val closed = before.closeAsTombstone(BagDraftPhase.DISCARDED, 150)
        assertTrue(bagDraftMergeFieldDiagnostics(before, stale, result, emptySet(), true).isEmpty())
        assertTrue(bagDraftMergeFieldDiagnostics(closed, apply(closed, result), result, emptySet(), true).isEmpty())
    }

    @Test
    fun `manual name entry is one event, and machine edits, clears, acceptance and rejection stay distinct`() {
        val before = draft()
        val firstLetter = before.applyUserEdit(BagDraftField.NAME, "L", 150)
        val typedName = firstLetter.applyUserEdit(BagDraftField.NAME, "Label title", 200)
        assertNull(review(before, before.applyUserEdit(BagDraftField.NAME, " ", 125)))
        assertEquals(ScanFieldDecision.MANUAL_ENTRY, review(before, firstLetter)?.decision)
        assertEquals(ScanFieldReason.NO_CANDIDATE, review(before, firstLetter)?.reason)
        assertNull(review(firstLetter, typedName))
        assertEquals(ScanFieldDecision.CLEARED, review(typedName, typedName.applyUserEdit(BagDraftField.NAME, "", 250))?.decision)

        val automatic = apply(before, nameResult(BagFieldConfidence.HIGH))
        assertEquals(ScanFieldDecision.EDITED, review(automatic, automatic.applyUserEdit(BagDraftField.NAME, "Edited title", 300))?.decision)
        val pending = apply(before, nameResult(BagFieldConfidence.MEDIUM))
        assertEquals(ScanFieldReason.REVIEW_REQUIRED, review(pending, pending.applyUserEdit(BagDraftField.NAME, "Typed title", 300))?.reason)
        val kept = pending.applyUserEdit(BagDraftField.NAME, "", 300)
        assertEquals(ScanFieldDecision.REJECTED, review(pending, kept)?.decision)
        val accepted = pending.acceptPendingSuggestion(BagDraftField.NAME, 300)
        assertEquals(ScanFieldDecision.ACCEPTED, bagDraftReviewFieldDiagnostic(pending, accepted, BagDraftField.NAME, true)?.decision)
    }

    @Test
    fun `merge reports only after persistence and ignores failed writes and stale transactions`() {
        val before = draft()
        val directory = temporaryFolder.newFolder()
        val events = mutableListOf<ScanFieldDiagnostic>()
        val result = nameResult(BagFieldConfidence.HIGH)
        BagDraftStore.write(directory, before, FileSync {}, DirectorySync {})
        val emit: (BagScanDraft, BagScanDraft) -> Unit = { prior, after ->
            assertEquals(after, BagDraftStore.read(directory, SESSION))
            events += bagDraftMergeFieldDiagnostics(prior, after, result, emptySet(), true)
        }

        assertThrows(IOException::class.java) {
            BagDraftStore.update(directory, SESSION, FileSync { throw IOException() }, DirectorySync {}, emit) { apply(it, result) }
        }
        BagDraftStore.update(directory, SESSION, FileSync {}, DirectorySync {}, emit) { apply(it, result, generation = STALE_GENERATION) }
        assertTrue(events.isEmpty())
        assertEquals(before, BagDraftStore.read(directory, SESSION))
        BagDraftStore.update(directory, SESSION, FileSync {}, DirectorySync {}, emit) { apply(it, result) }
        assertEquals(ScanFieldDecision.APPLIED, events.single().decision)
    }

    @Test
    fun `save records committed populated fields once even when the review lifecycle repeats`() {
        val active = draft().applyUserEdit(BagDraftField.NAME, "User entry", 150)
        val directory = temporaryFolder.newFolder()
        BagDraftStore.write(directory, active, FileSync {}, DirectorySync {})
        val events = mutableListOf<ScanFieldDiagnostic>()
        repeat(2) {
            BagDraftStore.markPhase(
                directory, SESSION, BagDraftPhase.SAVED, 250, FileSync {}, DirectorySync {},
                emit = {}, emitField = events::add,
            )
        }
        val saved = events.single()
        assertEquals(BagDraftField.NAME, saved.field)
        assertEquals(ScanFieldCheckpoint.REVIEW, saved.checkpoint)
        assertEquals(ScanFieldDecision.SAVED, saved.decision)
        assertEquals(ScanFieldReason.USER_OWNED, saved.reason)
        assertEquals(scanCorrelationKey(SESSION), saved.context.sessionKey)
        assertTrue(requireNotNull(BagDraftStore.read(directory, SESSION)).fields.isEmpty())
    }

    @Test
    fun `rescan does not claim individual inventory fields from the draft snapshot`() {
        val rescan = draft().copy(reviewContext = BagReviewContext.rescan(7))
            .applyUserEdit(BagDraftField.NAME, "User entry", 150)
        assertTrue(bagDraftSavedFieldDiagnostics(rescan).isEmpty())
    }

    private fun draft() = BagScanDraft(
        sessionId = SESSION, generationId = GENERATION, workId = WORK, createdAtMillis = 100, updatedAtMillis = 100,
        photoUris = listOf("content://private/label"),
    )

    private fun apply(
        draft: BagScanDraft,
        result: BagPhotoProcessingResult,
        focus: Set<BagDraftField> = emptySet(),
        terminal: Boolean = true,
        now: Long = 200,
        generation: String = GENERATION,
    ) = draft.applyRecognitionResult(result, now, generation, WORK, focus, terminal)

    private fun review(before: BagScanDraft, after: BagScanDraft) =
        bagDraftReviewFieldDiagnostic(before, after, BagDraftField.NAME)

    private fun nameResult(confidence: BagFieldConfidence) = BagPhotoProcessingResult(
        ocrPrefill = OcrExtractionResult(name = "Fixture title"),
        fieldEvidence = mapOf("name" to BagFieldEvidence(
            fieldName = "name", value = "Fixture title", sourceType = BagFieldSourceType.OCR, confidence = confidence,
        )),
    )

    private companion object {
        const val SESSION = "e7438d8a-6c2a-419d-b7d1-ecbb826a37f1"
        const val GENERATION = "821266ff-95eb-4849-b59a-8f441d67b2df"
        const val WORK = "e4f47257-cb16-421b-9bfc-b16efa54b604"
        const val STALE_GENERATION = "fb46a572-03bd-4eb6-a3fb-fe4f47ac8f88"
    }
}
