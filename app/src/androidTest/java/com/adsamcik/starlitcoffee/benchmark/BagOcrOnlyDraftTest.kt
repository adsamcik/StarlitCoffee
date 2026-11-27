package com.adsamcik.starlitcoffee.benchmark

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.starlitcoffee.data.network.llm.StubLlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.ocr.MlKitOcrService
import com.adsamcik.starlitcoffee.data.work.BagDraftField
import com.adsamcik.starlitcoffee.data.work.BagDraftPhase
import com.adsamcik.starlitcoffee.data.work.BagDraftStore
import com.adsamcik.starlitcoffee.data.work.BagReviewContext
import com.adsamcik.starlitcoffee.data.work.BagScanDraft
import com.adsamcik.starlitcoffee.data.work.decodeBagExtractionResult
import com.adsamcik.starlitcoffee.test.corpus.BagFieldScorer
import com.adsamcik.starlitcoffee.test.corpus.BagScore
import com.adsamcik.starlitcoffee.test.corpus.CoffeeBagCorpusLoader
import com.adsamcik.starlitcoffee.test.corpus.FieldOutcome
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoProcessingResult
import com.adsamcik.starlitcoffee.util.LlmEnrichmentStatus
import com.adsamcik.starlitcoffee.util.RecognitionPreference
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Run explicitly with `-e starlit.ocr.only true` after pushing the synthetic fixtures. */
@RunWith(AndroidJUnit4::class)
class BagOcrOnlyDraftTest {
    @Test
    fun moonlitOrchardReopensWithEvidence() = runBlocking<Unit> {
        val scan = scanToDraft("scb-001-en-q0")
        val evidenceByField = scan.storedResult.fieldEvidence
        val requiredFields = mapOf(
            BagDraftField.ORIGIN to "origin",
            BagDraftField.REGION to "region",
            BagDraftField.PROCESS_TYPE to "process",
            BagDraftField.WEIGHT to "weight",
            BagDraftField.ROAST_LEVEL to "roastLevel",
            BagDraftField.ROAST_DATE to "roastDate",
            BagDraftField.EXPIRY_DATE to "expiryDate",
        )
        for ((field, metadataKey) in requiredFields) {
            val score = scan.score.fields.single { it.metadataKey == metadataKey }
            assertEquals(score.toString(), FieldOutcome.EXACT, score.outcome)
            val evidence = requireNotNull(evidenceByField[field.wireName]) { "No persisted evidence for $field" }
            val draftField = scan.draft.field(field)
            assertEquals("Reopened draft field $field", score.actual, draftField.value ?: draftField.pendingSuggestion?.value)
            assertTrue("No supporting text for $field", !evidence.supportingText.isNullOrBlank())
            assertTrue("No source photo for $field", evidence.previewUri?.let { it in scan.draft.photoUris } == true)
            assertTrue("Non-OCR evidence for $field", evidence.sourceType in setOf(BagFieldSourceType.OCR, BagFieldSourceType.CONSENSUS))
        }
        val weightBounds = requireNotNull(evidenceByField.getValue("weight").previewRect) { "No source crop for weight" }
        assertTrue(
            "Invalid horizontal crop for weight: $weightBounds",
            weightBounds.leftFraction >= 0f && weightBounds.leftFraction < weightBounds.rightFraction &&
                weightBounds.rightFraction <= 1f,
        )
        assertTrue(
            "Invalid vertical crop for weight: $weightBounds",
            weightBounds.topFraction >= 0f && weightBounds.topFraction < weightBounds.bottomFraction &&
                weightBounds.bottomFraction <= 1f,
        )
        assertTrue(
            scan.score.fields.toString(),
            scan.score.fields.none { it.outcome == FieldOutcome.WRONG || it.outcome == FieldOutcome.HALLUCINATED },
        )
    }

    @Test
    fun blankReverseSideReopensWithoutReadings() = runBlocking<Unit> {
        val scan = scanToDraft("scb-028-und-q1")
        assertTrue(scan.score.fields.toString(), scan.score.fields.all { it.outcome == FieldOutcome.ABSTAINED })
        assertTrue(scan.storedResult.fieldEvidence.isEmpty())
        assertTrue(scan.draft.fields.isEmpty())
        assertNull(scan.storedResult.detectedBarcode)
        assertNull(scan.storedResult.detectedQrUrl)
    }

    private data class Scan(
        val score: BagScore,
        val draft: BagScanDraft,
        val storedResult: BagPhotoProcessingResult,
    )

    private suspend fun scanToDraft(bagId: String): Scan {
        assumeTrue("Pass -e starlit.ocr.only true", InstrumentationRegistry.getArguments().getString("starlit.ocr.only") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val corpus = CoffeeBagCorpusLoader.loadAll(File(CorpusFixture.CORPUS_DIR))
        val bag = corpus.bags.single { it.id == bagId }
        val photos = BagPipelineRunner.photoFiles(bag)
        check(photos.isNotEmpty() && photos.all { it.isFile && it.length() > 0L }) { "Missing images for $bagId" }

        val ocr = MlKitOcrService()
        val startedAt = SystemClock.elapsedRealtime()
        val result = try {
            BagPipelineRunner.run(context, ocr, StubLlmInferenceProvider(), bag, runLlm = false)
        } finally {
            ocr.close()
        }
        val elapsedMs = SystemClock.elapsedRealtime() - startedAt
        val draft = reopenDraft(context, photos, result)
        val resultJson = requireNotNull(draft.resultJson)
        val score = BagFieldScorer.scoreBag(bag, BagPipelineRunner.prefillByField(result.ocrPrefill))
        val receipt = CorpusFixture.fixturesDir(context).resolve("ocr-only-draft-$bagId-${draft.sessionId}.json")
        receipt.writeText(buildJsonObject {
            put("caseId", bagId)
            put("backend", "Bundled ML Kit Latin")
            put("elapsedMs", elapsedMs)
            put("llmStatus", result.llmStatus.name)
            put("analyzedPhotos", result.photoAnalyses.size)
            put("ocrCharacters", result.photoAnalyses.sumOf { it.extractedText?.length ?: 0 })
            put("score", Json.encodeToJsonElement(score))
            put("draftFields", Json.encodeToJsonElement(draft.fields))
            put("storedResult", Json.parseToJsonElement(resultJson))
        }.toString())
        Log.i(CorpusFixture.BENCHMARK_TAG, "OCR-only draft report: ${receipt.absolutePath}")
        assertEquals("Every requested image must be analyzed", photos.size, result.photoAnalyses.size)
        assertEquals(LlmEnrichmentStatus.NOT_RUN, result.llmStatus)
        return Scan(score, draft, decodeBagExtractionResult(resultJson))
    }

    private fun reopenDraft(context: Context, photos: List<File>, result: BagPhotoProcessingResult): BagScanDraft {
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "ocr-only-draft-").toFile()
        val isolatedContext = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir(): File = directory
        }
        val sessionId = UUID.randomUUID().toString()
        try {
            BagDraftStore.ensure(
                isolatedContext, sessionId, photos.map(File::getAbsolutePath),
                BagReviewContext.addNew(), RecognitionPreference.DISABLED,
            )
            BagDraftStore.beginGeneration(isolatedContext, sessionId, sessionId)
            BagDraftStore.applyResult(isolatedContext, sessionId, sessionId, null, result, terminal = true)
            val draft = requireNotNull(BagDraftStore.read(isolatedContext, sessionId))
            assertEquals(BagDraftPhase.REVIEWING, draft.phase)
            return draft
        } finally {
            directory.deleteRecursively()
        }
    }
}
