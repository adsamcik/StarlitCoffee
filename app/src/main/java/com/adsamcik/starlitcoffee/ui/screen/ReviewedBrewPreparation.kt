package com.adsamcik.starlitcoffee.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewRecipeSnapshotV1
import com.adsamcik.starlitcoffee.domain.brewing.QuantityRole
import com.adsamcik.starlitcoffee.domain.brewing.session.BrewStageDefinition
import com.adsamcik.starlitcoffee.domain.brewing.session.SessionRuntimeState
import com.adsamcik.starlitcoffee.domain.brewing.session.StageInstanceId
import com.adsamcik.starlitcoffee.domain.brewing.session.StageMassReference
import com.adsamcik.starlitcoffee.domain.brewing.session.StageTargetQualifier
import com.adsamcik.starlitcoffee.domain.brewing.session.brewClockPreparation
import com.adsamcik.starlitcoffee.ui.brewing.LiveBrewWarning
import com.adsamcik.starlitcoffee.ui.component.BloomSpritesheetAnimation
import com.adsamcik.starlitcoffee.ui.guidance.BrewSessionContentSource
import com.adsamcik.starlitcoffee.ui.guidance.liveSourceWarnings
import com.adsamcik.starlitcoffee.ui.session.BrewStageReferenceCuePresentation.Mass

internal data class ReviewedBrewPreparation(
    val stageId: StageInstanceId,
    val coffee: Mass,
    val firstPour: Mass,
    val warnings: List<LiveBrewWarning>,
)

internal fun reviewedBrewPreparation(
    recipe: BrewRecipeSnapshotV1,
    runtime: SessionRuntimeState,
    contentSource: BrewSessionContentSource,
): ReviewedBrewPreparation? {
    val guide = recipe.reviewedGuide ?: return null
    if (contentSource.executionBlocked) return null
    val preparation = runtime.brewClockPreparation() ?: return null
    fun warnings(stage: BrewStageDefinition) = liveSourceWarnings(
        contentSource.requiredWarnings[stage.contentId].orEmpty().map { LiveBrewWarning(it, critical = true) },
        guide.profileId, stage.contentId, stage.action,
    )
    // Each visible preparation warning still gets its own checkpoint.
    if (preparation.stages.any { warnings(it.definition).isNotEmpty() }) return null

    val dose = recipe.quantities.dryCoffeeDoseG
    val pour = preparation.firstPour
    return ReviewedBrewPreparation(
        stageId = preparation.stages.first().instanceId,
        coffee = Mass(QuantityRole.DRY_COFFEE_DOSE, StageMassReference.RECIPE_TOTAL,
            StageTargetQualifier.EXACT, dose, dose),
        firstPour = Mass(pour.role, pour.reference, pour.qualifier, pour.minimumGrams, pour.maximumGrams),
        warnings = warnings(preparation.clockStart.definition),
    )
}

@Composable
internal fun ReviewedBrewPreparationHero(preparation: ReviewedBrewPreparation, bloomSpritesheetId: String?) {
    CenteredBrewHero(
        primary = centeredBrewTargetValue(preparation.coffee),
        secondary = centeredBrewTargetValue(preparation.firstPour).copy(
            label = stringResource(R.string.guidance_cue_current_pour_target),
        ),
    ) { modifier ->
        BloomSpritesheetAnimation(null, 0, bloomSpritesheetId, modifier = modifier)
    }
}
