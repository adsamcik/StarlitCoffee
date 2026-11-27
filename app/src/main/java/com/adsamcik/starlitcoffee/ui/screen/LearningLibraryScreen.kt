package com.adsamcik.starlitcoffee.ui.screen

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.brewing.guides.ReviewedMethodGuide
import com.adsamcik.starlitcoffee.domain.brewing.BrewerProfileId
import com.adsamcik.starlitcoffee.domain.brewing.BuiltInP1RecipeDefinition
import com.adsamcik.starlitcoffee.domain.brewing.BuiltinBrewingCatalog
import com.adsamcik.starlitcoffee.ui.brewerprofile.P1BrewerProfileSetupOption

private val LearningContentMaxWidth = 720.dp
private val RecipeOuterCorner = 20.dp
private val RecipeInnerCorner = 6.dp

enum class LearningLibraryAvailability {
    AVAILABLE,
    UNAVAILABLE,
}

internal fun resolveLearningLibraryAvailability(
    hasProfiles: Boolean,
): LearningLibraryAvailability = when {
    hasProfiles -> LearningLibraryAvailability.AVAILABLE
    else -> LearningLibraryAvailability.UNAVAILABLE
}

internal data class LearningRecipeLabelParts(
    val title: String,
    val details: String?,
)

internal fun splitLearningRecipeLabel(label: String): LearningRecipeLabelParts {
    val separatorIndex = label.indexOf(RECIPE_LABEL_SEPARATOR)
    if (separatorIndex < 0) return LearningRecipeLabelParts(title = label, details = null)
    return LearningRecipeLabelParts(
        title = label.substring(0, separatorIndex).trim(),
        details = label.substring(separatorIndex + RECIPE_LABEL_SEPARATOR.length)
            .trim()
            .takeIf(String::isNotEmpty),
    )
}

private const val RECIPE_LABEL_SEPARATOR = " · "

internal data class LearningLibraryProfileOption(
    val profileId: BrewerProfileId,
    val displayName: String,
    val methodFamilyName: String,
    val guides: List<LearningLibraryGuideOption>,
)

internal sealed interface LearningLibraryGuideOption {
    val stableId: String

    data class ExactRecipe(
        val recipe: BuiltInP1RecipeDefinition,
    ) : LearningLibraryGuideOption {
        override val stableId: String = recipe.id.value
    }

    data class Standalone(
        override val stableId: String,
        @param:StringRes val labelRes: Int,
    ) : LearningLibraryGuideOption

    data class Reviewed(val guide: ReviewedMethodGuide) : LearningLibraryGuideOption {
        override val stableId: String = guide.id
    }
}

internal fun P1BrewerProfileSetupOption.toLearningLibraryProfile():
    LearningLibraryProfileOption = LearningLibraryProfileOption(
        profileId = profileId,
        displayName = displayName,
        methodFamilyName = methodFamilyName,
        guides = recipes.map { recipe -> LearningLibraryGuideOption.ExactRecipe(recipe) },
    )

internal fun groupLearningProfiles(profiles: List<LearningLibraryProfileOption>): Map<String, List<LearningLibraryProfileOption>> =
    profiles.filter { it.guides.isNotEmpty() }.groupBy { profile ->
        BuiltinBrewingCatalog.instance.findBrewerProfile(profile.profileId)?.familyId?.value ?: profile.profileId.value
    }

/**
 * Timer-free entry point for exact, illustrated brewing knowledge.
 *
 * The library deliberately exposes only brewer and recipe selection. Equipment
 * setup and live-session controls remain in their respective brewing flows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LearningLibraryScreen(
    profiles: List<LearningLibraryProfileOption>,
    availability: LearningLibraryAvailability,
    onOpenGuide: (LearningLibraryProfileOption, LearningLibraryGuideOption) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profileGroups = remember(profiles) { groupLearningProfiles(profiles) }
    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.screen_learning_title),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = LearningContentMaxWidth)
                    .fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = 14.dp, top = 4.dp, end = 14.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (availability != LearningLibraryAvailability.AVAILABLE || profileGroups.isEmpty()) {
                    item(key = "learning_availability") {
                        Text(
                            text = stringResource(R.string.msg_brew_guidance_unavailable),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 20.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    profileGroups.forEach { (group, groupedProfiles) ->
                        item(key = "method_$group") {
                            LearningMethodSectionHeader(profile = groupedProfiles.first())
                        }
                        items(
                            items = groupedProfiles,
                            key = { profile -> profile.profileId.value },
                        ) { profile ->
                            LearningProfileEntry(
                                profile = profile,
                                onOpenGuide = { guide -> onOpenGuide(profile, guide) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LearningMethodSectionHeader(profile: LearningLibraryProfileOption) {
    Text(
        text = localizedMethodFamilyName(profile.profileId, profile.methodFamilyName),
        modifier = Modifier.padding(start = 12.dp, top = 16.dp, end = 12.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LearningProfileEntry(
    profile: LearningLibraryProfileOption,
    onOpenGuide: (LearningLibraryGuideOption) -> Unit,
) {
    val name = localizedProfileName(profile.profileId, profile.displayName)
    val onlyGuide = profile.guides.singleOrNull()
    if (onlyGuide != null) {
        val label = learningRecipeLabel(onlyGuide)
        val supporting = listOfNotNull(label.title.takeUnless { it.equals(name, ignoreCase = true) }, label.details)
            .joinToString(RECIPE_LABEL_SEPARATOR).takeIf(String::isNotEmpty)
        LearningGuideRow(
            title = name,
            supporting = supporting,
            index = 0,
            count = 1,
            leading = { LearningBrewerMark(profile.profileId) },
            onClick = { onOpenGuide(onlyGuide) },
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LearningBrewerMark(profile.profileId)
            Text(
                text = name,
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            profile.guides.forEachIndexed { index, guide ->
                val label = learningRecipeLabel(guide)
                LearningGuideRow(
                    title = label.title,
                    supporting = label.details,
                    index = index,
                    count = profile.guides.size,
                    onClick = { onOpenGuide(guide) },
                )
            }
        }
    }
}

@Composable
private fun LearningBrewerMark(profileId: BrewerProfileId) {
    Surface(
        modifier = Modifier.size(42.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            BrewerProfileIcon(profileId, Modifier.size(30.dp))
        }
    }
}

@Composable
private fun learningRecipeLabel(guide: LearningLibraryGuideOption): LearningRecipeLabelParts = when (guide) {
    is LearningLibraryGuideOption.ExactRecipe -> splitLearningRecipeLabel(exactRecipeName(guide.recipe.id))
    is LearningLibraryGuideOption.Standalone -> splitLearningRecipeLabel(stringResource(guide.labelRes))
    is LearningLibraryGuideOption.Reviewed -> reviewedLearningRecipeLabel(guide.guide)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LearningGuideRow(
    title: String,
    supporting: String?,
    index: Int,
    count: Int,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val top = if (index == 0) RecipeOuterCorner else RecipeInnerCorner
    val bottom = if (index == count - 1) RecipeOuterCorner else RecipeInnerCorner
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.shapes(shape = RoundedCornerShape(
            topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom,
        )),
        modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp).semantics { role = Role.Button },
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        leadingContent = leading,
        supportingContent = supporting?.let { text -> { Text(text) } },
        trailingContent = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(20.dp))
        },
    ) {
        Text(title, fontWeight = FontWeight.SemiBold)
    }
}
