package com.adsamcik.starlitcoffee.navigation

import android.app.Application
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.db.AppDatabase
import com.adsamcik.starlitcoffee.data.repository.CoffeeTastingRepository
import com.adsamcik.starlitcoffee.data.brewing.session.ActiveBrewSessionEntityMapper
import com.adsamcik.starlitcoffee.data.brewing.session.ActiveBrewSessionRestoreResult
import com.adsamcik.starlitcoffee.data.brewing.session.BrewSessionRuntime
import com.adsamcik.starlitcoffee.data.repository.CupPresetRepository
import com.adsamcik.starlitcoffee.data.repository.UserPreferencesRepository
import com.adsamcik.starlitcoffee.data.repository.StableBrewingPreferences
import com.adsamcik.starlitcoffee.data.work.BagReviewContext
import com.adsamcik.starlitcoffee.data.work.BagDraftStore
import com.adsamcik.starlitcoffee.notification.DeepLinkBus
import com.adsamcik.starlitcoffee.ui.adaptive.LocalWindowWidthClass
import com.adsamcik.starlitcoffee.ui.screen.BagInventoryScreen
import com.adsamcik.starlitcoffee.ui.screen.BarcodeScannerScreen
import com.adsamcik.starlitcoffee.ui.screen.BloomAnimationSettingsScreen
import com.adsamcik.starlitcoffee.ui.screen.BrewLogScreen
import com.adsamcik.starlitcoffee.ui.screen.BrewLogDetailScreen
import com.adsamcik.starlitcoffee.ui.screen.CalculatorBrewScreen
import com.adsamcik.starlitcoffee.ui.screen.CoffeeTastingEditorScreen
import com.adsamcik.starlitcoffee.ui.screen.BrewTimerScreen
import com.adsamcik.starlitcoffee.ui.screen.BrewSessionScreen
import com.adsamcik.starlitcoffee.ui.screen.ColdBrewStartSheet
import com.adsamcik.starlitcoffee.ui.screen.BloomTimerScreen
import com.adsamcik.starlitcoffee.ui.guidance.BuiltInInstructionAssetCatalog
import com.adsamcik.starlitcoffee.ui.guidance.BuiltInP1ExactGuidanceLoader
import com.adsamcik.starlitcoffee.ui.guidance.BuiltInP1ExactTerminologyLoader
import com.adsamcik.starlitcoffee.ui.guidance.DurableBrewSessionGuidancePreferences
import com.adsamcik.starlitcoffee.ui.guidance.GuidancePresentationLevel
import com.adsamcik.starlitcoffee.ui.guidance.P1ExactRecipeReleaseGate
import com.adsamcik.starlitcoffee.ui.guidance.shouldGateSession
import com.adsamcik.starlitcoffee.ui.screen.CupPresetEditorScreen
import com.adsamcik.starlitcoffee.ui.screen.DisplaySettingsScreen
import com.adsamcik.starlitcoffee.ui.screen.DiagnosticsScreen
import com.adsamcik.starlitcoffee.ui.screen.GrindPrepScreen
import com.adsamcik.starlitcoffee.ui.screen.GuidedScanFlow
import com.adsamcik.starlitcoffee.ui.screen.BagDraftReviewRoute
import com.adsamcik.starlitcoffee.ui.screen.MoreScreen
import com.adsamcik.starlitcoffee.ui.screen.OnboardingMethodsScreen
import com.adsamcik.starlitcoffee.data.model.BrewingSet
import com.adsamcik.starlitcoffee.data.model.SharedCoffeeFile
import com.adsamcik.starlitcoffee.ui.component.BrewingSetDraft
import com.adsamcik.starlitcoffee.ui.component.BrewActivityHost
import com.adsamcik.starlitcoffee.ui.session.ActiveBrewSessionPresentation
import com.adsamcik.starlitcoffee.ui.session.ActiveBrewSessionPresentationMapper
import com.adsamcik.starlitcoffee.ui.util.PresetIcon
import com.adsamcik.starlitcoffee.ui.component.initialBrewingSetup
import java.util.UUID
import com.adsamcik.starlitcoffee.ui.screen.OnboardingPersonalizeScreen
import com.adsamcik.starlitcoffee.ui.screen.SavedRecipesScreen
import com.adsamcik.starlitcoffee.ui.screen.SettingsScreen
import com.adsamcik.starlitcoffee.viewmodel.BagScanCaptureViewModel
import com.adsamcik.starlitcoffee.viewmodel.BagScanDraftViewModel
import com.adsamcik.starlitcoffee.viewmodel.BagScanDraftViewModelFactory
import com.adsamcik.starlitcoffee.viewmodel.BrewViewModel
import com.adsamcik.starlitcoffee.viewmodel.BrewViewModelFactory
import com.adsamcik.starlitcoffee.viewmodel.BrewLogFeedbackViewModel
import com.adsamcik.starlitcoffee.viewmodel.BrewLogFeedbackViewModelFactory
import com.adsamcik.starlitcoffee.viewmodel.BrewLogListViewModel
import com.adsamcik.starlitcoffee.viewmodel.BrewLogListViewModelFactory
import com.adsamcik.starlitcoffee.viewmodel.CoffeeTastingEditorViewModel
import com.adsamcik.starlitcoffee.viewmodel.CalculatorViewModel
import com.adsamcik.starlitcoffee.viewmodel.CupPresetEditorViewModel
import com.adsamcik.starlitcoffee.viewmodel.CupPresetEditorViewModelFactory
import com.adsamcik.starlitcoffee.viewmodel.AndroidDiagnosticHistoryClearer
import com.adsamcik.starlitcoffee.viewmodel.OnboardingViewModel
import com.adsamcik.starlitcoffee.viewmodel.OnboardingViewModelFactory
import com.adsamcik.starlitcoffee.viewmodel.SettingsViewModel
import com.adsamcik.starlitcoffee.viewmodel.SettingsViewModelFactory
import java.util.HashMap
import kotlinx.coroutines.launch

private const val IMPORTED_COFFEE_KEY = "imported_coffee"

private data class BottomNavItem(
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val route: Any,
)

private val bottomNavItems = listOf(
    BottomNavItem(R.string.nav_brew, Icons.Filled.LocalCafe, CalculatorBrew),
    BottomNavItem(R.string.nav_log, Icons.Filled.History, BrewLogList),
    BottomNavItem(R.string.nav_more, Icons.Filled.MoreHoriz, More),
)

private val bottomBarRoutes = setOf(
    CalculatorBrew::class,
    BrewLogList::class,
    More::class,
)

private val dimModeRoutes = setOf(
    BrewTimer::class,
    BrewSession::class,
    GrindPrep::class,
    BloomTimer::class,
)

@Composable
fun StarlitNavHost() {
    val navController = rememberNavController()
    val context = LocalContext.current.applicationContext
    val database = remember { AppDatabase.getInstance(context) }
    val userPreferencesRepository = remember { UserPreferencesRepository(context) }
    val cupPresetRepository = remember { CupPresetRepository(database.cupPresetDao()) }
    val tastingRepository = remember(database) { CoffeeTastingRepository(database.coffeeTastingDao()) }
    val brewViewModel: BrewViewModel = viewModel(
        factory = BrewViewModelFactory(context as Application),
    )
    val calculatorViewModel: CalculatorViewModel = viewModel {
        CalculatorViewModel(cupPresetRepository, userPreferencesRepository,
            com.adsamcik.starlitcoffee.data.repository.RecipeRepository(database.recipeDao()))
    }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRescanBagId = navBackStackEntry
        ?.takeIf { it.destination.hasRoute(RescanBag::class) }
        ?.toRoute<RescanBag>()
        ?.bagId
    val currentBagDraftSessionId = navBackStackEntry
        ?.takeIf { it.destination.hasRoute(BagDraft::class) }
        ?.toRoute<BagDraft>()
        ?.sessionId

    val userPrefs by userPreferencesRepository.userPreferences.collectAsStateWithLifecycle(
        initialValue = null,
    )
    val stableBrewingPreferences by userPreferencesRepository.brewingPreferences.collectAsStateWithLifecycle(
        initialValue = StableBrewingPreferences(emptySet(), null),
    )
    val recoverableSessions by remember(database) {
        database.activeBrewSessionDao().observeRecoverable()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val exactGuidanceLoadResult = remember(context) {
        BuiltInP1ExactGuidanceLoader.getInstance(context)
    }
    val exactTerminologyLoadResult = remember(context) {
        BuiltInP1ExactTerminologyLoader.getInstance(context)
    }
    val exactRecipeReleaseGate = remember(
        exactGuidanceLoadResult,
        exactTerminologyLoadResult,
    ) {
        P1ExactRecipeReleaseGate(
            guidanceLoadResult = exactGuidanceLoadResult,
            instructionAssets = BuiltInInstructionAssetCatalog.catalog,
            terminologyLoadResult = exactTerminologyLoadResult,
        )
    }
    val recoverableSessionId = remember(recoverableSessions, exactRecipeReleaseGate) {
        recoverableSessions.firstOrNull { entity ->
            val restored = ActiveBrewSessionEntityMapper.restore(entity)
                as? ActiveBrewSessionRestoreResult.Restored
            val recipe = restored?.value?.recipe
            recipe == null || (
                !exactRecipeReleaseGate.shouldGateSession(recipe,
                    restored.value.runtime.stagePlan.stages.map { it.definition }) &&
                    ActiveBrewSessionPresentationMapper.map(restored.value) !is ActiveBrewSessionPresentation.Available
            )
        }?.sessionId
    }
    val activitySessions = remember(recoverableSessions, exactRecipeReleaseGate) {
        recoverableSessions.mapNotNull { entity ->
            val restored = (ActiveBrewSessionEntityMapper.restore(entity)
                as? ActiveBrewSessionRestoreResult.Restored)?.value ?: return@mapNotNull null
            val recipe = restored.recipe
            if (exactRecipeReleaseGate.shouldGateSession(recipe,
                    restored.runtime.stagePlan.stages.map { it.definition }) ||
                ActiveBrewSessionPresentationMapper.map(restored) !is ActiveBrewSessionPresentation.Available
            ) {
                null
            } else {
                restored
            }
        }
    }
    val focusedSessionId = navBackStackEntry
        ?.takeIf { it.destination.hasRoute(BrewSession::class) }
        ?.toRoute<BrewSession>()
        ?.sessionId

    // Track onboarding state for methods screen → personalize screen
    val onboardingDrafts = rememberSaveable { mutableStateOf<String?>(null) }
    val onboardingActiveId = rememberSaveable { mutableStateOf<String?>(null) }
    val onboardingFirstId = rememberSaveable { mutableStateOf<String?>(null) }
    val teaSelected = rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val showBottomBar = currentDestination?.let { dest ->
        bottomBarRoutes.any { dest.hasRoute(it) }
    } ?: false
    val supportsFullscreenDimMode = currentDestination?.let { destination ->
        dimModeRoutes.any { destination.hasRoute(it) }
    } ?: false

    val widthClass = LocalWindowWidthClass.current
    // On wide windows (Medium/Expanded — tablets, foldables, landscape, desktop
    // mode), the bottom bar is replaced by a side NavigationRail per the adaptive
    // navigation guidance. This matters on Android 17 (SDK 37), where the portrait
    // lock is ignored on sw>=600dp so the app is regularly shown in wide windows.
    val useNavigationRail = showBottomBar && widthClass.isWide

    // Wait for prefs to load before rendering
    val prefs = userPrefs
    if (prefs == null) {
        Box(modifier = Modifier.fillMaxSize())
        return
    }

    val startDestination: Any = if (prefs.onboardingCompleted) CalculatorBrew else OnboardingMethods
    val snackbarHostState = remember { SnackbarHostState() }
    val sessionUnavailableMessage = stringResource(R.string.msg_brew_session_unavailable)
    val durableGuidancePreferences = remember(stableBrewingPreferences) {
        stableBrewingPreferences.toDurableGuidancePreferences()
    }

    val durableSessionRuntime = remember(context) { BrewSessionRuntime.create(context) }
    val calculatorBrewStarter = remember(brewViewModel, calculatorViewModel, durableSessionRuntime) {
        CalculatorBrewStarter(brewViewModel, calculatorViewModel, durableSessionRuntime.coordinator, scope,
            onOpenSession = { id -> navController.navigate(BrewSession(id)) { launchSingleTop = true } },
            onUnavailable = { snackbarHostState.showSnackbar(sessionUnavailableMessage) })
    }
    calculatorBrewStarter.pendingColdRequest?.let { request ->
        ColdBrewStartSheet(request.sessionId.value, calculatorBrewStarter::dismissColdStart,
            calculatorBrewStarter::startCold)
    }

    // Notification deep link → BrewLogDetail. The bus is owned by MainActivity;
    // we pop the pending id here, navigate, and clear it so a recompose doesn't
    // re-fire the navigation.
    val pendingBrewLogId by DeepLinkBus.pendingBrewLogId.collectAsStateWithLifecycle()
    LaunchedEffect(pendingBrewLogId) {
        val id = pendingBrewLogId
        if (id != null && prefs.onboardingCompleted) {
            navController.navigate(BrewLogDetail(logId = id))
            DeepLinkBus.consumeBrewLogDetail()
        }
    }

    // Notification deep link → exactly the durable brew session that emitted it.
    val pendingBrewSessionId by DeepLinkBus.pendingBrewSessionId.collectAsStateWithLifecycle()
    LaunchedEffect(pendingBrewSessionId, prefs.onboardingCompleted) {
        val id = pendingBrewSessionId
        if (!id.isNullOrBlank() && prefs.onboardingCompleted) {
            navController.navigate(BrewSession(sessionId = id)) {
                launchSingleTop = true
            }
            DeepLinkBus.consumeBrewSession()
        }
    }

    // Notification deep link → the matching analyzed coffee-bag review.
    val pendingBagAnalysis by DeepLinkBus.pendingBagAnalysis.collectAsStateWithLifecycle()
    val pendingScanReview by brewViewModel.pendingScanReview.collectAsStateWithLifecycle()
    val foregroundScanReview by brewViewModel.bagPhotoResult.collectAsStateWithLifecycle()
    var routedBagReviewKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingBagAnalysis) {
        val request = pendingBagAnalysis
        if (request != null && prefs.onboardingCompleted) {
            brewViewModel.openBagExtractionResult(request.workId, request.reviewContext)
        }
    }
    LaunchedEffect(
        pendingBagAnalysis,
        pendingScanReview,
        foregroundScanReview,
        prefs.onboardingCompleted,
        currentRescanBagId,
        currentBagDraftSessionId,
    ) {
        if (!prefs.onboardingCompleted) return@LaunchedEffect
        val request = pendingBagAnalysis
        val review = if (request != null) {
            pendingScanReview?.takeIf { it.workId == request.workId }
        } else {
            listOfNotNull(pendingScanReview, foregroundScanReview)
                .firstOrNull {
                    bagReviewDestination(it.reviewContext) is BagReviewDestination.Rescan
                }
        } ?: return@LaunchedEffect
        val reviewKey = review.workId ?: "${review.sessionId}:${review.generationId}"
        if (routedBagReviewKey != reviewKey) {
            routedBagReviewKey = reviewKey
            val durableDraft = BagDraftStore.read(context, review.sessionId)?.takeIf { it.isActive }
            if (durableDraft != null) {
                if (request != null || review.requiresInventoryBackStack) {
                    navController.navigate(BagInventory) {
                        launchSingleTop = true
                    }
                }
                if (currentBagDraftSessionId != review.sessionId) {
                    navController.navigate(BagDraft(review.sessionId)) {
                        launchSingleTop = true
                    }
                }
            } else {
                val destination = bagReviewDestination(review.reviewContext)
                val navigationPlan = bagReviewNavigationPlan(
                    destination = destination,
                    requiresInventoryBackStack = request != null || review.requiresInventoryBackStack,
                )
                val alreadyShowingRescan = shouldSuppressBagReviewNavigation(
                    hasExplicitRequest = request != null,
                    currentRescanBagId = currentRescanBagId,
                    destination = destination,
                )
                if (!alreadyShowingRescan) {
                    navigationPlan.routes.forEach { route ->
                        navController.navigate(route) { launchSingleTop = true }
                    }
                }
            }
        }
        if (request != null) {
            DeepLinkBus.consumeBagAnalysisReady()
        }
    }

    // Shared top-level navigation action used by both the bottom bar (compact)
    // and the side rail (wide) so the two stay behaviourally identical.
    val onSelectTopLevel: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun navigateToLearning() {
        navController.navigate(Learning) {
            launchSingleTop = true
        }
    }

    Scaffold(
        // Dim-capable screens deliberately hide the system bars while idle.
        // `safeDrawing` keeps the display-cutout inset even after the status
        // bar disappears, leaving the root scaffold's light surface visible
        // above the dim screen. Use visibility-aware system-bar insets for
        // these routes so their dim canvas can paint behind the cutout; the
        // DimModeScaffold preserves the inset for controls to prevent layout
        // movement during the transition.
        contentWindowInsets = if (supportsFullscreenDimMode) {
            WindowInsets.systemBars
        } else {
            ScaffoldDefaults.contentWindowInsets
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            val hasBottomNavigation = showBottomBar && !useNavigationRail
            val hasOtherSessions = prefs.onboardingCompleted && focusedSessionId == null &&
                activitySessions.isNotEmpty()
            if (hasOtherSessions || hasBottomNavigation) {
                Column(
                    modifier = if (hasBottomNavigation) Modifier else Modifier.navigationBarsPadding(),
                ) {
                    if (hasOtherSessions) {
                        BrewActivityHost(
                            sessions = activitySessions,
                            focusedSessionId = focusedSessionId,
                            onOpenSession = { id ->
                                navController.navigate(BrewSession(sessionId = id)) { launchSingleTop = true }
                            },
                        )
                    }
                    if (hasBottomNavigation) {
                        NavigationBar {
                            bottomNavItems.forEach { item ->
                                NavigationBarItem(
                                    selected = currentDestination.hasRoute(item.route::class),
                                    onClick = { onSelectTopLevel(item.route) },
                                    icon = { BottomNavigationIcon(item, stringResource(item.labelRes)) },
                                    label = { Text(stringResource(item.labelRes)) },
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                // The Scaffold reports the system-bar insets (status bar at the
                // top, nav bar at the bottom) as innerPadding, which we apply
                // above. Consume them here so descendants don't re-apply the
                // same insets: a nested Scaffold (e.g. MoreScreen) would
                // otherwise double the status-bar gap, and a bare scrollable
                // screen (e.g. SettingsScreen) would get a thick dead band of
                // doubled nav-bar inset at the bottom that clipped its content.
                .consumeWindowInsets(innerPadding),
        ) {
            if (useNavigationRail) {
                StarlitNavigationRail(
                    items = bottomNavItems,
                    currentDestination = currentDestination,
                    onSelect = onSelectTopLevel,
                )
            }
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                enterTransition = {
                    fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                        slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it / 4 }
                },
                exitTransition = {
                    fadeOut(spring(stiffness = Spring.StiffnessMediumLow))
                },
                popEnterTransition = {
                    fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                        slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { -it / 4 }
                },
                popExitTransition = {
                    fadeOut(spring(stiffness = Spring.StiffnessMediumLow)) +
                        slideOutHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it / 4 }
                },
            ) {
                // Onboarding flow
                composable<OnboardingMethods> {
                    OnboardingMethodsScreen(
                        selected = onboardingDrafts.value?.let(BrewingSetDraft::decodeList)
                            ?.find { it.set.id == onboardingFirstId.value }?.set?.method,
                        onSelect = { method ->
                            val drafts = onboardingDrafts.value?.let(BrewingSetDraft::decodeList)
                            val changed = if (drafts.isNullOrEmpty()) {
                                listOf(BrewingSetDraft(BrewingSet(UUID.randomUUID().toString(),
                                    method = method, setup = initialBrewingSetup(method))))
                            } else drafts.map { draft -> if (draft.set.id == onboardingFirstId.value) draft.withMethod(method) else draft }
                            onboardingDrafts.value = BrewingSetDraft.encodeList(changed)
                            if (onboardingFirstId.value == null) onboardingFirstId.value = changed.first().set.id
                            if (onboardingActiveId.value == null) onboardingActiveId.value = changed.first().set.id
                        },
                        onNext = { navController.navigate(OnboardingPersonalize) },
                    )
                }
                composable<OnboardingPersonalize> { backStackEntry ->
                    val onboardingViewModel: OnboardingViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = remember(userPreferencesRepository) {
                            OnboardingViewModelFactory(userPreferencesRepository)
                        },
                    )
                    val onboardingState by onboardingViewModel.uiState.collectAsStateWithLifecycle()
                    LaunchedEffect(onboardingState.completedSubmission) {
                        val submission = onboardingState.completedSubmission
                            ?: return@LaunchedEffect
                        brewViewModel.setMethod(submission.defaultMethod)
                        submission.filterType?.let(brewViewModel::setFilterType)
                        submission.grinderId?.let(brewViewModel::setGrinder)
                        onboardingViewModel.consumeCompletion()
                        navController.navigate(CalculatorBrew) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                    OnboardingPersonalizeScreen(
                        drafts = BrewingSetDraft.decodeList(requireNotNull(onboardingDrafts.value)),
                        activeId = requireNotNull(onboardingActiveId.value),
                        isSubmitting = onboardingState.isSubmitting,
                        submitFailed = onboardingState.failure,
                        onBack = {
                            // Save personalize state before going back
                            navController.popBackStack()
                        },
                        onDraftsChanged = { drafts, id ->
                            onboardingDrafts.value = BrewingSetDraft.encodeList(drafts)
                            onboardingActiveId.value = id
                            if (drafts.none { it.set.id == onboardingFirstId.value }) onboardingFirstId.value = id
                        },
                        onFinish = { sets, id ->
                            onboardingViewModel.completeSets(sets, id)
                        },
                    )
                }

                // Main app screens
                composable<CalculatorBrew> { backStackEntry ->
                    val scannedBarcode by backStackEntry.savedStateHandle
                        .getStateFlow<String?>(SCANNED_BARCODE_RESULT_KEY, null)
                        .collectAsStateWithLifecycle()
                    CalculatorBrewScreen(
                        calculatorViewModel = calculatorViewModel,
                        brewViewModel = brewViewModel,
                        onNavigateToSettings = { navController.navigate(Settings) },
                        teaSelected = teaSelected.value,
                        onTeaSelectionChange = { teaSelected.value = it },
                        onStartTea = { preset, seconds ->
                            calculatorBrewStarter.startTea(preset, seconds) {
                                teaSelected.value && navController.currentBackStackEntry == backStackEntry
                            }
                        },
                        onNavigateToBrew = {
                            brewViewModel.startNewBrewSession()
                            if (prefs.skipMethodSelection) {
                                calculatorBrewStarter.start()
                            } else {
                                navController.navigate(GrindPrep)
                            }
                        },
                        recoverableSessionId = recoverableSessionId,
                        isStartingBrew = calculatorBrewStarter.isStarting,
                        onResumeSession = { sessionId ->
                            navController.navigate(BrewSession(sessionId = sessionId)) {
                                launchSingleTop = true
                            }
                        },
                        onNavigateToBarcode = { navController.navigate(BarcodeScanner) },
                        onNavigateToBags = { navController.navigate(BagInventory) },
                        scannedBarcodeResult = scannedBarcode,
                        onScannedBarcodeResultConsumed = {
                            backStackEntry.savedStateHandle
                                .consumeOneShotResult<String>(SCANNED_BARCODE_RESULT_KEY)
                        },
                    )
                }
                p1BrewingRoutes(
                    navController = navController,
                    brewViewModel = brewViewModel,
                    durableSessionRuntime = durableSessionRuntime,
                    guidancePreferences = durableGuidancePreferences,
                    snackbarHostState = snackbarHostState,
                    configuration = P1BrewingRouteConfiguration(
                        unavailableMessage = sessionUnavailableMessage,
                        exactRecipeReleaseGate = exactRecipeReleaseGate,
                    ),
                )

                composable<BrewSession> { backStackEntry ->
                    val route = backStackEntry.toRoute<BrewSession>()
                    val sessionFlow = remember(route.sessionId) {
                        database.activeBrewSessionDao().observeById(route.sessionId)
                    }
                    BrewSessionScreen(
                        sessionId = route.sessionId,
                        sessionFlow = sessionFlow,
                        backgroundBrews = {
                            BrewActivityHost(
                                sessions = activitySessions,
                                focusedSessionId = route.sessionId,
                                onOpenSession = { id ->
                                    navController.navigate(BrewSession(sessionId = id)) { launchSingleTop = true }
                                },
                                compact = true,
                            )
                        },
                        onDispatch = { event ->
                            durableSessionRuntime.coordinator.dispatch(
                                com.adsamcik.starlitcoffee.domain.brewing.session.SessionId(
                                    route.sessionId,
                                ),
                                event,
                            )
                        },
                        onBack = {
                            if (!navController.popBackStack()) {
                                navController.navigate(CalculatorBrew) { launchSingleTop = true }
                            }
                        },
                        guidancePreferences = durableGuidancePreferences,
                        exactRecipeReleaseGate = exactRecipeReleaseGate,
                        onRememberGuidanceForProfile = { profileId, level ->
                            userPreferencesRepository.updateGuidanceForBrewerProfile(
                                profileId = profileId,
                                guidanceLevel = level.name,
                            )
                        },
                        showEnglishBrewingTerms = prefs.showEnglishBrewingTerms,
                        onShowEnglishBrewingTerms =
                            userPreferencesRepository::updateShowEnglishBrewingTerms,
                        dimModeEnabled = prefs.dimModeEnabled,
                        dimModeTrueBlack = prefs.dimModeTrueBlack,
                        dimModeReduceBrightness = prefs.dimModeReduceBrightness,
                        dimModeFullscreen = prefs.dimModeFullscreen,
                        dimModeForceDarkInLight = prefs.dimModeForceDarkInLight,
                        vibrationTheme = prefs.brewVibrationTheme,
                        bloomSpritesheetWeights = prefs.bloomSpritesheetWeights,
                        onScreenForegrounded = {
                            durableSessionRuntime.clearBackgroundStatus(
                                com.adsamcik.starlitcoffee.domain.brewing.session.SessionId(
                                    route.sessionId,
                                ),
                            )
                        },
                        onScreenBackgrounded = {
                            durableSessionRuntime.markScreenBackgrounded(
                                com.adsamcik.starlitcoffee.domain.brewing.session.SessionId(
                                    route.sessionId,
                                ),
                            )
                            scope.launch {
                                durableSessionRuntime.publishBackgroundStatus(
                                    com.adsamcik.starlitcoffee.domain.brewing.session.SessionId(
                                        route.sessionId,
                                    ),
                                )
                            }
                        },
                    )
                }

                composable<GrindPrep> { backStackEntry ->
                    val scannedBarcode by backStackEntry.savedStateHandle
                        .getStateFlow<String?>("scanned_barcode", null).collectAsStateWithLifecycle()
                    val newPackScan by backStackEntry.savedStateHandle
                        .getStateFlow("prep_new_pack_scan", false).collectAsStateWithLifecycle()
                    val consumeBarcode = {
                        backStackEntry.savedStateHandle["scanned_barcode"] = null as String?
                        backStackEntry.savedStateHandle["prep_new_pack_scan"] = false
                    }
                    GrindPrepScreen(
                        brewViewModel = brewViewModel,
                        dimModeEnabled = prefs.dimModeEnabled,
                        dimModeTrueBlack = prefs.dimModeTrueBlack,
                        dimModeReduceBrightness = prefs.dimModeReduceBrightness,
                        dimModeFullscreen = prefs.dimModeFullscreen,
                        dimModeForceDarkInLight = prefs.dimModeForceDarkInLight,
                        showBrewingInstructions = prefs.showBrewingInstructions,
                        onNavigateToBrew = calculatorBrewStarter::start,
                        isStartingBrew = calculatorBrewStarter.isStarting,
                        onScanToChoose = {
                            backStackEntry.savedStateHandle["prep_new_pack_scan"] = false
                            navController.navigate(BarcodeScanner)
                        },
                        onScanNewPack = {
                            backStackEntry.savedStateHandle["prep_new_pack_scan"] = true
                            navController.navigate(BarcodeScanner)
                        },
                        scannedChooseBarcode = scannedBarcode.takeUnless { newPackScan },
                        scannedNewPackBarcode = scannedBarcode.takeIf { newPackScan },
                        onScannedChooseBarcodeHandled = consumeBarcode,
                        onScannedNewPackBarcodeHandled = consumeBarcode,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<BloomTimer> {
                    BloomTimerScreen(
                        brewViewModel = brewViewModel,
                        bloomSpritesheetWeights = prefs.bloomSpritesheetWeights,
                        dimModeEnabled = prefs.dimModeEnabled,
                        dimModeTrueBlack = prefs.dimModeTrueBlack,
                        dimModeReduceBrightness = prefs.dimModeReduceBrightness,
                        dimModeFullscreen = prefs.dimModeFullscreen,
                        dimModeForceDarkInLight = prefs.dimModeForceDarkInLight,
                        onNavigateToBrew = {
                            navController.navigate(BrewTimer) {
                                popUpTo(GrindPrep) { inclusive = true }
                            }
                        },
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<BrewTimer> {
                    val brewSavedMsg = stringResource(R.string.snackbar_brew_saved)
                    val viewLogAction = stringResource(R.string.snackbar_action_view_log)
                    BrewTimerScreen(
                        brewViewModel = brewViewModel,
                        bloomSpritesheetWeights = prefs.bloomSpritesheetWeights,
                        dimModeEnabled = prefs.dimModeEnabled,
                        dimModeTrueBlack = prefs.dimModeTrueBlack,
                        dimModeReduceBrightness = prefs.dimModeReduceBrightness,
                        dimModeFullscreen = prefs.dimModeFullscreen,
                        dimModeForceDarkInLight = prefs.dimModeForceDarkInLight,
                        showBrewingInstructions = prefs.showBrewingInstructions,
                        vibrationTheme = prefs.brewVibrationTheme,
                        onBack = { navController.popBackStack() },
                        onComplete = {
                            // Save the brew log immediately (without feedback — user rates later)
                            brewViewModel.logBrew()
                            // Navigate back to calculator, clearing the brew flow from backstack
                            navController.navigate(CalculatorBrew) {
                                popUpTo(CalculatorBrew) { inclusive = true }
                            }
                            // Show snackbar prompting async feedback
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = brewSavedMsg,
                                    actionLabel = viewLogAction,
                                    duration = SnackbarDuration.Long,
                                )
                                if (result == SnackbarResult.ActionPerformed) {
                                    navController.navigate(BrewLogList)
                                }

                            }
                        },
                    )
                }
                composable<SavedRecipes> {
                    SavedRecipesScreen(
                        brewViewModel = brewViewModel,
                        onNavigateToAmount = {
                            teaSelected.value = false
                            navController.navigate(CalculatorBrew)
                        },
                        onBack = { navController.popBackStack() },
                        onRecipeSelected = { recipe ->
                            if (calculatorViewModel.loadRecipe(recipe)) brewViewModel.loadRecipe(recipe)
                        },
                    )
                }
                composable<BagInventory> { backStackEntry ->
                    val capturedPhotos by backStackEntry.savedStateHandle
                        .getStateFlow<String?>(CAPTURED_PHOTOS_RESULT_KEY, null)
                        .collectAsStateWithLifecycle()
                    val scanFields by backStackEntry.savedStateHandle
                        .getStateFlow<HashMap<String, String>?>(SCAN_FIELDS_RESULT_KEY, null)
                        .collectAsStateWithLifecycle()
                    val scannedBarcode by backStackEntry.savedStateHandle
                        .getStateFlow<String?>(SCANNED_BARCODE_RESULT_KEY, null)
                        .collectAsStateWithLifecycle()
                    val scanDraftTransferEncoded by backStackEntry.savedStateHandle
                        .getStateFlow<String?>(SCAN_DRAFT_TRANSFER_RESULT_KEY, null)
                        .collectAsStateWithLifecycle()
                    val scanDraftTransfer = remember(scanDraftTransferEncoded) {
                        ScanDraftTransferCodec.decode(scanDraftTransferEncoded)
                    }
                    BagInventoryScreen(
                        brewViewModel = brewViewModel,
                        coffeeRepository = tastingRepository,
                        onAddCoffee = {
                            navController.navigate(CoffeeTastingEditor(UUID.randomUUID().toString(), isNew = true))
                        },
                        onImportCoffee = { coffee ->
                            if (navController.currentBackStackEntry == backStackEntry) {
                                val encoded = SharedCoffeeFile.encode(coffee)
                                navController.navigate(CoffeeTastingEditor(UUID.randomUUID().toString(), isNew = true))
                                navController.currentBackStackEntry?.savedStateHandle?.set(IMPORTED_COFFEE_KEY, encoded)
                            }
                        },
                        onEditCoffee = { id, bagId ->
                            navController.navigate(CoffeeTastingEditor(id, bagId = bagId))
                        },
                        onNavigateToScan = { navController.navigate(GuidedScan) },
                        onBack = { navController.popBackStack() },
                        onNavigateToBrewWithBag = { bagId ->
                            brewViewModel.selectBagForBrewing(bagId)
                            teaSelected.value = false
                            navController.navigate(CalculatorBrew) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onNavigateToRescan = { bagId ->
                            navController.navigate(RescanBag(bagId))
                        },
                        onLogTasting = { bagId ->
                            navController.navigate(
                                CoffeeTastingEditor(UUID.randomUUID().toString(), isNew = true, bagId = bagId),
                            )
                        },
                        onOpenDraft = { sessionId ->
                            navController.navigate(BagDraft(sessionId))
                        },
                        capturedPhotosResult = capturedPhotos,
                        scanFieldsResult = scanFields,
                        scannedBarcodeResult = scannedBarcode,
                        scanDraftTransferResult = scanDraftTransfer,
                        onCapturedPhotosResultConsumed = {
                            backStackEntry.savedStateHandle
                                .consumeOneShotResult<String>(CAPTURED_PHOTOS_RESULT_KEY)
                        },
                        onScanFieldsResultConsumed = {
                            backStackEntry.savedStateHandle
                                .consumeOneShotResult<HashMap<String, String>>(SCAN_FIELDS_RESULT_KEY)
                        },
                        onScannedBarcodeResultConsumed = {
                            backStackEntry.savedStateHandle
                                .consumeOneShotResult<String>(SCANNED_BARCODE_RESULT_KEY)
                        },
                        onScanDraftTransferResultConsumed = {
                            backStackEntry.savedStateHandle
                                .consumeOneShotResult<String>(SCAN_DRAFT_TRANSFER_RESULT_KEY)
                        },
                    )
                }
                // Forward a back stack restored from the former Tastings destination.
                composable<CoffeeTastings> { entry ->
                    val isCurrent = navBackStackEntry == entry
                    LaunchedEffect(isCurrent) {
                        if (isCurrent) {
                            navController.navigate(BagInventory) {
                                popUpTo<CoffeeTastings> { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                }
                composable<CoffeeTastingEditor> { entry ->
                    val route = entry.toRoute<CoffeeTastingEditor>()
                    val importedCoffee = remember(entry) {
                        entry.savedStateHandle.get<String>(IMPORTED_COFFEE_KEY)?.let(SharedCoffeeFile::decode)
                    }
                    val editor: CoffeeTastingEditorViewModel = viewModel(viewModelStoreOwner = entry) {
                        CoffeeTastingEditorViewModel(
                            tastingRepository, route.tastingId, route.isNew,
                            requiresSourceBag = route.bagId != null,
                            importedCoffee = importedCoffee,
                        ) {
                            route.bagId?.let { database.coffeeBagDao().getByIdOnce(it) }
                        }
                    }
                    CoffeeTastingEditorScreen(
                        viewModel = editor,
                        repository = tastingRepository,
                        brewViewModel = brewViewModel,
                        isNew = route.isNew,
                        isImport = importedCoffee != null,
                        bagId = route.bagId,
                        isCurrent = navBackStackEntry == entry,
                        onBack = { navController.popBackStack() },
                        onFinished = {
                            if (navController.currentBackStackEntry == entry) navController.popBackStack()
                        },
                    )
                }
                composable<BrewLogList> { backStackEntry ->
                    val operationViewModel: BrewLogListViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = remember(brewViewModel) {
                            BrewLogListViewModelFactory(brewViewModel)
                        },
                    )
                    val feedbackViewModelFactory = remember(brewViewModel) {
                        BrewLogFeedbackViewModelFactory(brewViewModel)
                    }
                    BrewLogScreen(
                        brewViewModel = brewViewModel,
                        operationViewModel = operationViewModel,
                        feedbackViewModelFactory = feedbackViewModelFactory,
                        onBack = null,
                        onNavigateToDetail = { logId ->
                            navController.navigate(BrewLogDetail(logId = logId))
                        },
                    )
                }
                composable<More> {
                    MoreScreen(
                        onNavigateToLearning = {
                            navigateToLearning()
                        },
                        onNavigateToRecipes = { navController.navigate(SavedRecipes) },
                        onNavigateToBags = { navController.navigate(BagInventory) },
                        onNavigateToSettings = { navController.navigate(Settings) },
                    )
                }
                composable<Settings> { backStackEntry ->
                    val settingsViewModel: SettingsViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = remember(userPreferencesRepository, cupPresetRepository, context) {
                            SettingsViewModelFactory(
                                preferences = userPreferencesRepository,
                                cupPresetResetter = cupPresetRepository,
                                diagnosticHistoryClearer = AndroidDiagnosticHistoryClearer(context),
                            )
                        },
                    )
                    SettingsScreen(
                        viewModel = settingsViewModel,
                        cupPresetRepository = cupPresetRepository,
                        onNavigateToBloomAnimationSettings = {
                            navController.navigate(BloomAnimationSettings)
                        },
                        onNavigateToDisplaySettings = {
                            navController.navigate(DisplaySettings)
                        },
                        onNavigateToCupPresetEditor = { presetId ->
                            navController.navigate(CupPresetEditor(presetId = presetId))
                        },
                        onNavigateToDiagnostics = {
                            navController.navigate(Diagnostics)
                        },
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<Diagnostics> {
                    DiagnosticsScreen(onBack = { navController.popBackStack() })
                }
                composable<BloomAnimationSettings> { backStackEntry ->
                    val settingsViewModel: SettingsViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = remember(userPreferencesRepository) {
                            SettingsViewModelFactory(userPreferencesRepository)
                        },
                    )
                    BloomAnimationSettingsScreen(
                        viewModel = settingsViewModel,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<DisplaySettings> { backStackEntry ->
                    val settingsViewModel: SettingsViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = remember(userPreferencesRepository) {
                            SettingsViewModelFactory(userPreferencesRepository)
                        },
                    )
                    DisplaySettingsScreen(
                        viewModel = settingsViewModel,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<CupPresetEditor> { backStackEntry ->
                    val route = backStackEntry.toRoute<CupPresetEditor>()
                    val editorViewModel: CupPresetEditorViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = remember(cupPresetRepository) {
                            CupPresetEditorViewModelFactory(cupPresetRepository)
                        },
                    )
                    CupPresetEditorScreen(
                        viewModel = editorViewModel,
                        presetId = route.presetId,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<BrewLogDetail> { backStackEntry ->
                    val route = backStackEntry.toRoute<BrewLogDetail>()
                    val feedbackViewModel: BrewLogFeedbackViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = remember(brewViewModel) {
                            BrewLogFeedbackViewModelFactory(brewViewModel)
                        },
                    )
                    BrewLogDetailScreen(
                        brewViewModel = brewViewModel,
                        feedbackViewModel = feedbackViewModel,
                        logId = route.logId,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<BarcodeScanner> {
                    BarcodeScannerScreen(
                        onBack = { navController.popBackStack() },
                        onBarcodeScanned = { barcode ->
                            navController.previousBackStackEntry
                                ?.savedStateHandle
                                ?.set(SCANNED_BARCODE_RESULT_KEY, barcode)
                            navController.popBackStack()
                        },
                    )
                }
                composable<GuidedScan> {
                    val captureViewModel: BagScanCaptureViewModel = viewModel()
                    GuidedScanFlow(
                        captureViewModel = captureViewModel,
                        brewViewModel = brewViewModel,
                        onExit = { navController.popBackStack() },
                        reviewContext = BagReviewContext.addNew(),
                        onReviewReady = { sessionId ->
                            navController.navigate(BagDraft(sessionId)) {
                                popUpTo<GuidedScan> { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                    )
                }
                composable<GuidedScanDraft> { backStackEntry ->
                    val route = backStackEntry.toRoute<GuidedScanDraft>()
                    val captureViewModel: BagScanCaptureViewModel = viewModel()
                    val draft = remember(route.sessionId) {
                        BagDraftStore.read(context, route.sessionId)
                    }
                    if (draft == null || !draft.isActive) {
                        LaunchedEffect(route.sessionId) { navController.popBackStack() }
                        return@composable
                    }
                    LaunchedEffect(route.sessionId, draft.photoUris) {
                        captureViewModel.resumeCapture(
                            route.sessionId,
                            draft.photoUris.joinToString(","),
                        )
                    }
                    GuidedScanFlow(
                        captureViewModel = captureViewModel,
                        brewViewModel = brewViewModel,
                        onExit = { navController.popBackStack() },
                        reviewContext = draft.reviewContext,
                        returningToDraft = true,
                        onReviewReady = { navController.popBackStack() },
                    )
                }
                composable<BagDraft> { backStackEntry ->
                    val route = backStackEntry.toRoute<BagDraft>()
                    val draftViewModel: BagScanDraftViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = remember(route.sessionId, context) {
                            BagScanDraftViewModelFactory(context, route.sessionId)
                        },
                    )
                    val bags by brewViewModel.coffeeBags.collectAsStateWithLifecycle()
                    val inventoryLoaded by brewViewModel.isCoffeeBagInventoryLoaded
                        .collectAsStateWithLifecycle()
                    BagDraftReviewRoute(
                        draftViewModel = draftViewModel,
                        brewViewModel = brewViewModel,
                        existingBags = bags,
                        inventoryLoaded = inventoryLoaded,
                        onExit = { navController.popBackStack() },
                        onScanMore = { sessionId ->
                            navController.navigate(GuidedScanDraft(sessionId))
                        },
                        onMissing = { navController.popBackStack() },
                    )
                }
                composable<RescanBag> { backStackEntry ->
                    val route = backStackEntry.toRoute<RescanBag>()
                    val bags by brewViewModel.coffeeBags.collectAsStateWithLifecycle()
                    val inventoryLoaded by brewViewModel.isCoffeeBagInventoryLoaded
                        .collectAsStateWithLifecycle()
                    val targetStatus = rescanTargetStatus(
                        inventoryLoaded = inventoryLoaded,
                        availableBagIds = bags.map { it.id },
                        targetBagId = route.bagId,
                    )
                    if (targetStatus == RescanTargetStatus.LOADING) {
                        Box(modifier = Modifier.fillMaxSize())
                        return@composable
                    }
                    if (targetStatus == RescanTargetStatus.MISSING) {
                        LaunchedEffect(route.bagId) {
                            navController.popBackStack()
                        }
                        return@composable
                    }
                    val captureViewModel: BagScanCaptureViewModel = viewModel()
                    GuidedScanFlow(
                        captureViewModel = captureViewModel,
                        brewViewModel = brewViewModel,
                        onExit = { navController.popBackStack() },
                        reviewContext = BagReviewContext.rescan(route.bagId),
                        onReviewReady = { sessionId ->
                            navController.navigate(BagDraft(sessionId)) {
                                popUpTo<RescanBag> { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * Side navigation rail shown on wide windows (Medium / Expanded) in place of the
 * bottom navigation bar. Mirrors the bottom bar's destinations and behaviour so
 * the app's primary navigation is reachable without a bottom bar on tablets,
 * foldables, landscape phones, and desktop windows targeting Android 17.
 */
@Composable
private fun StarlitNavigationRail(
    items: List<BottomNavItem>,
    currentDestination: NavDestination?,
    onSelect: (Any) -> Unit,
) {
    NavigationRail(modifier = Modifier.fillMaxHeight()) {
        items.forEach { item ->
            val label = stringResource(item.labelRes)
            NavigationRailItem(
                selected = currentDestination?.hasRoute(item.route::class) == true,
                onClick = { onSelect(item.route) },
                icon = { BottomNavigationIcon(item, label) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun BottomNavigationIcon(item: BottomNavItem, label: String) {
    if (item.route == CalculatorBrew) {
        PresetIcon("cappuccino", contentDescription = label, modifier = Modifier.size(24.dp))
    } else {
        Icon(item.icon, contentDescription = label)
    }
}

private fun StableBrewingPreferences.toDurableGuidancePreferences():
    DurableBrewSessionGuidancePreferences = DurableBrewSessionGuidancePreferences(
        profileOverrides = guidanceByBrewerProfileId.toGuidanceLevels(),
        familyPreferences = guidanceByMethodFamilyId.toGuidanceLevels(),
    )

private fun Map<String, String>.toGuidanceLevels(): Map<String, GuidancePresentationLevel> =
    mapNotNull { (id, rawLevel) ->
        GuidancePresentationLevel.entries.firstOrNull { level -> level.name == rawLevel }
            ?.let { level -> id to level }
    }.toMap()
