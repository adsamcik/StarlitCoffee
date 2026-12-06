package com.adsamcik.starlitcoffee.ui.component

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.brewing.BrewLogMeasurementContextResolver
import com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewingPersistenceMapper
import com.adsamcik.starlitcoffee.data.brewing.snapshot.StoredBrewRecordPayload
import com.adsamcik.starlitcoffee.data.db.entity.BrewLogEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.model.FilterType
import com.adsamcik.starlitcoffee.data.model.SharedCoffee
import com.adsamcik.starlitcoffee.data.model.SharedCoffeeFile
import com.adsamcik.starlitcoffee.ui.util.labelRes
import com.adsamcik.starlitcoffee.ui.util.localizedBrewMethodLabel
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import java.io.File
import java.text.NumberFormat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ShareCoffeeDialog(
    name: String,
    roaster: String?,
    decaf: Boolean? = null,
    bag: CoffeeBagEntity? = null,
    brew: BrewLogEntity? = null,
    feedback: CoffeeTastingEntity? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var includeNotes by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf(false) }
    val notes = remember(resources, bag, brew, feedback) {
        personalShareNotes(context, bag, brew, feedback)
    }
    val details = remember(resources, decaf, bag, brew) { coffeeShareDetails(context, decaf, bag, brew) }
    val coffee = SharedCoffee(name, roaster, shareSections(details, notes.takeIf { includeNotes }))

    fun share(asFile: Boolean) {
        if (sending) return
        sending = true
        error = false
        scope.launch {
            try {
                val intent = if (asFile) {
                    withContext(Dispatchers.IO) { coffeeFileShareIntent(context, coffee) }
                } else {
                    val message = coffee.asText()
                    require(message.length <= 64 * 1024)
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, coffee.name)
                        putExtra(Intent.EXTRA_TEXT, message)
                    }
                }
                context.startActivity(Intent.createChooser(intent, null))
                onDismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            } finally {
                sending = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_share_coffee)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.msg_coffee_share_formats))
                    if (notes.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().toggleable(
                                value = includeNotes,
                                enabled = !sending,
                                role = Role.Checkbox,
                                onValueChange = {
                                    includeNotes = it
                                    error = false
                                },
                            ).padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Checkbox(checked = includeNotes, onCheckedChange = null, enabled = !sending)
                            Text(stringResource(R.string.label_share_personal_notes))
                        }
                    }
                    Text(coffee.asText(), color = MaterialTheme.colorScheme.onSurface)
                }
                if (error) {
                    Text(
                        stringResource(R.string.msg_coffee_share_failed),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            Button(enabled = !sending, onClick = { share(asFile = false) }) {
                Text(stringResource(R.string.action_share_coffee_text))
            }
        },
        dismissButton = {
            TextButton(enabled = !sending, onClick = { share(asFile = true) }) {
                Text(stringResource(R.string.action_share_coffee_file))
            }
        },
    )
}

internal suspend fun readSharedCoffee(context: Context, uri: Uri): SharedCoffee? = withContext(Dispatchers.IO) {
    try {
        require(uri.scheme == "content")
        context.contentResolver.openInputStream(uri)?.use(SharedCoffeeFile::read)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

private fun coffeeFileShareIntent(context: Context, coffee: SharedCoffee): Intent {
    val encoded = SharedCoffeeFile.encode(coffee)
    val directory = File(context.cacheDir, "shared_coffees")
    check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
    val expiredBefore = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
    directory.listFiles()?.filter { it.lastModified() < expiredBefore }?.forEach { it.delete() }
    val file = File.createTempFile("coffee-", SharedCoffeeFile.EXTENSION, directory)
    file.writeText(encoded)
    val uri = FileProvider.getUriForFile(
        context, "${context.packageName}.fileprovider", file, "coffee${SharedCoffeeFile.EXTENSION}",
    )
    return Intent(Intent.ACTION_SEND).apply {
        type = SharedCoffeeFile.MIME_TYPE
        putExtra(Intent.EXTRA_SUBJECT, coffee.name)
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, coffee.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

private fun coffeeShareDetails(
    context: Context,
    decaf: Boolean?,
    bag: CoffeeBagEntity?,
    brew: BrewLogEntity?,
): String {
    val locale = context.resources.configuration.locales[0]
    val metadata = bag?.let { CoffeeMetadataNormalizer.resolveBagMetadata(it, locale) }
    val label = context.shareFields(
        R.string.label_origin to metadata?.origin,
        R.string.label_region to metadata?.region,
        R.string.label_farm to bag?.farm,
        R.string.label_variety to metadata?.variety,
        R.string.label_process to metadata?.processType,
        R.string.label_altitude to bag?.altitude,
        R.string.label_roast_level to metadata?.roastLevel,
        R.string.label_coffee_type to decaf?.let {
            context.getString(if (it) R.string.label_decaf else R.string.label_regular)
        },
        R.string.label_decaf_process to bag?.decafProcess?.takeIf { decaf == true },
        R.string.label_tasting_notes to metadata?.tastingNotes,
    )
    return shareSections(label, brew?.let { brewShareDetails(context, it) })
}

private fun brewShareDetails(context: Context, brew: BrewLogEntity): String {
    val payload = BrewingPersistenceMapper.brewLogRecord(brew).payload
    val recipe = (payload as? StoredBrewRecordPayload.Versioned)?.snapshot?.recipe
    val quantities = recipe?.quantities
    val numbers = NumberFormat.getNumberInstance(context.resources.configuration.locales[0]).apply {
        maximumFractionDigits = 3
    }
    fun mass(value: Number?): String? = value?.takeIf { it.toDouble().isFinite() && it.toDouble() > 0.0 }
        ?.let { "${numbers.format(it)} g" }
    val legacy = payload is StoredBrewRecordPayload.Legacy
    val legacyYield = legacy && BrewLogMeasurementContextResolver.isDirectBeverageYield(brew)
    val water = mass(quantities?.brewWaterInputG)
        ?: quantities?.brewWaterInputMl?.let { "${numbers.format(it)} mL" }
        ?: mass(brew.waterG.takeIf { legacy && !legacyYield })
    val targetYield = mass(quantities?.targetBeverageYieldG ?: brew.waterG.takeIf { legacyYield })
    val method = recipe?.reviewedGuide?.methodName ?: context.localizedBrewMethodLabel(brew.method)
    val filter = FilterType.entries.firstOrNull { it.name == brew.filterType }
        ?.let { context.resources.getStringArray(R.array.filter_type_names)[it.ordinal] }
    return listOf(
        context.getString(R.string.label_shared_latest_brew, method),
        context.shareFields(
            R.string.label_brew_reference_coffee_dose to mass(quantities?.dryCoffeeDoseG ?: brew.doseG.takeIf { legacy }),
            R.string.label_brew_reference_brew_water to water,
            R.string.label_brew_reference_reservoir_water to mass(quantities?.reservoirInputG),
            R.string.label_brew_reference_ice to mass(quantities?.iceG),
            R.string.label_brew_reference_bypass_water to mass(quantities?.bypassWaterG),
            R.string.label_brew_reference_dilution_water to mass(quantities?.dilutionWaterG),
            R.string.guidance_cue_beverage_yield_target to targetYield,
            R.string.label_brew_reference_measured_output to mass(brew.measuredBeverageOutputG),
            R.string.label_filter to filter,
            R.string.label_grind to (brew.grindSetting ?: recipe?.grindSetting),
            R.string.label_brew_time to brew.brewTimeSeconds?.takeIf { it > 0 }?.let {
                context.getString(R.string.format_brew_activity_minutes, it / 60, it % 60)
            },
        ),
    ).filter(String::isNotBlank).joinToString("\n")
}

private fun personalShareNotes(
    context: Context,
    bag: CoffeeBagEntity?,
    brew: BrewLogEntity?,
    feedback: CoffeeTastingEntity?,
): String {
    val notes = listOfNotNull(bag?.notes, feedback?.notes, brew?.freeformNotes)
        .filter(String::isNotBlank).distinct()
    val rating = BrewRating.fromStoredValue(feedback?.rating)?.let { context.getString(it.labelRes()) }
    if (notes.isEmpty() && rating == null) return ""
    return (listOfNotNull(context.getString(R.string.label_notes), rating) + notes).joinToString("\n")
}

private fun shareSections(vararg sections: String?): String =
    sections.filterNotNull().filter(String::isNotBlank).joinToString("\n\n")

private fun Context.shareFields(vararg fields: Pair<Int, String?>): String =
    fields.mapNotNull { (label, value) ->
        value?.takeIf(String::isNotBlank)?.let {
            getString(R.string.format_inventory_label_value, getString(label), it)
        }
    }.joinToString("\n")
