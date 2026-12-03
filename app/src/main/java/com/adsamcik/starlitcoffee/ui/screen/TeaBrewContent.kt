package com.adsamcik.starlitcoffee.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.model.BrewVibrationTheme
import com.adsamcik.starlitcoffee.domain.brewing.TeaPreset
import com.adsamcik.starlitcoffee.ui.session.ActiveBrewSessionPresentation
import com.adsamcik.starlitcoffee.ui.util.labelResource

@Composable
internal fun TeaBrewSetup(
    isStarting: Boolean,
    onStart: (TeaPreset, Int) -> Unit,
    methodPicker: @Composable () -> Unit,
) {
    var preset by rememberSaveable { mutableStateOf(TeaPreset.BLACK) }
    var steepSeconds by rememberSaveable { mutableIntStateOf(preset.steepSeconds) }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TeaPreset.entries.forEach { option ->
                        FilterChip(
                            selected = preset == option,
                            enabled = !isStarting,
                            onClick = {
                                if (preset != option) {
                                    preset = option
                                    steepSeconds = option.steepSeconds
                                }
                            },
                            label = { Text(stringResource(option.labelResource())) },
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.tea_water_target, TeaPreset.WATER_ML, preset.temperatureC),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(stringResource(R.string.tea_prepare), style = MaterialTheme.typography.bodyLarge)
                    val packageDirections = stringResource(R.string.tea_package_directions)
                    val directions = if (preset == TeaPreset.HERBAL) {
                        "${stringResource(R.string.tea_herbal_default_directions)} $packageDirections"
                    } else {
                        packageDirections
                    }
                    Text(
                        directions,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TeaSteepTime(steepSeconds, enabled = !isStarting, onChange = { steepSeconds = it })
            }
        }
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            methodPicker()
            BrewStartButton(
                enabled = !isStarting,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                labelRes = R.string.action_start_timer,
                onClick = { onStart(preset, steepSeconds) },
            )
        }
    }
}

@Composable
private fun TeaSteepTime(seconds: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    Column {
        Text(stringResource(R.string.tea_steep_time), style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(
                onClick = { onChange(seconds - TeaPreset.STEEP_STEP_SECONDS) },
                enabled = enabled && seconds > TeaPreset.MIN_STEEP_SECONDS,
                modifier = Modifier.size(48.dp),
            ) { Icon(Icons.Filled.Remove, stringResource(R.string.tea_reduce_time)) }
            Text(
                brewHeroDuration(seconds * 1_000L),
                style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 68.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            IconButton(
                onClick = { onChange(seconds + TeaPreset.STEEP_STEP_SECONDS) },
                enabled = enabled && seconds < TeaPreset.MAX_STEEP_SECONDS,
                modifier = Modifier.size(48.dp),
            ) { Icon(Icons.Filled.Add, stringResource(R.string.tea_increase_time)) }
        }
    }
}

@Composable
internal fun TeaSteepContent(
    presentation: ActiveBrewSessionPresentation.Available,
    vibrationTheme: BrewVibrationTheme,
    modifier: Modifier = Modifier,
) {
    val remaining = presentation.userTimerRemainingMillis
    val duration = presentation.userTimer?.durationMillis
    CenteredBrewBody(modifier) {
        if (remaining != null && duration != null) {
            CenteredBrewHero(
                primary = CenteredBrewValue(stringResource(R.string.label_remaining), brewHeroDuration(remaining, roundUp = true)),
            ) { ring ->
                CircularProgressIndicator(
                    progress = { (1f - remaining.toFloat() / duration).coerceIn(0f, 1f) },
                    modifier = ring.clearAndSetSemantics {},
                    strokeWidth = 8.dp,
                )
            }
        }
        if (remaining == null || remaining == 0L) {
            Text(
                stringResource(if (remaining == null) {
                    R.string.tea_prepare
                } else R.string.tea_remove_leaves),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else {
            BrewReminderAccess(vibrationTheme)
        }
    }
}
