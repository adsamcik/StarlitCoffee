package com.adsamcik.starlitcoffee.benchmark

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.starlitcoffee.data.network.llm.MindlayerLlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.ocr.FallbackOcrService
import com.adsamcik.starlitcoffee.data.network.ocr.HierarchicalOcrService
import com.adsamcik.starlitcoffee.data.network.ocr.MindlayerOcrService
import com.adsamcik.starlitcoffee.data.network.ocr.MlKitOcrService
import com.adsamcik.starlitcoffee.data.network.ocr.OcrService
import com.adsamcik.starlitcoffee.test.corpus.BagFieldScorer
import com.adsamcik.starlitcoffee.test.corpus.BagScore
import com.adsamcik.starlitcoffee.test.corpus.GateResult
import com.adsamcik.starlitcoffee.test.corpus.QualityReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * Q0 BEST-CASE GATE — the integration check that must pass 100%.
 *
 * For every studio-perfect (`Q0`) bag in the corpus this runs the FULL
 * [com.adsamcik.starlitcoffee.scan.BagPhotoExtractor] and scores its final sanitized prefill,
 * including the production deadline, translation, optional vision, combine/refine, and resolver. It
 * asserts that every VISIBLE gate field
 * ([com.adsamcik.starlitcoffee.test.corpus.CorpusFields.gateFields]: name,
 * roaster, origin, process, roastLevel, weight) is extracted EXACTLY (after
 * field-specific canonicalization) and that invisible gate fields remain
 * empty. Report-only fields (altitude, tasting
 * notes, producer, dates, ...) are scored into the report but never fail the
 * gate — those carry formatting/ordering variance that would make a 100% gate
 * flaky without adding signal.
 * This label gate excludes collection matches and external barcode metadata, plus the
 * worker, review UI, and save lifecycle. Those require separate integration checks.
 *
 * Unlike [LlmCorpusBenchmarkTest] (numbers, never fails on accuracy), THIS one
 * is pass/fail and is the contract the team commits to keeping green.
 *
 * # Skip vs hard-fail
 *
 * Missing corpus / Mindlayer cleanly skips by default so a casual device run
 * stays green. In the dedicated quality lane pass
 * `-e starlit.quality.required true` to turn those skips into failures — see
 * [QualityTestSupport].
 *
 * # Running
 *
 * ```
 * ./gradlew pushTestImages
 * ./gradlew connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.adsamcik.starlitcoffee.benchmark.BagScanBestCaseGateTest"
 * ```
 */
@RunWith(AndroidJUnit4::class)
class BagScanBestCaseGateTest {

    @Test
    fun q0BestCaseBagsPassTheGate() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        QualityTestSupport.requireMindlayerDevice(context)
        val corpus = CorpusFixture.load()
        QualityTestSupport.requireOrAssume(
            "Corpus sidecar metadata not present at ${CorpusFixture.CORPUS_DIR}/*.metadata.json — " +
                "run ./gradlew pushTestImages.",
            corpus != null,
        )

        val q0Bags = corpus!!.bags.filter { it.captureTier == "Q0" }
        assertTrue("Corpus must contain at least one Q0 best-case bag", q0Bags.isNotEmpty())

        val runName = "q0-best-case-gate-report-${UUID.randomUUID()}"
        val journal = CorpusFixture.fixturesDir(context).resolve("$runName.jsonl")
        Log.i(CorpusFixture.BENCHMARK_TAG, "Q0 outcome journal: ${journal.absolutePath}")
        journal.appendOutcome("run_started") {
            put("caseIds", Json.encodeToJsonElement(q0Bags.map { it.id }))
        }
        val mindlayerOcr = HierarchicalOcrService(MindlayerOcrService(context))
        val ocr: OcrService = FallbackOcrService(mindlayerOcr, MlKitOcrService())
        try {
            val ocrAvailable = QualityTestSupport.awaitTrueSuspending { ocr.isAvailable() }
            if (!ocrAvailable) journal.appendOutcome("run_blocked") { put("reason", "ocr_unavailable") }
            QualityTestSupport.requireOrAssume(
                "Text recognition is not available.",
                ocrAvailable,
            )
            val llm = MindlayerLlmInferenceProvider(context)
            val llmAvailable = QualityTestSupport.awaitTrueSuspending { llm.isAvailable() }
            if (!llmAvailable) journal.appendOutcome("run_blocked") { put("reason", "mindlayer_unavailable") }
            QualityTestSupport.requireOrAssume(
                "Mindlayer LLM not available — start the service and approve com.adsamcik.starlitcoffee " +
                    "in the Mindlayer dashboard, then retry.",
                llmAvailable,
            )

            val scores = mutableListOf<BagScore>()
            val failures = mutableListOf<String>()

            for (bag in q0Bags) {
                Log.i(CorpusFixture.BENCHMARK_TAG, "----- GATE ${bag.id} -----")
                journal.appendOutcome("case_started") { put("caseId", bag.id) }
                val startMs = SystemClock.elapsedRealtime()
                val pipeline = try {
                    BagPipelineRunner.run(context, ocr, llm, bag)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    journal.appendOutcome("case_finished") {
                        put("caseId", bag.id)
                        put("status", "exception")
                        put("exception", error.javaClass.simpleName)
                        put("elapsedMs", SystemClock.elapsedRealtime() - startMs)
                    }
                    failures += "${bag.id}: extraction failed (${error.javaClass.simpleName})"
                    continue
                }
                val elapsedMs = SystemClock.elapsedRealtime() - startMs
                Log.i(CorpusFixture.BENCHMARK_TAG, "  Production extractor status: ${pipeline.llmStatus}")
                val score = BagFieldScorer.scoreBag(bag, BagPipelineRunner.prefillByField(pipeline.ocrPrefill))
                val gate = BagFieldScorer.evaluateGate(score)
                scores.add(score)
                val problems = buildList {
                    if (pipeline.photoAnalyses.none { !it.extractedText.isNullOrBlank() }) add("no OCR text")
                    if (!gate.passed) add(describe(gate))
                }
                if (problems.isNotEmpty()) {
                    failures += "${bag.id}: ${problems.joinToString("; ")}"
                }
                journal.appendOutcome("case_finished") {
                    put("caseId", bag.id)
                    put("status", if (problems.isEmpty()) "passed" else "failed")
                    put("llmStatus", pipeline.llmStatus.name)
                    put("elapsedMs", elapsedMs)
                    put("problems", Json.encodeToJsonElement(problems))
                    put("score", Json.encodeToJsonElement(score))
                }
            }

            val report = QualityReport.from("q0-best-case-gate", scores)
            QualityTestSupport.writeReport(context, report, runName)
            journal.appendOutcome("run_finished") {
                put("selected", q0Bags.size)
                put("scored", scores.size)
                put("failed", failures.size)
            }

            assertTrue(
                "Q0 best-case gate failed for ${failures.size}/${q0Bags.size} bag(s):\n" +
                    failures.joinToString("\n") { "  $it" },
                failures.isEmpty(),
            )
        } finally {
            ocr.close()
        }
    }

    private fun File.appendOutcome(event: String, details: JsonObjectBuilder.() -> Unit) {
        val record = buildJsonObject {
            put("event", event)
            details()
        }
        appendText(record.toString() + "\n")
    }

    private fun describe(gate: GateResult): String =
        gate.failures.joinToString("; ") {
            "${it.metadataKey} expected='${it.expected}' got='${it.actual}' (${it.outcome.label})"
        }
}
