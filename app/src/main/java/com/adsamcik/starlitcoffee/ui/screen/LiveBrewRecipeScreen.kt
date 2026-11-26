package com.adsamcik.starlitcoffee.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.ui.brewing.BrewReaderContent
import com.adsamcik.starlitcoffee.ui.brewing.BrewStepContent

private val RecipeMaxWidth = 720.dp

/** An untimed reference document shown in place of the live controls. */
@Composable
internal fun LiveBrewRecipeScreen(
    recipe: BrewReaderContent,
    initialIndex: Int,
    clockRunning: Boolean,
    onReturnToBrew: () -> Unit,
) {
    val steps = remember(recipe) { recipe.readableSteps }
    val common = remember(recipe) { recipe.commonContent.filter { it.isReadable } }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val title = stringResource(R.string.action_brew_recipe)
    Scaffold(
        modifier = Modifier.fillMaxSize().semantics { paneTitle = title },
        topBar = {
            Surface {
                Box(Modifier.fillMaxWidth().windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ), contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = RecipeMaxWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(title, style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                        if (clockRunning) {
                            Text(stringResource(R.string.msg_brew_clock_keeps_running),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface {
                Box(Modifier.fillMaxWidth().windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                ), contentAlignment = Alignment.Center) {
                    FilledTonalButton(
                        onClick = onReturnToBrew,
                        modifier = Modifier.widthIn(max = RecipeMaxWidth).fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_return_to_live_brew))
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = RecipeMaxWidth).fillMaxSize(),
                state = state,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                recipe.overview?.let { overview ->
                    item(key = "overview") { BrewRecipeOverview(overview) }
                }
                items(common, key = { "common:${it.id.value}" }) { step -> LiveRecipeStep(step) }
                itemsIndexed(steps, key = { _, step -> "step:${step.id.value}" }) { index, step ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (steps.size > 1) Text(stringResource(R.string.format_scan_stage_step, index + 1, steps.size),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LiveRecipeStep(step)
                        if (index < steps.lastIndex) {
                            HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveRecipeStep(step: BrewStepContent) {
    var expanded by rememberSaveable(step.id.value) { mutableStateOf(false) }
    GuideStepCanvas(step, expanded, { expanded = it }, instructionFirst = true, compactSupportingReferences = true)
}
