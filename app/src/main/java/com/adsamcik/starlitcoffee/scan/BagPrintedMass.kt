package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.WeightParser
import kotlin.math.abs

/** Reads complete printed mass expressions on a label, preserving a printed unit. */
internal object BagPrintedMass {
    data class Reading(val value: String, val grams: Float, val metric: Boolean)

    private val mass = Regex(
        """(?<![\p{L}\d.,])(\d+(?:[.,]\d+)?)\s*(kilograms?|kg|grams?|g|pounds?|lbs?|ounces?|oz|0z)(?:(?![\p{L}\d])|(?=[eE]\s*$))""",
        RegexOption.IGNORE_CASE,
    )
    private val delimiter = Regex("""[\s./()·|]*""")
    private val ending = Regex("""[\s.)]*[℮eE]?[\s.)]*""")
    private val metric = Regex("""(?i)(?:kg|kilograms?|g|grams?)$""")
    private val mistakenBar = Regex("""(?i)(?<=g)[il](?=\d)""")
    private val mistakenGrams = Regex("""(\d+(?:[.,]\d+)?)\s+9$""")
    private val netCaptions = setOf(
        "net weight", "net wt", "net contents", "net content", "cista hmotnost",
        "poids net", "peso neto", "peso liquido", "nettogewicht", "masa netto",
    )
    private val doseHeadings = setOf(
        "dose", "coffee dose", "serving size", "per serving", "brew ratio", "brew recipe",
        "brewing guide", "brewing suggestion", "water", "davka", "porce", "na porci",
    )

    fun isNetCaption(text: String): Boolean = CoffeeMetadataNormalizer.normalizeSearch(text) in netCaptions

    fun startsWithNetCaption(text: String): Boolean {
        val label = CoffeeMetadataNormalizer.normalizeSearch(text)
        return netCaptions.any { label == it || label.startsWith("$it ") }
    }

    fun isDoseCaption(text: String): Boolean {
        val label = CoffeeMetadataNormalizer.normalizeSearch(text)
        return doseHeadings.any { label == it || label.startsWith("$it ") }
    }

    fun read(text: String): List<Reading> {
        val trimmed = text.trim()
        val source = trimmed.replace(mistakenBar, "|")
        val matches = mass.findAll(source).toList()
        if (source != trimmed && matches.size != 2 || !coversMassExpression(source, matches)) return emptyList()
        val misreadOunce = matches.any { it.hasMisreadOunce() }
        if (misreadOunce && matches.size != 2) return emptyList()
        val readings = matches.map { readToken(it) ?: return emptyList() }
        if (readings.size == 2) {
            val (first, second) = readings
            if (first.metric == second.metric || !equivalent(first, second)) return emptyList()
        }
        // The metric value is printed as-is. The uncertain ounce glyph can
        // corroborate it but is never itself returned as a weight.
        return if (misreadOunce) readings.filter { it.metric } else readings
    }

    private fun coversMassExpression(source: String, matches: List<MatchResult>): Boolean {
        if (matches.size !in 1..2) return false
        val first = matches.first().range
        val last = matches.last().range
        if (!source.take(first.first).matches(delimiter) || !source.drop(last.last + 1).matches(ending)) return false
        return matches.size == 1 || source.substring(first.last + 1, last.first).matches(delimiter)
    }

    private fun readToken(match: MatchResult): Reading? {
        val token = match.value
        val normalized = if (match.hasMisreadOunce()) match.groupValues[1] + " oz" else token
        val grams = WeightParser.parseToGrams(normalized)?.takeIf { it.isFinite() && it > 0f } ?: return null
        return Reading(token, grams, metric.containsMatchIn(token))
    }

    private fun MatchResult.hasMisreadOunce(): Boolean = groupValues[2].equals("0z", ignoreCase = true)

    /** Accept the first token only after the whole remainder parses as a mass expression. */
    fun afterCaption(text: String, isCaption: (String) -> Boolean): List<Reading> {
        val first = mass.find(text.replace(mistakenBar, "|")) ?: return emptyList()
        val heading = text.take(first.range.first).trim().trimEnd(':', '：', '.', '–', '—', '-').trim()
        return if (heading.isNotEmpty() && isCaption(heading)) read(text.drop(first.range.first)) else emptyList()
    }

    fun afterNetCaption(text: String): List<Reading> {
        val direct = afterCaption(text, ::isNetCaption)
        if (direct.isNotEmpty() || mass.findAll(text.replace(mistakenBar, "|")).count() != 2) return direct
        // The weights must independently agree before an OCR-confused
        // short label is treated as a net caption.
        return afterCaption(text) { CoffeeMetadataNormalizer.normalizeSearch(it) == "net wi" }
    }

    /** This quantity is only a cross-photo clue. Another photo must print grams. */
    fun uncertainGramsAfterNetCaption(text: String): Float? {
        val source = text.trim()
        val match = mistakenGrams.find(source) ?: return null
        if (!isNetCaption(source.take(match.range.first))) return null
        return WeightParser.parseToGrams(match.groupValues[1] + " g")
    }

    fun equivalent(first: Reading, second: Reading): Boolean =
        if (first.metric == second.metric) first.grams == second.grams
        // Different systems on a label are commonly rounded to printed precision.
        else abs(first.grams - second.grams) <= maxOf(0.5f, maxOf(first.grams, second.grams) * 0.015f)
}
