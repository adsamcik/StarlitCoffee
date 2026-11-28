package com.adsamcik.starlitcoffee.test.corpus

private val noteSeparator = Regex("[,;/\\n•]+")
private val roastIntensity = Regex("\\b(?:light|medium|dark)\\b")
private val brewStyles = listOf("filter", "espresso", "omni")

internal fun translateEvalFieldOutcome(field: String, expected: List<TranslateEvalTerm>, actual: String?): String {
    if (actual.isNullOrBlank()) return if (expected.isEmpty()) "absent" else "missing"
    if (expected.isEmpty()) return "unexpected"

    val values = if (field == "tastingNotes") {
        actual.split(noteSeparator).map(String::trim).filter(String::isNotEmpty)
    } else {
        listOf(actual)
    }
    fun matches(term: TranslateEvalTerm, value: String): Boolean = (term.en + term.src).any { acceptable ->
        FieldComparators.normalize(acceptable) == FieldComparators.normalize(value) ||
            (field != "tastingNotes" &&
                CorpusFields.byMetadataKey.getValue(field).comparator.compare(acceptable, value) == MatchLevel.EXACT)
    }

    val expectedMatches = expected.count { term -> values.any { matches(term, it) } }
    if (expectedMatches == 0) return "wrong"
    val unexpectedValues = values.any { value -> expected.none { matches(it, value) } }
    if (expectedMatches != expected.size || unexpectedValues) return "partial"

    // A translation token can match the seed's vocabulary while losing part of a compound label.
    val losesDetail = when (field) {
        "process" -> expected.any {
            FieldComparators.Process.compare("anaerobic natural", it.src) == MatchLevel.EXACT
        } && FieldComparators.Process.compare("anaerobic natural", actual) != MatchLevel.EXACT
        "roastLevel" -> expected.any { term ->
            term.en.any { roastIntensity.containsMatchIn(FieldComparators.normalize(it)) }
        } && brewStyles.any { FieldComparators.RoastLevel.compare(it, actual) == MatchLevel.EXACT }
        else -> false
    }
    return if (losesDetail) "partial" else "exact"
}
