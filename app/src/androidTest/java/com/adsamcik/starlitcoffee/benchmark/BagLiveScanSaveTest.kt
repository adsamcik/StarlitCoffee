package com.adsamcik.starlitcoffee.benchmark

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.StarlitCoffeeApp
import com.adsamcik.starlitcoffee.data.db.AppDatabase
import com.adsamcik.starlitcoffee.data.repository.UserPreferencesRepository
import com.adsamcik.starlitcoffee.data.work.BagDraftField
import com.adsamcik.starlitcoffee.data.work.BagDraftPhase
import com.adsamcik.starlitcoffee.data.work.BagDraftStore
import com.adsamcik.starlitcoffee.domain.scandiagnostics.scanCorrelationKey
import com.adsamcik.starlitcoffee.scan.observability.ScanStageCapture
import com.adsamcik.starlitcoffee.test.corpus.BagFieldScorer
import com.adsamcik.starlitcoffee.ui.screen.BagDraftReviewRoute
import com.adsamcik.starlitcoffee.ui.theme.StarlitCoffeeTheme
import com.adsamcik.starlitcoffee.util.KnownFieldValues
import com.adsamcik.starlitcoffee.util.RecognitionPreference
import com.adsamcik.starlitcoffee.util.ScanPhotoStorage
import com.adsamcik.starlitcoffee.viewmodel.BagScanDraftViewModel
import com.adsamcik.starlitcoffee.viewmodel.BrewViewModel
import com.adsamcik.starlitcoffee.viewmodel.BrewViewModelFactory
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Imports real fixtures, runs the app worker, then uses the production draft review and save UI. */
@RunWith(AndroidJUnit4::class)
class BagLiveScanSaveTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun moonlitOrchardSavesPhotoAndReviewedFields() {
        val arguments = InstrumentationRegistry.getArguments()
        val mode = arguments.getString("starlit.live.save")
        assumeTrue("Pass -e starlit.live.save mindlayer or ocr", mode in setOf("mindlayer", "ocr"))
        val captureTracebox = arguments.getString("starlit.live.save.tracebox") == "true"
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as StarlitCoffeeApp
        if (mode == "mindlayer") QualityTestSupport.requireMindlayerDevice(app, required = true)
        check(app.packageName.endsWith(".scanvalidation")) { "Live save requires a disposable .scanvalidation app ID" }

        val bagDao = AppDatabase.getInstance(app).coffeeBagDao()
        check(runBlocking { bagDao.getAll().first().isEmpty() }) { "Start with an empty disposable inventory" }
        val bag = requireNotNull(CorpusFixture.load()).bags.single { it.id == "scb-001-en-q0" }
        val sourceFiles = BagPipelineRunner.photoFiles(bag)
        check(sourceFiles.size == 2 && sourceFiles.all { it.isFile && it.length() > 0L }) {
            "Both Moonlit Orchard images are required"
        }
        val preferences = UserPreferencesRepository(app)
        val originalPreference = runBlocking { preferences.userPreferences.first().labelRecognitionPreference }
        val photos = requireNotNull(ScanPhotoStorage.copyPhotosToCache(app, sourceFiles.map { it.toUri().toString() }))
        val photoCsv = photos.joinToString(",")
        val sessionId = UUID.randomUUID().toString()
        val traceboxSinceMillis = System.currentTimeMillis()
        val output = CorpusFixture.fixturesDir(app).resolve("live-scan-save-$mode-$sessionId.jsonl")
        val store = ViewModelStore()
        var brew: BrewViewModel? = null
        Log.i(CorpusFixture.BENCHMARK_TAG, "Live scan-to-save report: ${output.absolutePath}")
        output.event("started") {
            put("caseId", bag.id)
            put("sessionId", sessionId)
            put("mode", mode)
            put("package", app.packageName)
            put("originalRecognitionPreference", originalPreference.name)
        }
        val stageCapture = if (captureTracebox) ScanStageCapture.open(requireNotNull(scanCorrelationKey(sessionId))) else null
        try {
            val started = SystemClock.elapsedRealtime()
            val viewModel = rule.runOnIdle {
                val vm = BrewViewModelFactory(app).create(BrewViewModel::class.java).also { store.put("brew", it) }
                brew = vm
                if (mode == "mindlayer") vm.enableLabelRecognition() else vm.disableLabelRecognition()
                vm.processNewBagPhotos(photoCsv, KnownFieldValues.EMPTY, sessionId = sessionId)
                vm
            }
            val delivery = runBlocking {
                withTimeout(6 * 60_000L) {
                    viewModel.bagPhotoResult.filterNotNull().first { it.sessionId == sessionId }
                }
            }
            val scannedMs = SystemClock.elapsedRealtime() - started
            val draft = requireNotNull(BagDraftStore.read(app, sessionId))
            val snapshot = requireNotNull(draft.resultJson)
            output.event("scan_finished") {
                put("scanElapsedMs", scannedMs)
                put("generationId", delivery.generationId)
                put("workId", delivery.workId)
                put("llmStatus", delivery.result.llmStatus.name)
                put("score", Json.encodeToJsonElement(BagFieldScorer.scoreBag(bag, BagPipelineRunner.prefillByField(delivery.result.ocrPrefill))))
                put("draftFields", Json.encodeToJsonElement(draft.fields))
                put("storedResult", Json.parseToJsonElement(snapshot))
            }
            assertNotNull("Expected a WorkManager-backed scan", delivery.workId)
            assertEquals(photos, draft.photoUris)
            val draftViewModel = rule.runOnIdle {
                BagScanDraftViewModel(app, SavedStateHandle(), sessionId).also { store.put("draft", it) }
            }
            val saved = AtomicBoolean(false)
            rule.setContent {
                StarlitCoffeeTheme(dynamicColor = false) {
                    BagDraftReviewRoute(
                        draftViewModel = draftViewModel,
                        brewViewModel = viewModel,
                        existingBags = emptyList(),
                        inventoryLoaded = true,
                        onExit = { saved.set(true) },
                        onScanMore = {},
                        onMissing = {},
                    )
                }
            }

            val printedName = requireNotNull(bag.groundTruth("name"))
            val name = draft.field(BagDraftField.NAME)
            val manualName = !printedName.equals(name.value, ignoreCase = true) &&
                !printedName.equals(name.pendingSuggestion?.value, ignoreCase = true)
            when {
                manualName -> {
                    scrollToName()
                    rule.onNode(
                        hasSetTextAction() and hasAnyAncestor(hasTestTag("label-review-name")),
                        useUnmergedTree = true,
                    ).performTextReplacement(printedName)
                }
                name.pendingSuggestion?.value?.equals(printedName, ignoreCase = true) == true ->
                    acceptReading(app, BagDraftField.NAME)
            }
            for (field in listOf(BagDraftField.ORIGIN, BagDraftField.WEIGHT)) {
                if (draft.field(field).pendingSuggestion != null) acceptReading(app, field)
            }
            val saveStarted = SystemClock.elapsedRealtime()
            rule.onNodeWithTag("label-review-save").performSemanticsAction(SemanticsActions.OnClick) { it() }
            rule.waitUntil(timeoutMillis = 30_000) { saved.get() }
            val savedMs = SystemClock.elapsedRealtime()
            val persisted = requireNotNull(runBlocking { bagDao.findByScanSessionId(sessionId) })
            val permanentPhotos = persisted.photoUris.orEmpty().split(',').filter(String::isNotBlank)
            val photoFiles = permanentPhotos.map { File(requireNotNull(it.toUri().path)) }
            output.event("save_finished") {
                put("saveElapsedMs", savedMs - saveStarted)
                put("scanToSaveElapsedMs", savedMs - started)
                put("userEnteredName", manualName)
                put("bagId", persisted.id)
                put("name", persisted.name)
                put("origin", persisted.origin)
                put("weightG", persisted.weightG)
                put("decafStatus", persisted.decafStatus)
                put("permanentPhotoBytes", Json.encodeToJsonElement(photoFiles.map(File::length)))
                put("draftPhase", BagDraftStore.read(app, sessionId)?.phase?.name)
            }
            assertTrue(printedName.equals(persisted.name, ignoreCase = true))
            assertEquals("Ethiopia", persisted.origin)
            assertEquals(250f, requireNotNull(persisted.weightG), 0.01f)
            assertNull("The bag does not establish caffeine status", persisted.decafStatus)
            assertEquals(BagDraftPhase.SAVED, BagDraftStore.read(app, sessionId)?.phase)
            assertEquals(photos.size, photoFiles.size)
            assertTrue(permanentPhotos.none(photos::contains))
            assertTrue(photoFiles.all { it.isFile && it.length() > 0L })
        } finally {
            try {
                if (stageCapture != null) {
                    // This observation window begins after all scan/save timers have stopped.
                    if (stageCapture.snapshot().pendingRequests.isNotEmpty()) SystemClock.sleep(2_000)
                    val stages = stageCapture.snapshot()
                    output.event("stage_capture") { put("capture", Json.encodeToJsonElement(stages)) }
                    check(stages.events.isNotEmpty() && stages.dropped == 0) { "Scan stage capture is incomplete" }
                }
                if (captureTracebox) {
                    val receipt = ScanTraceboxReceipt.collect(
                        sessionKey = checkNotNull(scanCorrelationKey(sessionId)),
                        sinceMillis = traceboxSinceMillis,
                    )
                    output.event("tracebox_scan_diagnostics") {
                        receipt.forEach { (key, value) -> put(key, value) }
                    }
                }
            } finally {
                stageCapture?.close()
                rule.runOnIdle {
                    brew?.cancelBagPhotoProcessing(sessionId)
                    store.clear()
                    if (originalPreference == RecognitionPreference.ENABLED) {
                        app.enableMindlayerForCurrentSession()
                    } else {
                        app.disableMindlayerForCurrentSession()
                    }
                }
                runBlocking { preferences.updateLabelRecognitionPreference(originalPreference) }
                ScanPhotoStorage.deleteStagedCaptures(app, photoCsv)
            }
        }
    }

    private fun scrollToName() {
        rule.onNodeWithTag("label-review-list").performScrollToNode(hasTestTag("label-review-name"))
    }

    private fun acceptReading(app: StarlitCoffeeApp, field: BagDraftField) {
        val row = "label-review-focus-${field.wireName}"
        val editor = "label-review-editor-${field.wireName}"
        val button = hasText(app.getString(R.string.action_review_use_reading)) and hasAnyAncestor(hasTestTag(editor))
        rule.onNodeWithTag("label-review-list").performScrollToNode(hasTestTag(row))
        rule.onNodeWithTag(row).performClick()
        rule.onNodeWithTag("label-review-list").performScrollToNode(button)
        rule.onNode(button).performClick()
    }

    private fun File.event(type: String, payload: JsonObjectBuilder.() -> Unit) {
        appendText(buildJsonObject {
            put("event", type)
            payload()
        }.toString() + "\n")
    }
}
