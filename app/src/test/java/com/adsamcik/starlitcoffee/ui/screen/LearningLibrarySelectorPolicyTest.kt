package com.adsamcik.starlitcoffee.ui.screen

import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.domain.brewing.BrewerProfileId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class LearningLibrarySelectorPolicyTest {
    @Test
    fun `packaged brewers use the accepted recognition family`() {
        val expected = mapOf(
            "v60_02" to R.drawable.equipment_v60,
            "v60_unspecified" to R.drawable.equipment_v60,
            "manual_wave_185" to R.drawable.equipment_kalita_wave,
            "manual_wedge_generic" to R.drawable.equipment_wedge,
            "manual_thick_paper_carafe" to R.drawable.equipment_chemex,
            "manual_conical_generic" to R.drawable.equipment_v60,
            "clever_style" to R.drawable.equipment_clever,
            "hario_switch" to R.drawable.equipment_hario_switch,
            "cezve_generic" to R.drawable.equipment_turkish,
            "automatic_batch_generic" to R.drawable.equipment_automatic_drip,
            "automatic_single_cup_generic" to R.drawable.vessel_icon_mug,
            "vietnamese_phin" to R.drawable.equipment_phin,
            "pulsar_standard" to R.drawable.equipment_pulsar,
        )

        expected.forEach { (profileId, drawable) ->
            assertEquals(drawable, brewerProfileIconDrawable(BrewerProfileId(profileId)))
        }
        assertEquals(R.drawable.vessel_icon_mug, brewerProfileIconDrawable(BrewerProfileId("unknown_brewer")))
        org.junit.Assert.assertNotEquals(
            brewerProfileIconDrawable(BrewerProfileId("clever_style")),
            brewerProfileIconDrawable(BrewerProfileId("hario_switch")),
        )
    }

    @Test
    fun `library groups available brewers by method without creating empty sections`() {
        fun profile(id: String) = LearningLibraryProfileOption(
            profileId = BrewerProfileId(id),
            displayName = id,
            methodFamilyName = "Fixture",
            guides = listOf(LearningLibraryGuideOption.Standalone(id, R.string.screen_learning_title)),
        )
        val wave = profile("manual_wave_185")
        val v60 = profile("v60_02")
        val switch = profile("hario_switch")
        val empty = profile("pulsar_standard").copy(guides = emptyList())
        assertEquals(listOf(listOf(wave, v60), listOf(switch)), groupLearningProfiles(listOf(wave, switch, empty, v60)).values.toList())
    }

    @Test
    fun `recipe label separates name from quantities for scanning`() {
        assertEquals(
            LearningRecipeLabelParts(
                title = "Tetsu Kasuya 4:6",
                details = "20 g / 300 g",
            ),
            splitLearningRecipeLabel("Tetsu Kasuya 4:6 · 20 g / 300 g"),
        )
    }

    @Test
    fun `recipe label without metadata remains intact`() {
        assertEquals(
            LearningRecipeLabelParts(title = "Custom recipe", details = null),
            splitLearningRecipeLabel("Custom recipe"),
        )
    }

    @Test
    fun `reviewed recipe identifies its language only in non-English app locales`() {
        assertEquals(R.string.label_reviewed_guide_english, reviewedLearningLanguageLabel(Locale.forLanguageTag("cs-CZ")))
        assertEquals(null, reviewedLearningLanguageLabel(Locale.UK))
    }
}
