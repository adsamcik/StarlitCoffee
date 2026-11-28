package com.adsamcik.starlitcoffee.test.corpus

import com.adsamcik.starlitcoffee.util.WeightParser
import java.text.Normalizer
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.abs

/** Whether a field participates in the Q0 best-case hard gate or is report-only. */
enum class GatePolicy { GATE, REPORT_ONLY }

/** Result of comparing one extracted value against ground truth. */
enum class MatchLevel { EXACT, PARTIAL, NONE }

/** Compares an extracted value against the ground-truth value for one field. */
fun interface FieldComparator {
    fun compare(expected: String, actual: String): MatchLevel
}

/**
 * Single source of truth tying together, per field:
 *  - [metadataKey]   the LLM-side key used in corpus sidecars (`process`)
 *  - [appFieldName]  the app-internal candidate field name (`processType`)
 *  - [gatePolicy]    whether it is part of the Q0 must-pass gate
 *  - [comparator]    how an extracted value is matched to ground truth
 *
 * The split between [metadataKey] and [appFieldName] is the bug the critique
 * flagged: the corpus says `process`, the extractor emits `processType`. All
 * scoring, reporting, and gating MUST route through this mapping so a value is
 * never miscounted as missing/hallucinated due to a naming mismatch.
 */
data class FieldSpec(
    val metadataKey: String,
    val appFieldName: String,
    val gatePolicy: GatePolicy,
    val comparator: FieldComparator,
)

/**
 * The 14-field contract. [metadataKey] -> [appFieldName] mirrors
 * `MindlayerLlmInferenceProvider.fieldMapping`; a JVM unit test
 * (`FieldSpecTest`) asserts the two never drift apart.
 *
 * Gate selection (Q0 best case): the prominent, unambiguous identity fields a
 * studio-perfect label must always yield — name, roaster, origin, process,
 * roastLevel, weight. The remaining fields stay report-only because they carry
 * formatting/translation/ordering variance (altitude ranges, tasting-note
 * order, free-text producer names) that would make a 100% gate flaky without
 * adding much signal. Tune the gate by flipping [GatePolicy] here — this table
 * is the contract.
 */
object CorpusFields {

    val ALL: List<FieldSpec> = listOf(
        FieldSpec("name", "name", GatePolicy.GATE, FieldComparators.Text),
        FieldSpec("roaster", "roaster", GatePolicy.GATE, FieldComparators.Text),
        FieldSpec("origin", "origin", GatePolicy.GATE, FieldComparators.Origin),
        FieldSpec("region", "region", GatePolicy.REPORT_ONLY, FieldComparators.Text),
        FieldSpec("farm", "farm", GatePolicy.REPORT_ONLY, FieldComparators.Text),
        FieldSpec("variety", "variety", GatePolicy.REPORT_ONLY, FieldComparators.TokenSet),
        FieldSpec("process", "processType", GatePolicy.GATE, FieldComparators.Process),
        FieldSpec("roastLevel", "roastLevel", GatePolicy.GATE, FieldComparators.RoastLevel),
        FieldSpec("tastingNotes", "tastingNotes", GatePolicy.REPORT_ONLY, FieldComparators.NoteSet),
        FieldSpec("altitude", "altitude", GatePolicy.REPORT_ONLY, FieldComparators.NumericRange),
        FieldSpec("weight", "weight", GatePolicy.GATE, FieldComparators.Weight),
        FieldSpec("roastDate", "roastDate", GatePolicy.REPORT_ONLY, FieldComparators.IsoDate),
        FieldSpec("expiryDate", "expiryDate", GatePolicy.REPORT_ONLY, FieldComparators.IsoDate),
        FieldSpec("isDecaf", "isDecaf", GatePolicy.REPORT_ONLY, FieldComparators.Bool),
    )

    val byMetadataKey: Map<String, FieldSpec> = ALL.associateBy { it.metadataKey }
    val byAppFieldName: Map<String, FieldSpec> = ALL.associateBy { it.appFieldName }
    val metadataKeys: List<String> = ALL.map { it.metadataKey }
    val appFieldNames: List<String> = ALL.map { it.appFieldName }
    val gateFields: List<FieldSpec> = ALL.filter { it.gatePolicy == GatePolicy.GATE }
}

/**
 * Field-type-specific comparators. Deliberately NOT one global `contains`
 * rule — `"Colombia Decaf".contains("Colombia")` and `"not decaf"
 * .contains("decaf")` would silently pass wrong values and hollow out the
 * gate. Each comparator canonicalizes for its field type, then compares.
 */
object FieldComparators {

    private val latinAccents = Regex("(\\p{sc=Latin})\\p{Mn}+")
    private val quotationMarks = Regex("[\\u2018\\u2019\\u201c\\u201d]")
    private val wordSeparators = Regex("[^\\p{L}\\p{M}\\p{N}/+&.\\-]+")
    private val roastSeparators = Regex("[\\s\\p{Zs}\\p{Pd}]+")

    /** Fold Latin accents for aliases and preserve letters and marks in other scripts. */
    fun normalize(value: String): String =
        normalizeText(Normalizer.normalize(value, Normalizer.Form.NFD).replace(latinAccents, "$1"))

    private fun normalizeText(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFC)
            .lowercase(Locale.ROOT)
            .replace(quotationMarks, "")
            .replace(wordSeparators, " ")
            .trim()

    private fun tokens(value: String): Set<String> =
        splitTokens(normalize(value))

    private fun splitTokens(value: String): Set<String> =
        value.split(Regex("[\\s,/&]+")).filter { it.isNotBlank() }.toSet()

    /** Free text preserves the printed spelling for an exact name or place match. */
    val Text = FieldComparator { expected, actual ->
        val e = normalizeText(expected)
        val a = normalizeText(actual)
        when {
            e.isEmpty() || a.isEmpty() -> MatchLevel.NONE
            e == a -> MatchLevel.EXACT
            normalize(expected) == normalize(actual) -> MatchLevel.PARTIAL
            wholeTokenSubset(e, a) -> MatchLevel.PARTIAL
            else -> MatchLevel.NONE
        }
    }

    private fun wholeTokenSubset(expected: String, actual: String): Boolean {
        val e = splitTokens(expected)
        val a = splitTokens(actual)
        return e.isNotEmpty() && a.isNotEmpty() && (e.containsAll(a) || a.containsAll(e))
    }

    /** Comma/slash separated multi-value sets (variety). */
    val TokenSet = FieldComparator { expected, actual ->
        val e = tokens(expected)
        val a = tokens(actual)
        when {
            e.isEmpty() || a.isEmpty() -> MatchLevel.NONE
            e == a -> MatchLevel.EXACT
            else -> {
                val intersection = e.intersect(a).size.toDouble()
                val union = e.union(a).size.toDouble()
                if (union > 0 && intersection / union >= JACCARD_PARTIAL) MatchLevel.PARTIAL
                else MatchLevel.NONE
            }
        }
    }

    /**
     * Tasting notes as a set of comma-separated PHRASES (not word tokens).
     *
     * Exact requires all and only the expected normalized phrases. A narrower
     * phrase such as "chocolate" for "dark chocolate" can contribute partial
     * credit through whole-token overlap.
     */
    val NoteSet = FieldComparator { expected, actual ->
        val e = phrases(expected)
        val a = phrases(actual)
        when {
            e.isEmpty() || a.isEmpty() -> MatchLevel.NONE
            e == a -> MatchLevel.EXACT
            e.count { gt -> a.any { act -> phrasesMatch(gt, act) } }.toDouble() / e.size >= NOTE_RECALL_PARTIAL ->
                MatchLevel.PARTIAL
            else -> MatchLevel.NONE
        }
    }

    private fun aliasComparator(canonical: Map<String, String>) = FieldComparator { expected, actual ->
        fun canon(v: String): String = canonical[normalize(v)] ?: normalize(v)
        when {
            normalize(actual).isEmpty() -> MatchLevel.NONE
            canon(expected) == canon(actual) -> MatchLevel.EXACT
            canon(expected).isNotEmpty() && canon(actual).contains(canon(expected)) -> MatchLevel.PARTIAL
            else -> MatchLevel.NONE
        }
    }

    /** Country names with the corpus's de/cs/it/fr label translations. */
    val Origin = aliasComparator(
        buildAlias("ethiopia", "aethiopien", "etiopie", "etiopia", "ethiopie") +
            buildAlias("colombia", "kolumbien", "kolumbie", "colombie") +
            buildAlias("brazil", "brasilien", "brazilie", "brasile", "bresil") +
            buildAlias("kenya", "kenia", "kena") +
            buildAlias("rwanda", "ruanda") +
            buildAlias("guatemala") +
            buildAlias("peru", "perou"),
    )

    /** Process methods with multilingual label variants. */
    val Process = aliasComparator(
        buildAlias("washed", "lave", "gewaschen", "promyte", "lavato", "lavata") +
            buildAlias("natural", "naturale", "naturel", "naturlich", "prirodni", "naturally") +
            buildAlias("anaerobic natural", "natural anaerobic", "nature anaerobique") +
            buildAlias("honey", "miel", "miele") +
            buildAlias("sugarcane ea decaf", "ethyl acetate decaf", "ea decaf"),
    )

    private val roastAliases =
        buildAlias("filter", "filtre", "filtr", "filterrostung", "filter-roast") +
            buildAlias("light", "hell", "legere", "svetla", "leggera", "light-roast") +
            buildAlias("espresso", "espresso-roast") +
            buildAlias("omni", "omniroast", "omni-roast")

    /** Compare complete intensity or brew-style labels, allowing dash and space variants. */
    val RoastLevel = FieldComparator { expected, actual ->
        val e = canonicalRoast(expected)
        val a = canonicalRoast(actual)
        if (e.isNotEmpty() && e == a) MatchLevel.EXACT else MatchLevel.NONE
    }

    private fun canonicalRoast(value: String): String {
        val key = normalize(value.replace(roastSeparators, " ")).replace(' ', '-')
        return roastAliases[key] ?: key
    }

    /** Altitude ranges: compare the set of numbers (ignores "m"/"masl"/dash style). */
    val NumericRange = FieldComparator { expected, actual ->
        val e = numbers(expected)
        val a = numbers(actual)
        when {
            e.isEmpty() || a.isEmpty() -> MatchLevel.NONE
            e == a -> MatchLevel.EXACT
            e.intersect(a).isNotEmpty() -> MatchLevel.PARTIAL
            else -> MatchLevel.NONE
        }
    }

    /** Compare complete mass declarations through the same unit parser used by bag review. */
    val Weight = FieldComparator { expected, actual ->
        val e = declaredWeights(expected)
        val a = declaredWeights(actual)
        if (e != null && a != null && e.any { gt -> a.any { sameMass(gt, it) } }) {
            MatchLevel.EXACT
        } else {
            MatchLevel.NONE
        }
    }

    private val cyrillicGram = Regex("(?i)г$")
    private val imperialWeightUnit = Regex("(?i)(?:lbs?|pounds?|oz|ounces?)$")

    private fun declaredWeights(value: String): List<Float>? {
        val declarations = value.split('/').map { it.trim().replace(cyrillicGram, "g") }
        val weights = declarations.map { declaration ->
            WeightParser.parseToGrams(declaration)?.takeIf { it.isFinite() && it > 0f } ?: return null
        }
        if (weights.size == 1) return weights
        if (weights.size != 2) return null
        val (first, second) = weights
        val roundedMetricAndImperial = declarations.count { imperialWeightUnit.containsMatchIn(it) } == 1 &&
            abs(first - second) <= DUAL_UNIT_ROUNDING_GRAMS
        return weights.takeIf { sameMass(first, second) || roundedMetricAndImperial }
    }

    private fun sameMass(first: Float, second: Float): Boolean =
        abs(first - second) <= maxOf(Math.ulp(first), Math.ulp(second))

    /** Compare ordered calendar dates and keep ambiguous or less precise dates out of exact scores. */
    val IsoDate = FieldComparator { expected, actual ->
        val e = dateReading(expected)
        val a = dateReading(actual)
        when {
            e == null || a == null -> MatchLevel.NONE
            e.month != null && e.month == a.month -> MatchLevel.EXACT
            e.days.size == 1 && e.days == a.days && e.hasFullYear && a.hasFullYear -> MatchLevel.EXACT
            e.days.any { it in a.days } -> MatchLevel.PARTIAL
            e.month != null && a.days.any { YearMonth.from(it) == e.month } -> MatchLevel.PARTIAL
            a.month != null && e.days.any { YearMonth.from(it) == a.month } -> MatchLevel.PARTIAL
            else -> MatchLevel.NONE
        }
    }

    private data class DateReading(
        val days: Set<LocalDate> = emptySet(),
        val hasFullYear: Boolean = true,
        val month: YearMonth? = null,
    )

    private val fullDateFormats = listOf(
        "uuuu-M-d", "d.M.uuuu", "d-M-uuuu", "d/M/uuuu", "M/d/uuuu", "d MMMM uuuu", "MMMM d, uuuu", "ddMMuuuu",
    ).map(::strictDateFormat)
    private val shortYearDateFormats = listOf("d.M.uu", "d-M-uu", "d/M/uu", "M/d/uu").map(::strictDateFormat)
    private val monthFormats = listOf("uuuu-M", "MMMM uuuu").map(::strictDateFormat)

    private fun strictDateFormat(pattern: String): DateTimeFormatter =
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern)
            .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)

    private fun dateReading(value: String): DateReading? {
        val text = value.trim()
        val fullDates = fullDateFormats.mapNotNull { parseDatePart { LocalDate.parse(text, it) } }.toSet()
        if (fullDates.isNotEmpty()) return DateReading(days = fullDates)
        val shortDates = shortYearDateFormats.mapNotNull { parseDatePart { LocalDate.parse(text, it) } }.toSet()
        if (shortDates.isNotEmpty()) return DateReading(days = shortDates, hasFullYear = false)
        return monthFormats.firstNotNullOfOrNull { format ->
            parseDatePart { YearMonth.parse(text, format) }?.let { DateReading(month = it) }
        }
    }

    private inline fun <T> parseDatePart(parse: () -> T): T? = try {
        parse()
    } catch (_: DateTimeParseException) {
        null
    }

    /** Boolean isDecaf. */
    val Bool = FieldComparator { expected, actual ->
        val e = expected.trim().lowercase()
        val a = actual.trim().lowercase()
        if ((e == "true" || e == "false") && e == a) MatchLevel.EXACT else MatchLevel.NONE
    }

    private fun numbers(value: String): List<Int> =
        Regex("\\d+").findAll(value).mapNotNull { it.value.toIntOrNull() }.toList()

    /** Split a tasting-note string into normalized comma/slash-separated phrases. */
    private fun phrases(value: String): Set<String> =
        value.split(Regex("[,/;]+")).map { normalize(it) }.filter { it.isNotBlank() }.toSet()

    /**
     * Two notes match when they are equal, one contains the other as a whole
     * phrase ("chocolate" in "dark chocolate"), or every word of the shorter
     * note appears in the longer. Pure string logic — never cross-language.
     */
    private fun phrasesMatch(a: String, b: String): Boolean {
        if (a == b) return true
        if (" $a ".contains(" $b ") || " $b ".contains(" $a ")) return true
        val aw = a.split(' ').filter { it.isNotBlank() }.toSet()
        val bw = b.split(' ').filter { it.isNotBlank() }.toSet()
        if (aw.isEmpty() || bw.isEmpty()) return false
        val shorter = if (aw.size <= bw.size) aw else bw
        val longer = if (aw.size <= bw.size) bw else aw
        return shorter.all { it in longer }
    }

    private fun buildAlias(canonical: String, vararg variants: String): Map<String, String> =
        (listOf(canonical) + variants).associateWith { canonical }

    private const val JACCARD_PARTIAL = 0.34
    private const val NOTE_RECALL_PARTIAL = 0.5
    private const val DUAL_UNIT_ROUNDING_GRAMS = 0.5f
}
