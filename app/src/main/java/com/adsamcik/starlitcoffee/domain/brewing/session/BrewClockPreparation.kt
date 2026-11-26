package com.adsamcik.starlitcoffee.domain.brewing.session

import com.adsamcik.starlitcoffee.domain.brewing.QuantityRole

internal data class BrewClockPreparation(
    val stages: List<CompiledBrewStage>,
    val clockStart: CompiledBrewStage,
    val firstPour: StageMassTarget,
)

/** Routine prep can share the physical start action while measured and timed steps stay separate. */
internal fun SessionRuntimeState.brewClockPreparation(): BrewClockPreparation? {
    val clock = physicalClock ?: return null
    val current = currentStageIndex ?: return null
    val canStartClockNow = !clock.hasStarted && clock.originKnown && clock.configuredOriginWallClockMillis == null
    if (!canStartClockNow || status !in setOf(BrewSessionStatus.READY, BrewSessionStatus.RUNNING)) return null

    val start = stagePlan.stages.indexOfFirst { it.instanceId == clock.startStageId }
    if (start <= current) return null
    val preparation = stagePlan.stages.subList(current, start)
    val clockStart = stagePlan.stages[start]
    val firstPour = clockStart.definition.referenceTargets.massTargets.firstOrNull {
        it.role == QuantityRole.BREW_WATER_INPUT && it.qualifier == StageTargetQualifier.EXACT &&
            it.reference == StageMassReference.STAGE_ADDED
    }
    val startsWithPour = clockStart.definition.action in FIRST_WATER_ACTIONS &&
        clockStart.definition.completionMode == StageCompletionMode.Manual
    return if (firstPour != null && startsWithPour &&
        preparation.all { it.definition.canConfirmWithClockStart() }
    ) BrewClockPreparation(preparation, clockStart, firstPour) else null
}

private fun BrewStageDefinition.canConfirmWithClockStart(): Boolean =
    action in ROUTINE_PREPARATION_ACTIONS && completionMode == StageCompletionMode.Manual &&
        !advanceConstraint.isConstrained && safetyMessages.isEmpty() && equipmentRequirement == null &&
        !requiresIllustration && alertPolicy == StageAlertPolicy() &&
        referenceTargets.timeTargets.isEmpty() && referenceTargets.temperatureTarget == null &&
        referenceTargets.massTargets.all {
            it.role == QuantityRole.DRY_COFFEE_DOSE && it.qualifier == StageTargetQualifier.EXACT
        }

private val ROUTINE_PREPARATION_ACTIONS = setOf(BrewStageAction.PREPARE, BrewStageAction.RINSE, BrewStageAction.ADD_COFFEE)
private val FIRST_WATER_ACTIONS = setOf(BrewStageAction.ADD_WATER, BrewStageAction.POUR, BrewStageAction.BLOOM)
