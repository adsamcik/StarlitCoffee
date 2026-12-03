package com.adsamcik.starlitcoffee.ui.screen

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.brewing.guides.ReviewedMethodGuide
import java.text.NumberFormat
import java.util.Locale

/** Short titles for the library. The reviewed source record also serves the recipe detail and brew snapshot. */
private val reviewedLearningTitleResources = mapOf(
    "reviewed_aeropress_v1" to R.string.learn_recipe_wendelboe,
    "reviewed_automatic_drip_v1" to R.string.learn_recipe_counter_culture_batch,
    "chemex_30_480" to R.string.learn_recipe_chemex_everyday,
    "reviewed_clever_v1" to R.string.learn_recipe_crema_water_first,
    "reviewed_cold_brew_v1" to R.string.learn_recipe_cold_brew_concentrate,
    "reviewed_espresso_v1" to R.string.learn_recipe_bambino_plus,
    "reviewed_french_press_v1" to R.string.learn_recipe_french_press_classic,
    "reviewed_hario_switch_v1" to R.string.learn_recipe_switch_steep_release,
    "reviewed_kalita_wave_v1" to R.string.learn_recipe_ozone_single_cup,
    "reviewed_melitta_v1" to R.string.learn_recipe_melitta,
    "reviewed_moka_pot_v1" to R.string.learn_recipe_moka_cold_fill,
    "reviewed_percolator_v1" to R.string.learn_recipe_presto_four_mark,
    "reviewed_phin_v1" to R.string.learn_recipe_gravity_phin,
    "reviewed_pulsar_v1" to R.string.learn_recipe_gagne_bloom,
    "reviewed_siphon_v1" to R.string.learn_recipe_hario_technica,
    "reviewed_turkish_v1" to R.string.learn_recipe_cold_start_single_rise,
    "reviewed_v60_v1" to R.string.learn_recipe_hario_uk_one_cup,
)

@StringRes
internal fun reviewedLearningTitleRes(id: String): Int? = reviewedLearningTitleResources[id]

@Composable
internal fun reviewedLearningRecipeLabel(guide: ReviewedMethodGuide): LearningRecipeLabelParts {
    val title = reviewedLearningTitleRes(guide.id)?.let { stringResource(it) } ?: guide.methodName
    val locale = LocalLocale.current.platformLocale
    val number = remember(locale) { NumberFormat.getNumberInstance(locale) }
    val dose = guide.doseG?.let { learningAmount(number.format(it), R.string.unit_grams) }
        ?: guide.doseTbsp?.let { learningAmount(number.format(it), R.string.unit_learn_tablespoons) }
    val waterOrYield = guide.waterG?.let { learningAmount(number.format(it), R.string.unit_grams) }
        ?: guide.waterMl?.let { learningAmount(number.format(it), R.string.unit_ml) }
        ?: guide.yieldG?.let {
            stringResource(R.string.format_learn_recipe_yield, learningAmount(number.format(it), R.string.unit_grams))
        }
        ?: guide.reservoirFillMark?.let { stringResource(R.string.format_learn_recipe_fill_mark, number.format(it)) }
    val amounts = listOfNotNull(dose, waterOrYield).joinToString(" / ").takeIf(String::isNotEmpty)
    val language = reviewedLearningLanguageLabel(locale)?.let { stringResource(it) }
    return LearningRecipeLabelParts(
        title = title,
        details = listOfNotNull(amounts, language).joinToString(" · ").takeIf(String::isNotEmpty),
    )
}

@StringRes
internal fun reviewedLearningLanguageLabel(locale: Locale): Int? =
    R.string.label_reviewed_guide_english.takeUnless { locale.language == Locale.ENGLISH.language }

@Composable
private fun learningAmount(value: String, @StringRes unit: Int): String =
    stringResource(R.string.format_brewer_profile_mass, value, stringResource(unit))
