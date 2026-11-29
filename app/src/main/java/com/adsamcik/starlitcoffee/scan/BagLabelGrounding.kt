package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.model.CoffeeRoastLevel.Known
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoAnalysis
import com.adsamcik.starlitcoffee.util.CoffeeCountryDictionaries
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.DateParser
import java.text.Normalizer
import java.util.Locale

/** Grounds fields whose meaning depends on which part of the label supplied the value. */
internal class BagLabelGrounding(
    photos: List<BagPhotoAnalysis>,
    ocrCandidates: List<BagFieldCandidate> = emptyList(),
    uncaptionedTitle: BagFieldEvidence? = null,
) {
    private data class Reading(val text: String, val photo: BagPhotoAnalysis) {
        val words = words(text)

        fun support(candidate: BagFieldCandidate): BagFieldCandidate = candidate.copy(
            supportingText = text,
            previewUri = photo.uri,
            side = photo.side,
        )
    }

    private data class IdentityAnchor(val field: String, val value: String, val reading: Reading)

    private val lines = photos.flatMap { photo ->
        photo.extractedText.orEmpty().split("\n\n").map { pass ->
            pass.lineSequence().map(String::trim).filter(String::isNotEmpty)
                .map { Reading(it, photo) }.toList()
        }
    }
    private val readings = lines.flatten()
    private val printedFarms = ocrCandidates.filter {
        it.fieldName == "farm" && it.sourceType == BagFieldSourceType.OCR && !it.supportingText.isNullOrBlank()
    }.map { words(it.value) }.filter(String::isNotEmpty).toSet()
    private val printedDates = ocrCandidates.filter {
        it.fieldName in dateFields && it.sourceType == BagFieldSourceType.OCR && !it.supportingText.isNullOrBlank()
    }
    // Only a unique title located on the original photo can fence off model name guesses.
    private val printedProductName = (ocrCandidates.filter {
        it.fieldName == "name" && it.sourceType == BagFieldSourceType.OCR &&
            it.previewRect != null && !it.supportingText.isNullOrBlank()
    }.map { it.value } + listOfNotNull(uncaptionedTitle?.takeIf { it.previewRect != null }?.value))
        .filterNot(::isDecafDescription).map(::words).filter(String::isNotEmpty).distinct().singleOrNull()
    private val decafReading by lazy {
        readings.firstOrNull { CoffeeMetadataNormalizer.containsDecafMarker(it.text) && !it.words.containsWords("not decaf") }
    }
    private val regularReading by lazy {
        readings.firstOrNull {
            it.words in regularLabels ||
                it == decafReading && regularOptionWords.any { option -> it.words.containsWords(option) }
        }
    }
    private val pairedReadings by lazy {
        lines.flatMap { it.zipWithNext { a, b -> a.followedBy(b) } }
    }
    private val identityAnchors by lazy {
        buildList {
            ocrCandidates.forEach { candidate ->
                if (candidate.fieldName != "roaster" || candidate.sourceType != BagFieldSourceType.OCR) return@forEach
                val photo = photos.firstOrNull { it.uri == candidate.previewUri } ?: return@forEach
                val quote = candidate.supportingText?.takeIf { it.isNotBlank() } ?: return@forEach
                add(IdentityAnchor("roaster", words(candidate.value), Reading(quote, photo)))
            }
            readings.forEach { line ->
                val heading = words(line.text.substringBefore(':'))
                when {
                    ':' in line.text && heading in productLabels ->
                        add(IdentityAnchor("name", words(line.text.substringAfter(':')), line))
                    ':' in line.text && heading in roasterLabels ->
                        add(IdentityAnchor("roaster", words(line.text.substringAfter(':')), line))
                    line.words in brandMarkers -> Unit
                    brandMarkers.any { line.words.endsWith(" $it") } || line.words.startsWith("roasted by ") ->
                        add(IdentityAnchor("roaster", line.words, line))
                }
            }
            lines.forEach { pass ->
                pass.zipWithNext().forEach { (first, next) ->
                    when {
                        first.words in productLabels -> add(IdentityAnchor("name", next.words, first.followedBy(next)))
                        first.words in roasterLabels && (first.words !in brandMarkers || first.text.endsWith(':')) ->
                            add(IdentityAnchor("roaster", next.words, first.followedBy(next)))
                        brandMarkers.any { next.words == it || next.words.startsWith("$it ") } -> {
                            val pair = first.followedBy(next)
                            add(IdentityAnchor("roaster", pair.words, pair))
                        }
                    }
                }
            }
        }
    }

    fun textCandidates(candidates: List<BagFieldCandidate>): List<BagFieldCandidate> =
        groundCandidates(candidates, visionPhoto = null)

    fun visionCandidates(candidates: List<BagFieldCandidate>, photoUri: String?): List<BagFieldCandidate> =
        groundCandidates(candidates, visionPhoto = photoUri)

    private fun groundCandidates(candidates: List<BagFieldCandidate>, visionPhoto: String?): List<BagFieldCandidate> {
        val identities = candidates.filter { it.fieldName in IDENTITY_FIELDS }
        val duplicate = identities.map { words(it.value) }.distinct().size < identities.size
        val contradicted = identities.any { identityRole(it)?.let { role -> role != it.fieldName } == true }
        return candidates.mapNotNull { candidate ->
            when (candidate.fieldName) {
                "name" -> if (printedProductName == null && !isDecafDescription(candidate.value)) {
                    groundIdentity(candidate, duplicate || contradicted, visionPhoto)
                } else null
                "roaster" -> groundIdentity(candidate, duplicate || contradicted, visionPhoto)
                // The OCR parser found the producer under a printed label. Keep
                // that reading and its role evidence instead of a model variant.
                "farm" -> if (printedFarms.isEmpty()) groundOther(candidate) else null
                "roastLevel" -> groundRoast(candidate, visionPhoto)
                "roastDate", "expiryDate" -> groundDate(candidate)
                "isDecaf" -> groundDecaf(candidate, visionPhoto)
                else -> groundOther(candidate)
            }
        }
    }

    private fun groundOther(candidate: BagFieldCandidate): BagFieldCandidate? {
        // Sanitization can relocate a decaf marker from a concept field.
        val missingDecafEvidence = decafReading == null || regularReading != null
        if (candidate.fieldName in decafReclassificationFields && missingDecafEvidence &&
            CoffeeMetadataNormalizer.containsDecafMarker(candidate.value)
        ) return null
        return groundQuote(candidate)
    }

    private fun groundQuote(candidate: BagFieldCandidate): BagFieldCandidate {
        val quote = candidate.supportingText.orEmpty()
        val normalizedQuote = words(quote)
        val reading = readings.firstOrNull {
            it.words.containsWords(normalizedQuote) &&
                (normalizedQuote.containsWords(words(candidate.value)) ||
                    exactEquivalent(candidate, quote.substringAfter(':').trim()))
        }
        return reading?.support(candidate) ?: candidate.copy(supportingText = null)
    }

    private fun exactEquivalent(candidate: BagFieldCandidate, raw: String): Boolean {
        val key = CoffeeMetadataNormalizer.exactCanonicalKey(candidate.fieldName, candidate.value, Locale.ENGLISH)
        return key != null && key == CoffeeMetadataNormalizer.exactCanonicalKey(candidate.fieldName, raw, Locale.ENGLISH)
    }

    private fun groundIdentity(
        candidate: BagFieldCandidate,
        needsRole: Boolean,
        visionPhoto: String?,
    ): BagFieldCandidate? {
        val value = words(candidate.value)
        if (value in printedFarms) {
            return identityAnchors.firstOrNull { it.field == candidate.fieldName && it.value.containsWords(value) }
                ?.reading?.support(candidate)
        }
        val role = identityRole(candidate)
        if ((role != null || needsRole) && role != candidate.fieldName) return null
        val match = readings.firstOrNull { it.words.containsWords(value) }
            ?: pairedReadings.firstOrNull { it.words.containsWords(value) }
        if (match != null) return match.support(candidate)
        val modelQuote = candidate.supportingText?.let(::words).orEmpty()
        if (visionPhoto == null || !modelQuote.containsWords(value)) return null
        return candidate.copy(confidenceHint = BagFieldConfidence.LOW, supportingText = null, previewUri = visionPhoto)
    }

    private fun identityRole(candidate: BagFieldCandidate): String? {
        val value = words(candidate.value)
        val roles = identityAnchors.asSequence().filter { it.value.containsWords(value) }
            .map(IdentityAnchor::field).distinct().toList()
        if (value in printedFarms) return candidate.fieldName.takeIf { it in roles } ?: "farm"
        if (value == printedProductName) return candidate.fieldName.takeIf { it in roles } ?: "name"
        return roles.singleOrNull()
    }

    /**
     * A printed roast style is more specific for this field than a second,
     * visual scale. Accept only complete values next to an explicit roast
     * label or printed as e.g. "Filter Roast", never a scale endpoint.
     */
    val printedRoast: BagFieldCandidate? by lazy {
        val labeled = lines.flatMap { pass ->
            pass.mapIndexedNotNull { index, reading ->
                val roast = labeledRoast(reading.words) ?: return@mapIndexedNotNull null
                val next = knownRoast(pass.getOrNull(index + 1)?.words)
                if (next != null && next != roast) null else roast to reading
            }
        }
        val splitLabels = lines.filterNot(::hasRoastChoices).flatMap { photo ->
            photo.zipWithNext().mapNotNull { (heading, value) ->
                if (heading.words !in roastLabels) return@mapNotNull null
                knownRoast(value.words)?.let { it to heading.followedBy(value) }
            }
        }
        val explicit = (labeled + splitLabels).distinctBy { it.first }
        val chosen = explicit.filter { it.first in roastStyles }.ifEmpty { explicit }.singleOrNull()
        chosen?.let { (roast, reading) ->
            reading.support(
                BagFieldCandidate(
                    "roastLevel", roast.displayName, sourceType = BagFieldSourceType.OCR,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
            )
        }
    }

    private fun groundRoast(candidate: BagFieldCandidate, visionPhoto: String?): BagFieldCandidate? {
        if (printedRoast != null) return null
        val roast = knownRoast(candidate.value) ?: return null
        val match = lines.asSequence().filterNot(::hasRoastChoices).flatten()
            .firstOrNull { knownRoast(it.words) == roast }
        if (match != null) return match.support(candidate)
        val quote = candidate.supportingText.orEmpty()
        val markedPosition = markedRoastDot.find(quote)?.groupValues?.get(1)?.toInt()
        val markedRoast = markedPosition?.let { roastScale[it - 1] }
        val printedInImage = labeledRoast(words(quote)) == roast && lines.none(::hasRoastChoices)
        if (visionPhoto == null || (!printedInImage && markedRoast != roast)) return null
        return candidate.copy(confidenceHint = BagFieldConfidence.LOW, previewUri = visionPhoto)
    }

    private fun hasRoastChoices(photo: List<Reading>): Boolean =
        photo.mapNotNull { knownRoast(it.words) }.distinct().size > 1 ||
            photo.any { it.words.containsWords("light") && it.words.containsWords("dark") } ||
            photo.zipWithNext().any { (first, second) ->
                val labeled = labeledRoast(first.words)
                val plain = knownRoast(second.words)
                labeled != null && plain != null && labeled != plain
            }

    private fun groundDate(candidate: BagFieldCandidate): BagFieldCandidate? {
        val date = DateParser.parseExact(candidate.value)
        val candidateWords = words(candidate.value)
        // Prefer the OCR pair with geometry. Repeating it from flattened OCR adds
        // no evidence and can reuse a date that belongs to a different role.
        val alreadyGrounded = printedDates.any { printed ->
            printed.fieldName == candidate.fieldName || words(printed.value) == candidateWords ||
                date != null && DateParser.parseExact(printed.value) == date
        }
        if (alreadyGrounded) return null
        val labels = if (candidate.fieldName == "roastDate") roastDateLabels else expiryDateLabels
        val otherLabels = if (candidate.fieldName == "roastDate") expiryDateLabels else roastDateLabels
        val splitDates = lines.flatMap { photo ->
            photo.zipWithNext().mapNotNull { (heading, value) ->
                val isDate = value.words == candidateWords || numericDate.matches(value.text)
                val isDateHeading = heading.words in labels || heading.words in otherLabels
                if (isDate && isDateHeading) heading.followedBy(value) else null
            }
        }
        val dateReadings = readings + splitDates
        val matching = dateReadings.filter { reading ->
            reading.words.containsWords(candidateWords) || date != null &&
                numericDate.findAll(reading.text).any { DateParser.parse(it.value.replace(" ", "")) == date }
        }
        val own = matching.firstOrNull { reading ->
            labels.any { reading.words.containsWords(it) } && otherLabels.none { reading.words.containsWords(it) }
        }
        if (own != null) return own.support(candidate)
        val hasDifferentLabeledDate = dateReadings.any { reading ->
            labels.any { reading.words.containsWords(it) } && numericDate.containsMatchIn(reading.text) && reading !in matching
        }
        if (matching.isEmpty() || hasDifferentLabeledDate ||
            matching.any { reading -> otherLabels.any { reading.words.containsWords(it) } }
        ) return null
        return matching.first().support(candidate.copy(confidenceHint = BagFieldConfidence.LOW))
    }

    private fun groundDecaf(candidate: BagFieldCandidate, visionPhoto: String?): BagFieldCandidate? {
        val decaf = decafReading
        val regular = regularReading
        if (decaf != null || regular != null) {
            return when (candidate.value) {
                "true" -> decaf?.takeIf { regular == null }?.support(candidate)
                "false" -> regular?.takeIf { decaf == null }?.support(candidate)
                else -> null
            }
        }
        val quote = candidate.supportingText?.let(::words).orEmpty()
        if (visionPhoto == null || quote.isBlank()) return null
        return when (candidate.value) {
            "true" -> candidate.takeIf {
                CoffeeMetadataNormalizer.containsDecafMarker(quote) &&
                    !quote.containsWords("not decaf") && regularOptionWords.none { quote.containsWords(it) }
            }
            "false" -> candidate.takeIf { quote in regularLabels }
            else -> null
        }?.copy(confidenceHint = BagFieldConfidence.LOW, previewUri = visionPhoto)
    }

    companion object {
        private val nonWords = Regex("[^\\p{L}\\p{M}\\p{N}]+")
        private val dateFields = setOf("roastDate", "expiryDate")
        val IDENTITY_FIELDS = setOf("name", "roaster")
        val PASS_SENSITIVE_FIELDS = IDENTITY_FIELDS + setOf("roastLevel", "roastDate", "expiryDate", "isDecaf")
        private val productLabels = setOf("name", "coffee name", "product", "product name", "blend", "blend name")
        private val dictionaries = CoffeeCountryDictionaries.ALL.map { it.sectionLabels }
        private val brandMarkers = setOf(
            "roastery", "roasters", "coffee roasters", "kaffeerösterei", "rösterei", "torréfacteur", "pražírna",
        )
        private val roasterLabels = dictionaries.flatMap { it.roaster }.map(::words).toSet() + "roaster"
        private val roastLabels = (dictionaries.flatMap { it.roastLevel } + listOf("roast style", "roestung"))
            .map(::words).distinct().filterNot { "profile" in it || "profil" in it }.sortedByDescending(String::length)
        private val roastDateLabels = dictionaries.flatMap { it.roastDate }.map(::words).distinct()
        private val expiryDateLabels = dictionaries.flatMap { it.expiryDate }.map(::words).distinct()
        private val regularLabels = setOf("regular", "caffeinated", "regular coffee", "caffeinated coffee")
        private val regularOptionWords = setOf("regular", "caffeinated")
        // Only complete descriptors are excluded, including text with spaces lost by OCR.
        private const val coffeeDescriptor = "(?:coffee|coffeebeans|wholebeancoffee|groundcoffee|kava|zrnkovakava|mletakava)"
        private const val decafDescriptor = "(?:decaf|decaffeinated|caffeinefree|withoutcaffeine|nocaffeine|bezkofeinov[aye]|bezkofeinu|dekofeinizovan[aye])"
        private val decafDescription = Regex("$decafDescriptor$coffeeDescriptor?|$coffeeDescriptor$decafDescriptor")
        private val decafReclassificationFields = setOf("processType", "region", "variety")
        private val roastStyles = setOf(Known.FILTER, Known.ESPRESSO, Known.OMNIROAST)
        private val roastScale = listOf(Known.LIGHT, Known.MEDIUM_LIGHT, Known.MEDIUM, Known.MEDIUM_DARK, Known.DARK)
        private val markedRoastDot = Regex(
            """(?i)\b([1-5])(?:st|nd|rd|th)?\s+of\s+5\s+(?:roast\s+)?(?:dots?|squares?)\s+(?:is\s+)?(?:filled|ringed|selected|marked|checked|highlighted)\b""",
        )
        private val numericDate = Regex("""(?<!\d)\d{1,4}\s*[.\-/]\s*\d{1,2}\s*[.\-/]\s*\d{1,4}(?!\d)""")

        private fun words(value: String): String =
            Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(nonWords, " ").trim()

        private fun String.containsWords(phrase: String): Boolean = phrase.isNotEmpty() && " $this ".contains(" $phrase ")

        private fun isDecafDescription(value: String): Boolean =
            decafDescription.matches(CoffeeMetadataNormalizer.normalizeSearch(value).replace(" ", ""))

        private fun Reading.followedBy(next: Reading): Reading = Reading("$text\n${next.text}", photo)

        private fun labeledRoast(reading: String): Known? {
            val value = roastLabels.firstNotNullOfOrNull { label ->
                reading.removePrefix("$label ").takeUnless { it == reading }
            } ?: reading.takeIf { it.endsWith(" roast") }
            return knownRoast(value)
        }

        private fun knownRoast(value: String?): Known? {
            val key = CoffeeMetadataNormalizer.exactCanonicalKey("roastLevel", value, Locale.ENGLISH) ?: return null
            return Known.entries.firstOrNull { it.name == key }
        }
    }
}
