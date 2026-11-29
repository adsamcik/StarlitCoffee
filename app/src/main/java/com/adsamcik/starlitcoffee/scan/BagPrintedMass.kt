package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.util.WeightParser
import kotlin.math.abs

/** Reads complete printed mass expressions on a label, preserving a printed unit. */
internal object BagPrintedMass {
    data class Reading(val value: String, val grams: Float, val metric: Boolean)

    private val mass = Regex(
        """(?<![\p{L}\d.,])\d+(?:[.,]\d+)?\s*(?:kilograms?|kg|grams?|g|pounds?|lbs?|ounces?|oz)(?:(?![\p{L}\d])|(?=[eE]\s*$))""",
        RegexOption.IGNORE_CASE,
    )
    private val delimiter = Regex("""[\s./()·|]*""")
    private val ending = Regex("""[\s.)]*[℮eE]?[\s.)]*""")
    private val metric = Regex("""(?i)(?:kg|kilograms?|g|grams?)$""")

    fun read(text: String): List<Reading> {
        val source = text.trim()
        val matches = mass.findAll(source).toList()
        if (matches.size !in 1..2 || !source.take(matches.first().range.first).matches(delimiter) ||
            !source.drop(matches.last().range.last + 1).matches(ending)
        ) return emptyList()
        if (matches.size == 2 && !source.substring(matches[0].range.last + 1, matches[1].range.first).matches(delimiter)) {
            return emptyList()
        }
        val readings = matches.map { match ->
            val token = match.value
            val grams = WeightParser.parseToGrams(token)?.takeIf { it.isFinite() && it > 0f } ?: return emptyList()
            Reading(token, grams, metric.containsMatchIn(token))
        }
        if (readings.size == 2) {
            val (first, second) = readings
            if (first.metric == second.metric || !equivalent(first, second)) return emptyList()
        }
        return readings
    }

    /** Accept the first token only after the whole remainder parses as a mass expression. */
    fun afterCaption(text: String, isCaption: (String) -> Boolean): List<Reading> {
        val first = mass.find(text) ?: return emptyList()
        val heading = text.take(first.range.first).trim().trimEnd(':', '：', '.', '–', '—', '-').trim()
        return if (heading.isNotEmpty() && isCaption(heading)) read(text.drop(first.range.first)) else emptyList()
    }

    fun equivalent(first: Reading, second: Reading): Boolean =
        if (first.metric == second.metric) first.grams == second.grams
        // Different systems on a label are commonly rounded to printed precision.
        else abs(first.grams - second.grams) <= maxOf(0.5f, maxOf(first.grams, second.grams) * 0.015f)
}
