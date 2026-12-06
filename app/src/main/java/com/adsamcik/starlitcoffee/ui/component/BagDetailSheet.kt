package com.adsamcik.starlitcoffee.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.ui.util.PresetIcon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.adsamcik.starlitcoffee.data.db.entity.BrewLogEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeUsageEntryEntity
import com.adsamcik.starlitcoffee.data.db.entity.FlavorTagEntity
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.model.CoffeeBagStatus
import com.adsamcik.starlitcoffee.data.model.FlavorDescriptor
import com.adsamcik.starlitcoffee.data.model.TasteFeedback
import com.adsamcik.starlitcoffee.ui.util.displayNameRes
import com.adsamcik.starlitcoffee.ui.util.bagDecafProcessDisplay
import com.adsamcik.starlitcoffee.ui.util.localizedBrewMethodLabel
import com.adsamcik.starlitcoffee.util.CoffeeBagInsights
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.FreshnessPhase
import com.adsamcik.starlitcoffee.util.GrindOutcomeTag
import java.math.RoundingMode
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val LOW_COFFEE_THRESHOLD_G = 30f
private const val DEFAULT_COFFEE_USE_G = 20f

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BagDetailSheet(
    bag: CoffeeBagEntity,
    brewLogs: List<BrewLogEntity>,
    coffeeUsageEntries: List<CoffeeUsageEntryEntity> = emptyList(),
    flavorTags: List<FlavorTagEntity> = emptyList(),
    dateFormat: SimpleDateFormat,
    onDismiss: () -> Unit,
    onStatusChange: (CoffeeBagStatus) -> Unit,
    onDelete: () -> Unit,
    isDeleting: Boolean = false,
    onEdit: () -> Unit,
    coffeeDetails: @Composable () -> Unit,
    coffeeName: String = bag.name,
    coffeeRoaster: String? = bag.roaster,
    onShare: (() -> Unit)? = null,
    onRescan: () -> Unit = {},
    onWeightAdjust: (Long, Float) -> Unit = { _, _ -> },
    onLogCoffeeUsed: ((Long, Float) -> Unit)? = null,
    onSelectForBrewing: (() -> Unit)? = null,
){
    var statusMenuExpanded by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showCoffeeUseDialog by remember { mutableStateOf(false) }
    val locale = LocalLocale.current.platformLocale
    val localizedMetadata = CoffeeMetadataNormalizer.resolveBagMetadata(bag, locale)
    val freshness = remember(bag.roastDate) {
        CoffeeBagInsights.freshnessInsight(bag.roastDate)
    }
    val resources = LocalResources.current
    val sensorySnapshot = remember(bag, brewLogs, flavorTags, locale, resources) {
        val localizedFlavorTags = flavorTags.map { tag ->
            val descriptor = FlavorDescriptor.entries.firstOrNull { it.displayName == tag.descriptor }
            if (descriptor == null) tag else tag.copy(descriptor = resources.getString(descriptor.displayNameRes()))
        }
        CoffeeBagInsights.buildSensorySnapshot(
            bag = bag,
            brewLogs = brewLogs,
            flavorTags = localizedFlavorTags,
        )
    }
    val grindInsight = remember(bag, brewLogs) {
        CoffeeBagInsights.buildGrindInsight(
            bag = bag,
            brewLogs = brewLogs,
        )
    }
    val suggestedCoffeeUseG = remember(brewLogs, coffeeUsageEntries) {
        suggestedCoffeeUseAmount(brewLogs, coffeeUsageEntries)
    }
    val suggestedAvailableCoffeeUseG = bag.weightG
        ?.let { remaining -> minOf(suggestedCoffeeUseG, remaining) }
        ?: suggestedCoffeeUseG
    val canLogCoffeeUse = bag.status != CoffeeBagStatus.FINISHED.name &&
        (bag.weightG == null || bag.weightG > 0f)

    if (showCoffeeUseDialog) {
        LogCoffeeUseDialog(
            suggestedAmountG = suggestedAvailableCoffeeUseG,
            remainingG = bag.weightG,
            onDismiss = { showCoffeeUseDialog = false },
            onConfirm = { amountG ->
                showCoffeeUseDialog = false
                onLogCoffeeUsed?.invoke(bag.id, amountG)
            },
        )
    }

    if (showDeleteDialog) {
        DestructiveActionDialog(
            titleRes = R.string.action_delete,
            confirmLabelRes = R.string.action_delete,
            onConfirm = onDelete,
            onDismiss = { if (!isDeleting) showDeleteDialog = false },
            enabled = !isDeleting,
        )
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        BackHandler { if (!isDeleting) onDismiss() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = coffeeName,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(bottom = 4.dp, top = 16.dp),
                    )
                    if (coffeeRoaster != null) {
                        Text(
                            text = stringResource(
                                R.string.format_inventory_label_value,
                                stringResource(R.string.label_roaster),
                                coffeeRoaster,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (onShare != null) {
                    IconButton(onClick = onShare, enabled = !isDeleting) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share_coffee))
                    }
                }
                IconButton(onClick = onRescan) {
                    Icon(
                        Icons.Filled.CameraAlt,
                        contentDescription = stringResource(R.string.action_rescan_label),
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.action_edit_bag),
                    )
                }
            }

            // Photo gallery
            var fullScreenPhotoUri by remember { mutableStateOf<String?>(null) }
            bag.photoUris?.let { urisStr ->
                val uriList = urisStr.split(",").filter { it.isNotBlank() }
                if (uriList.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 12.dp),
                    ) {
                        uriList.forEach { uriStr ->
                            BagThumbnail(
                                uri = uriStr,
                                size = 80.dp,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.clickable { fullScreenPhotoUri = uriStr },
                            )
                        }
                    }
                }
            }
            fullScreenPhotoUri?.let { uri ->
                FullScreenImageViewer(uri = uri) { fullScreenPhotoUri = null }
            }

            Spacer(modifier = Modifier.height(16.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                .weight(1f),
            ) {
                item(key = "coffee_details") { coffeeDetails() }
                // Bag details
                item {
                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FreshnessRing(
                                insight = freshness,
                                size = 72.dp,
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 16.dp),
                            ) {
                                val phaseColor = when (freshness.phase) {
                                    FreshnessPhase.DEGASSING -> MaterialTheme.colorScheme.secondary
                                    FreshnessPhase.PEAK -> MaterialTheme.colorScheme.primary
                                    FreshnessPhase.MELLOWING -> MaterialTheme.colorScheme.tertiary
                                    FreshnessPhase.VINTAGE -> MaterialTheme.colorScheme.error
                                    FreshnessPhase.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Text(
                                    text = stringResource(freshness.phase.inventoryLabelRes()),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = phaseColor,
                                )
                                Text(
                                    text = stringResource(freshness.phase.inventoryHeadlineRes()),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = stringResource(freshness.phase.inventoryCoachRes()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                                Text(
                                    text = stringResource(freshness.phase.inventoryWindowRes()),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = phaseColor,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }

                    if (sensorySnapshot.topChips.isNotEmpty() || sensorySnapshot.totalRatings > 0) {
                        ElevatedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            shape = MaterialTheme.shapes.large,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.label_sensory_snapshot),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = if (sensorySnapshot.topChips.isNotEmpty()) {
                                        sensorySnapshot.topChips.take(3).joinToString(" • ")
                                    } else {
                                        stringResource(R.string.format_inventory_rated_brews, sensorySnapshot.totalRatings)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                if (sensorySnapshot.totalRatings > 0) {
                                    BrewRatingDistribution(
                                        counts = sensorySnapshot.ratingCounts,
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                }
                                InsightChipRow(
                                    chips = sensorySnapshot.topChips,
                                    modifier = Modifier.padding(top = 12.dp),
                                    maxVisible = 6,
                                )
                            }
                        }
                    }

                    if (
                        grindInsight.lastGrindSetting != null ||
                        grindInsight.bestGrindSetting != null ||
                        grindInsight.recentOutcomes.isNotEmpty()
                    ) {
                        ElevatedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            shape = MaterialTheme.shapes.large,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.label_grind_intelligence),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 4.dp),
                                ) {
                                    Text(
                                        text = grindInsight.bestGrindSetting?.let {
                                            stringResource(R.string.format_inventory_grind_best, it)
                                        } ?: grindInsight.lastGrindSetting?.let {
                                            stringResource(R.string.format_inventory_grind_last, it)
                                        } ?: stringResource(R.string.msg_inventory_no_grind_history),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    BrewRating.fromStoredValue(grindInsight.bestRating)?.let { rating ->
                                        BrewRatingBadge(rating = rating)
                                    }
                                }
                                val latestOutcome = grindInsight.recentOutcomes.firstOrNull()
                                val hint = latestOutcome?.let {
                                    stringResource(it.outcome.inventoryHintRes(), it.grindSetting)
                                } ?: bag.grindSetting?.let {
                                    stringResource(R.string.format_inventory_grind_start, it)
                                }
                                hint?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                }
                                if (grindInsight.recentOutcomes.isNotEmpty()) {
                                    androidx.compose.foundation.layout.FlowRow(
                                        modifier = Modifier.padding(top = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        grindInsight.recentOutcomes.forEach { outcome ->
                                            GrindOutcomeChip(entry = outcome)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    DetailRowIfPresent(R.string.label_origin, localizedMetadata.origin)
                    DetailRowIfPresent(R.string.label_region, localizedMetadata.region)
                    DetailRowIfPresent(R.string.label_farm, bag.farm)
                    DetailRowIfPresent(R.string.label_variety, localizedMetadata.variety)
                    DetailRowIfPresent(R.string.label_process, localizedMetadata.processType)
                    DetailRowIfPresent(R.string.label_altitude, bag.altitude)
                    DetailRowIfPresent(R.string.label_roast_level, localizedMetadata.roastLevel)
                    DetailRowIfPresent(R.string.label_roast_date, bag.roastDate?.let { dateFormat.format(Date(it)) })
                    DetailRowIfPresent(R.string.label_inventory_opened, bag.openedDate?.let { dateFormat.format(Date(it)) })
                    DetailRowIfPresent(R.string.label_best_before, bag.expiryDate?.let { dateFormat.format(Date(it)) })
                    DetailRowIfPresent(R.string.label_grind, bag.grindSetting)
                    if (bag.priceAmount != null) {
                        DetailRow(
                            stringResource(R.string.label_inventory_price),
                            "${"%.2f".format(locale, bag.priceAmount)} ${bag.priceCurrency ?: "USD"}",
                        )
                    }
                    DetailRowIfPresent(R.string.label_barcode_ean, bag.barcode)
                    val typeLabel = when (bag.decafStatus) {
                        true -> R.string.label_decaf
                        false -> R.string.label_regular
                        null -> R.string.decaf_short_unknown
                    }
                    DetailRow(stringResource(R.string.label_coffee_type), stringResource(typeLabel))
                    if (bag.decafStatus == true) {
                        DetailRowIfPresent(R.string.label_decaf_process, resources.bagDecafProcessDisplay(bag.decafProcess))
                    }
                    // Weight section with progress bar, estimated doses, and adjust button
                    if (bag.weightG != null) {
                        val remaining = bag.weightG
                        val initial = bag.initialWeightG ?: remaining
                        val progress = if (initial > 0f) (remaining / initial).coerceIn(0f, 1f) else 0f
                        val isLow = remaining in 0.01f..LOW_COFFEE_THRESHOLD_G

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.label_remaining_coffee),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(MaterialTheme.shapes.extraSmall),
                            color = when {
                                isLow -> MaterialTheme.colorScheme.error
                                progress < 0.3f -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.primary
                            },
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.format_inventory_stock_progress, remaining, initial),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isLow) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = NumberFormat.getPercentInstance(locale).apply {
                                    roundingMode = RoundingMode.HALF_UP
                                }.format(progress),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // Estimated doses remaining
                        val avgDose = averageLoggedCoffeeAmount(brewLogs, coffeeUsageEntries)
                        if (remaining > 0f) {
                            val estimatedDoses = (remaining / avgDose).toInt()
                            Text(
                                text = stringResource(R.string.format_inventory_remaining_doses, estimatedDoses, avgDose),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        if (isLow) {
                            Text(
                                text = stringResource(R.string.warning_inventory_detail_low_stock),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        // Manual adjust button
                        var showWeightDialog by remember { mutableStateOf(false) }
                        OutlinedButton(
                            onClick = { showWeightDialog = true },
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Text(stringResource(R.string.action_adjust_weight))
                        }
                        if (showWeightDialog) {
                            WeightAdjustDialog(
                                currentWeight = remaining,
                                onDismiss = { showWeightDialog = false },
                                onConfirm = { newWeight ->
                                    showWeightDialog = false
                                    onWeightAdjust(bag.id, newWeight)
                                },
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    } else {
                        // No weight tracked yet — offer to add it
                        var showWeightDialog by remember { mutableStateOf(false) }
                        OutlinedButton(
                            onClick = { showWeightDialog = true },
                            modifier = Modifier.padding(vertical = 8.dp),
                        ) {
                            Text(stringResource(R.string.action_add_weight_tracking))
                        }
                        if (showWeightDialog) {
                            WeightAdjustDialog(
                                currentWeight = 0f,
                                onDismiss = { showWeightDialog = false },
                                onConfirm = { newWeight ->
                                    showWeightDialog = false
                                    onWeightAdjust(bag.id, newWeight)
                                },
                            )
                        }
                    }
                    DetailRowIfPresent(R.string.label_tasting_notes, localizedMetadata.tastingNotes)
                    DetailRowIfPresent(R.string.label_notes, bag.notes)
                    if (bag.traceabilityUrl != null) {
                        val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                        TextButton(
                            onClick = { uriHandler.openUri(bag.traceabilityUrl) },
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text(stringResource(R.string.action_inventory_traceability))
                        }
                    }
                }

                // Brew history section
                if (brewLogs.isNotEmpty()) {
                    item {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                        Text(
                            text = stringResource(R.string.label_brew_history),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }

                    // Stats summary
                    item {
                        val ratingCounts = brewLogs
                            .mapNotNull { BrewRating.fromStoredValue(it.rating) }
                            .groupingBy { it }
                            .eachCount()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.format_inventory_brews, brewLogs.size),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (ratingCounts.isNotEmpty()) {
                                BrewRatingDistribution(counts = ratingCounts)
                            }
                        }
                    }

                    // Individual brew entries
                    items(brewLogs.sortedByDescending { it.createdAt }) { log ->
                        ElevatedCard(
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${localizedBrewMethodLabel(log.method)} · " +
                                            stringResource(R.string.format_inventory_brew_amounts, log.doseG, log.waterG),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = dateFormat.format(Date(log.createdAt)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    val grindLine = listOfNotNull(
                                        log.grindSetting?.let {
                                            stringResource(
                                                R.string.format_inventory_label_value,
                                                stringResource(R.string.label_grind),
                                                it,
                                            )
                                        },
                                        log.tasteFeedback?.let { inventoryTasteFeedbackLabel(it, locale) },
                                    ).joinToString(" • ")
                                    if (grindLine.isNotBlank()) {
                                        Text(
                                            text = grindLine,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                }
                                BrewRating.fromStoredValue(log.rating)?.let { tier ->
                                    BrewRatingBadge(rating = tier)
                                }
                            }
                        }
                    }
                }

                if (coffeeUsageEntries.isNotEmpty()) {
                    item {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                        Text(
                            text = stringResource(R.string.label_coffee_use_history),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    items(
                        coffeeUsageEntries.sortedByDescending { it.createdAt },
                        key = { entry -> entry.id },
                    ) { entry ->
                        ElevatedCard(
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Scale,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(
                                            R.string.format_grams_used,
                                            entry.amountG,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = dateFormat.format(Date(entry.createdAt)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (onLogCoffeeUsed != null && canLogCoffeeUse) {
                OutlinedButton(
                    onClick = { showCoffeeUseDialog = true },
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .height(48.dp),
                ) {
                    Icon(Icons.Filled.Scale, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.action_log_coffee_used))
                }
            }

            // Brew with this bag — primary action when bag isn't finished
            if (onSelectForBrewing != null && bag.status != CoffeeBagStatus.FINISHED.name) {
                Button(
                    onClick = onSelectForBrewing,
                    shape = MaterialTheme.shapes.large,
                    colors = primaryActionButtonColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .height(52.dp),
                ) {
                    PresetIcon("cappuccino", contentDescription = null,
                        modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.action_brew_now))
                }
            }

            // Status changer
            Box(modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(
                    onClick = { statusMenuExpanded = true },
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(
                        stringResource(
                            R.string.format_inventory_label_value,
                            stringResource(R.string.label_inventory_status),
                            inventoryBagStatusLabel(bag.status),
                        ),
                    )
                }
                DropdownMenu(
                    expanded = statusMenuExpanded,
                    onDismissRequest = { statusMenuExpanded = false },
                ) {
                    CoffeeBagStatus.entries.forEach { status ->
                        DropdownMenuItem(
                            text = { Text(stringResource(status.displayNameRes())) },
                            onClick = {
                                onStatusChange(status)
                                statusMenuExpanded = false
                            },
                        )
                    }
                }
            }

            TextButton(
                onClick = { showDeleteDialog = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(R.string.action_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

internal fun averageLoggedCoffeeAmount(
    brewLogs: List<BrewLogEntity>,
    coffeeUsageEntries: List<CoffeeUsageEntryEntity>,
): Float {
    val amounts = brewLogs.map { it.doseG } + coffeeUsageEntries.map { it.amountG }
    return amounts.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: DEFAULT_COFFEE_USE_G
}

internal fun suggestedCoffeeUseAmount(
    brewLogs: List<BrewLogEntity>,
    coffeeUsageEntries: List<CoffeeUsageEntryEntity>,
): Float {
    val latestBrew = brewLogs.maxByOrNull { it.createdAt }
    val latestUse = coffeeUsageEntries.maxByOrNull { it.createdAt }
    return when {
        latestUse != null && (latestBrew == null || latestUse.createdAt >= latestBrew.createdAt) -> latestUse.amountG
        latestBrew != null -> latestBrew.doseG
        else -> DEFAULT_COFFEE_USE_G
    }
}

@Composable
private fun DetailRowIfPresent(@androidx.annotation.StringRes labelRes: Int, value: String?) {
    if (value != null) DetailRow(stringResource(labelRes), value)
}

private fun FreshnessPhase.inventoryCoachRes(): Int = when (this) {
    FreshnessPhase.DEGASSING -> R.string.msg_inventory_freshness_coach_degassing
    FreshnessPhase.PEAK -> R.string.msg_inventory_freshness_coach_peak
    FreshnessPhase.MELLOWING -> R.string.msg_inventory_freshness_coach_mellowing
    FreshnessPhase.VINTAGE -> R.string.msg_inventory_freshness_coach_vintage
    FreshnessPhase.UNKNOWN -> R.string.msg_inventory_freshness_coach_unknown
}

private fun FreshnessPhase.inventoryWindowRes(): Int = when (this) {
    FreshnessPhase.DEGASSING, FreshnessPhase.PEAK -> R.string.msg_inventory_freshness_peak_window
    FreshnessPhase.MELLOWING -> R.string.msg_inventory_freshness_past_peak
    FreshnessPhase.VINTAGE -> R.string.msg_inventory_freshness_beyond_peak
    FreshnessPhase.UNKNOWN -> R.string.msg_inventory_freshness_usual_peak_window
}

private fun GrindOutcomeTag.inventoryHintRes(): Int = when (this) {
    GrindOutcomeTag.WORKED -> R.string.format_inventory_grind_balanced
    GrindOutcomeTag.TOO_COARSE -> R.string.format_inventory_grind_finer
    GrindOutcomeTag.TOO_FINE -> R.string.format_inventory_grind_coarser
    GrindOutcomeTag.UNKNOWN -> R.string.format_inventory_grind_start
}

@Composable
private fun inventoryTasteFeedbackLabel(raw: String, locale: Locale): String {
    val feedback = TasteFeedback.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    return feedback?.let { stringResource(it.displayNameRes()) }
        ?: raw.lowercase(locale).replace('_', ' ').replaceFirstChar { it.titlecase(locale) }
}
