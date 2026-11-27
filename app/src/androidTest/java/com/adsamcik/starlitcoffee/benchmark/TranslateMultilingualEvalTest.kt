package com.adsamcik.starlitcoffee.benchmark

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionResult
import com.adsamcik.starlitcoffee.data.network.llm.MindlayerLlmInferenceProvider
import com.adsamcik.starlitcoffee.test.corpus.FieldComparators
import com.adsamcik.starlitcoffee.test.corpus.TranslateEvalProbe
import com.adsamcik.starlitcoffee.test.corpus.TranslateEvalSeed
import com.adsamcik.starlitcoffee.test.corpus.TranslateEvalSeedLoader
import com.adsamcik.starlitcoffee.test.corpus.TranslateEvalTerm
import com.adsamcik.starlitcoffee.test.corpus.planTranslateEvalProbes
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
 * On-device measurement of the production Mindlayer translation and text
 * extraction path on localized coffee labels, including its bundled glossary.
 *
 * ## Why this test
 *
 * The scan pipeline normalizes OCR to English before extraction. It applies the
 * normal bundled glossary and receives no vocabulary derived from the seed answers.
 *
 * The corpus benchmark can't answer this cleanly because its origin/process/
 * roast comparators *alias* untranslated foreign terms (so they score correct
 * even when the model doesn't translate). This test scores translation
 * directly: English present + source token NOT leaked.
 *
 * ## What it does
 *
 * Loads `translate-eval-seed.json` (per-language localized term banks with
 * canonical-English targets), batches terms into realistic synthetic
 * source-language labels, feeds each straight into
 * [MindlayerLlmInferenceProvider.extractBagFields] (empty image → text-only
 * translate+extract, no OCR, no vision), and per (language, field) tallies:
 *  - **coverage** = English target present in the output (recall of translation)
 *  - **leak**     = the source-language token survived untranslated (the bug)
 *
 * `tastingNotes` is evaluated alongside `process`, `roastLevel`, and `origin`.
 * Each invocation writes an
 * aggregate report and a per-probe JSONL record in its own directory. The path
 * is logged under [CorpusFixture.BENCHMARK_TAG]. Accuracy is report-only.
 *
 * ## Running
 *
 * Needs a reachable, approved Mindlayer service (skips cleanly otherwise). The
 * seed ships in the test APK's assets; a `/data/local/tmp` copy is used as a
 * fallback if present.
 *
 * ```
 * ./gradlew.bat installDebug installDebugAndroidTest
 * adb shell am instrument -w -e class \
 *   com.adsamcik.starlitcoffee.benchmark.TranslateMultilingualEvalTest \
 *   com.adsamcik.starlitcoffee.debug.test/androidx.test.runner.AndroidJUnitRunner
 * adb pull /sdcard/Android/data/com.adsamcik.starlitcoffee.debug/files/coffee-bags-fixtures/translate-eval-<run-id>
 * ```
 *
 * With a class-selected run, all seed languages run by default. Pass
 * `-e translate.eval.langs cs,it` to limit languages.
 */
@RunWith(AndroidJUnit4::class)
class TranslateMultilingualEvalTest {

    private class Acc {
        var coverageTotal = 0
        var coverageHit = 0
        var outputTotal = 0
        var leakTotal = 0
        var leakHit = 0
        val misses = ArrayList<String>()
        val leaks = ArrayList<String>()
    }

    @Test
    fun evaluateTranslationQuality() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.context
        val targetContext = instrumentation.targetContext

        val loadedSeed = loadSeed(testContext)
        QualityTestSupport.requireOrAssume(
            "translate-eval-seed.json not found in test assets or ${DATA_LOCAL_TMP_SEED}.",
            loadedSeed != null,
        )
        val seed = checkNotNull(loadedSeed)

        val langFilter = InstrumentationRegistry.getArguments()
            .getString("translate.eval.langs")
            ?.split(',')
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
        val languages = seed.languages.filter { langFilter == null || it.lang.lowercase() in langFilter }
        QualityTestSupport.requireOrAssume("No languages selected for the eval.", languages.isNotEmpty())
        val probes = languages.flatMap { planTranslateEvalProbes(it, seed.chunkSize) }
        assertTrue("No probes planned — check the seed.", probes.isNotEmpty())

        val runDir = CorpusFixture.fixturesDir(targetContext).resolve("translate-eval-${UUID.randomUUID()}")
        check(runDir.mkdir()) { "Could not create translation evaluation directory" }
        val records = runDir.resolve("probes.jsonl")
        records.appendEvent("run_started") {
            put("runId", runDir.name)
            put("seedVersion", seed.version)
            put("languages", Json.encodeToJsonElement(languages.map { it.lang }))
            put("plannedProbes", probes.size)
            put("plannedProbeIds", Json.encodeToJsonElement(probes.map { it.id }))
            put("plannedTerms", probes.sumOf { probe -> probe.expected.values.sumOf { it.size } })
        }
        Log.i(CorpusFixture.BENCHMARK_TAG, "Translation evaluation output: ${runDir.absolutePath}")

        val llm = MindlayerLlmInferenceProvider(targetContext)
        val available = QualityTestSupport.awaitTrueSuspending { llm.isAvailable() }
        if (!available) {
            records.appendEvent("run_finished") { put("status", "unavailable") }
        }
        QualityTestSupport.requireOrAssume(
            "Mindlayer LLM not available — start the service and approve com.adsamcik.starlitcoffee, then retry.",
            available,
        )

        // field key -> per-language accumulator
        val acc = LinkedHashMap<String, LinkedHashMap<String, Acc>>()
        FIELDS.forEach { acc[it] = LinkedHashMap() }
        val outcomes = mutableMapOf<String, Int>()

        for (probe in probes) {
            val outcome = runProbe(llm, probe, records)
            outcomes[outcome.status] = outcomes.getOrDefault(outcome.status, 0) + 1
            scoreProbe(probe, outcome.actual, acc)
        }

        val report = buildReport(seed, languages.size, outcomes, acc)
        runDir.resolve("translate-eval-report.txt").writeText(report)
        records.appendEvent("run_finished") {
            put("status", "completed")
            put("outcomes", Json.encodeToJsonElement(outcomes))
        }

        assertTrue(
            "Mindlayer produced zero successful extractions — verify the service is healthy.",
            outcomes.getOrDefault("success", 0) > 0,
        )
    }

    private data class ProbeOutcome(
        val status: String,
        val actual: Map<String, String?> = emptyMap(),
        val capability: String? = null,
    )

    private suspend fun runProbe(
        llm: MindlayerLlmInferenceProvider,
        probe: TranslateEvalProbe,
        records: File,
    ): ProbeOutcome {
        records.appendEvent("probe_started") {
            put("probeId", probe.id)
            put("language", probe.language)
            put("expected", Json.encodeToJsonElement(probe.expected))
        }
        val startMs = SystemClock.elapsedRealtime()
        val outcome = try {
            val request = LlmExtractionRequest(
                imageBytes = ByteArray(0),
                existingFields = emptyMap(),
                fieldsNeeded = BagPipelineRunner.APP_FIELD_NAMES.toSet(),
                rawOcrText = probe.label,
                knownFieldValues = null,
            )
            val result = llm.extractBagFields(request)
            when (result) {
                is LlmExtractionResult.Success -> {
                    val actual = BagPipelineRunner.extractedByField(result).mapKeys { (field, _) ->
                        if (field == "processType") "process" else field
                    }
                    ProbeOutcome(if (actual.isEmpty()) "empty" else "success", actual)
                }
                is LlmExtractionResult.Failed -> ProbeOutcome(if (result.timedOut) "timed_out" else "failed")
                is LlmExtractionResult.Unavailable -> ProbeOutcome("unavailable", capability = result.capability.name)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ProbeOutcome("error")
        }
        val elapsedMs = SystemClock.elapsedRealtime() - startMs
        records.appendEvent("probe_finished") {
            put("probeId", probe.id)
            put("language", probe.language)
            put("status", outcome.status)
            put("elapsedMs", elapsedMs)
            put("actual", Json.encodeToJsonElement(outcome.actual))
            outcome.capability?.let { put("capability", it) }
        }
        return outcome
    }

    private fun File.appendEvent(event: String, content: JsonObjectBuilder.() -> Unit) {
        val record = buildJsonObject {
            put("event", event)
            content()
        }
        appendText(record.toString() + "\n")
    }

    // --- scoring ---

    private fun scoreProbe(
        probe: TranslateEvalProbe,
        extracted: Map<String, String?>,
        acc: Map<String, LinkedHashMap<String, Acc>>,
    ) {
        probe.expected.forEach { (field, terms) ->
            val output = FieldComparators.normalize(extracted[field].orEmpty())
            terms.forEach { score(field, probe.language, it, output, acc) }
        }
    }

    private fun score(
        field: String,
        lang: String,
        term: TranslateEvalTerm,
        outputNorm: String,
        acc: Map<String, LinkedHashMap<String, Acc>>,
    ) {
        val a = acc.getValue(field).getOrPut(lang) { Acc() }
        a.coverageTotal++
        if (outputNorm.isNotBlank()) a.outputTotal++
        if (englishHit(outputNorm, term.en)) {
            a.coverageHit++
        } else if (a.misses.size < MAX_EXAMPLES) {
            a.misses.add("${term.src} → ${term.en.firstOrNull() ?: "?"} | got=\"${outputNorm.take(48)}\"")
        }
        if (outputNorm.isNotBlank() && !term.loanword) {
            a.leakTotal++
            if (sourceLeaked(outputNorm, term.src)) {
                a.leakHit++
                if (a.leaks.size < MAX_EXAMPLES) a.leaks.add("${term.src} in \"${outputNorm.take(48)}\"")
            }
        }
    }

    /** Whole-word / whole-phrase containment on already-normalized text. */
    private fun wholeContains(haystackNorm: String, needleRaw: String): Boolean {
        val n = FieldComparators.normalize(needleRaw)
        if (n.isBlank()) return false
        return " $haystackNorm ".contains(" $n ")
    }

    private fun englishHit(outputNorm: String, en: List<String>): Boolean =
        en.any { wholeContains(outputNorm, it) }

    private fun sourceLeaked(outputNorm: String, src: String): Boolean =
        wholeContains(outputNorm, src)

    // --- report ---

    private fun buildReport(
        seed: TranslateEvalSeed,
        languageCount: Int,
        outcomes: Map<String, Int>,
        acc: Map<String, LinkedHashMap<String, Acc>>,
    ): String = buildString {
        appendLine("===== TRANSLATE-EVAL: Mindlayer translation and text extraction =====")
        appendLine("Seed v${seed.version}, $languageCount languages, chunkSize=${seed.chunkSize}")
        appendLine(outcomes.entries.joinToString(", ", "Probe outcomes: ") { "${it.key}=${it.value}" })
        appendLine("coverage = English targets found across all planned terms, including failed probes.")
        appendLine("output accuracy = English targets found among terms with a nonblank field value.")
        appendLine("leak = source tokens found among non-loanword terms with a nonblank field value.")
        appendLine()

        FIELDS.forEach { field ->
            val perLang = acc.getValue(field)
            if (perLang.isEmpty()) return@forEach
            val totals = Acc()
            appendLine("── $field ──")
            perLang.forEach { (lang, a) ->
                totals.coverageTotal += a.coverageTotal; totals.coverageHit += a.coverageHit
                totals.outputTotal += a.outputTotal
                totals.leakTotal += a.leakTotal; totals.leakHit += a.leakHit
                appendLine("  ${lang.padEnd(3)} ${formatMetrics(a)}")
            }
            appendLine("  ALL ${formatMetrics(totals)}")
            appendLine()
        }

        appendLine("── examples: missed translations (source → expected | model output) ──")
        FIELDS.forEach { field ->
            acc.getValue(field).forEach { (lang, a) ->
                a.misses.forEach { appendLine("  [$lang/$field] $it") }
            }
        }
        appendLine()
        appendLine("── examples: source-token leaks ──")
        FIELDS.forEach { field ->
            acc.getValue(field).forEach { (lang, a) ->
                a.leaks.forEach { appendLine("  [$lang/$field] $it") }
            }
        }
    }

    private fun formatMetrics(a: Acc): String =
        "coverage=${pct(a.coverageHit, a.coverageTotal)} (${a.coverageHit}/${a.coverageTotal})  " +
            "output accuracy=${pct(a.coverageHit, a.outputTotal)} (${a.coverageHit}/${a.outputTotal})  " +
            "leak=${pct(a.leakHit, a.leakTotal)} (${a.leakHit}/${a.leakTotal})"

    private fun pct(hit: Int, total: Int): String =
        if (total <= 0) "n/a" else "${(hit * 100) / total}%"

    // --- seed loading ---

    private fun loadSeed(testContext: Context): TranslateEvalSeed? {
        runCatching {
            testContext.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        }.getOrNull()?.let { return runCatching { TranslateEvalSeedLoader.parse(it) }.getOrNull() }

        val fallback = File(DATA_LOCAL_TMP_SEED)
        if (fallback.isFile) {
            return runCatching { TranslateEvalSeedLoader.parse(fallback.readText()) }.getOrNull()
        }
        return null
    }

    private companion object {
        private const val ASSET_NAME = "translate-eval-seed.json"
        private const val DATA_LOCAL_TMP_SEED = "/data/local/tmp/translate-eval-seed.json"
        private const val MAX_EXAMPLES = 8
        private val FIELDS = listOf("tastingNotes", "process", "roastLevel", "origin")
    }
}
