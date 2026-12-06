package com.adsamcik.starlitcoffee.ui.screen

import android.content.res.Resources
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.inventory.CoffeeUsageRejection
import com.adsamcik.starlitcoffee.data.model.SharedCoffee
import com.adsamcik.starlitcoffee.data.model.SharedCoffeeFile
import com.adsamcik.starlitcoffee.data.repository.CoffeeTastingRepository
import com.adsamcik.starlitcoffee.data.repository.SavedCoffeeBagOwner
import com.adsamcik.starlitcoffee.data.repository.CoffeeUsageLogResult
import com.adsamcik.starlitcoffee.navigation.ScanDraftTransfer
import com.adsamcik.starlitcoffee.data.work.isAddNewBagReview
import com.adsamcik.starlitcoffee.data.work.BagDraftPhase
import com.adsamcik.starlitcoffee.data.work.BagDraftStore
import com.adsamcik.starlitcoffee.ui.component.AddBagSheet
import com.adsamcik.starlitcoffee.ui.component.AddBagToCoffeeSheet
import com.adsamcik.starlitcoffee.ui.component.BagFormCoffee
import com.adsamcik.starlitcoffee.ui.component.BagDraftCard
import com.adsamcik.starlitcoffee.ui.component.BagCard
import com.adsamcik.starlitcoffee.ui.component.BagDetailSheet
import com.adsamcik.starlitcoffee.ui.component.CoffeeRecordCard
import com.adsamcik.starlitcoffee.ui.component.CoffeeRecordFeedback
import com.adsamcik.starlitcoffee.ui.component.averageLoggedCoffeeAmount
import com.adsamcik.starlitcoffee.ui.component.DecafFilter
import com.adsamcik.starlitcoffee.ui.component.DecafFilterChipRow
import com.adsamcik.starlitcoffee.ui.component.DestructiveActionDialog
import com.adsamcik.starlitcoffee.ui.component.EmptyStateBox
import com.adsamcik.starlitcoffee.ui.component.ScannedBagSaveResult
import com.adsamcik.starlitcoffee.ui.component.ScreenTopBar
import com.adsamcik.starlitcoffee.ui.component.ShareCoffeeDialog
import com.adsamcik.starlitcoffee.ui.component.normalizedForCounts
import com.adsamcik.starlitcoffee.ui.component.inventoryBagStatusLabel
import com.adsamcik.starlitcoffee.ui.component.persistScannedBag
import com.adsamcik.starlitcoffee.ui.component.readSharedCoffee
import com.adsamcik.starlitcoffee.ui.component.rememberMindlayerInstalled
import com.adsamcik.starlitcoffee.ui.component.shouldApplyBagResultToDraft
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagPhotoRect
import com.adsamcik.starlitcoffee.util.BagPhotoReviewHint
import com.adsamcik.starlitcoffee.util.CoffeeBagInsights
import com.adsamcik.starlitcoffee.util.LlmEnrichmentStatus
import com.adsamcik.starlitcoffee.util.MindlayerAvailability
import com.adsamcik.starlitcoffee.util.RecognitionPreference
import com.adsamcik.starlitcoffee.util.RecognitionUiStateMapper
import com.adsamcik.starlitcoffee.util.ScanPhotoStorage
import com.adsamcik.starlitcoffee.util.ScanFieldSupport
import com.adsamcik.starlitcoffee.viewmodel.BrewViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.HashMap
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.tracebox.Tracebox
import dev.tracebox.api.LogTemplate

private object BagInventoryScreenTraceboxTemplates {
    val FAILED_TO_SAVE_COFFEE_BAG = LogTemplate.of("Failed to save coffee bag")
    val FAILED_TO_DELETE_COFFEE_BAG = LogTemplate.of("Failed to delete coffee bag")
    val FAILED_TO_UPDATE_COFFEE_BAG = LogTemplate.of("Failed to update coffee bag")
}

// Longest-side pixel target for the focused square thumbnail baked at save time.
// Comfortably covers the 68.dp list-card slot on high-density screens.
private const val THUMBNAIL_TARGET_PX = 512

private val bagPhotoRectSaver: Saver<BagPhotoRect?, ArrayList<Float>> = Saver(
    save = { focus ->
        focus?.let {
            arrayListOf(
                it.leftFraction,
                it.topFraction,
                it.rightFraction,
                it.bottomFraction,
            )
        }
    },
    restore = { values ->
        BagPhotoRect(
            leftFraction = values[0],
            topFraction = values[1],
            rightFraction = values[2],
            bottomFraction = values[3],
        )
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BagInventoryScreen(
    brewViewModel: BrewViewModel,
    coffeeRepository: CoffeeTastingRepository,
    onAddCoffee: () -> Unit,
    onImportCoffee: (SharedCoffee) -> Unit = {},
    onEditCoffee: (String, Long?) -> Unit,
    onNavigateToScan: () -> Unit,
    onNavigateToBrewWithBag: (Long) -> Unit,
    onLogTasting: (Long) -> Unit,
    onNavigateToRescan: (Long) -> Unit = {},
    onOpenDraft: (String) -> Unit = {},
    onBack: () -> Unit = {},
    capturedPhotosResult: String? = null,
    scanFieldsResult: HashMap<String, String>? = null,
    scannedBarcodeResult: String? = null,
    scanDraftTransferResult: ScanDraftTransfer? = null,
    onCapturedPhotosResultConsumed: () -> Unit = {},
    onScanFieldsResultConsumed: () -> Unit = {},
    onScannedBarcodeResultConsumed: () -> Unit = {},
    onScanDraftTransferResultConsumed: () -> Unit = {},
){
    val bags by brewViewModel.coffeeBags.collectAsStateWithLifecycle()
    val identities by brewViewModel.coffeeIdentities.collectAsStateWithLifecycle()
    val inventoryLoaded by brewViewModel.isCoffeeBagInventoryLoaded.collectAsStateWithLifecycle()
    var retryRecords by remember { mutableIntStateOf(0) }
    val recordResult by remember(coffeeRepository, retryRecords) {
        coffeeRepository.tastings
            .map { Result.success(it) }
            .catch { emit(Result.failure(it)) }
    }.collectAsStateWithLifecycle(initialValue = null)
    val allBrewLogs by brewViewModel.brewLogs.collectAsStateWithLifecycle()
    val allCoffeeUsageEntries by brewViewModel.coffeeUsageEntries.collectAsStateWithLifecycle()
    val flavorTags by brewViewModel.flavorTags.collectAsStateWithLifecycle()
    val knownFieldValues by brewViewModel.knownFieldValues.collectAsStateWithLifecycle()
    val bagAnalysisPreview by brewViewModel.bagAnalysisPreview.collectAsStateWithLifecycle()
    val bagPhotoRetryResult by brewViewModel.bagPhotoRetryResult.collectAsStateWithLifecycle()
    val recognitionPreference by brewViewModel.recognitionPreference.collectAsStateWithLifecycle()
    val locale = LocalLocale.current.platformLocale
    val dateFormat = remember(locale) {
        SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMd"), locale)
    }

    val activeBags = remember(bags) { bags.filter { it.status != "FINISHED" } }
    val archivedBags = remember(bags) { bags.filter { it.status == "FINISHED" } }
    val rankedBags = remember(activeBags, allBrewLogs, flavorTags) {
        CoffeeBagInsights.rankBagsForBrew(
            bags = activeBags,
            brewLogs = allBrewLogs,
            flavorTags = flavorTags,
            targetDoseG = 20f,
        )
    }
    val topRecommendedId = rankedBags
        .firstOrNull { it.bag.status == "OPEN" }
        ?.bag?.id
    val coffeeEntries = remember(rankedBags, archivedBags, recordResult, identities) {
        buildCoffeeCollection(
            rankedBags.map { it.bag } + archivedBags,
            recordResult?.getOrNull().orEmpty(),
            identities,
        )
    }
    var decafFilter by rememberSaveable { mutableStateOf(DecafFilter.ALL) }
    val decafCounts = remember(coffeeEntries) {
        DecafFilter.entries.associateWith { filter -> coffeeEntries.count { it.matches(filter) } }
    }
    val effectiveDecafFilter = normalizeInventoryDecafFilter(
        selected = decafFilter,
        regularCount = decafCounts[DecafFilter.REGULAR] ?: 0,
        decafCount = decafCounts[DecafFilter.DECAF] ?: 0,
        hasActiveBags = coffeeEntries.isNotEmpty(),
    )
    val visibleCoffees = remember(coffeeEntries, effectiveDecafFilter) {
        coffeeEntries.filter { it.matches(effectiveDecafFilter) }
    }
    LaunchedEffect(effectiveDecafFilter) {
        if (decafFilter != effectiveDecafFilter) decafFilter = effectiveDecafFilter
    }

    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var selectedBagId by rememberSaveable { mutableStateOf<Long?>(null) }
    var addPackToBagId by rememberSaveable { mutableStateOf<Long?>(null) }
    val selectedBag = remember(selectedBagId, bags) {
        selectedInventoryBag(bags, selectedBagId)
    }
    LaunchedEffect(inventoryLoaded, selectedBagId, selectedBag) {
        if (inventoryLoaded && selectedBagId != null && selectedBag == null) selectedBagId = null
    }
    var editBagId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editBag = remember(editBagId, bags) {
        editBagId?.let { id -> bags.find { it.id == id } }
    }
    var ocrPrefill by remember { mutableStateOf<com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrExtractionResult?>(null) }
    var capturedPhotoUris by rememberSaveable { mutableStateOf<String?>(null) }
    var detectedBarcode by rememberSaveable { mutableStateOf<String?>(null) }
    var detectedQrUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var offLookupName by rememberSaveable { mutableStateOf<String?>(null) }
    var offLookupRoaster by rememberSaveable { mutableStateOf<String?>(null) }
    var fieldEvidence by remember { mutableStateOf<Map<String, BagFieldEvidence>>(emptyMap()) }
    var reviewHints by remember { mutableStateOf<List<BagPhotoReviewHint>>(emptyList()) }
    var llmStatus by remember { mutableStateOf(LlmEnrichmentStatus.NOT_RUN) }
    var thumbnailFocus by rememberSaveable(stateSaver = bagPhotoRectSaver) {
        mutableStateOf<BagPhotoRect?>(null)
    }
    var isProcessingScan by remember { mutableStateOf(false) }
    var isSavingBag by remember { mutableStateOf(false) }
    var isUpdatingBag by remember { mutableStateOf(false) }
    var isDeletingBag by remember { mutableStateOf(false) }
    var showRetakeDialog by remember { mutableStateOf(false) }
    var addMenuExpanded by remember { mutableStateOf(false) }
    var bagDraftSessionId by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var saveErrorResId by rememberSaveable(bagDraftSessionId) { mutableStateOf<Int?>(null) }
    var editSaveErrorResId by rememberSaveable(editBagId) { mutableStateOf<Int?>(null) }
    var bagDraftGenerationId by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val activeDrafts by remember(context) {
        BagDraftStore.observeActive(context.applicationContext)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val resources = LocalResources.current
    val mindlayerInstalled = rememberMindlayerInstalled()
    val bagSaved = stringResource(R.string.msg_bag_saved)
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var importingCoffee by remember { mutableStateOf(false) }
    val coffeeFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importingCoffee) {
            importingCoffee = true
            coroutineScope.launch {
                val coffee = try {
                    readSharedCoffee(context, uri)
                } finally {
                    importingCoffee = false
                }
                if (coffee != null) {
                    onImportCoffee(coffee)
                } else {
                    snackbarHostState.showSnackbar(resources.getString(R.string.msg_coffee_import_failed))
                }
            }
        }
    }
    var pendingDiscardDraftSessionId by rememberSaveable { mutableStateOf<String?>(null) }

    pendingDiscardDraftSessionId?.let { sessionId ->
        val draft = activeDrafts.firstOrNull { it.sessionId == sessionId }
        DestructiveActionDialog(
            titleRes = R.string.dialog_discard_scan_title,
            messageRes = R.string.msg_discard_scan_body,
            confirmLabelRes = R.string.action_discard,
            onConfirm = {
                BagDraftStore.markPhase(context.applicationContext, sessionId, BagDraftPhase.DISCARDED)
                brewViewModel.markBagDraftDiscarded(sessionId)
                brewViewModel.cancelBagPhotoProcessing(sessionId)
                draft?.photoUris?.joinToString(",")?.let { photos ->
                    coroutineScope.launch(Dispatchers.IO) {
                        ScanPhotoStorage.deleteStagedCaptures(context.applicationContext, photos)
                    }
                }
                pendingDiscardDraftSessionId = null
            },
            onDismiss = { pendingDiscardDraftSessionId = null },
        )
    }

    fun openManualBagEntry() {
        addMenuExpanded = false
        bagDraftSessionId = UUID.randomUUID().toString()
        detectedBarcode = null
        detectedQrUrl = null
        ocrPrefill = null
        capturedPhotoUris = null
        offLookupName = null
        offLookupRoaster = null
        fieldEvidence = emptyMap()
        reviewHints = emptyList()
        llmStatus = LlmEnrichmentStatus.NOT_RUN
        isProcessingScan = false
        showAddSheet = true
    }

    fun openScan() {
        bagDraftSessionId = UUID.randomUUID().toString()
        onNavigateToScan()
    }

    // Handle captured photos result (from CameraCaptureScreen)
    val capturedPhotos = capturedPhotosResult

    // Observe bag photo processing results from ViewModel
    val bagPhotoResult by brewViewModel.bagPhotoResult.collectAsStateWithLifecycle()
    LaunchedEffect(bagPhotoResult, showAddSheet, bagDraftSessionId) {
        val sessionResult = bagPhotoResult ?: return@LaunchedEffect
        if (!isAddNewBagReview(sessionResult.reviewContext)) return@LaunchedEffect
        if (withContext(Dispatchers.IO) { BagDraftStore.read(context, sessionResult.sessionId) } != null) return@LaunchedEffect
        if (!shouldApplyBagResultToDraft(showAddSheet, bagDraftSessionId, sessionResult.sessionId)) {
            return@LaunchedEffect
        }
        bagDraftSessionId = sessionResult.sessionId
        bagDraftGenerationId = sessionResult.generationId.takeIf(String::isNotBlank)
        val result = sessionResult.result
        ocrPrefill = result.ocrPrefill
        capturedPhotoUris = result.capturedPhotoUris
        detectedBarcode = result.detectedBarcode
        detectedQrUrl = result.detectedQrUrl
        offLookupName = result.offLookupName
        offLookupRoaster = result.offLookupRoaster
        fieldEvidence = result.fieldEvidence
        reviewHints = result.reviewHints
        llmStatus = result.llmStatus
        thumbnailFocus = result.thumbnailFocus
        isProcessingScan = false
        showRetakeDialog = result.shouldSuggestRetake
        // Ensure the form is visible. In the gallery/barcode flow the sheet is
        // already open; this also force-opens it if a (foreground) result arrives
        // while the inventory is showing — e.g. process-death recovery delivers a
        // completed scan to bagPhotoResult on relaunch.
        showAddSheet = true
    }

    LaunchedEffect(bagPhotoRetryResult, bagDraftSessionId) {
        val sessionResult = bagPhotoRetryResult ?: return@LaunchedEffect
        if (!isAddNewBagReview(sessionResult.reviewContext)) return@LaunchedEffect
        if (withContext(Dispatchers.IO) { BagDraftStore.read(context, sessionResult.sessionId) } != null) return@LaunchedEffect
        if (sessionResult.sessionId != bagDraftSessionId) return@LaunchedEffect
        bagDraftGenerationId = sessionResult.generationId.takeIf(String::isNotBlank)
            ?: bagDraftGenerationId
        val result = sessionResult.result
        ocrPrefill = result.ocrPrefill ?: ocrPrefill
        capturedPhotoUris = result.capturedPhotoUris ?: capturedPhotoUris
        detectedBarcode = result.detectedBarcode ?: detectedBarcode
        detectedQrUrl = result.detectedQrUrl ?: detectedQrUrl
        offLookupName = result.offLookupName ?: offLookupName
        offLookupRoaster = result.offLookupRoaster ?: offLookupRoaster
        fieldEvidence = result.fieldEvidence.ifEmpty { fieldEvidence }
        reviewHints = result.reviewHints.ifEmpty { reviewHints }
        llmStatus = result.llmStatus
        thumbnailFocus = result.thumbnailFocus ?: thumbnailFocus
        isProcessingScan = false
    }

    // Notification deep-link recovery: the "bag analysis complete" notification
    // promotes the background result into this dedicated channel. Open the
    // prefilled review form regardless of navigation timing (a freshly shown
    // BagInventory still sees the replayed value), then consume it.
    val pendingScanReview by brewViewModel.pendingScanReview.collectAsStateWithLifecycle()
    LaunchedEffect(pendingScanReview, showAddSheet, bagDraftSessionId) {
        val sessionResult = pendingScanReview ?: return@LaunchedEffect
        if (!isAddNewBagReview(sessionResult.reviewContext)) return@LaunchedEffect
        if (withContext(Dispatchers.IO) { BagDraftStore.read(context, sessionResult.sessionId) } != null) return@LaunchedEffect
        if (!shouldApplyBagResultToDraft(showAddSheet, bagDraftSessionId, sessionResult.sessionId)) {
            return@LaunchedEffect
        }
        bagDraftSessionId = sessionResult.sessionId
        bagDraftGenerationId = sessionResult.generationId.takeIf(String::isNotBlank)
        val result = sessionResult.result
        ocrPrefill = result.ocrPrefill
        capturedPhotoUris = result.capturedPhotoUris
        detectedBarcode = result.detectedBarcode
        detectedQrUrl = result.detectedQrUrl
        offLookupName = result.offLookupName
        offLookupRoaster = result.offLookupRoaster
        fieldEvidence = result.fieldEvidence
        reviewHints = result.reviewHints
        llmStatus = result.llmStatus
        thumbnailFocus = result.thumbnailFocus
        isProcessingScan = false
        showRetakeDialog = false
        showAddSheet = true
        brewViewModel.acknowledgePendingScanReviewOpened(sessionResult.sessionId)
    }

    LaunchedEffect(capturedPhotos) {
        val photos = capturedPhotos ?: return@LaunchedEffect
        onCapturedPhotosResultConsumed()

        // User skipped camera → open empty form
        if (photos == "skipped") {
            isProcessingScan = false
            fieldEvidence = emptyMap()
            reviewHints = emptyList()
            llmStatus = LlmEnrichmentStatus.NOT_RUN
            showAddSheet = true
            return@LaunchedEffect
        }

        showAddSheet = false
        isProcessingScan = false
        capturedPhotoUris = photos
        ocrPrefill = null
        detectedBarcode = null
        detectedQrUrl = null
        offLookupName = null
        offLookupRoaster = null
        fieldEvidence = emptyMap()
        reviewHints = emptyList()
        llmStatus = LlmEnrichmentStatus.NOT_RUN
        thumbnailFocus = null

        brewViewModel.processNewBagPhotos(
            photosCsv = photos,
            knownFieldValues = knownFieldValues,
            deliverInBackground = true,
            sessionId = bagDraftSessionId,
        )
    }

    // Handle resolved scan fields from LiveScan "Review First"
    LaunchedEffect(scanFieldsResult) {
        val fields = scanFieldsResult ?: return@LaunchedEffect
        onScanFieldsResultConsumed()

        ocrPrefill = ScanFieldSupport.buildPrefill(fields)
        fieldEvidence = ScanFieldSupport.buildFieldEvidence(fields)
        capturedPhotoUris = null
        detectedBarcode = null
        detectedQrUrl = null
        offLookupName = null
        offLookupRoaster = null
        reviewHints = emptyList()
        llmStatus = LlmEnrichmentStatus.NOT_RUN
        isProcessingScan = false
        showRetakeDialog = false
        showAddSheet = true
    }

    // Handle barcode scanned from dedicated BarcodeScannerScreen
    LaunchedEffect(scannedBarcodeResult) {
        val barcode = scannedBarcodeResult ?: return@LaunchedEffect
        onScannedBarcodeResultConsumed()
        detectedBarcode = barcode
        ocrPrefill = null
        fieldEvidence = emptyMap()
        reviewHints = emptyList()
        llmStatus = LlmEnrichmentStatus.NOT_RUN
        capturedPhotoUris = null
        detectedQrUrl = null

        // Look up barcode in local bag database for prefill
        brewViewModel.findBagByBarcode(barcode) { existingBag ->
            if (existingBag != null) {
                offLookupName = existingBag.name
                offLookupRoaster = existingBag.roaster
            } else {
                offLookupName = null
                offLookupRoaster = null
            }
        }

        showAddSheet = true
    }

    LaunchedEffect(scanDraftTransferResult?.eventId) {
        val transfer = scanDraftTransferResult ?: return@LaunchedEffect
        onScanDraftTransferResultConsumed()
        bagDraftSessionId = transfer.scanSessionId
        bagDraftGenerationId = transfer.generationId
        ocrPrefill = ScanFieldSupport.buildPrefill(transfer.fields)
        fieldEvidence = ScanFieldSupport.buildFieldEvidence(transfer.fields)
        capturedPhotoUris = transfer.capturedPhotoUris
        detectedBarcode = transfer.detectedBarcode
        detectedQrUrl = transfer.detectedQrUrl
        offLookupName = null
        offLookupRoaster = null
        reviewHints = emptyList()
        llmStatus = LlmEnrichmentStatus.NOT_RUN
        thumbnailFocus = transfer.thumbnailFocus?.toBagPhotoRect()
        isProcessingScan = false
        showRetakeDialog = false
        showAddSheet = true
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            val label = stringResource(R.string.action_add_coffee)
            ExtendedFloatingActionButton(
                onClick = onAddCoffee,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(label) },
                modifier = Modifier.semantics { contentDescription = label },
            )
        },
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            ScreenTopBar(title = stringResource(R.string.screen_coffees), onBack = onBack) {
                IconButton(onClick = ::openScan, modifier = Modifier.testTag("scan_coffee")) {
                    Icon(Icons.Filled.CameraAlt, contentDescription = stringResource(R.string.action_scan_coffee))
                }
                Box {
                    IconButton(onClick = { addMenuExpanded = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.screen_more_title))
                    }
                    DropdownMenu(expanded = addMenuExpanded, onDismissRequest = { addMenuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_add_coffee_bag)) },
                            onClick = ::openManualBagEntry,
                            modifier = Modifier.testTag("add_coffee_bag"),
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_import_coffee)) },
                            enabled = !importingCoffee,
                            onClick = {
                                addMenuExpanded = false
                                coffeeFilePicker.launch(
                                    arrayOf(SharedCoffeeFile.MIME_TYPE, "application/octet-stream"),
                                )
                            },
                        )
                    }
                }
            }

            val noEntries = coffeeEntries.isEmpty() && activeDrafts.isEmpty()
            when {
                noEntries && (!inventoryLoaded || recordResult == null) -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                noEntries && recordResult?.isSuccess == true -> EmptyStateBox(
                    icon = Icons.Filled.ShoppingBag,
                    message = stringResource(R.string.msg_no_coffees),
                    modifier = Modifier.fillMaxSize(),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 16.dp, bottom = 88.dp),
                ) {
                    if (recordResult?.isFailure == true) {
                        item(key = "coffee_load_error") {
                            CoffeeCollectionLoadError(onRetry = { retryRecords++ })
                        }
                    }
                    items(activeDrafts, key = { "bag_draft_${it.sessionId}" }) { draft ->
                        BagDraftCard(
                            draft = draft,
                            onOpen = { onOpenDraft(draft.sessionId) },
                            onDiscard = { pendingDiscardDraftSessionId = draft.sessionId },
                        )
                    }
                    if (effectiveDecafFilter != DecafFilter.ALL ||
                        (decafCounts.getValue(DecafFilter.DECAF) > 0 && decafCounts.getValue(DecafFilter.REGULAR) > 0)
                    ) {
                        item(key = "decaf_filter") {
                            DecafFilterChipRow(
                                selected = effectiveDecafFilter,
                                counts = decafCounts,
                                onSelected = { decafFilter = it },
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                    items(visibleCoffees, key = { it.key }) { coffee ->
                        val bag = coffee.packs.firstOrNull { effectiveDecafFilter.matches(it.decafStatus) }
                        if (bag == null) {
                            val record = coffee.records.single()
                            CoffeeRecordCard(
                                record = record,
                                onClick = { onEditCoffee(record.id, null) },
                                modifier = Modifier.animateItem(),
                            )
                        } else {
                            val brewsRemaining = bag.weightG?.takeIf { it > 0f }?.let { weight ->
                                val averageDose = averageLoggedCoffeeAmount(
                                    brewLogs = allBrewLogs.filter { it.coffeeBagId == bag.id },
                                    coffeeUsageEntries = allCoffeeUsageEntries.filter { it.coffeeBagId == bag.id },
                                )
                                (weight / averageDose).toInt()
                            }
                            BagCard(
                                bag = bag,
                                dateFormat = dateFormat,
                                onTap = { selectedBagId = bag.id },
                                modifier = Modifier.animateItem(),
                                isRecommended = bag.id == topRecommendedId,
                                brewsRemaining = brewsRemaining,
                                coffeeFeedback = coffee.records.firstOrNull {
                                    it.rating != null || it.notes != null
                                },
                                coffeeIdentity = coffee.identity,
                            )
                        }
                    }
                }
            }
        }
    }

    // Add bag sheet
    val brewNowLabel = stringResource(R.string.action_brew_now)
    if (showAddSheet) {
        val recovery = rememberScanRecognitionRecovery(
            brewViewModel = brewViewModel,
            data = ScanReviewData(
                sessionId = bagDraftSessionId,
                generationId = bagDraftGenerationId,
                llmStatus = llmStatus,
                isProcessing = isProcessingScan,
                fieldEvidence = fieldEvidence,
            ),
            onRetake = {},
            enabled = !isSavingBag && recognitionPreference != RecognitionPreference.DISABLED,
        )
        val isRecognizing = isProcessingScan || recovery.isRetrying
        val recognitionPresentation = RecognitionUiStateMapper.fromPipeline(
            pipelineStatus = llmStatus,
            isProcessing = isRecognizing,
            hasValues = fieldEvidence.isNotEmpty() || ocrPrefill != null,
            unresolvedCount = fieldEvidence.values.count {
                it.confidence != com.adsamcik.starlitcoffee.util.BagFieldConfidence.HIGH
            },
            preference = recognitionPreference,
            mindlayerSupported = MindlayerAvailability.isSupported(context),
            mindlayerInstalled = mindlayerInstalled,
        )
        AddBagSheet(
            initialBarcode = detectedBarcode,
            ocrPrefill = ocrPrefill,
            initialName = offLookupName,
            initialRoaster = offLookupRoaster,
            traceabilityUrl = detectedQrUrl,
            capturedPhotoUris = capturedPhotoUris,
            fieldEvidence = fieldEvidence,
            reviewHints = reviewHints,
            recognition = recognitionPresentation,
            isProcessing = isRecognizing,
            isSaving = isSavingBag,
            saveErrorResId = saveErrorResId,
            existingBags = bags,
            onExploreQrUrl = { url, callback ->
                brewViewModel.exploreApprovedQrLink(url, callback)
            },
            onRetryLlmEnrichment = recovery.actions.onRetry,
            onEnableAi = recovery.actions.onEnable,
            onInstallLabelRecognition = recovery.actions.onInstall,
            onSetupAi = recovery.actions.onSetup,
            setupLaunchState = recovery.actions.setupState,
            onDisableLabelRecognition = recovery.actions.onDisable,
            onDismiss = {
                val discardedPhotoUris = capturedPhotoUris
                val discardedSessionId = bagDraftSessionId
                showAddSheet = false
                isProcessingScan = false
                showRetakeDialog = false
                ocrPrefill = null
                capturedPhotoUris = null
                offLookupName = null
                offLookupRoaster = null
                detectedBarcode = null
                detectedQrUrl = null
                fieldEvidence = emptyMap()
                reviewHints = emptyList()
                llmStatus = LlmEnrichmentStatus.NOT_RUN
                bagDraftGenerationId = null
                bagDraftSessionId = UUID.randomUUID().toString()
                brewViewModel.completeBagPhotoReview(discardedSessionId)
                coroutineScope.launch(Dispatchers.IO) {
                    ScanPhotoStorage.deleteStagedCaptures(
                        context.applicationContext,
                        discardedPhotoUris,
                    )
                }
            },
            onSave = save@{
                name,
                roaster,
                origin,
                region,
                farm,
                altitude,
                roastLevel,
                barcode,
                weightG,
                notes,
                variety,
                processType,
                tastingNotes,
                isDecaf,
                decafProcess,
                roastDateMillis,
                expiryDateMillis,
                ->
                val saveSessionId = bagDraftSessionId
                if (isSavingBag || !brewViewModel.beginScannedBagSave(saveSessionId)) return@save
                isSavingBag = true
                saveErrorResId = null
                val rawPhotoUris = capturedPhotoUris
                val qrUrl = detectedQrUrl
                val scanFocus = thumbnailFocus

                // Copy photos to permanent storage on background thread
                coroutineScope.launch {
                    try {
                        when (
                            val saveResult = persistScannedBag(
                                context = context,
                                brewViewModel = brewViewModel,
                                rawPhotoUris = rawPhotoUris,
                                scanSessionId = saveSessionId,
                                thumbnailFocus = scanFocus,
                                thumbnailTargetPx = THUMBNAIL_TARGET_PX,
                            ) { photoUri, photoUris ->
                                BrewViewModel.CoffeeBagInput(
                                    name = name,
                                    roaster = roaster,
                                    origin = origin,
                                    region = region,
                                    farm = farm,
                                    altitude = altitude,
                                    roastLevel = roastLevel,
                                    barcode = barcode,
                                    weightG = weightG,
                                    notes = notes,
                                    variety = variety,
                                    processType = processType,
                                    tastingNotes = tastingNotes,
                                    isDecaf = isDecaf,
                                    decafProcess = decafProcess,
                                    roastDate = roastDateMillis,
                                    expiryDate = expiryDateMillis,
                                    photoUri = photoUri,
                                    photoUris = photoUris,
                                    traceabilityUrl = qrUrl,
                                )
                            }
                        ) {
                        ScannedBagSaveResult.PhotoCopyFailed -> {
                            saveErrorResId = R.string.msg_review_photo_save_failed
                        }
                        is ScannedBagSaveResult.Failed -> {
                            Tracebox.log.error(saveResult.error, BagInventoryScreenTraceboxTemplates.FAILED_TO_SAVE_COFFEE_BAG)
                            saveErrorResId = R.string.msg_review_save_failed
                        }
                        is ScannedBagSaveResult.Saved -> {
                            brewViewModel.completeBagPhotoReview(saveSessionId)
                            showAddSheet = false
                            isProcessingScan = false
                            showRetakeDialog = false
                            ocrPrefill = null
                            capturedPhotoUris = null
                            detectedBarcode = null
                            detectedQrUrl = null
                            fieldEvidence = emptyMap()
                            reviewHints = emptyList()
                            llmStatus = LlmEnrichmentStatus.NOT_RUN
                            thumbnailFocus = null
                            bagDraftGenerationId = null
                            bagDraftSessionId = UUID.randomUUID().toString()
                            coroutineScope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = bagSaved,
                                    actionLabel = brewNowLabel,
                                    duration = SnackbarDuration.Short,
                                )
                                if (result == SnackbarResult.ActionPerformed) {
                                    onNavigateToBrewWithBag(saveResult.bagId)
                                }
                            }
                        }
                        }
                    } finally {
                        brewViewModel.finishScannedBagSave(saveSessionId)
                        isSavingBag = false
                    }
                }
            },
        )
    }

    if (showRetakeDialog) {
        AlertDialog(
            onDismissRequest = { showRetakeDialog = false },
            title = { Text(stringResource(R.string.msg_could_not_read_label)) },
            text = {
                Text(
                    reviewHints.joinToString("\n") { hint -> "• ${hint.message}" }
                        .ifBlank { "No text was detected on this bag. Try a closer shot or add details manually." },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val discardedPhotoUris = capturedPhotoUris
                        showRetakeDialog = false
                        showAddSheet = false
                        isProcessingScan = false
                        fieldEvidence = emptyMap()
                        reviewHints = emptyList()
                        llmStatus = LlmEnrichmentStatus.NOT_RUN
                        ocrPrefill = null
                        capturedPhotoUris = null
                        detectedBarcode = null
                        detectedQrUrl = null
                        offLookupName = null
                        offLookupRoaster = null
                        brewViewModel.completeBagPhotoReview(bagDraftSessionId)
                        brewViewModel.cancelBagPhotoProcessing(bagDraftSessionId)
                        coroutineScope.launch(Dispatchers.IO) {
                            ScanPhotoStorage.deleteStagedCaptures(
                                context.applicationContext,
                                discardedPhotoUris,
                            )
                        }
                        onNavigateToScan()
                    },
                ) {
                    Text(stringResource(R.string.action_retake_photo))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRetakeDialog = false }) {
                    Text(stringResource(R.string.action_add_details_manually))
                }
            },
        )
    }

    // Bag detail bottom sheet
    selectedBag?.let { bag ->
        val coffee = coffeeEntries.firstOrNull { entry -> entry.packs.any { it.id == bag.id } }
        val identity = coffee?.identity
        val coffeeName = identity?.name ?: bag.name
        val coffeeRoaster = if (identity == null) bag.roaster else identity.roaster
        var showShare by rememberSaveable(bag.id) { mutableStateOf(false) }
        val bagBrewLogs = allBrewLogs.filter { it.coffeeBagId == bag.id }
        val bagCoffeeUsageEntries = allCoffeeUsageEntries.filter { it.coffeeBagId == bag.id }
        val bagFlavorTags by brewViewModel.getFlavorTagsForBag(bag.id).collectAsStateWithLifecycle(
            initialValue = emptyList(),
        )
        BagDetailSheet(
            bag = bag,
            coffeeName = coffeeName,
            coffeeRoaster = coffeeRoaster,
            onShare = { showShare = true },
            coffeeDetails = {
                if (coffee != null) {
                    CoffeeDetails(
                        coffee = coffee,
                        bag = bag,
                        dateFormat = dateFormat,
                        enabled = !isDeletingBag,
                        onSelectPack = { selectedBagId = it },
                        onEditCoffee = { onEditCoffee(it, bag.id) },
                        onAddFeedback = { onLogTasting(bag.id) },
                        onAddBag = {
                            addPackToBagId = bag.id
                            selectedBagId = null
                        },
                    )
                }
            },
            brewLogs = bagBrewLogs,
            coffeeUsageEntries = bagCoffeeUsageEntries,
            flavorTags = bagFlavorTags,
            dateFormat = dateFormat,
            onDismiss = { selectedBagId = null },
            onStatusChange = { status ->
                brewViewModel.updateBagStatus(bag.id, status.name)
            },
            isDeleting = isDeletingBag,
            onDelete = {
                if (!isDeletingBag) {
                    isDeletingBag = true
                    coroutineScope.launch {
                        try {
                            check(brewViewModel.deleteCoffeeBagAndWait(bag)) {
                                "Coffee bag repository is unavailable"
                            }
                            selectedBagId = null
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Tracebox.log.error(error, BagInventoryScreenTraceboxTemplates.FAILED_TO_DELETE_COFFEE_BAG)
                            Toast.makeText(
                                context,
                                R.string.msg_could_not_delete,
                                Toast.LENGTH_LONG,
                            ).show()
                        } finally {
                            isDeletingBag = false
                        }
                    }
                }
            },
            onEdit = {
                selectedBagId = null
                editBagId = bag.id
            },
            onRescan = {
                selectedBagId = null
                onNavigateToRescan(bag.id)
            },
            onWeightAdjust = { bagId, weight ->
                brewViewModel.adjustBagWeight(bagId, weight)
            },
            onLogCoffeeUsed = { bagId, amountG ->
                brewViewModel.logCoffeeUse(bagId, amountG) { result ->
                    coroutineScope.launch {
                        val logged = showCoffeeUsageResult(
                            result = result,
                            resources = resources,
                            snackbarHostState = snackbarHostState,
                        ) ?: return@launch
                        brewViewModel.undoCoffeeUse(logged) { undone ->
                            if (!undone) {
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar(
                                        resources.getString(R.string.msg_could_not_undo_coffee_use),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            onSelectForBrewing = {
                selectedBagId = null
                onNavigateToBrewWithBag(bag.id)
            },
        )
        if (showShare) {
            ShareCoffeeDialog(
                name = coffeeName,
                roaster = coffeeRoaster,
                decaf = if (identity == null) bag.decafStatus else identity.decafStatus,
                bag = bag,
                brew = latestCoffeeBrew(coffee?.packs ?: listOf(bag), allBrewLogs),
                feedback = coffee?.records?.firstOrNull { it.rating != null || !it.notes.isNullOrBlank() },
                onDismiss = { showShare = false },
            )
        }
    }

    bags.firstOrNull { it.id == addPackToBagId }?.let { source ->
        val identity = identities.firstOrNull { it.id == source.coffeeId }
        AddBagToCoffeeSheet(
            coffee = BagFormCoffee(
                name = identity?.name ?: source.name,
                roaster = if (identity == null) source.roaster else identity.roaster,
                decafStatus = if (identity == null) source.decafStatus else identity.decafStatus,
            ),
            owner = SavedCoffeeBagOwner.Pack(source.id),
            existingBags = bags,
            brewViewModel = brewViewModel,
            onDismiss = {
                selectedBagId = source.id
                addPackToBagId = null
            },
            onSaved = { addPackToBagId = null },
        )
    }

    // Edit bag sheet
    editBag?.let { bag ->
        AddBagSheet(
            bagToEdit = bag,
            existingBags = bags,
            isSaving = isUpdatingBag,
            saveErrorResId = editSaveErrorResId,
            onDismiss = { editBagId = null },
            onSave = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
            onEdit = { updatedBag ->
                if (isUpdatingBag) return@AddBagSheet
                isUpdatingBag = true
                editSaveErrorResId = null
                coroutineScope.launch {
                    try {
                        check(brewViewModel.updateCoffeeBagAndWait(updatedBag)) {
                            "Coffee bag repository is unavailable"
                        }
                        editBagId = null
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Tracebox.log.error(error, BagInventoryScreenTraceboxTemplates.FAILED_TO_UPDATE_COFFEE_BAG)
                        editSaveErrorResId = R.string.msg_review_save_failed
                    } finally {
                        isUpdatingBag = false
                    }
                }
            },
        )
    }
}

@Composable
private fun CoffeeDetails(
    coffee: CoffeeCollectionEntry,
    bag: CoffeeBagEntity,
    dateFormat: SimpleDateFormat,
    enabled: Boolean,
    onSelectPack: (Long) -> Unit,
    onEditCoffee: (String) -> Unit,
    onAddFeedback: () -> Unit,
    onAddBag: () -> Unit,
) {
    TextButton(onClick = onAddBag, enabled = enabled) {
        Text(stringResource(R.string.prep_add_pack))
    }

    if (coffee.packs.size > 1) {
        var showPacks by remember { mutableStateOf(false) }
        Box {
            TextButton(onClick = { showPacks = true }, enabled = enabled) {
                Text(stringResource(R.string.label_select_coffee_bag))
            }
            DropdownMenu(expanded = showPacks, onDismissRequest = { showPacks = false }) {
                coffee.packs.sortedBy { it.packNumber }.forEach { pack ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(stringResource(R.string.prep_pack_number, pack.packNumber))
                                Text(inventoryBagStatusLabel(pack.status), style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        onClick = {
                            showPacks = false
                            onSelectPack(pack.id)
                        },
                        enabled = pack.id != bag.id,
                    )
                }
            }
        }
    }

    if (coffee.records.isEmpty()) {
        TextButton(onClick = onAddFeedback, enabled = enabled) {
            Text(stringResource(R.string.action_add_coffee_feedback))
        }
    } else {
        for (record in coffee.records) {
            TextButton(onClick = { onEditCoffee(record.id) }, enabled = enabled) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (coffee.records.size == 1) {
                            stringResource(R.string.action_edit_coffee_feedback)
                        } else {
                            dateFormat.format(Date(record.loggedAt))
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                    CoffeeRecordFeedback(record)
                }
            }
        }
    }
}

private suspend fun showCoffeeUsageResult(
    result: CoffeeUsageLogResult,
    resources: Resources,
    snackbarHostState: SnackbarHostState,
): CoffeeUsageLogResult.Logged? = when (result) {
    is CoffeeUsageLogResult.Logged -> {
        val remaining = result.updatedBag.weightG
        val message = if (remaining != null) {
            resources.getString(
                R.string.format_coffee_use_logged,
                result.entry.amountG,
                remaining,
            )
        } else {
            resources.getString(
                R.string.format_coffee_use_logged_unknown_remaining,
                result.entry.amountG,
            )
        }
        val snackbarResult = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = resources.getString(R.string.action_undo),
            duration = SnackbarDuration.Long,
        )
        result.takeIf { snackbarResult == SnackbarResult.ActionPerformed }
    }
    is CoffeeUsageLogResult.Rejected -> {
        val message = if (
            result.reason == CoffeeUsageRejection.EXCEEDS_REMAINING &&
            result.remainingG != null
        ) {
            resources.getString(R.string.msg_coffee_use_exceeds_remaining, result.remainingG)
        } else {
            resources.getString(R.string.msg_could_not_log_coffee_use)
        }
        snackbarHostState.showSnackbar(message)
        null
    }
    CoffeeUsageLogResult.Failed -> {
        snackbarHostState.showSnackbar(resources.getString(R.string.msg_could_not_log_coffee_use))
        null
    }
}

internal fun selectedInventoryBag(
    bags: List<CoffeeBagEntity>,
    selectedBagId: Long?,
): CoffeeBagEntity? = selectedBagId?.let { id -> bags.find { it.id == id } }

internal fun normalizeInventoryDecafFilter(
    selected: DecafFilter,
    regularCount: Int,
    decafCount: Int,
    hasActiveBags: Boolean = false,
): DecafFilter = if (hasActiveBags && regularCount + decafCount == 0) {
    DecafFilter.ALL
} else {
    selected.normalizedForCounts(regularCount, decafCount)
}
