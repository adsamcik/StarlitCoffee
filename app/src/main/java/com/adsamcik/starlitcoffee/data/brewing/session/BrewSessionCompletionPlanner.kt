package com.adsamcik.starlitcoffee.data.brewing.session

import com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewRecordSnapshotV1
import com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewRecipeSnapshotV1
import com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewingPersistenceMapper
import com.adsamcik.starlitcoffee.data.brewing.snapshot.StageActualSnapshotV1
import com.adsamcik.starlitcoffee.data.db.entity.BrewLogEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.domain.brewing.TeaPreset
import com.adsamcik.starlitcoffee.domain.brewing.session.BrewSessionStatus

/**
 * Immutable work to perform after a session log is inserted for the first time.
 *
 * The caller owns database reads and writes. In particular, it must apply
 * [coffeeBagUpdates] only in the same transaction that successfully inserts
 * [brewLog] using its unique [BrewLogEntity.sourceSessionId]. Replaying a
 * duplicate insert must therefore not replay inventory consumption.
 */
data class BrewSessionCompletionPlan(
    val brewRecord: BrewRecordSnapshotV1,
    val brewLog: BrewLogEntity,
    val coffeeBagUpdates: List<CoffeeBagEntity>,
    val rotatedToCoffeeBagId: Long?,
)

/**
 * Maps a completed, restored session into its immutable historical record and
 * legacy-compatible log columns without consulting the live brewing catalogue.
 *
 * Raw method-family and brewer-profile IDs deliberately stay in the versioned
 * record and indexed log columns. This keeps an unknown future profile
 * inspectable rather than replacing it with an arbitrary supported method.
 */
object BrewSessionCompletionPlanner {

    /**
     * Creates work for one newly inserted session log.
     *
     * [currentCoffeeBag] and [nextSealedCoffeeBag] are caller-supplied snapshots
     * read inside the eventual transaction. A mismatched or ineligible bag is
     * never changed. This keeps the function pure and prevents a stale lookup
     * from decrementing a bag the user did not select for this session.
     */
    fun plan(
        session: RestoredActiveBrewSession,
        currentCoffeeBag: CoffeeBagEntity?,
        nextSealedCoffeeBag: CoffeeBagEntity? = null,
    ): BrewSessionCompletionPlan {
        val completedAtWallClockMillis = requireCompletionTime(session)
        val record = BrewRecordSnapshotV1(
            recipe = session.recipe,
            stageActuals = stageActuals(session),
            completedAtWallClockMillis = completedAtWallClockMillis,
            sourceSessionId = session.runtime.sessionId.value,
            coffeeIdentityId = session.executionContext.coffeeIdentityId,
            grindMemory = session.executionContext.grindMemory,
        )
        val presentation = session.executionContext.logPresentation
        val legacyLog = BrewLogEntity(
            recipeId = session.executionContext.sourceRecipeId,
            coffeeBagId = session.executionContext.coffeeBagId,
            // The legacy column remains a readable historical label. Stable IDs
            // and the full raw recipe live alongside it in the versioned record.
            method = presentation.methodLabel,
            doseG = presentation.doseG.toFloat(),
            waterG = presentation.waterG.toFloat(),
            ratio = presentation.ratio.toFloat(),
            grindSetting = presentation.grindLabel,
            filterType = presentation.filterLabel,
            isDecaf = presentation.isDecaf,
            freeformNotes = presentation.notes,
            brewTimeSeconds = loggedTimeSeconds(session),
            expectedBeverageOutputG = expectedBeverageOutputG(session.recipe),
            createdAt = completedAtWallClockMillis,
        )
        val brewLog = BrewingPersistenceMapper.withBrewRecordSnapshot(
            legacyFields = legacyLog,
            snapshot = record,
            sourceSessionId = session.runtime.sessionId.value,
        )
        val inventory = inventoryPlan(
            selectedCoffeeBagId = session.executionContext.coffeeBagId,
            currentCoffeeBag = currentCoffeeBag,
            nextSealedCoffeeBag = nextSealedCoffeeBag,
            doseG = presentation.doseG.toFloat(),
            completedAtWallClockMillis = completedAtWallClockMillis,
        )
        return BrewSessionCompletionPlan(
            brewRecord = record,
            brewLog = brewLog,
            coffeeBagUpdates = inventory.updates,
            rotatedToCoffeeBagId = inventory.rotatedToCoffeeBagId,
        )
    }

    private fun requireCompletionTime(session: RestoredActiveBrewSession): Long {
        require(session.runtime.status == BrewSessionStatus.COMPLETED) {
            "Only a completed brew session can create a brew log"
        }
        require(session.runtime.physicalClock?.timerOnly != true) { "A reminder cannot create a brew log" }
        require(session.entity.completedLogId == null) {
            "A brew log has already been recorded for session ${session.runtime.sessionId.value}"
        }
        return requireNotNull(session.runtime.endedAtWallClockMillis) {
            "A completed brew session must have an end timestamp"
        }
    }

    private fun stageActuals(session: RestoredActiveBrewSession): List<StageActualSnapshotV1> {
        val stages = session.runtime.stagePlan.stages
        val progress = session.runtime.stageProgress
        require(stages.size == progress.size) {
            "Compiled stage count and runtime progress count must match"
        }
        return stages.zip(progress).map { (stage, stageProgress) ->
            StageActualSnapshotV1(
                stageInstanceId = stage.instanceId.persistentKey,
                elapsedActiveMillis = stageProgress.elapsedActiveMillis,
                addedAmountG = stageProgress.actuals.addedAmountGrams,
                cumulativeAmountG = stageProgress.actuals.cumulativeAmountGrams,
                beverageYieldG = stageProgress.actuals.beverageYieldGrams,
                observationIds = stageProgress.actuals.observations.map { it.value }.sorted(),
                markerIds = stageProgress.actuals.markers.map { it.value }.sorted(),
                completionKind = stageProgress.completionKind?.name,
            )
        }
    }

    private fun legacyBrewTimeSeconds(totalActiveElapsedMillis: Long): Int? {
        require(totalActiveElapsedMillis >= 0L) { "Active brew time cannot be negative" }
        return (totalActiveElapsedMillis / MILLIS_PER_SECOND)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
            .takeIf { it > 0 }
    }

    private fun loggedTimeSeconds(session: RestoredActiveBrewSession): Int? = when {
        // The app knows the chosen steep time, even if the user taps Done after removing the leaves.
        session.recipe.methodFamilyId == TeaPreset.METHOD_FAMILY_ID ->
            session.runtime.physicalClock?.reminderDurationMillis?.let(::legacyBrewTimeSeconds)
        session.runtime.isPhysicalOriginKnown -> legacyBrewTimeSeconds(session.runtime.totalActiveElapsedMillis)
        else -> null
    }

    /**
     * Resolves the estimate exclusively from the immutable recipe snapshot.
     * Explicit targets win over reconstruction so a calibrated value shown at
     * session start survives future catalogue changes. Older snapshots that do
     * not carry that target can still use their frozen output-model parameters.
     */
    private fun expectedBeverageOutputG(recipe: BrewRecipeSnapshotV1): Float? {
        val quantities = recipe.quantities
        quantities.finalServedBeverageG.positiveFiniteOrNull()?.let { explicitFinal ->
            return explicitFinal.toPositiveFiniteFloatOrNull()
        }

        val primaryOutput = when (recipe.outputModel.kind) {
            OUTPUT_BREW_WATER_MINUS_RETENTION ->
                quantities.targetBeverageYieldG.positiveFiniteOrNull()
                    ?: expectedAfterRetention(
                        inputG = quantities.brewWaterInputG,
                        doseG = quantities.dryCoffeeDoseG,
                        retainedWaterGPerCoffeeG = recipe.outputModel.retainedWaterGPerCoffeeG,
                    )

            OUTPUT_DIRECT_TARGET_BEVERAGE_YIELD ->
                quantities.targetBeverageYieldG.positiveFiniteOrNull()
                    ?: quantities.measuredOutputG.positiveFiniteOrNull()

            OUTPUT_COLLECTED_CONCENTRATE ->
                quantities.targetConcentrateYieldG.positiveFiniteOrNull()
                    ?: expectedAfterRetention(
                        inputG = quantities.brewWaterInputG,
                        doseG = quantities.dryCoffeeDoseG,
                        retainedWaterGPerCoffeeG = recipe.outputModel.retainedWaterGPerCoffeeG,
                    )

            OUTPUT_PREPARED_UNFILTERED_VOLUME -> quantities.brewWaterInputG.positiveFiniteOrNull()

            OUTPUT_RESERVOIR_TO_ESTIMATED_OUTPUT -> expectedReservoirOutput(
                frozenTargetG = quantities.targetBeverageYieldG,
                reservoirInputG = quantities.reservoirInputG,
                internalRetentionG = recipe.outputModel.internalRetentionG,
            )

            OUTPUT_USER_MEASURED_OUTPUT -> quantities.measuredOutputG.positiveFiniteOrNull()
            OUTPUT_NO_MEANINGFUL_BEVERAGE_YIELD -> null
            else -> quantities.targetBeverageYieldG.positiveFiniteOrNull()
                ?: quantities.targetConcentrateYieldG.positiveFiniteOrNull()
                ?: quantities.measuredOutputG.positiveFiniteOrNull()
        } ?: return null

        val bypassWaterG = quantities.bypassWaterG.nonNegativeFiniteOrNull() ?: return null
        val dilutionWaterG = quantities.dilutionWaterG.nonNegativeFiniteOrNull() ?: return null
        return (primaryOutput + bypassWaterG + dilutionWaterG).toPositiveFiniteFloatOrNull()
    }

    private fun expectedAfterRetention(
        inputG: Double?,
        doseG: Double,
        retainedWaterGPerCoffeeG: Double?,
    ): Double? {
        val input = inputG.positiveFiniteOrNull() ?: return null
        val dose = doseG.positiveFiniteOrNull() ?: return null
        val retention = retainedWaterGPerCoffeeG?.nonNegativeFiniteOrNull() ?: return null
        return (input - dose * retention).coerceAtLeast(0.0).positiveFiniteOrNull()
    }

    private fun expectedReservoirOutput(
        frozenTargetG: Double?,
        reservoirInputG: Double?,
        internalRetentionG: Double?,
    ): Double? {
        frozenTargetG.positiveFiniteOrNull()?.let { return it }
        val reservoir = reservoirInputG.positiveFiniteOrNull() ?: return null
        val retention = if (internalRetentionG == null) {
            0.0
        } else {
            internalRetentionG.nonNegativeFiniteOrNull() ?: return null
        }
        return (reservoir - retention).coerceAtLeast(0.0).positiveFiniteOrNull()
    }

    private fun Double?.positiveFiniteOrNull(): Double? = this?.takeIf { it.isFinite() && it > 0.0 }

    private fun Double.nonNegativeFiniteOrNull(): Double? = takeIf { it.isFinite() && it >= 0.0 }

    private fun Double.toPositiveFiniteFloatOrNull(): Float? = takeIf {
        it.isFinite() && it > 0.0 && it <= Float.MAX_VALUE.toDouble()
    }?.toFloat()

    private fun inventoryPlan(
        selectedCoffeeBagId: Long?,
        currentCoffeeBag: CoffeeBagEntity?,
        nextSealedCoffeeBag: CoffeeBagEntity?,
        doseG: Float,
        completedAtWallClockMillis: Long,
    ): InventoryPlan {
        val bag = currentCoffeeBag
            ?.takeIf { selectedCoffeeBagId != null && it.id == selectedCoffeeBagId }
            ?: return InventoryPlan.EMPTY

        var updated = bag
        if (updated.status == STATUS_SEALED) {
            updated = updated.copy(
                status = STATUS_OPEN,
                openedDate = completedAtWallClockMillis,
            )
        }
        if (updated.weightG != null) {
            val newWeight = (updated.weightG - doseG).coerceAtLeast(0f)
            updated = updated.copy(weightG = newWeight)
            if (newWeight <= 0f && updated.status == STATUS_OPEN) {
                updated = updated.copy(status = STATUS_FINISHED)
            }
        }

        val updates = buildList {
            if (updated != bag) add(updated)
        }
        val rotated = nextSealedCoffeeBag?.takeIf { candidate ->
            updated.status == STATUS_FINISHED &&
                bag.status != STATUS_FINISHED &&
                candidate.id != bag.id &&
                candidate.status == STATUS_SEALED &&
                updated.coffeeId != null && candidate.coffeeId == updated.coffeeId &&
                (candidate.weightG == null || candidate.weightG > 0)
        } ?: return InventoryPlan(updates, null)

        return InventoryPlan(
            updates = updates,
            rotatedToCoffeeBagId = rotated.id,
        )
    }

    private data class InventoryPlan(
        val updates: List<CoffeeBagEntity>,
        val rotatedToCoffeeBagId: Long?,
    ) {
        companion object {
            val EMPTY = InventoryPlan(emptyList(), null)
        }
    }

    private const val MILLIS_PER_SECOND = 1_000L
    private const val STATUS_SEALED = "SEALED"
    private const val STATUS_OPEN = "OPEN"
    private const val STATUS_FINISHED = "FINISHED"
    private const val OUTPUT_BREW_WATER_MINUS_RETENTION = "BREW_WATER_MINUS_RETENTION"
    private const val OUTPUT_DIRECT_TARGET_BEVERAGE_YIELD = "DIRECT_TARGET_BEVERAGE_YIELD"
    private const val OUTPUT_COLLECTED_CONCENTRATE = "COLLECTED_CONCENTRATE"
    private const val OUTPUT_PREPARED_UNFILTERED_VOLUME = "PREPARED_UNFILTERED_VOLUME"
    private const val OUTPUT_RESERVOIR_TO_ESTIMATED_OUTPUT = "RESERVOIR_TO_ESTIMATED_OUTPUT"
    private const val OUTPUT_USER_MEASURED_OUTPUT = "USER_MEASURED_OUTPUT"
    private const val OUTPUT_NO_MEANINGFUL_BEVERAGE_YIELD = "NO_MEANINGFUL_BEVERAGE_YIELD"
}
