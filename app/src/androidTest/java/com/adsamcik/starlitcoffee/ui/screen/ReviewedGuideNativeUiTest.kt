package com.adsamcik.starlitcoffee.ui.screen

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.brewing.guides.ReviewedMethodGuideLibrary
import com.adsamcik.starlitcoffee.domain.brewing.BrewerProfileId
import com.adsamcik.starlitcoffee.domain.brewing.BuiltInRecipeId
import com.adsamcik.starlitcoffee.navigation.reviewedLearningProfiles
import com.adsamcik.starlitcoffee.ui.guidance.learnResolution
import com.adsamcik.starlitcoffee.ui.guidance.BuiltInInstructionAssetCatalog
import com.adsamcik.starlitcoffee.ui.brewerprofile.P1BrewerProfileSetupStateFactory
import com.adsamcik.starlitcoffee.ui.theme.StarlitCoffeeTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReviewedGuideNativeUiTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val guides get() = ReviewedMethodGuideLibrary.decode(context.assets.open(ReviewedMethodGuideLibrary.ASSET_PATH)
        .bufferedReader().use { it.readText() })

    @Test fun allSeventeenNativeLibraryEntriesHaveUniqueProfilesAndReadableRoutes() {
        val profiles = reviewedLearningProfiles(guides, emptyList())
        assertEquals(17, profiles.size)
        assertEquals(17, profiles.map { it.profileId }.distinct().size)
        assertEquals(17, profiles.flatMap { it.guides }.map { it.stableId }.distinct().size)
        var selected = ""
        rule.setContent { StarlitCoffeeTheme(dynamicColor = true) {
            LearningLibraryScreen(profiles, LearningLibraryAvailability.AVAILABLE,
                onOpenGuide = { _, guide -> selected = guide.stableId }, onBack = {})
        } }
        val shortName = context.getString(R.string.learn_recipe_wendelboe)
        rule.onNodeWithText(guides.first().methodName).assertIsDisplayed().assertHasNoClickAction()
        rule.onNodeWithText(guides.first().name).assertDoesNotExist()
        rule.onNode(hasText(shortName) and hasText("14 g / 200 g", substring = true))
            .assertIsDisplayed()
            .assertHasClickAction()
            .performClick()
        rule.runOnIdle { assertEquals(guides.first().id, selected) }
        save("reviewed-native-library")
    }

    @Test fun multipleRecipesRemainDirectlyTappableAfterRestoringTheLargeTextLibrary() {
        val officialId = BuiltInRecipeId("v60_official_15_250")
        val raoId = BuiltInRecipeId("v60_rao_20_330")
        val exact = P1BrewerProfileSetupStateFactory.create(
            visibleProfileIds = setOf(BrewerProfileId("v60_02")),
            executableRecipeIds = setOf(officialId, raoId),
        ).profiles.map { it.toLearningLibraryProfile() }
        val profiles = reviewedLearningProfiles(guides, exact)
        val restoration = StateRestorationTester(rule)
        val opened = mutableListOf<String>()
        restoration.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                StarlitCoffeeTheme(darkTheme = true, dynamicColor = false) {
                    LearningLibraryScreen(profiles, LearningLibraryAvailability.AVAILABLE,
                        onOpenGuide = { _, guide -> opened += guide.stableId }, onBack = {}, modifier = Modifier.width(320.dp))
                }
            }
        }
        val raoLabel = splitLearningRecipeLabel(context.getString(R.string.recipe_p1_v60_rao_20_330))
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(raoLabel.title))
        rule.onNodeWithText(raoLabel.title).assertHasClickAction().assertIsDisplayed()
        val detailLayouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(requireNotNull(raoLabel.details), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(detailLayouts) }
        assertTrue(detailLayouts.isNotEmpty() && detailLayouts.none { it.hasVisualOverflow })
        save("reviewed-native-library-200-dark")

        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText(raoLabel.title).assertIsDisplayed().performClick()
        val officialLabel = splitLearningRecipeLabel(context.getString(R.string.recipe_p1_v60_official_15_250))
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(officialLabel.title))
        rule.onNodeWithText(officialLabel.title).performClick()
        val reviewedTitle = context.getString(R.string.learn_recipe_hario_uk_one_cup)
        val reviewed = guides.single { it.id == "reviewed_v60_v1" }
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(reviewedTitle))
        rule.onNode(hasText(reviewedTitle) and hasText("15 g / 250 g", substring = true)).assertHasClickAction().assertIsDisplayed()
            .performClick()
        rule.onNodeWithText(reviewed.name).assertDoesNotExist()
        rule.runOnIdle { assertEquals(listOf(raoId.value, officialId.value, reviewed.id), opened) }
    }

    @Test fun volumeGuideAt200PercentRetainsUntimedReaderAndPostFillClockOrigin() {
        val guide = guides.first { it.methodId == "hario-switch" }
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                StarlitCoffeeTheme(dynamicColor = false, darkTheme = true) {
                    Box(Modifier.width(320.dp)) {
                        LearnBrewerScreen(guide.methodName, guide.learnResolution(), onBack = {}, reviewedGuide = guide,
                            instructionAssets = BuiltInInstructionAssetCatalog.catalog,
                            initiallyReading = true, initialStepIndex = 2)
                    }
                }
            }
        }
        rule.onAllNodesWithText("240.0 mL")[0].performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(guide.steps[2].instruction).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(guide.learnResolution().content[2].altText)
            .performScrollTo().assertIsDisplayed()
        save("reviewed-native-switch-200-dark")
        rule.onNodeWithText(context.getString(R.string.action_next)).performClick()
        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText(guide.steps[3].instruction).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.label_elapsed)).assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.action_start_brewing)).assertDoesNotExist()
        save("reviewed-native-switch-stage-wait")
    }

    @Test fun ChemexOverviewAndBrewEntryKeepReviewedAmountsAndRecipeDetailsReachable() {
        val guide = guides.first { it.methodId == "chemex" }
        var starts = 0
        rule.setContent { StarlitCoffeeTheme(dynamicColor = true) {
            LearnBrewerScreen(guide.methodName, guide.learnResolution(), onBack = {}, reviewedGuide = guide,
                instructionAssets = BuiltInInstructionAssetCatalog.catalog,
                onBrewGuide = { starts++ })
        } }
        rule.onNodeWithText("30 g").assertIsDisplayed()
        rule.onNodeWithText("480 g").assertIsDisplayed()
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(context.getString(R.string.action_brew_this_guide)))
        rule.onNodeWithText(context.getString(R.string.action_brew_this_guide)).assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(1, starts) }
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(context.getString(R.string.action_read_guide)))
        rule.onNodeWithText(context.getString(R.string.action_read_guide)).assertIsDisplayed().performClick()
        rule.onNodeWithText(guide.steps.first().instruction).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(guide.learnResolution().content.first().altText)
            .performScrollTo().assertIsDisplayed()
        save("reviewed-native-chemex-reader")
    }

    private fun save(name: String) {
        val dir = File(context.getExternalFilesDir(null), "brewing-review").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
