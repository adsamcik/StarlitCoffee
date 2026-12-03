package com.adsamcik.starlitcoffee.ui.component

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.model.CoffeeBagStatus
import com.adsamcik.starlitcoffee.ui.util.displayNameRes
import com.adsamcik.starlitcoffee.util.FreshnessInsight
import com.adsamcik.starlitcoffee.util.FreshnessPhase

private const val LOW_COFFEE_THRESHOLD_G = 30f

@Composable
internal fun inventoryBagStatusLabel(status: String): String = stringResource(
    CoffeeBagStatus.entries.firstOrNull { it.name == status }?.displayNameRes()
        ?: R.string.label_inventory_unknown,
)

@StringRes
internal fun FreshnessPhase.inventoryLabelRes(): Int = when (this) {
    FreshnessPhase.DEGASSING -> R.string.label_inventory_resting
    FreshnessPhase.PEAK -> R.string.label_inventory_peak
    FreshnessPhase.MELLOWING -> R.string.label_inventory_mellowing
    FreshnessPhase.VINTAGE -> R.string.label_inventory_past_peak
    FreshnessPhase.UNKNOWN -> R.string.label_inventory_unknown
}

@StringRes
internal fun FreshnessPhase.inventoryHeadlineRes(): Int = when (this) {
    FreshnessPhase.DEGASSING -> R.string.msg_inventory_resting
    FreshnessPhase.PEAK -> R.string.msg_inventory_peak
    FreshnessPhase.MELLOWING -> R.string.msg_inventory_mellowing
    FreshnessPhase.VINTAGE -> R.string.msg_inventory_past_peak
    FreshnessPhase.UNKNOWN -> R.string.action_inventory_add_roast_date
}

internal data class BagCardSummary(
    val statusEmphasis: ChipEmphasis,
    val freshnessEmphasis: ChipEmphasis,
    @StringRes val warningRes: Int?,
    @StringRes val stockSupportingRes: Int,
    val stockProgress: Float?,
    val stockEmphasis: ChipEmphasis,
    @StringRes val primaryActionRes: Int,
)

@Suppress(
    // Conditions reflect independent freshness and stock signals and their display priority.
    "CyclomaticComplexMethod",
)
internal fun buildBagCardSummary(
    bag: CoffeeBagEntity,
    freshness: FreshnessInsight,
): BagCardSummary {
    val currentWeight = bag.weightG
    val initialWeight = bag.initialWeightG ?: currentWeight
    val isMissingRoastDate = bag.roastDate == null
    val isMissingWeight = currentWeight == null
    val stockProgress = if (
        currentWeight != null &&
        initialWeight != null &&
        initialWeight > 0f
    ) {
        (currentWeight / initialWeight).coerceIn(0f, 1f)
    } else {
        null
    }
    val isLowStock = currentWeight != null && currentWeight in 0.01f..LOW_COFFEE_THRESHOLD_G

    val stockSupportingRes = when {
        isMissingWeight -> R.string.msg_inventory_add_weight
        initialWeight == null || initialWeight <= 0f -> R.string.msg_inventory_update_weight
        currentWeight >= initialWeight - 0.5f -> R.string.label_inventory_full_bag
        else -> R.string.format_inventory_stock_fraction
    }

    val warningRes = when {
        isMissingRoastDate && isMissingWeight -> R.string.msg_inventory_missing_roast_and_weight
        isMissingRoastDate -> R.string.msg_inventory_missing_roast
        isMissingWeight -> R.string.msg_inventory_add_weight
        isLowStock -> R.string.msg_inventory_low_coffee
        else -> null
    }

    val primaryActionRes = when {
        isMissingRoastDate && isMissingWeight -> R.string.action_inventory_complete_details
        isMissingRoastDate -> R.string.action_inventory_add_roast_date
        isMissingWeight -> R.string.action_add_weight_tracking
        isLowStock -> R.string.action_inventory_review_bag
        else -> R.string.action_show_details
    }

    return BagCardSummary(
        statusEmphasis = statusEmphasis(bag.status),
        freshnessEmphasis = freshnessEmphasis(freshness.phase),
        warningRes = warningRes,
        stockSupportingRes = stockSupportingRes,
        stockProgress = stockProgress,
        stockEmphasis = when {
            currentWeight == null -> ChipEmphasis.WARNING
            isLowStock -> ChipEmphasis.CRITICAL
            else -> ChipEmphasis.POSITIVE
        },
        primaryActionRes = primaryActionRes,
    )
}

private fun freshnessEmphasis(phase: FreshnessPhase): ChipEmphasis = when (phase) {
    FreshnessPhase.PEAK -> ChipEmphasis.POSITIVE
    FreshnessPhase.DEGASSING,
    FreshnessPhase.UNKNOWN,
    -> ChipEmphasis.WARNING
    FreshnessPhase.MELLOWING -> ChipEmphasis.NEUTRAL
    FreshnessPhase.VINTAGE -> ChipEmphasis.CRITICAL
}

private fun statusEmphasis(status: String): ChipEmphasis = when (status) {
    "OPEN" -> ChipEmphasis.POSITIVE
    "FROZEN" -> ChipEmphasis.WARNING
    "FINISHED" -> ChipEmphasis.NEUTRAL
    else -> ChipEmphasis.NEUTRAL
}
