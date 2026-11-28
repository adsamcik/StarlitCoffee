package com.adsamcik.starlitcoffee.ui.screen
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adsamcik.starlitcoffee.data.model.BrewVibrationTheme
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.MainActivity
import com.adsamcik.starlitcoffee.notification.BrewSessionVisibilityRegistry
import com.adsamcik.starlitcoffee.data.brewing.session.ActiveBrewSessionEntityMapper
import com.adsamcik.starlitcoffee.data.brewing.session.ActiveBrewSessionRestoreResult
import com.adsamcik.starlitcoffee.data.brewing.session.BrewSessionOperationResult
import com.adsamcik.starlitcoffee.data.db.entity.ActiveBrewSessionEntity
import com.adsamcik.starlitcoffee.domain.pickWeightedBloomSpritesheetId
import com.adsamcik.starlitcoffee.domain.brewing.TeaPreset
import com.adsamcik.starlitcoffee.domain.brewing.session.BrewSessionStatus
import com.adsamcik.starlitcoffee.domain.brewing.session.BrewStageAction
import com.adsamcik.starlitcoffee.domain.brewing.session.PendingSessionEffect
import com.adsamcik.starlitcoffee.ui.util.labelResource
import com.adsamcik.starlitcoffee.domain.brewing.session.SessionEvent
import com.adsamcik.starlitcoffee.domain.brewing.session.SessionEventId
import com.adsamcik.starlitcoffee.domain.brewing.session.StageInstanceId
import com.adsamcik.starlitcoffee.domain.brewing.session.StageActualValue
import com.adsamcik.starlitcoffee.domain.brewing.session.StageSafetyMessage
import com.adsamcik.starlitcoffee.domain.brewing.session.StageSafetySeverity
import com.adsamcik.starlitcoffee.domain.brewing.session.SessionRuntimeState
import com.adsamcik.starlitcoffee.ui.component.ExitBrewConfirmationDialog
import com.adsamcik.starlitcoffee.ui.session.ActiveBrewSessionPresentation
import com.adsamcik.starlitcoffee.ui.session.ActiveBrewSessionPresentationMapper
import com.adsamcik.starlitcoffee.ui.session.BrewSessionLiveRegion
import com.adsamcik.starlitcoffee.ui.session.BrewStageCompletionPresentation
import com.adsamcik.starlitcoffee.ui.session.CurrentBrewStagePresentation
import com.adsamcik.starlitcoffee.ui.session.DurableBrewSessionFeedback
import com.adsamcik.starlitcoffee.ui.session.playBrewTargetReachedCue
import com.adsamcik.starlitcoffee.ui.session.StageActualInputKind
import com.adsamcik.starlitcoffee.ui.guidance.BuiltInInstructionAssetCatalog
import com.adsamcik.starlitcoffee.ui.guidance.DurableBrewSessionGuidancePreferences
import com.adsamcik.starlitcoffee.ui.guidance.DurableBrewSessionGuidanceRequest
import com.adsamcik.starlitcoffee.ui.guidance.GuidancePresentationLevel
import com.adsamcik.starlitcoffee.ui.guidance.P1ExactRecipeReleaseGate
import com.adsamcik.starlitcoffee.ui.guidance.resolveBrewSessionContentSource
import com.adsamcik.starlitcoffee.ui.guidance.liveSourceWarnings
import com.adsamcik.starlitcoffee.ui.guidance.learnFacts
import com.adsamcik.starlitcoffee.ui.brewing.toBrewReaderContent
import com.adsamcik.starlitcoffee.ui.brewing.LiveBrewContent
import com.adsamcik.starlitcoffee.ui.util.DimModeScaffold
import com.adsamcik.starlitcoffee.ui.util.KeepScreenOn
import com.adsamcik.starlitcoffee.ui.util.keepScreenOnTimeoutMillis
import com.adsamcik.starlitcoffee.ui.util.rememberDimModeController
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

/**
 * Restores and presents one persisted brew session without becoming a second
 * timer engine. The periodic display refresh is intentionally visual only;
 * durable timing and automatic completion remain the coordinator/worker's
 * responsibility.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrewSessionScreen(
    sessionId: String,
    sessionFlow: Flow<ActiveBrewSessionEntity?>,
    onDispatch: suspend (SessionEvent) -> BrewSessionOperationResult,
    onBack: () -> Unit,
    guidancePreferences: DurableBrewSessionGuidancePreferences,
    exactRecipeReleaseGate: P1ExactRecipeReleaseGate,
    onRememberGuidanceForProfile: suspend (String, GuidancePresentationLevel) -> Unit,
    showEnglishBrewingTerms: Boolean = false,
    onShowEnglishBrewingTerms: suspend (Boolean) -> Unit = {},
    dimModeEnabled: Boolean = true,
    dimModeTrueBlack: Boolean = false,
    dimModeReduceBrightness: Boolean = false,
    dimModeFullscreen: Boolean = false,
    dimModeForceDarkInLight: Boolean = false,
    vibrationTheme: BrewVibrationTheme = BrewVibrationTheme.CLASSIC,
    onScreenForegrounded: () -> Unit = {},
    onScreenBackgrounded: () -> Unit = {},
    backgroundBrews: @Composable () -> Unit = {},
    bloomSpritesheetWeights: Map<String, Int> = emptyMap(),
) {
    val entity by sessionFlow.collectAsStateWithLifecycle(initialValue = null)
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowWallClockMillis by remember(sessionId) { mutableLongStateOf(System.currentTimeMillis()) }
    var dispatching by remember(sessionId) { mutableStateOf(false) }
    var showCancelDialog by remember(sessionId) { mutableStateOf(false) }
    var sessionGuidanceOverride by remember(sessionId) { mutableStateOf<GuidancePresentationLevel?>(null) }
    var sessionTerminologyOverride by remember(sessionId) { mutableStateOf<Boolean?>(null) }
    var savingGuidance by remember(sessionId) { mutableStateOf(false) }
    var actionFailureMessageResId by remember(sessionId) { mutableStateOf<Int?>(null) }
    var autoReconcileRequestedStageId by remember(sessionId) { mutableStateOf<StageInstanceId?>(null) }
    var isLifecycleResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    val scope = rememberCoroutineScope()
    var recipeStartIndex by rememberSaveable(sessionId) { mutableStateOf<Int?>(null) }
    var showHelp by rememberSaveable(sessionId) { mutableStateOf(false) }
    var showControls by rememberSaveable(sessionId) { mutableStateOf(false) }
    val bloomSpritesheetId = rememberSaveable(sessionId) {
        // Reopening the same persisted brew keeps its flower; preferences still decide eligibility.
        pickWeightedBloomSpritesheetId(bloomSpritesheetWeights, random = Random(sessionId.hashCode())).orEmpty()
    }.takeIf(String::isNotEmpty)
    val screenState = rememberSaveableStateHolder()
    val currentOnScreenForegrounded by rememberUpdatedState(onScreenForegrounded)
    val currentOnScreenBackgrounded by rememberUpdatedState(onScreenBackgrounded)
    val dimController = rememberDimModeController(featureEnabled = dimModeEnabled)

    val restored = remember(entity) { entity?.let(ActiveBrewSessionEntityMapper::restore) }
    val presentation = remember(restored, nowWallClockMillis) {
        restored?.let { ActiveBrewSessionPresentationMapper.map(it, nowWallClockMillis) }
    }
    val restoredSession = (restored as? ActiveBrewSessionRestoreResult.Restored)?.value
    val persistedRecipe = restoredSession?.recipe
    val tea = TeaPreset.forSessionLabel(restoredSession?.executionContext?.logPresentation?.methodLabel)
    val contentSource = remember(restoredSession?.recipe, restoredSession?.runtime?.stagePlan,
        exactRecipeReleaseGate, guidancePreferences) {
        restoredSession?.let {
            resolveBrewSessionContentSource(it.recipe, it.runtime.stagePlan.stages.map { stage -> stage.definition },
                exactRecipeReleaseGate, guidancePreferences)
        }
    }
    val terminologyUiCopy = contentSource?.terminology
    val reader = contentSource?.reader
    val readerGuide = reader?.exactGuide
    val readerContent = remember(reader) {
        reader?.resolution?.toBrewReaderContent(
            key = persistedRecipe?.builtInRecipeId ?: sessionId,
            instructionAssets = BuiltInInstructionAssetCatalog.catalog,
            exactGuide = reader.exactGuide,
            reviewedGuide = reader.reviewedGuide,
        )
    }
    val canReadAhead = readerContent?.let {
        it.readableSteps.isNotEmpty() || it.commonContent.isNotEmpty() || it.overview != null
    } == true
    val showEnglishTerminology = sessionTerminologyOverride ?: showEnglishBrewingTerms
    if (contentSource?.executionBlocked == true) {
        BackHandler(onBack = onBack)
        Column(Modifier.fillMaxSize()) {
            BrewSessionUnavailable(hasSession = true, onBack = onBack, modifier = Modifier.weight(1f))
            backgroundBrews()
        }
        return
    }
    val guidanceResolver = contentSource?.resolver

    val guidanceResolution = remember(
        guidanceResolver,
        restoredSession?.recipe,
        presentation,
        guidancePreferences,
        sessionGuidanceOverride,
    ) {
        val availablePresentation = presentation as? ActiveBrewSessionPresentation.Available
        if (restoredSession != null && availablePresentation != null) {
            guidanceResolver?.resolve(
                DurableBrewSessionGuidanceRequest(
                    methodFamilyId = restoredSession.recipe.methodFamilyId,
                    brewerProfileId = restoredSession.recipe.brewerProfileId,
                    currentStage = availablePresentation.currentStage,
                    preferences = guidancePreferences.copy(sessionOverride = sessionGuidanceOverride),
                ),
            )
        } else {
            null
        }
    }

    val status = (presentation as? ActiveBrewSessionPresentation.Available)?.status
    val activity = LocalContext.current.findActivity() as? MainActivity
    val isPictureInPicture = activity?.isShowingBrewPictureInPicture == true
    if (presentation is ActiveBrewSessionPresentation.Available) {
        DisposableEffect(sessionId, lifecycleOwner) {
            val foregroundHandle = BrewSessionVisibilityRegistry.foregroundHandle(sessionId)
            fun markForeground() {
                foregroundHandle.onResumed()
                isLifecycleResumed = true
                currentOnScreenForegrounded()
            }
            fun markBackground() {
                isLifecycleResumed = false
                currentOnScreenBackgrounded()
                foregroundHandle.onPaused()
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> markForeground()
                    Lifecycle.Event.ON_PAUSE -> markBackground()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            val initiallyResumed = lifecycleOwner.lifecycle.currentState
                .isAtLeast(Lifecycle.State.RESUMED)
            isLifecycleResumed = initiallyResumed
            if (initiallyResumed) {
                markForeground()
            } else {
                currentOnScreenBackgrounded()
            }
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                val wasResumed = isLifecycleResumed
                if (wasResumed) currentOnScreenBackgrounded()
                foregroundHandle.dispose()
            }
        }
    }

    val shouldOfferPictureInPicture = (presentation as? ActiveBrewSessionPresentation.Available)
        ?.let(::shouldOfferPictureInPicture)
        ?: false
    val availablePresentation = presentation as? ActiveBrewSessionPresentation.Available
    val preparation = remember(restoredSession, contentSource) {
        if (restoredSession != null && contentSource != null) {
            reviewedBrewPreparation(restoredSession.recipe, restoredSession.runtime, contentSource)
        } else null
    }
    val stickyPrimaryAction = availablePresentation?.let {
        if (preparation != null) BrewSessionPrimaryAction.START else primaryBrewSessionAction(it.actions)
    }
    if (shouldOfferPictureInPicture && !isPictureInPicture) {
        KeepScreenOn(
            timeoutMillis = keepScreenOnTimeoutMillis((MAX_PICTURE_IN_PICTURE_STAGE_MILLIS / MILLIS_PER_SECOND).toInt()),
        )
    }
    availablePresentation?.takeIf { tea == null }?.let { activePresentation ->
        DurableBrewSessionFeedback(
            presentation = activePresentation,
            vibrationTheme = vibrationTheme,
            dimController = dimController,
            enabled = isLifecycleResumed && !isPictureInPicture,
        )
    }
    LaunchedEffect(activity, status) {
        if (status == BrewSessionStatus.RUNNING) {
            activity?.requestBrewNotificationPermission()
        }
    }
    DisposableEffect(activity, shouldOfferPictureInPicture) {
        activity?.setBrewPictureInPictureAvailable(shouldOfferPictureInPicture)
        onDispose { activity?.setBrewPictureInPictureAvailable(false) }
    }

    val shouldRefreshDisplay = status == BrewSessionStatus.RUNNING &&
        (isLifecycleResumed || (isPictureInPicture && shouldOfferPictureInPicture))
    LaunchedEffect(sessionId, shouldRefreshDisplay) {
        if (!shouldRefreshDisplay) return@LaunchedEffect
        while (true) {
            nowWallClockMillis = System.currentTimeMillis()
            delay(DISPLAY_REFRESH_MILLIS)
        }
    }
    val teaFinished = tea != null && status == BrewSessionStatus.COMPLETED
    val teaLogPending = teaFinished && availablePresentation?.isTimerOnly == false && entity?.completedLogId == null
    LaunchedEffect(status) {
        if (status == BrewSessionStatus.CANCELLED) onBack()
    }
    LaunchedEffect(teaFinished, teaLogPending, isLifecycleResumed) {
        if (teaFinished && !teaLogPending && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onBack()
    }

    val dispatch: (SessionEvent) -> Unit = { event ->
        if (!dispatching) {
            dispatching = true
            scope.launch {
                try {
                    when (val result = onDispatch(event)) {
                        is BrewSessionOperationResult.Active -> actionFailureMessageResId = null
                        is BrewSessionOperationResult.PendingEffect -> actionFailureMessageResId =
                            R.string.msg_could_not_save_changes.takeIf {
                                tea != null && result.effect is PendingSessionEffect.FinalizeBrewLog
                            }

                        is BrewSessionOperationResult.NotFound -> {
                            actionFailureMessageResId = R.string.msg_brew_session_not_found
                            onBack()
                        }

                        is BrewSessionOperationResult.Unavailable,
                        is BrewSessionOperationResult.ConcurrentUpdate -> {
                            actionFailureMessageResId = R.string.msg_brew_session_unavailable
                            showControls = false
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    actionFailureMessageResId = R.string.msg_brew_session_unavailable
                    showControls = false
                } finally {
                    dispatching = false
                }
            }
        }
    }

    if (tea != null && availablePresentation != null) {
        val context = LocalContext.current
        val teaTimerReached = availablePresentation.userTimerRemainingMillis?.let { it == 0L }
        var observedCountdown by remember(sessionId) { mutableStateOf(false) }
        LaunchedEffect(teaTimerReached, isLifecycleResumed) {
            if (teaTimerReached == true && isLifecycleResumed) {
                dimController.wake()
                if (observedCountdown && !brewReminderAccess(context, vibrationTheme).notifications) {
                    context.playBrewTargetReachedCue(vibrationTheme)
                }
                if (availablePresentation.userTimer?.reached == false) dispatch(SessionEvent.Reconcile())
            }
            observedCountdown = teaTimerReached == false && isLifecycleResumed
        }
    }

    val expiredAutomaticStageId = (presentation as? ActiveBrewSessionPresentation.Available)
        ?.takeIf { it.status == BrewSessionStatus.RUNNING }
        ?.currentStage
        ?.takeIf { stage -> stage.advanceConstraint.isSatisfied && stage.completion.isAutomaticDeadlineReached() }
        ?.stageInstanceId
    LaunchedEffect(expiredAutomaticStageId, dispatching) {
        if (expiredAutomaticStageId == null) {
            autoReconcileRequestedStageId = null
        } else if (!dispatching && autoReconcileRequestedStageId != expiredAutomaticStageId) {
            autoReconcileRequestedStageId = expiredAutomaticStageId
            dispatch(SessionEvent.Reconcile())
        }
    }

    if (isPictureInPicture) {
        val availablePresentation = presentation as? ActiveBrewSessionPresentation.Available
        if (availablePresentation == null) {
            BrewSessionLoading()
        } else {
            BrewSessionPictureInPictureContent(
                presentation = availablePresentation,
                isBoundedStage = shouldOfferPictureInPicture,
            )
        }
        return
    }

    val recipeIndex = recipeStartIndex
    val recipeVisible = recipeIndex != null && readerContent != null
    val recipeScreenKey = "recipe_$sessionId"
    val returnToBrew: () -> Unit = {
        screenState.removeState(recipeScreenKey)
        recipeStartIndex = null
    }
    BackHandler(onBack = if (recipeVisible) returnToBrew else onBack)
    DimModeScaffold(
        controller = dimController,
        modifier = Modifier.fillMaxSize(),
        trueBlackBackground = dimModeTrueBlack,
        reduceBrightness = dimModeReduceBrightness,
        hideSystemBars = dimModeFullscreen,
        forceDarkInLight = dimModeForceDarkInLight,
    ) {
        if (recipeIndex != null && readerContent != null) {
            screenState.SaveableStateProvider(recipeScreenKey) {
                LiveBrewRecipeScreen(
                    recipe = readerContent,
                    initialIndex = recipeIndex,
                    clockRunning = availablePresentation?.let {
                        it.status == BrewSessionStatus.RUNNING && it.hasPhysicalClockStarted && it.isPhysicalOriginKnown &&
                            restoredSession?.runtime?.physicalClock?.endedElapsedMillis == null
                    } == true,
                    onReturnToBrew = returnToBrew,
                )
            }
            return@DimModeScaffold
        }
        screenState.SaveableStateProvider(sessionId) {
            Scaffold(
                bottomBar = {
                    Column {
                        actionFailureMessageResId?.let { messageResId ->
                            Text(stringResource(messageResId), color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                                    .semantics { liveRegion = LiveRegionMode.Assertive })
                        }
                        if (teaLogPending) {
                            CenteredBrewActions(
                                primaryLabel = stringResource(R.string.action_save),
                                onPrimary = { dispatch(SessionEvent.Reconcile()) },
                                enabled = !dispatching,
                                backgroundBrews = backgroundBrews,
                            )
                        } else if (tea != null && availablePresentation != null) {
                            val teaAction = when {
                                availablePresentation.actions.canStart -> BrewSessionPrimaryAction.START
                                availablePresentation.userTimerRemainingMillis == 0L && availablePresentation.actions.canFinish ->
                                    BrewSessionPrimaryAction.FINISH
                                else -> null
                            }
                            if (teaAction != null) {
                                CenteredBrewActions(
                                    primaryLabel = stringResource(if (teaAction == BrewSessionPrimaryAction.START) {
                                        R.string.action_start_timer
                                    } else R.string.action_brew_done),
                                    onPrimary = { dispatch(teaAction.event()) },
                                    enabled = !dispatching,
                                    backgroundBrews = backgroundBrews,
                                )
                            } else {
                                backgroundBrews()
                            }
                        } else if (availablePresentation?.status == BrewSessionStatus.COMPLETED) {
                            CenteredBrewActions(primaryLabel = stringResource(R.string.action_brew_done), onPrimary = onBack,
                                enabled = entity?.completedLogId != null || availablePresentation.isTimerOnly,
                                backgroundBrews = backgroundBrews)
                        } else if (availablePresentation != null && stickyPrimaryAction != null) {
                            BrewSessionPrimaryActionBar(
                                action = stickyPrimaryAction,
                                presentation = availablePresentation,
                                isDispatching = dispatching,
                                onDispatch = dispatch,
                                equipmentProfileId = persistedRecipe?.reviewedGuide?.profileId ?: persistedRecipe?.brewerProfileId,
                                backgroundBrews = backgroundBrews,
                                preparedStageId = preparation?.stageId,
                            )
                        } else {
                            backgroundBrews()
                        }
                    }
                },
                topBar = {
                    BrewSessionHeader(
                        onBack = onBack,
                        onHelp = if (tea == null && availablePresentation != null) {
                            { showHelp = true }
                        } else null,
                        title = tea?.let { stringResource(it.labelResource()) },
                        onControls = if (tea != null && availablePresentation?.actions?.canCancel == true) {
                            { showControls = true }
                        } else null,
                    )
                },
            ) { innerPadding ->
                when (presentation) {
                    null -> BrewSessionLoading(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    )

                    is ActiveBrewSessionPresentation.Unavailable -> BrewSessionUnavailable(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        hasSession = entity != null,
                        onBack = onBack,
                    )

                    is ActiveBrewSessionPresentation.Available -> if (teaFinished) {
                        CenteredBrewBody(Modifier.fillMaxSize().padding(innerPadding)) {
                            if (teaLogPending && dispatching) Text(stringResource(R.string.msg_brew_session_finishing))
                        }
                    } else if (tea != null) {
                        TeaSteepContent(presentation, vibrationTheme, Modifier.fillMaxSize().padding(innerPadding))
                    } else BrewSessionContent(
                        presentation = presentation,
                        completedLogId = entity?.completedLogId,
                        isDispatching = dispatching,
                        onDispatch = dispatch,
                        liveContent = guidanceResolution?.let { resolution ->
                            projectLiveBrewContent(
                                resolution, persistedRecipe?.brewerProfileId,
                                primaryLiveBrewCue(presentation.currentStage?.referenceCues.orEmpty()),
                                minimal = presentation.isTimerOnly ||
                                    (persistedRecipe?.calculatorSetup != null && restoredSession?.runtime?.physicalClock == null) ||
                                    resolution.policy?.level == GuidancePresentationLevel.UTILITIES_ONLY,
                                showSupportingCopy = !presentation.currentStage.isFocusedPour(persistedRecipe?.brewerProfileId),
                                requiredWarnings = contentSource?.requiredWarnings?.get(presentation.currentStage?.contentId).orEmpty(),
                            )
                        } ?: LiveBrewContent(target = primaryLiveBrewCue(presentation.currentStage?.referenceCues.orEmpty())),
                        runtime = restoredSession?.runtime,
                        bloomSpritesheetId = bloomSpritesheetId,
                        equipmentProfileId = persistedRecipe?.reviewedGuide?.profileId ?: persistedRecipe?.brewerProfileId,
                        preparation = preparation,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    )
                }
            }
        }
    }
    if (recipeVisible) return
    if (showControls && availablePresentation != null) {
        ModalBottomSheet(onDismissRequest = { showControls = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.action_brew_controls), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() })
                if (tea == null) BrewSessionTimerControl(availablePresentation, enabled = !dispatching, onDispatch = dispatch)
                if (tea == null && availablePresentation.hasPhysicalClockStarted && availablePresentation.isPhysicalOriginKnown) {
                    BrewReminderAccess(vibrationTheme)
                }
                if (tea == null && availablePresentation.actions.canPause) {
                    TextButton(enabled = !dispatching, onClick = {
                        dispatch(SessionEvent.SetGuidancePaused(!availablePresentation.isGuidancePaused, newEventId()))
                    }) {
                        Text(stringResource(if (availablePresentation.isGuidancePaused) R.string.action_resume_brew_guide
                            else R.string.action_pause_brew_guide))
                    }
                    Text(stringResource(R.string.msg_brew_clock_keeps_running), style = MaterialTheme.typography.bodySmall)
                }
                val requestCancel = { showControls = false; showCancelDialog = true }
                if (tea == null) {
                    BrewSessionSecondaryControls(availablePresentation, dispatching, dispatch, requestCancel)
                } else if (availablePresentation.actions.canCancel) {
                    OutlinedButton(enabled = !dispatching, onClick = requestCancel) {
                        Text(stringResource(R.string.action_cancel_brew))
                    }
                }
                TextButton(onClick = { showControls = false }) { Text(stringResource(R.string.action_return_to_live_brew)) }
            }
        }
    }
    if (showHelp && availablePresentation != null) {
        // Help restores full source copy without changing the live guidance preference or recipe.
        val helpResolution = remember(guidanceResolver, persistedRecipe, availablePresentation.currentStage,
            guidanceResolution?.policy) {
            persistedRecipe?.let { recipe ->
                guidanceResolver?.resolve(DurableBrewSessionGuidanceRequest(
                    recipe.methodFamilyId, recipe.brewerProfileId, availablePresentation.currentStage,
                    guidancePreferences.copy(sessionOverride = GuidancePresentationLevel.FULL),
                ))?.copy(policy = guidanceResolution?.policy)
            }
        }
        ModalBottomSheet(onDismissRequest = { showHelp = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.action_brew_help), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() })
                restoredSession?.executionContext?.logPresentation?.methodLabel?.let {
                    Text(com.adsamcik.starlitcoffee.ui.util.localizedBrewMethodLabel(it),
                        style = MaterialTheme.typography.titleMedium)
                }
                BrewRecipeQuantities(persistedRecipe)
                if (availablePresentation.hasPhysicalClockStarted && availablePresentation.isPhysicalOriginKnown) {
                    Text(stringResource(R.string.label_elapsed) + " " +
                        brewHeroDuration(availablePresentation.totalActiveElapsedMillis),
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (availablePresentation.status != BrewSessionStatus.COMPLETED) {
                    TextButton(onClick = { showHelp = false; showControls = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.action_brew_controls))
                    }
                }
                if (canReadAhead) {
                    TextButton(onClick = {
                        showHelp = false
                        recipeStartIndex = readerContent.liveRecipeIndexFor(availablePresentation.currentStage?.contentId)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.action_brew_recipe))
                    }
                }
                helpResolution?.let { resolution ->
                    BrewSessionGuidancePanel(
                        resolution = resolution,
                        sessionOverride = sessionGuidanceOverride,
                        onSessionOverride = { sessionGuidanceOverride = it },
                        onRememberForBrewer = { level ->
                            val profileId = persistedRecipe?.brewerProfileId
                            if (!savingGuidance && profileId != null) {
                                savingGuidance = true
                                scope.launch {
                                    try {
                                        onRememberGuidanceForProfile(profileId, level)
                                        sessionGuidanceOverride = null
                                    } finally { savingGuidance = false }
                                }
                            }
                        },
                        terminologyUiCopy = terminologyUiCopy,
                        showEnglishTerminology = showEnglishTerminology,
                        onShowEnglishTerminology = { enabled ->
                            sessionTerminologyOverride = enabled
                            scope.launch { onShowEnglishBrewingTerms(enabled) }
                        },
                        sourceExplanations = (readerGuide?.stageFactsByContentId ?: reader?.reviewedGuide?.learnFacts().orEmpty())
                            .mapNotNull { (id, facts) -> facts.explanation?.let { id to it } }.toMap(),
                        showFullExplanations = true,
                        equipmentProfileId = persistedRecipe?.brewerProfileId,
                    )
                }
                availablePresentation.currentStage?.let { stage ->
                    BrewSessionSafety(availablePresentation.safetyMessages)
                    BrewSessionReferenceCues(sessionId, stage.referenceCues)
                }
                TextButton(onClick = { showHelp = false }) { Text(stringResource(R.string.action_return_to_live_brew)) }
            }
        }
    }
    if (showCancelDialog) {
        ExitBrewConfirmationDialog(
            onConfirm = {
                showCancelDialog = false
                dispatch(SessionEvent.Cancel(newEventId()))
            },
            onDismiss = { showCancelDialog = false },
        )
    }
}

@Composable
private fun BrewSessionPictureInPictureContent(
    presentation: ActiveBrewSessionPresentation.Available,
    isBoundedStage: Boolean,
) {
    val stage = presentation.currentStage
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stage?.action?.label()
                    ?: stringResource(R.string.screen_brew_session_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!isBoundedStage) {
                // Android cannot force-close an existing PiP window. Once the
                // stage needs manual, observed, actual, or long-form attention,
                // stop presenting it as a timer and ask the user to expand it.
                Text(
                    text = stringResource(
                        when (presentation.status) {
                            BrewSessionStatus.COMPLETED -> R.string.msg_brew_session_finished
                            BrewSessionStatus.PAUSED -> R.string.msg_brew_session_paused
                            else -> R.string.msg_brew_notification_step_started
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            val remainingMillis = stage?.completion?.remainingMillis()?.let { stageRemaining ->
                maxOf(stageRemaining, brewAdvanceWaitMillis(presentation) ?: 0L)
            }
            val time = remainingMillis?.let { formatDuration(it, roundUp = true) }
                ?: formatDuration(presentation.totalActiveElapsedMillis)
            Text(
                text = time,
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Light,
            )
            Text(
                text = stringResource(
                    if (remainingMillis == null) R.string.label_elapsed else R.string.label_remaining,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BrewSessionLoading(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun BrewSessionUnavailable(
    hasSession: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(
                if (hasSession) R.string.msg_brew_session_unavailable else R.string.msg_brew_session_not_found,
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onBack) {
            Text(stringResource(R.string.action_back))
        }
    }
}

@Composable
internal fun BrewSessionContent(
    presentation: ActiveBrewSessionPresentation.Available,
    completedLogId: Long?,
    isDispatching: Boolean,
    onDispatch: (SessionEvent) -> Unit,
    liveContent: LiveBrewContent,
    runtime: SessionRuntimeState?,
    bloomSpritesheetId: String?,
    modifier: Modifier = Modifier,
    equipmentProfileId: String? = null,
    preparation: ReviewedBrewPreparation? = null,
) {
    val stage = presentation.currentStage
    val pourFocus = stage.isFocusedPour(equipmentProfileId)
    val target = liveHeroTarget(stage, liveContent.target, equipmentProfileId)
    val progressLabel = presentation.stageProgress.currentStageNumber?.let { number ->
        stringResource(R.string.format_brew_stage_progress, number, presentation.stageProgress.totalStageCount)
    }.orEmpty()
    val statusDescription = if (preparation != null) BrewStageAction.PREPARE.label() else
        stringResource(R.string.cd_brew_session_status, stage?.action?.label().orEmpty(), progressLabel)
    CenteredBrewBody(modifier) {
        Box(Modifier.fillMaxWidth()) {
            // Announce stage changes without placing ticking clocks in a live region.
            if (stage != null) Spacer(Modifier.size(1.dp).semantics {
                contentDescription = statusDescription
                liveRegion = if (presentation.accessibility.liveRegion == BrewSessionLiveRegion.ASSERTIVE)
                    LiveRegionMode.Assertive else LiveRegionMode.Polite
            })
            if (preparation != null) {
                ReviewedBrewPreparationHero(preparation, bloomSpritesheetId)
            } else {
                BrewSessionHero(presentation, runtime, bloomSpritesheetId,
                    target = target, promoteTarget = pourFocus || stage?.action in setOf(
                        BrewStageAction.ADD_COFFEE, BrewStageAction.ADD_WATER, BrewStageAction.BLOOM))
            }
        }
        if (presentation.status == BrewSessionStatus.COMPLETED) {
            if (completedLogId == null && !presentation.isTimerOnly) {
                Text(stringResource(R.string.msg_brew_session_finishing), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            LiveBrewWarnings(preparation?.warnings ?:
                liveSourceWarnings(liveContent.warnings, equipmentProfileId, stage?.contentId, stage?.action))
            BrewSessionSafety(presentation.safetyMessages.filter {
                it.severity != StageSafetySeverity.ADVICE
            }, compact = true)
            stage?.let { BrewSessionStageCard(it, isDispatching, onDispatch,
                showAdvanceConstraint = brewAdvanceWaitMillis(presentation) == null) }
            if (presentation.userTimerRemainingMillis == 0L) {
                Text(stringResource(R.string.msg_brew_reminder_reached), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (!presentation.isPhysicalOriginKnown) {
                BrewSessionTimerControl(presentation, enabled = !isDispatching, onDispatch = onDispatch)
            }
        }
    }
}

private fun CurrentBrewStagePresentation?.isFocusedPour(equipmentProfileId: String?): Boolean {
    if (this == null) return false
    return action == BrewStageAction.POUR || hasPulsarWaterHeightTarget(contentId, equipmentProfileId)
}

@Composable
private fun BrewSessionStageCard(
    stage: CurrentBrewStagePresentation,
    isDispatching: Boolean,
    onDispatch: (SessionEvent) -> Unit,
    showAdvanceConstraint: Boolean,
) {
    val needsInput = when (stage.completion) {
        is BrewStageCompletionPresentation.ActualValue,
        is BrewStageCompletionPresentation.ObservedEvent,
        is BrewStageCompletionPresentation.ExternalMarker -> true
        else -> false
    }
    if ((stage.advanceConstraint.isSatisfied || !showAdvanceConstraint) && !needsInput) return
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!stage.advanceConstraint.isSatisfied && showAdvanceConstraint) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        stage.advanceConstraint.stageRemainingMillis
                            .takeIf { remaining -> remaining > 0L }
                            ?.let { remaining ->
                                Text(
                                    stringResource(
                                        R.string.format_brew_stage_wait_before_next,
                                        formatDuration(remaining, roundUp = true),
                                    ),
                                )
                            }
                        stage.advanceConstraint.brewRemainingMillis
                            .takeIf { remaining -> remaining > 0L }
                            ?.let { remaining ->
                                Text(
                                    stringResource(
                                        R.string.format_brew_clock_wait_before_next,
                                        formatDuration(remaining, roundUp = true),
                                    ),
                                )
                            }
                    }
                }
            }
            when (val completion = stage.completion) {
                BrewStageCompletionPresentation.Manual -> {
                    // The footer is the explicit physical confirmation.
                }

                BrewStageCompletionPresentation.Immediate -> {
                    // The existing completion action remains in the footer.
                }

                is BrewStageCompletionPresentation.Countdown -> {
                    // Already shown with the physical clock.
                }

                is BrewStageCompletionPresentation.ElapsedRange -> {
                    // Already shown with the physical clock.
                }

                is BrewStageCompletionPresentation.ActualValue -> ActualValueControl(
                    completion = completion,
                    isDispatching = isDispatching,
                    onDispatch = onDispatch,
                )

                is BrewStageCompletionPresentation.ObservedEvent -> {
                    Text(stringResource(R.string.msg_brew_stage_observation))
                    Button(
                        enabled = !completion.alreadyRecorded && !isDispatching,
                        onClick = {
                            onDispatch(
                                SessionEvent.RecordObservation(
                                    completion.observationId,
                                    newEventId(),
                                ),
                            )
                        },
                    ) {
                        Text(stringResource(R.string.action_mark_observed))
                    }
                }

                is BrewStageCompletionPresentation.ExternalMarker -> {
                    Text(stringResource(R.string.msg_brew_stage_observation))
                    Button(
                        enabled = !completion.alreadyRecorded && !isDispatching,
                        onClick = {
                            onDispatch(
                                SessionEvent.RecordMarker(
                                    completion.markerId,
                                    newEventId(),
                                ),
                            )
                        },
                    ) {
                        Text(stringResource(R.string.action_mark_signal_received))
                    }
                }
            }
        }
    }
}

@Composable
private fun ActualValueControl(
    completion: BrewStageCompletionPresentation.ActualValue,
    isDispatching: Boolean,
    onDispatch: (SessionEvent) -> Unit,
) {
    var text by remember(completion.inputKind) {
        mutableStateOf(completion.recordedGrams?.toString().orEmpty())
    }
    val value = text.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    Text(stringResource(R.string.format_brew_stage_target_grams, completion.targetGrams))
    completion.recordedGrams?.let { recorded ->
        Text(stringResource(R.string.format_brew_stage_recorded_grams, recorded))
    }
    Text(stringResource(R.string.format_brew_stage_remaining_grams, completion.remainingGrams))
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(stringResource(R.string.label_measured_amount)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        enabled = value != null && !isDispatching,
        onClick = {
            value?.let { grams ->
                onDispatch(SessionEvent.RecordActual(completion.inputKind.event(grams), newEventId()))
            }
        },
    ) {
        Text(stringResource(R.string.action_save_measurement))
    }
}

@Composable
private fun BrewSessionSafety(messages: List<StageSafetyMessage>, compact: Boolean = false) {
    messages.forEach { message ->
        val critical = message.severity == StageSafetySeverity.CRITICAL
        val contentColor = if (critical) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSurfaceVariant
        Row(
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                liveRegion = if (critical) {
                    LiveRegionMode.Assertive
                } else {
                    LiveRegionMode.Polite
                }
            }.then(if (critical) Modifier.background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.large)
                .padding(12.dp) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(message.severity.icon(), contentDescription = if (critical && !compact) null else stringResource(message.severity.labelRes()),
                tint = contentColor, modifier = Modifier.size(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (critical && !compact) {
                    Text(
                        text = stringResource(message.severity.labelRes()),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                    )
                }
                Text(stringResource(message.messageRes()), style = MaterialTheme.typography.bodySmall, color = contentColor)
            }
        }
    }
}

internal fun StageSafetySeverity.labelRes(): Int = when (this) {
    StageSafetySeverity.CRITICAL -> R.string.label_brew_safety_critical
    StageSafetySeverity.WARNING -> R.string.label_brew_safety_warning
    StageSafetySeverity.ADVICE -> R.string.label_brew_safety_note
}

private fun StageSafetySeverity.icon() = when (this) {
    StageSafetySeverity.CRITICAL -> Icons.Filled.Warning
    StageSafetySeverity.WARNING -> Icons.Outlined.WarningAmber
    StageSafetySeverity.ADVICE -> Icons.Outlined.Info
}

@Composable
private fun BrewSessionSecondaryControls(
    presentation: ActiveBrewSessionPresentation.Available,
    isDispatching: Boolean,
    onDispatch: (SessionEvent) -> Unit,
    onCancelRequest: () -> Unit,
) {
    if (!presentation.actions.canPause && !presentation.actions.canSkip && !presentation.actions.canCancel) return

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (presentation.actions.canPause) {
            TextButton(
                enabled = !isDispatching,
                onClick = { onDispatch(SessionEvent.Pause(newEventId())) },
            ) {
                Text(stringResource(R.string.action_pause_brew_clock))
            }
        }
        if (presentation.actions.canSkip) {
            TextButton(
                enabled = !isDispatching,
                onClick = { onDispatch(SessionEvent.Skip(newEventId())) },
            ) {
                Text(stringResource(R.string.action_skip))
            }
        }
        if (presentation.actions.canCancel) {
            OutlinedButton(
                enabled = !isDispatching,
                onClick = onCancelRequest,
            ) {
                Text(stringResource(R.string.action_cancel_brew))
            }
        }
    }
}

@Composable
internal fun BrewStageAction.label(): String = stringResource(labelResource())

private fun BrewStageCompletionPresentation.isAutomaticDeadlineReached(): Boolean = when (this) {
    is BrewStageCompletionPresentation.Countdown -> remainingMillis <= 0L
    is BrewStageCompletionPresentation.ElapsedRange -> maximumRemainingMillis <= 0L
    else -> false
}

private fun BrewStageCompletionPresentation.remainingMillis(): Long? = when (this) {
    is BrewStageCompletionPresentation.Countdown -> remainingMillis
    is BrewStageCompletionPresentation.ElapsedRange -> maximumRemainingMillis
    else -> null
}

private fun StageActualInputKind.event(grams: Double): StageActualValue = when (this) {
    StageActualInputKind.ADDED_AMOUNT_GRAMS -> StageActualValue.AddedAmount(grams)
    StageActualInputKind.CUMULATIVE_AMOUNT_GRAMS -> StageActualValue.CumulativeAmount(grams)
    StageActualInputKind.BEVERAGE_YIELD_GRAMS -> StageActualValue.BeverageYield(grams)
}

private fun StageSafetyMessage.messageRes(): Int = when {
    code == "food_refrigerate_4c_during_steep" -> R.string.msg_cold_brew_refrigerated
    code.containsAny("power_off", "unplug") -> R.string.warning_brew_safety_power_off_unplug
    code.contains("hot_outlet") -> R.string.warning_brew_safety_hot_outlet
    code.contains("gravity_brewer_no_pressure") -> R.string.warning_brew_safety_gravity_no_pressure
    code.contains("aeropress_standard_orientation") -> R.string.warning_brew_safety_aeropress_upright
    code.contains("aeropress_sturdy_vessel") -> R.string.warning_brew_safety_aeropress_press
    code.containsAny("open_flame", "unattended") -> R.string.warning_brew_safety_open_flame
    code.containsAny("hot_metal", "hot_glass") -> R.string.warning_brew_safety_hot_metal
    code.containsAny("overflow", "boil_over") -> R.string.warning_brew_safety_overflow
    code.containsAny("stable", "stability") -> R.string.warning_brew_safety_stability
    code.containsAny("food", "refriger") -> R.string.warning_brew_safety_food_storage
    code.containsAny("hot_liquid", "burn") -> R.string.warning_brew_safety_hot_liquid
    else -> R.string.warning_brew_safety_generic
}

private fun String.containsAny(vararg fragments: String): Boolean = fragments.any(::contains)

internal fun shouldOfferPictureInPicture(
    presentation: ActiveBrewSessionPresentation.Available,
): Boolean {
    if (presentation.status != BrewSessionStatus.RUNNING) return false
    return when (val completion = presentation.currentStage?.completion) {
        is BrewStageCompletionPresentation.Countdown -> {
            completion.targetElapsedMillis <= MAX_PICTURE_IN_PICTURE_STAGE_MILLIS
        }

        is BrewStageCompletionPresentation.ElapsedRange -> {
            completion.maximumElapsedMillis <= MAX_PICTURE_IN_PICTURE_STAGE_MILLIS
        }

        else -> false
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun formatDuration(millis: Long, roundUp: Boolean = false): String {
    val seconds = (if (roundUp) brewCountdownSeconds(millis) else millis.coerceAtLeast(0L) / MILLIS_PER_SECOND)
        .coerceAtMost(Int.MAX_VALUE.toLong())
    return if (seconds >= 3_600L) String.format(Locale.getDefault(), "%d:%02d:%02d", seconds / 3_600L,
        seconds % 3_600L / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)
    else String.format(Locale.getDefault(), "%d:%02d", seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)
}

private fun newEventId(): SessionEventId = SessionEventId("ui:${UUID.randomUUID()}")

private const val DISPLAY_REFRESH_MILLIS = 1_000L
private const val MAX_PICTURE_IN_PICTURE_STAGE_MILLIS = 20L * 60L * 1_000L
private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
