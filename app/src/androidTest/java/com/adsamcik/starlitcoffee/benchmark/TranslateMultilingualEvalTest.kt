package com.adsamcik.starlitcoffee.benchmark

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.mindlayer.sdk.Mindlayer
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionResult
import com.adsamcik.starlitcoffee.data.network.llm.LlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.llm.MindlayerLlmInferenceProvider
import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmPassDiagnostic
import com.adsamcik.starlitcoffee.scan.BagFieldContextMapper
import com.adsamcik.starlitcoffee.scan.BagLabelGrounding
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields
import com.adsamcik.starlitcoffee.test.corpus.CorpusFields
import com.adsamcik.starlitcoffee.test.corpus.FieldComparators
import com.adsamcik.starlitcoffee.test.corpus.TranslateEvalProbe
import com.adsamcik.starlitcoffee.test.corpus.TranslateEvalSeed
import com.adsamcik.starlitcoffee.test.corpus.TranslateEvalSeedLoader
import com.adsamcik.starlitcoffee.test.corpus.TranslateEvalTerm
import com.adsamcik.starlitcoffee.test.corpus.translateEvalFieldOutcome
import com.adsamcik.starlitcoffee.test.corpus.planTranslateEvalProbes
import com.adsamcik.starlitcoffee.util.BagCaptureQuality
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoAnalysis
import com.adsamcik.starlitcoffee.util.BagPhotoScanSupport
import com.adsamcik.starlitcoffee.util.CoffeeMetadataMatchStrategy
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.Locale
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
 * canonical-English targets) and passes the same already-transcribed label to
 * [BagOcrDraftFields] and [MindlayerLlmInferenceProvider.extractBagFields].
 * Neither arm measures image OCR, vision, or draft saving. The model arm
 * measures one production-sized text attempt per probe, including translation.
 * The report tallies the following per language and field:
 *  - **coverage** = English target present in the output (recall of translation)
 *  - **leak**     = the source-language token survived untranslated
 *  - **field matches** = expected concepts are all present in the field, in either language
 *
 * `tastingNotes` is evaluated alongside `process`, `roastLevel`, and `origin`.
 * Each invocation writes an
 * aggregate report and a per-probe JSONL record in its own directory. The path
 * is logged under [CorpusFixture.BENCHMARK_TAG]. Accuracy is report-only.
 *
 * ## Running
 *
 * Model results need a reachable, approved Mindlayer service. The deterministic arm
 * still runs when the service is unavailable. The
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

    private class ArmSummary {
        val translation = FIELDS.associateWith { LinkedHashMap<String, Acc>() }
        val probeOutcomes = linkedMapOf<String, Int>()
        val fieldOutcomes = linkedMapOf<String, Int>()
        val elapsedMs = mutableListOf<Double>()
    }

    @Test
    fun evaluateTranslationQuality() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.context
        val targetContext = instrumentation.targetContext
        val pairedProbeArgument = InstrumentationRegistry.getArguments().getString("translate.eval.singlePassProbes")
        QualityTestSupport.requireMindlayerDevice(
            targetContext,
            required = pairedProbeArgument != null || QualityTestSupport.isRequiredMode(),
        )

        val loadedSeed = loadSeed(testContext)
        QualityTestSupport.requireOrAssume(
            "translate-eval-seed.json not found in test assets or ${DATA_LOCAL_TMP_SEED}.",
            loadedSeed != null,
        )
        val seed = checkNotNull(loadedSeed)
        if (pairedProbeArgument != null) {
            compareSingleGemmaPass(targetContext, seed, pairedProbeArgument)
            return@runBlocking
        }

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
            put("modelAttemptBudgetMs", MODEL_ATTEMPT_BUDGET_MS)
            put("appLocale", Locale.getDefault().toLanguageTag())
        }
        Log.i(CorpusFixture.BENCHMARK_TAG, "Translation evaluation output: ${runDir.absolutePath}")

        val modelPasses = mutableListOf<LlmPassDiagnostic>()
        val llm = MindlayerLlmInferenceProvider(Mindlayer.shared(targetContext.applicationContext)) { modelPasses.add(it) }
        val available = QualityTestSupport.awaitTrueSuspending { llm.isAvailable() }
        records.appendEvent("initial_service_state") { put("available", available) }

        val baselineSummary = ArmSummary()
        val modelSummary = ArmSummary()
        for (probe in probes) {
            records.appendEvent("probe_started") {
                put("probeId", probe.id)
                put("language", probe.language)
                put("expected", Json.encodeToJsonElement(probe.expected))
            }
            val baseline = runOcrOnlyProbe(probe)
            val baselineFields = summarizeProbe(probe, baseline, baselineSummary)
            records.appendEvent("ocr_only_finished") {
                put("probeId", probe.id)
                put("language", probe.language)
                putProbeResult(baseline, baselineFields)
            }
            modelPasses.clear()
            val model = runModelProbe(llm, probe)
            val modelFields = summarizeProbe(probe, model, modelSummary)
            records.appendEvent("probe_finished") {
                put("probeId", probe.id)
                put("language", probe.language)
                putProbeResult(model, modelFields)
                put("modelPasses", Json.encodeToJsonElement(modelPasses.toList()))
            }
        }

        val report = buildString {
            appendLine("Seed v${seed.version}, ${languages.size} languages, chunkSize=${seed.chunkSize}")
            appendLine("Both arms start from the same transcribed label. Image OCR, vision and saving are outside this measurement.")
            appendLine("Mindlayer has one ${MODEL_ATTEMPT_BUDGET_MS / 1000} s text attempt per probe, including translation.")
            appendLine(buildReport("OCR-only caption parser", baselineSummary))
            appendLine(buildReport("Mindlayer translation and text extraction", modelSummary))
        }
        runDir.resolve("translate-eval-report.txt").writeText(report)
        records.appendEvent("run_finished") {
            put("status", "completed")
            put("outcomes", Json.encodeToJsonElement(modelSummary.probeOutcomes))
            put("ocrOnlyOutcomes", Json.encodeToJsonElement(baselineSummary.probeOutcomes))
        }

        assertTrue(
            "Mindlayer produced zero successful extractions — verify the service is healthy.",
            modelSummary.probeOutcomes.getOrDefault("success", 0) > 0,
        )
    }

    private data class ProbeOutcome(
        val status: String,
        val actual: Map<String, String?> = emptyMap(),
        val capability: String? = null,
    )

    private data class TimedProbe(val outcome: ProbeOutcome, val elapsedMs: Double)

    private fun runOcrOnlyProbe(probe: TranslateEvalProbe): TimedProbe {
        val start = SystemClock.elapsedRealtimeNanos()
        return TimedProbe(outputOutcome(prefill(ocrCandidates(probe))), elapsedMsSince(start))
    }

    private fun ocrCandidates(probe: TranslateEvalProbe): List<BagFieldCandidate> {
        val lines = probe.label.lineSequence().map { OcrTextBlock(it, heightPx = 0, topPx = 0) }.toList()
        return BagOcrDraftFields.read(lines).map { reading ->
            val normalized = CoffeeMetadataNormalizer.normalizeField(reading.field, reading.value, Locale.getDefault())
                ?.takeIf { it.matchStrategy == CoffeeMetadataMatchStrategy.EXACT_ALIAS }
            BagFieldCandidate(
                fieldName = reading.field,
                value = normalized?.value ?: reading.value,
                rawValue = reading.value,
                canonicalKey = normalized?.canonicalKey,
                sourceType = BagFieldSourceType.OCR,
                matchStrategy = normalized?.matchStrategy,
                supportingText = reading.source.text,
            )
        }
    }

    private fun prefill(candidates: List<BagFieldCandidate>): Map<String, String?> {
        val evidence = candidates.groupBy { it.fieldName }.mapNotNull { (field, group) ->
            BagPhotoScanSupport.resolveField(field, group)?.let { field to it }
        }.toMap()
        return BagPipelineRunner.prefillByField(BagPhotoScanSupport.buildPrefill(evidence))
            .filterValues { !it.isNullOrBlank() }.withMetadataKeys()
    }

    /**
     * Use -e translate.eval.singlePassProbes cs-1,it-2,de-5 (or a different explicit comma-separated
     * set) to compare the current text lane and the direct adapter with identical frozen OCR.
     */
    private suspend fun compareSingleGemmaPass(context: Context, seed: TranslateEvalSeed, selection: String) {
        val requestedIds = selection.split(',').map(String::trim).filter(String::isNotEmpty).toSet()
        val selected = seed.languages.flatMap { planTranslateEvalProbes(it, seed.chunkSize) }
            .filter { it.id in requestedIds }
        check(selected.isNotEmpty() && selected.size == requestedIds.size) { "Select existing probe IDs: $selection" }
        val runDir = CorpusFixture.fixturesDir(context).resolve("single-gemma-eval-${UUID.randomUUID()}")
        check(runDir.mkdir()) { "Could not create single-pass evaluation directory" }
        val records = runDir.resolve("probes.jsonl")
        val modelPasses = mutableListOf<LlmPassDiagnostic>()
        val current = MindlayerLlmInferenceProvider(Mindlayer.shared(context.applicationContext)) { modelPasses.add(it) }
        val direct = current.singleGemmaPass
        val summaries = listOf("OCR-only", "Current text", "Single Gemma pass").associateWith { ArmSummary() }
        records.appendEvent("run_started") {
            put("runId", runDir.name)
            put("seedVersion", seed.version)
            put("plannedProbeIds", Json.encodeToJsonElement(selected.map { it.id }))
            put("modelAttemptBudgetMs", MODEL_ATTEMPT_BUDGET_MS)
        }
        Log.i(CorpusFixture.BENCHMARK_TAG, "Single Gemma evaluation output: ${runDir.absolutePath}")
        check(QualityTestSupport.awaitTrueSuspending { current.isAvailable() }) { "Mindlayer did not connect" }
        for ((index, probe) in selected.withIndex()) {
            val start = SystemClock.elapsedRealtimeNanos()
            val candidates = ocrCandidates(probe)
            val actual = prefill(candidates)
            val baseline = TimedProbe(outputOutcome(actual), elapsedMsSince(start))
            val missingFields = BagPipelineRunner.APP_FIELD_NAMES.filter { field ->
                (CorpusFields.byAppFieldName[field]?.metadataKey ?: field) !in actual
            }.toSet()
            val request = LlmExtractionRequest(
                imageBytes = ByteArray(0),
                existingFields = BagFieldContextMapper.buildExistingFieldsContext(candidates).filterKeys { it !in missingFields },
                fieldsNeeded = missingFields,
                rawOcrText = probe.label,
            )
            val source = BagPhotoAnalysis(
                uri = probe.id,
                side = BagCaptureSide.UNSPECIFIED,
                quality = BagCaptureQuality(0f, 0f, 0f, 0f, 0, probe.label.isNotBlank()),
                extractedText = probe.label,
            )
            val grounding = BagLabelGrounding(listOf(source), candidates)
            records.appendEvent("probe_started") {
                put("probeId", probe.id)
                put("language", probe.language)
                put("ocrSha256", MessageDigest.getInstance("SHA-256").digest(probe.label.toByteArray())
                    .joinToString("") { "%02x".format(it) })
                put("expected", Json.encodeToJsonElement(probe.expected))
                put("fieldsRequested", Json.encodeToJsonElement(missingFields.sorted()))
            }
            records.appendEvent("ocr_only_finished") {
                put("probeId", probe.id)
                putProbeResult(baseline, summarizeProbe(probe, baseline, summaries.getValue("OCR-only")))
            }
            // Alternate arm order to avoid consistently charging the first model call to one lane.
            val arms = listOf("Current text" to current, "Single Gemma pass" to direct)
            for ((name, provider) in if (index % 2 == 0) arms else arms.asReversed()) {
                modelPasses.clear()
                val timed = runFrozenOcrProbe(provider, request, actual, candidates, grounding)
                records.appendEvent("model_finished") {
                    put("probeId", probe.id)
                    put("arm", name)
                    putProbeResult(timed, summarizeProbe(probe, timed, summaries.getValue(name)))
                    put("modelPasses", Json.encodeToJsonElement(modelPasses.toList()))
                }
            }
        }
        runDir.resolve("single-gemma-report.txt").writeText(summaries.entries.joinToString("\n") {
            buildReport(it.key, it.value)
        })
        records.appendEvent("run_finished") { put("status", "completed") }
    }

    private suspend fun runFrozenOcrProbe(
        provider: LlmInferenceProvider,
        request: LlmExtractionRequest,
        baseline: Map<String, String?>,
        candidates: List<BagFieldCandidate>,
        grounding: BagLabelGrounding,
    ): TimedProbe {
        val start = SystemClock.elapsedRealtimeNanos()
        val outcome = if (request.fieldsNeeded.isEmpty()) {
            ProbeOutcome("skipped_settled", baseline)
        } else {
            when (val result = withTimeoutOrNull(MODEL_ATTEMPT_BUDGET_MS) { provider.extractBagFields(request) }) {
                null -> ProbeOutcome("timed_out", baseline)
                is LlmExtractionResult.Success -> {
                    val grounded = grounding.textCandidates(result.fieldCandidates)
                    ProbeOutcome(if (grounded.isEmpty()) "empty" else "success", prefill(candidates + grounded))
                }
                is LlmExtractionResult.Failed -> ProbeOutcome(if (result.timedOut) "timed_out" else "failed", baseline)
                is LlmExtractionResult.Unavailable -> ProbeOutcome("unavailable", baseline, result.capability.name)
            }
        }
        return TimedProbe(outcome, elapsedMsSince(start))
    }

    private suspend fun runModelProbe(llm: MindlayerLlmInferenceProvider, probe: TranslateEvalProbe): TimedProbe {
        val start = SystemClock.elapsedRealtimeNanos()
        val outcome = try {
            val request = LlmExtractionRequest(
                imageBytes = ByteArray(0),
                existingFields = emptyMap(),
                fieldsNeeded = BagPipelineRunner.APP_FIELD_NAMES.toSet(),
                rawOcrText = probe.label,
                knownFieldValues = null,
            )
            when (val result = withTimeoutOrNull(MODEL_ATTEMPT_BUDGET_MS) { llm.extractBagFields(request) }) {
                null -> ProbeOutcome("timed_out")
                is LlmExtractionResult.Success -> outputOutcome(BagPipelineRunner.extractedByField(result).withMetadataKeys())
                is LlmExtractionResult.Failed -> ProbeOutcome(if (result.timedOut) "timed_out" else "failed")
                is LlmExtractionResult.Unavailable -> ProbeOutcome("unavailable", capability = result.capability.name)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ProbeOutcome("error")
        }
        return TimedProbe(outcome, elapsedMsSince(start))
    }

    private fun elapsedMsSince(start: Long): Double = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0

    private fun Map<String, String?>.withMetadataKeys(): Map<String, String?> =
        mapKeys { (field, _) -> CorpusFields.byAppFieldName[field]?.metadataKey ?: field }

    private fun outputOutcome(actual: Map<String, String?>): ProbeOutcome =
        ProbeOutcome(if (actual.values.all { it.isNullOrBlank() }) "empty" else "success", actual)

    private fun JsonObjectBuilder.putProbeResult(probe: TimedProbe, fields: Map<String, String>) {
        put("status", probe.outcome.status)
        put("elapsedMs", probe.elapsedMs)
        put("actual", Json.encodeToJsonElement(probe.outcome.actual))
        put("fieldOutcomes", Json.encodeToJsonElement(fields))
        probe.outcome.capability?.let { put("capability", it) }
    }

    private fun File.appendEvent(event: String, content: JsonObjectBuilder.() -> Unit) {
        val record = buildJsonObject {
            put("event", event)
            content()
        }
        appendText(record.toString() + "\n")
    }

    // --- scoring ---

    private fun summarizeProbe(probe: TranslateEvalProbe, timed: TimedProbe, arm: ArmSummary): Map<String, String> {
        val outcome = timed.outcome
        arm.probeOutcomes.increment(outcome.status)
        arm.elapsedMs += timed.elapsedMs
        scoreProbe(probe, outcome.actual, arm.translation)
        return FIELDS.associateWith { field ->
            val status = translateEvalFieldOutcome(field, probe.expected[field].orEmpty(), outcome.actual[field])
            arm.fieldOutcomes.increment(status)
            status
        }
    }

    private fun MutableMap<String, Int>.increment(status: String) {
        this[status] = getOrDefault(status, 0) + 1
    }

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

    private fun buildReport(armName: String, arm: ArmSummary): String = buildString {
        val acc = arm.translation
        appendLine("===== $armName =====")
        appendLine(arm.probeOutcomes.entries.joinToString(", ", "Probe outcomes: ") { "${it.key}=${it.value}" })
        appendLine(arm.fieldOutcomes.entries.joinToString(", ", "Field outcomes: ") { "${it.key}=${it.value}" })
        val expectedFields = listOf("exact", "partial", "wrong", "missing").sumOf { arm.fieldOutcomes.getOrDefault(it, 0) }
        val exact = arm.fieldOutcomes.getOrDefault("exact", 0)
        appendLine("Exact expected fields: $exact/$expectedFields (${pct(exact, expectedFields)})")
        val sortedTimes = arm.elapsedMs.sorted()
        val middle = sortedTimes.size / 2
        val median = if (sortedTimes.size % 2 == 0) (sortedTimes[middle - 1] + sortedTimes[middle]) / 2 else sortedTimes[middle]
        appendLine("Median latency (all attempts): ${String.format(Locale.ROOT, "%.3f", median)} ms")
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
        private const val MODEL_ATTEMPT_BUDGET_MS = 60_000L
        private const val MAX_EXAMPLES = 8
        private val FIELDS = listOf("tastingNotes", "process", "roastLevel", "origin")
    }
}
