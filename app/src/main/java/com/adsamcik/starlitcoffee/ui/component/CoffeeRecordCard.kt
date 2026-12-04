package com.adsamcik.starlitcoffee.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity

@Composable
internal fun CoffeeRecordCard(
    record: CoffeeTastingEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(record.coffeeName, style = MaterialTheme.typography.titleMedium)
            record.roaster?.let { roaster ->
                Text(
                    roaster,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            CoffeeRecordFeedback(record)
        }
    }
}

@Composable
internal fun CoffeeRecordFeedback(record: CoffeeTastingEntity) {
    if (record.rating == null && record.notes == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BrewRatingBadge(record.rating, showLabel = true)
        record.notes?.let {
            Text(
                it,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
