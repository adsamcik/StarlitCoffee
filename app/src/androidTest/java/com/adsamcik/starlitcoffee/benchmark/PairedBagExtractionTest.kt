package com.adsamcik.starlitcoffee.benchmark

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.mindlayer.sdk.Mindlayer
import com.adsamcik.starlitcoffee.BuildConfig
import com.adsamcik.starlitcoffee.StarlitCoffeeApp
import com.adsamcik.starlitcoffee.data.network.llm.MindlayerLlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.llm.StubLlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.ocr.FallbackOcrService
import com.adsamcik.starlitcoffee.data.network.ocr.HierarchicalOcrService
import com.adsamcik.starlitcoffee.data.network.ocr.MindlayerOcrService
import com.adsamcik.starlitcoffee.data.network.ocr.MlKitOcrService
import com.adsamcik.starlitcoffee.data.network.ocr.OcrService
import com.adsamcik.starlitcoffee.data.network.ocr.RecognizedText
import com.adsamcik.starlitcoffee.data.repository.UserPreferencesRepository
import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmPassDiagnostic
import com.adsamcik.starlitcoffee.test.corpus.BagFieldScorer
import com.adsamcik.starlitcoffee.test.corpus.CoffeeBagCorpusLoader
import com.adsamcik.starlitcoffee.test.corpus.CoffeeBagFixture
import com.adsamcik.starlitcoffee.test.corpus.CorpusFields
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagPhotoProcessingResult
import com.adsamcik.starlitcoffee.util.BagPhotoScanSupport
import com.adsamcik.starlitcoffee.util.RecognitionPreference
import com.adsamcik.starlitcoffee.util.ScanStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in, label-only production extractor comparison on the pushed synthetic fixtures.
 *
 * Install both APKs and push the fixtures first. Use direct instrumentation so Gradle does not
 * uninstall the app and its evidence directory afterwards:
 *
 * ```
 * adb shell am instrument -w -r \
 *   -e class com.adsamcik.starlitcoffee.benchmark.PairedBagExtractionTest \
 *   -e starlit.paired.cases scb-001-en-q0,scb-028-und-q1 \
 *   com.adsamcik.starlitcoffee.debug.test/androidx.test.runner.AndroidJUnitRunner
 * ```
 *
 * The case argument also accepts `all`, including the back-only abstention control. Cases run
 * serially with the bundled arm first. Enable label recognition in the app and grant the service
 * approval for a full pair. Disabled recognition skips the Mindlayer arm. The test performs no
 * prewarm or consent override. Vision still obeys the production process-wide budget. A completed arm reports
 * the extractor's own terminal status, so a fallback, timeout, or empty result is observable even
 * if instrumentation itself finishes. This test leaves fixtures and field values in local app
 * storage, and its logcat output gives the JSONL path. Use synthetic fixtures only.
 * The journal records merged OCR, final evidence and typed pass diagnostics without raw LLM
 * responses or rejected candidates. It cannot attribute every field decision to an AI pass.
 */
@RunWith(AndroidJUnit4::class)
class PairedBagExtractionTest {
    @Test
    fun compareRequestedBags() = runBlocking<Unit> {
        val selection = InstrumentationRegistry.getArguments().getString(CASES_ARG)
        assumeTrue("Pass $CASES_ARG with a comma-separated case list or all.", selection != null)
        val requested = requireNotNull(selection)
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as StarlitCoffeeApp
        QualityTestSupport.requireMindlayerDevice(context, required = true)
        val file = File(CorpusFixture.fixturesDir(context), "paired-bag-${UUID.randomUUID()}.jsonl")
        check(file.createNewFile()) { "Paired benchmark output must be new." }
        Log.i(CorpusFixture.BENCHMARK_TAG, "Paired extraction journal: ${file.absolutePath}")
        val journal = PairedBagJournal(file)
        journal.write("run_started") {
            put("schemaVersion", 1)
            put("selection", requested)
            put("appPackage", context.packageName)
            put("appVersionName", BuildConfig.VERSION_NAME)
            put("appVersionCode", BuildConfig.VERSION_CODE)
            put("buildType", BuildConfig.BUILD_TYPE)
            put("androidApi", Build.VERSION.SDK_INT)
            put("androidRelease", Build.VERSION.RELEASE)
            put("deviceModel", Build.MODEL)
            put("deviceFingerprint", Build.FINGERPRINT)
            put("visibleMindlayerPackages", installedMindlayerVersions(context))
            put("consentModified", false)
            put("prewarmRequested", false)
            put("armOrder", JsonArray(ExtractionArm.entries.map { JsonPrimitive(it.name) }))
            put("visionBudgetScope", "app_process")
            put("rawModelResponsesRecorded", false)
        }

        val root = File(CorpusFixture.CORPUS_DIR)
        val (corpus, cases) = try {
            val loaded = CoffeeBagCorpusLoader.loadAll(root)
            loaded to selectPairedCases(loaded.bags, requested)
        } catch (error: Exception) {
            journal.write("setup_failed") { put("exception", error.javaClass.simpleName) }
            throw error
        }
        journal.write("cases_selected") {
            put("fixtureSchemaVersion", corpus.schemaVersion)
            put("caseIds", JsonArray(cases.map { JsonPrimitive(it.id) }))
        }
        val savedPreference = withTimeoutOrNull(5_000L) {
            UserPreferencesRepository(context).userPreferences.first().labelRecognitionPreference
        }
        if (savedPreference == RecognitionPreference.ENABLED) {
            // DataStore may have emitted to this reader just before the application's collector.
            QualityTestSupport.awaitTrueSuspending(2_000L, 50L, context::isMindlayerEnrichmentEnabled)
        }
        journal.write("app_recognition_preference") {
            put("savedPreference", savedPreference?.name)
            put("appEnabled", context.isMindlayerEnrichmentEnabled())
        }
        val run = PairedBagRun(context, journal)
        var failures = 0
        try {
            run.recordMindlayerState("before_arms")
            for ((index, bag) in cases.withIndex()) failures += run.measureCase(bag, ordinal = index + 1)
            run.recordMindlayerState("after_arms")
        } finally {
            run.close()
        }
        journal.write("run_finished") {
            put("caseCount", cases.size)
            put("failureCount", failures)
        }
        check(failures == 0) { "$failures paired extraction failures. See ${file.absolutePath}." }
    }

    private companion object {
        const val CASES_ARG = "starlit.paired.cases"
    }
}

private fun selectPairedCases(cases: List<CoffeeBagFixture>, selection: String): List<CoffeeBagFixture> {
    val byId = cases.associateBy { it.id }
    require(byId.isNotEmpty() && byId.size == cases.size) { "Expected nonempty corpus with unique case IDs." }
    if (selection.trim().equals("all", ignoreCase = true)) return cases

    val ids = selection.split(',').map(String::trim)
    require(ids.none(String::isEmpty) && ids.size == ids.toSet().size) { "Provide unique, nonempty case IDs." }
    return ids.map { id -> requireNotNull(byId[id]) { "Case '$id' is missing from the pushed corpus." } }
}

private enum class ExtractionArm { BUNDLED_OCR, MINDLAYER_ENABLED }

private class PairedBagRun(private val context: StarlitCoffeeApp, private val journal: PairedBagJournal) {
    private val client by lazy { Mindlayer.shared(context) }
    private val bundled = CountedOcrService(MlKitOcrService())
    private val primary by lazy { CountedOcrService(MindlayerOcrService(client)) }
    private val enabled = lazy { FallbackOcrService(HierarchicalOcrService(primary), bundled) }

    fun close() {
        if (enabled.isInitialized()) enabled.value.close() else bundled.close()
    }

    suspend fun recordMindlayerState(phase: String) {
        if (!context.isMindlayerEnrichmentEnabled()) {
            journal.write("mindlayer_state") {
                put("phase", phase)
                put("appEnabled", false)
            }
            return
        }
        val snapshot = withTimeoutOrNull(5_000L) {
            try {
                client.getDiagnosticsTyped()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        }
        journal.write("mindlayer_state") {
            put("phase", phase)
            put("appEnabled", true)
            put("connectionState", client.connectionState.value.name)
            put("diagnosticsAvailable", snapshot != null)
            put("modelId", snapshot?.engine?.modelId)
            put("modelSizeBytes", snapshot?.engine?.modelSizeBytes)
            put("llmBackend", snapshot?.engine?.backend)
            put("llmContextTokens", snapshot?.engine?.maxTokens)
            put("ocrBackend", snapshot?.ocr?.currentBackend)
            put("llmEngineLoaded", snapshot?.service?.isEngineLoaded)
            put("serviceUptimeMs", snapshot?.service?.uptimeMs)
            put("totalRamMb", snapshot?.service?.totalRamMb)
        }
    }

    suspend fun measureCase(bag: CoffeeBagFixture, ordinal: Int): Int {
        journal.write("case_started", bag = bag) {
            put("ordinal", ordinal)
            put("tier", bag.captureTier)
            put("languages", JsonArray(bag.language.map { JsonPrimitive(it) }))
            put("automationReady", bag.automationReady)
            put("declaredFrontFile", bag.photos.front)
            put("declaredBackFile", bag.photos.back)
            put("expected", buildJsonObject {
                CorpusFields.ALL.forEach { spec -> put(spec.metadataKey, bag.groundTruth(spec.metadataKey)) }
            })
        }
        val photos = try {
            val inputs = BagPipelineRunner.photoFiles(bag)
            val corpusDirectory = File(CorpusFixture.CORPUS_DIR).canonicalFile
            check(inputs.isNotEmpty() && inputs.all {
                it.canonicalFile.parentFile == corpusDirectory && it.isFile && it.length() > 0L
            })
            buildJsonArray {
                inputs.forEach { file ->
                    add(buildJsonObject {
                        put("file", file.name)
                        put("bytes", file.length())
                        put("sha256", sha256(file))
                    })
                }
            }
        } catch (_: Exception) {
            journal.write("case_finished", bag = bag) {
                put("completion", "input_failed")
                put("failureCount", 1)
            }
            return 1
        }
        journal.write("case_inputs", bag = bag) { put("photos", photos) }
        var exceptions = 0
        for (arm in ExtractionArm.entries) {
            if (!runArm(bag, arm, requestedPhotoCount = photos.size)) exceptions++
        }
        journal.write("case_finished", bag = bag) {
            put("completion", "arms_finished")
            put("failureCount", exceptions)
        }
        return exceptions
    }

    private suspend fun runArm(bag: CoffeeBagFixture, arm: ExtractionArm, requestedPhotoCount: Int): Boolean {
        val runLlm = arm == ExtractionArm.MINDLAYER_ENABLED
        journal.write("arm_started", bag, arm) { put("requestedPhotoCount", requestedPhotoCount) }
        if (runLlm && !context.isMindlayerEnrichmentEnabled()) {
            journal.write("arm_finished", bag, arm) {
                put("completion", "skipped")
                put("reason", "app_recognition_not_enabled")
            }
            return true
        }
        val ocr = if (runLlm) enabled.value else bundled
        val modelPasses = mutableListOf<LlmPassDiagnostic>()
        val llm = if (runLlm) MindlayerLlmInferenceProvider(client) { diagnostic ->
            modelPasses.add(diagnostic)
        } else StubLlmInferenceProvider()
        val initialBundledCalls = bundled.calls
        val initialPrimaryCalls = if (runLlm) primary.calls else 0
        val started = SystemClock.elapsedRealtime()
        val stages = mutableListOf<Pair<ScanStage, Long>>()
        var firstScoredFieldMs: Long? = null
        val outcome = try {
            Result.success(BagPipelineRunner.run(
                context, ocr, llm, bag, runLlm = runLlm,
                onProgress = { progress -> stages.add(progress.stage to (SystemClock.elapsedRealtime() - started)) },
                onPartialResult = { partial ->
                    val hasScoredField = BagPipelineRunner.prefillByField(partial.ocrPrefill).values
                        .any { !it.isNullOrBlank() }
                    if (firstScoredFieldMs == null && hasScoredField) {
                        firstScoredFieldMs = SystemClock.elapsedRealtime() - started
                    }
                },
            ))
        } catch (error: Exception) {
            Result.failure(error)
        }
        val elapsedMs = SystemClock.elapsedRealtime() - started
        val error = outcome.exceptionOrNull()
        val completion = when (error) {
            null -> "returned"
            is CancellationException -> "cancelled"
            else -> "exception"
        }
        journal.write("arm_finished", bag, arm) {
            put("completion", completion)
            put("exception", error?.javaClass?.simpleName)
            put("elapsedMs", elapsedMs)
            put("firstPartialScoredFieldMs", firstScoredFieldMs)
            put("mindlayerOcrCalls", if (runLlm) primary.calls - initialPrimaryCalls else 0)
            put("bundledOcrCalls", bundled.calls - initialBundledCalls)
            put("fallbackOcrCalls", if (runLlm) bundled.calls - initialBundledCalls else 0)
            put("stages", buildJsonArray {
                stages.forEach { (stage, time) ->
                    add(buildJsonObject {
                        put("stage", stage.name)
                        put("elapsedMs", time)
                    })
                }
            })
            put("llmPasses", Json.encodeToJsonElement(modelPasses))
            outcome.getOrNull()?.let { putResults(bag, it, requestedPhotoCount) }
        }
        if (error is CancellationException) throw error
        return outcome.isSuccess
    }
}

private fun JsonObjectBuilder.putResults(
    bag: CoffeeBagFixture,
    result: BagPhotoProcessingResult,
    requestedPhotoCount: Int,
) {
    put("llmStatus", result.llmStatus.name)
    put("requestedPhotoCount", requestedPhotoCount)
    put("analyzedPhotoCount", result.photoAnalyses.size)
    if (result.photoAnalyses.size == requestedPhotoCount) {
        val score = BagFieldScorer.scoreBag(bag, BagPipelineRunner.prefillByField(result.ocrPrefill))
        put("scoringStatus", "scored")
        put("score", Json.encodeToJsonElement(score))
    } else {
        put("scoringStatus", "unscorable")
        put("unscorableReason", "incomplete_photo_analysis")
    }
    put("detectedBarcode", result.detectedBarcode)
    put("photos", buildJsonArray {
        result.photoAnalyses.forEach { photo ->
            add(buildJsonObject {
                put("file", File(photo.uri).name)
                put("side", photo.side.name)
                put("ocrText", photo.extractedText)
                put("ocrCharacters", photo.extractedText?.length ?: 0)
                put("ocrBlocks", photo.quality.textBlockCount)
            })
        }
    })
    put("fieldEvidence", buildJsonObject {
        BagPhotoScanSupport.sanitizeFieldEvidence(result.fieldEvidence).forEach { (field, evidence) ->
            put(field, evidenceJson(evidence))
        }
    })
}

private fun evidenceJson(evidence: BagFieldEvidence): JsonObject = buildJsonObject {
    put("value", evidence.value)
    put("rawValue", evidence.rawValue)
    put("source", evidence.sourceType.name)
    put("confidence", evidence.confidence.name)
    put("side", evidence.side?.name)
    put("supportingText", evidence.supportingText)
    put("photo", evidence.previewUri?.let { File(it).name })
    evidence.previewRect?.let { rect ->
        put("photoRect", buildJsonObject {
            put("left", rect.leftFraction)
            put("top", rect.topFraction)
            put("right", rect.rightFraction)
            put("bottom", rect.bottomFraction)
        })
    }
}

private class PairedBagJournal(private val file: File) {
    @Synchronized
    fun write(
        event: String,
        bag: CoffeeBagFixture? = null,
        arm: ExtractionArm? = null,
        details: JsonObjectBuilder.() -> Unit = {},
    ) {
        val record = buildJsonObject {
            put("event", event)
            put("timestampMs", System.currentTimeMillis())
            bag?.let { put("caseId", it.id) }
            arm?.let { put("arm", it.name) }
            details()
        }
        // Each append closes the writer, so process death leaves the earlier records available.
        file.appendText(record.toString() + "\n")
    }
}

private class CountedOcrService(private val delegate: OcrService) : OcrService by delegate {
    var calls: Int = 0
        private set

    override suspend fun recognize(bitmap: Bitmap): RecognizedText? {
        calls++
        return delegate.recognize(bitmap)
    }
}

@Suppress("DEPRECATION")
private fun installedMindlayerVersions(context: Context): JsonArray = buildJsonArray {
    for (name in listOf(
        "com.adsamcik.mindlayer", "com.adsamcik.mindlayer.debug",
        "com.adsamcik.mindlayer.service", "com.adsamcik.mindlayer.service.debug",
    )) {
        val info = try {
            context.packageManager.getPackageInfo(name, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            continue
        }
        add(buildJsonObject {
            put("package", name)
            put("versionName", info.versionName)
            put("versionCode", PackageInfoCompat.getLongVersionCode(info))
        })
    }
}

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
