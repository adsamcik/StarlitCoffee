package com.adsamcik.starlitcoffee.ui.screen

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.domain.brewing.QuantityRole
import com.adsamcik.starlitcoffee.ui.brewing.LiveBrewContent
import com.adsamcik.starlitcoffee.ui.session.BrewStageReferenceCuePresentation
import com.adsamcik.starlitcoffee.domain.brewing.session.StageMassReference
import com.adsamcik.starlitcoffee.domain.brewing.session.StageTargetQualifier
import com.adsamcik.starlitcoffee.domain.brewing.StageContentId
import com.adsamcik.starlitcoffee.domain.brewing.StageId
import com.adsamcik.starlitcoffee.domain.brewing.StagePlanId
import com.adsamcik.starlitcoffee.domain.brewing.session.BrewStageDefinition
import com.adsamcik.starlitcoffee.domain.brewing.session.CompiledBrewStage
import com.adsamcik.starlitcoffee.domain.brewing.session.CompiledStagePlan
import com.adsamcik.starlitcoffee.domain.brewing.session.SessionId
import com.adsamcik.starlitcoffee.domain.brewing.session.SessionRuntimeState
import com.adsamcik.starlitcoffee.domain.brewing.session.StageAdvanceConstraint
import com.adsamcik.starlitcoffee.domain.brewing.session.StageCompletionMode
import com.adsamcik.starlitcoffee.domain.brewing.session.StageRuntimeProgress
import com.adsamcik.starlitcoffee.domain.brewing.session.StageInstanceId
import com.adsamcik.starlitcoffee.domain.brewing.session.StageRunStatus
import com.adsamcik.starlitcoffee.domain.brewing.session.UserBrewTimer
import com.adsamcik.starlitcoffee.domain.brewing.session.BrewSessionStatus
import com.adsamcik.starlitcoffee.domain.brewing.session.BrewStageAction
import com.adsamcik.starlitcoffee.ui.component.BrewActivityStrip
import com.adsamcik.starlitcoffee.ui.guidance.BuiltInGuidancePlacement
import com.adsamcik.starlitcoffee.ui.guidance.DurableBrewGuidanceAvailability
import com.adsamcik.starlitcoffee.ui.guidance.DurableBrewGuidanceVisualStatus
import com.adsamcik.starlitcoffee.ui.guidance.DurableBrewSessionGuidanceResolution
import com.adsamcik.starlitcoffee.ui.guidance.PulsarLearnGuideCatalog
import com.adsamcik.starlitcoffee.ui.guidance.ResolvedBrewGuidanceContent
import com.adsamcik.starlitcoffee.ui.session.ActiveBrewSessionPresentation
import com.adsamcik.starlitcoffee.ui.session.BrewStageCompletionPresentation
import com.adsamcik.starlitcoffee.ui.session.BrewStageAdvanceConstraintPresentation
import com.adsamcik.starlitcoffee.ui.session.CurrentBrewStagePresentation
import com.adsamcik.starlitcoffee.ui.session.BrewActivityPresentation
import com.adsamcik.starlitcoffee.ui.session.BrewActivityState
import com.adsamcik.starlitcoffee.ui.session.BrewSessionAccessibilityPresentation
import com.adsamcik.starlitcoffee.ui.session.BrewSessionActionAvailability
import com.adsamcik.starlitcoffee.ui.session.BrewSessionLiveRegion
import com.adsamcik.starlitcoffee.ui.session.BrewSessionStageProgressPresentation
import com.adsamcik.starlitcoffee.ui.theme.StarlitCoffeeTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Narrow, large-text checks for truthful clocks and independently accessible background brews. */
class MinimalBrewAccessibilityTest {
    @get:Rule
    val rule = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun sourceCountdownAndCustomReminderKeepSeparateLabelsWithBloomAt200Percent() {
        val stageId = StageInstanceId(StageId("countdown"), 1)
        val stage = CurrentBrewStagePresentation(stageId, BrewStageAction.BLOOM, StageContentId("countdown_copy"),
            null, false, StageRunStatus.ACTIVE, 60_000L, BrewStageCompletionPresentation.Countdown(90_000L, 30_000L),
            safetyMessages = emptyList())
        val runtime = SessionRuntimeState.create(SessionId("bloom-timers"), CompiledStagePlan(StagePlanId("bloom_timers"), 1,
            listOf(CompiledBrewStage(stageId, BrewStageDefinition(StageId("countdown"), BrewStageAction.BLOOM,
                StageContentId("countdown_copy"), completionMode = StageCompletionMode.Countdown(90_000L)))))).copy(
            status = BrewSessionStatus.RUNNING, currentStageIndex = 0, totalActiveElapsedMillis = (12L * 60L + 37L) * 60_000L,
            stageProgress = listOf(StageRuntimeProgress(StageRunStatus.ACTIVE, elapsedActiveMillis = 60_000L)))
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                StarlitCoffeeTheme(dynamicColor = false) {
                    Surface(Modifier.width(320.dp)) {
                        BrewSessionHero(presentation().copy(currentStage = stage,
                            userTimerRemainingMillis = 60_000L,
                            userTimer = UserBrewTimer(stageId, 1L, 120_000L, 0L, null, null)),
                            runtime = runtime, bloomSpritesheetId = "coffee_plant")
                    }
                }
            }
        }
        val source = context.getString(R.string.format_brew_activity_minutes, 0L, 30L)
        val reminder = context.getString(R.string.label_brew_reminder) + " · " +
            context.getString(R.string.format_brew_activity_minutes, 1L, 0L)
        rule.onNodeWithText(source).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.label_remaining)).assertIsDisplayed()
        rule.onNodeWithText(reminder).assertIsDisplayed()
        rule.onNodeWithContentDescription(context.getString(R.string.cd_bloom_animation)).assertIsDisplayed()
        val clockBounds = rule.onNodeWithText(context.getString(R.string.format_brew_activity_hours, 12L, 37L))
            .fetchSemanticsNode().boundsInRoot
        val bloomBounds = rule.onNodeWithContentDescription(context.getString(R.string.cd_bloom_animation))
            .fetchSemanticsNode().boundsInRoot
        assertTrue("Clock labels overlap bloom artwork", clockBounds.top >= bloomBounds.bottom)
        save("minimal-bloom-clocks-200")
        assertTextFits()
    }

    @Test
    fun manyHourClockRetainsExplicitUnitsWithoutClippingAt200Percent() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                StarlitCoffeeTheme(dynamicColor = false, darkTheme = true) {
                    Surface(Modifier.width(320.dp)) {
                        BrewSessionHero(presentation(), runtime = null, bloomSpritesheetId = null)
                    }
                }
            }
        }
        rule.onNodeWithText(context.getString(R.string.format_brew_activity_hours, 12L, 37L)).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.label_elapsed)).assertIsDisplayed()
        save("minimal-clock-200-dark")
        assertTextFits()
    }

    @Test
    fun unknownOriginShowsNoInventedElapsedOrRemainingTime() {
        rule.setContent {
            StarlitCoffeeTheme(dynamicColor = false, darkTheme = false) {
                Surface(Modifier.width(320.dp)) {
                    BrewSessionHero(
                        presentation().copy(isPhysicalOriginKnown = false, userTimerRemainingMillis = 60_000L),
                        runtime = null,
                        bloomSpritesheetId = null,
                    )
                }
            }
        }
        rule.onNodeWithText(context.getString(R.string.label_brew_start_unknown)).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.label_elapsed)).assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.label_remaining), substring = true).assertDoesNotExist()
        save("minimal-unknown-light")
        assertTextFits()
    }

    @Test
    fun knownTargetCannotHideUnknownClockOriginAt200Percent() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                StarlitCoffeeTheme(dynamicColor = false, darkTheme = true) {
                    Surface(Modifier.width(320.dp)) {
                        BrewSessionHero(presentation().copy(isPhysicalOriginKnown = false), runtime = null,
                            bloomSpritesheetId = "coffee_flower", target = BrewStageReferenceCuePresentation.Mass(
                                QuantityRole.BREW_WATER_INPUT, StageMassReference.BREW_CUMULATIVE,
                                StageTargetQualifier.EXACT, 340.0, 340.0))
                    }
                }
            }
        }
        rule.onNodeWithText("340 g").assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.label_brew_start_unknown)).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.label_elapsed)).assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.label_remaining)).assertDoesNotExist()
        assertTextFits()
    }

    @Test
    fun compactBackgroundChooserKeepsBothNamedActionsAt200Percent() {
        val first = activity("other-pulsar", "Pulsar")
        val second = activity("other-cold", "Cold brew")
        var opened: String? = null
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                StarlitCoffeeTheme(dynamicColor = false, darkTheme = true) {
                    Surface(Modifier.width(320.dp)) {
                        BrewActivityStrip(listOf(first, second), { opened = it }, compact = true)
                    }
                }
            }
        }
        rule.onNodeWithContentDescription(description(first, 2)).assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription(description(second, 1)).assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals("other-cold", opened) }
        save("minimal-background-200-dark")
        assertTextFits()
    }

    @Test
    fun centeredPourKeepsTargetAndSafetyWithoutInstructionArtAt200Percent() {
        var helpRequests = 0
        val instruction = ResolvedBrewGuidanceContent(
            id = StageContentId("pulsar_stage_instruction"),
            placement = BuiltInGuidancePlacement.LIVE_STAGE,
            instruction = "Open valve and pulse pour.",
            target = "340 g total",
            completionCue = "All water added; let the coffee drain.",
            explanation = null, tip = null, nextAction = null, controlRequirements = emptyList(),
            warning = "Hot liquid: keep the brewer on its server.", utilities = emptyList(),
            altText = "Pouring target, not a measured water level.", safetyCritical = true,
        )
        val resolution = DurableBrewSessionGuidanceResolution(
            policy = null, availability = DurableBrewGuidanceAvailability.Available,
            routineContent = listOf(instruction), criticalContent = emptyList(),
            stageSafetyMessages = emptyList(), visualStatus = DurableBrewGuidanceVisualStatus.NotRequested,
        )
        val cue = BrewStageReferenceCuePresentation.Mass(QuantityRole.BREW_WATER_INPUT,
            StageMassReference.BREW_CUMULATIVE, StageTargetQualifier.EXACT, 340.0, 340.0)
        val stage = CurrentBrewStagePresentation(StageInstanceId(StageId("pour"), 1),
            BrewStageAction.POUR, instruction.id, null, false, StageRunStatus.ACTIVE, 10_000L,
            BrewStageCompletionPresentation.Manual, safetyMessages = emptyList(), referenceCues = listOf(cue))
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                StarlitCoffeeTheme(dynamicColor = false, darkTheme = false) {
                    Surface(Modifier.width(320.dp)) {
                        Scaffold(topBar = { BrewSessionHeader(onBack = {}, onHelp = { helpRequests++ }) }) { padding ->
                            BrewSessionContent(presentation().copy(currentStage = stage), null, false, {},
                                projectLiveBrewContent(resolution, targetCue = cue), runtime = null,
                                bloomSpritesheetId = "coffee_flower", modifier = Modifier.fillMaxSize().padding(padding))
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("340 g").assertIsDisplayed()
        val elapsed = context.getString(R.string.format_brew_activity_hours, 12L, 37L)
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion) and
            hasAnyDescendant(hasText(elapsed)), useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithContentDescription(context.getString(R.string.action_brew_help))
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        rule.runOnIdle { assertEquals(1, helpRequests) }
        rule.onAllNodesWithTag("approved_instruction_asset", useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithContentDescription(context.getString(R.string.cd_brew_water_height_target)).assertDoesNotExist()
        rule.onNodeWithText(instruction.instruction).assertDoesNotExist()
        rule.onNodeWithText(requireNotNull(instruction.warning)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(context.getString(R.string.cd_bloom_animation)).performScrollTo().assertIsDisplayed()
        save("centered-guided-pour-200-light")
        assertTextFits()
    }

    private fun assertTextFits() {
        val nodes = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
            useUnmergedTree = true)
        repeat(nodes.fetchSemanticsNodes().size) { index ->
            val layouts = mutableListOf<TextLayoutResult>()
            nodes[index].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            layouts.forEach { layout ->
                val message = "Clipped text: ${layout.layoutInput.text}; size=${layout.size}"
                assertFalse(message, layout.multiParagraph.didExceedMaxLines)
                // Paragraph width can retain the allocated maximum after Text wraps to its intrinsic width.
                // Verify the actual lines fit, allowing only pixel rounding at the measured boundary.
                repeat(layout.lineCount) { line ->
                    assertTrue(message, layout.getLineLeft(line) >= -1f)
                    assertTrue(message, layout.getLineRight(line) <= layout.size.width + 1f)
                    assertTrue(message, layout.getLineBottom(line) <= layout.size.height + 1f)
                }
            }
        }
    }

    private fun save(name: String) {
        val directory = File(context.getExternalFilesDir(null), "minimal-brew-review").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun presentation(): ActiveBrewSessionPresentation.Available {
        val progress = BrewSessionStageProgressPresentation(0, 0, 0, 1, 1)
        val elapsed = (12L * 60L + 37L) * 60_000L
        return ActiveBrewSessionPresentation.Available(
            sessionId = "accessibility-timer",
            status = BrewSessionStatus.RUNNING,
            totalActiveElapsedMillis = elapsed,
            stageProgress = progress,
            currentStage = null,
            safetyMessages = emptyList(),
            actions = BrewSessionActionAvailability(false, true, false, false, false, true, true, false),
            accessibility = BrewSessionAccessibilityPresentation(
                BrewSessionLiveRegion.POLITE, BrewSessionStatus.RUNNING, progress, null, null, elapsed, null, null, emptyList(),
            ),
        )
    }

    private fun activity(id: String, label: String) = BrewActivityPresentation(
        id, label, BrewStageAction.STEEP, BrewActivityState.PAUSED, 5_000L,
    )

    private fun description(activity: BrewActivityPresentation, count: Int): String = context.getString(
        if (count > 1) R.string.cd_choose_active_brews else R.string.cd_open_active_brew,
        activity.methodLabel,
        context.getString(R.string.action_brew_steep) + " · " + context.getString(R.string.label_brew_activity_paused),
        count,
    )
    @Test
    fun nonPourStageKeepsClockProminentAndYieldTargetSecondaryAt200Percent() {
        val stage = CurrentBrewStagePresentation(StageInstanceId(StageId("extract"), 1),
            BrewStageAction.PRESS, StageContentId("extract"), null, false, StageRunStatus.ACTIVE,
            20_000L, BrewStageCompletionPresentation.Manual, safetyMessages = emptyList())
        val target = BrewStageReferenceCuePresentation.Mass(QuantityRole.BEVERAGE_YIELD,
            StageMassReference.RECIPE_TOTAL, StageTargetQualifier.EXACT, 36.0, 36.0)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                StarlitCoffeeTheme(dynamicColor = false, darkTheme = true) {
                    Surface(Modifier.width(320.dp)) {
                        BrewSessionContent(presentation().copy(currentStage = stage, totalActiveElapsedMillis = 20_000L),
                            completedLogId = null, isDispatching = false, onDispatch = {},
                            liveContent = LiveBrewContent(target = target), runtime = null,
                            bloomSpritesheetId = null)
                    }
                }
            }
        }
        val clock = rule.onNodeWithText(context.getString(R.string.format_brew_activity_minutes, 0L, 20L),
            useUnmergedTree = true)
        clock.assertIsDisplayed()
        val yieldNode = rule.onNodeWithText("36 g", useUnmergedTree = true)
        yieldNode.performScrollTo().assertIsDisplayed()
        assertTrue("Non-pour target displaced the primary clock",
            clock.fetchSemanticsNode().boundsInRoot.height > yieldNode.fetchSemanticsNode().boundsInRoot.height)
        save("original-non-pour-200")
        assertTextFits()
    }

    @Test
    fun manualBloomCountdownSurvivesMissingArtworkAt200Percent() {
        val stageId = StageInstanceId(StageId("manual_bloom"), 1)
        val stage = CurrentBrewStagePresentation(stageId, BrewStageAction.BLOOM, StageContentId("bloom_copy"),
            null, false, StageRunStatus.ACTIVE, 60_000L, BrewStageCompletionPresentation.Manual,
            safetyMessages = emptyList())
        val runtime = SessionRuntimeState.create(SessionId("manual-bloom"),
            CompiledStagePlan(StagePlanId("manual_bloom"), 1, listOf(CompiledBrewStage(stageId,
                BrewStageDefinition(StageId("manual_bloom"), BrewStageAction.BLOOM, StageContentId("bloom_copy"),
                    completionMode = StageCompletionMode.Manual,
                    advanceConstraint = StageAdvanceConstraint(notBeforeBrewElapsedMillis = 90_000L)))))).copy(
            status = BrewSessionStatus.RUNNING, currentStageIndex = 0, totalActiveElapsedMillis = 60_000L,
            stageProgress = listOf(StageRuntimeProgress(StageRunStatus.ACTIVE, elapsedActiveMillis = 60_000L)))
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                StarlitCoffeeTheme(dynamicColor = false) {
                    Surface(Modifier.width(320.dp)) {
                        BrewSessionHero(presentation().copy(currentStage = stage, totalActiveElapsedMillis = 60_000L),
                            runtime = runtime, bloomSpritesheetId = null)
                    }
                }
            }
        }
        rule.onNodeWithText(context.getString(R.string.format_brew_activity_minutes, 0L, 30L)).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.label_remaining)).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.format_brew_activity_minutes, 1L, 0L)).assertIsDisplayed()
        rule.onNodeWithContentDescription(context.getString(R.string.cd_bloom_animation)).assertDoesNotExist()
        assertTextFits()
    }

    @Test
    fun manualSteepShowsOneCountdownUntilItIsReadyAt200Percent() {
        val remaining = mutableLongStateOf(1L)
        val stage = CurrentBrewStagePresentation(StageInstanceId(StageId("steep"), 1),
            BrewStageAction.STEEP, StageContentId("steep"), null, false, StageRunStatus.ACTIVE,
            45_000L, BrewStageCompletionPresentation.Manual, safetyMessages = emptyList())
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                StarlitCoffeeTheme(dynamicColor = false, darkTheme = true) {
                    Surface(Modifier.width(320.dp)) {
                        val timedStage = stage.copy(advanceConstraint = BrewStageAdvanceConstraintPresentation(
                            stageRemainingMillis = remaining.longValue, brewRemainingMillis = 0L))
                        BrewSessionContent(presentation().copy(currentStage = timedStage, totalActiveElapsedMillis = 45_000L),
                            completedLogId = null, isDispatching = false, onDispatch = {},
                            liveContent = LiveBrewContent(), runtime = null, bloomSpritesheetId = null)
                    }
                }
            }
        }
        val wait = rule.onNodeWithText(context.getString(R.string.label_brew_wait_before_continuing))
        val elapsed = rule.onNodeWithText(context.getString(R.string.label_elapsed))
        wait.assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.format_brew_activity_minutes, 0L, 1L)).assertIsDisplayed()
        elapsed.assertDoesNotExist()
        assertTextFits()

        rule.runOnIdle { remaining.longValue = 0L }
        wait.assertDoesNotExist()
        elapsed.assertIsDisplayed()
    }
}
