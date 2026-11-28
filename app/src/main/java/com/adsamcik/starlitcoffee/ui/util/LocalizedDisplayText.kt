package com.adsamcik.starlitcoffee.ui.util

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.model.BrewMethod
import com.adsamcik.starlitcoffee.data.model.FilterType
import com.adsamcik.starlitcoffee.domain.brewing.TeaPreset

@Composable
fun BrewMethod.localizedDisplayName(): String =
    stringArrayResource(R.array.brew_method_names)[ordinal]

/** Resolve legacy enum labels at presentation time; preserve recipe-authored and unknown labels. */
@Composable
fun localizedBrewMethodLabel(rawLabel: String): String = when (val tea = TeaPreset.forSessionLabel(rawLabel)) {
    null -> BrewMethod.entries.firstOrNull { it.name == rawLabel }?.localizedDisplayName() ?: rawLabel
    else -> stringResource(tea.labelResource())
}

/** OS notifications resolve the same stored enum labels without requiring a Compose host. */
internal fun Context.localizedBrewMethodLabel(rawLabel: String): String =
    TeaPreset.forSessionLabel(rawLabel)?.let { getString(it.labelResource()) }
        ?: BrewMethod.entries.firstOrNull { it.name == rawLabel }
        ?.let { resources.getStringArray(R.array.brew_method_names)[it.ordinal] } ?: rawLabel

@StringRes
internal fun TeaPreset.labelResource(): Int = when (this) {
    TeaPreset.BLACK -> R.string.tea_type_black
    TeaPreset.GREEN -> R.string.tea_type_green
    TeaPreset.WHITE -> R.string.tea_type_white
    TeaPreset.OOLONG -> R.string.tea_type_oolong
    TeaPreset.HERBAL -> R.string.tea_type_herbal
}

@Composable
fun FilterType.localizedDisplayName(): String =
    stringArrayResource(R.array.filter_type_names)[ordinal]

@Composable
fun FilterType.localizedCupProfile(): String =
    stringArrayResource(R.array.filter_cup_profiles)[ordinal]
