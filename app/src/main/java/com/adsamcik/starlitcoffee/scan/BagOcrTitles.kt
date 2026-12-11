package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.model.CoffeeRoastLevel
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.Reading
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.captionField
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.captionHeading
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.evidenceCaption
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.isPossibleTitle
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.isUncaptionedTitleText
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.isWeightReading
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.readLine
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.readRoastery
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.reading
import com.adsamcik.starlitcoffee.util.CoffeeCountryDictionaries
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import java.text.Normalizer
import java.util.Locale

/** Finds titles supported by where the original label prints them. */
internal object BagOcrTitles {
    data class CountryLedTitle(val origin: Reading, val name: Reading)

    private val titleRoasteryWords = listOf(
        "roastery", "coffee roastery", "roasters", "coffee roasters",
        "Rösterei", "Roesterei", "Kaffeerösterei", "Kaffeeroesterei",
        "pražírna", "pražírna kávy", "torréfacteur", "torréfactrice", "torrefazione",
    ).map(CoffeeMetadataNormalizer::normalizeSearch)
    private val titleRoasteryMarkers = titleRoasteryWords.mapTo(mutableSetOf()) { it.replace(" ", "") }
    private val repeatRoasteryWords = (titleRoasteryWords + "roasting").sortedByDescending(String::length)
    private val coffeeBrandSubtitles = setOf("coffee", "single serve coffee", "coffee company", "coffee supply", "kava")
    private val editionSubtitle = Regex("(?:limited|special|seasonal|small batch) edition|(?:limitovana|specialni|sezonni) edice")
    private val productSubtitle = Regex(
        """whole bean coffee|ground coffee(?: sample)?|special(?:ty|ity) coffee|vyberova kava|zrnkov[aey] kava|(?:\p{L}+ )?espresso smes""",
    )
    private val compactPackageSubtitle = Regex(
        """(?:singleserve|smallbatch)(?:ground|filter)?coffee|wholebeans?coffee""",
    )
    private val profileHeadings = CoffeeCountryDictionaries.ALL.flatMap { it.sectionLabels.roastLevel }.filter { it.contains("profil", ignoreCase = true) }
        .mapTo(mutableSetOf(), CoffeeMetadataNormalizer::normalizeSearch)
    private val titleContextFields = setOf("origin", "processType", "roastLevel", "weight", "roastDate", "expiryDate", "tastingNotes")
    private val countryLedDetails = titleContextFields - "origin" + setOf("altitude", "variety", "region", "farm")
    private const val TITLE_PROMINENCE = 1.4f
    private const val COUNTRY_LED_TITLE_PROMINENCE = 1.15f
    private const val TITLE_MAX_GAP_IN_LINE_HEIGHTS = 5
    private val brewStyleKeys = setOf(CoffeeRoastLevel.Known.FILTER.name, CoffeeRoastLevel.Known.ESPRESSO.name,
        CoffeeRoastLevel.Known.OMNIROAST.name)

    /** A standalone title needs nearby printed details that establish its role. */
    fun readUncaptionedName(lines: List<OcrTextBlock>, forEnrichment: Boolean = false): Reading? {
        val readings = lines.mapNotNull { readLine(it, lines) }
        if (readings.any { it.field == "name" }) return null
        val roasterReadings = readings.filter { it.field == "roaster" }.ifEmpty {
            // OCR can space out letterforms on a logo. Only fold known standalone role markers.
            lines.filter { roasteryMarkerKey(it.text) in titleRoasteryMarkers }.mapNotNull { readRoastery(it, lines) }
        }.ifEmpty {
            if (forEnrichment) lines.mapNotNull { readRoasteryTitleAnchor(it, lines) } else emptyList()
        }
        val roaster = roasterReadings
            .distinctBy { it.value.lowercase(Locale.ROOT) }.singleOrNull()?.source
            ?.takeIf { it.hasLocation() }
        val direct = when {
            roaster != null -> readTitleBelowRoaster(lines, readings, roaster, forEnrichment)
            roasterReadings.isEmpty() -> readTitleAboveOrigin(lines.filter { it.hasLocation() })
            else -> null
        } ?: readCountryLedTitle(lines, readings)?.name
        if (direct != null || !forEnrichment) return direct
        return readTitleAboveProductSubtitle(lines)
            ?: readWrappedTitle(lines)
            ?: if (roasterReadings.isEmpty()) readEditionTitle(lines) else null
    }

    fun readCountryLedOrigin(
        lines: List<OcrTextBlock>,
        readings: List<Reading>,
        scanPasses: List<List<OcrTextBlock>>,
    ): Reading? = readCountryLedTitle(lines, readings)?.origin?.takeUnless {
        scanPasses.any { pass ->
            pass.any { line -> captionField(captionHeading(line.text)) == "origin" || readLine(line, pass)?.field == "origin" }
        }
    }

    /** A country and display title can lead a compact panel of explicitly captioned facts. */
    fun readCountryLedTitle(lines: List<OcrTextBlock>, readings: List<Reading>): CountryLedTitle? {
        val roaster = readings.filter { it.field == "roaster" }
            .distinctBy { printedTitleKey(it.value) }.singleOrNull()
        val anchor = roaster?.source?.takeUnless { readings.any { it.field == "name" } }
            ?.takeIf { it.hasLocation() && captionField(captionHeading(it.text.lineSequence().first())) == "roaster" }
            ?: return null
        val located = lines.filter { it.hasLocation() }
        val title = anchor.nearbyCenteredLineAbove(located) ?: return null
        val country = title.nearbyCenteredLineAbove(located)?.takeIf {
            CoffeeMetadataNormalizer.exactCanonicalKey("origin", it.text, Locale.ENGLISH) != null
        } ?: return null
        val value = title.text.trim()
        if (!isCountryLedName(value, readings)) return null
        val details = readings.filter { read ->
            val source = read.source
            read.field in countryLedDetails && source.hasLocation() &&
                source.centerY - anchor.centerY in 1f..(title.heightPx * TITLE_MAX_GAP_IN_LINE_HEIGHTS).toFloat() &&
                source.overlapsColumn(title, 0) && captionField(captionHeading(source.text.lineSequence().first())) == read.field
        }.distinctBy { it.field }
        val tallestDetail = maxOf(anchor.heightPx, details.maxOfOrNull { it.source.heightPx } ?: 0)
        // The country and explicit detail panel already establish the display line's role.
        return if (details.size >= 2 && title.heightPx >= tallestDetail * COUNTRY_LED_TITLE_PROMINENCE) {
            CountryLedTitle(Reading("origin", country.text.trim(), country), Reading("name", value, title))
        } else null
    }

    /** A transformed pass can establish the title role. Its original crop must quote the original reading. */
    fun readCorroboratedTitle(
        originalLines: List<OcrTextBlock>,
        transformedPasses: List<List<OcrTextBlock>>,
    ): Reading? {
        val alternatives = transformedPasses.mapNotNull { readUncaptionedName(it, forEnrichment = true) }
        val (key, matching) = alternatives.groupBy { printedTitleComparisonKey(it.value) }.entries.singleOrNull() ?: return null
        val original = originalLines.singleOrNull { it.hasLocation() && printedTitleComparisonKey(it.text) == key }
        if (original != null) return reading("name", original.text.trim(), original)
        val exactAgreement = matching.distinctBy { printedTitleSpellingKey(it.value) }.singleOrNull()
        return exactAgreement?.takeIf { matching.size >= 2 }
    }

    /**
     * Repeated wording can recover a title with no caption. An original photo must also
     * put it between a separate brand cue and printed package details.
     */
    fun readRepeatedProductName(photos: List<List<OcrTextBlock>>): Reading? {
        val originals = photos.map { lines -> lines.filter { it.hasLocation() }.toSet() }
            .filter { it.isNotEmpty() }.distinct()
        if (originals.size < 2) return null
        val repeats = originals.flatMap { photo -> photo.map { printedTitleKey(it.text) }.distinct() }
            .groupingBy { it }.eachCount().filterValues { it >= 2 }.keys
        if (repeats.isEmpty()) return null
        val anchors = originals.map { lines ->
            val ordered = lines.sortedBy { it.centerY }
            ordered.mapNotNull { line -> brandCueText(line, ordered)?.let { line to it } }
        }
        val nonTitleText = anchors.flatten().flatMapTo(mutableSetOf()) { it.second }
        originals.forEach { photo ->
            val lines = photo.toList()
            lines.mapNotNull { readLine(it, lines) }.filter { it.field != "name" }.forEach { reading ->
                nonTitleText += CoffeeMetadataNormalizer.normalizeSearch(reading.value)
                if (reading.field == "roaster") {
                    reading.source.text.lineSequence().mapTo(nonTitleText, CoffeeMetadataNormalizer::normalizeSearch)
                }
            }
        }
        return originals.zip(anchors).flatMap { (lines, brand) ->
            readRepeatedTitlesInPanel(lines, brand.map { it.first }, repeats, nonTitleText)
        }.distinctBy { printedTitleKey(it.value) }.singleOrNull()
    }

    private fun readRepeatedTitlesInPanel(
        lines: Set<OcrTextBlock>,
        brand: List<OcrTextBlock>,
        repeats: Set<String>,
        nonTitleText: Set<String>,
    ): List<Reading> = lines.mapNotNull { title ->
        val value = title.text.trim()
        val key = printedTitleKey(value)
        if (key !in repeats || CoffeeMetadataNormalizer.normalizeSearch(value) in nonTitleText) return@mapNotNull null
        val isBrief = value.none { it in "!?%" } && key.count { it == ' ' } < 6
        if (!isBrief || !isPossibleTitle(value)) return@mapNotNull null
        if (contextField(title) != null || isPackageSubtitle(value)) return@mapNotNull null
        val cue = brand.lastOrNull { marker ->
            title.centerY - marker.centerY in 1f..(title.heightPx * 6f) && title.overlapsColumn(marker, 0)
        } ?: return@mapNotNull null
        val packageDetails = lines.filter {
            it.centerY > cue.centerY && it.centerY - title.centerY <= title.heightPx * 8 &&
                it.heightPx < title.heightPx && it.overlapsColumn(title, title.heightPx)
        }.mapNotNull { line -> contextField(line)?.let { it to line } }
        if (packageDetails.any { (_, line) -> line.centerY <= title.centerY } ||
            packageDetails.distinctBy { it.first }.size < 2
        ) return@mapNotNull null
        reading("name", value, title)
    }

    fun brandCueText(line: OcrTextBlock, lines: List<OcrTextBlock>): List<String>? {
        val label = CoffeeMetadataNormalizer.normalizeSearch(line.text)
        val separate = roasteryMarkerKey(label) in titleRoasteryMarkers || label in repeatRoasteryWords || label == "coffee"
        if (separate) {
            val brand = line.previousCenteredDisplayLine(lines)?.text?.takeIf {
                isPossibleTitle(it) && !isPackageSubtitle(it)
            }?.let(CoffeeMetadataNormalizer::normalizeSearch)
            return if (label == "coffee" && brand == null) null else listOfNotNull(label, brand)
        }
        if (isPackageSubtitle(label)) return null
        val suffix = repeatRoasteryWords.firstOrNull { label.endsWith(" $it") }
            ?: "coffee".takeIf { label.endsWith(" coffee") }
        val prefix = repeatRoasteryWords.firstOrNull { label.startsWith("$it ") }
        return when {
            suffix != null -> listOf(label, label.removeSuffix(" $suffix"))
            prefix != null -> listOf(label, label.removePrefix("$prefix "))
            else -> null
        }
    }

    fun contextField(line: OcrTextBlock): String? {
        val heading = captionHeading(line.text)
        return evidenceCaption(heading)?.takeIf { it in titleContextFields }
            ?: "roastLevel".takeIf { CoffeeMetadataNormalizer.normalizeSearch(heading) in profileHeadings }
            ?: "weight".takeIf { BagPrintedMass.startsWithNetCaption(line.text) }
    }

    fun isPackageSubtitle(value: String): Boolean {
        val label = CoffeeMetadataNormalizer.normalizeSearch(value)
        return productSubtitle.matches(label) || editionSubtitle.matches(label) ||
            compactPackageSubtitle.matches(label.replace(" ", "")) ||
            BagLabelGrounding.isProductDescription(value)
    }

    /** Verify a returned title against two OCR lines in one pass and one column. */
    fun matchSplitTitle(value: String, lines: List<OcrTextBlock>): Reading? {
        val key = printedTitleSpellingKey(value)
        if (' ' !in key) return null
        val located = lines.filter { it.hasLocation() }.sortedBy { it.centerY }
        val brands = located.flatMap { brandCueText(it, located).orEmpty() }.toSet()
        fun titleLine(line: OcrTextBlock): Boolean {
            val text = line.text.trim()
            return isUncaptionedTitleText(text) && !isPackageSubtitle(text) && !isPrintedTitleNumber(text) &&
                text.none { it in ".,;!?/@" } && text.count(Char::isDigit) <= 2 &&
                CoffeeMetadataNormalizer.normalizeSearch(text) !in brands &&
                contextField(line) == null && readLine(line, located) == null
        }

        return located.firstNotNullOfOrNull { upper ->
            val lower = upper.nextTitleLine(located) ?: return@firstNotNullOfOrNull null
            val joined = "${upper.text.trim()} ${lower.text.trim()}"
            if (printedTitleSpellingKey(joined) != key || !titleLine(upper)) return@firstNotNullOfOrNull null
            val brewStyle = CoffeeMetadataNormalizer.exactCanonicalKey("roastLevel", lower.text, Locale.ENGLISH)
            upper.readNumberedTitle(lower) ?: if (titleLine(lower) || brewStyle in brewStyleKeys) {
                Reading("name", joined, upper.join(lower))
            } else null
        }
    }

    private fun readTitleAboveProductSubtitle(lines: List<OcrTextBlock>): Reading? {
        val located = lines.filter { it.hasLocation() }
        val candidates = located.filter {
            val label = CoffeeMetadataNormalizer.normalizeSearch(it.text)
            productSubtitle.matches(label) || compactPackageSubtitle.matches(label.replace(" ", ""))
        }
        return candidates.mapNotNull { subtitle ->
            // On angled bags adjacent line boxes can overlap. Their centers
            // still identify the line above the product description.
            val title = located.filter { line ->
                line.centerY < subtitle.centerY && subtitle.centerY - line.centerY <= line.heightPx * 2 &&
                    line.overlapsColumn(subtitle, 0)
            }.maxByOrNull { it.centerY } ?: return@mapNotNull null
            if (title.heightPx < subtitle.heightPx * 1.3f || !isPossibleTitle(title.text) ||
                isPackageSubtitle(title.text)
            ) return@mapNotNull null
            val proximity = title.heightPx * TITLE_MAX_GAP_IN_LINE_HEIGHTS
            val hasBrandCue = located.any { line ->
                if (title.centerY - line.centerY !in 1f..proximity.toFloat() || !line.overlapsColumn(title, 0)) return@any false
                roasteryMarkerKey(line.text) in titleRoasteryMarkers ||
                    hasTruncatedRoasteryMarker(line.text) ||
                    readRoasteryTitleAnchor(line, located) != null
            }
            val details = located.asSequence().filter {
                it.centerY - subtitle.centerY in 1f..(proximity * 2).toFloat() && it.overlapsColumn(title, 0)
            }
                .mapNotNull { line ->
                    contextField(line) ?: titleDetailField(line.text, allowUncaptioned = true)
                }
                .toSet()
            if (!hasBrandCue || details.size < 2) return@mapNotNull null
            reading("name", title.text.trim(), title)
        }.distinctBy { CoffeeMetadataNormalizer.normalizeSearch(it.value) }.singleOrNull()
    }

    /**
     * Two close, centered display lines above a small printed roast badge can form
     * one title when the roastery mark and the retail panel bound the same column.
     */
    private fun readWrappedTitle(lines: List<OcrTextBlock>): Reading? {
        val located = lines.filter { it.hasLocation() }.sortedBy { it.centerY }
        return located.mapNotNull { badge ->
            val badgeText = CoffeeMetadataNormalizer.normalizeSearch(badge.text)
            if (!badgeText.endsWith(" roast") ||
                CoffeeMetadataNormalizer.exactCanonicalKey("roastLevel", badge.text, Locale.ENGLISH) == null
            ) return@mapNotNull null
            val lower = badge.previousCenteredDisplayLine(located) ?: return@mapNotNull null
            val upper = lower.previousCenteredDisplayLine(located) ?: return@mapNotNull null
            val display = listOf(upper, lower)
            val isNameText = display.all {
                isPossibleTitle(it.text) && !isPackageSubtitle(it.text) && brandCueText(it, located) == null
            }
            val similarHeight = minOf(upper.heightPx, lower.heightPx) >= maxOf(upper.heightPx, lower.heightPx) * 0.6f
            if (!isNameText || !similarHeight || display.any { it.heightPx < badge.heightPx * 1.3f }) return@mapNotNull null
            val hasRoasteryAbove = located.any {
                upper.centerY - it.centerY in 1f..(upper.heightPx * 3f) && it.overlapsColumn(upper, 0) &&
                    (roasteryMarkerKey(it.text) in titleRoasteryMarkers || readRoasteryTitleAnchor(it, located) != null)
            }
            val details = located.asSequence().filter {
                it.centerY - badge.centerY in 1f..(upper.heightPx * 5f) && it.overlapsColumn(upper, upper.heightPx)
            }.mapNotNull(::contextField).toSet()
            if (!hasRoasteryAbove || details.size < 2) return@mapNotNull null
            reading("name", "${upper.text.trim()} ${lower.text.trim()}", upper.join(lower))
        }.distinctBy { printedTitleKey(it.value) }.singleOrNull()
    }

    private fun OcrTextBlock.previousCenteredDisplayLine(lines: List<OcrTextBlock>): OcrTextBlock? =
        lines.lastOrNull { it.centerY < centerY && it.overlapsColumn(this, 0) }?.takeIf {
            centeredWith(it) && centerY - it.centerY <= maxOf(heightPx, it.heightPx) * 1.4f
        }

    private fun hasTruncatedRoasteryMarker(text: String): Boolean =
        CoffeeMetadataNormalizer.normalizeSearch(text).split(' ').any { token ->
            token.length >= 6 && titleRoasteryWords.any { ' ' !in it && it.length > token.length && it.startsWith(token) }
        }

    private fun readEditionTitle(lines: List<OcrTextBlock>): Reading? {
        if (lines.size != 2 || lines.any { !it.hasLocation() }) return null
        val (title, subtitle) = lines.sortedBy { it.topPx }
        val aligned = subtitle.topPx - title.bottom in 0..title.heightPx &&
            subtitle.heightPx <= title.heightPx && subtitle.centeredWith(title)
        val isTitle = isPossibleTitle(title.text) && !BagLabelGrounding.isProductDescription(title.text)
        if (!aligned || !isTitle || !editionSubtitle.matches(CoffeeMetadataNormalizer.normalizeSearch(subtitle.text))) return null
        return reading("name", title.text.trim(), title)
    }

    private fun readTitleBelowRoaster(
        lines: List<OcrTextBlock>,
        readings: List<Reading>,
        roaster: OcrTextBlock,
        excludeDescriptors: Boolean,
    ): Reading? {
        val belowRoaster = lines.filter { it.hasLocation() && it.topPx >= roaster.bottom }
        val firstDetail = firstTitleDetail(belowRoaster, readings, roaster, excludeDescriptors) ?: return null
        val titleArea = belowRoaster.filter { it.bottom <= firstDetail.topPx }
        val candidates = titleArea.filterNot { isPrintedTitleNumber(it.text) }.filter { line ->
            line.overlapsColumn(roaster, roaster.heightPx) &&
                line.overlapsColumn(firstDetail, firstDetail.heightPx * 2) && isPossibleTitle(line.text) &&
                (!excludeDescriptors || !BagLabelGrounding.isProductDescription(line.text))
        }
        val title = candidates.maxByOrNull { it.heightPx } ?: return null
        val requiredHeight = maxOf(firstDetail.heightPx, candidates.filter { it !== title }.maxOfOrNull { it.heightPx } ?: 0)
        val maxGap = title.heightPx * TITLE_MAX_GAP_IN_LINE_HEIGHTS
        val closeToAnchors = title.topPx - roaster.bottom <= maxGap && firstDetail.topPx - title.bottom <= maxGap
        val value = title.text.trim()
        val repeatsRoaster = roaster.text.lineSequence().any { it.trim().equals(value, ignoreCase = true) }
        return title.takeIf { closeToAnchors && !repeatsRoaster && it.heightPx >= requiredHeight * TITLE_PROMINENCE }
            ?.let { titleLine ->
                val nextLine = titleLine.nextTitleLine(titleArea.sortedBy { it.centerY })
                nextLine?.let(titleLine::readNumberedTitle) ?: reading("name", value, titleLine)
            }
    }

    private fun readTitleAboveOrigin(lines: List<OcrTextBlock>): Reading? = lines.mapNotNull { origin ->
        CoffeeMetadataNormalizer.exactCanonicalKey("origin", origin.text, Locale.ENGLISH) ?: return@mapNotNull null
        val previous = origin.previousLabelLine(lines) ?: return@mapNotNull null
        val hasDecafSubheading = previous.text.length <= 30 && CoffeeMetadataNormalizer.containsDecafMarker(previous.text)
        val title = if (hasDecafSubheading) previous.previousLabelLine(lines) else previous
        title ?: return@mapNotNull null
        val value = title.text.trimEnd { it.isWhitespace() || it in "-–—" }.trimStart()
        if (!isPossibleTitle(value) || '%' in value || CoffeeMetadataNormalizer.containsDecafMarker(value)) return@mapNotNull null
        val countryAndTitle = CoffeeMetadataNormalizer.normalizeSearch("${origin.text} $value")
        val hasRepeatedTitle = title.heightPx >= origin.heightPx * TITLE_PROMINENCE && lines.any { line ->
            val text = CoffeeMetadataNormalizer.normalizeSearch(line.text)
            text == countryAndTitle || text.startsWith("$countryAndTitle ")
        }
        if (!hasDecafSubheading && !hasRepeatedTitle) return@mapNotNull null
        val detailFields = lines.asSequence()
            .filter { it.topPx - origin.bottom in 0..(origin.heightPx * 12) && it.overlapsColumn(origin, origin.heightPx * 2) }
            .mapNotNull { titleDetailField(it.text.trim(), allowUncaptioned = hasRepeatedTitle) }.toSet()
        if (detailFields.size < 2) return@mapNotNull null
        reading("name", value, title)
    }.distinctBy { it.value.lowercase(Locale.ROOT) }.singleOrNull()

    private fun titleDetailField(text: String, allowUncaptioned: Boolean): String? {
        val field = captionField(captionHeading(text))
        return when {
            field != null -> field.takeIf { it != "name" && it != "roaster" && it != "origin" }
            // A decaf badge alone cannot distinguish a brand from a product title.
            !allowUncaptioned -> null
            isWeightReading(text) -> "weight"
            CoffeeMetadataNormalizer.exactCanonicalKey("roastLevel", text, Locale.ENGLISH) != null -> "roastLevel"
            else -> null
        }
    }

    private fun OcrTextBlock.previousLabelLine(lines: List<OcrTextBlock>): OcrTextBlock? = lines
        .filter { line ->
            line.topPx < topPx && topPx - line.bottom in 0..maxOf(heightPx, line.heightPx) &&
                line.overlapsColumn(this, 0)
        }.maxByOrNull { it.bottom }

    private fun firstTitleDetail(
        lines: List<OcrTextBlock>,
        readings: List<Reading>,
        roaster: OcrTextBlock,
        forEnrichment: Boolean,
    ): OcrTextBlock? {
        val resolved = readings.filter { it.field != "roaster" }.map(Reading::source)
            .filter { it.hasLocation() && it.topPx >= roaster.bottom }
        val printed = lines.mapNotNull { line ->
            val text = line.text.trim()
            val field = captionField(captionHeading(text)) ?: when {
                isWeightReading(text) -> "weight"
                forEnrichment && BagPrintedMass.afterNetCaption(text).isNotEmpty() -> "weight"
                forEnrichment -> titleDetailField(text, allowUncaptioned = true)
                else -> null
            } ?: return@mapNotNull null
            if (field == "name" || field == "roaster") null else field to line
        }
        // Clearly printed captions can bound a title even when OCR fails to pair adjacent cells.
        if (resolved.isEmpty() && printed.distinctBy { it.first }.size < 2) return null
        return (resolved + printed.map { it.second }).minByOrNull { it.topPx }
    }

    private fun readRoasteryTitleAnchor(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? {
        val value = CoffeeMetadataNormalizer.normalizeSearch(line.text)
        return when {
            titleRoasteryWords.any { value.startsWith("$it ") || value.endsWith(" $it") } ->
                reading("roaster", line.text.trim(), line)
            !line.hasLocation() -> null
            value in coffeeBrandSubtitles -> line.previousLabelLine(lines)
                ?.takeIf { it.centeredWith(line) && it.heightPx >= line.heightPx && isBrandName(it.text) }
                ?.let { brand -> reading("roaster", "${brand.text.trim()} ${line.text.trim()}", brand.join(line)) }
            value == "prazirna" || value == "rosterei" -> readBrandBelowMarker(line, lines)
            else -> null
        }
    }

    private fun readBrandBelowMarker(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? {
        val brand = lines.filter { it.hasLocation() && it.topPx >= line.bottom && it.centeredWith(line) }
            .minByOrNull { it.topPx } ?: return null
        if (brand.topPx - line.bottom > maxOf(line.heightPx, brand.heightPx) || !isBrandName(brand.text)) return null
        return reading("roaster", "${line.text.trim()} ${brand.text.trim()}", line.join(brand))
    }

    private fun isBrandName(value: String): Boolean = isPossibleTitle(value) && !BagLabelGrounding.isProductDescription(value)
}

private fun OcrTextBlock.nearbyCenteredLineAbove(lines: List<OcrTextBlock>): OcrTextBlock? =
    lines.filter { it.centerY < centerY && it.overlapsColumn(this, 0) }.maxByOrNull { it.centerY }?.takeIf {
        centeredWith(it) && centerY - it.centerY <= maxOf(heightPx, it.heightPx) * 2f
    }

private fun isCountryLedName(value: String, readings: List<Reading>): Boolean {
    val plausibleTitle = isPossibleTitle(value) && !BagOcrTitles.isPackageSubtitle(value) &&
        !CoffeeMetadataNormalizer.containsDecafMarker(value)
    val key = printedTitleKey(value)
    return plausibleTitle && readings.none {
        it.field in setOf("farm", "roaster", "region", "variety") && printedTitleKey(it.value) == key
    }
}

private fun roasteryMarkerKey(text: String): String = CoffeeMetadataNormalizer.normalizeSearch(text).replace(" ", "")

private val titleWhitespace = Regex("""\s+""")
private val latinDiacritics = Regex("""(\p{sc=Latin})\p{Mn}+""")
private const val TITLE_NUMBER_PATTERN = """(?:no\.|n[°º]|№|č\.)\s*\d{1,3}"""
private val titleNumber = Regex(TITLE_NUMBER_PATTERN, RegexOption.IGNORE_CASE)
private val titleNumberSuffix = Regex("""\s+$TITLE_NUMBER_PATTERN$""", RegexOption.IGNORE_CASE)
private val packageNumberHeadings = setOf(
    "lot", "batch", "roast batch", "production batch", "serial", "order", "item", "barcode",
    "sarze", "cislo sarze", "lote", "numero de lote", "numero du lot", "charge", "chargennummer",
    "partita", "partie", "numer partii", "партия",
)

internal fun printedTitleKey(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFC).trim().lowercase(Locale.ROOT).replace(titleWhitespace, " ")

internal fun isNumberedTitleBase(value: String): Boolean =
    !value.any(Char::isDigit) && CoffeeMetadataNormalizer.normalizeSearch(value) !in packageNumberHeadings

internal fun printedTitleBase(value: String): String = titleNumberSuffix.replace(value, "")

private fun isPrintedTitleNumber(value: String): Boolean = titleNumber.matches(value.trim())

internal fun OcrTextBlock.readNumberedTitle(lower: OcrTextBlock): Reading? {
    val base = text.trim()
    if (!isNumberedTitleBase(base) || !isPrintedTitleNumber(lower.text)) return null
    return Reading("name", "$base ${lower.text.trim()}", join(lower))
}

/** Match spacing around a printed title number without changing either reading. */
internal fun printedTitleSpellingKey(value: String): String = printedTitleKey(value).replace(titleNumberSuffix) {
    " " + it.value.replace(titleWhitespace, "")
}

/** Only Latin accents and title-number spacing may differ across otherwise identical title readings. */
internal fun printedTitleComparisonKey(value: String): String =
    Normalizer.normalize(printedTitleSpellingKey(value), Normalizer.Form.NFD).replace(latinDiacritics, "$1")

/** Use the original front spelling when both panels identify the same title with different accents. */
internal fun selectEnrichmentTitle(readings: List<BagFieldCandidate>): BagFieldCandidate? {
    val distinct = readings.sortedBy { it.previewRect == null }.distinctBy { printedTitleSpellingKey(it.value) }
    distinct.singleOrNull()?.let { return it }
    val front = distinct.singleOrNull { it.side == BagCaptureSide.FRONT && it.previewRect != null } ?: return null
    val back = readings.filter { it.side == BagCaptureSide.BACK && it.previewRect != null }
    if (back.isEmpty()) return null
    val key = printedTitleComparisonKey(front.value)
    return front.takeIf { distinct.all { printedTitleComparisonKey(it.value) == key } }
}

internal fun OcrTextBlock.nextTitleLine(lines: List<OcrTextBlock>): OcrTextBlock? =
    lines.firstOrNull { it.centerY > centerY && it.overlapsColumn(this, 0) }?.takeIf {
        centeredWith(it) && it.centerY - centerY <= heightPx * 1.5f &&
            it.heightPx >= heightPx * 0.4f && it.heightPx <= heightPx * 1.1f
    }
