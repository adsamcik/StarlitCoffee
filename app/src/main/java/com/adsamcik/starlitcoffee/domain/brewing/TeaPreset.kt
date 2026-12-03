package com.adsamcik.starlitcoffee.domain.brewing

/** Starting points for one mug, based on tea.ca/learn/how-to-brew/ and tea.co.uk/make-a-perfect-brew/1000. */
internal enum class TeaPreset(val temperatureC: Int, val steepSeconds: Int) {
    BLACK(95, 240),
    GREEN(80, 120),
    WHITE(80, 180),
    OOLONG(80, 180),
    // Generic herbal preparation: https://www.bfr.bund.de/en/press-release/boiling-water-a-must-for-herbal-teas/
    HERBAL(100, 300),
    ;

    val sessionLabel get() = "TEA_$name"

    companion object {
        const val METHOD_FAMILY_ID = "tea"
        const val WATER_ML = 250
        const val MIN_STEEP_SECONDS = 30
        const val MAX_STEEP_SECONDS = 15 * 60
        const val STEEP_STEP_SECONDS = 30

        fun forSessionLabel(label: String?): TeaPreset? = entries.firstOrNull { it.sessionLabel == label }
    }
}
