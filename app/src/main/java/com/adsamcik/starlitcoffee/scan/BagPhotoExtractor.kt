package com.adsamcik.starlitcoffee.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import androidx.annotation.VisibleForTesting
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import com.adsamcik.starlitcoffee.data.db.dao.UserBarcodeStemDao
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.network.OpenFoodFactsClient
import com.adsamcik.starlitcoffee.data.network.ProductResult
import com.adsamcik.starlitcoffee.data.network.QrLinkMetadataExplorer
import com.adsamcik.starlitcoffee.data.network.SafeQrLinkMetadataExplorer
import com.adsamcik.starlitcoffee.data.network.llm.LlmCacheKey
import com.adsamcik.starlitcoffee.data.network.llm.LlmCombineRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmNameOption
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionResult
import com.adsamcik.starlitcoffee.data.network.llm.LlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.llm.LlmRefineRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmResultCache
import com.adsamcik.starlitcoffee.data.network.llm.MindlayerLlmCallGate
import com.adsamcik.starlitcoffee.data.network.llm.StubLlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.ocr.OcrService
import com.adsamcik.starlitcoffee.data.network.ocr.RecognizedText
import com.adsamcik.starlitcoffee.data.network.ocr.ocrStepResult
import com.adsamcik.starlitcoffee.data.work.BagDraftField
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldCheckpoint
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDecision
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDiagnostic
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldReason
import com.adsamcik.starlitcoffee.scan.observability.ScanOcrPass
import com.adsamcik.starlitcoffee.scan.observability.ScanPhotoScope
import com.adsamcik.starlitcoffee.scan.observability.ScanPipelineDiagnostics
import com.adsamcik.starlitcoffee.scan.observability.ScanStep
import com.adsamcik.starlitcoffee.scan.observability.ScanStepOutcome
import com.adsamcik.starlitcoffee.scan.observability.ScanStepReason
import com.adsamcik.starlitcoffee.scan.observability.ScanStepResult
import com.adsamcik.starlitcoffee.scan.observability.observeScanStep
import com.adsamcik.starlitcoffee.scan.observability.recordScanStepOutcome
import com.adsamcik.starlitcoffee.data.network.ocr.MindlayerModelSetupRequiredException
import com.adsamcik.starlitcoffee.data.repository.CoffeeBagRepository
import com.adsamcik.starlitcoffee.domain.scanfield.FieldContext
import com.adsamcik.starlitcoffee.util.BagCaptureQuality
import com.adsamcik.starlitcoffee.util.BagCaptureQualityAnalyzer
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagOcrTextMerger
import com.adsamcik.starlitcoffee.util.BagPhotoAnalysis
import com.adsamcik.starlitcoffee.util.BagPhotoProcessingResult
import com.adsamcik.starlitcoffee.util.BagPhotoRect
import com.adsamcik.starlitcoffee.util.BagPhotoReviewHint
import com.adsamcik.starlitcoffee.util.BagPhotoScanSupport
import com.adsamcik.starlitcoffee.util.BagReviewSeverity
import com.adsamcik.starlitcoffee.util.BagThumbnailFocus
import com.adsamcik.starlitcoffee.util.BarcodeInsights
import com.adsamcik.starlitcoffee.util.CoffeeCountryDictionaries
import com.adsamcik.starlitcoffee.util.CoffeeFilterVocabulary
import com.adsamcik.starlitcoffee.util.CoffeeFilterVocabularyLoader
import com.adsamcik.starlitcoffee.util.CoffeeMetadataMatchStrategy
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.CoffeeVocabularyMatcher
import com.adsamcik.starlitcoffee.util.ImagePreprocessor
import com.adsamcik.starlitcoffee.util.KnownFieldValues
import com.adsamcik.starlitcoffee.util.LlmEnrichmentStatus
import com.adsamcik.starlitcoffee.util.NormalizedCoffeeField
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor
import com.adsamcik.starlitcoffee.util.PhotoStoragePolicy
import com.adsamcik.starlitcoffee.util.RecognitionCapability
import com.adsamcik.starlitcoffee.util.ScanProgress
import com.adsamcik.starlitcoffee.util.ScanStage
import com.adsamcik.starlitcoffee.viewmodel.BagVisionPlanner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import dev.tracebox.Tracebox
import dev.tracebox.api.LogTemplate
import dev.tracebox.api.argument

private object BagPhotoExtractorTraceboxTemplates {
    val FAILED_TO_FETCH_PRODUCT_INFO_FROM_OPENFOODFACTS = LogTemplate.of("Failed to fetch product info from OpenFoodFacts")
    val FAILED_TO_PROCESS_BAG_PHOTO_FOR_OCR = LogTemplate.of("Failed to process bag photo for OCR and barcode extraction")
    val INSUFFICIENT_MEMORY_TO_PROCESS_BAG_PHOTO = LogTemplate.of("Insufficient memory to process bag photo")
    val CANNOT_DECODE_CONTENT_URI_APPCONTEXT_IS_NULL = LogTemplate.of("Cannot decode content URI: appContext is null in BagPhotoExtractor")
    val FAILED_TO_READ_CONTENT_URI_EXIF_ORIENTATION = LogTemplate.of("Failed to read content URI EXIF orientation")
    val SKIPPING_LLM_ENRICHMENT_PHOTO_EXCEEDS_MB = LogTemplate.of("Skipping LLM enrichment: photo exceeds {}MB")
    val FAILED_TO_CROP_LABEL_FOR_VISION_PASS = LogTemplate.of("Failed to crop label for vision pass")
    val FAILED_TO_READ_PHOTO_BYTES_FOR_LLM = LogTemplate.of("Failed to read photo bytes for LLM enrichment")
    val LLM_ENRICHMENT_UNAVAILABLE = LogTemplate.of("LLM enrichment unavailable: {}")
    val LLM_ENRICHMENT_FAILED = LogTemplate.of("LLM enrichment failed: {}")
    val LLM_ENRICHMENT_ATTEMPT_FAILED_RETRYABLE_AUTO_RETRYING = LogTemplate.of("LLM enrichment attempt {} failed (retryable): {}; auto-retrying")
    val COMBINE_ENRICHMENT_UNAVAILABLE = LogTemplate.of("Combine enrichment unavailable: {}")
    val COMBINE_ENRICHMENT_FAILED = LogTemplate.of("Combine enrichment failed: {}")
    val REFINE_ENRICHMENT_UNAVAILABLE = LogTemplate.of("Refine enrichment unavailable: {}")
    val REFINE_ENRICHMENT_FAILED = LogTemplate.of("Refine enrichment failed: {}")
    val FAILED_TO_READ_PHOTO_BYTES_FOR_VISION = LogTemplate.of("Failed to read photo bytes for vision pass")
    val VISION_ENRICHMENT_UNAVAILABLE = LogTemplate.of("Vision enrichment unavailable: {}")
    val VISION_ENRICHMENT_FAILED = LogTemplate.of("Vision enrichment failed: {}")
}

data class OffLookupSummary(val name: String?, val brand: String?)

/** Aligned/enhanced OCR coordinates have no inverse mapping to the retained original photo. */
internal fun sourcePhotoEvidenceRect(
    passLabel: String,
    block: OcrFieldExtractor.OcrTextBlock?,
): BagPhotoRect? = if (passLabel == "original") block?.normalizedBounds() else null

/**
 * Maps pipeline stages to monotonic [ScanProgress] snapshots. The concrete
 * stage list is planned up front so the UI bar is determinate; a stage absent
 * from [plannedStages] (because it won't run this pass) is ignored.
 */
internal class ScanProgressReporter(
    private val plannedStages: List<ScanStage>,
    private val onProgress: (ScanProgress) -> Unit,
) {
    fun report(stage: ScanStage) {
        val index = plannedStages.indexOf(stage)
        if (index < 0) return
        onProgress(ScanProgress(stage = stage, stepIndex = index + 1, stepCount = plannedStages.size))
    }
}

/**
 * Stateful scan-pipeline boundary. Stage ordering, circuit breakers, evidence accumulation, and
 * injectable native/network seams share one per-scan lifecycle; method-level complexity rules
 * remain active and the constructor parameters are explicit test seams rather than user state.
 */
@Suppress("LargeClass", "TooManyFunctions", "UnusedPrivateProperty")
class BagPhotoExtractor @Suppress("LongParameterList") constructor(
    private val appContext: Context?,
    private val coffeeBagRepository: CoffeeBagRepository? = null,
    private val qrLinkMetadataExplorer: QrLinkMetadataExplorer = SafeQrLinkMetadataExplorer(),
    private val llmProvider: LlmInferenceProvider = StubLlmInferenceProvider(),
    private val ocrService: OcrService? = null,
    private val userBarcodeStemDao: UserBarcodeStemDao? = null,
    private val openFoodFactsLookup: (barcode: String) -> ProductResult? = {
        OpenFoodFactsClient.lookupBarcode(it)
    },
    private val llmCache: LlmResultCache = LlmResultCache(),
    private val vocabularyProvider: () -> CoffeeFilterVocabulary? = {
        appContext?.let { CoffeeFilterVocabularyLoader.getInstance(it) }
    },
    private val barcodeScannerFactory: () -> BarcodeScanner = {
        BarcodeScanning.getClient()
    },
) {
    private var currentKnownValues: KnownFieldValues = KnownFieldValues.EMPTY

    private companion object {
        private const val MAX_BAG_PHOTO_DECODE_LONG_EDGE_PX = 2048
        // Queueing and inference share the timeout. A timed-out request falls
        // back to the OCR draft without repeating the same inference.
        private const val BAG_PHOTO_TEXT_ATTEMPT_MS = 60_000L
        private const val BAG_PHOTO_VISION_TIMEOUT_MS = 30_000L
        private const val BAG_PHOTO_RECONCILIATION_TIMEOUT_MS = 15_000L
        // Auto-recover from transient LLM failures, such as one-off inference
        // errors, without intervention: retry a retryable failure up to this
        // many TOTAL attempts before giving up, with a short backoff between.
        private const val LLM_MAX_ATTEMPTS = 3
        private const val LLM_RETRY_BACKOFF_MS = 600L
        private const val MAX_RETRY_HINT_MS = 5_000L
        private const val MAX_LLM_PHOTO_BYTES = 20 * 1024 * 1024
        private const val LLM_READ_BUFFER_SIZE = 8 * 1024
        // Padding factor and JPEG quality for the cropped label sent to the
        // vision pass. A little margin around the OCR union avoids shaving edge
        // glyphs / logos; quality 90 keeps text crisp without bloating bytes.
        private const val VISION_CROP_EXPANSION = 1.12f
        private const val VISION_CROP_JPEG_QUALITY = 90
        // Per-field cap on curated-vocabulary hints merged into KnownFieldValues.
        // Kept at/under the prompt's own .take(...) caps so vocab hints and the
        // user's own collection both fit in the reference-vocabulary section.
        private const val MAX_VOCAB_HINTS_PER_FIELD = 8

        // Post-translation refine pass: close vocabulary candidates offered per
        // field for the LLM to keep-or-canonicalize. Only the English concept
        // fields with a bounded vocabulary participate (proper nouns / structural
        // fields have no canonical vocabulary to snap to).
        private const val MAX_REFINE_SUGGESTIONS = 5
        private val REFINE_FIELDS = listOf("origin", "region", "variety", "processType")

        private val CANONICAL_METADATA_FIELDS = setOf(
            "origin",
            "region",
            "variety",
            "processType",
            "tastingNotes",
            "roastLevel",
        )
        private val BAG_PHOTO_FIELD_NAMES = listOf(
            "name",
            "roaster",
            "origin",
            "region",
            "farm",
            "variety",
            "processType",
            "altitude",
            "tastingNotes",
            "roastLevel",
            "roastDate",
            "expiryDate",
            "isDecaf",
            "weight",
        )
        private val OCR_AND_MODEL_FIELD_NAMES = BAG_PHOTO_FIELD_NAMES + "decafProcess"
    }

    suspend fun extract(
        photoUris: List<String>,
        knownFieldValues: KnownFieldValues,
        runLlm: Boolean = true,
        deadline: ScanDeadline = ScanDeadline.startingNow(),
        onProgress: (ScanProgress) -> Unit = {},
        onPartialResult: (BagPhotoProcessingResult) -> Unit = {},
    ): BagPhotoProcessingResult {
        currentKnownValues = knownFieldValues
        if (photoUris.isEmpty()) {
            return BagPhotoProcessingResult(capturedPhotoUris = "")
        }

        val reporter = ScanProgressReporter(planProgressStages(runLlm), onProgress)
        var barcodeScanner: BarcodeScanner? = null
        val barcodeScannerProvider = {
            barcodeScanner ?: barcodeScannerFactory().also { barcodeScanner = it }
        }
        var latestPartialResult: BagPhotoProcessingResult? = null
        val publishPartialResult: (BagPhotoProcessingResult) -> Unit = { partial ->
            latestPartialResult = partial
            onPartialResult(partial)
        }
        return try {
            deadline.run {
                reporter.report(ScanStage.OCR)
                val processedPhotos = photoUris.mapIndexedNotNull { index, uriStr ->
                    processBagPhoto(
                        uriStr = uriStr,
                        photoOrdinal = index + 1,
                        side = BagOcrTextMerger.captureSide(index, photoUris.size),
                        barcodeScannerProvider = barcodeScannerProvider,
                    )
                }
                emitBagPhotoResult(
                    photoUriList = photoUris,
                    processedPhotos = processedPhotos,
                    runLlm = runLlm,
                    deadline = deadline,
                    reporter = reporter,
                    onPartialResult = publishPartialResult,
                )
            }
        } catch (_: ScanDeadlineExceededException) {
            reporter.report(ScanStage.FINALIZING)
            (latestPartialResult ?: BagPhotoProcessingResult(
                capturedPhotoUris = photoUris.joinToString(","),
            )).copy(llmStatus = LlmEnrichmentStatus.TIMED_OUT)
        } catch (_: MindlayerModelSetupRequiredException) {
            reporter.report(ScanStage.FINALIZING)
            (latestPartialResult ?: BagPhotoProcessingResult(
                capturedPhotoUris = photoUris.joinToString(","),
            )).copy(llmStatus = LlmEnrichmentStatus.SETUP_REQUIRED)
        } finally {
            if (barcodeScanner != null) {
                runCatching { barcodeScanner.close() }
            }
        }.also { terminal ->
            recordFieldResolution(ScanFieldCheckpoint.FINAL_RESOLUTION, terminal.fieldEvidence, OCR_AND_MODEL_FIELD_NAMES, lookup = terminal)
        }
    }

    /**
     * Plans the determinate progress stage list for a run. Only stages that can
     * actually execute are included, so the UI bar reflects real work: the LLM
     * stages are dropped when AI is unavailable or the user skipped it, and the
     * vision stage is included only when the provider can run it (it may still
     * be a no-op if nothing needs a visual pass).
     */
    @VisibleForTesting
    internal fun planProgressStages(runLlm: Boolean): List<ScanStage> = buildList {
        add(ScanStage.OCR)
        add(ScanStage.BARCODE_LOOKUP)
        if (runLlm && llmProvider.isAvailable()) {
            add(ScanStage.LLM_EXTRACT)
            if (llmProvider.supportsVision()) {
                add(ScanStage.VISION)
            }
            if (llmProvider.supportsCombine()) {
                add(ScanStage.COMBINING)
            }
        }
        add(ScanStage.FINALIZING)
    }

    private suspend fun emitBagPhotoResult(
        photoUriList: List<String>,
        processedPhotos: List<ProcessedBagPhoto>,
        runLlm: Boolean,
        deadline: ScanDeadline,
        reporter: ScanProgressReporter,
        onPartialResult: (BagPhotoProcessingResult) -> Unit,
    ): BagPhotoProcessingResult {
        reporter.report(ScanStage.BARCODE_LOOKUP)
        val initial = buildInitialOcrContext(photoUriList, processedPhotos, onPartialResult)
        val photoAnalyses = initial.photoAnalyses
        val combinedOcrText = initial.combinedOcrText
        val allCandidates = initial.allCandidates
        val enrichmentTitle = if (runLlm && initial.fallbackName == null && allCandidates.none { it.fieldName == "name" }) {
            readUncaptionedOcrName(processedPhotos, forEnrichment = true)
        } else null
        val locatedTitle = initial.fallbackName ?: enrichmentTitle?.let {
            BagPhotoScanSupport.resolveField("name", listOf(it))
        }
        val locatedNetWeights = if (runLlm) readLocatedNetWeights(processedPhotos) else emptyList()
        val grounding = BagLabelGrounding(photoAnalyses, allCandidates, locatedTitle, locatedNetWeights)
        grounding.printedRoast?.takeUnless { printed ->
            allCandidates.any { candidate ->
                candidate.fieldName == "roastLevel" &&
                    CoffeeMetadataNormalizer.equivalentValues("roastLevel", candidate.value, printed.value)
            }
        }?.let(allCandidates::add)
        val detectedBarcode = initial.detectedBarcode

        val matchedBagByBarcode = findLocalBagByBarcode(detectedBarcode)
        val inferredLocale = inferLocaleFromBarcode(detectedBarcode)

        addBarcodeMatchAndStemCandidates(
            allCandidates = allCandidates,
            detectedBarcode = detectedBarcode,
            matchedBag = matchedBagByBarcode,
            inferredLocale = inferredLocale,
        )
        boostKnownFieldValuesForBarcode(detectedBarcode)
        boostKnownFieldValuesFromVocabulary(combinedOcrText)

        val offSummary = observeScanStep(ScanStep.BARCODE_LOOKUP, describe = { result: OffLookupSummary ->
            when {
                detectedBarcode.isNullOrBlank() -> ScanStepResult(ScanStepOutcome.SKIPPED, reason = ScanStepReason.MISSING_INPUT)
                result.name == null && result.brand == null -> ScanStepResult(ScanStepOutcome.EMPTY, reason = ScanStepReason.NO_MATCH)
                else -> ScanStepResult(ScanStepOutcome.OK)
            }
        }) { addOpenFoodFactsCandidates(allCandidates, detectedBarcode) }
        val qrEnrichment = observeScanStep(ScanStep.QR_LOOKUP, describe = { result: QrLinkEnrichment ->
            when {
                initial.detectedQrUrl == null -> ScanStepResult(ScanStepOutcome.SKIPPED, reason = ScanStepReason.MISSING_INPUT)
                result.safeUrl == null -> ScanStepResult(ScanStepOutcome.EMPTY, reason = ScanStepReason.NO_MATCH)
                else -> ScanStepResult(ScanStepOutcome.OK)
            }
        }) { buildQrLinkEnrichment(initial.detectedQrUrl) }
        allCandidates += qrEnrichment.candidates
        fun result(status: LlmEnrichmentStatus) = buildBagPhotoProcessingResult(
            photoUriList = photoUriList,
            processedPhotos = processedPhotos,
            initial = initial,
            qrEnrichment = qrEnrichment,
            offSummary = offSummary,
            matchedBagByBarcode = matchedBagByBarcode,
            llmStatus = status,
        )
        val initialStatus = if (runLlm && !llmProvider.isAvailable()) {
            unavailableEnrichmentStatus(llmProvider.unavailableCapability())
        } else {
            LlmEnrichmentStatus.NOT_RUN
        }
        onPartialResult(result(initialStatus))

        val llmOutcome = if (runLlm) {
            deadline.runEnrichment {
                runLlmEnrichmentStages(
                    photoUriList = photoUriList,
                    processedPhotos = processedPhotos,
                    combinedOcrText = combinedOcrText,
                    grounding = grounding,
                    enrichmentTitle = enrichmentTitle,
                    reporter = reporter,
                    allCandidates = allCandidates,
                    onStageResult = { stageStatus -> onPartialResult(result(stageStatus)) },
                )
            } ?: LlmEnrichmentOutcome(status = LlmEnrichmentStatus.TIMED_OUT)
        } else {
            recordScanStepOutcome(ScanStep.MODEL_TEXT, ScanStepOutcome.SKIPPED, ScanStepReason.AI_DISABLED)
            LlmEnrichmentOutcome()
        }

        reporter.report(ScanStage.FINALIZING)
        return result(llmOutcome.status)
    }

    private suspend fun buildInitialOcrContext(
        photoUriList: List<String>,
        processedPhotos: List<ProcessedBagPhoto>,
        onPartialResult: (BagPhotoProcessingResult) -> Unit,
    ): InitialOcrContext {
        val photoAnalyses = processedPhotos.map { photo ->
            BagPhotoAnalysis(
                uri = photo.uri,
                side = photo.side,
                quality = photo.quality,
                extractedText = photo.fullText,
            )
        }
        val combinedOcrText = combineOcrTextBySide(processedPhotos)
        val diagnostic = currentCoroutineContext()[ScanDiagnosticContext]
        val (allCandidates, fallbackName, ocrFieldEvidence) = observeScanStep(ScanStep.OCR_FIELDS) {
            val scanPassLines = processedPhotos.flatMap { photo -> photo.passes.map { it.lines } }
            val candidates = processedPhotos.flatMap { photo -> buildFieldCandidates(photo, scanPassLines, diagnostic) }.toMutableList()
            val title = if (candidates.any { it.fieldName == "name" }) null
            else readUncaptionedOcrName(processedPhotos)?.let { BagPhotoScanSupport.resolveField("name", listOf(it)) }
            Triple(candidates, title, resolveBagPhotoFieldEvidence(candidates).withFallbackName(title))
        }
        recordFieldResolution(ScanFieldCheckpoint.OCR_RESOLUTION, ocrFieldEvidence, OCR_AND_MODEL_FIELD_NAMES, layoutTitle = fallbackName != null)
        onPartialResult(
            BagPhotoProcessingResult(
                ocrPrefill = ocrFieldEvidence
                    .takeIf { it.isNotEmpty() }
                    ?.let(BagPhotoScanSupport::buildPrefill),
                capturedPhotoUris = photoUriList.joinToString(","),
                fieldEvidence = ocrFieldEvidence,
                photoAnalyses = photoAnalyses,
                llmStatus = LlmEnrichmentStatus.NOT_RUN,
                thumbnailFocus = computeThumbnailFocus(processedPhotos),
            ),
        )
        return InitialOcrContext(
            photoAnalyses = photoAnalyses,
            combinedOcrText = combinedOcrText,
            allCandidates = allCandidates,
            fallbackName = fallbackName,
            detectedBarcode = resolveDetectedBarcode(processedPhotos, combinedOcrText, allCandidates),
            detectedQrUrl = processedPhotos.firstNotNullOfOrNull { it.detectedQrUrl },
        )
    }

    private fun buildBagPhotoProcessingResult(
        photoUriList: List<String>,
        processedPhotos: List<ProcessedBagPhoto>,
        initial: InitialOcrContext,
        qrEnrichment: QrLinkEnrichment,
        offSummary: OffLookupSummary,
        matchedBagByBarcode: CoffeeBagEntity?,
        llmStatus: LlmEnrichmentStatus,
    ): BagPhotoProcessingResult {
        val fieldEvidence = resolveBagPhotoFieldEvidence(initial.allCandidates).withFallbackName(initial.fallbackName)
        val reviewHints = BagPhotoScanSupport.buildReviewHints(
            photoAnalyses = initial.photoAnalyses,
            resolvedFields = fieldEvidence,
            additionalHints = BarcodeInsights.buildBarcodeReviewHints(
                barcode = initial.detectedBarcode,
                matchedBag = matchedBagByBarcode,
                observedStemMatch = BarcodeInsights.findObservedStemMatch(initial.detectedBarcode),
            ) + qrEnrichment.reviewHints,
            scanServiceUnavailable = llmStatus == LlmEnrichmentStatus.UNAVAILABLE ||
                llmStatus == LlmEnrichmentStatus.AUTHORIZATION_REQUIRED ||
                llmStatus == LlmEnrichmentStatus.SETUP_REQUIRED,
        )
        val ocrPrefill = fieldEvidence.takeIf { it.isNotEmpty() }?.let(BagPhotoScanSupport::buildPrefill)

        return BagPhotoProcessingResult(
            ocrPrefill = ocrPrefill,
            capturedPhotoUris = photoUriList.joinToString(","),
            detectedBarcode = initial.detectedBarcode,
            detectedQrUrl = qrEnrichment.safeUrl,
            offLookupName = offSummary.name,
            offLookupRoaster = offSummary.brand,
            fieldEvidence = fieldEvidence,
            photoAnalyses = initial.photoAnalyses,
            reviewHints = reviewHints,
            llmStatus = llmStatus,
            thumbnailFocus = computeThumbnailFocus(processedPhotos),
        )
    }

    private fun computeThumbnailFocus(processedPhotos: List<ProcessedBagPhoto>): BagPhotoRect? {
        val frontPhoto = processedPhotos.firstOrNull { it.side == BagCaptureSide.FRONT }
            ?: processedPhotos.firstOrNull()
            ?: return null
        val originalBlocks = frontPhoto.passes.firstOrNull { it.label == "original" }?.blocks
            ?: frontPhoto.passes.firstOrNull()?.blocks
            ?: return null
        return BagThumbnailFocus.labelRegion(originalBlocks.mapNotNull { it.normalizedBounds() })
    }

    private suspend fun resolveDetectedBarcode(
        processedPhotos: List<ProcessedBagPhoto>,
        combinedOcrText: String,
        allCandidates: MutableList<BagFieldCandidate>,
    ): String? {
        var detectedBarcode = processedPhotos.firstNotNullOfOrNull { it.detectedBarcode }
        if (detectedBarcode == null && combinedOcrText.isNotBlank()) {
            detectedBarcode = OcrFieldExtractor.extractBarcodeFromText(combinedOcrText)
        }
        val rawDetectedBarcode = detectedBarcode
        detectedBarcode = BarcodeInsights.normalizeBarcode(detectedBarcode)
            ?: detectedBarcode?.trim()?.takeIf { it.isNotBlank() }

        if (BarcodeInsights.normalizeBarcode(rawDetectedBarcode) == null && rawDetectedBarcode != null) {
            val partialResult = BarcodeInsights.recoverPartialBarcode(rawDetectedBarcode, userBarcodeStemDao)
            if (partialResult.isPartial && partialResult.candidates.isNotEmpty()) {
                allCandidates += partialResult.candidates
                detectedBarcode = null
            }
        }
        return detectedBarcode
    }

    private fun inferLocaleFromBarcode(detectedBarcode: String?): Locale? =
        CoffeeCountryDictionaries.localeFromBarcode(detectedBarcode)
            ?.let { locale -> CoffeeCountryDictionaries.ALL.firstOrNull { it.locale == locale } }
            ?.locale

    private suspend fun addBarcodeMatchAndStemCandidates(
        allCandidates: MutableList<BagFieldCandidate>,
        detectedBarcode: String?,
        matchedBag: CoffeeBagEntity?,
        inferredLocale: Locale?,
    ) {
        matchedBag?.let {
            allCandidates += BarcodeInsights.buildLocalMatchCandidates(
                it,
                locale = inferredLocale ?: Locale.getDefault(),
            )
        }
        val observedStemMatch = BarcodeInsights.findObservedStemMatch(detectedBarcode)
        allCandidates += BarcodeInsights.buildObservedStemCandidates(observedStemMatch)

        val stemDao = userBarcodeStemDao
        if (stemDao != null && detectedBarcode != null) {
            allCandidates += BarcodeInsights.findUserStemMatch(detectedBarcode, stemDao)
        }
    }

    private fun boostKnownFieldValuesForBarcode(detectedBarcode: String?) {
        if (detectedBarcode == null) return
        val boostedKnownValues = BarcodeInsights.buildBarcodeOcrBoost(
            barcode = detectedBarcode,
            currentKnownValues = currentKnownValues,
            userStemDao = userBarcodeStemDao,
        )
        if (boostedKnownValues !== currentKnownValues) {
            currentKnownValues = boostedKnownValues
        }
    }

    /**
     * Grounds the LLM prompt against the curated global coffee vocabulary by
     * fuzzy-matching the merged OCR text and merging the most likely per-field
     * values into [currentKnownValues]. This runs on every scan (not just when the
     * user already owns matching bags), so a first-time scan still gets strong
     * origin/variety/process/roast/tasting-note hints spotted directly on the bag.
     */
    private fun boostKnownFieldValuesFromVocabulary(combinedOcrText: String) {
        if (combinedOcrText.isBlank()) return
        val vocabulary = vocabularyProvider() ?: return
        if (vocabulary.isEmpty) return
        val matched = CoffeeVocabularyMatcher.match(
            ocrText = combinedOcrText,
            vocabulary = vocabulary,
            maxPerField = MAX_VOCAB_HINTS_PER_FIELD,
        )
        val merged = CoffeeVocabularyMatcher.merge(currentKnownValues, matched)
        if (merged != currentKnownValues) {
            currentKnownValues = merged
        }
    }

    suspend fun addOpenFoodFactsCandidates(
        candidates: MutableList<BagFieldCandidate>,
        barcode: String?,
    ): OffLookupSummary {
        if (barcode == null) return OffLookupSummary(name = null, brand = null)
        return try {
            val lookup = openFoodFactsLookup(barcode)
                ?: return OffLookupSummary(name = null, brand = null)
            val lookupSupportingText = listOfNotNull(
                lookup.name?.takeIf { it.isNotBlank() },
                lookup.brand?.takeIf { it.isNotBlank() },
            ).joinToString(" · ").takeIf { it.isNotBlank() }

            if (!lookup.name.isNullOrBlank()) {
                candidates += BagFieldCandidate(
                    fieldName = "name",
                    value = lookup.name,
                    sourceType = BagFieldSourceType.BARCODE_LOOKUP,
                    confidenceHint = BagFieldConfidence.HIGH,
                )
            }
            if (!lookup.brand.isNullOrBlank()) {
                candidates += BagFieldCandidate(
                    fieldName = "roaster",
                    value = lookup.brand,
                    sourceType = BagFieldSourceType.BARCODE_LOOKUP,
                    confidenceHint = BagFieldConfidence.HIGH,
                )
            }
            candidates.addDecafCandidate(
                isDecaf = lookupSupportingText
                    ?.let(CoffeeMetadataNormalizer::containsDecafMarker)
                    ?.takeIf { it },
                provenance = BagCandidateProvenance(
                    sourceType = BagFieldSourceType.BARCODE_LOOKUP,
                    confidenceHint = BagFieldConfidence.HIGH,
                    supportingText = lookupSupportingText,
                ),
                rawValue = lookupSupportingText,
            )

            if (!lookup.origins.isNullOrBlank()) {
                candidates += BagFieldCandidate(
                    fieldName = "origin",
                    value = lookup.origins,
                    sourceType = BagFieldSourceType.BARCODE_LOOKUP,
                    confidenceHint = BagFieldConfidence.MEDIUM,
                    supportingText = "OFF origins field",
                )
            }
            // countries_tags describes sales markets, not where the beans grew.
            // Only the explicit origins field may supply an origin candidate.
            OffLookupSummary(name = lookup.name, brand = lookup.brand)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Tracebox.log.error(e, BagPhotoExtractorTraceboxTemplates.FAILED_TO_FETCH_PRODUCT_INFO_FROM_OPENFOODFACTS)
            OffLookupSummary(name = null, brand = null)
        }
    }

    private fun resolveBagPhotoFieldEvidence(
        candidates: List<BagFieldCandidate>,
    ): Map<String, BagFieldEvidence> = buildMap {
        for (fieldName in OCR_AND_MODEL_FIELD_NAMES) {
            val resolved = BagPhotoScanSupport.resolveField(
                fieldName = fieldName,
                candidates = candidates.filter { it.fieldName == fieldName },
            )
            if (resolved != null) {
                put(fieldName, resolved)
            }
        }
    }

    private suspend fun processBagPhoto(
        uriStr: String,
        photoOrdinal: Int,
        side: BagCaptureSide,
        barcodeScannerProvider: () -> BarcodeScanner,
    ): ProcessedBagPhoto? {
        var bitmap: Bitmap? = null
        var alignedBitmap: Bitmap? = null
        var enhancedBitmap: Bitmap? = null
        return try {
            val scope = ScanPhotoScope(photoOrdinal)
            val sourceBitmap = observeScanStep(ScanStep.DECODE, scope, describe = { result: Bitmap? ->
                ScanStepResult(if (result == null) ScanStepOutcome.ERROR else ScanStepOutcome.OK)
            }) { decodeBagPhotoBitmap(uriStr) } ?: return null
            bitmap = sourceBitmap

            val originalText = recognizePass(sourceBitmap, photoOrdinal, ScanOcrPass.ORIGINAL)
            val hasGeometry = originalText != null && originalText.blocks.isNotEmpty()
            val aligned = observeScanStep(ScanStep.ALIGN, scope, describe = { _: Bitmap ->
                if (hasGeometry) ScanStepResult(ScanStepOutcome.OK)
                else ScanStepResult(ScanStepOutcome.SKIPPED, reason = ScanStepReason.NO_GEOMETRY)
            }) {
                if (originalText != null && hasGeometry) {
                    val alignment = ImagePreprocessor.computeAlignment(originalText.blocks)
                    ImagePreprocessor.applyAlignment(sourceBitmap, alignment)
                } else sourceBitmap
            }
            alignedBitmap = aligned
            val alignedText = recognizePass(aligned, photoOrdinal, ScanOcrPass.ALIGNED)
            val enhanced = observeScanStep(ScanStep.ENHANCE, scope) { ImagePreprocessor.preprocessForOcr(aligned) }
            enhancedBitmap = enhanced
            val enhancedText = recognizePass(enhanced, photoOrdinal, ScanOcrPass.ENHANCED)

            val passes = listOfNotNull(
                buildScanPass("original", sourceBitmap, originalText),
                buildScanPass("aligned", aligned, alignedText),
                buildScanPass("enhanced", enhanced, enhancedText),
            )

            val mergedText = passes.map { it.fullText.trim() }.filter(String::isNotEmpty).joinToString("\n\n")
            val textBlockCount = passes.maxOfOrNull { it.blocks.size } ?: 0
            val quality = BagCaptureQualityAnalyzer.analyzeBitmap(
                bitmap = sourceBitmap,
                textBlockCount = textBlockCount,
                textDetected = textBlockCount > 0,
            )

            val ocrBarcode = mergedText.takeIf { it.isNotBlank() }
                ?.let { OcrFieldExtractor.extractBarcodeFromText(it) }
            val detection = observeScanStep(ScanStep.BARCODE_DETECT, scope, describe = { result: BagPhotoBarcodeDetection ->
                if (result.barcode != null || result.qrUrl != null) ScanStepResult(ScanStepOutcome.OK)
                else ScanStepResult(ScanStepOutcome.EMPTY, reason = ScanStepReason.NO_MATCH)
            }) { detectBarcodeAndQrUrl(scanBarcodes(barcodeScannerProvider(), sourceBitmap), ocrBarcode) }

            ProcessedBagPhoto(
                uri = uriStr,
                ordinal = photoOrdinal,
                side = side,
                quality = quality,
                passes = passes,
                fullText = mergedText,
                detectedBarcode = detection.barcode,
                detectedQrUrl = detection.qrUrl,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: MindlayerModelSetupRequiredException) {
            throw e
        } catch (e: Exception) {
            Tracebox.log.error(e, BagPhotoExtractorTraceboxTemplates.FAILED_TO_PROCESS_BAG_PHOTO_FOR_OCR)
            null
        } catch (error: OutOfMemoryError) {
            Tracebox.log.error(error, BagPhotoExtractorTraceboxTemplates.INSUFFICIENT_MEMORY_TO_PROCESS_BAG_PHOTO)
            null
        } finally {
            listOfNotNull(enhancedBitmap, alignedBitmap, bitmap)
                .distinctBy(System::identityHashCode)
                .forEach { processedBitmap ->
                    if (!processedBitmap.isRecycled) processedBitmap.recycle()
                }
        }
    }

    private data class BagPhotoBarcodeDetection(val barcode: String?, val qrUrl: String?)

    private fun detectBarcodeAndQrUrl(
        scannedCodes: List<Barcode>?,
        ocrBarcode: String?,
    ): BagPhotoBarcodeDetection {
        var barcode = ocrBarcode
        var qrUrl: String? = null
        scannedCodes?.forEach { code ->
            val rawValue = code.rawValue ?: return@forEach
            val isHttpUrl = rawValue.startsWith("http://") || rawValue.startsWith("https://")
            when {
                isHttpUrl && qrUrl == null -> qrUrl = rawValue
                !isHttpUrl && barcode == null -> barcode = rawValue
            }
        }
        return BagPhotoBarcodeDetection(barcode = barcode, qrUrl = qrUrl)
    }

    private fun decodeBagPhotoBitmap(uriString: String): Bitmap? {
        val uri = uriString.toUri()
        return if (uri.scheme == "content") {
            decodeContentPhoto(uri)
        } else {
            decodeFilePhoto(uri.path ?: uriString)
        }
    }

    private fun decodeContentPhoto(uri: android.net.Uri): Bitmap? {
        val resolver = appContext?.contentResolver ?: run {
            Tracebox.log.warn(BagPhotoExtractorTraceboxTemplates.CANNOT_DECODE_CONTENT_URI_APPCONTEXT_IS_NULL)
            return null
        }
        val orientation = try {
            resolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        } catch (error: Exception) {
            Tracebox.log.error(error, BagPhotoExtractorTraceboxTemplates.FAILED_TO_READ_CONTENT_URI_EXIF_ORIENTATION)
            null
        } ?: ExifInterface.ORIENTATION_NORMAL
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { input -> BitmapFactory.decodeStream(input, null, bounds) }
        val options = boundedPhotoDecodeOptions(bounds) ?: return null
        return resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, options)
        }?.let { rawBitmap ->
            ImagePreprocessor.applyExifOrientation(rawBitmap, orientation).also { oriented ->
                if (oriented !== rawBitmap && !rawBitmap.isRecycled) rawBitmap.recycle()
            }
        }
    }

    private fun decodeFilePhoto(path: String): Bitmap? {
        val file = java.io.File(path)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val options = boundedPhotoDecodeOptions(bounds) ?: return null
        val rawBitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
        return ImagePreprocessor.applyExifRotation(rawBitmap, file.absolutePath).also { oriented ->
            if (oriented !== rawBitmap && !rawBitmap.isRecycled) rawBitmap.recycle()
        }
    }

    private fun boundedPhotoDecodeOptions(bounds: BitmapFactory.Options): BitmapFactory.Options? {
        val sourceLongEdge = maxOf(bounds.outWidth, bounds.outHeight)
        if (sourceLongEdge <= 0) return null
        return BitmapFactory.Options().apply {
            inSampleSize = PhotoStoragePolicy.boundedDecodeSampleSize(
                sourceLongEdgePx = sourceLongEdge,
                maxLongEdgePx = MAX_BAG_PHOTO_DECODE_LONG_EDGE_PX,
            )
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    }
    private fun buildScanPass(
        label: String,
        bitmap: Bitmap,
        text: RecognizedText?,
    ): ScanPass? {
        val ocrText = text ?: return null
        fun block(value: String, box: Rect?) = OcrFieldExtractor.OcrTextBlock(
            text = value,
            heightPx = box?.height() ?: 0,
            topPx = box?.top ?: 0,
            leftPx = box?.left ?: 0,
            widthPx = box?.width() ?: 0,
            imageWidthPx = bitmap.width,
            imageHeightPx = bitmap.height,
        )
        val lines = ocrText.blocks.flatMap { source ->
            source.lines.map { block(it.text, it.boundingBox) }.ifEmpty {
                source.text.lines().let { parts ->
                    parts.map { block(it, source.boundingBox.takeIf { parts.size == 1 }) }
                }
            }
        }.ifEmpty { ocrText.fullText.lines().map { block(it, null) } }
        return ScanPass(
            label = label,
            blocks = ocrText.blocks.map { block(it.text, it.boundingBox) },
            lines = lines,
            fullText = ocrText.fullText,
        )
    }

    private fun buildFieldCandidates(
        photo: ProcessedBagPhoto,
        scanPassLines: List<List<OcrFieldExtractor.OcrTextBlock>>,
        diagnostic: ScanDiagnosticContext?,
    ): List<BagFieldCandidate> {
        val candidatesByPass = photo.passes.flatMap { pass ->
            val captionedReadings = BagOcrDraftFields.read(pass.lines)
            val layoutOrigin = BagOcrTitles.readCountryLedOrigin(pass.lines, captionedReadings, scanPassLines)
            val readings = captionedReadings + listOfNotNull(layoutOrigin)
            if (diagnostic != null) recordOcrPassFields(diagnostic, photo.ordinal, pass.label, readings)
            readings.map { reading ->
                val value = reading.value
                val locale = Locale.getDefault()
                val normalized = normalizeMetadataField(reading.field, value, locale)
                    ?.takeIf { it.matchStrategy == CoffeeMetadataMatchStrategy.EXACT_ALIAS }
                val correctedNotes = if (reading.field == "tastingNotes" && normalized == null) {
                    CoffeeMetadataNormalizer.correctOcrTastingNotes(value, locale)
                } else null
                val bounds = sourcePhotoEvidenceRect(pass.label, reading.source)
                pass.label to BagFieldCandidate(
                    fieldName = reading.field,
                    value = normalized?.value ?: correctedNotes ?: value,
                    rawValue = value,
                    canonicalKey = normalized?.canonicalKey,
                    sourceType = BagFieldSourceType.OCR,
                    side = photo.side,
                    confidenceHint = if (correctedNotes == null && bounds != null) confidenceHintForPass(photo.quality, pass.blocks.size)
                    else BagFieldConfidence.NEEDS_REVIEW,
                    matchStrategy = normalized?.matchStrategy,
                    supportingText = reading.source.text,
                    previewUri = photo.uri,
                    previewRect = bounds,
                )
            }
        }
        // Preprocessing the same photo may recover a reading, but cannot corroborate it.
        return candidatesByPass.groupBy { it.second.fieldName }.values.mapNotNull { alternatives ->
            alternatives.firstOrNull { it.first == "original" }?.second ?: alternatives.map { it.second }
                .distinctBy { it.canonicalKey ?: it.value.lowercase(Locale.ROOT) }.singleOrNull()
        }
    }

    private fun readUncaptionedOcrName(
        photos: List<ProcessedBagPhoto>,
        forEnrichment: Boolean = false,
    ): BagFieldCandidate? {
        val readings = photos.mapNotNull { photo ->
            val original = photo.passes.firstOrNull { it.label == "original" }
            val direct = original?.let { BagOcrTitles.readUncaptionedName(it.lines, forEnrichment) }
            val corroborated = if (forEnrichment && direct == null) {
                BagOcrTitles.readCorroboratedTitle(original?.lines.orEmpty(), photo.passes.filter { it !== original }.map { it.lines })
            } else null
            val title = direct ?: corroborated ?: return@mapNotNull null
            val originalLine = direct?.source ?: original?.lines?.firstOrNull { it === title.source }
            BagFieldCandidate(
                fieldName = title.field,
                value = title.value,
                sourceType = BagFieldSourceType.OCR,
                side = photo.side,
                confidenceHint = BagFieldConfidence.MEDIUM,
                supportingText = title.source.text,
                previewUri = photo.uri,
                previewRect = originalLine?.let { sourcePhotoEvidenceRect("original", it) },
            )
        }
        if (readings.isEmpty() && !forEnrichment) return readRepeatedOcrName(photos)
        if (forEnrichment) return selectEnrichmentTitle(readings)
        return readings.distinctBy { shortlistTitleKey(it.value) }.singleOrNull()
    }

    private fun readRepeatedOcrName(photos: List<ProcessedBagPhoto>): BagFieldCandidate? {
        val originals = photos.mapNotNull { photo ->
            photo.passes.firstOrNull { it.label == "original" }?.let { it.lines to photo }
        }
        val reading = BagOcrTitles.readRepeatedProductName(originals.map { it.first }) ?: return null
        val photo = originals.first { (lines, _) -> lines.any { it === reading.source } }.second
        return BagFieldCandidate(
            fieldName = reading.field,
            value = reading.value,
            sourceType = BagFieldSourceType.OCR,
            side = photo.side,
            confidenceHint = BagFieldConfidence.MEDIUM,
            supportingText = reading.source.text,
            previewUri = photo.uri,
            previewRect = sourcePhotoEvidenceRect("original", reading.source),
        )
    }

    private fun readLocatedNetWeights(photos: List<ProcessedBagPhoto>): List<BagFieldCandidate> =
        photos.flatMap { photo ->
            photo.passes.flatMap { pass ->
                BagOcrDraftFields.readLocatedNetWeights(pass.lines).map { reading ->
                    BagFieldCandidate(
                        fieldName = reading.field, value = reading.value, sourceType = BagFieldSourceType.OCR,
                        side = photo.side, confidenceHint = BagFieldConfidence.MEDIUM,
                        supportingText = reading.source.text, previewUri = photo.uri,
                        previewRect = sourcePhotoEvidenceRect(pass.label, reading.source),
                    )
                }
            }
        }

    // The title's visual role is inferred from the label. It cannot corroborate any other reading.
    private fun Map<String, BagFieldEvidence>.withFallbackName(fallbackName: BagFieldEvidence?): Map<String, BagFieldEvidence> =
        if (fallbackName != null && "name" !in this) this + ("name" to fallbackName) else this

    private suspend fun buildQrLinkEnrichment(rawUrl: String?): QrLinkEnrichment {
        val safeUrl = SafeQrLinkMetadataExplorer.sanitizePublicWebUrl(rawUrl)
        if (rawUrl != null && safeUrl == null) {
            return QrLinkEnrichment(
                reviewHints = listOf(
                    BagPhotoReviewHint(
                        severity = BagReviewSeverity.INFO,
                        message = "Ignored an unsafe QR link. Only public HTTPS pages are supported.",
                    ),
                ),
            )
        }
        if (safeUrl == null) return QrLinkEnrichment()

        return QrLinkEnrichment(
            safeUrl = safeUrl,
            reviewHints = listOf(
                BagPhotoReviewHint(
                    severity = BagReviewSeverity.INFO,
                    message = "QR link found. Approve exploration to extract coffee details from the website.",
                ),
            ),
        )
    }

    private data class BagCandidateProvenance(
        val sourceType: BagFieldSourceType,
        val confidenceHint: BagFieldConfidence,
        val supportingText: String? = null,
        val side: BagCaptureSide? = null,
        val previewUri: String? = null,
        val previewRect: BagPhotoRect? = null,
    )

    private fun MutableList<BagFieldCandidate>.addDecafCandidate(
        isDecaf: Boolean?,
        provenance: BagCandidateProvenance,
        rawValue: String? = null,
    ) {
        if (isDecaf != true) return
        val cleanRawValue = rawValue?.trim()?.takeIf { it.isNotBlank() } ?: "decaf"
        add(
            BagFieldCandidate(
                fieldName = "isDecaf",
                value = "Decaf",
                rawValue = cleanRawValue,
                canonicalKey = "true",
                sourceType = provenance.sourceType,
                side = provenance.side,
                confidenceHint = provenance.confidenceHint,
                supportingText = provenance.supportingText,
                previewUri = provenance.previewUri,
                previewRect = provenance.previewRect,
            ),
        )
    }

    private fun normalizeMetadataField(
        fieldName: String,
        rawValue: String,
        locale: Locale,
    ): NormalizedCoffeeField? =
        rawValue.takeIf { fieldName in CANONICAL_METADATA_FIELDS }
            ?.let { CoffeeMetadataNormalizer.normalizeField(fieldName, it, locale) }

    private fun inferredConfidence(confidence: BagFieldConfidence): BagFieldConfidence = when (confidence) {
        BagFieldConfidence.HIGH -> BagFieldConfidence.MEDIUM
        BagFieldConfidence.MEDIUM -> BagFieldConfidence.LOW
        BagFieldConfidence.LOW -> BagFieldConfidence.LOW
        BagFieldConfidence.NEEDS_REVIEW -> BagFieldConfidence.NEEDS_REVIEW
    }

    /**
     * Phase 1 — image-quality-aware confidence attenuation for LLM/vision
     * candidates. The provider sets a candidate's confidence purely from the
     * model's self-reported status (`found` -> HIGH). But a confident read off a
     * blurry / glared / under-exposed golden frame is exactly how a vision
     * hallucination (e.g. a roast level guessed from a dark bag) enters
     * consensus at full weight. When the chosen frame is degraded, drop each LLM
     * candidate's confidence one step (mirroring [inferredConfidence]) so a poor
     * photo cannot yield a HIGH-weight value. OCR candidates already get this via
     * [confidenceHintForPass]; this gives the LLM path parity while keeping the
     * provider itself image-quality-agnostic.
     */
    private fun attenuateLlmConfidenceForQuality(
        candidates: List<BagFieldCandidate>,
        quality: BagCaptureQuality?,
    ): List<BagFieldCandidate> {
        if (quality == null || !isDegradedForLlm(quality)) return candidates
        return candidates.map { it.copy(confidenceHint = inferredConfidence(it.confidenceHint)) }
    }

    /** A frame is "degraded" for LLM-trust purposes if it is soft, glared, or poorly exposed. */
    private fun isDegradedForLlm(quality: BagCaptureQuality): Boolean =
        !quality.sharpEnough || !quality.glareOkay || !quality.exposureOkay

    private suspend fun findLocalBagByBarcode(barcode: String?): CoffeeBagEntity? {
        val repository = coffeeBagRepository ?: return null
        val rawBarcode = barcode?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val normalizedBarcode = BarcodeInsights.normalizeBarcode(rawBarcode)

        return when {
            normalizedBarcode != null && normalizedBarcode != rawBarcode -> {
                repository.findByBarcode(normalizedBarcode)
                    ?: repository.findByBarcode(rawBarcode)
            }
            normalizedBarcode != null -> repository.findByBarcode(normalizedBarcode)
            else -> repository.findByBarcode(rawBarcode)
        }
    }

    private suspend fun readPhotoBytesForLlm(uriStr: String): ByteArray? =
        withContext(Dispatchers.IO) {
            val uri = uriStr.toUri()
            val input = if (uri.scheme == "content") {
                appContext?.contentResolver?.openInputStream(uri)
            } else {
                val file = java.io.File(uri.path ?: uriStr)
                file.inputStream()
            } ?: return@withContext null

            input.use { stream -> readBytesCapped(stream, MAX_LLM_PHOTO_BYTES) }
        }

    private fun readBytesCapped(input: InputStream, maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(LLM_READ_BUFFER_SIZE)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                Tracebox.log.warn(
                    BagPhotoExtractorTraceboxTemplates.SKIPPING_LLM_ENRICHMENT_PHOTO_EXCEEDS_MB,
                    argument(maxBytes / (1024 * 1024)),
                )
                return null
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    /**
     * Crop [photo] to its detected label region and re-encode as JPEG bytes for
     * the vision pass. The label region is the padded union of the OCR text
     * blocks ([labelRegionForVision]); cropping removes background/hands and
     * enlarges the text, which the small on-device vision model reads far more
     * reliably than a full frame. Returns null when no region was found or the
     * crop fails, so the caller can fall back to the full image.
     */
    private suspend fun cropLabelJpegBytes(photo: ProcessedBagPhoto): ByteArray? =
        withContext(Dispatchers.IO) {
            val rect = labelRegionForVision(photo) ?: return@withContext null
            val bitmap = decodeBagPhotoBitmap(photo.uri) ?: return@withContext null
            try {
                val cropped = cropBitmapToRect(bitmap, rect) ?: return@withContext null
                ByteArrayOutputStream().use { out ->
                    cropped.compress(Bitmap.CompressFormat.JPEG, VISION_CROP_JPEG_QUALITY, out)
                    if (cropped != bitmap) cropped.recycle()
                    bitmap.recycle()
                    out.toByteArray()
                }
            } catch (e: Exception) {
                Tracebox.log.error(e, BagPhotoExtractorTraceboxTemplates.FAILED_TO_CROP_LABEL_FOR_VISION_PASS)
                bitmap.recycle()
                null
            }
        }

    private fun labelRegionForVision(photo: ProcessedBagPhoto): BagPhotoRect? {
        val blocks = photo.passes.firstOrNull { it.label == "original" }?.blocks
            ?: photo.passes.firstOrNull()?.blocks
            ?: return null
        val region = BagThumbnailFocus.labelRegion(blocks.mapNotNull { it.normalizedBounds() })
            ?: return null
        return BagThumbnailFocus.paddedRegion(region, VISION_CROP_EXPANSION)
    }

    private fun cropBitmapToRect(bitmap: Bitmap, rect: BagPhotoRect): Bitmap? {
        val left = (rect.leftFraction * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val top = (rect.topFraction * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val right = (rect.rightFraction * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
        val bottom = (rect.bottomFraction * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) return null
        return Bitmap.createBitmap(bitmap, left, top, width, height)
    }

    private fun buildNameShortlist(
        photos: List<ProcessedBagPhoto>,
        grounding: BagLabelGrounding,
    ): List<ScanNameOption> {
        val corroboratedBrands = corroboratedBrandKeys(photos.flatMap { photo ->
            photo.passes.map { it.lines }
        })
        val readings = photos.flatMap { photo ->
            photo.passes.flatMapIndexed { passIndex, pass ->
                readNameShortlist(pass.lines, corroboratedBrands).mapIndexedNotNull { rank, reading ->
                    val rect = reading.source.normalizedBounds(paddingFraction = 0f) ?: return@mapIndexedNotNull null
                    val evidence = BagFieldCandidate(
                        "name", reading.value, sourceType = BagFieldSourceType.OCR,
                        supportingText = reading.source.text, previewUri = photo.uri,
                        previewRect = rect.takeIf { pass.label == "original" },
                        side = photo.side,
                    )
                    NameOptionReading(evidence, rect, passIndex, rank).takeIf { grounding.acceptsShortlistEvidence(evidence) }
                }
            }
        }
        if (readings.isEmpty()) return emptyList()
        val exactLinesByPhoto = photos.associate { photo ->
            val literalLines = photo.passes.asSequence().flatMap { it.lines.asSequence() }
                .filter { it.normalizedBounds(paddingFraction = 0f) != null }
                .map { shortlistTitleKey(it.text) }.toSet()
            photo.uri to literalLines
        }
        return rankNameOptions(readings, exactLinesByPhoto)
    }

    private suspend fun recordNameShortlist(shortlist: List<ScanNameOption>) {
        val context = currentCoroutineContext()[ScanDiagnosticContext] ?: return
        val decision = if (shortlist.isNotEmpty()) ScanFieldDecision.CANDIDATE else ScanFieldDecision.MISSING
        ScanPipelineDiagnostics.recordField(
            ScanFieldDiagnostic(context, ScanFieldCheckpoint.NAME_SHORTLIST, BagDraftField.NAME, decision,
                source = BagFieldSourceType.OCR, count = shortlist.size),
        )
        val corroborated = shortlist.count { it.option.photoCount > 1 }
        if (corroborated > 0) {
            ScanPipelineDiagnostics.recordField(
                ScanFieldDiagnostic(context, ScanFieldCheckpoint.NAME_SHORTLIST_CORROBORATION, BagDraftField.NAME,
                    ScanFieldDecision.CANDIDATE, source = BagFieldSourceType.OCR, count = corroborated),
            )
        }
    }

    private suspend fun tryLlmEnrichment(
        photoUriList: List<String>,
        processedPhotos: List<ProcessedBagPhoto>,
        allCandidates: List<BagFieldCandidate>,
        combinedOcrText: String,
        knownFieldValues: KnownFieldValues,
        nameShortlist: List<LlmNameOption>,
        translationInput: String?,
    ): LlmEnrichmentOutcome {
        if (!llmProvider.isAvailable()) {
            return unavailableModelStep(ScanStep.MODEL_TEXT)
        }

        val fieldsNeeded = BAG_PHOTO_FIELD_NAMES.toSet()
        val existingFields = BagFieldContextMapper.buildExistingFieldsContext(allCandidates)
        val bestPhotoUri = processedPhotos.maxByOrNull { it.quality.blurScore }?.uri
            ?: photoUriList.firstOrNull()
        val photoBytes = bestPhotoUri?.let { uri ->
            try {
                readPhotoBytesForLlm(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Tracebox.log.error(e, BagPhotoExtractorTraceboxTemplates.FAILED_TO_READ_PHOTO_BYTES_FOR_LLM)
                null
            }
        } ?: return missingModelInput(ScanStep.MODEL_TEXT)

        return tryLlmEnrichment(
            photoBytes = photoBytes,
            existingFields = existingFields,
            fieldsNeeded = fieldsNeeded,
            rawOcrText = combinedOcrText.takeIf { it.isNotBlank() },
            knownFieldValues = knownFieldValues,
            nameShortlist = nameShortlist,
            translationInput = translationInput,
        )
    }

    @VisibleForTesting
    internal suspend fun tryLlmEnrichment(
        photoBytes: ByteArray,
        existingFields: Map<String, FieldContext>,
        fieldsNeeded: Set<String>,
        rawOcrText: String?,
        knownFieldValues: KnownFieldValues?,
        nameShortlist: List<LlmNameOption> = emptyList(),
        translationInput: String? = rawOcrText,
    ): LlmEnrichmentOutcome {
        if (!llmProvider.isAvailable()) {
            return unavailableModelStep(ScanStep.MODEL_TEXT)
        }

        val imageHash = LlmCacheKey.compute(
            imageBytes = photoBytes,
            fieldsNeeded = fieldsNeeded,
            rawOcrText = rawOcrText,
            existingFields = existingFields,
            knownFieldValues = knownFieldValues,
            passInputs = Json.encodeToString(translationInput to nameShortlist),
        )
        llmCache.get(imageHash)?.let { cached ->
            recordScanStepOutcome(ScanStep.MODEL_TEXT, ScanStepOutcome.CACHE_HIT)
            return LlmEnrichmentOutcome(
                candidates = cached.fieldCandidates,
                status = LlmEnrichmentStatus.SUCCEEDED,
            )
        }

        if (translationInput.isNullOrBlank() && !rawOcrText.isNullOrBlank()) {
            recordScanStepOutcome(ScanStep.MODEL_TRANSLATION, ScanStepOutcome.SKIPPED, ScanStepReason.NOT_NEEDED)
        }
        val request = LlmExtractionRequest(
            imageBytes = photoBytes,
            existingFields = existingFields,
            fieldsNeeded = fieldsNeeded,
            rawOcrText = rawOcrText,
            knownFieldValues = knownFieldValues,
            nameShortlist = nameShortlist,
            translationInput = translationInput,
        )
        val result = runLlmExtractionWithRetry(request)

        return when (result) {
            is LlmExtractionResult.Success -> {
                llmCache.put(imageHash, result)
                LlmEnrichmentOutcome(
                    candidates = result.fieldCandidates,
                    status = LlmEnrichmentStatus.SUCCEEDED,
                )
            }
            is LlmExtractionResult.Unavailable -> {
                Tracebox.log.warn(BagPhotoExtractorTraceboxTemplates.LLM_ENRICHMENT_UNAVAILABLE, argument(result.reason))
                unavailableEnrichmentOutcome(result.capability)
            }
            is LlmExtractionResult.Failed -> {
                Tracebox.log.warn(BagPhotoExtractorTraceboxTemplates.LLM_ENRICHMENT_FAILED, argument(result.error))
                LlmEnrichmentOutcome(status = result.scanFailureStatus())
            }
        }
    }

    /**
     * Runs the LLM extraction and silently auto-retries transient (retryable)
     * failures — such as one-off inference errors — up to [LLM_MAX_ATTEMPTS]
     * times with a short backoff. The user only ever sees the final outcome,
     * never the in-between failures. A timeout, non-retryable failure, or
     * success returns immediately; cancellation always propagates.
     */
    @VisibleForTesting
    internal suspend fun runLlmExtractionWithRetry(
        request: LlmExtractionRequest,
    ): LlmExtractionResult {
        var attempt = 1
        while (true) {
            val result = runLlmCall(ScanStep.MODEL_TEXT, "Text enrichment", BAG_PHOTO_TEXT_ATTEMPT_MS, attempt, retryable = true) {
                llmProvider.extractBagFields(request)
            }

            if (result !is LlmExtractionResult.Failed) return result
            if (result.timedOut || !result.retryable || attempt >= LLM_MAX_ATTEMPTS) {
                return result
            }
            Tracebox.log.warn(
                BagPhotoExtractorTraceboxTemplates.LLM_ENRICHMENT_ATTEMPT_FAILED_RETRYABLE_AUTO_RETRYING,
                argument(attempt),
                argument(result.error),
            )
            val retryDelayMs = result.retryAfterMs
                ?.coerceIn(0L, MAX_RETRY_HINT_MS)
                ?: (LLM_RETRY_BACKOFF_MS * attempt)
            delay(retryDelayMs)
            attempt++
        }
    }

    private suspend fun runLlmCall(
        step: ScanStep,
        stage: String,
        timeoutMs: Long,
        attempt: Int = 1,
        retryable: Boolean = false,
        block: suspend () -> LlmExtractionResult,
    ): LlmExtractionResult = observeScanStep(step, attempt = attempt, budgetMs = timeoutMs, describe = ::modelStepResult) {
        try {
            val result = withTimeoutOrNull(timeoutMs) { MindlayerLlmCallGate.withPermit { block() } }
            currentCoroutineContext().ensureActive()
            result ?: LlmExtractionResult.Failed("$stage timed out", retryable = retryable, timedOut = true)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            LlmExtractionResult.Failed("$stage failed: ${error.message}", retryable = retryable)
        }
    }

    private fun modelStepResult(result: LlmExtractionResult): ScanStepResult = when (result) {
        is LlmExtractionResult.Success -> ScanStepResult(
            if (result.fieldCandidates.isEmpty()) ScanStepOutcome.EMPTY else ScanStepOutcome.OK,
        )
        is LlmExtractionResult.Unavailable -> ScanStepResult(ScanStepOutcome.UNAVAILABLE, reason = ScanStepReason.CAPABILITY_UNAVAILABLE)
        is LlmExtractionResult.Failed -> ScanStepResult(if (result.timedOut) ScanStepOutcome.TIMED_OUT else ScanStepOutcome.ERROR)
    }

    private fun LlmExtractionResult.Failed.scanFailureStatus(): LlmEnrichmentStatus =
        if (timedOut) LlmEnrichmentStatus.TIMED_OUT else LlmEnrichmentStatus.FAILED

    /**
     * Runs text extraction and optional vision, reconciliation and refinement.
     * Publishes each usable partial and keeps the text-pass status unless a
     * later stage needs the user's attention.
     */
    private suspend fun runLlmEnrichmentStages(
        photoUriList: List<String>,
        processedPhotos: List<ProcessedBagPhoto>,
        combinedOcrText: String,
        grounding: BagLabelGrounding,
        enrichmentTitle: BagFieldCandidate?,
        reporter: ScanProgressReporter,
        allCandidates: MutableList<BagFieldCandidate>,
        onStageResult: (LlmEnrichmentStatus) -> Unit,
    ): LlmEnrichmentOutcome {
        // Phase 1 — the golden frame (sharpest) drives every LLM/vision pass;
        // its capture quality gates how much we trust the model's confident
        // reads (a value read off a blurry/glared/dark frame must not enter
        // consensus at HIGH weight).
        val goldenQuality = processedPhotos.maxByOrNull { it.quality.blurScore }?.quality

        enrichmentTitle?.let(allCandidates::add)
        grounding.printedWeight?.takeUnless { allCandidates.any { it.fieldName == "weight" } }?.let(allCandidates::add)
        reporter.report(ScanStage.LLM_EXTRACT)
        val shortlist = if (llmProvider.isAvailable() && allCandidates.none { it.fieldName == "name" }) {
            observeScanStep(ScanStep.NAME_SHORTLIST_BUILD, describe = { options: List<ScanNameOption> ->
                ScanStepResult(if (options.isEmpty()) ScanStepOutcome.EMPTY else ScanStepOutcome.OK)
            }) { buildNameShortlist(processedPhotos, grounding) }.also { recordNameShortlist(it) }
        } else {
            emptyList()
        }
        val llmOutcome = tryLlmEnrichment(
            photoUriList = photoUriList,
            processedPhotos = processedPhotos,
            allCandidates = allCandidates.toList(),
            combinedOcrText = combinedOcrText,
            knownFieldValues = currentKnownValues,
            nameShortlist = shortlist.map { it.option },
            translationInput = grounding.translationInput(),
        )
        val groundedText = observeGrounding(
            ScanFieldCheckpoint.TEXT_GROUNDING, llmOutcome.candidates, BAG_PHOTO_FIELD_NAMES,
            hasResponse = llmOutcome.status == LlmEnrichmentStatus.SUCCEEDED,
        ) { observer ->
            grounding.textCandidates(llmOutcome.candidates, shortlist.associate { it.option.id to it.evidence }, observer)
        }
        val textCandidates = attenuateLlmConfidenceForQuality(groundedText, goldenQuality)
        allCandidates += textCandidates
        onStageResult(llmOutcome.status)
        if (llmOutcome.requiresUserAction) return llmOutcome

        reporter.report(ScanStage.VISION)
        val visionOutcome = runVisionEnrichmentIfNeeded(
            processedPhotos = processedPhotos,
            existingCandidates = allCandidates.toList(),
            grounding = grounding,
        )
        val visionCandidates = attenuateLlmConfidenceForQuality(
            visionOutcome.candidates,
            goldenQuality,
        )
        if (visionCandidates.any(grounding::isGroundedRoastMark)) {
            allCandidates.removeAll { it.fieldName == "roastLevel" && BagLabelGrounding.isRoastStyle(it.value) }
        }
        allCandidates += visionCandidates
        if (publishBlockingOutcome(visionOutcome, onStageResult)) return visionOutcome
        onStageResult(llmOutcome.status)

        reporter.report(ScanStage.COMBINING)
        val combineOutcome = runCombineEnrichmentOutcomeIfNeeded(
            textPassCandidates = textCandidates,
            visionPassCandidates = visionCandidates,
            allCandidates = allCandidates.toList(),
            knownFieldValues = currentKnownValues,
            combinedOcrText = combinedOcrText,
        )
        val reconciledFields = combineOutcome.candidates.map { it.fieldName }.toSet()
        allCandidates.removeAll { it.sourceType == BagFieldSourceType.LLM && it.fieldName in reconciledFields }
        allCandidates += combineOutcome.candidates
        if (publishBlockingOutcome(combineOutcome, onStageResult)) return combineOutcome
        onStageResult(llmOutcome.status)
        // Post-translation refinement: offer the LLM close vocabulary candidates
        // for the now-English concept fields and let it keep or canonicalize.
        val refineOutcome = applyRefineEnrichmentIfNeeded(
            allCandidates = allCandidates,
            combinedOcrText = combinedOcrText,
        )
        return if (publishBlockingOutcome(refineOutcome, onStageResult)) {
            refineOutcome
        } else {
            onStageResult(llmOutcome.status)
            llmOutcome
        }
    }

    private suspend fun runVisionEnrichmentIfNeeded(
        processedPhotos: List<ProcessedBagPhoto>,
        existingCandidates: List<BagFieldCandidate>,
        grounding: BagLabelGrounding,
    ): LlmEnrichmentOutcome {
        if (!llmProvider.supportsVision()) return skippedModelStep(ScanStep.MODEL_VISION, ScanStepReason.CAPABILITY_UNAVAILABLE)
        if (!llmProvider.isAvailable()) return unavailableModelStep(ScanStep.MODEL_VISION)
        val preVisionEvidence = resolveBagPhotoFieldEvidence(existingCandidates)
        val conflicts = BagVisionPlanner.conflictingPrintedFields(preVisionEvidence, existingCandidates)
        val (bestPhoto, visionFields) = processedPhotos.mapNotNull { photo ->
            val fields = BagVisionPlanner.selectVisionFields(
                preVisionEvidence, grounding.fieldsWithVisionEvidence(photo.uri), conflicts,
                markedRoastScale = grounding.canReadMarkedRoastScale(photo.uri),
            )
            fields.takeIf { it.isNotEmpty() }?.let { photo to it }
        }.maxWithOrNull(compareBy<Pair<ProcessedBagPhoto, Set<String>>> {
            "roastLevel" in it.second && grounding.canReadMarkedRoastScale(it.first.uri)
        }.thenBy { it.first.quality.blurScore }) ?: return skippedModelStep(ScanStep.MODEL_VISION)

        val visionOutcome = tryVisionLlmEnrichment(
            bestPhoto = bestPhoto,
            existingCandidates = existingCandidates,
            fieldsNeeded = visionFields,
            knownFieldValues = currentKnownValues,
            grounding = grounding,
        )
        val kept = BagVisionPlanner.filterVisionCandidates(
            visionOutcome.candidates, preVisionEvidence, conflicts, grounding::isGroundedRoastMark,
        )
        recordFieldFiltering(ScanFieldCheckpoint.VISION_GROUNDING, visionOutcome.candidates, kept, ScanFieldReason.LOWER_PRIORITY,
            reportKept = false)
        return visionOutcome.copy(candidates = kept)
    }

    /**
     * Final reconciliation pass. Feeds ONLY the structured outputs of the prior
     * LLM stages — the text pass ([textPassCandidates]) and vision pass
     * ([visionPassCandidates]) — to the combine model along with source OCR.
     * It selects between conflicting reads. Identity, roast, dates and decaf stay with
     * their originating reads so reconciliation cannot manufacture evidence.
     *
     * Skips fields already pinned by an authoritative source (barcode / QR /
     * local-match / consensus) so it never overrides trusted data, and runs at
     * all only when BOTH passes produced something to reconcile.
     */
    @VisibleForTesting
    internal suspend fun runCombineEnrichmentIfNeeded(
        textPassCandidates: List<BagFieldCandidate>,
        visionPassCandidates: List<BagFieldCandidate>,
        allCandidates: List<BagFieldCandidate>,
        knownFieldValues: KnownFieldValues,
        combinedOcrText: String? = null,
    ): List<BagFieldCandidate> = runCombineEnrichmentOutcomeIfNeeded(
        textPassCandidates,
        visionPassCandidates,
        allCandidates,
        knownFieldValues,
        combinedOcrText,
    ).candidates

    @VisibleForTesting
    internal suspend fun runCombineEnrichmentOutcomeIfNeeded(
        textPassCandidates: List<BagFieldCandidate>,
        visionPassCandidates: List<BagFieldCandidate>,
        allCandidates: List<BagFieldCandidate>,
        knownFieldValues: KnownFieldValues,
        combinedOcrText: String? = null,
    ): LlmEnrichmentOutcome {
        if (!llmProvider.supportsCombine()) return skippedModelStep(ScanStep.MODEL_COMBINE, ScanStepReason.CAPABILITY_UNAVAILABLE)
        if (!llmProvider.isAvailable()) return unavailableModelStep(ScanStep.MODEL_COMBINE)

        val textPassFields = bestValuesByField(textPassCandidates)
        val visionPassFields = bestValuesByField(visionPassCandidates)
        if (textPassFields.isEmpty() || visionPassFields.isEmpty()) return skippedModelStep(ScanStep.MODEL_COMBINE)

        val settled = resolveBagPhotoFieldEvidence(allCandidates)
        val fieldsNeeded = (textPassFields.keys intersect visionPassFields.keys)
            .filter { field -> textPassFields[field] != visionPassFields[field] }
            .filterNot { it in BagLabelGrounding.PASS_SENSITIVE_FIELDS || BagVisionPlanner.isAuthoritativelySettled(settled[it]) }
            .toSet()
        if (fieldsNeeded.isEmpty()) return skippedModelStep(ScanStep.MODEL_COMBINE)

        val request = LlmCombineRequest(
            fieldsNeeded = fieldsNeeded,
            textPassFields = textPassFields.filterKeys { it in fieldsNeeded },
            visionPassFields = visionPassFields.filterKeys { it in fieldsNeeded },
            knownFieldValues = knownFieldValues,
            rawOcrText = combinedOcrText,
        )
        val outcome = tryCombineEnrichment(request)
        val sourceCandidates = textPassCandidates + visionPassCandidates
        val chosen = outcome.candidates.mapNotNull { candidate ->
            if (candidate.fieldName !in fieldsNeeded) return@mapNotNull null
            sourceCandidates.firstOrNull {
                it.fieldName == candidate.fieldName && it.value == candidate.value
            }
        }
        recordFieldFiltering(ScanFieldCheckpoint.COMBINE, outcome.candidates, chosen, ScanFieldReason.UNSUPPORTED_EVIDENCE)
        return outcome.copy(candidates = chosen)
    }

    private suspend fun tryCombineEnrichment(request: LlmCombineRequest): LlmEnrichmentOutcome {
        val cacheKey = LlmCacheKey.compute(
            imageBytes = ByteArray(0),
            fieldsNeeded = request.fieldsNeeded,
            rawOcrText = request.rawOcrText,
            existingFields = emptyMap(),
            mode = "combine",
            knownFieldValues = request.knownFieldValues,
            passInputs = Json.encodeToString<List<Map<String, String>>>(
                listOf(request.textPassFields.toSortedMap(), request.visionPassFields.toSortedMap()),
            ),
        )
        llmCache.get(cacheKey)?.let {
            recordScanStepOutcome(ScanStep.MODEL_COMBINE, ScanStepOutcome.CACHE_HIT)
            return LlmEnrichmentOutcome(it.fieldCandidates, LlmEnrichmentStatus.SUCCEEDED)
        }

        val result = runLlmCall(ScanStep.MODEL_COMBINE, "Combine enrichment", BAG_PHOTO_RECONCILIATION_TIMEOUT_MS) {
            llmProvider.combineBagFields(request)
        }

        return when (result) {
            is LlmExtractionResult.Success -> {
                llmCache.put(cacheKey, result)
                LlmEnrichmentOutcome(result.fieldCandidates, LlmEnrichmentStatus.SUCCEEDED)
            }
            is LlmExtractionResult.Unavailable -> {
                Tracebox.log.warn(BagPhotoExtractorTraceboxTemplates.COMBINE_ENRICHMENT_UNAVAILABLE, argument(result.reason))
                unavailableEnrichmentOutcome(result.capability)
            }
            is LlmExtractionResult.Failed -> {
                Tracebox.log.warn(BagPhotoExtractorTraceboxTemplates.COMBINE_ENRICHMENT_FAILED, argument(result.error))
                LlmEnrichmentOutcome(status = result.scanFailureStatus())
            }
        }
    }

    /**
     * Collapse a source's candidates to one best value per field — the highest
     * confidence value wins (the LLM passes emit at most one per field, but this
     * stays robust). Empty values are dropped.
     */
    private fun bestValuesByField(candidates: List<BagFieldCandidate>): Map<String, String> =
        candidates
            .filter { it.value.isNotBlank() }
            .groupBy { it.fieldName }
            .mapValues { (_, group) ->
                group.minByOrNull { confidenceRank(it.confidenceHint) }?.value.orEmpty()
            }
            .filterValues { it.isNotBlank() }

    private fun confidenceRank(confidence: BagFieldConfidence): Int = when (confidence) {
        BagFieldConfidence.HIGH -> 0
        BagFieldConfidence.MEDIUM -> 1
        BagFieldConfidence.LOW -> 2
        BagFieldConfidence.NEEDS_REVIEW -> 3
    }

    /**
     * Post-translation refinement pass. For each already-English concept field,
     * fuzzy-matches the current best value against the curated vocabulary and, if
     * there are meaningfully different close candidates, asks the LLM to keep its
     * value or adopt a cleaner canonical form. Skips fields already pinned by an
     * authoritative source, and runs only when the provider supports refine, the
     * vocabulary is loaded, and there is something to suggest.
     */
    @VisibleForTesting
    internal suspend fun runRefineEnrichmentIfNeeded(
        allCandidates: List<BagFieldCandidate>,
        combinedOcrText: String? = null,
    ): List<BagFieldCandidate> = runRefineEnrichmentOutcomeIfNeeded(allCandidates, combinedOcrText).candidates

    /** A confident canonicalization replaces earlier model readings rather than voting against them. */
    @VisibleForTesting
    internal suspend fun applyRefineEnrichmentIfNeeded(
        allCandidates: MutableList<BagFieldCandidate>,
        combinedOcrText: String? = null,
    ): LlmEnrichmentOutcome {
        val outcome = runRefineEnrichmentOutcomeIfNeeded(allCandidates, combinedOcrText)
        val previousEvidence = resolveBagPhotoFieldEvidence(allCandidates)
        val accepted = outcome.candidates.mapNotNull { candidate ->
            if (candidate.confidenceHint !in setOf(BagFieldConfidence.HIGH, BagFieldConfidence.MEDIUM)) return@mapNotNull null
            val source = previousEvidence[candidate.fieldName]?.takeIf { evidence ->
                !evidence.supportingText.isNullOrBlank() &&
                    sameCanonicalFieldValue(candidate.fieldName, candidate.value, evidence.value)
            } ?: return@mapNotNull null
            candidate.copy(
                supportingText = source.supportingText,
                previewUri = source.previewUri,
                previewRect = source.previewRect,
                side = source.side,
            )
        }
        val refinedFields = accepted.map { it.fieldName }.toSet()
        recordFieldFiltering(ScanFieldCheckpoint.REFINE, outcome.candidates, accepted, ScanFieldReason.FAILED_GROUNDING)
        allCandidates.removeAll { it.sourceType == BagFieldSourceType.LLM && it.fieldName in refinedFields }
        allCandidates += accepted
        return outcome.copy(candidates = accepted)
    }

    private fun sameCanonicalFieldValue(field: String, value: String, previous: String): Boolean {
        val before = CoffeeMetadataNormalizer.exactCanonicalKey(field, previous)
        return value == previous || before != null && before == CoffeeMetadataNormalizer.exactCanonicalKey(field, value)
    }

    @VisibleForTesting
    internal suspend fun runRefineEnrichmentOutcomeIfNeeded(
        allCandidates: List<BagFieldCandidate>,
        combinedOcrText: String? = null,
    ): LlmEnrichmentOutcome {
        if (!llmProvider.supportsRefine()) return skippedModelStep(ScanStep.MODEL_REFINE, ScanStepReason.CAPABILITY_UNAVAILABLE)
        if (!llmProvider.isAvailable()) return unavailableModelStep(ScanStep.MODEL_REFINE)
        val vocabulary = vocabularyProvider() ?: return skippedModelStep(ScanStep.MODEL_REFINE, ScanStepReason.MISSING_INPUT)

        val settled = resolveBagPhotoFieldEvidence(allCandidates)
        // Repeated model readings are not an independent authority. Preserve real
        // lookup/OCR consensus while allowing model-only consensus to be refined.
        val nonModelEvidence = resolveBagPhotoFieldEvidence(allCandidates.filter { it.sourceType != BagFieldSourceType.LLM })
        val currentFields = LinkedHashMap<String, String>()
        val suggestionsByField = LinkedHashMap<String, List<String>>()
        REFINE_FIELDS.forEach { field ->
            val evidence = settled[field]?.takeIf { !it.supportingText.isNullOrBlank() } ?: return@forEach
            refineSuggestionsForField(field, evidence.value, nonModelEvidence[field], vocabulary)
                ?.let { (value, suggestions) ->
                    currentFields[field] = value
                    suggestionsByField[field] = suggestions
                }
        }
        if (suggestionsByField.isEmpty()) return skippedModelStep(ScanStep.MODEL_REFINE)

        val request = LlmRefineRequest(
            fieldsNeeded = suggestionsByField.keys,
            currentFields = currentFields,
            suggestionsByField = suggestionsByField,
            rawOcrText = combinedOcrText,
        )
        val outcome = tryRefineEnrichment(request)
        val allowed = outcome.candidates.filter { candidate ->
            candidate.fieldName in request.fieldsNeeded &&
                (candidate.value == currentFields[candidate.fieldName] ||
                    suggestionsByField[candidate.fieldName].orEmpty().any { it == candidate.value })
        }
        recordFieldFiltering(ScanFieldCheckpoint.REFINE, outcome.candidates, allowed, ScanFieldReason.INVALID_OR_AMBIGUOUS,
            reportKept = false)
        return outcome.copy(candidates = allowed)
    }

    /**
     * Close vocabulary candidates for one field, or null when the field is
     * authoritatively settled, has no value, isn't a vocabulary-backed field, or
     * has no meaningfully different suggestion.
     */
    private fun refineSuggestionsForField(
        field: String,
        currentValue: String?,
        evidence: BagFieldEvidence?,
        vocabulary: CoffeeFilterVocabulary,
    ): Pair<String, List<String>>? {
        if (BagVisionPlanner.isAuthoritativelySettled(evidence)) return null
        val value = currentValue?.takeIf { it.isNotBlank() } ?: return null
        val entries = vocabularyEntriesForField(field, vocabulary) ?: return null
        val suggestions = value.split(',')
            .map(String::trim)
            .filter(String::isNotBlank)
            .flatMap { CoffeeVocabularyMatcher.suggest(it, entries, MAX_REFINE_SUGGESTIONS) }
            .distinct()
            .filterNot { it.equals(value, ignoreCase = true) }
            .filter { sameCanonicalFieldValue(field, it, value) }
            .take(MAX_REFINE_SUGGESTIONS)
        return if (suggestions.isNotEmpty()) value to suggestions else null
    }

    private suspend fun tryRefineEnrichment(request: LlmRefineRequest): LlmEnrichmentOutcome {
        val cacheKey = LlmCacheKey.compute(
            imageBytes = ByteArray(0),
            fieldsNeeded = request.fieldsNeeded,
            rawOcrText = request.rawOcrText,
            existingFields = emptyMap(),
            mode = "refine",
            passInputs = Json.encodeToString<List<Map<String, List<String>>>>(
                listOf(
                    request.currentFields.mapValues { listOf(it.value) }.toSortedMap(),
                    request.suggestionsByField.toSortedMap(),
                ),
            ),
        )
        llmCache.get(cacheKey)?.let {
            recordScanStepOutcome(ScanStep.MODEL_REFINE, ScanStepOutcome.CACHE_HIT)
            return LlmEnrichmentOutcome(it.fieldCandidates, LlmEnrichmentStatus.SUCCEEDED)
        }

        val result = runLlmCall(ScanStep.MODEL_REFINE, "Refine enrichment", BAG_PHOTO_RECONCILIATION_TIMEOUT_MS) {
            llmProvider.refineBagFields(request)
        }

        return when (result) {
            is LlmExtractionResult.Success -> {
                llmCache.put(cacheKey, result)
                LlmEnrichmentOutcome(result.fieldCandidates, LlmEnrichmentStatus.SUCCEEDED)
            }
            is LlmExtractionResult.Unavailable -> {
                Tracebox.log.warn(BagPhotoExtractorTraceboxTemplates.REFINE_ENRICHMENT_UNAVAILABLE, argument(result.reason))
                unavailableEnrichmentOutcome(result.capability)
            }
            is LlmExtractionResult.Failed -> {
                Tracebox.log.warn(BagPhotoExtractorTraceboxTemplates.REFINE_ENRICHMENT_FAILED, argument(result.error))
                LlmEnrichmentOutcome(status = result.scanFailureStatus())
            }
        }
    }

    private fun vocabularyEntriesForField(
        field: String,
        vocabulary: CoffeeFilterVocabulary,
    ): List<com.adsamcik.starlitcoffee.util.CoffeeVocabularyEntry>? = when (field) {
        "origin" -> vocabulary.origins
        "region" -> vocabulary.regions
        "variety" -> vocabulary.varieties
        "processType" -> vocabulary.processTypes
        "roastLevel" -> vocabulary.roastLevels
        else -> null
    }

    private suspend fun tryVisionLlmEnrichment(
        bestPhoto: ProcessedBagPhoto,
        existingCandidates: List<BagFieldCandidate>,
        fieldsNeeded: Set<String>,
        knownFieldValues: KnownFieldValues,
        grounding: BagLabelGrounding,
    ): LlmEnrichmentOutcome {
        val existingFields = BagFieldContextMapper.buildExistingFieldsContext(existingCandidates)
        val photoBytes = try {
            // Prefer the cropped label region — it removes background/hands and
            // enlarges the text for the on-device vision model. Fall back to the
            // full frame when no usable label region was detected.
            observeScanStep(ScanStep.VISION_CROP, ScanPhotoScope(bestPhoto.ordinal), describe = { crop: ByteArray? ->
                if (crop == null) ScanStepResult(ScanStepOutcome.EMPTY, reason = ScanStepReason.NO_MATCH)
                else ScanStepResult(ScanStepOutcome.OK)
            }) { cropLabelJpegBytes(bestPhoto) } ?: readPhotoBytesForLlm(bestPhoto.uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Tracebox.log.error(e, BagPhotoExtractorTraceboxTemplates.FAILED_TO_READ_PHOTO_BYTES_FOR_VISION)
            null
        } ?: return missingModelInput(ScanStep.MODEL_VISION)

        val outcome = tryVisionLlmEnrichment(photoBytes, existingFields, fieldsNeeded, knownFieldValues)
        val grounded = observeGrounding(
            ScanFieldCheckpoint.VISION_GROUNDING, outcome.candidates, fieldsNeeded,
            hasResponse = outcome.status == LlmEnrichmentStatus.SUCCEEDED,
        ) { observer -> grounding.visionCandidates(outcome.candidates, bestPhoto.uri, observer) }
        return outcome.copy(candidates = grounded)
    }

    @VisibleForTesting
    internal suspend fun tryVisionLlmEnrichment(
        photoBytes: ByteArray,
        existingFields: Map<String, FieldContext>,
        fieldsNeeded: Set<String>,
        knownFieldValues: KnownFieldValues,
    ): LlmEnrichmentOutcome {
        val cacheKey = LlmCacheKey.compute(
            imageBytes = photoBytes,
            fieldsNeeded = fieldsNeeded,
            rawOcrText = null,
            existingFields = existingFields,
            mode = "vision",
            knownFieldValues = knownFieldValues,
        )
        llmCache.get(cacheKey)?.let { cached ->
            recordScanStepOutcome(ScanStep.MODEL_VISION, ScanStepOutcome.CACHE_HIT)
            return LlmEnrichmentOutcome(
                candidates = cached.fieldCandidates,
                status = LlmEnrichmentStatus.SUCCEEDED,
            )
        }

        val request = LlmExtractionRequest(
            imageBytes = photoBytes,
            existingFields = existingFields,
            fieldsNeeded = fieldsNeeded,
            rawOcrText = null,
            knownFieldValues = knownFieldValues,
        )
        val result = runLlmCall(ScanStep.MODEL_VISION, "Vision enrichment", BAG_PHOTO_VISION_TIMEOUT_MS) {
            llmProvider.extractBagFieldsWithVision(request)
        }

        return when (result) {
            is LlmExtractionResult.Success -> {
                llmCache.put(cacheKey, result)
                LlmEnrichmentOutcome(
                    candidates = result.fieldCandidates,
                    status = LlmEnrichmentStatus.SUCCEEDED,
                )
            }
            is LlmExtractionResult.Unavailable -> {
                Tracebox.log.warn(BagPhotoExtractorTraceboxTemplates.VISION_ENRICHMENT_UNAVAILABLE, argument(result.reason))
                unavailableEnrichmentOutcome(result.capability)
            }
            is LlmExtractionResult.Failed -> {
                Tracebox.log.warn(BagPhotoExtractorTraceboxTemplates.VISION_ENRICHMENT_FAILED, argument(result.error))
                LlmEnrichmentOutcome(status = result.scanFailureStatus())
            }
        }
    }

    private fun confidenceHintForPass(
        quality: BagCaptureQuality,
        blockCount: Int,
    ): BagFieldConfidence = when {
        quality.readyForCapture && blockCount >= 2 -> BagFieldConfidence.MEDIUM
        quality.textDetected -> BagFieldConfidence.LOW
        else -> BagFieldConfidence.NEEDS_REVIEW
    }

    private suspend fun recognizePass(bitmap: Bitmap, ordinal: Int, pass: ScanOcrPass): RecognizedText? =
        withContext(ScanPhotoScope(ordinal, pass)) {
            observeScanStep(ScanStep.OCR_PASS, describe = { result: RecognizedText? ->
                if (ocrService == null) ScanStepResult(ScanStepOutcome.UNAVAILABLE, reason = ScanStepReason.CAPABILITY_UNAVAILABLE)
                else result.ocrStepResult()
            }) { ocrService?.recognize(bitmap) }
        }

    private fun combineOcrTextBySide(photos: List<ProcessedBagPhoto>): String =
        BagOcrTextMerger.combineBySide(photos.map { it.side to it.fullText })

    private suspend fun scanBarcodes(
        scanner: BarcodeScanner,
        bitmap: Bitmap,
    ): List<Barcode>? = suspendCancellableCoroutine { cont ->
        scanner.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { codes -> cont.resume(codes) }
            .addOnFailureListener { cont.resume(null) }
    }

    private data class ProcessedBagPhoto(
        val uri: String,
        val ordinal: Int,
        val side: BagCaptureSide,
        val quality: BagCaptureQuality,
        val passes: List<ScanPass>,
        val fullText: String,
        val detectedBarcode: String?,
        val detectedQrUrl: String?,
    )

    private data class InitialOcrContext(
        val photoAnalyses: List<BagPhotoAnalysis>,
        val combinedOcrText: String,
        val allCandidates: MutableList<BagFieldCandidate>,
        val fallbackName: BagFieldEvidence?,
        val detectedBarcode: String?,
        val detectedQrUrl: String?,
    )

    private data class QrLinkEnrichment(
        val safeUrl: String? = null,
        val candidates: List<BagFieldCandidate> = emptyList(),
        val reviewHints: List<BagPhotoReviewHint> = emptyList(),
    )

    private fun publishBlockingOutcome(
        outcome: LlmEnrichmentOutcome,
        onStageResult: (LlmEnrichmentStatus) -> Unit,
    ): Boolean {
        if (!outcome.requiresUserAction) return false
        onStageResult(outcome.status)
        return true
    }

    private fun unavailableEnrichmentOutcome(capability: RecognitionCapability): LlmEnrichmentOutcome =
        LlmEnrichmentOutcome(status = unavailableEnrichmentStatus(capability))

    private fun unavailableEnrichmentStatus(capability: RecognitionCapability): LlmEnrichmentStatus =
        when (capability) {
            RecognitionCapability.AUTHORIZATION_REQUIRED -> LlmEnrichmentStatus.AUTHORIZATION_REQUIRED
            RecognitionCapability.ASSET_SETUP_REQUIRED -> LlmEnrichmentStatus.SETUP_REQUIRED
            else -> LlmEnrichmentStatus.UNAVAILABLE
        }

    internal data class LlmEnrichmentOutcome(
        val candidates: List<BagFieldCandidate> = emptyList(),
        val status: LlmEnrichmentStatus = LlmEnrichmentStatus.NOT_RUN,
    ) {
        val requiresUserAction: Boolean
            get() = status == LlmEnrichmentStatus.AUTHORIZATION_REQUIRED ||
                status == LlmEnrichmentStatus.SETUP_REQUIRED
    }

    private data class ScanPass(
        val label: String,
        val blocks: List<OcrFieldExtractor.OcrTextBlock>,
        val lines: List<OcrFieldExtractor.OcrTextBlock>,
        val fullText: String,
    )

    private suspend fun skippedModelStep(step: ScanStep, reason: ScanStepReason = ScanStepReason.NOT_NEEDED): LlmEnrichmentOutcome {
        recordScanStepOutcome(step, ScanStepOutcome.SKIPPED, reason)
        return LlmEnrichmentOutcome()
    }

    private suspend fun unavailableModelStep(step: ScanStep): LlmEnrichmentOutcome {
        recordScanStepOutcome(step, ScanStepOutcome.UNAVAILABLE, ScanStepReason.CAPABILITY_UNAVAILABLE)
        return unavailableEnrichmentOutcome(llmProvider.unavailableCapability())
    }

    private suspend fun missingModelInput(step: ScanStep): LlmEnrichmentOutcome {
        recordScanStepOutcome(step, ScanStepOutcome.ERROR, ScanStepReason.MISSING_INPUT)
        return LlmEnrichmentOutcome(status = LlmEnrichmentStatus.FAILED)
    }
}
