package com.adsamcik.starlitcoffee.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.adsamcik.starlitcoffee.R

@Composable
internal fun CoffeeCaffeineChoices(
    isDecaf: Boolean?,
    enabled: Boolean,
    tagPrefix: String,
    onSelect: (Boolean?) -> Unit,
) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(null, false, true).forEach { choice ->
            val label = when (choice) {
                null -> R.string.label_review_not_set
                false -> R.string.label_review_not_decaf
                true -> R.string.label_decaf
            }
            val selected = isDecaf == choice
            FilterChip(
                selected = selected,
                onClick = { onSelect(choice) },
                label = { Text(stringResource(label)) },
                modifier = Modifier.testTag("$tagPrefix-${choice ?: "unknown"}"),
                enabled = enabled,
                leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }) else null,
            )
        }
    }
}
