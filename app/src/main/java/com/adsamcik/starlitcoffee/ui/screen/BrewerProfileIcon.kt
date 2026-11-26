package com.adsamcik.starlitcoffee.ui.screen

import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.domain.brewing.BrewerProfileId
import com.adsamcik.starlitcoffee.ui.component.EquipmentVisual

/**
 * Recognition uses the same tintable family as the calculator. Instruction
 * scenes remain separately reviewed assets; an unknown profile gets a neutral cup.
 */
@DrawableRes
internal fun brewerProfileIconDrawable(profileId: BrewerProfileId): Int =
    EquipmentVisual.profile(profileId.value)?.resource ?: R.drawable.vessel_icon_mug

@Composable
internal fun BrewerProfileIcon(
    profileId: BrewerProfileId,
    modifier: Modifier = Modifier,
) {
    Icon(
        painter = painterResource(brewerProfileIconDrawable(profileId)),
        contentDescription = null,
        modifier = modifier,
    )
}
