package com.adsamcik.starlitcoffee.ui.screen

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.brewing.teaDetails
import com.adsamcik.starlitcoffee.data.brewing.BrewLogMeasurementContextResolver
import com.adsamcik.starlitcoffee.data.db.entity.BrewLogEntity
import com.adsamcik.starlitcoffee.data.model.BrewMethod
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.model.FlavorDescriptor
import com.adsamcik.starlitcoffee.data.model.FilterType
import com.adsamcik.starlitcoffee.data.model.TasteFeedback as TasteFeedbackModel
import com.adsamcik.starlitcoffee.ui.component.DetailRow
import com.adsamcik.starlitcoffee.ui.component.BrewMeasurementsBottomSheet
import com.adsamcik.starlitcoffee.ui.component.BrewQuantitySummary
import com.adsamcik.starlitcoffee.ui.component.CoffeeBagSelector
import com.adsamcik.starlitcoffee.ui.component.shareBrewCard
import com.adsamcik.starlitcoffee.ui.util.displayNameRes
import com.adsamcik.starlitcoffee.ui.util.emoji
import com.adsamcik.starlitcoffee.ui.util.localizedDisplayName
import com.adsamcik.starlitcoffee.ui.util.localizedBrewMethodLabel
import com.adsamcik.starlitcoffee.ui.component.FlavorTagPicker
import com.adsamcik.starlitcoffee.ui.component.BrewRatingRow
import com.adsamcik.starlitcoffee.domain.BeverageOutputEstimator
import com.adsamcik.starlitcoffee.viewmodel.BrewViewModel
import com.adsamcik.starlitcoffee.viewmodel.BrewLogFeedbackSubmission
import com.adsamcik.starlitcoffee.viewmodel.BrewLogFeedbackSaveTarget
import com.adsamcik.starlitcoffee.viewmodel.BrewLogFeedbackViewModel
import com.adsamcik.starlitcoffee.viewmodel.requiresFollowUpFeedbackSave
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import dev.tracebox.Tracebox
import dev.tracebox.api.LogTemplate

private object BrewLogDetailScreenTraceboxTemplates {
    val FAILED_TO_DELETE_BREW_LOG = LogTemplate.of("Failed to delete brew log")
    val FAILED_TO_UPDATE_BREW_MEASUREMENTS = LogTemplate.of("Failed to update brew measurements")
    val FAILED_TO_CLEAR_BREW_MEASUREMENTS = LogTemplate.of("Failed to clear brew measurements")
    val FAILED_TO_UPDATE_BREW_LOG_COFFEE_BAG = LogTemplate.of("Failed to update brew log coffee bag")
    val FAILED_TO_CLEAR_BREW_LOG_COFFEE_BAG = LogTemplate.of("Failed to clear brew log coffee bag")
    val FAILED_TO_PARSE_TASTE_FEEDBACK = LogTemplate.of("Failed to parse taste feedback")
}

private val FlavorDescriptorSetSaver: Saver<MutableState<Set<FlavorDescriptor>>, ArrayList<String>> = Saver(
    save = { state -> ArrayList(state.value.map { it.name }) },
    restore = { list ->
        mutableStateOf(
            list.mapNotNull { runCatching { FlavorDescriptor.valueOf(it) }.getOrNull() }.toSet(),
        )
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrewLogDetailScreen(
    brewViewModel: BrewViewModel,
    feedbackViewModel: BrewLogFeedbackViewModel,
    logId: Long,
    onBack: () -> Unit,
    selectionRequestLogId: Long? = null,
    onSelectionReady: (Long) -> Unit = {},
    onSelectionSaveFailed: (Long) -> Unit = {},
){
    val context = LocalContext.current
    val resources = LocalResources.current
    val bags by brewViewModel.coffeeBags.collectAsStateWithLifecycle()
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()) }
    var log by remember { mutableStateOf<BrewLogEntity?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var showSavedConfirmation by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val feedbackState by feedbackViewModel.uiState.collectAsStateWithLifecycle()
    val isSaving = feedbackState.isSaving

    // Editable state — survives rotation, dark-mode toggle, multi-window resize, process death.
    var rating by rememberSaveable { mutableFloatStateOf(0f) }
    var selectedDescriptors by rememberSaveable(saver = FlavorDescriptorSetSaver) {
        mutableStateOf(emptySet<FlavorDescriptor>())
    }
    var notes by rememberSaveable { mutableStateOf("") }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var isUpdatingBag by remember { mutableStateOf(false) }
    var showMeasurementsSheet by rememberSaveable { mutableStateOf(false) }
    var isUpdatingMeasurements by remember { mutableStateOf(false) }
    var measurementSaveError by remember { mutableStateOf<String?>(null) }

    // Track whether the editable state has been seeded from the loaded entity / flavor tags.
    // Saved across config changes so the entity-load LaunchedEffect doesn't overwrite restored
    // user edits after a rotation.
    var hasSeededRatingNotes by rememberSaveable { mutableStateOf(false) }
    var hasSeededDescriptors by rememberSaveable { mutableStateOf(false) }

    // Initial values are derived from the loaded entity (transient — re-derived on each composition).
    var initialRating by remember { mutableFloatStateOf(0f) }
    var initialDescriptors by remember { mutableStateOf(emptySet<FlavorDescriptor>()) }
    var initialNotes by remember { mutableStateOf("") }

    val hasChanges = rating != initialRating ||
        selectedDescriptors != initialDescriptors ||
        notes != initialNotes

    // Persist any unsaved feedback before leaving the screen so users don't
    // lose ratings/notes when they navigate back without tapping Save.
    val currentSubmission = BrewLogFeedbackSubmission(
        logId = logId,
        rating = rating.takeIf { it > 0f },
        notes = notes,
        tasteFeedback = log?.tasteFeedback,
        descriptors = selectedDescriptors.map { it.displayName }.toSet(),
    )
    val completeTarget: (BrewLogFeedbackSaveTarget) -> Unit = { target ->
        when (target) {
            BrewLogFeedbackSaveTarget.Stay -> Unit
            BrewLogFeedbackSaveTarget.Back -> onBack()
            is BrewLogFeedbackSaveTarget.SelectLog -> onSelectionReady(target.logId)
        }
    }
    val saveChanges: (BrewLogFeedbackSaveTarget) -> Unit = saveChanges@{ target ->
        if (!hasChanges || log == null) {
            if (!isSaving) completeTarget(target)
            return@saveChanges
        }
        feedbackViewModel.save(currentSubmission, target)
    }
    val saveAndExit = { saveChanges(BrewLogFeedbackSaveTarget.Back) }
    val isSelectionSavePending = selectionRequestLogId != null

    BackHandler {
        if (!isLoading && !isDeleting && !isSelectionSavePending) saveAndExit()
    }

    LaunchedEffect(selectionRequestLogId, isLoading, isDeleting, log) {
        val requestedLogId = selectionRequestLogId ?: return@LaunchedEffect
        if (!isLoading && !isDeleting) {
            saveChanges(BrewLogFeedbackSaveTarget.SelectLog(requestedLogId))
        }
    }

    LaunchedEffect(feedbackState.completion) {
        val completion = feedbackState.completion ?: return@LaunchedEffect
        val persisted = completion.submission
        initialRating = persisted.rating ?: 0f
        initialDescriptors = FlavorDescriptor.entries.filterTo(mutableSetOf()) {
            persisted.descriptors.contains(it.displayName)
        }
        initialNotes = persisted.notes
        showSavedConfirmation = true
        feedbackViewModel.consumeCompletion()

        if (completion.target != BrewLogFeedbackSaveTarget.Stay) {
            if (requiresFollowUpFeedbackSave(persisted, currentSubmission)) {
                feedbackViewModel.save(currentSubmission, completion.target)
            } else {
                completeTarget(completion.target)
            }
        }
    }

    LaunchedEffect(feedbackState.failure) {
        val failedTarget = feedbackState.failure ?: return@LaunchedEffect
        if (failedTarget is BrewLogFeedbackSaveTarget.SelectLog) {
            onSelectionSaveFailed(failedTarget.logId)
        }
        Toast.makeText(context, R.string.msg_could_not_save_changes, Toast.LENGTH_LONG).show()
        feedbackViewModel.consumeFailure()
    }

    // Load log entity
    LaunchedEffect(logId) {
        val entity = brewViewModel.getBrewLogById(logId)
        log = entity
        if (entity != null) {
            // Always sync `initial*` so hasChanges is computed against the persisted state.
            initialRating = entity.rating ?: 0f
            initialNotes = entity.freeformNotes ?: ""
            // Only seed editable state on first load, not after rotation (where user edits
            // were just restored by rememberSaveable).
            if (!hasSeededRatingNotes) {
                rating = entity.rating ?: 0f
                notes = entity.freeformNotes ?: ""
                hasSeededRatingNotes = true
            }
        }
        isLoading = false
    }

    // Load flavor tags
    val flavorTags by brewViewModel.getFlavorTagsForLog(logId).collectAsStateWithLifecycle(
        initialValue = emptyList(),
    )
    val localizedFlavorTags = flavorTags.map { tag ->
        FlavorDescriptor.entries.find { it.displayName == tag.descriptor }
            ?.let { resources.getString(it.displayNameRes()) }
            ?: tag.descriptor
    }

    // Sync initial flavor tags once loaded
    LaunchedEffect(flavorTags) {
        if (flavorTags.isNotEmpty()) {
            val descriptors = flavorTags.mapNotNull { tag ->
                FlavorDescriptor.entries.find { it.displayName == tag.descriptor }
            }.toSet()
            initialDescriptors = descriptors
            if (!hasSeededDescriptors) {
                selectedDescriptors = descriptors
                hasSeededDescriptors = true
            }
        }
    }

    // Persist edits when leaving the screen via system back or toolbar back. This makes the
    // explicit Save button optional — Back-press can no longer silently discard rating/chip/
    // notes edits.

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { if (!isDeleting) showDeleteDialog = false },
            title = { Text(stringResource(R.string.dialog_delete_brew_title)) },
            text = { Text(stringResource(R.string.dialog_delete_brew_message)) },
            confirmButton = {
                TextButton(
                    enabled = !isDeleting,
                    onClick = {
                        val entity = log ?: return@TextButton
                        isDeleting = true
                        scope.launch {
                            runBrewLogMutation(
                                action = {
                                    check(brewViewModel.deleteBrewLogAndWait(entity)) {
                                        "Brew log repository is unavailable"
                                    }
                                    showDeleteDialog = false
                                    onBack()
                                },
                                onFailure = { error ->
                                    Tracebox.log.error(error, BrewLogDetailScreenTraceboxTemplates.FAILED_TO_DELETE_BREW_LOG)
                                    Toast.makeText(
                                        context,
                                        R.string.msg_could_not_delete,
                                        Toast.LENGTH_LONG,
                                    ).show()
                                },
                                onFinished = { isDeleting = false },
                            )
                        }
                    },
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeleting,
                    onClick = { showDeleteDialog = false },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    val measurementContext = remember(log) {
        log?.let(BrewLogMeasurementContextResolver::resolve)
    }
    if (showMeasurementsSheet) {
        log?.let { currentLog ->
            val currentMeasurementContext = measurementContext ?: return@let
            BrewMeasurementsBottomSheet(
                estimatedCoffeeDoseG = currentMeasurementContext.plannedCoffeeG,
                estimatedWaterInputG = currentMeasurementContext.plannedWaterInputG,
                estimatedBeverageOutputG = currentMeasurementContext.frozenExpectedOutputG,
                measuredWaterInputG = currentLog.measuredWaterInputG,
                measuredBeverageOutputG = currentLog.measuredBeverageOutputG,
                isSaving = isUpdatingMeasurements,
                saveError = measurementSaveError,
                onDismissRequest = {
                    showMeasurementsSheet = false
                    measurementSaveError = null
                },
                onSaveMeasurements = { waterInputG, beverageOutputG ->
                    if (!isUpdatingMeasurements) {
                        isUpdatingMeasurements = true
                        measurementSaveError = null
                        scope.launch {
                            runBrewLogMutation(
                                action = {
                                    check(
                                        brewViewModel.updateBrewLogMeasurementsAndWait(
                                            logId = currentLog.id,
                                            waterInputG = waterInputG,
                                            beverageOutputG = beverageOutputG,
                                        ),
                                    ) { "Brew log measurements could not be updated" }
                                    log = log?.copy(
                                        measuredWaterInputG = waterInputG,
                                        measuredBeverageOutputG = beverageOutputG,
                                    )
                                    showMeasurementsSheet = false
                                },
                                onFailure = { error ->
                                    Tracebox.log.error(error, BrewLogDetailScreenTraceboxTemplates.FAILED_TO_UPDATE_BREW_MEASUREMENTS)
                                    measurementSaveError = resources.getString(
                                        R.string.msg_could_not_save_changes,
                                    )
                                },
                                onFinished = { isUpdatingMeasurements = false },
                            )
                        }
                    }
                },
                onRemoveMeasurements = {
                    if (!isUpdatingMeasurements) {
                        isUpdatingMeasurements = true
                        measurementSaveError = null
                        scope.launch {
                            runBrewLogMutation(
                                action = {
                                    check(
                                        brewViewModel.updateBrewLogMeasurementsAndWait(
                                            logId = currentLog.id,
                                            waterInputG = null,
                                            beverageOutputG = null,
                                        ),
                                    ) { "Brew log measurements could not be cleared" }
                                    log = log?.copy(
                                        measuredWaterInputG = null,
                                        measuredBeverageOutputG = null,
                                    )
                                    showMeasurementsSheet = false
                                },
                                onFailure = { error ->
                                    Tracebox.log.error(error, BrewLogDetailScreenTraceboxTemplates.FAILED_TO_CLEAR_BREW_MEASUREMENTS)
                                    measurementSaveError = resources.getString(
                                        R.string.msg_could_not_save_changes,
                                    )
                                },
                                onFinished = { isUpdatingMeasurements = false },
                            )
                        }
                    }
                },
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.screen_brew_details_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = saveAndExit,
                        enabled = !isDeleting && !isSelectionSavePending,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val entity = log ?: return@IconButton
                            val bagName = entity.coffeeBagId?.let { bagId ->
                                bags.find { it.id == bagId }?.let { bag ->
                                    bag.name + (bag.roaster?.let { " · $it" } ?: "")
                                }
                            }
                            shareBrewCard(context, entity, bagName, localizedFlavorTags)
                        },
                    ) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = stringResource(R.string.action_share_brew),
                        )
                    }
                    IconButton(
                        onClick = { showDeleteDialog = true },
                        enabled = !isSaving && !isDeleting,
                        modifier = Modifier.testTag("delete_brew_log_button"),
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.label_loading), style = MaterialTheme.typography.bodyLarge)
            }
            return@Scaffold
        }

        val entity = log
        if (entity == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.msg_brew_not_found), style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(16.dp))
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.action_go_back))
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // --- Brew Info ---
            val decafSuffix = stringResource(R.string.label_decaf_suffix)
            val tea = remember(entity) { entity.teaDetails() }
            val method = runCatching { BrewMethod.valueOf(entity.method) }.getOrNull()
            val methodLabel = if (tea != null) localizedBrewMethodLabel(entity.method) else
                method?.localizedDisplayName() ?: entity.method
            Text(
                text = buildString {
                    append(methodLabel)
                    if (entity.isDecaf) append(decafSuffix)
                },
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier
                    .padding(start = 8.dp, top = 8.dp)
                    .semantics { heading() },
            )
            Text(
                text = dateFormat.format(Date(entity.createdAt)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, bottom = 16.dp),
            )

            if (tea != null) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tea.temperatureC?.let {
                        DetailRow(stringResource(R.string.label_temperature), formatNumber(it.toDouble()))
                    }
                    tea.steepSeconds?.let {
                        DetailRow(stringResource(R.string.tea_steep_time), brewHeroDuration(it * 1_000L))
                    }
                }
            } else {
                val directBeverageYield = BrewLogMeasurementContextResolver
                    .isDirectBeverageYield(entity)
                val unsupportedLegacyEstimate = method != null &&
                    BeverageOutputEstimator.modelFor(method) == null &&
                    !directBeverageYield
                val displayedBeverageOutputG = when {
                    directBeverageYield -> entity.expectedBeverageOutputG ?: entity.waterG
                    unsupportedLegacyEstimate -> null
                    else -> entity.expectedBeverageOutputG
                }
                BrewQuantitySummary(
                    estimatedCoffeeDoseG = measurementContext?.plannedCoffeeG ?: entity.doseG,
                    estimatedWaterInputG = if (directBeverageYield) {
                        null
                    } else {
                        measurementContext?.plannedWaterInputG ?: entity.waterG.takeIf { it > 0f }
                    },
                    estimatedBeverageOutputG = displayedBeverageOutputG,
                    measuredWaterInputG = entity.measuredWaterInputG.takeIf { measurementContext != null },
                    measuredBeverageOutputG = entity.measuredBeverageOutputG.takeIf {
                        measurementContext != null
                    },
                    measurementsEnabled = !isUpdatingMeasurements && !isDeleting,
                    beverageOutputIsEstimate = !directBeverageYield,
                    onEditMeasurements = measurementContext?.let {
                        {
                            measurementSaveError = null
                            showMeasurementsSheet = true
                        }
                    },
                )

                Spacer(modifier = Modifier.height(12.dp))
                entity.reviewedRecipe()?.quantities?.brewWaterInputMl?.let { ml ->
                    Text("${stringResource(R.string.label_water)}: ${formatNumber(ml)} mL",
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(8.dp))
                }

                ElevatedCard(
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.label_coffee_bag),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                        )
                        CoffeeBagSelector(
                            bags = bags,
                            selectedBag = bags.find { it.id == entity.coffeeBagId },
                            onSelectBag = { bagId ->
                                if (isUpdatingBag) return@CoffeeBagSelector
                                isUpdatingBag = true
                                scope.launch {
                                    runBrewLogMutation(
                                        action = {
                                            check(brewViewModel.updateBrewLogBagAndWait(entity.id, bagId))
                                            log = entity.copy(coffeeBagId = bagId)
                                        },
                                        onFailure = { error ->
                                            Tracebox.log.error(
                                                error,
                                                BrewLogDetailScreenTraceboxTemplates.FAILED_TO_UPDATE_BREW_LOG_COFFEE_BAG,
                                            )
                                            Toast.makeText(
                                                context,
                                                R.string.msg_could_not_save_changes,
                                                Toast.LENGTH_LONG,
                                            ).show()
                                        },
                                        onFinished = { isUpdatingBag = false },
                                    )
                                }
                            },
                            onClearBag = {
                                if (isUpdatingBag) return@CoffeeBagSelector
                                isUpdatingBag = true
                                scope.launch {
                                    runBrewLogMutation(
                                        action = {
                                            check(brewViewModel.updateBrewLogBagAndWait(entity.id, null))
                                            log = entity.copy(coffeeBagId = null)
                                        },
                                        onFailure = { error ->
                                            Tracebox.log.error(error, BrewLogDetailScreenTraceboxTemplates.FAILED_TO_CLEAR_BREW_LOG_COFFEE_BAG)
                                            Toast.makeText(
                                                context,
                                                R.string.msg_could_not_save_changes,
                                                Toast.LENGTH_LONG,
                                            ).show()
                                        },
                                        onFinished = { isUpdatingBag = false },
                                    )
                                }
                            },
                        )

                        if (entity.brewTimeSeconds != null && entity.brewTimeSeconds > 0) {
                            val min = entity.brewTimeSeconds / 60
                            val sec = entity.brewTimeSeconds % 60
                            DetailRow(stringResource(R.string.label_brew_time), "%d:%02d".format(min, sec))
                        }

                        if (entity.isDecaf) {
                            DetailRow(stringResource(R.string.label_coffee_type), stringResource(R.string.label_decaf))
                        }

                        if (entity.grindSetting != null) {
                            DetailRow(stringResource(R.string.label_grind), entity.grindSetting)
                        }

                        if (entity.filterType != null) {
                            val filterDisplayName = FilterType.entries
                                .find { it.name == entity.filterType }?.localizedDisplayName()
                                ?: entity.filterType
                            DetailRow(stringResource(R.string.label_filter), filterDisplayName)
                        }

                        if (entity.tasteFeedback != null) {
                            val feedback = try {
                                TasteFeedbackModel.valueOf(entity.tasteFeedback)
                            } catch (e: Exception) {
                                Tracebox.log.error(e, BrewLogDetailScreenTraceboxTemplates.FAILED_TO_PARSE_TASTE_FEEDBACK)
                                null
                            }
                            if (feedback != null) {
                                DetailRow(stringResource(R.string.label_taste), "${feedback.emoji()} ${stringResource(feedback.displayNameRes())}")
                            }
                        }
                    }
                }

            }

            Spacer(modifier = Modifier.height(24.dp))

            // --- Rating ---
            Text(
                text = stringResource(R.string.label_rating),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .padding(start = 8.dp, bottom = 8.dp)
                    .semantics { heading() },
            )

            BrewRatingRow(
                selected = BrewRating.fromStoredValue(rating),
                onSelect = { rating = it.storedValue },
                modifier = Modifier.padding(start = 8.dp),
            )

            Spacer(modifier = Modifier.height(24.dp))

            // --- Flavor Tags ---
            Text(
                text = stringResource(R.string.label_flavor_notes),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp, bottom = 8.dp).semantics { heading() },
            )
            FlavorTagPicker(
                selectedTags = selectedDescriptors,
                onTagToggle = { descriptor ->
                    selectedDescriptors = if (descriptor in selectedDescriptors) {
                        selectedDescriptors - descriptor
                    } else {
                        selectedDescriptors + descriptor
                    }
                },
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            Spacer(modifier = Modifier.height(24.dp))

            // --- Notes ---
            Text(
                text = stringResource(R.string.label_notes),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp, bottom = 8.dp).semantics { heading() },
            )
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                placeholder = { Text(stringResource(R.string.hint_add_notes)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .testTag("detail_notes_input"),
                minLines = 2,
                maxLines = 4,
                shape = MaterialTheme.shapes.small,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                ),
            )

            Spacer(modifier = Modifier.height(24.dp))

            // --- Save ---
            if (hasChanges) {
                FilledTonalButton(
                    onClick = {
                        saveChanges(BrewLogFeedbackSaveTarget.Stay)
                    },
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .testTag("save_changes_button"),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }

            // Brief "Saved ✓" confirmation so user knows the save worked
            if (showSavedConfirmation && !hasChanges) {
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(2000L)
                    showSavedConfirmation = false
                }
                Text(
                    text = stringResource(R.string.action_saved),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}
private suspend fun runBrewLogMutation(
    action: suspend () -> Unit,
    onFailure: (Exception) -> Unit,
    onFinished: () -> Unit,
) {
    try {
        action()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        onFailure(error)
    } finally {
        onFinished()
    }
}
