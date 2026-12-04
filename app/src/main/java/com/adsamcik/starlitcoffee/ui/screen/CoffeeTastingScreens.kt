package com.adsamcik.starlitcoffee.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.repository.CoffeeTastingRepository
import com.adsamcik.starlitcoffee.ui.component.BrewRatingBadge
import com.adsamcik.starlitcoffee.ui.component.BrewRatingRow
import com.adsamcik.starlitcoffee.ui.component.DestructiveActionDialog
import com.adsamcik.starlitcoffee.ui.component.ScreenTopBar
import com.adsamcik.starlitcoffee.viewmodel.CoffeeTastingEditorViewModel
import com.adsamcik.starlitcoffee.viewmodel.TastingEditError
import com.adsamcik.starlitcoffee.viewmodel.TastingEditorState
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.text.DateFormat
import java.util.Date

private val TastingContentWidth = 600.dp

@Composable
internal fun CoffeeTastingsScreen(
    repository: CoffeeTastingRepository,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onBack: () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val result by remember(repository, attempt) {
        repository.tastings
            .map { Result.success(it) }
            .catch { emit(Result.failure(it)) }
    }.collectAsStateWithLifecycle(initialValue = null)
    val entries = result?.getOrNull()
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(title = stringResource(R.string.screen_coffee_tastings), onBack = onBack)
        Box(
            Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            when {
                result == null -> TastingProgress()
                entries == null -> TastingLoadError(onRetry = { attempt++ })
                entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.msg_no_coffee_tastings),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
                else -> TastingList(entries, onEdit)
            }
        }
        Button(
            onClick = onAdd,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = TastingContentWidth)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text(stringResource(R.string.action_log_coffee_tasting), Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun TastingList(entries: List<CoffeeTastingEntity>, onEdit: (String) -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val dateFormat = remember(locale) { DateFormat.getDateInstance(DateFormat.MEDIUM, locale) }
    LazyColumn(
        modifier = Modifier.widthIn(max = TastingContentWidth).fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(entries, key = { it.id }) { entry ->
            Card(
                onClick = { onEdit(entry.id) },
                modifier = Modifier.fillMaxWidth().animateItem(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(entry.coffeeName, style = MaterialTheme.typography.titleMedium)
                    entry.roaster?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = dateFormat.format(Date(entry.loggedAt)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        BrewRatingBadge(entry.rating, showLabel = true)
                    }
                    entry.notes?.let {
                        Text(
                            text = it,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CoffeeTastingEditorScreen(
    viewModel: CoffeeTastingEditorViewModel,
    isNew: Boolean,
    isCurrent: Boolean,
    onBack: () -> Unit,
    onFinished: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ready = state as? TastingEditorState.Ready
    val working = ready?.isWorking == true || state == TastingEditorState.Finished
    BackHandler(enabled = isCurrent && working) {}
    LaunchedEffect(state, isCurrent) {
        if (state == TastingEditorState.Finished && isCurrent) onFinished()
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenTopBar(
            title = stringResource(
                if (ready?.isNew ?: isNew) R.string.action_log_coffee_tasting else R.string.screen_edit_coffee_tasting,
            ),
            onBack = onBack,
            backEnabled = !working,
        )
        when (val current = state) {
            TastingEditorState.Loading, TastingEditorState.Finished -> TastingProgress()
            TastingEditorState.Missing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.msg_coffee_tasting_missing), modifier = Modifier.padding(24.dp))
            }
            TastingEditorState.LoadFailed -> TastingLoadError(onRetry = viewModel::load)
            is TastingEditorState.Ready -> TastingEditorForm(
                state = current,
                onSave = viewModel::save,
                onDelete = viewModel::delete,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun TastingEditorForm(
    state: TastingEditorState.Ready,
    onSave: (String, String, BrewRating?, String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val initial = state.initial
    var name by rememberSaveable(initial.id) { mutableStateOf(initial.coffeeName) }
    var roaster by rememberSaveable(initial.id) { mutableStateOf(initial.roaster.orEmpty()) }
    var rating by rememberSaveable(initial.id) { mutableStateOf(BrewRating.fromStoredValue(initial.rating)) }
    var notes by rememberSaveable(initial.id) { mutableStateOf(initial.notes.orEmpty()) }
    var confirmDelete by rememberSaveable(initial.id) { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val enabled = !state.isWorking

    if (confirmDelete) {
        DestructiveActionDialog(
            titleRes = R.string.dialog_delete_coffee_tasting,
            messageRes = R.string.msg_delete_coffee_tasting,
            confirmLabelRes = R.string.action_delete,
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
    }

    Column(
        modifier = modifier.widthIn(max = TastingContentWidth).fillMaxSize().padding(horizontal = 16.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.label_name_required)) },
                enabled = enabled,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = roaster,
                onValueChange = { roaster = it },
                label = { Text(stringResource(R.string.label_roaster)) },
                enabled = enabled,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.label_rating),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { rating = null }, enabled = enabled && rating != null) {
                        Text(stringResource(R.string.action_clear))
                    }
                }
                BrewRatingRow(rating, { rating = it }, Modifier.fillMaxWidth(), enabled = enabled)
            }
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(stringResource(R.string.label_tasting_notes)) },
                enabled = enabled,
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            if (!state.isNew) {
                TextButton(
                    onClick = {
                        keyboard?.hide()
                        confirmDelete = true
                    },
                    enabled = enabled,
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
        state.error?.let { error ->
            Text(
                text = stringResource(
                    when (error) {
                        TastingEditError.SAVE -> R.string.msg_could_not_save_changes
                        TastingEditError.DELETE -> R.string.msg_could_not_delete
                    },
                ),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Button(
            onClick = {
                keyboard?.hide()
                onSave(name, roaster, rating, notes)
            },
            enabled = enabled && name.isNotBlank(),
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        ) {
            Text(stringResource(R.string.action_save_simple))
        }
    }
}

@Composable
private fun TastingProgress() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun TastingLoadError(onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.msg_could_not_load_coffee_tastings))
            FilledTonalButton(onClick = onRetry) {
                Text(stringResource(R.string.action_retry_brewing_set))
            }
        }
    }
}
