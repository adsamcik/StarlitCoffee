package com.adsamcik.starlitcoffee.data.brewing.session

import com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewQuantitiesSnapshotV1
import com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewRecipeSnapshotV1
import com.adsamcik.starlitcoffee.data.brewing.snapshot.EquipmentConfigurationSnapshotV1
import com.adsamcik.starlitcoffee.data.brewing.snapshot.OutputModelSnapshotV1
import com.adsamcik.starlitcoffee.data.brewing.snapshot.RatioDefinitionSnapshotV1
import com.adsamcik.starlitcoffee.domain.brewing.StageContentId
import com.adsamcik.starlitcoffee.domain.brewing.StageId
import com.adsamcik.starlitcoffee.domain.brewing.StagePlanId
import com.adsamcik.starlitcoffee.domain.brewing.TeaPreset
import com.adsamcik.starlitcoffee.domain.brewing.session.BrewStageAction
import com.adsamcik.starlitcoffee.domain.brewing.session.BrewStageDefinition
import com.adsamcik.starlitcoffee.domain.brewing.session.CompiledBrewStage
import com.adsamcik.starlitcoffee.domain.brewing.session.CompiledStagePlan
import com.adsamcik.starlitcoffee.domain.brewing.session.PhysicalBrewClock
import com.adsamcik.starlitcoffee.domain.brewing.session.SessionId
import com.adsamcik.starlitcoffee.domain.brewing.session.StageCompletionMode
import com.adsamcik.starlitcoffee.domain.brewing.session.StageInstanceId
import java.util.UUID

internal object TeaSessionStartFactory {
    private const val PROFILE = "tea_mug"
    private const val STEEP = "tea_steep"

    fun create(preset: TeaPreset, steepSeconds: Int): BrewSessionStartRequest {
        require(steepSeconds in TeaPreset.MIN_STEEP_SECONDS..TeaPreset.MAX_STEEP_SECONDS)
        val stageId = StageId(STEEP)
        val stageInstanceId = StageInstanceId(stageId, 1)
        val stage = BrewStageDefinition(
            id = stageId,
            contentId = StageContentId(STEEP),
            action = BrewStageAction.STEEP,
            completionMode = StageCompletionMode.Manual,
        )
        return BrewSessionStartRequest(
            sessionId = SessionId(UUID.randomUUID().toString()),
            recipe = BrewRecipeSnapshotV1(
                methodFamilyId = "tea",
                brewerProfileId = PROFILE,
                equipment = EquipmentConfigurationSnapshotV1(PROFILE),
                quantities = BrewQuantitiesSnapshotV1(dryCoffeeDoseG = 0.0, brewWaterInputMl = TeaPreset.WATER_ML.toDouble()),
                ratioDefinition = RatioDefinitionSnapshotV1(numerator = "TEA_LEAVES", denominator = "BREW_WATER_INPUT"),
                temperatureC = preset.temperatureC,
                outputModel = OutputModelSnapshotV1("USER_MEASURED_OUTPUT"),
            ),
            stagePlan = CompiledStagePlan(StagePlanId(STEEP), 1, listOf(CompiledBrewStage(stageInstanceId, stage))),
            executionContext = SessionExecutionContextSnapshotV1(
                logPresentation = BrewLogPresentationContextSnapshotV1(
                    methodLabel = preset.sessionLabel, doseG = 0.0, waterG = 0.0, ratio = 0.0, hasMassRatio = false,
                ),
            ),
            physicalClock = PhysicalBrewClock(
                startStageId = stageInstanceId,
                endStageId = stageInstanceId,
                reminderDurationMillis = steepSeconds * 1_000L,
                timerOnly = true,
            ),
        )
    }
}
