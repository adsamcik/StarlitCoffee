package com.adsamcik.starlitcoffee.viewmodel

import com.adsamcik.starlitcoffee.data.model.GrinderSettingFormatter
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.adsamcik.starlitcoffee.data.db.dao.UserBarcodeStemDao
import com.adsamcik.starlitcoffee.data.db.entity.BrewLogEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeIdentityEntity
import com.adsamcik.starlitcoffee.data.model.GrindContext
import com.adsamcik.starlitcoffee.data.model.GrindSaveScope
import com.adsamcik.starlitcoffee.data.model.GrindSettingSource
import com.adsamcik.starlitcoffee.data.model.GrindInputError
import com.adsamcik.starlitcoffee.data.model.RememberedGrind
import com.adsamcik.starlitcoffee.data.repository.GrindMemoryRepository
import com.adsamcik.starlitcoffee.domain.GrindMemoryResolver
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeUsageEntryEntity
import com.adsamcik.starlitcoffee.data.db.entity.FlavorTagEntity
import com.adsamcik.starlitcoffee.data.db.entity.SavedRecipeEntity
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.brewing.BrewLogMeasurementContextResolver
import com.adsamcik.starlitcoffee.data.model.BrewMethod
import com.adsamcik.starlitcoffee.data.model.CalculatorSetup
import com.adsamcik.starlitcoffee.data.model.CalibrationStyle
import com.adsamcik.starlitcoffee.data.model.DefaultGrinders
import com.adsamcik.starlitcoffee.data.model.FilterType
import com.adsamcik.starlitcoffee.data.model.GrindDescriptor
import com.adsamcik.starlitcoffee.data.model.Grinder
import com.adsamcik.starlitcoffee.data.model.HomeContextCard
import com.adsamcik.starlitcoffee.data.model.InventoryAlert
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.model.GrindRecommendation
import com.adsamcik.starlitcoffee.data.model.GrinderDataProvider
import com.adsamcik.starlitcoffee.data.model.InputMode
import com.adsamcik.starlitcoffee.data.model.RatioPreset
import com.adsamcik.starlitcoffee.data.model.TasteFeedback
import com.adsamcik.starlitcoffee.data.network.OpenFoodFactsClient
import com.adsamcik.starlitcoffee.data.network.ProductResult
import com.adsamcik.starlitcoffee.data.network.QrCoffeeMetadata
import com.adsamcik.starlitcoffee.data.network.QrLinkExploreResult
import com.adsamcik.starlitcoffee.data.network.QrLinkMetadataExplorer
import com.adsamcik.starlitcoffee.data.network.SafeQrLinkMetadataExplorer
import com.adsamcik.starlitcoffee.data.network.llm.LlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.llm.LlmResultCache
import com.adsamcik.starlitcoffee.data.network.llm.StubLlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.ocr.OcrService
import com.adsamcik.starlitcoffee.data.repository.BrewLogRepository
import com.adsamcik.starlitcoffee.data.repository.CoffeeBagRepository
import com.adsamcik.starlitcoffee.data.repository.SavedCoffeeBagOwner
import com.adsamcik.starlitcoffee.data.repository.CoffeeUsageLogResult
import com.adsamcik.starlitcoffee.data.repository.CoffeeUsageRepository
import com.adsamcik.starlitcoffee.data.repository.RatioPresetRepository
import com.adsamcik.starlitcoffee.data.repository.RecipeRepository
import com.adsamcik.starlitcoffee.data.repository.TransactionRunner
import com.adsamcik.starlitcoffee.data.repository.UserPreferencesRepository
import com.adsamcik.starlitcoffee.data.work.BagExtractionScheduler
import com.adsamcik.starlitcoffee.data.work.BagExtractionCheckpointStore
import com.adsamcik.starlitcoffee.data.work.BagExtractionResultStore
import com.adsamcik.starlitcoffee.data.work.BagExtractionWorker
import com.adsamcik.starlitcoffee.data.work.BagDraftPhase
import com.adsamcik.starlitcoffee.data.work.BagDraftStore
import com.adsamcik.starlitcoffee.data.work.BagDraftFocusRegistry
import com.adsamcik.starlitcoffee.data.work.BagScanDraft
import com.adsamcik.starlitcoffee.data.work.recoverBagScanDraft
import com.adsamcik.starlitcoffee.data.work.recoveredBagReviewSessionId
import com.adsamcik.starlitcoffee.data.work.BagScanRunTelemetry
import com.adsamcik.starlitcoffee.data.work.bagScanDiagnosticContext
import com.adsamcik.starlitcoffee.data.work.recordBagScanLifecycle
import com.adsamcik.starlitcoffee.data.work.BagReviewContext
import com.adsamcik.starlitcoffee.data.work.BagReviewQueue
import com.adsamcik.starlitcoffee.data.work.decodeBagReviewContext
import com.adsamcik.starlitcoffee.data.work.decodeBagExtractionResult
import com.adsamcik.starlitcoffee.data.work.encodeToJson
import com.adsamcik.starlitcoffee.data.work.hasDeterministicScanData
import com.adsamcik.starlitcoffee.domain.pickWeightedBloomSpritesheetId
import com.adsamcik.starlitcoffee.domain.BeverageOutputCalibration
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanLifecycleDiagnostic
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanLifecycleEvent
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticFailure
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticOutcome
import com.adsamcik.starlitcoffee.notification.BagAnalysisNotifier
import com.adsamcik.starlitcoffee.notification.BrewSessionNotifier
import com.adsamcik.starlitcoffee.notification.NoOpBagAnalysisNotifier
import com.adsamcik.starlitcoffee.notification.NoOpBrewSessionNotifier
import com.adsamcik.starlitcoffee.notification.RatingReminders
import com.adsamcik.starlitcoffee.scan.BagPhotoExtractor
import com.adsamcik.starlitcoffee.scan.OffLookupSummary
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagPhotoOwnership
import com.adsamcik.starlitcoffee.util.BagPhotoProcessingResult
import com.adsamcik.starlitcoffee.util.BarcodeInsights
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.KnownFieldValues
import com.adsamcik.starlitcoffee.util.InventoryAlertEngine
import com.adsamcik.starlitcoffee.util.LlmEnrichmentStatus
import com.adsamcik.starlitcoffee.util.PendingBagPhotoDeletion
import com.adsamcik.starlitcoffee.util.ScanProgress
import com.adsamcik.starlitcoffee.util.ScanPhotoStorage
import com.adsamcik.starlitcoffee.util.ScanStage
import com.adsamcik.starlitcoffee.util.RecognitionPreference
import com.adsamcik.starlitcoffee.util.ModelSetupLaunchOutcome
import com.adsamcik.starlitcoffee.util.openInstalledMindlayerApp
import com.adsamcik.starlitcoffee.util.resolveMindlayerSetupLaunch
import com.adsamcik.starlitcoffee.util.commitDeletionWithDeferredCleanup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.UUID
import dev.tracebox.Tracebox
import dev.tracebox.api.LogTemplate

private object BrewViewModelTraceboxTemplates {
    val COULD_NOT_VERIFY_PENDING_SCAN_PHOTO_OWNERSHIP = LogTemplate.of("Could not verify pending scan-photo ownership; journal retained")
    val COULD_NOT_DURABLY_REMOVE_UNOWNED_SCAN_PHOTOS = LogTemplate.of("Could not durably remove unowned scan photos; journal retained")
    val FAILED_TO_LEARN_BARCODE_STEM_AFTER_SAVING = LogTemplate.of("Failed to learn barcode stem after saving bag")
    val COFFEE_BAG_PHOTO_CLEANUP_DEFERRED_JOURNAL_RETAINED = LogTemplate.of("Coffee bag photo cleanup deferred; journal retained for retry")
    val FAILED_TO_LOG_COFFEE_USE = LogTemplate.of("Failed to log coffee use")
    val FAILED_TO_UNDO_COFFEE_USE = LogTemplate.of("Failed to undo coffee use")
    val COULD_NOT_ENQUEUE_BAG_EXTRACTION = LogTemplate.of("Could not enqueue bag extraction")
    val QR_LINK_EXPLORATION_FAILED = LogTemplate.of("QR link exploration failed")
    val COULD_NOT_OPEN_MINDLAYER_MODEL_SETUP = LogTemplate.of("Could not open Mindlayer model setup")
    val FAILED_TO_DECODE_BAG_EXTRACTION_PREVIEW = LogTemplate.of("Failed to decode bag extraction preview")
    val FAILED_TO_DECODE_BAG_EXTRACTION_RESULT = LogTemplate.of("Failed to decode bag extraction result")
    val IGNORING_INVALID_BAG_ANALYSIS_WORK_ID = LogTemplate.of("Ignoring invalid bag-analysis work ID")
    val FAILED_TO_DECODE_DEEP_LINK_BAG_RESULT = LogTemplate.of("Failed to decode deep-link bag result")
    val FAILED_TO_RESTORE_BAG_REVIEW_DRAFT = LogTemplate.of("Could not restore retained coffee review as a durable draft")
}

sealed class GrindResult {
    data class Generic(val descriptor: GrindDescriptor) : GrindResult()
    data class Specific(
        val recommendation: GrindRecommendation,
        val grinder: Grinder,
    ) : GrindResult()
}

data class BagAnalysisPreview(
    val result: BagPhotoProcessingResult,
    val progress: ScanProgress?,
)

data class BagPhotoSessionResult(
    val sessionId: String,
    val result: BagPhotoProcessingResult,
    val workId: String? = null,
    val generationId: String = "",
    val reviewContext: BagReviewContext? = null,
    val requiresInventoryBackStack: Boolean = false,
)

data class BrewUiState(
    val method: BrewMethod = BrewMethod.PULSAR,
    val inputMode: InputMode = InputMode.COFFEE_TO_WATER,
    val amount: String = "20",
    val ratioPresets: List<RatioPreset> = BrewMethod.PULSAR.defaultRatioPresets,
    val selectedPresetIndex: Int = BrewMethod.PULSAR.defaultRatioPresets.indexOfFirst { it.isDefault }.coerceAtLeast(0),
    val customRatio: String = "",
    val tempC: String = "",
    val bloomMultiplier: String = "",
    val pulseCount: String = "",
    val filterType: FilterType? = null,
    val selectedGrinderId: String? = null,
    // Remembers the user's filter selection per method, so round-tripping
    // (e.g. PULSAR -> V60 -> PULSAR) restores the prior filter rather than
    // dropping it. FilterType is only meaningful for Pulsar; entries for
    // other methods are stored but never restored as filterType.
    val lastFilterByMethod: Map<BrewMethod, FilterType?> = emptyMap(),
    val calibrationStyle: CalibrationStyle? = null,
    val showAdvanced: Boolean = false,
    // Computed results
    val coffeeG: Float = 0f,
    val waterG: Float = 0f,
    val effectiveRatio: Float = 0f,
    val bloomG: Float = 0f,
    val remainingWaterG: Float = 0f,
    val pulseSizeG: Float = 0f,
    val effectivePulseCount: Int = 0,
    val timeTargetLowS: Int = 0,
    val timeTargetHighS: Int = 0,
    val grindResult: GrindResult = GrindResult.Generic(GrindDescriptor.MEDIUM),
    val preparedGrind: PreparedGrind = PreparedGrind(),
    val selectedCoffeeIdentityId: Long? = null,
    val refillCount: Int = 0,
    val ratioWarning: String? = null,
    val bloomWarning: String? = null,
    val effectiveBloomDurationSeconds: Int = BrewMethod.PULSAR.bloomDurationSeconds,
    val retainedWaterG: Float = 0f,
    val predictedCupVolumeG: Float = 0f,
    val beverageOutputCalibration: BeverageOutputCalibration.Profile? = null,
    // Timer state
    val timerRunning: Boolean = false,
    val elapsedSeconds: Int = 0,
    val bloomMarkedAtSeconds: Int? = null,
    val bloomCountdownSeconds: Int? = null,
    val bloomFinished: Boolean = false,
    // ID of the bloom spritesheet picked for this brew session. Selected once
    // when bloom is marked (or eagerly via selectBloomSpritesheetIfNeeded) so
    // the same flower is shown during bloom and in the post-bloom flash on
    // BrewTimerScreen — fixes the "final flower differs from the blooming
    // flower" regression. Cleared by stopTimer / resetBrew / startNewBrewSession.
    val bloomSpritesheetId: String? = null,
    val minuteAlertEnabled: Boolean = true,
    val showFeedbackSnackbar: Boolean = false,
    // Decaf
    // Derived from manualDecafOverride (user intent) or selected bag. Always kept in sync by recalculate().
    val isDecafBrew: Boolean = false,
    // User override for decaf. null = inherit from selected bag (or false if no bag).
    // Non-null = user explicitly set decaf state; sticks across bag changes until cleared.
    val manualDecafOverride: Boolean? = null,
    // True when a bag is selected AND user override disagrees with bag.isDecaf.
    val decafMismatchWithBag: Boolean = false,
    // Feedback state
    val tasteFeedback: TasteFeedback? = null,
    val rating: Int = 0,
    val feedbackNotes: String = "",
)

// BrewViewModel is intentionally the single source of truth for app/brew state
// (see .github/instructions/viewmodel.instructions.md: "Keep brew configuration
// and derived brew output in BrewViewModel; composables call setters instead of
// owning brew data locally"). Splitting it into per-feature delegates would
// fragment the StateFlow contract that the calculator, timer, log, bag, and
// scan flows all coordinate through. The constructor surfaces every repository
// + provider explicitly because the project uses manual factory wiring instead
// of a DI framework (per the architecture rule "no DI framework; factories /
// manual wiring are intentional"). Suppress the structural detekt rules at the
// class boundary with that rationale; per-method complexity / LongMethod /
// LongParameterList rules still apply.
@Suppress("LargeClass", "TooManyFunctions")
class BrewViewModel @Suppress("LongParameterList") constructor(
    private val application: Application? = null,
    private val recipeRepository: RecipeRepository? = null,
    private val brewLogRepository: BrewLogRepository? = null,
    private val coffeeBagRepository: CoffeeBagRepository? = null,
    private val coffeeUsageRepository: CoffeeUsageRepository? = null,
    private val ratioPresetRepository: RatioPresetRepository? = null,
    private val userPreferencesRepository: UserPreferencesRepository? = null,
    private val grinderData: GrinderDataProvider = DefaultGrinders,
    private val qrLinkMetadataExplorer: QrLinkMetadataExplorer = SafeQrLinkMetadataExplorer(),
    private val llmProvider: LlmInferenceProvider = StubLlmInferenceProvider(),
    private val ocrService: OcrService? = null,
    private val userBarcodeStemDao: UserBarcodeStemDao? = null,
    private val ratingReminderScheduler: RatingReminders? = null,
    // Groups multi-table brew-log writes (log + inventory) into one atomic
    // transaction. Defaults to a direct runner for unit tests; the factory
    // wires a Room-backed runner in production.
    private val transactionRunner: TransactionRunner = TransactionRunner.Direct,
    // Wall-clock source in milliseconds, injectable for deterministic timer
    // tests. Defaults to a monotonic clock (nanoTime) so elapsed time survives
    // wall-clock changes; tests back it with the coroutine test scheduler.
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    // Open Food Facts barcode lookup, injectable so the candidate-gating logic
    // in addOpenFoodFactsCandidates can be characterized without real network.
    private val openFoodFactsLookup: (barcode: String) -> ProductResult? = {
        OpenFoodFactsClient.lookupBarcode(it)
    },
    // Posts the "bag analysis complete" notification when the user sends the AI
    // bag-label extraction to the background. Defaults to a no-op for unit
    // tests; the factory wires the Android-backed notifier in production.
    private val bagAnalysisNotifier: BagAnalysisNotifier = NoOpBagAnalysisNotifier,
    // Production injects an Android-backed notifier; tests keep this side
    // effect off by default while the ViewModel remains the state owner.
    private val brewSessionNotifier: BrewSessionNotifier = NoOpBrewSessionNotifier,
    // Production shares the application-owned startup pass across every consumer. The fallback
    // keeps direct construction with a plain Application functional in tests and previews.
    private val bagExtractionStartupRecovery: (suspend () -> Set<String>)? = null,
    private val grindMemoryRepository: GrindMemoryRepository? = null,
) : ViewModel(brewSessionNotifier) {

    private val llmCache = LlmResultCache()
    private val bagPhotoExtractor = BagPhotoExtractor(
        appContext = application,
        coffeeBagRepository = coffeeBagRepository,
        qrLinkMetadataExplorer = qrLinkMetadataExplorer,
        llmProvider = llmProvider,
        ocrService = ocrService,
        userBarcodeStemDao = userBarcodeStemDao,
        openFoodFactsLookup = openFoodFactsLookup,
        llmCache = llmCache,
    )

    private val useWorkManager: Boolean
        get() = application != null

    private val _uiState = MutableStateFlow(BrewUiState())
    val uiState: StateFlow<BrewUiState> = _uiState.asStateFlow()
    private val _savedRecipes = MutableStateFlow(emptyList<SavedRecipeEntity>())
    val savedRecipes: StateFlow<List<SavedRecipeEntity>> = _savedRecipes.asStateFlow()
    private val _brewLogs = MutableStateFlow(emptyList<BrewLogEntity>())
    val brewLogs: StateFlow<List<BrewLogEntity>> = _brewLogs.asStateFlow()
    private val _flavorTags = MutableStateFlow(emptyList<FlavorTagEntity>())
    val flavorTags: StateFlow<List<FlavorTagEntity>> = _flavorTags.asStateFlow()
    private val _coffeeBags = MutableStateFlow(emptyList<CoffeeBagEntity>())
    val coffeeBags: StateFlow<List<CoffeeBagEntity>> = _coffeeBags.asStateFlow()
    private val _coffeeIdentities = MutableStateFlow<List<CoffeeIdentityEntity>>(emptyList())
    val coffeeIdentities = _coffeeIdentities.asStateFlow()
    private val _newPackAddState = MutableStateFlow(PackAddState())
    val newPackAddState = _newPackAddState.asStateFlow()
    private var grindSettings = emptyList<RememberedGrind>()
    private var temporaryGrind: RememberedGrind? = null
    private val rememberedBagIds = mutableMapOf<Boolean, Long?>()
    private var startedLegacyState: BrewUiState? = null
    private var startedLegacyBagId: Long? = null
    private var startedLegacySessionId: String? = null
    private val _coffeeUsageEntries = MutableStateFlow(emptyList<CoffeeUsageEntryEntity>())
    val coffeeUsageEntries: StateFlow<List<CoffeeUsageEntryEntity>> =
        _coffeeUsageEntries.asStateFlow()
    private val _isCoffeeBagInventoryLoaded = MutableStateFlow(false)
    val isCoffeeBagInventoryLoaded: StateFlow<Boolean> =
        _isCoffeeBagInventoryLoaded.asStateFlow()
    private val _knownFieldValues = MutableStateFlow(KnownFieldValues.EMPTY)
    val knownFieldValues: StateFlow<KnownFieldValues> = _knownFieldValues.asStateFlow()
    private val _selectedBagId = MutableStateFlow<Long?>(null)
    val selectedBagId: StateFlow<Long?> = _selectedBagId.asStateFlow()
    var lastLoggedBrewId: Long? = null
        private set
    private val _lastUnratedBrew = MutableStateFlow<BrewLogEntity?>(null)
    val lastUnratedBrew: StateFlow<BrewLogEntity?> = _lastUnratedBrew.asStateFlow()
    val homeContextCard: StateFlow<HomeContextCard?> = combine(
        _coffeeBags,
        _brewLogs,
        _selectedBagId,
    ) { bags, brewLogs, selectedBagId ->
        HomeContextCard.resolve(
            bags = bags,
            brewLogs = brewLogs,
            selectedBagId = selectedBagId,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = null,
    )
    private val _bagPhotoResult = MutableStateFlow<BagPhotoSessionResult?>(null)
    val bagPhotoResult: StateFlow<BagPhotoSessionResult?> = _bagPhotoResult.asStateFlow()
    private val _bagPhotoRetryResult = MutableStateFlow<BagPhotoSessionResult?>(null)
    val bagPhotoRetryResult: StateFlow<BagPhotoSessionResult?> = _bagPhotoRetryResult.asStateFlow()
    private val bagPhotoLlmRetryContexts = mutableMapOf<String, BagPhotoLlmRetryContext>()
    private var bagPhotoRetrySessionId: String? = null

    // Live per-stage progress of the in-flight bag-photo extraction, surfaced to
    // the analyzing screen as a determinate bar. Null when no pass is running.
    // Fed by the extractor's onProgress callback (inline path) or WorkManager's
    // RUNNING progress data (background path).
    private val _bagPhotoProgress = MutableStateFlow<ScanProgress?>(null)
    val bagPhotoProgress: StateFlow<ScanProgress?> = _bagPhotoProgress.asStateFlow()
    private val _bagAnalysisPreview = MutableStateFlow<BagAnalysisPreview?>(null)
    val bagAnalysisPreview: StateFlow<BagAnalysisPreview?> = _bagAnalysisPreview.asStateFlow()
    @Volatile
    private var latestRecognitionPreference: RecognitionPreference = RecognitionPreference.UNDECIDED
    private val _recognitionPreference = MutableStateFlow(RecognitionPreference.UNDECIDED)
    val recognitionPreference: StateFlow<RecognitionPreference> = _recognitionPreference.asStateFlow()

    // Holds a bag-photo result that finished while the user had sent the AI
    // extraction to the background. It is NOT pushed into [bagPhotoResult] (which
    // would auto-open the form); instead a notification is posted and the nav
    // host promotes this into the foreground when the user taps it. Process-
    // scoped: a result has no value once the app process dies.
    private val _completedBackgroundResult = MutableStateFlow<BagPhotoSessionResult?>(null)
    val completedBackgroundResult: StateFlow<BagPhotoSessionResult?> =
        _completedBackgroundResult.asStateFlow()

    // Dedicated one-shot channel for the "open the analyzed bag form" intent fired
    // by the bag-analysis-complete notification deep link. Kept separate from
    // [bagPhotoResult] so the notification's navigate→promote timing (and a stale
    // BagInventory instance) can't race/consume the result before the freshly
    // shown screen collects it. Consumed by BagInventory via consumePendingScanReview.
    private val _pendingScanReview = MutableStateFlow<BagPhotoSessionResult?>(null)
    val pendingScanReview: StateFlow<BagPhotoSessionResult?> = _pendingScanReview.asStateFlow()

    // Set when the user taps "Skip AI" on the analyzing screen. Checked before
    // the LLM phase starts and used to cancel an in-flight enrichment so the
    // pipeline finishes immediately with the OCR/barcode candidates.
    @Volatile
    private var bagPhotoSkipRequested = false

    // Set when the user taps "Continue in background". When the enrichment then
    // completes, the result is delivered via the notification path instead of
    // auto-opening the form.
    @Volatile
    private var bagAnalysisBackgrounded = false
    private var activeBagExtractionWorkId: String? = null
    private var activeBagExtractionSessionId: String? = null
    private var activeBagExtractionGenerationId: String? = null
    private var activeBagExtractionReviewContext: BagReviewContext? = null
    private val bagExtractionWorkIdsBySession = mutableMapOf<String, String>()
    private val bagExtractionGenerationsBySession = mutableMapOf<String, String>()
    private var pendingBagReviewLoaderJob: Job? = null
    private var retainedForegroundReviewLoaderJob: Job? = null
    private val activeScannedBagSaves = mutableSetOf<String>()
    private var suppressRetainedForegroundLoading = false
    private val bagReviewQueueListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == BagReviewQueue.KEY_PENDING_REVIEW_WORK_IDS) {
            loadNextPendingBagReview()
        }
    }

    // The in-flight LLM enrichment, exposed so "Skip AI" can cancel just this
    // phase without tearing down the surrounding OCR pipeline.
    private var bagPhotoLlmDeferred: Deferred<BagPhotoProcessingResult>? = null

    // The in-flight whole-pipeline run for the current photo set. The guided
    // scan flow re-runs extraction over the accumulated photos each time a new
    // one is captured (debounced by the capture flow); cancelling the prior run
    // here keeps only the latest, most-complete pass alive.
    private var bagPhotoProcessJob: Job? = null
    private val cancelledBagPhotoProcessJobs = mutableSetOf<Job>()
    private var bagExtractionObserverJob: Job? = null
    private val _inventoryAlerts = MutableStateFlow(emptyList<InventoryAlert>())
    val inventoryAlerts: StateFlow<List<InventoryAlert>> = _inventoryAlerts.asStateFlow()

    private val timerController = BrewTimerController(
        scope = viewModelScope,
        nowMs = nowMs,
        state = { _uiState.value },
        update = { transform ->
            val next = _uiState.updateAndGet(transform)
            brewSessionNotifier.onBrewStateChanged(next)
        },
    )
    private var ratioPresetJob: Job? = null
    private var brewLogCalibrationRevision = 0L
    private var brewLogCalibrationSignature: List<BrewLogCalibrationSignature>? = null
    private var beverageOutputCalibrationCache: BeverageOutputCalibrationCache? = null

    init {
        viewModelScope.launch {
            userPreferencesRepository?.userPreferences?.collect { preferences ->
                latestRecognitionPreference = preferences.labelRecognitionPreference
                _recognitionPreference.value = preferences.labelRecognitionPreference
            }
        }
        viewModelScope.launch {
            recipeRepository?.getAllRecipes()?.collect { recipes ->
                _savedRecipes.value = recipes
            }
        }
        viewModelScope.launch {
            brewLogRepository?.getAllLogs()?.collect { logs ->
                _brewLogs.value = logs
                val nextCalibrationSignature = logs.map { log -> log.calibrationSignature() }
                val calibrationChanged = nextCalibrationSignature != brewLogCalibrationSignature
                if (calibrationChanged) {
                    brewLogCalibrationSignature = nextCalibrationSignature
                    brewLogCalibrationRevision++
                }
                refreshInventoryAlerts()
                if (calibrationChanged) recalculate()
            }
        }
        viewModelScope.launch {
            brewLogRepository?.getAllFlavorTags()?.collect { tags ->
                _flavorTags.value = tags
            }
        }
        viewModelScope.launch {
            coffeeBagRepository?.getAllBags()?.collect { bags ->
                _coffeeBags.value = bags
                _isCoffeeBagInventoryLoaded.value = true
                loadKnownFieldValues()
                refreshInventoryAlerts()
                recalculate()
            }
        }
        viewModelScope.launch {
            coffeeBagRepository?.coffeeIdentities()?.collect { _coffeeIdentities.value = it }
        }
        viewModelScope.launch {
            grindMemoryRepository?.settings()?.collect {
                grindSettings = it
                recalculate()
            }
        }
        viewModelScope.launch {
            coffeeUsageRepository?.getAllEntries()?.collect { entries ->
                _coffeeUsageEntries.value = entries
            }
        }
        collectRatioPresets(_uiState.value.method)
        recalculate()
        applyUserDefaults()
        refreshLastUnrated()
        reconcilePendingScannedBagSaves()
        if (useWorkManager) {
            val app = requireNotNull(application)
            BagReviewQueue.preferences(app)
                .registerOnSharedPreferenceChangeListener(bagReviewQueueListener)
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    awaitBagExtractionStartupRecovery(app)
                }
                BagExtractionScheduler.activeWorkId(app)?.let { workId ->
                    val workInfo = withContext(Dispatchers.IO) {
                        BagExtractionScheduler.workInfoFlow(app, workId).first()
                    }
                    if (BagExtractionScheduler.activeWorkId(app) != workId) {
                        return@let
                    }
                    val sessionId = BagExtractionScheduler.sessionIdForWork(app, workId)
                        ?: bagExtractionSessionId(workId)
                        ?: workInfo?.tags
                            ?.firstOrNull { it.startsWith(BagExtractionScheduler.SESSION_TAG_PREFIX) }
                            ?.removePrefix(BagExtractionScheduler.SESSION_TAG_PREFIX)
                        ?: workId
                    val generationId = BagExtractionScheduler.generationIdForWork(app, workId)
                        ?: workInfo?.tags
                            ?.firstOrNull {
                                it.startsWith(BagExtractionScheduler.GENERATION_TAG_PREFIX)
                            }
                            ?.removePrefix(BagExtractionScheduler.GENERATION_TAG_PREFIX)
                        ?: workId
                    val reviewContext = BagExtractionScheduler.reviewContextForWork(app, workId)
                    rememberBagExtractionSession(workId, sessionId)
                    rememberLatestGenerationIfMissing(sessionId, generationId)
                    restoreActiveBagExtraction(workId, sessionId, generationId, reviewContext)
                }
                loadNextPendingBagReview()
                loadRetainedForegroundReview()
            }
        }
    }

    override fun onCleared() {
        application?.let { app ->
            BagReviewQueue.preferences(app)
                .unregisterOnSharedPreferenceChangeListener(bagReviewQueueListener)
        }
    }

    private fun CoffeeBagEntity.toPhotoOwnership(): BagPhotoOwnership =
        BagPhotoOwnership(
            bagId = id,
            sessionId = scanSessionId,
            photoUrisCsv = listOfNotNull(photoUris, photoUri)
                .joinToString(",")
                .takeIf(String::isNotBlank),
        )

    private fun applyUserDefaults() {
        viewModelScope.launch {
            val prefs = userPreferencesRepository?.userPreferences?.first() ?: return@launch
            if (!prefs.onboardingCompleted) return@launch
            _uiState.update {
                it.copy(
                    method = prefs.defaultMethod,
                    filterType = prefs.defaultFilterType,
                    selectedGrinderId = prefs.selectedGrinderId,
                )
            }
            collectRatioPresets(prefs.defaultMethod)
            recalculate()
        }
    }

    fun setMethod(method: BrewMethod) {
        if (method != _uiState.value.method) temporaryGrind = null
        val defaultPresets = method.defaultRatioPresets
        val defaultIndex = defaultPresets.indexOfFirst { it.isDefault }.coerceAtLeast(0)
        _uiState.update { state ->
            // Snapshot the outgoing method's filter selection so we can restore
            // it later if the user switches back. Always store, even nulls, so
            // an explicit "no filter" choice is preserved.
            val updatedMap = state.lastFilterByMethod + (state.method to state.filterType)
            // FilterType is a Pulsar-specific concept (paper / 19K / 40K mesh).
            // Clear it for any other method; restore the last-known filter
            // when returning to PULSAR.
            val newFilter = if (method == BrewMethod.PULSAR) updatedMap[method] else null
            state.copy(
                method = method,
                filterType = newFilter,
                lastFilterByMethod = updatedMap,
                customRatio = "",
                bloomMultiplier = "",
                pulseCount = "",
                calibrationStyle = null,
                ratioPresets = defaultPresets,
                selectedPresetIndex = defaultIndex,
            )
        }
        collectRatioPresets(method)
        recalculate()
    }

    fun setInputMode(mode: InputMode) {
        val state = _uiState.value
        val oldMode = state.inputMode
        val currentAmount = state.amount.toFloatOrNull() ?: 0f

        // Convert amount intelligently when switching modes. Use the effective
        // ratio (which honours a custom ratio) rather than only the selected
        // preset, otherwise switching coffee<->water with a custom ratio set
        // converts using the wrong ratio.
        val ratio = BrewDerivation.resolveEffectiveRatio(state, state.method)
        val convertedAmount = when {
            oldMode == mode -> currentAmount
            // From coffee grams → water/cup/brew ml: multiply by ratio
            oldMode == InputMode.COFFEE_TO_WATER && mode != InputMode.COFFEE_TO_WATER -> {
                (currentAmount * ratio).let { kotlin.math.round(it) }
            }
            // From water/cup/brew ml → coffee grams: divide by ratio
            oldMode != InputMode.COFFEE_TO_WATER && mode == InputMode.COFFEE_TO_WATER -> {
                if (ratio > 0f) (currentAmount / ratio).let { kotlin.math.round(it) } else currentAmount
            }
            // Between non-coffee modes: keep the ml value
            else -> currentAmount
        }

        _uiState.update {
            it.copy(
                inputMode = mode,
                amount = convertedAmount.toInt().toString(),
            )
        }
        recalculate()
    }

    fun setAmount(amount: String) {
        if (amount.isNotEmpty() && amount.toFloatOrNull() == null) return
        // Cap extreme values at 100g for coffee / 2000g for water/brew size
        val maxAmount = when (_uiState.value.inputMode) {
            InputMode.COFFEE_TO_WATER -> 100f
            else -> 2000f
        }
        val capped = amount.toFloatOrNull()?.let {
            if (it > maxAmount) maxAmount.toInt().toString() else amount
        } ?: amount
        _uiState.update { it.copy(amount = capped) }
        recalculate()
    }

    fun selectRatioPreset(index: Int) {
        _uiState.update { it.copy(selectedPresetIndex = index.coerceIn(0, it.ratioPresets.lastIndex)) }
        recalculate()
    }

    fun setCustomRatio(ratio: String) {
        if (ratio.isNotEmpty() && ratio.toFloatOrNull() == null) return
        _uiState.update { it.copy(customRatio = ratio) }
        recalculate()
    }

    fun setTempC(temp: String) {
        if (temp.isNotEmpty() && temp.toIntOrNull() == null) return
        _uiState.update { it.copy(tempC = temp) }
    }

    fun setBloomMultiplier(mult: String) {
        if (mult.isNotEmpty() && mult.toFloatOrNull() == null) return
        _uiState.update { it.copy(bloomMultiplier = mult) }
        recalculate()
    }

    fun setPulseCount(count: String) {
        if (count.isNotEmpty() && count.toIntOrNull() == null) return
        _uiState.update { it.copy(pulseCount = count) }
        recalculate()
    }

    fun setFilterType(type: FilterType?) {
        if (type != _uiState.value.filterType) temporaryGrind = null
        _uiState.update { state ->
            state.copy(
                filterType = type,
                lastFilterByMethod = state.lastFilterByMethod + (state.method to type),
            )
        }
        recalculate()
    }

    fun setGrinder(grinderId: String?) {
        if (grinderId != _uiState.value.selectedGrinderId) temporaryGrind = null
        _uiState.update { it.copy(selectedGrinderId = grinderId) }
        recalculate()
    }

    fun setCalibrationStyle(style: CalibrationStyle?) {
        _uiState.update { it.copy(calibrationStyle = style) }
        recalculate()
    }

    fun toggleAdvanced() {
        _uiState.update { it.copy(showAdvanced = !it.showAdvanced) }
    }

    fun startTimer() {
        beginLegacyBrew()
        timerController.start()
    }

    fun beginLegacyBrew() {
        if (startedLegacyState == null) {
            startedLegacyState = _uiState.value
            startedLegacyBagId = _selectedBagId.value
            startedLegacySessionId = UUID.randomUUID().toString()
            markSelectedPackUsed()
        }
    }

    fun abandonLegacyBrew() {
        stopTimer()
        startedLegacyState = null
        startedLegacyBagId = null
        startedLegacySessionId = null
    }

    fun markSelectedPackUsed() {
        val id = _selectedBagId.value ?: return
        viewModelScope.launch { coffeeBagRepository?.markOpenedOnUse(id, System.currentTimeMillis()) }
    }

    /**
     * Ensures the timer coroutine is running. Call on app resume to recover
     * from Doze or battery optimization pausing the coroutine.
     * Does NOT reset the clock — wall-clock anchoring handles the gap.
     */
    fun ensureTimerRunning() = timerController.ensureRunning()

    fun pauseTimer() = timerController.pause()

    fun stopTimer() = timerController.stop()

    fun advancePhase() {
        // Advances the active phase index during guided brewing.
        // Phase list and order are preserved — only the pointer moves.
    }

    /**
     * Picks a bloom spritesheet for the current brew session if one hasn't
     * been picked yet. Idempotent — repeated calls are no-ops once an ID is
     * set, so screens can safely call this on every recomposition while
     * weights are loading. Cleared by [stopTimer] / [resetBrew] / [startNewBrewSession].
     *
     * The selection is biased toward less-frequently-shown flowers so every
     * enabled flower gets fair rotation over many brews — see
     * [pickWeightedBloomSpritesheetId] for the weighting math.
     */
    fun selectBloomSpritesheetIfNeeded(weights: Map<String, Int>) {
        if (_uiState.value.bloomSpritesheetId != null) return
        viewModelScope.launch {
            // Re-check after the suspending preferences read in case another
            // launch raced ahead of us and already claimed the slot.
            if (_uiState.value.bloomSpritesheetId != null) return@launch
            val displayCounts = userPreferencesRepository
                ?.userPreferences
                ?.first()
                ?.bloomSpritesheetDisplayCounts
                ?: emptyMap()
            if (_uiState.value.bloomSpritesheetId != null) return@launch

            val pickedId = pickWeightedBloomSpritesheetId(weights, displayCounts) ?: return@launch
            val resolved = _uiState.updateAndGet { current ->
                if (current.bloomSpritesheetId == null) current.copy(bloomSpritesheetId = pickedId)
                else current
            }
            // Only record the display if our pick is the one that actually
            // landed in state — if a parallel call won the race we mustn't
            // double-count its flower or attribute it to the wrong id.
            if (resolved.bloomSpritesheetId == pickedId) {
                userPreferencesRepository?.incrementBloomSpritesheetDisplayCount(pickedId)
            }
        }
    }

    fun markBloom() = timerController.markBloom()

    fun startBloom() {
        beginLegacyBrew()
        timerController.startBloom()
    }

    fun toggleMinuteAlert() {
        _uiState.update { it.copy(minuteAlertEnabled = !it.minuteAlertEnabled) }
    }

    private companion object {
        private const val BAG_EXTRACTION_DEEP_LINK_TIMEOUT_MS = 15_000L
        private const val BAG_SCAN_PREFS = "bag_scan"
        private const val KEY_LAST_CONSUMED_WORK_ID = "lastConsumedWorkId"
        private const val KEY_WORK_SESSION_PREFIX = "workSession:"
        private const val IN_MEMORY_WORK_ID = "in-memory"
        private const val DEFAULT_BAG_PHOTO_SESSION_ID = "default-bag-photo-session"
    }

    fun requestFeedbackSnackbar() {
        _uiState.update { it.copy(showFeedbackSnackbar = true) }
    }

    fun clearFeedbackSnackbar() {
        _uiState.update { it.copy(showFeedbackSnackbar = false) }
    }

    fun setTasteFeedback(feedback: TasteFeedback) {
        _uiState.update { it.copy(tasteFeedback = feedback) }
    }

    fun setRating(rating: Int) {
        _uiState.update { it.copy(rating = rating.coerceIn(0, 5)) }
    }

    fun setFeedbackNotes(notes: String) {
        _uiState.update { it.copy(feedbackNotes = notes) }
    }

    fun saveRecipe(name: String?, calculatorSetup: CalculatorSetup? = null) {
        val repository = recipeRepository ?: return
        val state = _uiState.value
        viewModelScope.launch {
            val entity = SavedRecipeEntity(
                    coffeeName = name,
                    method = state.method.name,
                    ratio = state.effectiveRatio,
                    doseG = state.coffeeG,
                    waterG = state.waterG,
                    grinderId = state.selectedGrinderId,
                    grindSetting = state.effectiveGrindLabel(),
                    filterType = state.filterType?.name,
                    isDecaf = state.isDecafBrew,
                    notes = state.feedbackNotes.takeIf { it.isNotBlank() },
                )
            if (calculatorSetup == null) {
                repository.insertRecipe(entity)
            } else {
                val ready = LegacyBrewSessionStartFactory().create(state, null, null)
                    as? LegacyBrewSessionStartResult.Ready ?: return@launch
                repository.insertVersionedRecipe(
                    entity,
                    ready.request.recipe.copy(calculatorSetup = calculatorSetup),
                )
            }
        }
    }

    fun deleteRecipe(entity: SavedRecipeEntity) {
        viewModelScope.launch {
            deleteRecipeAndWait(entity)
        }
    }

    suspend fun deleteRecipeAndWait(entity: SavedRecipeEntity): Boolean {
        val repository = recipeRepository ?: return false
        repository.deleteRecipe(entity)
        return true
    }

    fun loadRecipe(entity: SavedRecipeEntity) {
        val method = BrewMethod.entries.find { it.name == entity.method } ?: BrewMethod.PULSAR
        val filterType = entity.filterType?.let { raw -> FilterType.entries.find { it.name == raw } }
        val presets = _uiState.value.let { state ->
            if (state.method == method) state.ratioPresets else method.defaultRatioPresets
        }
        val matchedIndex = presets.indexOfFirst { it.ratio == entity.ratio }
        _uiState.update {
            it.copy(
                method = method,
                inputMode = InputMode.COFFEE_TO_WATER,
                amount = entity.doseG.toString(),
                ratioPresets = presets,
                selectedPresetIndex = if (matchedIndex >= 0) matchedIndex else presets.indexOfFirst { p -> p.isDefault }.coerceAtLeast(0),
                customRatio = if (matchedIndex >= 0) "" else entity.ratio.toString(),
                filterType = filterType,
                selectedGrinderId = entity.grinderId,
                // Recipe is an explicit user intent for decaf → set override.
                manualDecafOverride = entity.isDecaf,
                bloomMultiplier = "",
                pulseCount = "",
                tempC = "",
                calibrationStyle = null,
            )
        }
        collectRatioPresets(method)
        recalculate()
    }

    fun logBrew() {
        val repository = brewLogRepository ?: return
        val live = _uiState.value
        val state = startedLegacyState?.copy(
            elapsedSeconds = live.elapsedSeconds, tasteFeedback = live.tasteFeedback,
            rating = live.rating, feedbackNotes = live.feedbackNotes,
        ) ?: live
        val bagId = if (startedLegacyState != null) startedLegacyBagId else _selectedBagId.value
        val sourceId = startedLegacySessionId
        viewModelScope.launch {
            val baseLog = buildBrewLogEntity(state, bagId)
            val ready = LegacyBrewSessionStartFactory().create(state, bagId, null) as? LegacyBrewSessionStartResult.Ready
            val log = ready?.request?.let { request ->
                com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewingPersistenceMapper.withBrewRecordSnapshot(
                    baseLog, com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewRecordSnapshotV1(
                        recipe = request.recipe, completedAtWallClockMillis = baseLog.createdAt,
                        sourceSessionId = sourceId, coffeeIdentityId = state.selectedCoffeeIdentityId,
                        grindMemory = request.executionContext.grindMemory,
                    ), sourceSessionId = sourceId,
                )
            } ?: baseLog.copy(sourceSessionId = sourceId)
            val plan = transactionRunner {
                val write = if (sourceId == null) com.adsamcik.starlitcoffee.data.repository.SessionLogWriteResult(repository.insertLog(log), true)
                    else repository.insertOnce(log)
                lastLoggedBrewId = write.logId
                if (!write.wasNew) return@transactionRunner BrewInventoryPlan(emptyList(), null)
                val inventory = planInventoryUpdatesForBrew(state, bagId)
                inventory.bagUpdates.forEach { coffeeBagRepository?.updateBag(it) }
                inventory
            }
            plan.rotatedToBagId?.let { selectBag(it) }
            refreshLastUnrated()
            scheduleRatingReminderIfEnabled(requireNotNull(lastLoggedBrewId), state.method)
        }
    }

    private fun buildBrewLogEntity(state: BrewUiState, bagId: Long? = _selectedBagId.value): BrewLogEntity = BrewLogEntity(
        coffeeBagId = bagId,
        method = state.method.name,
        doseG = state.coffeeG,
        waterG = state.waterG,
        ratio = state.effectiveRatio,
        grindSetting = state.effectiveGrindLabel(),
        filterType = state.filterType?.name,
        isDecaf = state.isDecafBrew,
        tasteFeedback = state.tasteFeedback?.name,
        rating = state.rating.takeIf { it > 0 }?.toFloat(),
        freeformNotes = state.feedbackNotes.takeIf { it.isNotBlank() },
        brewTimeSeconds = state.elapsedSeconds.takeIf { it > 0 },
        expectedBeverageOutputG = state.predictedCupVolumeG.takeIf {
            state.coffeeG > 0f && state.waterG > 0f
        },
    )

    private data class BrewInventoryPlan(
        val bagUpdates: List<CoffeeBagEntity>,
        val rotatedToBagId: Long?,
    )

    /**
     * Compute the inventory side-effects of logging a brew: SEALED→OPEN on first
     * brew, decrement weight and select another pack of the same identity when
     * depleted. Remembered grind settings are changed only by the explicit editor.
     * The next pack remains sealed until it is actually used.
     */
    private suspend fun planInventoryUpdatesForBrew(state: BrewUiState, selectedId: Long?): BrewInventoryPlan {
        val bagId = selectedId ?: return BrewInventoryPlan(emptyList(), null)
        val bag = coffeeBagRepository?.getBagByIdOnce(bagId)
            ?: return BrewInventoryPlan(emptyList(), null)

        var updated = bag
        if (bag.status == "SEALED") {
            updated = updated.copy(status = "OPEN", openedDate = System.currentTimeMillis())
        }
        if (updated.weightG != null) {
            val newWeight = (updated.weightG - state.coffeeG).coerceAtLeast(0f)
            updated = updated.copy(weightG = newWeight)
            if (newWeight <= 0f && updated.status == "OPEN") {
                updated = updated.copy(status = "FINISHED")
            }
        }

        val bagUpdates = mutableListOf<CoffeeBagEntity>()
        if (updated != bag) bagUpdates += updated

        var rotatedToBagId: Long? = null
        if (updated.status == "FINISHED" && bag.status != "FINISHED") {
            // Exclude the just-depleted bag: writes are deferred to the transaction,
            // so the lookup still sees this bag's pre-update (possibly SEALED) row and
            // must not rotate selection back onto the bag we are finishing.
            val nextBag = updated.coffeeId?.let { coffeeBagRepository?.findNextPack(it, bag.id) }
                ?.takeIf { it.id != bag.id }
            if (nextBag != null) {
                rotatedToBagId = nextBag.id
            }
        }
        return BrewInventoryPlan(bagUpdates, rotatedToBagId)
    }

    private suspend fun scheduleRatingReminderIfEnabled(brewLogId: Long, method: BrewMethod) {
        val scheduler = ratingReminderScheduler ?: return
        // Pref is opt-in; respect the user's choice even if the scheduler is wired.
        val prefs = userPreferencesRepository?.userPreferences?.first() ?: return
        if (!prefs.ratingReminderEnabled) return
        scheduler.scheduleReminder(brewLogId = brewLogId, methodLabel = method.displayName)
    }

    private fun cancelRatingReminder(brewLogId: Long) {
        ratingReminderScheduler?.cancelReminder(brewLogId)
    }

    fun saveBrewWithRating(
        rating: Float,
        descriptors: List<String>,
        notes: String,
    ) {
        val repository = brewLogRepository ?: return
        val logId = lastLoggedBrewId ?: return
        viewModelScope.launch {
            repository.updateRating(logId, rating, notes.takeIf { it.isNotBlank() })
            cancelRatingReminder(logId)
            if (descriptors.isNotEmpty()) {
                val tags = descriptors.map { descriptor ->
                    FlavorTagEntity(brewLogId = logId, descriptor = descriptor)
                }
                repository.insertFlavorTags(tags)
            }
            lastLoggedBrewId = null
        }
    }

    fun saveRatingForLog(
        logId: Long,
        rating: Float,
        descriptors: List<String>,
        notes: String,
    ) {
        val repository = brewLogRepository ?: return
        viewModelScope.launch {
            repository.updateRating(logId, rating, notes.takeIf { it.isNotBlank() })
            cancelRatingReminder(logId)
            if (descriptors.isNotEmpty()) {
                val tags = descriptors.map { descriptor ->
                    FlavorTagEntity(brewLogId = logId, descriptor = descriptor)
                }
                repository.insertFlavorTags(tags)
            }
            refreshLastUnrated()
        }
    }

    fun selectBag(bagId: Long?) {
        val bag = _coffeeBags.value.find { it.id == bagId }
        if (bagId != null && bag?.isBrewable() != true) return
        rememberedBagIds[_uiState.value.isDecafBrew] = _selectedBagId.value
        _selectedBagId.value = bagId
        temporaryGrind = null
        if (bag != null) rememberedBagIds[bag.isDecaf] = bagId
        _uiState.update { it.copy(manualDecafOverride = if (bag == null) it.isDecafBrew else null) }
        recalculate()
    }

    /**
     * Selection is reversible browsing. A sealed pack opens only on confirmed use.
     */
    fun selectBagForBrewing(bagId: Long) {
        selectBag(bagId)
    }

    fun clearGrindError() {
        _uiState.update { it.copy(preparedGrind = it.preparedGrind.copy(error = null)) }
    }

    fun saveGrindSetting(input: String, scope: GrindSaveScope) {
        val state = _uiState.value
        if (state.preparedGrind.isSaving) return
        val result = state.grindResult as? GrindResult.Specific ?: return
        val value = GrindMemoryResolver.parse(input, result.grinder, System.currentTimeMillis())
        if (value == null || scope !in state.preparedGrind.availableScopes) {
            _uiState.update { it.copy(preparedGrind = it.preparedGrind.copy(error = GrindInputError.INVALID_FORMAT)) }
            return
        }
        val context = GrindContext(result.grinder.id, state.method.name, state.filterType?.name.orEmpty())
        val bag = _coffeeBags.value.find { it.id == _selectedBagId.value }
        val owner = when (scope) {
            GrindSaveScope.BREW -> "brew"
            GrindSaveScope.PACK -> bag?.id?.toString()
            GrindSaveScope.COFFEE -> bag?.coffeeId?.toString()
            GrindSaveScope.TYPE -> GrindMemoryResolver.typeOwner(state.isDecafBrew)
        } ?: return
        val setting = RememberedGrind(scope, owner, context, value)
        if (scope == GrindSaveScope.BREW) {
            temporaryGrind = setting
            acknowledgeGrindSave()
            return
        }
        _uiState.update { it.copy(preparedGrind = it.preparedGrind.copy(isSaving = true, error = null)) }
        viewModelScope.launch {
            try {
                checkNotNull(grindMemoryRepository).save(setting)
                grindSettings = grindSettings.filterNot { it.sameKey(setting) } + setting
                val current = _uiState.value
                if (current.sameGrindContext(state) && _selectedBagId.value == bag?.id) {
                    val effective = GrindMemoryResolver.resolve(
                        grindSettings, context, result.grinder, bag?.id, bag?.coffeeId, state.isDecafBrew,
                    )
                    temporaryGrind = setting.copy(scope = GrindSaveScope.BREW, owner = "brew")
                        .takeIf { effective?.value != value }
                }
                acknowledgeGrindSave()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _uiState.update { it.copy(preparedGrind = it.preparedGrind.copy(isSaving = false, error = GrindInputError.SAVE_FAILED)) }
            }
        }
    }

    @Suppress("ReturnCount") // Contextual action guards leave incompatible or absent memories untouched.
    fun removeEffectiveGrindSetting() {
        val state = _uiState.value
        if (!state.preparedGrind.canReset || state.preparedGrind.isSaving) return
        if (state.preparedGrind.source == GrindSettingSource.BREW) {
            temporaryGrind = null
            acknowledgeGrindSave()
            return
        }
        val result = state.grindResult as? GrindResult.Specific ?: return
        val bag = _coffeeBags.value.find { it.id == _selectedBagId.value }
        val context = GrindContext(result.grinder.id, state.method.name, state.filterType?.name.orEmpty())
        val resolved = GrindMemoryResolver.resolve(grindSettings, context, result.grinder, bag?.id, bag?.coffeeId, state.isDecafBrew)
            ?: return
        val scope = when (resolved.source) {
            GrindSettingSource.PACK -> GrindSaveScope.PACK
            GrindSettingSource.COFFEE -> GrindSaveScope.COFFEE
            GrindSettingSource.TYPE -> GrindSaveScope.TYPE
            else -> return
        }
        val owner = when (scope) {
            GrindSaveScope.PACK -> bag?.id?.toString()
            GrindSaveScope.COFFEE -> bag?.coffeeId?.toString()
            else -> GrindMemoryResolver.typeOwner(state.isDecafBrew)
        }
        val setting = grindSettings.firstOrNull { it.scope == scope && it.owner == owner && it.context == context } ?: return
        _uiState.update { it.copy(preparedGrind = it.preparedGrind.copy(isSaving = true, error = null)) }
        viewModelScope.launch {
            try {
                checkNotNull(grindMemoryRepository).remove(setting)
                grindSettings = grindSettings.filterNot { it.sameKey(setting) }
                acknowledgeGrindSave()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _uiState.update { it.copy(preparedGrind = it.preparedGrind.copy(isSaving = false, error = GrindInputError.SAVE_FAILED)) }
            }
        }
    }

    private fun RememberedGrind.sameKey(other: RememberedGrind): Boolean =
        scope == other.scope && owner == other.owner && context == other.context

    private fun acknowledgeGrindSave() {
        _uiState.update {
            it.copy(preparedGrind = it.preparedGrind.copy(
                isSaving = false, error = null, saveRevision = it.preparedGrind.saveRevision + 1,
            ))
        }
        recalculate()
    }

    fun clearPackAddState() {
        if (!_newPackAddState.value.isSaving) _newPackAddState.value = PackAddState()
    }

    suspend fun findCoffeeIdentitiesByBarcode(barcode: String): List<CoffeeIdentityEntity> =
        coffeeBagRepository?.findCoffeeIdentitiesByBarcode(barcode).orEmpty()

    @Suppress("LongParameterList") // One reviewed physical-pack transaction, matching the editor's explicit fields.
    fun addPackAndUse(
        coffeeId: Long?, name: String, roaster: String?, isDecaf: Boolean?, sizeG: Float,
        roastDate: Long?, opened: Boolean, remainingG: Float?, operationId: String, barcode: String? = null,
    ) {
        if (_newPackAddState.value.isSaving) return
        val validIdentity = name.isNotBlank() && operationId.isNotBlank()
        val validSize = sizeG.isFinite() && sizeG > 0
        val validRemaining = !opened || remainingG?.let { it.isFinite() && it > 0 && it <= sizeG } == true
        if (!validIdentity || !validSize || !validRemaining) {
            _newPackAddState.value = PackAddState(error = PackAddError.INVALID_DETAILS)
            return
        }
        _newPackAddState.value = PackAddState(isSaving = true)
        viewModelScope.launch {
            try {
                val repository = checkNotNull(coffeeBagRepository)
                if (coffeeId != null && repository.getCoffee(coffeeId) == null) {
                    _newPackAddState.value = PackAddState(error = PackAddError.UNKNOWN_COFFEE)
                    return@launch
                }
                val added = repository.insertBag(CoffeeBagEntity(
                    name = name.trim(), roaster = roaster?.trim()?.takeIf(String::isNotBlank),
                    isDecaf = isDecaf == true, decafStatusKnown = isDecaf != null, coffeeId = coffeeId, initialWeightG = sizeG,
                    weightG = if (opened) remainingG else sizeG, roastDate = roastDate,
                    status = if (opened) "OPEN" else "SEALED",
                    openedDate = if (opened) System.currentTimeMillis() else null,
                    scanSessionId = operationId, barcode = barcode,
                ))
                val id = if (added > 0) added else checkNotNull(repository.findByScanSessionId(operationId)).id
                val pack = checkNotNull(repository.getBagByIdOnce(id))
                _coffeeBags.update { bags -> bags.filterNot { it.id == id } + pack }
                selectBag(id)
                _newPackAddState.value = PackAddState(addedPackId = id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _newPackAddState.value = PackAddState(error = PackAddError.SAVE_FAILED)
            }
        }
    }

    fun refreshLastUnrated() {
        viewModelScope.launch {
            _lastUnratedBrew.value = brewLogRepository?.getLastUnratedLog()
        }
    }

    fun refreshInventoryAlerts() {
        _inventoryAlerts.value = InventoryAlertEngine.buildAlerts(
            bags = _coffeeBags.value,
            brewLogs = _brewLogs.value,
        )
    }

    fun quickRateBrewLog(
        logId: Long,
        rating: BrewRating,
        tasteFeedback: TasteFeedback? = rating.tasteFeedback,
    ) {
        val repository = brewLogRepository ?: return
        viewModelScope.launch {
            repository.updateRatingAndTasteFeedback(
                logId = logId,
                rating = rating.storedValue,
                tasteFeedback = tasteFeedback?.name,
            )
            cancelRatingReminder(logId)
            refreshLastUnrated()
        }
    }

    fun setDecafBrew(isDecaf: Boolean) {
        rememberedBagIds[_uiState.value.isDecafBrew] = _selectedBagId.value
        val remembered = rememberedBagIds[isDecaf]?.takeIf { id ->
            _coffeeBags.value.any { it.id == id && it.isDecaf == isDecaf && it.status != "FINISHED" &&
                (it.weightG == null || it.weightG > 0) }
        }
        _selectedBagId.value = remembered
        temporaryGrind = null
        _uiState.update { it.copy(manualDecafOverride = isDecaf) }
        recalculate()
    }

    /** Clear the manual decaf override so decaf once again follows the selected bag. */
    fun clearDecafOverride() {
        _uiState.update { it.copy(manualDecafOverride = null) }
        recalculate()
    }

    /**
     * Resolve any bag/brew decaf mismatch by adopting the bag's decaf status.
     * Equivalent to clearDecafOverride() semantically but named for the user-facing action.
     */
    fun syncDecafToBag() {
        clearDecafOverride()
    }

    fun deleteBrewLog(entity: BrewLogEntity) {
        viewModelScope.launch {
            deleteBrewLogAndWait(entity)
        }
    }

    suspend fun deleteBrewLogAndWait(entity: BrewLogEntity): Boolean {
        val repository = brewLogRepository ?: return false
        repository.deleteLog(entity)
        cancelRatingReminder(entity.id)
        return true
    }

    fun getFlavorTagsForLog(logId: Long): Flow<List<FlavorTagEntity>> {
        return brewLogRepository?.getFlavorTagsForBrewLog(logId)
            ?: flowOf(emptyList())
    }

    fun getFlavorTagsForBag(bagId: Long): Flow<List<FlavorTagEntity>> {
        return brewLogRepository?.getFlavorTagsForBag(bagId)
            ?: flowOf(emptyList())
    }

    suspend fun getBrewLogById(logId: Long): BrewLogEntity? {
        return brewLogRepository?.getLogById(logId)
    }

    /**
     * Correct the bag associated with an existing brew without changing inventory.
     * A completed brew is historical, so reassignment must not consume stock again.
     */
    suspend fun updateBrewLogBagAndWait(logId: Long, bagId: Long?): Boolean {
        val repository = brewLogRepository ?: return false
        if (bagId != null && _coffeeBags.value.none { it.id == bagId }) return false
        repository.updateCoffeeBag(logId, bagId)
        return true
    }

    suspend fun updateBrewLogMeasurementsAndWait(
        logId: Long,
        waterInputG: Float?,
        beverageOutputG: Float?,
    ): Boolean {
        val repository = brewLogRepository ?: return false
        if (!validBrewMeasurementPair(waterInputG, beverageOutputG)) return false
        val log = repository.getLogById(logId) ?: return false
        if (BrewLogMeasurementContextResolver.resolve(log) == null) return false
        return repository.updateMeasurements(
            logId = logId,
            waterInputG = waterInputG,
            beverageOutputG = beverageOutputG,
        )
    }

    private fun validBrewMeasurementPair(
        waterInputG: Float?,
        beverageOutputG: Float?,
    ): Boolean = when {
        waterInputG == null && beverageOutputG == null -> true
        waterInputG == null || beverageOutputG == null -> false
        else -> waterInputG.isFinite() &&
            beverageOutputG.isFinite() &&
            waterInputG > 0f &&
            beverageOutputG > 0f &&
            beverageOutputG <= waterInputG
    }

    fun updateBrewLogFeedback(
        logId: Long,
        rating: Float?,
        notes: String?,
        tasteFeedback: String?,
        descriptors: List<String>,
    ) {
        viewModelScope.launch {
            updateBrewLogFeedbackAndWait(logId, rating, notes, tasteFeedback, descriptors)
        }
    }

    suspend fun updateBrewLogFeedbackAndWait(
        logId: Long,
        rating: Float?,
        notes: String?,
        tasteFeedback: String?,
        descriptors: List<String>,
    ): Boolean {
        val repository = brewLogRepository ?: return false
        val tags = descriptors.map { descriptor ->
            FlavorTagEntity(brewLogId = logId, descriptor = descriptor)
        }
        repository.updateFeedback(
            logId = logId,
            rating = rating,
            notes = notes?.takeIf { it.isNotBlank() },
            tasteFeedback = tasteFeedback,
            flavorTags = tags,
        )
        if (rating != null) {
            cancelRatingReminder(logId)
        }
        return true
    }

    /**
     * Plain bundle of [addCoffeeBag] input fields. Bundling avoids tripping
     * detekt's [LongParameterList] on the public setter while keeping every
     * field explicit at call sites. All optional fields default to null so
     * tests can construct minimal bags with just a name.
     */
    data class CoffeeBagInput(
        val name: String,
        val roaster: String? = null,
        val origin: String? = null,
        val region: String? = null,
        val farm: String? = null,
        val altitude: String? = null,
        val roastLevel: String? = null,
        val processType: String? = null,
        val variety: String? = null,
        val tastingNotes: String? = null,
        val roastDate: Long? = null,
        val expiryDate: Long? = null,
        val openedDate: Long? = null,
        val barcode: String? = null,
        val weightG: Float? = null,
        val priceAmount: Float? = null,
        val priceCurrency: String? = "USD",
        val notes: String? = null,
        val isDecaf: Boolean? = null,
        val decafProcess: String? = null,
        val photoUri: String? = null,
        val photoUris: String? = null,
        val traceabilityUrl: String? = null,
        val scanSessionId: String? = null,
        val status: String = "SEALED",
        val coffeeId: Long? = null,
    )

    data class ScannedBagInsertResult(
        val bagId: Long,
        val wasInserted: Boolean,
    )

    fun addCoffeeBag(input: CoffeeBagInput, onBagAdded: ((Long) -> Unit)? = null) {
        val repository = coffeeBagRepository ?: return
        viewModelScope.launch {
            val newId = insertCoffeeBag(input, repository).bagId
            onBagAdded?.invoke(newId)
        }
    }

    suspend fun addCoffeeBagAndAwait(input: CoffeeBagInput): Long {
        val repository = checkNotNull(coffeeBagRepository) {
            "Coffee bag repository is unavailable"
        }
        return insertCoffeeBag(input, repository).bagId
    }

    internal suspend fun addBagToSavedCoffee(input: CoffeeBagInput, owner: SavedCoffeeBagOwner): Long =
        insertCoffeeBag(input, checkNotNull(coffeeBagRepository), owner).bagId

    suspend fun addScannedCoffeeBagAndAwait(
        input: CoffeeBagInput,
        scanSessionId: String,
    ): ScannedBagInsertResult {
        val repository = checkNotNull(coffeeBagRepository) {
            "Coffee bag repository is unavailable"
        }
        return insertCoffeeBag(input.copy(scanSessionId = scanSessionId), repository)
    }

    suspend fun findScannedCoffeeBagId(scanSessionId: String): Long? =
        coffeeBagRepository?.findByScanSessionId(scanSessionId)?.id

    suspend fun findCoffeeBagById(id: Long): CoffeeBagEntity? =
        coffeeBagRepository?.getBagById(id)?.first()

    @Synchronized
    fun beginScannedBagSave(scanSessionId: String): Boolean =
        activeScannedBagSaves.add(scanSessionId)

    @Synchronized
    fun finishScannedBagSave(scanSessionId: String) {
        activeScannedBagSaves.remove(scanSessionId)
    }

    private fun reconcilePendingScannedBagSaves() {
        val app = application ?: return
        val repository = coffeeBagRepository ?: return
        viewModelScope.launch(Dispatchers.IO) {
            ScanPhotoStorage.recoverInterruptedPermanentReplacements(app)
            ScanPhotoStorage.reconcilePendingBagPhotoDeletions(app) { bagId ->
                repository.getBagById(bagId).first()?.toPhotoOwnership()
            }
            val protectedBeforeReconciliation = if (useWorkManager) {
                awaitBagExtractionStartupRecovery(app)
            } else {
                emptySet()
            }
            val protectedDraftUris = BagDraftStore.readActive(app).flatMap { it.photoUris }.toSet()
            val protectedStagedUris = protectedBeforeReconciliation + protectedDraftUris + if (useWorkManager) {
                BagExtractionScheduler.protectedStagedPhotoUris(app)
            } else {
                emptySet()
            }
            ScanPhotoStorage.deleteExpiredStagedCaptures(
                context = app,
                protectedStagedUris = protectedStagedUris,
            )
            ScanPhotoStorage.pendingSaveSessions(app).forEach { sessionId ->
                if (!beginScannedBagSave(sessionId)) return@forEach
                try {
                    val currentOwner = runCatching {
                        repository.findByScanSessionId(sessionId)
                    }.onFailure { error ->
                        Tracebox.log.error(
                            error,
                            BrewViewModelTraceboxTemplates.COULD_NOT_VERIFY_PENDING_SCAN_PHOTO_OWNERSHIP,
                        )
                    }.getOrElse {
                        return@forEach
                    }
                    if (currentOwner != null ||
                        ScanPhotoStorage.deletePermanentPhotosForSession(app, sessionId)
                    ) {
                        ScanPhotoStorage.clearPendingSave(app, sessionId)
                    } else {
                        Tracebox.log.warn(
                            BrewViewModelTraceboxTemplates.COULD_NOT_DURABLY_REMOVE_UNOWNED_SCAN_PHOTOS,
                        )
                    }
                } finally {
                    finishScannedBagSave(sessionId)
                }
            }
        }
    }

    private suspend fun awaitBagExtractionStartupRecovery(app: Application): Set<String> =
        bagExtractionStartupRecovery?.invoke()
            ?: BagExtractionScheduler.reconcilePersistedState(app)

    private suspend fun insertCoffeeBag(
        input: CoffeeBagInput,
        repository: CoffeeBagRepository,
        owner: SavedCoffeeBagOwner? = null,
    ): ScannedBagInsertResult {
        val normalizedBarcode = BarcodeInsights.normalizeBarcode(input.barcode)
            ?: input.barcode?.trim()?.takeIf { it.isNotBlank() }
        val locale = Locale.getDefault()
        val entity = CoffeeMetadataNormalizer.applyToBagEntity(
            CoffeeBagEntity(
                name = input.name,
                roaster = input.roaster,
                origin = input.origin,
                region = input.region,
                farm = input.farm,
                altitude = input.altitude,
                roastLevel = input.roastLevel,
                processType = input.processType,
                variety = input.variety,
                tastingNotes = input.tastingNotes,
                roastDate = input.roastDate,
                expiryDate = input.expiryDate,
                openedDate = input.openedDate,
                barcode = normalizedBarcode,
                weightG = input.weightG,
                initialWeightG = input.weightG,
                priceAmount = input.priceAmount,
                priceCurrency = input.priceCurrency,
                notes = input.notes,
                isDecaf = input.isDecaf == true,
                decafStatusKnown = input.isDecaf != null,
                decafProcess = input.decafProcess?.takeIf { input.isDecaf == true },
                photoUri = input.photoUri,
                photoUris = input.photoUris,
                traceabilityUrl = input.traceabilityUrl,
                scanSessionId = input.scanSessionId,
                status = input.status,
                coffeeId = input.coffeeId,
            ),
            origin = input.origin,
            region = input.region,
            roastLevel = input.roastLevel,
            processType = input.processType,
            variety = input.variety,
            tastingNotes = input.tastingNotes,
            locale = locale,
        )
        val newId = repository.insertBag(entity, owner)
        val insertResult = if (newId == -1L && input.scanSessionId != null) {
            val existing = checkNotNull(repository.findByScanSessionId(input.scanSessionId)) {
                "Scan-session insert was ignored without an existing coffee bag"
            }
            ScannedBagInsertResult(bagId = existing.id, wasInserted = false)
        } else {
            check(newId != -1L) { "Coffee bag insert was ignored" }
            ScannedBagInsertResult(bagId = newId, wasInserted = true)
        }

        // Learn barcode→roaster mapping for future scans
        val stemDao = userBarcodeStemDao
        val canLearnBarcodeStem = stemDao != null &&
            normalizedBarcode != null &&
            input.roaster != null
        if (insertResult.wasInserted && canLearnBarcodeStem) {
            viewModelScope.launch {
                try {
                    BarcodeInsights.learnStem(normalizedBarcode, input.roaster, stemDao)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Tracebox.log.error(error, BrewViewModelTraceboxTemplates.FAILED_TO_LEARN_BARCODE_STEM_AFTER_SAVING)
                }
            }
        }
        if (insertResult.wasInserted) loadKnownFieldValues()
        return insertResult
    }

    fun updateCoffeeBag(entity: CoffeeBagEntity) {
        viewModelScope.launch {
            updateCoffeeBagAndWait(entity)
        }
    }

    suspend fun updateCoffeeBagAndWait(entity: CoffeeBagEntity): Boolean {
        val repository = coffeeBagRepository ?: return false
        val normalizedBarcode = BarcodeInsights.normalizeBarcode(entity.barcode)
            ?: entity.barcode?.trim()?.takeIf { it.isNotBlank() }
        val locale = Locale.getDefault()
        repository.updateBag(
            CoffeeMetadataNormalizer.applyToBagEntity(
                bag = entity.copy(barcode = normalizedBarcode),
                origin = entity.origin,
                region = entity.region,
                roastLevel = entity.roastLevel,
                processType = entity.processType,
                variety = entity.variety,
                tastingNotes = entity.tastingNotes,
                locale = locale,
            ),
        )
        loadKnownFieldValues()
        return true
    }

    fun deleteCoffeeBag(entity: CoffeeBagEntity) {
        viewModelScope.launch {
            deleteCoffeeBagAndWait(entity)
        }
    }

    suspend fun deleteCoffeeBagAndWait(entity: CoffeeBagEntity): Boolean {
        val repository = coffeeBagRepository ?: return false
        val app = application
        val deletion = PendingBagPhotoDeletion(
            deletionId = entity.id.toString(),
            bagId = entity.id,
            sessionId = entity.scanSessionId,
            photoUrisCsv = listOfNotNull(entity.photoUris, entity.photoUri)
                .joinToString(",")
                .takeIf(String::isNotBlank),
        )
        return commitDeletionWithDeferredCleanup(
            markCleanupPending = {
                app?.let { ScanPhotoStorage.markBagPhotoDeletionPending(it, deletion) }
            },
            deleteRecord = {
                repository.deleteBag(entity)
                loadKnownFieldValues()
            },
            cleanupPhotos = {
                app == null || ScanPhotoStorage.deleteUnreferencedPermanentBagPhotos(
                    context = app,
                    deletion = deletion,
                    currentOwnership = repository.getBagById(entity.id).first()?.toPhotoOwnership(),
                )
            },
            clearCleanupPending = {
                app?.let {
                    ScanPhotoStorage.clearPendingBagPhotoDeletion(it, deletion.deletionId)
                }
            },
            onCleanupFailure = { error ->
                if (error != null) {
                    Tracebox.log.error(
                        error,
                        BrewViewModelTraceboxTemplates.COFFEE_BAG_PHOTO_CLEANUP_DEFERRED_JOURNAL_RETAINED,
                    )
                } else {
                    Tracebox.log.warn(BrewViewModelTraceboxTemplates.COFFEE_BAG_PHOTO_CLEANUP_DEFERRED_JOURNAL_RETAINED)
                }
            },
        )
    }

    fun updateBagStatus(bagId: Long, status: String) {
        val repository = coffeeBagRepository ?: return
        val bag = _coffeeBags.value.find { it.id == bagId } ?: return
        viewModelScope.launch {
            repository.updateBag(bag.copy(status = status))
        }
    }

    fun adjustBagWeight(bagId: Long, newWeightG: Float) {
        val repository = coffeeBagRepository ?: return
        val bag = _coffeeBags.value.find { it.id == bagId } ?: return
        viewModelScope.launch {
            var updated = bag.copy(weightG = newWeightG.coerceAtLeast(0f))
            if (updated.initialWeightG == null && newWeightG > 0f) {
                updated = updated.copy(initialWeightG = newWeightG)
            }
            if (newWeightG <= 0f && updated.status == "OPEN") {
                updated = updated.copy(status = "FINISHED")
            }
            repository.updateBag(updated)
        }
    }

    fun logCoffeeUse(
        bagId: Long,
        amountG: Float,
        onResult: (CoffeeUsageLogResult) -> Unit,
    ) {
        val repository = coffeeUsageRepository
        if (repository == null) {
            onResult(CoffeeUsageLogResult.Failed)
            return
        }
        viewModelScope.launch {
            val result = try {
                repository.logUse(bagId = bagId, amountG = amountG)
            } catch (error: Exception) {
                Tracebox.log.error(error, BrewViewModelTraceboxTemplates.FAILED_TO_LOG_COFFEE_USE)
                CoffeeUsageLogResult.Failed
            }
            onResult(result)
        }
    }

    fun undoCoffeeUse(
        logged: CoffeeUsageLogResult.Logged,
        onResult: (Boolean) -> Unit = {},
    ) {
        val repository = coffeeUsageRepository
        if (repository == null) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val undone = try {
                repository.undo(logged)
            } catch (error: Exception) {
                Tracebox.log.error(error, BrewViewModelTraceboxTemplates.FAILED_TO_UNDO_COFFEE_USE)
                false
            }
            onResult(undone)
        }
    }

    fun findBagByBarcode(barcode: String, onResult: (CoffeeBagEntity?) -> Unit) {
        val repository = coffeeBagRepository ?: run {
            onResult(null)
            return
        }
        viewModelScope.launch {
            val rawBarcode = barcode.trim().takeIf { it.isNotBlank() }
            val normalizedBarcode = BarcodeInsights.normalizeBarcode(rawBarcode)
            val result = when {
                rawBarcode == null -> null
                normalizedBarcode != null && normalizedBarcode != rawBarcode -> {
                    repository.findByBarcode(normalizedBarcode)
                        ?: repository.findByBarcode(rawBarcode)
                }
                normalizedBarcode != null -> repository.findByBarcode(normalizedBarcode)
                else -> repository.findByBarcode(rawBarcode)
            }
            onResult(result)
        }
    }

    fun processNewBagPhotos(
        photosCsv: String,
        knownFieldValues: KnownFieldValues = _knownFieldValues.value,
        deliverInBackground: Boolean = false,
        sessionId: String = DEFAULT_BAG_PHOTO_SESSION_ID,
        reviewContext: BagReviewContext = BagReviewContext.addNew(),
    ) {
        val generationId = startNewBagExtractionGeneration(sessionId)
        bagPhotoSkipRequested = false
        bagAnalysisBackgrounded = deliverInBackground
        _bagPhotoProgress.value = null

        val photoUriList = photosCsv.split(",").map(String::trim).filter(String::isNotBlank)
        application?.let { app ->
            BagDraftStore.ensure(
                context = app,
                sessionId = sessionId,
                photoUris = photoUriList,
                reviewContext = reviewContext,
                preference = latestRecognitionPreference,
            )
            BagDraftStore.beginGeneration(app, sessionId, generationId)
        }
        cancelBagPhotoProcessJob()
        bagPhotoLlmDeferred?.cancel()
        bagPhotoLlmDeferred = null
        if (_bagPhotoResult.value?.sessionId == sessionId) {
            _bagPhotoResult.value = null
        }
        if (_bagPhotoRetryResult.value?.sessionId == sessionId) {
            _bagPhotoRetryResult.value = null
        }
        if (photoUriList.isEmpty()) {
            val emptyResult = completeEmptyBagPhotoDraft(sessionId, generationId)
            recordBagScanLifecycle(
                ScanLifecycleDiagnostic(
                    context = bagScanDiagnosticContext(sessionId, generationId, null, photosCsv, reviewContext),
                    event = ScanLifecycleEvent.COMPLETED,
                    outcome = ScanDiagnosticOutcome.NO_RESULT,
                    failure = ScanDiagnosticFailure.NO_PHOTOS,
                ),
            )
            _bagPhotoResult.value = BagPhotoSessionResult(
                sessionId = sessionId,
                result = emptyResult,
                generationId = generationId,
                reviewContext = reviewContext,
                requiresInventoryBackStack = deliverInBackground,
            )
            return
        }
        _bagAnalysisPreview.value = BagAnalysisPreview(
            result = BagPhotoProcessingResult(capturedPhotoUris = photosCsv),
            progress = null,
        )

        val retryContext = BagPhotoLlmRetryContext(
            sessionId = sessionId,
            generationId = generationId,
            photosCsv = photosCsv,
            photoUriList = photoUriList,
            knownFieldValues = knownFieldValues,
            reviewContext = reviewContext,
        )
        bagPhotoLlmRetryContexts[sessionId] = retryContext
        if (useWorkManager) {
            enqueueBagExtraction(
                context = retryContext,
                runLlm = true,
                notifyOnCompletion = deliverInBackground,
            )
            return
        }
        activeBagExtractionSessionId = sessionId
        activeBagExtractionGenerationId = generationId
        activeBagExtractionReviewContext = reviewContext
        runBagPhotoProcessingInViewModel(retryContext, runLlm = !bagPhotoSkipRequested)
    }

    private fun completeEmptyBagPhotoDraft(sessionId: String, generationId: String): BagPhotoProcessingResult {
        bagPhotoLlmRetryContexts.remove(sessionId)
        val emptyResult = BagPhotoProcessingResult(capturedPhotoUris = "")
        application?.let { app ->
            BagDraftStore.applyResult(
                context = app,
                sessionId = sessionId,
                generationId = generationId,
                workId = null,
                result = emptyResult,
                terminal = true,
            )
        }
        _bagAnalysisPreview.value = null
        return emptyResult
    }

    fun ensureBagDraft(
        sessionId: String,
        photosCsv: String,
        reviewContext: BagReviewContext,
    ) {
        val app = application ?: return
        BagDraftStore.ensure(
            context = app,
            sessionId = sessionId,
            photoUris = photosCsv.split(',').map(String::trim).filter(String::isNotBlank),
            reviewContext = reviewContext,
            preference = latestRecognitionPreference,
        )
    }

    fun enableLabelRecognition() {
        latestRecognitionPreference = RecognitionPreference.ENABLED
        _recognitionPreference.value = RecognitionPreference.ENABLED
        (application as? com.adsamcik.starlitcoffee.StarlitCoffeeApp)
            ?.enableMindlayerForCurrentSession()
        viewModelScope.launch {
            userPreferencesRepository?.updateLabelRecognitionPreference(RecognitionPreference.ENABLED)
        }
    }

    fun disableLabelRecognition() {
        latestRecognitionPreference = RecognitionPreference.DISABLED
        _recognitionPreference.value = RecognitionPreference.DISABLED
        (application as? com.adsamcik.starlitcoffee.StarlitCoffeeApp)
            ?.disableMindlayerForCurrentSession()
        viewModelScope.launch {
            userPreferencesRepository?.updateLabelRecognitionPreference(RecognitionPreference.DISABLED)
        }
    }

    private fun startNewBagExtractionGeneration(sessionId: String): String {
        val app = application
        val previousWorkId = if (app != null && useWorkManager) {
            BagExtractionScheduler.workIdForSession(app, sessionId)
                ?: bagExtractionWorkIdsBySession[sessionId]
        } else {
            bagExtractionWorkIdsBySession[sessionId]
        }
        if (previousWorkId != null) {
            if (app != null && useWorkManager) {
                BagExtractionScheduler.cancel(app, previousWorkId)
                markBagExtractionReviewAccepted(previousWorkId)
            } else {
                forgetBagExtractionSession(previousWorkId)
            }
            bagExtractionWorkIdsBySession.remove(sessionId, previousWorkId)
        }
        if (activeBagExtractionSessionId == sessionId) {
            cancelBagPhotoProcessJob()
            bagExtractionObserverJob?.cancel()
            bagPhotoLlmDeferred?.cancel()
            bagPhotoProcessJob = null
            bagExtractionObserverJob = null
            bagPhotoLlmDeferred = null
            activeBagExtractionWorkId = null
            activeBagExtractionSessionId = null
            activeBagExtractionGenerationId = null
            activeBagExtractionReviewContext = null
        }
        val generationId = UUID.randomUUID().toString()
        rememberLatestBagExtractionGeneration(sessionId, generationId)
        app?.let { BagDraftStore.beginGeneration(it, sessionId, generationId) }
        return generationId
    }

    private fun rememberLatestBagExtractionGeneration(sessionId: String, generationId: String) {
        bagExtractionGenerationsBySession[sessionId] = generationId
        application?.takeIf { useWorkManager }?.let { app ->
            BagExtractionScheduler.rememberLatestGeneration(app, sessionId, generationId)
        }
    }

    private fun isLatestBagExtractionGeneration(sessionId: String, generationId: String): Boolean {
        val app = application
        return if (app != null && useWorkManager) {
            BagExtractionScheduler.isLatestGeneration(app, sessionId, generationId)
        } else {
            bagExtractionGenerationsBySession[sessionId] == generationId
        }
    }

    private fun restoreActiveBagExtraction(
        workId: String,
        sessionId: String,
        generationId: String,
        reviewContext: BagReviewContext?,
    ) {
        activeBagExtractionWorkId = workId
        activeBagExtractionSessionId = sessionId
        activeBagExtractionGenerationId = generationId
        activeBagExtractionReviewContext = reviewContext
        bagExtractionWorkIdsBySession[sessionId] = workId
        bagExtractionGenerationsBySession[sessionId] = generationId
        observeBagExtractionWork(workId, sessionId, generationId)
    }

    private fun enqueueBagExtraction(
        context: BagPhotoLlmRetryContext,
        runLlm: Boolean,
        notifyOnCompletion: Boolean = false,
    ) {
        val app = requireNotNull(application)
        val previousWorkId = activeBagExtractionWorkId
        if (previousWorkId != null) {
            if (activeBagExtractionSessionId == context.sessionId) {
                BagExtractionScheduler.cancel(app, previousWorkId)
            } else {
                BagExtractionScheduler.requestCompletionNotification(
                    app,
                    previousWorkId,
                )
            }
        }
        activeBagExtractionSessionId = context.sessionId
        activeBagExtractionGenerationId = context.generationId
        activeBagExtractionReviewContext = context.reviewContext
        viewModelScope.launch {
            try {
                val workId = BagExtractionScheduler.enqueue(
                    context = app,
                    photoUrisCsv = context.photosCsv,
                    knownValuesJson = context.knownFieldValues.encodeToJson(),
                    runLlm = runLlm,
                    sessionId = context.sessionId,
                    generationId = context.generationId,
                    reviewContext = context.reviewContext,
                    notifyOnCompletion = notifyOnCompletion,
                )
                if (!isLatestBagExtractionGeneration(context.sessionId, context.generationId)) {
                    BagExtractionScheduler.cancel(app, workId)
                    return@launch
                }
                activeBagExtractionWorkId = workId
                activeBagExtractionSessionId = context.sessionId
                activeBagExtractionGenerationId = context.generationId
                activeBagExtractionReviewContext = context.reviewContext
                bagExtractionWorkIdsBySession[context.sessionId] = workId
                BagDraftStore.attachWork(app, context.sessionId, context.generationId, workId)
                rememberBagExtractionSession(workId, context.sessionId)
                observeBagExtractionWork(workId, context.sessionId, context.generationId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Tracebox.log.error(error, BrewViewModelTraceboxTemplates.COULD_NOT_ENQUEUE_BAG_EXTRACTION)
                if (isLatestBagExtractionGeneration(context.sessionId, context.generationId)) {
                    deliverBagPhotoFailure(
                        workId = IN_MEMORY_WORK_ID,
                        result = BagPhotoProcessingResult(
                            capturedPhotoUris = context.photosCsv,
                            llmStatus = LlmEnrichmentStatus.UNAVAILABLE,
                        ),
                        sessionId = context.sessionId,
                        generationId = context.generationId,
                        reviewContext = context.reviewContext,
                    )
                }
            }
        }
    }

    private fun runBagPhotoProcessingInViewModel(
        context: BagPhotoLlmRetryContext,
        runLlm: Boolean,
    ) {
        cancelBagPhotoProcessJob()
        activeBagExtractionSessionId = context.sessionId
        activeBagExtractionGenerationId = context.generationId
        activeBagExtractionReviewContext = context.reviewContext
        bagPhotoProcessJob = viewModelScope.launch {
            val telemetry = BagScanRunTelemetry(context.diagnosticContext(), aiRequested = runLlm)
            telemetry.start()
            val result = try {
                withContext(Dispatchers.IO + telemetry.identity) {
                    runCancellableLlmEnrichment(
                        photoUris = context.photoUriList,
                        knownFieldValues = context.knownFieldValues,
                        runLlm = runLlm,
                        onProgress = { progress ->
                            telemetry.progress(progress)
                            updateBagPhotoProgress(progress)
                        },
                        onPartialResult = { partialResult ->
                            telemetry.partial(partialResult)
                            updateBagAnalysisPreview(
                                partialResult.copy(capturedPhotoUris = context.photosCsv),
                            )
                        },
                    )
                }
            } catch (error: CancellationException) {
                telemetry.cancel()
                throw error
            } catch (error: Exception) {
                telemetry.finish(BagPhotoProcessingResult(), successful = false)
                throw error
            }
            if (isLatestBagExtractionGeneration(context.sessionId, context.generationId)) {
                telemetry.finish(result, successful = true)
            } else {
                telemetry.cancel()
            }
            bagPhotoLlmRetryContexts[context.sessionId] = context
            deliverBagPhotoResult(
                result = result.copy(capturedPhotoUris = context.photosCsv),
                sessionId = context.sessionId,
                generationId = context.generationId,
                reviewContext = context.reviewContext,
            )
        }
    }

    /**
     * Delivers a finished bag-photo result. In the normal foreground flow it is
     * pushed into [bagPhotoResult] (which the bag screen observes to open the
     * form). When the user sent the analysis to the background it is stashed in
     * [completedBackgroundResult] and a notification is posted instead, so the
     * form opens only when the user taps it.
     */
    private fun deliverBagPhotoResult(
        result: BagPhotoProcessingResult,
        workId: String = IN_MEMORY_WORK_ID,
        sessionId: String = activeBagExtractionSessionId ?: workId,
        generationId: String = activeBagExtractionGenerationId ?: workId,
        reviewContext: BagReviewContext? = activeBagExtractionReviewContext,
    ) {
        val durableDraftAcceptsResult = application?.let { app ->
            val draft = BagDraftStore.read(app, sessionId)
            draft == null || BagDraftStore.isAcceptingResult(app, sessionId, generationId)
        } ?: true
        if (!isLatestBagExtractionGeneration(sessionId, generationId) || !durableDraftAcceptsResult) {
            if (workId != IN_MEMORY_WORK_ID) markBagExtractionReviewAccepted(workId)
            return
        }
        application?.let { app ->
            BagDraftStore.applyResult(
                context = app,
                sessionId = sessionId,
                generationId = generationId,
                workId = workId.takeUnless { it == IN_MEMORY_WORK_ID },
                result = result,
                terminal = true,
            )
        }
        restoreBagPhotoRetryContext(result, sessionId, generationId, reviewContext)
        if (bagPhotoRetrySessionId == sessionId) {
            completeBagPhotoRetry(result, sessionId, generationId, workId, reviewContext)
            return
        }
        _bagPhotoProgress.value = null
        _bagAnalysisPreview.value = null
        val managedApp = application?.takeIf {
            useWorkManager && workId != IN_MEMORY_WORK_ID
        }
        val completionNotificationRequested = managedApp?.let {
            BagExtractionScheduler.isCompletionNotificationRequested(it, workId)
        } ?: false
        if (bagAnalysisBackgrounded || completionNotificationRequested) {
            bagAnalysisBackgrounded = false
            when (
                postBagAnalysisNotification(managedApp, workId) {
                    bagAnalysisNotifier.notifyComplete(
                        workId,
                        result.fieldEvidence["name"]?.value,
                        reviewContext,
                    )
                }
            ) {
                NotificationPostResult.POSTED, NotificationPostResult.CLAIMED_BY_OTHER -> {
                    _completedBackgroundResult.value = BagPhotoSessionResult(
                        sessionId = sessionId,
                        result = result,
                        workId = workId,
                        generationId = generationId,
                        reviewContext = reviewContext,
                        requiresInventoryBackStack = true,
                    )
                }
                NotificationPostResult.UNAVAILABLE -> {
                // A user-disabled notification channel cannot be overridden.
                // Keep the completed review reachable in-app instead of hiding it.
                    if (managedApp != null) {
                        enqueuePendingBagReview(workId, reviewContext)
                        loadNextPendingBagReview()
                    } else {
                        _bagPhotoResult.value = BagPhotoSessionResult(
                            sessionId = sessionId,
                            result = result,
                            workId = workId,
                            generationId = generationId,
                            reviewContext = reviewContext,
                            requiresInventoryBackStack = true,
                        )
                    }
                }
            }
        } else {
            _bagPhotoResult.value = BagPhotoSessionResult(
                sessionId = sessionId,
                result = result,
                workId = workId,
                generationId = generationId,
                reviewContext = reviewContext,
            )
        }
    }

    private fun deliverBagPhotoFailure(
        workId: String,
        result: BagPhotoProcessingResult = BagPhotoProcessingResult(
            capturedPhotoUris = _bagAnalysisPreview.value?.result?.capturedPhotoUris,
            llmStatus = LlmEnrichmentStatus.UNAVAILABLE,
        ),
        sessionId: String = activeBagExtractionSessionId ?: workId,
        generationId: String = activeBagExtractionGenerationId ?: workId,
        reviewContext: BagReviewContext? = activeBagExtractionReviewContext,
    ) {
        val durableDraftAcceptsResult = application?.let { app ->
            val draft = BagDraftStore.read(app, sessionId)
            draft == null || BagDraftStore.isAcceptingResult(app, sessionId, generationId)
        } ?: true
        if (!isLatestBagExtractionGeneration(sessionId, generationId) || !durableDraftAcceptsResult) {
            if (workId != IN_MEMORY_WORK_ID) markBagExtractionReviewAccepted(workId)
            return
        }
        val resolvedResult = if (result.capturedPhotoUris == null) {
            result.copy(capturedPhotoUris = bagPhotoLlmRetryContexts[sessionId]?.photosCsv)
        } else {
            result
        }
        application?.let { app ->
            BagDraftStore.applyResult(
                context = app,
                sessionId = sessionId,
                generationId = generationId,
                workId = workId.takeUnless { it == IN_MEMORY_WORK_ID },
                result = resolvedResult,
                terminal = true,
            )
        }
        restoreBagPhotoRetryContext(resolvedResult, sessionId, generationId, reviewContext)
        if (bagPhotoRetrySessionId == sessionId) {
            completeBagPhotoRetry(resolvedResult, sessionId, generationId, workId, reviewContext)
            return
        }
        _bagPhotoProgress.value = null
        _bagAnalysisPreview.value = null
        val app = application
        val completionNotificationRequested = app != null &&
            BagExtractionScheduler.isCompletionNotificationRequested(app, workId)
        if (bagAnalysisBackgrounded || completionNotificationRequested) {
            bagAnalysisBackgrounded = false
            when (
                postBagAnalysisNotification(app, workId) {
                    bagAnalysisNotifier.notifyFailed(workId, reviewContext)
                }
            ) {
                NotificationPostResult.POSTED, NotificationPostResult.CLAIMED_BY_OTHER -> {
                    _completedBackgroundResult.value = BagPhotoSessionResult(
                        sessionId = sessionId,
                        result = resolvedResult,
                        workId = workId,
                        generationId = generationId,
                        reviewContext = reviewContext,
                        requiresInventoryBackStack = true,
                    )
                }
                NotificationPostResult.UNAVAILABLE -> {
                    if (app != null && workId != IN_MEMORY_WORK_ID) {
                        enqueuePendingBagReview(workId, reviewContext)
                        loadNextPendingBagReview()
                    } else {
                        _bagPhotoResult.value = BagPhotoSessionResult(
                            sessionId = sessionId,
                            result = resolvedResult,
                            workId = workId,
                            generationId = generationId,
                            reviewContext = reviewContext,
                            requiresInventoryBackStack = true,
                        )
                    }
                }
            }
        } else {
            _bagPhotoResult.value = BagPhotoSessionResult(
                sessionId = sessionId,
                result = resolvedResult,
                workId = workId,
                generationId = generationId,
                reviewContext = reviewContext,
            )
        }
    }

    private enum class NotificationPostResult {
        POSTED,
        CLAIMED_BY_OTHER,
        UNAVAILABLE,
    }

    private fun postBagAnalysisNotification(
        app: Application?,
        workId: String,
        post: () -> Boolean,
    ): NotificationPostResult {
        if (app == null || workId == IN_MEMORY_WORK_ID) {
            return if (post()) NotificationPostResult.POSTED else NotificationPostResult.UNAVAILABLE
        }
        if (BagExtractionScheduler.isCompletionNotificationDelivered(app, workId)) {
            return NotificationPostResult.POSTED
        }
        if (!BagExtractionScheduler.claimCompletionNotificationDelivery(app, workId)) {
            return NotificationPostResult.CLAIMED_BY_OTHER
        }
        return if (post()) {
            BagExtractionScheduler.markCompletionNotificationDelivered(app, workId)
            NotificationPostResult.POSTED
        } else {
            BagExtractionScheduler.releaseCompletionNotificationClaim(app, workId)
            NotificationPostResult.UNAVAILABLE
        }
    }

    internal suspend fun addOpenFoodFactsCandidates(
        candidates: MutableList<BagFieldCandidate>,
        barcode: String?,
    ): OffLookupSummary = bagPhotoExtractor.addOpenFoodFactsCandidates(candidates, barcode)

    private suspend fun runCancellableLlmEnrichment(
        photoUris: List<String>,
        knownFieldValues: KnownFieldValues,
        runLlm: Boolean,
        onProgress: (ScanProgress) -> Unit = {},
        onPartialResult: (BagPhotoProcessingResult) -> Unit = {},
    ): BagPhotoProcessingResult = bagPhotoExtractor.extract(
        photoUris = photoUris,
        knownFieldValues = knownFieldValues,
        runLlm = runLlm,
        onProgress = onProgress,
        onPartialResult = onPartialResult,
    )

    fun retryBagPhotoLlm(
        sessionId: String = activeBagExtractionSessionId ?: DEFAULT_BAG_PHOTO_SESSION_ID,
    ): Boolean {
        val previousContext = bagPhotoLlmRetryContexts[sessionId] ?: return false
        val context = previousContext.copy(
            generationId = startNewBagExtractionGeneration(sessionId),
        )
        recordBagScanLifecycle(
            ScanLifecycleDiagnostic(context.diagnosticContext(), ScanLifecycleEvent.RETRY_REQUESTED, aiRequested = true),
        )
        bagPhotoLlmRetryContexts[sessionId] = context
        bagPhotoSkipRequested = false
        bagPhotoRetrySessionId = sessionId
        _bagPhotoRetryResult.value = null
        cancelBagPhotoProcessJob()
        bagPhotoLlmDeferred?.cancel()
        bagPhotoLlmDeferred = null
        if (useWorkManager) {
            enqueueBagExtraction(context, runLlm = true)
        } else {
            runBagPhotoProcessingInViewModel(context, runLlm = true)
        }
        return true
    }

    fun processNewBagPhotos(
        photosCsv: String,
        knownRoasters: List<String>,
        knownNames: List<String>,
    ) {
        processNewBagPhotos(
            photosCsv = photosCsv,
            knownFieldValues = _knownFieldValues.value.copy(
                roasters = knownRoasters,
                names = knownNames,
            ),
        )
    }

    private fun loadKnownFieldValues() {
        val repository = coffeeBagRepository ?: run {
            _knownFieldValues.value = KnownFieldValues.EMPTY
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            val bags = repository.getAllBags().first()
            _knownFieldValues.value = buildKnownFieldValues(bags, Locale.getDefault())
        }
    }

    fun exploreApprovedQrLink(url: String, onResult: (QrCoffeeMetadata?) -> Unit) {
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    qrLinkMetadataExplorer.explore(url)
                }
                when (result) {
                    is QrLinkExploreResult.Success -> onResult(result.metadata)
                    is QrLinkExploreResult.Skipped -> onResult(null)
                }
            } catch (e: Exception) {
                Tracebox.log.error(e, BrewViewModelTraceboxTemplates.QR_LINK_EXPLORATION_FAILED)
                onResult(null)
            }
        }
    }

    private data class BagPhotoLlmRetryContext(
        val sessionId: String,
        val generationId: String,
        val photosCsv: String,
        val photoUriList: List<String>,
        val knownFieldValues: KnownFieldValues,
        val reviewContext: BagReviewContext?,
    )

    private fun BagPhotoLlmRetryContext.diagnosticContext() = bagScanDiagnosticContext(
        sessionId, generationId, null, photosCsv, reviewContext,
    )

    fun consumeBagPhotoResult(sessionId: String) {
        val consumed = _bagPhotoResult.value?.takeIf { it.sessionId == sessionId }
        if (consumed != null) {
            _bagPhotoProgress.value = null
            _bagAnalysisPreview.value = null
            _bagPhotoResult.value = null
            consumed.workId?.let(::markBagExtractionReviewAccepted)
        }
    }

    fun consumeBagPhotoRetryResult(sessionId: String) {
        val consumed = _bagPhotoRetryResult.value?.takeIf { it.sessionId == sessionId }
        if (consumed != null) {
            _bagPhotoRetryResult.value = null
            consumed.workId?.let(::markBagExtractionReviewAccepted)
        }
    }

    fun completeBagPhotoReview(sessionId: String) {
        suppressRetainedForegroundLoading = true
        retainedForegroundReviewLoaderJob?.cancel()
        retainedForegroundReviewLoaderJob = null
        try {
            consumeBagPhotoResult(sessionId)
            consumeBagPhotoRetryResult(sessionId)
            consumePendingScanReview(sessionId)
            releasePendingBagReviews(sessionId)
            releaseRetainedForegroundReviews(sessionId)
            cancelBagPhotoRetry(sessionId)
            bagPhotoLlmRetryContexts.remove(sessionId)
        } finally {
            suppressRetainedForegroundLoading = false
            loadRetainedForegroundReview()
        }
    }

    /** Close a saved draft before cancelling work so late callbacks become no-ops. */
    fun markBagDraftSaved(sessionId: String) {
        application?.let { BagDraftStore.markPhase(it, sessionId, BagDraftPhase.SAVED) }
    }

    /** Explicit discard is the only path that removes an unfinished draft. */
    fun markBagDraftDiscarded(sessionId: String) {
        application?.let { BagDraftStore.markPhase(it, sessionId, BagDraftPhase.DISCARDED) }
    }

    fun markBagDraftReviewing(sessionId: String) {
        application?.let { BagDraftStore.markPhase(it, sessionId, BagDraftPhase.REVIEWING) }
    }

    fun markBagDraftBackgrounded(sessionId: String) {
        application?.let { BagDraftStore.markPhase(it, sessionId, BagDraftPhase.BACKGROUND) }
    }

    private fun cancelBagPhotoProcessJob() {
        val job = bagPhotoProcessJob ?: return
        synchronized(cancelledBagPhotoProcessJobs) {
            cancelledBagPhotoProcessJobs += job
        }
        job.invokeOnCompletion {
            synchronized(cancelledBagPhotoProcessJobs) {
                cancelledBagPhotoProcessJobs -= job
            }
        }
        job.cancel()
    }

    internal suspend fun awaitCancelledBagPhotoProcessing() {
        val jobs = synchronized(cancelledBagPhotoProcessJobs) {
            cancelledBagPhotoProcessJobs.toList()
        }
        jobs.joinAll()
    }

    fun cancelBagPhotoRetry(sessionId: String? = null) {
        val targetSessionId = sessionId ?: bagPhotoRetrySessionId
        if (bagPhotoRetrySessionId != null && bagPhotoRetrySessionId != targetSessionId) return
        val ownsActiveWork = activeBagExtractionSessionId == targetSessionId
        if (bagPhotoRetrySessionId == targetSessionId && ownsActiveWork) {
            cancelBagPhotoProcessJob()
            bagPhotoProcessJob = null
            bagExtractionObserverJob?.cancel()
            bagExtractionObserverJob = null
            bagPhotoLlmDeferred?.cancel()
            bagPhotoLlmDeferred = null
            activeBagExtractionWorkId = null
            activeBagExtractionSessionId = null
            activeBagExtractionGenerationId = null
            activeBagExtractionReviewContext = null
        }
        if (useWorkManager) {
            targetSessionId?.let { sessionId ->
                BagExtractionScheduler.cancelSession(requireNotNull(application), sessionId)
            }
        }
        targetSessionId?.let(bagExtractionWorkIdsBySession::remove)
        targetSessionId?.let(bagExtractionGenerationsBySession::remove)
        bagPhotoRetrySessionId = null
        targetSessionId?.let(bagPhotoLlmRetryContexts::remove)
        if (_bagPhotoRetryResult.value?.sessionId == targetSessionId) {
            _bagPhotoRetryResult.value = null
        }
        _bagPhotoProgress.value = null
        _bagAnalysisPreview.value = null
    }

    /**
     * Cancels any in-flight bag-photo extraction and clears the result. Used by
     * the guided scan flow when the user discards the session so a stale pass
     * can't land in [bagPhotoResult] after the user has left.
     */
    fun cancelBagPhotoProcessing(sessionId: String? = null) {
        val targetSessionId = sessionId ?: activeBagExtractionSessionId
        val ownsActiveWork = targetSessionId != null && activeBagExtractionSessionId == targetSessionId
        if (ownsActiveWork) {
            cancelBagPhotoProcessJob()
            bagPhotoProcessJob = null
            bagExtractionObserverJob?.cancel()
            bagExtractionObserverJob = null
            bagPhotoLlmDeferred?.cancel()
            bagPhotoLlmDeferred = null
        }
        if (useWorkManager) {
            targetSessionId?.let { sessionId ->
                BagExtractionScheduler.cancelSession(requireNotNull(application), sessionId)
            }
        }
        if (ownsActiveWork) {
            activeBagExtractionWorkId = null
            activeBagExtractionSessionId = null
            activeBagExtractionGenerationId = null
            activeBagExtractionReviewContext = null
        }
        targetSessionId?.let(bagExtractionWorkIdsBySession::remove)
        targetSessionId?.let(bagExtractionGenerationsBySession::remove)
        if (bagPhotoRetrySessionId == targetSessionId) {
            bagPhotoRetrySessionId = null
        }
        targetSessionId?.let(bagPhotoLlmRetryContexts::remove)
        if (_bagPhotoRetryResult.value?.sessionId == targetSessionId) {
            _bagPhotoRetryResult.value = null
        }
        _bagPhotoProgress.value = null
        _bagAnalysisPreview.value = null
        if (_bagPhotoResult.value?.sessionId == targetSessionId) {
            _bagPhotoResult.value = null
        }
    }

    /** Finish from the latest OCR/barcode checkpoint, cancelling AI enrichment. */
    fun skipBagPhotoLlm() {
        bagPhotoSkipRequested = true
        bagPhotoLlmDeferred?.cancel()
        val sessionId = activeBagExtractionSessionId ?: return
        val previousContext = bagPhotoLlmRetryContexts[sessionId] ?: return
        val app = application
        val previousWorkId = if (app != null && useWorkManager) {
            BagExtractionScheduler.workIdForSession(app, sessionId)
                ?: bagExtractionWorkIdsBySession[sessionId]
                ?: activeBagExtractionWorkId
        } else {
            null
        }
        val persistedCheckpoint = when {
            app != null && previousWorkId != null -> runCatching {
                BagExtractionCheckpointStore.read(app, previousWorkId)
                    ?.let(::decodeBagExtractionResult)
            }.getOrNull()
            else -> null
        }
        val checkpoint = (persistedCheckpoint ?: _bagAnalysisPreview.value?.result)
            ?.takeIf(BagPhotoProcessingResult::hasDeterministicScanData)
        val context = previousContext.copy(
            generationId = startNewBagExtractionGeneration(sessionId),
        )
        bagPhotoLlmRetryContexts[sessionId] = context
        cancelBagPhotoProcessJob()
        bagPhotoLlmDeferred = null
        if (checkpoint != null) {
            BagScanRunTelemetry(context.diagnosticContext(), aiRequested = false)
                .finish(checkpoint.copy(llmStatus = LlmEnrichmentStatus.NOT_RUN), successful = true)
            deliverBagPhotoResult(
                result = checkpoint.copy(
                    capturedPhotoUris = context.photosCsv,
                    llmStatus = LlmEnrichmentStatus.NOT_RUN,
                ),
                sessionId = sessionId,
                generationId = context.generationId,
                reviewContext = context.reviewContext,
            )
        } else if (useWorkManager) {
            enqueueBagExtraction(context, runLlm = false)
        } else {
            runBagPhotoProcessingInViewModel(context, runLlm = false)
        }
    }

    /** Open Mindlayer's own model screen for the pending scan. */
    fun openMindlayerModelSetup() {
        viewModelScope.launch { launchMindlayerModelSetup() }
    }

    /** Reports launch success separately from model readiness; returning from setup triggers rechecking. */
    suspend fun launchMindlayerModelSetup(): ModelSetupLaunchOutcome = withContext(Dispatchers.IO) {
        val app = application as? com.adsamcik.starlitcoffee.StarlitCoffeeApp
            ?: return@withContext ModelSetupLaunchOutcome.UNAVAILABLE
        resolveMindlayerSetupLaunch(
            queryAction = {
                app.getOrCreateMindlayerServices()?.client
                    ?.getModelSetupAction(com.adsamcik.mindlayer.ModelReadinessItem.FAMILY_CHAT)
                    ?.setupIntent?.let { intent -> { intent.send() } }
            },
            openApp = { withContext(Dispatchers.Main.immediate) { openInstalledMindlayerApp(app) } },
            onFailure = { error ->
                Tracebox.log.error(error, BrewViewModelTraceboxTemplates.COULD_NOT_OPEN_MINDLAYER_MODEL_SETUP)
            },
        )
    }

    private fun observeBagExtractionWork(
        workId: String,
        sessionId: String,
        generationId: String,
    ) {
        val app = application ?: return
        bagExtractionObserverJob?.cancel()
        bagExtractionObserverJob = viewModelScope.launch {
            BagExtractionScheduler.workInfoFlow(app, workId).collect { workInfo ->
                when (workInfo?.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> updateBagExtractionProgress(workInfo)
                    WorkInfo.State.SUCCEEDED -> {
                        handleSucceededBagExtraction(workInfo, sessionId, generationId)
                    }
                    WorkInfo.State.FAILED -> {
                        handleFailedBagExtraction(workInfo, sessionId, generationId)
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun updateBagExtractionProgress(workInfo: WorkInfo) {
        workInfo.progress.getString(BagExtractionWorker.KEY_PROGRESS_PREVIEW_JSON)
            ?.takeIf(String::isNotBlank)
            ?.let { previewJson ->
                try {
                    updateBagAnalysisPreview(decodeBagExtractionResult(previewJson))
                } catch (error: Exception) {
                    Tracebox.log.error(error, BrewViewModelTraceboxTemplates.FAILED_TO_DECODE_BAG_EXTRACTION_PREVIEW)
                }
            }
        val stageName = workInfo.progress.getString(BagExtractionWorker.KEY_PROGRESS_STAGE) ?: return
        val stage = runCatching { ScanStage.valueOf(stageName) }.getOrNull() ?: return
        updateBagPhotoProgress(
            ScanProgress(
            stage = stage,
            stepIndex = workInfo.progress.getInt(BagExtractionWorker.KEY_PROGRESS_INDEX, 0),
            stepCount = workInfo.progress.getInt(BagExtractionWorker.KEY_PROGRESS_COUNT, 0),
            ),
        )
    }

    private fun updateBagPhotoProgress(progress: ScanProgress) {
        _bagPhotoProgress.value = progress
        _bagAnalysisPreview.update { preview ->
            preview?.copy(progress = progress)
        }
    }

    private fun updateBagAnalysisPreview(result: BagPhotoProcessingResult) {
        _bagAnalysisPreview.update { preview ->
            BagAnalysisPreview(
                result = result,
                progress = preview?.progress,
            )
        }
    }

    private fun handleSucceededBagExtraction(
        workInfo: WorkInfo,
        sessionId: String,
        generationId: String,
    ) {
        val workId = workInfo.id.toString()
        if (isBagExtractionWorkConsumed(workId)) return
        val reviewContext = bagExtractionReviewContext(workId, workInfo)
        retainForegroundReviewIfNeeded(workId, reviewContext)
        try {
            deliverBagPhotoResult(
                result = decodeCompletedBagExtraction(workInfo),
                workId = workId,
                sessionId = sessionId,
                generationId = generationId,
                reviewContext = reviewContext,
            )
        } catch (error: Exception) {
            Tracebox.log.error(error, BrewViewModelTraceboxTemplates.FAILED_TO_DECODE_BAG_EXTRACTION_RESULT)
            deliverBagPhotoFailure(
                workId = workId,
                sessionId = sessionId,
                generationId = generationId,
                reviewContext = reviewContext,
            )
        }
        clearTerminalActiveWork(workId, sessionId)
    }

    private fun handleFailedBagExtraction(
        workInfo: WorkInfo,
        sessionId: String,
        generationId: String,
    ) {
        val workId = workInfo.id.toString()
        if (isBagExtractionWorkConsumed(workId)) return
        val reviewContext = bagExtractionReviewContext(workId, workInfo)
        retainForegroundReviewIfNeeded(workId, reviewContext)
        deliverBagPhotoFailure(
            workId = workId,
            result = decodeCompletedBagExtraction(workInfo),
            sessionId = sessionId,
            generationId = generationId,
            reviewContext = reviewContext,
        )
        clearTerminalActiveWork(workId, sessionId)
    }

    private fun clearTerminalActiveWork(workId: String, sessionId: String) {
        if (activeBagExtractionWorkId != workId) return
        application?.let { app ->
            BagExtractionScheduler.cancel(app, workId, cancelWork = false)
        }

        bagExtractionObserverJob?.cancel()
        bagExtractionObserverJob = null
        activeBagExtractionWorkId = null
        if (activeBagExtractionSessionId == sessionId) {
            activeBagExtractionSessionId = null
            activeBagExtractionGenerationId = null
            activeBagExtractionReviewContext = null
        }
    }

    private fun retainForegroundReviewIfNeeded(
        workId: String,
        reviewContext: BagReviewContext?,
    ) {
        val app = application ?: return
        val backgroundDeliveryRequested = bagAnalysisBackgrounded ||
            BagExtractionScheduler.isCompletionNotificationRequested(app, workId)
        if (!backgroundDeliveryRequested) {
            BagReviewQueue.retainForeground(app, workId, reviewContext)
        }
    }

    private fun isBagExtractionWorkConsumed(workId: String): Boolean =
        application
            ?.getSharedPreferences(BAG_SCAN_PREFS, Context.MODE_PRIVATE)
            ?.getString(KEY_LAST_CONSUMED_WORK_ID, null) == workId

    private fun markBagExtractionWorkConsumed(workId: String) {
        application
            ?.getSharedPreferences(BAG_SCAN_PREFS, Context.MODE_PRIVATE)
            ?.edit { putString(KEY_LAST_CONSUMED_WORK_ID, workId) }
    }

    private fun markBagExtractionReviewAccepted(workId: String) {
        if (workId == IN_MEMORY_WORK_ID) return
        bagExtractionSessionId(workId)?.let { sessionId ->
            bagExtractionWorkIdsBySession.remove(sessionId, workId)
        }
        application?.let { app ->
            BagExtractionScheduler.consumeCompletionNotificationRequest(app, workId)
            BagReviewQueue.removeEverywhere(app, workId)
        }
        forgetBagExtractionSession(workId)
        markBagExtractionWorkConsumed(workId)
        if (!suppressRetainedForegroundLoading) {
            loadRetainedForegroundReview()
        }
    }

    private fun releaseRetainedForegroundReviews(sessionId: String) {
        val app = application ?: return
        BagReviewQueue.retainedForeground(app)
            .filter { workId -> bagExtractionSessionId(workId) == sessionId }
            .forEach(::markBagExtractionReviewAccepted)
    }

    /**
     * "Continue in background" on the analyzing screen: the in-flight enrichment
     * keeps running; when it completes the result is delivered through a
     * notification ([deliverBagPhotoResult]) instead of auto-opening the form.
     */
    fun continueBagAnalysisInBackground(requestedSessionId: String? = null) {
        if (!useWorkManager) {
            bagAnalysisBackgrounded = true
            requestedSessionId?.let { sessionId ->
                application?.let { app ->
                    BagDraftStore.markPhase(app, sessionId, BagDraftPhase.BACKGROUND)
                }
            }
            return
        }

        val app = requireNotNull(application)
        val activeSessionId = activeBagExtractionSessionId
        if (requestedSessionId != null && requestedSessionId != activeSessionId) {
            BagDraftStore.markPhase(app, requestedSessionId, BagDraftPhase.BACKGROUND)
            return
        }
        val workId = activeBagExtractionWorkId ?: return
        val sessionId = activeSessionId ?: workId
        val generationId = activeBagExtractionGenerationId ?: workId
        val reviewContext = activeBagExtractionReviewContext
        bagAnalysisBackgrounded = true
        BagDraftStore.markPhase(app, sessionId, BagDraftPhase.BACKGROUND)
        BagExtractionScheduler.requestCompletionNotification(app, workId)
        viewModelScope.launch {
            val workInfo = withContext(Dispatchers.IO) {
                BagExtractionScheduler.workInfoFlow(app, workId).first()
            }
            when (workInfo?.state) {
                WorkInfo.State.SUCCEEDED -> {
                    // The observer may have consumed a just-finished result before
                    // the user tapped "Continue in background". Re-route it now.
                    _bagPhotoResult.value = null
                    deliverBagPhotoResult(
                        result = decodeCompletedBagExtraction(workInfo),
                        workId = workId,
                        sessionId = sessionId,
                        generationId = generationId,
                        reviewContext = reviewContext ?: bagExtractionReviewContext(workId, workInfo),
                    )
                }
                WorkInfo.State.FAILED -> {
                    _bagPhotoResult.value = null
                    deliverBagPhotoFailure(
                        workId = workId,
                        result = decodeCompletedBagExtraction(workInfo),
                        sessionId = sessionId,
                        generationId = generationId,
                        reviewContext = reviewContext ?: bagExtractionReviewContext(workId, workInfo),
                    )
                }
                else -> Unit
            }
        }
    }

    /**
     * Promotes a background-completed result into a dedicated review-open channel
     * so the bag inventory opens the analyzed form. Invoked from the nav host when
     * the user taps the "bag analysis complete" notification. No-op when nothing is
     * pending (e.g. the process was restarted and the in-memory result was lost).
     */
    fun promoteBackgroundResultToForeground() {
        val pending = _completedBackgroundResult.value ?: return
        _completedBackgroundResult.value = null
        _pendingScanReview.value = pending
    }

    fun promotePendingScanReviewToForeground(sessionId: String): Boolean {
        val pending = _pendingScanReview.value?.takeIf { it.sessionId == sessionId } ?: return false
        _pendingScanReview.value = null
        _bagPhotoResult.value = pending
        return true
    }

    /** Clears the review-open intent once BagInventory has shown the form. */
    fun consumePendingScanReview(sessionId: String) {
        val consumed = _pendingScanReview.value?.takeIf { it.sessionId == sessionId }
        if (consumed != null) {
            _pendingScanReview.value = null
        }

        if (application == null) return
        val workId = consumed?.workId ?: return
        if (workId in pendingBagReviewWorkIds()) {
            removePendingBagReview(workId)
            markBagExtractionReviewAccepted(workId)
            loadNextPendingBagReview()
        }
    }

    fun acknowledgePendingScanReviewOpened(sessionId: String) {
        if (_pendingScanReview.value?.sessionId == sessionId) {
            _pendingScanReview.value = null
        }
    }

    /**
     * Recovers the analyzed-bag result for the notification deep link by reading
     * WorkManager's PERSISTED output, then routes it to the dedicated review-open
     * channel. This is durable across Activity/ViewModel recreation (the
     * notification intent uses FLAG_ACTIVITY_CLEAR_TOP, which can recreate the
     * Activity and clear the in-memory [_completedBackgroundResult]) and across
     * process death. Falls back to the in-memory promote when WorkManager isn't
     * in use (e.g. unit tests with no Application).
     */
    fun openBagExtractionResult(
        workId: String,
        fallbackReviewContext: BagReviewContext? = null,
    ) {
        val app = application
        if (app == null || !useWorkManager) {
            promoteBackgroundResultToForeground()
            return
        }
        if (!BagExtractionScheduler.isValidWorkId(workId)) {
            Tracebox.log.warn(BrewViewModelTraceboxTemplates.IGNORING_INVALID_BAG_ANALYSIS_WORK_ID)
            return
        }
        pendingBagReviewLoaderJob?.cancel()
        _pendingScanReview.value = null
        BagReviewQueue.prioritize(app, workId, fallbackReviewContext)
        loadNextPendingBagReview()
    }

    private fun loadNextPendingBagReview() {
        if (_pendingScanReview.value != null) return
        if (pendingBagReviewLoaderJob?.isActive == true) return
        val app = application ?: return
        val pendingWorkIds = pendingBagReviewWorkIds()
        pendingWorkIds
            .filterNot(BagExtractionScheduler::isValidWorkId)
            .forEach(::removePendingBagReview)
        val workId = pendingWorkIds.firstOrNull(BagExtractionScheduler::isValidWorkId) ?: return
        pendingBagReviewLoaderJob = viewModelScope.launch {
            var recoveryFailed = false
            try {
                val workInfo = withContext(Dispatchers.IO) {
                    if (BagExtractionResultStore.read(app, workId) != null) {
                        BagExtractionScheduler.workInfoFlow(app, workId).first()
                    } else {
                        withTimeoutOrNull(BAG_EXTRACTION_DEEP_LINK_TIMEOUT_MS) {
                            BagExtractionScheduler.workInfoFlow(app, workId)
                                .first { it?.state?.isFinished == true }
                        }
                    }
                }
                if (_pendingScanReview.value != null ||
                    pendingBagReviewWorkIds().firstOrNull() != workId
                ) {
                    return@launch
                }
                _completedBackgroundResult.value = null
                val result = decodeCompletedBagExtraction(workId, workInfo)
                val originalSessionId = bagExtractionSessionId(workId)
                    ?: workInfo?.tags
                        ?.firstOrNull { it.startsWith(BagExtractionScheduler.SESSION_TAG_PREFIX) }
                        ?.removePrefix(BagExtractionScheduler.SESSION_TAG_PREFIX)
                    ?: workId
                val generationId = bagExtractionGenerationId(workId, workInfo)
                val reviewContext = bagExtractionReviewContext(workId, workInfo)
                val draft = recoverRetainedBagReviewDraft(result, originalSessionId, generationId, workId, reviewContext)
                if (draft == null) {
                    removePendingBagReview(workId)
                    markBagExtractionReviewAccepted(workId)
                    return@launch
                }
                val sessionId = draft.sessionId
                val restoredGenerationId = draft.generationId ?: generationId
                val restoredResult = (draft.resultJson?.let(::decodeBagExtractionResult) ?: BagPhotoProcessingResult())
                    .copy(capturedPhotoUris = draft.photoUris.joinToString(",").takeIf(String::isNotBlank))
                restoreBagPhotoRetryContext(restoredResult, sessionId, restoredGenerationId, draft.reviewContext)
                _pendingScanReview.value = BagPhotoSessionResult(
                    sessionId = sessionId,
                    result = restoredResult,
                    workId = workId,
                    generationId = restoredGenerationId,
                    reviewContext = draft.reviewContext,
                    requiresInventoryBackStack = true,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                recoveryFailed = true
                Tracebox.log.error(error, BrewViewModelTraceboxTemplates.FAILED_TO_RESTORE_BAG_REVIEW_DRAFT)
            } finally {
                pendingBagReviewLoaderJob = null
                if (_pendingScanReview.value == null && !recoveryFailed) {
                    loadNextPendingBagReview()
                }
            }
        }
    }

    private fun loadRetainedForegroundReview() {
        if (_bagPhotoResult.value != null || _bagPhotoRetryResult.value != null) return
        if (retainedForegroundReviewLoaderJob?.isActive == true) return
        val app = application ?: return
        val workId = BagReviewQueue.retainedForeground(app).lastOrNull() ?: return
        retainedForegroundReviewLoaderJob = viewModelScope.launch {
            try {
                val workInfo = withContext(Dispatchers.IO) {
                    if (BagExtractionResultStore.read(app, workId) != null) {
                        BagExtractionScheduler.workInfoFlow(app, workId).first()
                    } else {
                        withTimeoutOrNull(BAG_EXTRACTION_DEEP_LINK_TIMEOUT_MS) {
                            BagExtractionScheduler.workInfoFlow(app, workId)
                                .first { it?.state?.isFinished == true }
                        }
                    }
                }
                if (_bagPhotoResult.value != null ||
                    _bagPhotoRetryResult.value != null ||
                    BagReviewQueue.retainedForeground(app).lastOrNull() != workId
                ) {
                    return@launch
                }
                val result = decodeCompletedBagExtraction(workId, workInfo)
                val originalSessionId = bagExtractionSessionId(workId)
                    ?: workInfo?.tags
                        ?.firstOrNull { it.startsWith(BagExtractionScheduler.SESSION_TAG_PREFIX) }
                        ?.removePrefix(BagExtractionScheduler.SESSION_TAG_PREFIX)
                    ?: workId
                val generationId = bagExtractionGenerationId(workId, workInfo)
                val reviewContext = bagExtractionReviewContext(workId, workInfo)
                val draft = recoverRetainedBagReviewDraft(result, originalSessionId, generationId, workId, reviewContext)
                if (draft == null) {
                    BagReviewQueue.releaseForeground(app, workId)
                    markBagExtractionReviewAccepted(workId)
                    return@launch
                }
                val sessionId = draft.sessionId
                val restoredGenerationId = draft.generationId ?: generationId
                val restoredResult = (draft.resultJson?.let(::decodeBagExtractionResult) ?: BagPhotoProcessingResult())
                    .copy(capturedPhotoUris = draft.photoUris.joinToString(",").takeIf(String::isNotBlank))
                restoreBagPhotoRetryContext(restoredResult, sessionId, restoredGenerationId, draft.reviewContext)
                _bagPhotoResult.value = BagPhotoSessionResult(
                    sessionId = sessionId,
                    result = restoredResult,
                    workId = workId,
                    generationId = restoredGenerationId,
                    reviewContext = draft.reviewContext,
                    requiresInventoryBackStack = true,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Tracebox.log.error(error, BrewViewModelTraceboxTemplates.FAILED_TO_RESTORE_BAG_REVIEW_DRAFT)
            } finally {
                retainedForegroundReviewLoaderJob = null
            }
        }
    }

    private suspend fun recoverRetainedBagReviewDraft(
        result: BagPhotoProcessingResult,
        originalSessionId: String,
        generationId: String,
        workId: String,
        reviewContext: BagReviewContext?,
    ): BagScanDraft? = withContext(Dispatchers.IO) {
        val app = checkNotNull(application)
        val sessionId = recoveredBagReviewSessionId(originalSessionId, workId)
        val repository = checkNotNull(coffeeBagRepository) { "Coffee bag repository is unavailable" }
        if (repository.findByScanSessionId(originalSessionId) != null ||
            sessionId != originalSessionId && repository.findByScanSessionId(sessionId) != null
        ) return@withContext null
        val draft = synchronized(BagDraftStore) {
            val current = BagDraftStore.read(app, sessionId)
            val latestGeneration = BagExtractionScheduler.latestGenerationId(app, originalSessionId)
            val restored = if (latestGeneration != null && latestGeneration != generationId) current else {
                recoverBagScanDraft(
                    current, sessionId, generationId, workId, reviewContext, latestRecognitionPreference, result,
                    focusedFields = BagDraftFocusRegistry.fields(sessionId),
                )
            }
            if (restored != null && restored !== current) BagDraftStore.write(app, restored)
            restored
        } ?: return@withContext null
        if (!draft.isActive) return@withContext null
        if (draft.generationId == generationId) rememberLatestGenerationIfMissing(originalSessionId, generationId)
        rememberLatestGenerationIfMissing(sessionId, draft.generationId ?: generationId)
        rememberBagExtractionSession(workId, sessionId)
        draft
    }

    private fun enqueuePendingBagReview(
        workId: String,
        reviewContext: BagReviewContext?,
    ) {
        application?.let { BagReviewQueue.enqueue(it, workId, reviewContext) }
    }

    private fun removePendingBagReview(workId: String) {
        application?.let { BagReviewQueue.remove(it, workId) }
    }

    private fun releasePendingBagReviews(sessionId: String) {
        pendingBagReviewWorkIds()
            .filter { workId -> bagExtractionSessionId(workId) == sessionId }
            .forEach { workId ->
                removePendingBagReview(workId)
                markBagExtractionReviewAccepted(workId)
            }
    }

    private fun pendingBagReviewWorkIds(): List<String> =
        application?.let(BagReviewQueue::list).orEmpty()

    private fun rememberBagExtractionSession(workId: String, sessionId: String) {
        application
            ?.getSharedPreferences(BAG_SCAN_PREFS, Context.MODE_PRIVATE)
            ?.edit { putString("$KEY_WORK_SESSION_PREFIX$workId", sessionId) }
    }

    private fun bagExtractionSessionId(workId: String): String? =
        application?.let { app ->
            BagExtractionScheduler.sessionIdForWork(app, workId)
                ?: app.getSharedPreferences(BAG_SCAN_PREFS, Context.MODE_PRIVATE)
                    .getString("$KEY_WORK_SESSION_PREFIX$workId", null)
        }

    private fun forgetBagExtractionSession(workId: String) {
        application
            ?.getSharedPreferences(BAG_SCAN_PREFS, Context.MODE_PRIVATE)
            ?.edit { remove("$KEY_WORK_SESSION_PREFIX$workId") }
    }

    private fun bagExtractionGenerationId(workId: String, workInfo: WorkInfo?): String =
        application
            ?.let { app -> BagExtractionScheduler.generationIdForWork(app, workId) }
            ?: workInfo?.tags
                ?.firstOrNull { it.startsWith(BagExtractionScheduler.GENERATION_TAG_PREFIX) }
                ?.removePrefix(BagExtractionScheduler.GENERATION_TAG_PREFIX)
            ?: workId

    private fun bagExtractionReviewContext(
        workId: String,
        workInfo: WorkInfo?,
    ): BagReviewContext? {
        val app = application
        return app?.let { BagExtractionResultStore.read(it, workId)?.reviewContext }
            ?: app?.let { BagReviewQueue.reviewContext(it, workId) }
            ?: app?.let { BagExtractionScheduler.reviewContextForWork(it, workId) }
            ?: decodeBagReviewContext(
                workInfo?.outputData?.getString(BagExtractionWorker.KEY_REVIEW_CONTEXT_JSON),
            )
    }

    private fun rememberLatestGenerationIfMissing(sessionId: String, generationId: String) {
        val app = application
        if (app != null && useWorkManager) {
            if (BagExtractionScheduler.latestGenerationId(app, sessionId) == null) {
                rememberLatestBagExtractionGeneration(sessionId, generationId)
            }
        } else if (bagExtractionGenerationsBySession[sessionId] == null) {
            bagExtractionGenerationsBySession[sessionId] = generationId
        }
    }

    private fun decodeCompletedBagExtraction(workInfo: WorkInfo): BagPhotoProcessingResult {
        return decodeCompletedBagExtraction(workInfo.id.toString(), workInfo)
    }

    private fun decodeCompletedBagExtraction(
        workId: String,
        workInfo: WorkInfo?,
    ): BagPhotoProcessingResult {
        val json = application
            ?.let { app -> BagExtractionResultStore.read(app, workId)?.resultJson }
            ?: workInfo?.outputData?.getString(BagExtractionWorker.KEY_RESULT_JSON)
        if (json.isNullOrBlank()) {
            return BagPhotoProcessingResult(llmStatus = LlmEnrichmentStatus.UNAVAILABLE)
        }

        return try {
            decodeBagExtractionResult(json)
        } catch (error: Exception) {
            Tracebox.log.error(error, BrewViewModelTraceboxTemplates.FAILED_TO_DECODE_DEEP_LINK_BAG_RESULT)
            BagPhotoProcessingResult(llmStatus = LlmEnrichmentStatus.UNAVAILABLE)
        }
    }

    private fun restoreBagPhotoRetryContext(
        result: BagPhotoProcessingResult,
        sessionId: String = activeBagExtractionSessionId ?: DEFAULT_BAG_PHOTO_SESSION_ID,
        generationId: String = activeBagExtractionGenerationId ?: sessionId,
        reviewContext: BagReviewContext? = activeBagExtractionReviewContext,
    ) {
        val photosCsv = result.capturedPhotoUris?.takeIf(String::isNotBlank) ?: return
        bagPhotoLlmRetryContexts[sessionId] = BagPhotoLlmRetryContext(
            sessionId = sessionId,
            generationId = generationId,
            photosCsv = photosCsv,
            photoUriList = photosCsv.split(",").map(String::trim).filter(String::isNotBlank),
            knownFieldValues = _knownFieldValues.value,
            reviewContext = reviewContext,
        )
    }

    private fun completeBagPhotoRetry(
        result: BagPhotoProcessingResult,
        sessionId: String,
        generationId: String,
        workId: String,
        reviewContext: BagReviewContext?,
    ) {
        bagPhotoRetrySessionId = null
        _bagPhotoProgress.value = null
        _bagAnalysisPreview.value = null
        if (_bagPhotoResult.value?.sessionId == sessionId) {
            _bagPhotoResult.value = null
        }
        _bagPhotoRetryResult.value = BagPhotoSessionResult(
            sessionId = sessionId,
            result = result,
            workId = workId,
            generationId = generationId,
            reviewContext = reviewContext,
        )
    }

    fun resetBrew() {
        stopTimer()
        startedLegacyState = null
        startedLegacyBagId = null
        startedLegacySessionId = null
        temporaryGrind = null
        _uiState.value = BrewUiState()
        collectRatioPresets(BrewMethod.PULSAR)
        recalculate()
        applyUserDefaults()
    }

    /**
     * Resets per-brew-session state when starting a fresh brew flow (e.g. tapping
     * "Brew" on the calculator screen). Preserves recipe configuration the user
     * just dialled in (method, amount, ratio, filter, grinder, selected bag,
     * decaf override) so they don't have to redo it. Clears timer progress,
     * bloom progress, taste feedback, and resets the minute-alert toggle to its
     * default-on state for the new session.
     */
    fun startNewBrewSession() {
        stopTimer()
        startedLegacyState = null
        startedLegacyBagId = null
        startedLegacySessionId = null
        _uiState.update {
            it.copy(
                tasteFeedback = null,
                rating = 0,
                feedbackNotes = "",
                showFeedbackSnackbar = false,
                minuteAlertEnabled = true,
            )
        }
    }

    private fun collectRatioPresets(method: BrewMethod) {
        ratioPresetJob?.cancel()
        val repository = ratioPresetRepository ?: return
        ratioPresetJob = viewModelScope.launch {
            repository.getPresetsForMethod(method).collect { presets ->
                val currentState = _uiState.value
                if (currentState.method == method) {
                    val defaultIndex = presets.indexOfFirst { it.isDefault }.coerceAtLeast(0)
                    val selectedIndex = if (currentState.selectedPresetIndex < presets.size) {
                        currentState.selectedPresetIndex
                    } else {
                        defaultIndex
                    }
                    _uiState.update { it.copy(ratioPresets = presets, selectedPresetIndex = selectedIndex) }
                    recalculate()
                }
            }
        }
    }

    private fun recalculate() {
        _uiState.update { current ->
            val selectedBag = _selectedBagId.value?.let { id ->
                _coffeeBags.value.find { it.id == id }
            }
            val calibration = resolveBeverageOutputCalibration(current)
            val calibratedState = current.copy(beverageOutputCalibration = calibration)
            val derived = BrewDerivation.derive(
                state = calibratedState,
                selectedBag = selectedBag,
                grinderData = grinderData,
                nowMs = System.currentTimeMillis(),
            )
            val next = calibratedState.copy(
                coffeeG = derived.coffeeG,
                waterG = derived.waterG,
                effectiveRatio = derived.effectiveRatio,
                bloomG = derived.bloomG,
                remainingWaterG = derived.remainingWaterG,
                pulseSizeG = derived.pulseSizeG,
                effectivePulseCount = derived.effectivePulseCount,
                timeTargetLowS = derived.timeTargetLowS,
                timeTargetHighS = derived.timeTargetHighS,
                grindResult = derived.grindResult,
                refillCount = derived.refillCount,
                ratioWarning = derived.ratioWarning,
                bloomWarning = derived.bloomWarning,
                effectiveBloomDurationSeconds = derived.effectiveBloomDurationSeconds,
                isDecafBrew = derived.isDecafBrew,
                decafMismatchWithBag = derived.decafMismatchWithBag,
                retainedWaterG = derived.retainedWaterG,
                predictedCupVolumeG = derived.predictedCupVolumeG,
            )
            next.copy(preparedGrind = preparedGrind(next, selectedBag, grindSettings, temporaryGrind),
                selectedCoffeeIdentityId = selectedBag?.coffeeId)
        }
    }

    private fun resolveBeverageOutputCalibration(
        state: BrewUiState,
    ): BeverageOutputCalibration.Profile? {
        val processKey = BrewLogMeasurementContextResolver.currentProcessKey(
            method = state.method,
            brewerProfileId = null,
            filterType = state.filterType,
        ) ?: return null
        val key = BeverageOutputCalibrationCacheKey(
            method = state.method,
            processKey = processKey,
            coffeeBagId = _selectedBagId.value,
            logRevision = brewLogCalibrationRevision,
        )
        beverageOutputCalibrationCache?.takeIf { it.key == key }?.let { cached ->
            return cached.profile
        }
        val profile = BeverageOutputCalibration.resolve(
            method = state.method,
            processKey = processKey,
            coffeeBagId = _selectedBagId.value,
            observations = _brewLogs.value.mapNotNull(::calibrationObservation),
        )
        beverageOutputCalibrationCache = BeverageOutputCalibrationCache(key, profile)
        return profile
    }

    private data class BeverageOutputCalibrationCacheKey(
        val method: BrewMethod,
        val processKey: String,
        val coffeeBagId: Long?,
        val logRevision: Long,
    )

    private data class BeverageOutputCalibrationCache(
        val key: BeverageOutputCalibrationCacheKey,
        val profile: BeverageOutputCalibration.Profile?,
    )

    private fun calibrationObservation(log: BrewLogEntity): BeverageOutputCalibration.Observation? {
        val measuredWater = log.measuredWaterInputG ?: return null
        val measuredOutput = log.measuredBeverageOutputG ?: return null
        val context = BrewLogMeasurementContextResolver.resolve(log) ?: return null
        return BeverageOutputCalibration.Observation(
            processKey = context.processKey,
            coffeeBagId = log.coffeeBagId,
            coffeeDoseG = context.plannedCoffeeG,
            measuredWaterInputG = measuredWater,
            measuredBeverageOutputG = measuredOutput,
            createdAt = log.createdAt,
        )
    }

    private data class BrewLogCalibrationSignature(
        val id: Long,
        val method: String,
        val methodFamilyId: String?,
        val brewerProfileId: String?,
        val snapshotVersion: Int?,
        val brewSnapshotJson: String?,
        val filterType: String?,
        val coffeeBagId: Long?,
        val doseG: Float,
        val waterG: Float,
        val measuredWaterInputG: Float?,
        val measuredBeverageOutputG: Float?,
        val createdAt: Long,
    )

    private fun BrewLogEntity.calibrationSignature() = BrewLogCalibrationSignature(
        id = id,
        method = method,
        methodFamilyId = methodFamilyId,
        brewerProfileId = brewerProfileId,
        snapshotVersion = snapshotVersion,
        brewSnapshotJson = brewSnapshotJson,
        filterType = filterType,
        coffeeBagId = coffeeBagId,
        doseG = doseG,
        waterG = waterG,
        measuredWaterInputG = measuredWaterInputG,
        measuredBeverageOutputG = measuredBeverageOutputG,
        createdAt = createdAt,
    )

    @VisibleForTesting
    internal fun beverageOutputCalibrationRevisionForTesting(): Long = brewLogCalibrationRevision

    @VisibleForTesting
    internal fun setUiStateForTesting(state: BrewUiState) {
        _uiState.value = state
    }
}

private fun List<String>.sanitizeKnownValues(): List<String> = this
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()
    .sorted()

private fun splitMetadataValues(values: String): List<String> = values
    .split(",")
    .map(String::trim)
    .filter(String::isNotBlank)

internal fun buildKnownFieldValues(
    bags: List<CoffeeBagEntity>,
    locale: Locale,
): KnownFieldValues {
    val resolvedMetadata = bags.map { bag ->
        CoffeeMetadataNormalizer.resolveBagMetadata(bag, locale)
    }
    return KnownFieldValues(
        names = bags.map { it.name }.sanitizeKnownValues(),
        roasters = bags.mapNotNull { it.roaster }.sanitizeKnownValues(),
        origins = resolvedMetadata.mapNotNull { it.origin }.sanitizeKnownValues(),
        regions = resolvedMetadata.mapNotNull { it.region }.sanitizeKnownValues(),
        varieties = resolvedMetadata
            .mapNotNull { it.variety }
            .flatMap(::splitMetadataValues)
            .sanitizeKnownValues(),
        processTypes = resolvedMetadata.mapNotNull { it.processType }.sanitizeKnownValues(),
        roastLevels = resolvedMetadata
            .mapNotNull { it.roastLevel }
            .flatMap(::splitMetadataValues)
            .sanitizeKnownValues(),
        tastingNotes = resolvedMetadata
            .mapNotNull { it.tastingNotes }
            .flatMap(::splitMetadataValues)
            .map { it.lowercase(Locale.ROOT) }
            .sanitizeKnownValues(),
        farms = bags.mapNotNull { it.farm }.sanitizeKnownValues(),
        altitudes = bags.mapNotNull { it.altitude }.sanitizeKnownValues(),
    )
}
