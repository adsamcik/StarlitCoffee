package com.adsamcik.starlitcoffee.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.model.CupPreset
import com.adsamcik.starlitcoffee.ui.util.PresetIcon

private const val DefaultCupCount = 5
private val CupHorizontalPadding = 6.dp
private val CupVerticalPadding = 6.dp
private val CupIconSize = 28.dp
private val CupLabelGap = 4.dp

@Composable
internal fun CalculatorPresetBar(
    presets: List<CupPreset>,
    onPreset: (CupPreset) -> Unit,
    spacing: Dp,
    modifier: Modifier = Modifier,
) {
    if (presets.isEmpty()) return
    val unit = stringResource(R.string.unit_ml)
    val locale = LocalLocale.current.platformLocale
    val labels = remember(presets, unit, locale) {
        presets.map { quantityCardSpokenValue(formatQuantityCardAmount(it.waterMl, locale), unit) }
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center)

    BoxWithConstraints(modifier.fillMaxWidth().testTag("calculator_preset_bar")) {
        val slotWidth = with(density) {
            val gapPx = spacing.roundToPx()
            val extraCupPeek = if (presets.size > DefaultCupCount) gapPx + 16.dp.roundToPx() else 0
            ((constraints.maxWidth - gapPx * (DefaultCupCount - 1) - extraCupPeek) / DefaultCupCount).toDp()
        }
        val labelWidth = remember(labels, measurer, labelStyle, density) {
            with(density) { labels.maxOf { measurer.measure(it, style = labelStyle, softWrap = false).size.width }.toDp() }
        }
        val itemWidth = maxOf(slotWidth.coerceIn(48.dp, 88.dp), labelWidth + CupHorizontalPadding * 2).coerceAtMost(maxWidth)
        val labelHeight = remember(labels, measurer, labelStyle, density, itemWidth) {
            with(density) {
                val innerWidth = (itemWidth.roundToPx() - CupHorizontalPadding.roundToPx() * 2).coerceAtLeast(1)
                val labelConstraints = Constraints(maxWidth = innerWidth)
                labels.maxOf { measurer.measure(it, style = labelStyle, constraints = labelConstraints).size.height }.toDp()
            }
        }
        val itemHeight = maxOf(64.dp, CupIconSize + CupLabelGap + CupVerticalPadding * 2 + labelHeight)

        LazyRow(
            modifier = Modifier.fillMaxWidth().testTag("calculator_cup_presets"),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            itemsIndexed(presets, key = { _, preset -> preset.id }) { index, preset ->
                Surface(
                    onClick = { onPreset(preset) },
                    modifier = Modifier.width(itemWidth).heightIn(min = itemHeight).testTag("calculator_preset_${preset.id}"),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = CupHorizontalPadding, vertical = CupVerticalPadding),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(CupLabelGap, Alignment.CenterVertically),
                    ) {
                        PresetIcon(preset.iconName, preset.name, Modifier.size(CupIconSize))
                        Text(text = labels[index], style = labelStyle)
                    }
                }
            }
        }
    }
}
