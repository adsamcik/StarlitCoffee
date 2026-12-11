package com.adsamcik.starlitcoffee.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeIdentityEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.repository.CoffeeTastingRepository
import com.adsamcik.starlitcoffee.data.repository.SavedCoffeeBagOwner
import com.adsamcik.starlitcoffee.ui.component.AddBagToCoffeeSheet
import com.adsamcik.starlitcoffee.ui.component.BagFormCoffee
import com.adsamcik.starlitcoffee.ui.component.BrewRatingRow
import com.adsamcik.starlitcoffee.ui.component.DestructiveActionDialog
import com.adsamcik.starlitcoffee.ui.component.ScreenTopBar
import com.adsamcik.starlitcoffee.ui.component.ShareCoffeeDialog
import com.adsamcik.starlitcoffee.ui.component.SuggestingTextField
import com.adsamcik.starlitcoffee.util.CoffeeInputSuggestionEngine
import com.adsamcik.starlitcoffee.viewmodel.BrewViewModel
import com.adsamcik.starlitcoffee.viewmodel.CoffeeTastingEditorViewModel
import com.adsamcik.starlitcoffee.viewmodel.TastingEditError
import com.adsamcik.starlitcoffee.viewmodel.TastingEditorState
import kotlinx.coroutines.flow.catch

private val CoffeeEditorContentWidth = 600.dp

@Composable
internal fun CoffeeTastingEditorScreen(
    viewModel: CoffeeTastingEditorViewModel,
    repository: CoffeeTastingRepository,
    brewViewModel: BrewViewModel,
    isNew: Boolean,
    bagId: Long? = null,
    isCurrent: Boolean,
    onBack: () -> Unit,
    onFinished: () -> Unit,
    isImport: Boolean = false,
) {
    val editorState by viewModel.state.collectAsStateWithLifecycle()
    var bagAdded by rememberSaveable { mutableStateOf(false) }
    val state = if (bagAdded) TastingEditorState.Finished else editorState
    val isBagFeedback = bagId != null
    val ready = state as? TastingEditorState.Ready
    val working = ready?.isWorking == true || state == TastingEditorState.Finished
    BackHandler(enabled = isCurrent && working) {}
    LaunchedEffect(state, isCurrent) {
        if (state == TastingEditorState.Finished && isCurrent) onFinished()
    }
    val creating = ready?.isNew ?: isNew
    var showShare by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenTopBar(
            title = stringResource(
                when {
                    isBagFeedback && creating -> R.string.action_add_coffee_feedback
                    isBagFeedback -> R.string.action_edit_coffee_feedback
                    isImport && creating -> R.string.action_import_coffee
                    creating -> R.string.action_add_coffee
                    else -> R.string.screen_edit_coffee
                },
            ),
            onBack = onBack,
            backEnabled = !working,
        ) {
            if (ready != null && !creating && !isBagFeedback) {
                IconButton(onClick = { showShare = true }, enabled = !working) {
                    Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share_coffee))
                }
            }
        }
        when (val current = state) {
            TastingEditorState.Loading, TastingEditorState.Finished -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            TastingEditorState.Missing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.msg_coffee_record_missing), modifier = Modifier.padding(24.dp))
            }
            TastingEditorState.LoadFailed -> CoffeeCollectionLoadError(onRetry = viewModel::load)
            is TastingEditorState.Ready -> {
                var addingBag by rememberSaveable(current.initial.id) { mutableStateOf(false) }
                val bags by brewViewModel.coffeeBags.collectAsStateWithLifecycle()
                val identities by brewViewModel.coffeeIdentities.collectAsStateWithLifecycle()
                val records by remember(repository) {
                    repository.tastings.catch { emit(emptyList()) }
                }.collectAsStateWithLifecycle(initialValue = emptyList())
                val feedbackBag = bags.firstOrNull { it.id == bagId }
                val feedbackIdentity = identities.firstOrNull { it.id == feedbackBag?.coffeeId }
                if (showShare && !current.isNew && !isBagFeedback) {
                    val saved = current.initial
                    val identity = identities.firstOrNull { it.id == saved.coffeeId }
                    ShareCoffeeDialog(
                        name = identity?.name ?: saved.coffeeName,
                        roaster = if (identity == null) saved.roaster else identity.roaster,
                        decaf = identity?.decafStatus,
                        feedback = saved,
                        onDismiss = { showShare = false },
                    )
                }
                val feedbackHeader = when {
                    feedbackIdentity != null -> feedbackIdentity.name to feedbackIdentity.roaster
                    feedbackBag != null -> feedbackBag.name to feedbackBag.roaster
                    else -> current.initial.coffeeName to current.initial.roaster
                }
                CoffeeEditorForm(
                    state = current,
                    bags = bags,
                    identities = identities,
                    records = records,
                    feedbackHeader = feedbackHeader.takeIf { isBagFeedback },
                    isCurrent = isCurrent,
                    onSave = viewModel::save,
                    onDelete = viewModel::delete,
                    onAddBag = { addingBag = true }.takeIf { !current.isNew && !isBagFeedback },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                if (addingBag) {
                    val identity = identities.firstOrNull { it.id == current.initial.coffeeId }
                    AddBagToCoffeeSheet(
                        coffee = BagFormCoffee(
                            name = identity?.name ?: current.initial.coffeeName,
                            roaster = if (identity == null) current.initial.roaster else identity.roaster,
                            decafStatus = identity?.decafStatus,
                        ),
                        owner = SavedCoffeeBagOwner.Record(current.initial.id),
                        existingBags = bags,
                        brewViewModel = brewViewModel,
                        onDismiss = { addingBag = false },
                        onSaved = {
                            bagAdded = true
                            addingBag = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CoffeeEditorForm(
    state: TastingEditorState.Ready,
    bags: List<CoffeeBagEntity>,
    identities: List<CoffeeIdentityEntity>,
    records: List<CoffeeTastingEntity>,
    feedbackHeader: Pair<String, String?>?,
    isCurrent: Boolean,
    onSave: (String, String, BrewRating?, String, Long?) -> Unit,
    onDelete: () -> Unit,
    onAddBag: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val initial = state.initial
    val isBagFeedback = feedbackHeader != null
    var name by rememberSaveable(initial.id) { mutableStateOf(initial.coffeeName) }
    var roaster by rememberSaveable(initial.id) { mutableStateOf(initial.roaster.orEmpty()) }
    var rating by rememberSaveable(initial.id) { mutableStateOf(BrewRating.fromStoredValue(initial.rating)) }
    var notes by rememberSaveable(initial.id) { mutableStateOf(initial.notes.orEmpty()) }
    var linkedCoffeeId by rememberSaveable(initial.id) { mutableStateOf<Long?>(null) }
    var confirmDelete by rememberSaveable(initial.id) { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val nameFocus = remember { FocusRequester() }
    val enabled = !state.isWorking
    val canSave = enabled && name.isNotBlank() &&
        (!isBagFeedback || !state.isNew || rating != null || notes.isNotBlank())
    fun hasEdits() = name != initial.coffeeName || roaster != initial.roaster.orEmpty() ||
        rating != BrewRating.fromStoredValue(initial.rating) || notes != initial.notes.orEmpty() || linkedCoffeeId != null

    var focusedNewName by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isCurrent) {
        if (!isCurrent || isBagFeedback) return@LaunchedEffect
        if (state.isNew && name.isEmpty() && !focusedNewName) {
            focusedNewName = true
            nameFocus.requestFocus()
        }
    }

    if (confirmDelete) {
        DestructiveActionDialog(
            titleRes = if (isBagFeedback) R.string.dialog_delete_coffee_feedback else R.string.dialog_delete_coffee_record,
            messageRes = R.string.msg_delete_coffee_record,
            confirmLabelRes = R.string.action_delete,
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
    }

    Column(
        modifier = modifier.widthIn(max = CoffeeEditorContentWidth).fillMaxSize().padding(horizontal = 16.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (feedbackHeader != null) {
                Text(feedbackHeader.first, style = MaterialTheme.typography.titleLarge)
                feedbackHeader.second?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            } else {
                val nameSuggestions = remember(bags, records) {
                    CoffeeInputSuggestionEngine.merge(
                        bags.map { it.name } + records.map { it.coffeeName },
                        emptyList(),
                    )
                }
                val roasterSuggestions = remember(bags, records) {
                    CoffeeInputSuggestionEngine.merge(
                        bags.mapNotNull { it.roaster } + records.mapNotNull { it.roaster },
                        emptyList(),
                    )
                }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column {
                        SuggestingTextField(
                            readFormValue = { name },
                            onValueChange = {
                                name = it
                                linkedCoffeeId = null
                            },
                            label = stringResource(R.string.label_name_required),
                            suggestions = nameSuggestions,
                            modifier = Modifier.focusRequester(nameFocus),
                            enabled = enabled,
                            suggestOnEmpty = false,
                            onNext = { focusManager.moveFocus(FocusDirection.Next) },
                        )
                        SuggestingTextField(
                            readFormValue = { roaster },
                            onValueChange = {
                                roaster = it
                                linkedCoffeeId = null
                            },
                            label = stringResource(R.string.label_roaster),
                            suggestions = roasterSuggestions,
                            enabled = enabled,
                            onNext = { focusManager.moveFocus(FocusDirection.Next) },
                        )
                    }
                }
                if (!state.isNew && linkedCoffeeId == null && roaster.isBlank()) {
                    val matchingBags = remember(bags, identities, name) {
                        val bagIdentityIds = bags.mapNotNull { it.coffeeId }.toSet()
                        identities
                            .filter { it.id in bagIdentityIds && it.name.equals(name.trim(), ignoreCase = true) }
                            .groupBy { it.roaster.orEmpty().trim().lowercase() }
                            .values.mapNotNull { it.singleOrNull() }
                    }
                    if (matchingBags.isNotEmpty()) {
                        LinkSavedCoffee(matchingBags, enabled) { coffee ->
                            focusManager.clearFocus()
                            keyboard?.hide()
                            name = coffee.name
                            roaster = coffee.roaster.orEmpty()
                            linkedCoffeeId = coffee.id
                        }
                    }
                }
            }
            if (onAddBag != null) {
                FilledTonalButton(
                    onClick = {
                        focusManager.clearFocus()
                        if (!hasEdits()) onAddBag()
                    },
                    enabled = enabled && !hasEdits(),
                ) {
                    Text(stringResource(R.string.prep_add_pack))
                }
            }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.label_rating),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (rating != null) {
                        TextButton(onClick = { rating = null }, enabled = enabled) {
                            Text(stringResource(R.string.action_clear))
                        }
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
                focusManager.clearFocus()
                keyboard?.hide()
                onSave(name, roaster, rating, notes, linkedCoffeeId)
            },
            enabled = canSave,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        ) {
            Text(stringResource(R.string.action_save_simple))
        }
    }
}

@Composable
private fun LinkSavedCoffee(
    coffees: List<CoffeeIdentityEntity>,
    enabled: Boolean,
    onSelect: (CoffeeIdentityEntity) -> Unit,
) {
    val onlyCoffee = coffees.singleOrNull()
    if (onlyCoffee != null) {
        TextButton(onClick = { onSelect(onlyCoffee) }, enabled = enabled) {
            Column {
                Text(stringResource(R.string.action_link_saved_coffee_bag))
                onlyCoffee.roaster?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, enabled = enabled) {
            Text(stringResource(R.string.action_link_saved_coffee_bag))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (coffee in coffees) {
                DropdownMenuItem(
                    text = { Text(coffee.roaster ?: coffee.name) },
                    onClick = {
                        expanded = false
                        onSelect(coffee)
                    },
                )
            }
        }
    }
}

@Composable
internal fun CoffeeCollectionLoadError(onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.msg_could_not_load_coffees),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        FilledTonalButton(onClick = onRetry) {
            Text(stringResource(R.string.action_retry_brewing_set))
        }
    }
}
