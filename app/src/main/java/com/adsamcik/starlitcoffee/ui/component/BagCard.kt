package com.adsamcik.starlitcoffee.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.adsamcik.starlitcoffee.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeIdentityEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.ui.util.PresetIcon
import com.adsamcik.starlitcoffee.util.CoffeeBagInsights
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BagCard(
    bag: CoffeeBagEntity,
    dateFormat: SimpleDateFormat,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    isRecommended: Boolean = false,
    brewsRemaining: Int? = null,
    coffeeFeedback: CoffeeTastingEntity? = null,
    coffeeIdentity: CoffeeIdentityEntity? = null,
) {
    val freshness = remember(bag.roastDate) {
        CoffeeBagInsights.freshnessInsight(bag.roastDate)
    }
    val summary = remember(bag, freshness) {
        buildBagCardSummary(
            bag = bag,
            freshness = freshness,
        )
    }
    val locale = LocalLocale.current.platformLocale
    val roaster = if (coffeeIdentity == null) bag.roaster else coffeeIdentity.roaster
    val subtitle = roaster ?: CoffeeMetadataNormalizer.bagDisplayOrigin(bag, locale)
        ?: CoffeeMetadataNormalizer.bagDisplayRegion(bag, locale)
    val supportingText = bag.roastDate?.let { roastDate ->
        stringResource(
            R.string.format_inventory_roasted_on,
            dateFormat.format(Date(roastDate)),
            stringResource(freshness.phase.inventoryHeadlineRes()),
        )
    }
    val freshnessLabel = freshness.daysSinceRoast?.let { days ->
        stringResource(R.string.format_inventory_freshness_day, stringResource(freshness.phase.inventoryLabelRes()), days)
    } ?: stringResource(R.string.label_inventory_needs_roast_date)
    val stockLabel = bag.weightG?.let { stringResource(R.string.format_coffee_remaining, it) }
        ?: stringResource(R.string.label_inventory_unknown_weight)
    val stockSupportingText = if (summary.stockSupportingRes == R.string.format_inventory_stock_fraction) {
        stringResource(
            R.string.format_inventory_stock_fraction,
            ((summary.stockProgress ?: 0f) * 100).roundToInt(),
            bag.initialWeightG ?: bag.weightG ?: 0f,
        )
    } else {
        stringResource(summary.stockSupportingRes)
    }

    ElevatedCard(
        onClick = onTap,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
        colors = if (isRecommended) {
            CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            )
        } else {
            CardDefaults.elevatedCardColors()
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // "Brew next" badge for recommended bag — animated entry per M3 Expressive
            AnimatedVisibility(
                visible = isRecommended,
                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                exit = fadeOut() + scaleOut(targetScale = 0.85f),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val color = MaterialTheme.colorScheme.onSecondaryContainer
                    PresetIcon("cappuccino", contentDescription = null, modifier = Modifier.size(18.dp), tint = color)
                    Text(
                        text = stringResource(R.string.label_brew_this_next),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = color,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                bag.photoUri?.let { uri ->
                    BagThumbnail(
                        uri = uri,
                        size = 68.dp,
                        shape = MaterialTheme.shapes.medium,
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                }

                Column(
                    modifier = Modifier
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = coffeeIdentity?.name ?: bag.name,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    subtitle?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        InsightChip(
                            label = inventoryBagStatusLabel(bag.status),
                            emphasis = summary.statusEmphasis,
                        )
                        InsightChip(
                            label = freshnessLabel,
                            emphasis = summary.freshnessEmphasis,
                        )
                        if (bag.isDecaf) {
                            InsightChip(
                                label = stringResource(R.string.label_decaf),
                                emphasis = ChipEmphasis.NEUTRAL,
                            )
                        }
                    }
                }
            }

            coffeeFeedback?.let { CoffeeRecordFeedback(it) }

            summary.warningRes?.let { warningRes ->
                Surface(
                    color = when (summary.stockEmphasis) {
                        ChipEmphasis.CRITICAL -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.tertiaryContainer
                    },
                    contentColor = when (summary.stockEmphasis) {
                        ChipEmphasis.CRITICAL -> MaterialTheme.colorScheme.onErrorContainer
                        else -> MaterialTheme.colorScheme.onTertiaryContainer
                    },
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(warningRes),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.padding(end = 12.dp)) {
                        Text(
                            text = stockLabel,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = stockSupportingText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = onTap) {
                        Text(stringResource(summary.primaryActionRes))
                    }
                }
                summary.stockProgress?.let { progress ->
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(CircleShape),
                        color = when (summary.stockEmphasis) {
                            ChipEmphasis.CRITICAL -> MaterialTheme.colorScheme.error
                            ChipEmphasis.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
                supportingText?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (brewsRemaining != null) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.format_inventory_brews_remaining,
                            brewsRemaining,
                            brewsRemaining,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
    }
}
