package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.model.CoffeeRoastLevel.Known
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldReason
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoAnalysis
import com.adsamcik.starlitcoffee.util.CoffeeCountryDictionaries
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.CoffeeTermGlossary
import com.adsamcik.starlitcoffee.util.DateParser
import java.text.Normalizer
import java.util.Locale

/** Grounds fields whose meaning depends on which part of the label supplied the value. */
internal class BagLabelGrounding(
    photos: List<BagPhotoAnalysis>,
    private val ocrCandidates: List<BagFieldCandidate> = emptyList(),
    private val uncaptionedTitle: BagFieldEvidence? = null,
    locatedNetWeights: List<BagFieldCandidate> = emptyList(),
) {
    private data class Reading(val text: String, val photo: BagPhotoAnalysis) {
        val words = words(text)

        fun support(candidate: BagFieldCandidate): BagFieldCandidate = candidate.copy(
            supportingText = text,
            previewUri = photo.uri,
            previewRect = candidate.previewRect.takeIf { candidate.previewUri == photo.uri },
            side = photo.side,
        )
    }

    private data class RoleReading(val field: String, val value: String, val reading: Reading)
    private data class MassEvidence(
        val amounts: List<BagPrintedMass.Reading>,
        val reading: Reading,
        val located: BagFieldCandidate? = null,
    ) {
        val preferred = amounts.firstOrNull { it.metric } ?: amounts.first()

        fun agreesWith(other: MassEvidence): Boolean =
            BagPrintedMass.equivalent(preferred, other.preferred)
    }

    private val lines = photos.flatMap { photo ->
        photo.extractedText.orEmpty().split("\n\n").map { pass ->
            pass.lineSequence().map(String::trim).filter(String::isNotEmpty)
                .map { Reading(it, photo) }.toList()
        }
    }
    private val readings = lines.flatten()
    private val photosByUri = photos.associateBy { it.uri }
    private val printedDates = ocrCandidates.filter {
        it.fieldName in dateFields && it.sourceType == BagFieldSourceType.OCR && !it.supportingText.isNullOrBlank()
    }
    private val hasPrintedFarm = ocrCandidates.any {
        it.fieldName == "farm" && it.sourceType == BagFieldSourceType.OCR && !it.supportingText.isNullOrBlank()
    }
    // Only a unique title located on the original photo can fence off model name guesses.
    private val printedProductName = (ocrCandidates.filter {
        it.fieldName == "name" && it.sourceType == BagFieldSourceType.OCR &&
            it.previewRect != null && !it.supportingText.isNullOrBlank()
    }.map { it.value } + listOfNotNull(uncaptionedTitle?.takeIf { it.previewRect != null }?.value))
        .filterNot(::isProductDescription).map(::words).filter(String::isNotEmpty).distinct().singleOrNull()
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
    // OCR can put the brand, country and title on one line. The decaf badge
    // helps identify a compact sticker but does not establish its boundaries.
    private val ambiguousStickerLines by lazy {
        lines.flatMap { pass -> pass.zipWithNext().filter { (line, next) ->
            isDecafDescription(next.text) && looksLikeJoinedSticker(line)
        }.map { it.first.words } }.toSet()
    }
    private val roles by lazy {
        buildList {
            ocrCandidates.forEach { candidate ->
                if (candidate.sourceType != BagFieldSourceType.OCR) return@forEach
                val photo = photos.firstOrNull { it.uri == candidate.previewUri } ?: return@forEach
                val quote = candidate.supportingText?.takeIf { it.isNotBlank() } ?: return@forEach
                add(RoleReading(candidate.fieldName, candidate.rawValue, Reading(quote, photo)))
            }
            readings.forEach { line ->
                val boundary = captionBoundary(line.text)
                if (boundary >= 0) {
                    captionRole(line.text.take(boundary))?.let {
                        add(RoleReading(it, line.text.drop(boundary + 1).trim(), line))
                    }
                }
                val unaccented = CoffeeMetadataNormalizer.normalizeSearch(line.text)
                if (brandMarkers.any { unaccented.startsWith("$it ") || unaccented.endsWith(" $it") } ||
                    roasterIntroductions.any { unaccented.startsWith("$it ") }
                ) add(RoleReading("roaster", line.text, line))
                businessLocationLabels.firstOrNull { unaccented.startsWith("$it ") }?.let { heading ->
                    add(RoleReading(businessLocationRole, unaccented.removePrefix("$heading "), line))
                }
            }
            pairedReadings.forEach { pair ->
                val headingLine = pair.text.substringBefore('\n')
                val boundary = captionBoundary(headingLine)
                if (boundary >= 0 && headingLine.drop(boundary + 1).isNotBlank()) return@forEach
                val heading = BagOcrDraftFields.captionHeading(headingLine)
                val value = pair.text.substringAfter('\n')
                val first = CoffeeMetadataNormalizer.normalizeSearch(heading)
                val next = CoffeeMetadataNormalizer.normalizeSearch(value)
                val field = captionRole(heading)
                val isStandaloneBrand = field == "roaster" && first in brandMarkers
                if (field != null && !isStandaloneBrand && isCaptionValue(value)) add(RoleReading(field, value, pair))
                if (next in brandMarkers && field == null && !isProductDescription(heading)) {
                    add(RoleReading("roaster", pair.text, pair))
                }
            }
            lines.forEach { pass ->
                val marker = pass.firstOrNull() ?: return@forEach
                val brand = pass.getOrNull(1) ?: return@forEach
                if (CoffeeMetadataNormalizer.normalizeSearch(marker.text) in prefixBrandMarkers &&
                    captionRole(brand.text) == null && !isProductDescription(brand.text)
                ) add(RoleReading("roaster", brand.text, marker.followedBy(brand)))
            }
        }.filter { role ->
            role.value.isNotBlank() && when (role.field) {
                in dateFields -> DateParser.parseExact(role.value) != null
                "weight" -> BagPrintedMass.read(role.value).isNotEmpty()
                "roastLevel" -> knownRoast(role.value) != null
                else -> true
            }
        }
    }

    fun textCandidates(
        candidates: List<BagFieldCandidate>,
        nameShortlist: Map<String, BagFieldCandidate> = emptyMap(),
        observe: GroundingObserver? = null,
    ): List<BagFieldCandidate> = groundCandidates(candidates, visionPhoto = null, observe = observe, nameShortlist = nameShortlist)

    fun acceptsShortlistEvidence(evidence: BagFieldCandidate): Boolean =
        evidence.sourceType == BagFieldSourceType.OCR && printedProductName == null &&
            !isProductDescription(evidence.value) &&
            groundIdentity(evidence, needsRole = false, located = evidence) != null

    fun visionCandidates(
        candidates: List<BagFieldCandidate>,
        photoUri: String?,
        observe: GroundingObserver? = null,
    ): List<BagFieldCandidate> = groundCandidates(candidates, visionPhoto = photoUri, observe = observe)

    /** Translate unresolved descriptive rows with a language cue. Structured extraction still sees all the OCR. */
    fun translationInput(): String? {
        // A typed caption already has a role even when photo quality requires the user to review its value.
        // Keep these original OCR lines in structured extraction and leave their review confidence unchanged.
        val understoodQuotes = ocrCandidates.filter {
            it.sourceType == BagFieldSourceType.OCR && it.fieldName in translationIndependentFields
        }.mapNotNull { it.supportingText } + listOfNotNull(uncaptionedTitle?.supportingText)
        val understoodLines = understoodQuotes.asSequence()
            .flatMap { it.lineSequence() }
            // A quote can include a second caption or a descriptive clause beside the resolved value.
            .filter { it.count { char -> char in ":：|｜" } <= 1 && it.none { char -> char in "·•;" } }
            .toList()
        val exactWords = understoodLines.mapTo(mutableSetOf(), ::words)
        val numericRenderings = understoodLines.mapNotNullTo(mutableSetOf(), ::numericCaptionRendering)
        val selected = lines.asSequence().flatMap { pass ->
            val localizedRows = pass.any { hasLocalizedHeading(it.text) }
            var pairedValueIndex = -1
            pass.mapIndexedNotNull { index, reading ->
                if (index == pairedValueIndex || reading.words in exactWords || reading.text.count(Char::isLetter) < 2 ||
                    numericCaptionRendering(reading.text)?.let(numericRenderings::contains) == true
                ) return@mapIndexedNotNull null
                if (reading.words in localizedDescriptiveHeadings || captionRole(reading.text) == "tastingNotes") {
                    val next = pass.getOrNull(index + 1)?.takeIf {
                        it.words !in exactWords && it.text.any(Char::isLetter) && captionRole(it.text) == null
                    } ?: return@mapIndexedNotNull null
                    val pair = reading.followedBy(next)
                    if (!hasTranslationCue(pair, localizedRows)) return@mapIndexedNotNull null
                    pairedValueIndex = index + 1
                    return@mapIndexedNotNull pair.text
                }
                reading.text.takeIf { hasTranslationCue(reading, localizedRows) }
            }
        }.distinctBy(::words)
        var remaining = MAX_TRANSLATION_SOURCE_CHARS
        return selected.filter {
            if (it.length + 1 > remaining) false else {
                remaining -= it.length + 1
                true
            }
        }.joinToString("\n").ifBlank { null }
    }

    private fun hasTranslationCue(reading: Reading, localizedRows: Boolean): Boolean {
        val clauses = reading.text.split('·', '•', ';')
        return clauses.any { clause ->
            val caption = BagOcrDraftFields.captionHeading(clause.substringBefore('\n'))
            val tasting = captionRole(caption) == "tastingNotes"
            hasLocalizedHeading(clause) ||
                hasLocalizedRoastPhrase(clause) ||
                isDecafDescription(clause) && words(clause).any { it.isLetter() && it !in 'a'..'z' } ||
                tasting && (localizedRows || clause.any { it.isLetter() && it.code > 127 }) ||
                (tasting || ',' in clause) && CoffeeTermGlossary.matches(clause).isNotEmpty()
        }
    }

    private fun hasLocalizedHeading(text: String): Boolean {
        val normalized = words(text)
        return localizedDescriptiveHeadings.any { normalized == it || normalized.startsWith("$it ") }
    }

    private fun hasLocalizedRoastPhrase(text: String): Boolean {
        val normalized = CoffeeMetadataNormalizer.normalizeSearch(text)
        return localizedRoastHeadings.any { heading ->
            normalized.endsWith(" $heading") && knownRoast(normalized.removeSuffix(" $heading")) != null
        }
    }

    // Alternate OCR transforms can drop a dash or a space in an already-read amount.
    // Recognize an identical sequence of letters and digits only for known numeric captions.
    private fun numericCaptionRendering(line: String): String? {
        val field = captionRole(BagOcrDraftFields.captionHeading(line))
        return words(line).filterNot(Char::isWhitespace).takeIf { field == "altitude" || field == "weight" }
    }

    /** Image inference can only fill a field whose reading the resolver could verify. */
    fun fieldsWithVisionEvidence(photoUri: String?): Set<String> = buildSet {
        val photoReadings = readings.filter { it.photo.uri == photoUri }
        addAll(roles.asSequence().filter { it.reading.photo.uri == photoUri }.map { it.field })
        if (photoReadings.any {
                BagOcrDraftFields.isPossibleTitle(it.text) && it.words !in roastHeadings && !isProductDescription(it.text)
            }
        ) {
            addAll(IDENTITY_FIELDS)
        }
        if (printedProductName != null) remove("name")
        if (hasPrintedFarm) remove("farm")
        for (field in listOf("origin", "processType")) {
            if (photoReadings.any { exactKey(field, it.text) != null }) add(field)
        }
        val caffeineReading = listOfNotNull(decafReading, regularReading).singleOrNull()
        if (caffeineReading != null && caffeineReading.photo.uri == photoUri) add("isDecaf") else remove("isDecaf")
        val printed = printedRoast
        if (canReadMarkedRoastScale(photoUri) || printed == null && roastProfiles.any { it.second.photo.uri == photoUri }) {
            add("roastLevel")
        } else if (printed != null) {
            remove("roastLevel")
        }
    }

    private fun groundCandidates(
        candidates: List<BagFieldCandidate>,
        visionPhoto: String?,
        observe: GroundingObserver?,
        nameShortlist: Map<String, BagFieldCandidate> = emptyMap(),
    ): List<BagFieldCandidate> {
        val shortlistedName = nameShortlist.isNotEmpty()
        val selected = if (shortlistedName) candidates.mapNotNull { resolveShortlist(it, nameShortlist, observe) } else candidates
        val proposedNames = selected.filter { it.fieldName == "name" }
        val proposedRoasters = selected.filter { it.fieldName == "roaster" }
        val shared = proposedNames.map { words(it.value) }.toSet() intersect proposedRoasters.map { words(it.value) }.toSet()
        val swappedName = proposedNames.any { conflictsWithRole(it) }
        return selected.mapNotNull { candidate ->
            var rejection = ScanFieldReason.FAILED_GROUNDING
            fun reject(reason: ScanFieldReason): BagFieldCandidate? {
                rejection = reason
                return null
            }
            val grounded = when (candidate.fieldName) {
                "name" -> when {
                    printedProductName != null -> reject(ScanFieldReason.PRINTED_VALUE_PREFERRED)
                    isProductDescription(candidate.value) -> reject(ScanFieldReason.PRODUCT_DESCRIPTION)
                    shortlistedName -> groundIdentity(candidate, words(candidate.value) in shared, ::reject, located = candidate)
                    else -> groundIdentity(candidate, words(candidate.value) in shared, ::reject)
                        ?: recoverJoinedName(candidate, proposedRoasters)
                }
                "roaster" -> groundIdentity(candidate, swappedName || words(candidate.value) in shared, ::reject)
                "farm" -> if (hasPrintedFarm) null else groundOther(candidate)
                "weight" -> groundWeight(candidate)
                "roastLevel" -> groundRoast(candidate, visionPhoto)
                "roastDate", "expiryDate" -> groundDate(candidate)
                "isDecaf" -> groundDecaf(candidate)
                else -> groundOther(candidate)
            }
            observe?.reportDecision(candidate, grounded, rejection)
            grounded
        }
    }

    private fun resolveShortlist(
        candidate: BagFieldCandidate,
        shortlist: Map<String, BagFieldCandidate>,
        observe: GroundingObserver?,
    ): BagFieldCandidate? {
        if (candidate.fieldName != "name") return candidate
        val evidence = shortlist[candidate.value]
        if (evidence == null) {
            observe?.reportDecision(candidate, null, ScanFieldReason.INVALID_SHORTLIST_ID)
            return null
        }
        return candidate.copy(
            value = evidence.value,
            rawValue = evidence.value,
            supportingText = evidence.supportingText,
            previewUri = evidence.previewUri,
            previewRect = evidence.previewRect,
            side = evidence.side,
            confidenceHint = candidate.confidenceHint.takeUnless { it == BagFieldConfidence.HIGH } ?: BagFieldConfidence.MEDIUM,
        )
    }

    private fun hasIncompatibleFieldMeaning(field: String, value: String): Boolean {
        if (field in decafReclassificationFields && CoffeeMetadataNormalizer.containsDecafMarker(value)) return true
        if (field in controlledRoleFields && CoffeeMetadataNormalizer.classifyControlledValue(value).let {
                it.isNotEmpty() && field !in it
            }
        ) return true
        return field in geographyOrCultivar && (isProductDescription(value) ||
            value.split(',', ';', '/').all { exactKey("origin", it) != null })
    }

    private fun groundOther(candidate: BagFieldCandidate): BagFieldCandidate? {
        val field = candidate.fieldName
        val value = candidate.value
        if (hasIncompatibleFieldMeaning(field, value)) return null
        val matches = roles.filter { it.field == field && matchesValue(candidate, it.value) }
        if (matches.isNotEmpty()) return matches.first().reading.support(candidate)
        if (roles.any { it.field == field } || conflictsWithRole(candidate)) return null
        val selfDescribing = when (field) {
            "origin", "processType" -> exactKey(field, value) != null
            "altitude" -> normalizePrintedAltitude(value)?.endsWith(" m") == true
            else -> false
        }
        if (!selfDescribing) return null
        return readings.firstOrNull { matchesValue(candidate, it.text) }?.support(candidate)
    }

    private fun matchesValue(candidate: BagFieldCandidate, text: String): Boolean {
        if (candidate.fieldName == "altitude") {
            val candidateAltitude = normalizePrintedAltitude(candidate.value) ?: return false
            return candidateAltitude == normalizePrintedAltitude(text)
        }
        val printedValue = if (candidate.fieldName == "tastingNotes") {
            CoffeeMetadataNormalizer.correctOcrTastingNotes(text, Locale.ENGLISH) ?: text
        } else text
        return CoffeeMetadataNormalizer.equivalentValues(candidate.fieldName, candidate.value, printedValue, Locale.ENGLISH)
    }

    private val recipeLines by lazy {
        lines.flatMap { pass ->
            var inRecipe = false
            pass.filter { reading ->
                val key = CoffeeMetadataNormalizer.normalizeSearch(reading.text)
                if (recipeHeadings.any { key == it || key.startsWith("$it ") }) inRecipe = true
                else if (BagPrintedMass.startsWithNetCaption(reading.text) ||
                    captionRole(BagOcrDraftFields.captionHeading(reading.text).trimEnd('.').trim()) in receiptFieldHeadings
                ) inRecipe = false
                inRecipe
            }
        }.toSet()
    }

    private val hasWeightCaption by lazy {
        readings.any { line ->
            if (line in recipeLines) return@any false
            val heading = CoffeeMetadataNormalizer.normalizeSearch(line.text).split(' ')
            (1..minOf(heading.size, 4)).any { captionRole(heading.take(it).joinToString(" ")) == "weight" }
        }
    }

    private val captionedMasses by lazy {
        val inline = readings.filterNot { it in recipeLines }.mapNotNull { line ->
            BagPrintedMass.afterCaption(line.text) { captionRole(it) == "weight" }.asMassEvidence(line)
        }
        // Locally paired labels retain their caption plus the printed amount.
        val captioned = roles.filter { it.field == "weight" }.mapNotNull { role ->
            val caption = Reading(role.reading.text.substringBefore('\n'), role.reading.photo)
            if (caption in recipeLines) return@mapNotNull null
            BagPrintedMass.read(role.value).asMassEvidence(role.reading)
        }
        inline + captioned
    }

    private val standaloneMasses by lazy {
        lines.flatMap { pass ->
            pass.mapIndexedNotNull { index, line ->
                if (line in recipeLines) return@mapIndexedNotNull null
                val previous = pass.getOrNull(index - 1)
                val next = pass.getOrNull(index + 1)
                if (listOfNotNull(previous, next).any { BagPrintedMass.isDoseCaption(it.text) }) return@mapIndexedNotNull null
                val anchored = previous?.takeIf { packageForm.matches(CoffeeMetadataNormalizer.normalizeSearch(it.text)) }
                BagPrintedMass.read(line.text).asMassEvidence(anchored?.followedBy(line) ?: line)
            }
        }
    }

    private val locatedMasses by lazy {
        locatedNetWeights.mapNotNull { candidate ->
            val photo = photos.firstOrNull { it.uri == candidate.previewUri } ?: return@mapNotNull null
            val quote = candidate.supportingText ?: return@mapNotNull null
            val amounts = BagPrintedMass.read(candidate.value)
            if (amounts.isEmpty()) null else MassEvidence(amounts, Reading(quote, photo), located = candidate)
        }
    }

    private val corroboratedNetMass by lazy {
        val unclear = readings.filterNot { it in recipeLines }.mapNotNull { line ->
            BagPrintedMass.uncertainGramsAfterNetCaption(line.text)?.let { amount -> amount to line.photo.uri }
        }
        val grams = unclear.map { it.first }.distinct().singleOrNull() ?: return@lazy null
        val clearPhotos = standaloneMasses.groupBy { it.reading.photo.uri }.filterKeys { uri ->
            unclear.none { it.second == uri }
        }
        val clear = consistentMass(clearPhotos.values.flatMap { evidence ->
            evidence.filter { '\n' in it.reading.text }.ifEmpty { evidence }
        })
        clear?.takeIf { it.preferred.metric && it.preferred.grams == grams }
    }

    private val netMass by lazy {
        if (locatedMasses.isNotEmpty()) {
            val locatedPhotos = locatedMasses.map { it.reading.photo.uri }.toSet()
            consistentMass(locatedMasses + captionedMasses.filterNot { it.reading.photo.uri in locatedPhotos })
        } else if (hasWeightCaption || captionedMasses.isNotEmpty()) {
            if (captionedMasses.isEmpty()) corroboratedNetMass else consistentMass(captionedMasses)
        } else {
            val packageMasses = standaloneMasses.filter { '\n' in it.reading.text }
            if (packageMasses.isNotEmpty()) consistentMass(packageMasses)
            else consistentMass(standaloneMasses)?.takeIf {
                standaloneMasses.any { it.reading.photo.side == BagCaptureSide.FRONT } &&
                    standaloneMasses.any { it.reading.photo.side == BagCaptureSide.BACK }
            }
        }
    }

    val printedWeight: BagFieldCandidate? by lazy {
        netMass?.let { evidence ->
            evidence.located ?: evidence.reading.support(BagFieldCandidate(
                fieldName = "weight",
                value = evidence.preferred.value,
                sourceType = BagFieldSourceType.OCR,
                confidenceHint = BagFieldConfidence.MEDIUM,
            ))
        }
    }

    private fun groundWeight(candidate: BagFieldCandidate): BagFieldCandidate? {
        val proposed = BagPrintedMass.read(candidate.value)
        if (proposed.isEmpty()) return null
        val evidence = netMass ?: if (!hasWeightCaption && captionedMasses.isEmpty() && locatedMasses.isEmpty()) {
            consistentMass(standaloneMasses)
        } else null
        if (evidence == null || proposed.none { suggestion ->
                evidence.amounts.filter { it.metric == suggestion.metric }.ifEmpty { evidence.amounts }
                    .any { printed -> BagPrintedMass.equivalent(printed, suggestion) }
            }
        ) return null
        if (ocrCandidates.any { evidence.alreadySupportedBy(it) }) return null
        return evidence.reading.support(candidate.copy(value = evidence.preferred.value, rawValue = evidence.preferred.value))
    }

    private fun MassEvidence.alreadySupportedBy(candidate: BagFieldCandidate): Boolean {
        if (candidate.fieldName != "weight" || candidate.sourceType != BagFieldSourceType.OCR) return false
        if (candidate.previewUri != reading.photo.uri || candidate.supportingText.isNullOrBlank()) return false
        return BagPrintedMass.read(candidate.value).any { BagPrintedMass.equivalent(it, preferred) }
    }

    private fun List<BagPrintedMass.Reading>.asMassEvidence(reading: Reading): MassEvidence? =
        takeIf { it.isNotEmpty() }?.let { MassEvidence(it, reading) }

    private fun consistentMass(masses: List<MassEvidence>): MassEvidence? {
        val best = masses.firstOrNull { it.preferred.metric } ?: masses.firstOrNull() ?: return null
        return best.takeIf { masses.all(it::agreesWith) }
    }

    private fun groundIdentity(
        candidate: BagFieldCandidate,
        needsRole: Boolean,
        reject: (ScanFieldReason) -> BagFieldCandidate? = { null },
        located: BagFieldCandidate? = null,
    ): BagFieldCandidate? {
        val value = words(candidate.value)
        val normalized = CoffeeMetadataNormalizer.normalizeSearch(candidate.value)
        if (value.isBlank() || normalized in brandMarkers || normalized in prefixBrandMarkers) {
            return reject(ScanFieldReason.INVALID_OR_AMBIGUOUS)
        }
        val caption = captionBoundary(candidate.value).takeIf { it >= 0 }
            ?.let { captionRole(candidate.value.take(it)) }
        if (caption != null && caption != candidate.fieldName) return reject(ScanFieldReason.CONFLICTING_ROLE)
        val own = roles.firstOrNull { it.field == candidate.fieldName &&
            (words(it.value) == value || candidate.fieldName == "roaster" && words(it.value).containsWords(value)) }
        if ((candidate.fieldName == "roaster" || own == null) && streetNumberPair.containsMatchIn(candidate.value)) {
            return reject(ScanFieldReason.CONFLICTING_ROLE)
        }
        val location = identityLocation(located, value)
        val source = own?.reading ?: run {
            if (needsRole || conflictsWithRole(candidate)) return reject(ScanFieldReason.CONFLICTING_ROLE)
            if (isAmbiguousUncaptionedIdentity(candidate, value)) return reject(ScanFieldReason.INVALID_OR_AMBIGUOUS)
            // A flattened pair is not evidence of a complete product title.
            val eligible = if (candidate.fieldName == "roaster") readings + pairedReadings else readings
            location ?: eligible.firstOrNull { it.words == value } ?: return reject(ScanFieldReason.UNSUPPORTED_EVIDENCE)
        }
        return (location ?: source).supportIdentity(candidate) ?: reject(ScanFieldReason.DUPLICATE_EVIDENCE)
    }

    private fun identityLocation(located: BagFieldCandidate?, value: String): Reading? {
        val photo = located?.previewUri?.let(photosByUri::get) ?: return null
        val quote = located.supportingText?.takeIf { it.isNotBlank() && words(it) == value } ?: return null
        return Reading(quote, photo)
    }

    private fun isAmbiguousUncaptionedIdentity(candidate: BagFieldCandidate, value: String): Boolean =
        captionRole(candidate.value) != null || identityNonNames.any { exactKey(it, candidate.value) != null } ||
            isProductDescription(candidate.value) || value in ambiguousStickerLines || compactIdentifier.matches(value) ||
            candidate.fieldName == "name" && isUnresolvedCoffeeBrand(value)

    private fun Reading.supportIdentity(candidate: BagFieldCandidate): BagFieldCandidate? {
        val alreadyRead = candidate.fieldName == "name" && ocrCandidates.any {
            it.fieldName == "name" && it.sourceType == BagFieldSourceType.OCR && it.previewUri == photo.uri &&
                !it.supportingText.isNullOrBlank() && words(it.value) == words(candidate.value)
        }
        return if (alreadyRead) null else support(candidate)
    }

    private fun recoverJoinedName(
        candidate: BagFieldCandidate,
        roasters: List<BagFieldCandidate>,
    ): BagFieldCandidate? {
        val joined = words(candidate.value)
        if (roles.any { it.field == "name" && words(it.value) == joined }) return null
        val titles = roasters.mapNotNull { roaster ->
            val brand = words(roaster.value).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!joined.startsWith("$brand ")) return@mapNotNull null
            val brandHasRole = roles.any { it.field == "roaster" && words(it.value).containsWords(brand) } ||
                (readings.any { it.words == brand } && readings.any { it.words == "$brand coffee" })
            if (!brandHasRole) return@mapNotNull null
            val suffix = joined.removePrefix("$brand ")
            val matches = readings.filter { it.words == suffix }
            if (matches.map { it.photo.uri }.distinct().size < 2) return@mapNotNull null
            matches.first().text
        }.distinctBy(::words)
        val title = titles.singleOrNull() ?: return null
        return groundIdentity(candidate.copy(value = title, rawValue = title), needsRole = false)
    }

    private fun isUnresolvedCoffeeBrand(value: String): Boolean {
        if (!value.endsWith(" coffee") || roles.any { it.field == "roaster" }) return false
        return readings.any { reading -> reading.words == value &&
            roles.filter { it.reading.photo.uri == reading.photo.uri && it.field in retailDetails }
                .map(RoleReading::field).distinct().size >= 2 }
    }

    private fun looksLikeJoinedSticker(line: Reading): Boolean {
        val tokens = line.words.split(' ')
        return (2 until tokens.lastIndex).any { start ->
            tokens[start - 1] in stickerRoasterSuffixes &&
                (start + 1..minOf(start + 4, tokens.lastIndex)).any { end ->
                    exactKey("origin", tokens.subList(start, end).joinToString(" ")) != null
                }
        }
    }

    private fun conflictsWithRole(candidate: BagFieldCandidate): Boolean {
        val value = words(candidate.value)
        if (candidate.fieldName != "name" && value == printedProductName) return true
        return roles.any { role ->
            if (role.field == candidate.fieldName) return@any false
            val other = words(role.value)
            other == value || role.field == businessLocationRole && matchesValue(candidate, role.value) ||
                candidate.fieldName in IDENTITY_FIELDS && role.field in identityContext &&
                (other.containsWords(value) || other.contains(' ') && value.containsWords(other))
        }
    }

    /**
     * An explicit degree takes precedence. A printed style is a fallback until
     * a marked degree can be read. Scale endpoints are never printed values.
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
        val chosen = explicit.filterNot { it.first in roastStyles }.ifEmpty { explicit }.singleOrNull()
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
        val printed = printedRoast
        if (printed != null && !isRoastStyle(printed.value)) return null
        val roast = knownRoast(candidate.value) ?: return null
        if (printed == null) roastProfiles.firstOrNull { it.first == roast }?.second?.let { return it.support(candidate) }
        if (visionPhoto == null || markedRoast(candidate) != roast || !canReadMarkedRoastScale(visionPhoto)) return null
        return candidate.copy(confidenceHint = BagFieldConfidence.LOW, previewUri = visionPhoto)
    }

    fun isGroundedRoastMark(candidate: BagFieldCandidate): Boolean =
        candidate.fieldName == "roastLevel" && candidate.sourceType == BagFieldSourceType.LLM &&
            markedRoast(candidate)?.let { it == knownRoast(candidate.value) } == true &&
            canReadMarkedRoastScale(candidate.previewUri)

    private fun markedRoast(candidate: BagFieldCandidate): Known? =
        markedRoastDot.matchEntire(candidate.supportingText.orEmpty().trim())
            ?.groupValues?.get(1)?.toInt()?.let { roastScale[it - 1] }

    private val roastProfiles by lazy {
        lines.filterNot(::hasRoastChoices).flatMap { pass ->
            pass.zipWithNext().mapNotNull { (caption, value) ->
                if (caption.words !in roastHeadings) null
                else knownRoast(value.words)?.let { it to caption.followedBy(value) }
            }
        }
    }

    fun canReadMarkedRoastScale(photoUri: String?): Boolean =
        photoUri != null && printedRoast?.let { !isRoastStyle(it.value) } != true && lines.any { pass ->
            if (pass.firstOrNull()?.photo?.uri != photoUri || pass.none { it.words in roastHeadings }) return@any false
            val terms = pass.mapNotNull { knownRoast(it.words) }.toSet()
            Known.LIGHT in terms && Known.DARK in terms || pass.any {
                it.words == "1 2 3 4 5" || it.words.containsWords("light") && it.words.containsWords("dark")
            }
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
        return matching.firstOrNull { reading ->
            labels.any { reading.words.containsWords(it) } && otherLabels.none { reading.words.containsWords(it) }
        }?.takeUnless { matching.any { reading -> otherLabels.any { reading.words.containsWords(it) } } }
            ?.support(candidate)
    }

    private fun groundDecaf(candidate: BagFieldCandidate): BagFieldCandidate? =
        when (candidate.value) {
            "true" -> decafReading?.takeIf { regularReading == null }?.support(candidate)
            "false" -> regularReading?.takeIf { decafReading == null }?.support(candidate)
            else -> null
        }

    companion object {
        private val nonWords = Regex("[^\\p{L}\\p{M}\\p{N}]+")
        private val dateFields = setOf("roastDate", "expiryDate")
        val IDENTITY_FIELDS = setOf("name", "roaster")
        private val translationIndependentFields = IDENTITY_FIELDS + setOf(
            "origin", "farm", "variety", "processType", "roastLevel", "altitude", "weight",
            "roastDate", "expiryDate", "isDecaf", "decafProcess",
        )
        val PASS_SENSITIVE_FIELDS = IDENTITY_FIELDS + setOf("roastLevel", "roastDate", "expiryDate", "isDecaf")
        private val productLabels = setOf("name", "coffee name", "product", "product name", "blend", "blend name")
        private val dictionaries = CoffeeCountryDictionaries.ALL.map { it.sectionLabels }
        private val nonEnglishSections = CoffeeCountryDictionaries.ALL
            .filter { it.locale.language != Locale.ENGLISH.language }
            .map { it.sectionLabels }
        private val englishSections = CoffeeCountryDictionaries.ENGLISH_FALLBACK.sectionLabels
        private val localizedDescriptiveHeadings = nonEnglishSections
            .flatMap { it.run { origin + tastingNotes + processType + roastLevel + roastDate + expiryDate } }
            .map(::words).toSet() - englishSections
            .run { origin + tastingNotes + processType + roastLevel + roastDate + expiryDate + "region" }
            .map(::words).toSet()
        private val localizedRoastHeadings = nonEnglishSections.flatMap { it.roastLevel }
            .map(CoffeeMetadataNormalizer::normalizeSearch).toSet() -
            englishSections.roastLevel.map(CoffeeMetadataNormalizer::normalizeSearch).toSet()
        private const val MAX_TRANSLATION_SOURCE_CHARS = 480
        private val brandMarkers = setOf(
            "roastery", "roasters", "coffee roasters", "coffee roasting", "kaffeerosterei", "rosterei", "torrefacteur", "prazirna",
        )
        private val roasterIntroductions = setOf("roasted by", "roasted at", "prazeno u", "prazeno v")
        private val stickerRoasterSuffixes = setOf("coffee", "roastery", "roasters")
        private val prefixBrandMarkers = setOf("prazirna", "prazirna kavy", "rosterei", "kaffeerosterei")
        private const val businessLocationRole = "businessLocation"
        private val businessLocationLabels = listOf("roasted in", "made in", "packed in", "prazeno v", "zabaleno v", "address", "adresa")
        private val identityContext = IDENTITY_FIELDS + setOf("origin", "farm")
        private val identityNonNames = setOf("origin", "processType", "roastLevel")
        private val streetNumberPair = Regex("""\b\p{L}{2,}\s+\d{1,6}\s*/\s*\d{1,6}\p{L}?\b""")
        private val compactIdentifier = Regex("""\p{L}{1,4}\s*\d{2,}\p{L}?""")
        private val geographyOrCultivar = setOf("region", "farm", "variety")
        private val controlledRoleFields = setOf("origin", "region", "processType", "variety")
        private val retailDetails = controlledRoleFields + setOf("farm", "tastingNotes", "roastLevel", "weight")
        private val packageForm = Regex("(?:whole beans?(?: coffee)?|ground coffee|single serve coffee|zrnkov[aey] kava|mlet[aey] kava)")
        private val receiptFieldHeadings = (retailDetails - "weight") + setOf("roastDate", "expiryDate", "altitude")
        private val recipeHeadings = setOf(
            "brew guide", "brewing guide", "brew recipe", "brewing suggestion", "brew suggestion",
            "brewing instructions", "how to brew", "nutrition information", "nutrition facts",
            "doporucena priprava", "navod k priprave",
        )
        private val roastHeadings = (dictionaries.flatMap { it.roastLevel } + listOf("roast style", "roestung"))
            .map(::words).toSet()
        private val roastLabels = roastHeadings.filterNot { "profile" in it || "profil" in it }.sortedByDescending(String::length)
        private val roastDateLabels = dictionaries.flatMap { it.roastDate }.map(::words).distinct()
        private val expiryDateLabels = dictionaries.flatMap { it.expiryDate }.map(::words).distinct()
        private val regularLabels = setOf("regular", "caffeinated", "regular coffee", "caffeinated coffee")
        private val regularOptionWords = setOf("regular", "caffeinated")
        // Only complete descriptors are excluded, including text with spaces lost by OCR.
        private const val coffeeDescriptor = "(?:coffee|coffeebeans|wholebeancoffee|groundcoffee|kava|zrnkovakava|mletakava)"
        private const val decafDescriptor = "(?:decaf|decaffeinated|caffeinefree|withoutcaffeine|nocaffeine|bezkofeinov[aye]|bezkofeinu|dekofeinizovan[aye])"
        private val decafDescription = Regex("$decafDescriptor$coffeeDescriptor?|$coffeeDescriptor$decafDescriptor")
        private val genericProduct = Regex(
            "(?:specialty|speciality|wholebean|ground|roasted|organic|vyberova|zrnkov[aey]|mlet[aey]|prazen[aey])*" +
                "$coffeeDescriptor|wholebeans?|coffeebeans?|(?:100)?(?:arabica|robusta)",
        )
        private val decafReclassificationFields = setOf("processType", "region", "variety")
        private val roastStyles = setOf(Known.FILTER, Known.ESPRESSO, Known.OMNIROAST)
        fun isRoastStyle(value: String): Boolean = knownRoast(value) in roastStyles
        private val roastScale = listOf(Known.LIGHT, Known.MEDIUM_LIGHT, Known.MEDIUM, Known.MEDIUM_DARK, Known.DARK)
        private val markedRoastDot = Regex(
            """(?i)\b([1-5])(?:st|nd|rd|th)?\s+of\s+5\s+(?:roast\s+)?(?:dots?|squares?)\s+(?:is\s+)?(?:filled|ringed|selected|marked|checked|highlighted)\b""",
        )
        private val numericDate = Regex("""(?<!\d)\d{1,4}\s*[.\-/]\s*\d{1,2}\s*[.\-/]\s*\d{1,4}(?!\d)""")

        private fun words(value: String): String =
            Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(nonWords, " ").trim()

        private fun String.containsWords(phrase: String): Boolean = phrase.isNotEmpty() && " $this ".contains(" $phrase ")

        fun isProductDescription(value: String): Boolean {
            val normalized = CoffeeMetadataNormalizer.normalizeSearch(value)
            return normalized in brandMarkers || normalized in prefixBrandMarkers ||
                isDecafDescription(value) || genericProduct.matches(normalized.replace(" ", ""))
        }

        private fun isDecafDescription(value: String): Boolean =
            decafDescription.matches(CoffeeMetadataNormalizer.normalizeSearch(value).replace(" ", ""))

        private fun captionRole(text: String): String? = when (words(text)) {
            in productLabels -> "name"
            else -> if (CoffeeMetadataNormalizer.normalizeSearch(text) in businessLocationLabels) businessLocationRole
            else BagOcrDraftFields.evidenceCaption(text)
        }

        private fun isCaptionValue(value: String): Boolean =
            !isBareCaption(value) && captionRole(BagOcrDraftFields.captionHeading(value)) == null && !isProductDescription(value)

        private fun exactKey(field: String, value: String): String? =
            CoffeeMetadataNormalizer.exactCanonicalKey(field, value.trim(), Locale.ENGLISH)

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
