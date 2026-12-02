package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.util.CoffeeCountryDictionaries
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.DateParser
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Reads printed caption/value pairs and a visually distinct title. */
internal object BagOcrDraftFields {
    data class Reading(val field: String, val value: String, val source: OcrTextBlock)

    private val dictionaries = CoffeeCountryDictionaries.ALL.map { it.sectionLabels }
    private val regionCaptions = setOf("region", "growing region", "région", "anbauregion")
    private val captions = mapOf(
        "name" to listOf("coffee name", "product name", "blend name"),
        "roaster" to listOf("roaster", "roasted by", "roastery", "coffee roasters"),
        "origin" to dictionaries.flatMap { it.origin }.filterNot { it.lowercase(Locale.ROOT) in regionCaptions },
        "region" to regionCaptions.toList(),
        "farm" to dictionaries.flatMap { it.farm },
        "variety" to dictionaries.flatMap { it.variety },
        "processType" to dictionaries.flatMap { it.processType },
        "roastLevel" to dictionaries.flatMap { it.roastLevel }.filterNot { it.contains("profil", ignoreCase = true) },
        "tastingNotes" to dictionaries.flatMap { it.tastingNotes },
        "altitude" to listOf("altitude", "elevation"),
        "weight" to dictionaries.flatMap { it.weight },
        "roastDate" to dictionaries.flatMap { it.roastDate },
        "expiryDate" to dictionaries.flatMap { it.expiryDate },
    ).flatMap { (field, labels) -> labels.map { it.lowercase(Locale.ROOT) to field } }
        .groupBy({ it.first }, { it.second })
        .mapNotNull { (label, fields) -> fields.distinct().singleOrNull()?.let { label to it } }
        .toMap()

    private val controlled = setOf("origin", "processType", "roastLevel")
    private val dateFields = setOf("roastDate", "expiryDate")
    private val dateCaptions = captions.filterValues { it in dateFields }
        .entries.groupBy({ CoffeeMetadataNormalizer.normalizeSearch(it.key) }, { it.value })
        .mapNotNull { (label, fields) -> fields.distinct().singleOrNull()?.let { label to it } }.toMap()
    private val evidenceCaptions = captions.entries
        .groupBy({ CoffeeMetadataNormalizer.normalizeSearch(it.key) }, { it.value })
        .mapNotNull { (label, fields) -> fields.distinct().singleOrNull()?.let { label to it } }.toMap() +
        mapOf("oblast" to "region", "pestitelska oblast" to "region")
    private val typed = controlled + dateFields + setOf("weight", "altitude")
    private val typedCaptions = captions.keys.filter { captions[it] in typed }.sortedByDescending(String::length)
    private val roasteryMarker = Regex("roastery|(?:coffee )?roasters|rösterei|pražírna", RegexOption.IGNORE_CASE)
    private val titleRoasteryWords = listOf(
        "roastery", "coffee roastery", "roasters", "coffee roasters",
        "Rösterei", "Roesterei", "Kaffeerösterei", "Kaffeeroesterei",
        "pražírna", "pražírna kávy", "torréfacteur", "torréfactrice", "torrefazione",
    ).map(CoffeeMetadataNormalizer::normalizeSearch)
    private val titleRoasteryMarkers = titleRoasteryWords.mapTo(mutableSetOf()) { it.replace(" ", "") }
    private val repeatRoasteryWords = (titleRoasteryWords + "roasting").sortedByDescending(String::length)
    private val weight = Regex("""\d{1,4}(?:[.,]\d{1,3})?\s*(?:g|kg|oz|lb)""", RegexOption.IGNORE_CASE)
    private val altitude = Regex("""\d{2,4}(?:\s*[-–—]\s*\d{2,4})?\s*(?:m|masl|m\s*a\.?s\.?l\.?)?""", RegexOption.IGNORE_CASE)
    private val coffeeBrandSubtitles = setOf("coffee", "single serve coffee", "coffee company", "coffee supply", "kava")
    private val editionSubtitle = Regex("(?:limited|special|seasonal|small batch) edition|(?:limitovana|specialni|sezonni) edice")
    private val productSubtitle = Regex(
        """whole bean coffee|ground coffee(?: sample)?|special(?:ty|ity) coffee|vyberova kava|zrnkov[aey] kava|(?:\p{L}+ )?espresso smes""",
    )
    private val compactPackageSubtitle = Regex(
        """(?:singleserve|smallbatch)(?:ground|filter)?coffee|wholebeans?coffee""",
    )
    private val profileHeadings = dictionaries.flatMap { it.roastLevel }.filter { it.contains("profil", ignoreCase = true) }
        .mapTo(mutableSetOf(), CoffeeMetadataNormalizer::normalizeSearch)
    private val titleContextFields = setOf("origin", "processType", "roastLevel", "weight", "roastDate", "expiryDate", "tastingNotes")
    private val titleWhitespace = Regex("""\s+""")
    private const val TITLE_NUMBER_PATTERN = """(?:no\.|n[°º]|№|č\.)\s*\d{1,3}"""
    private val titleNumber = Regex(TITLE_NUMBER_PATTERN, RegexOption.IGNORE_CASE)
    private val titleNumberSuffix = Regex("""\s+$TITLE_NUMBER_PATTERN$""", RegexOption.IGNORE_CASE)
    private val packageNumberHeadings = setOf(
        "lot", "batch", "roast batch", "production batch", "serial", "order", "item", "barcode",
        "sarze", "cislo sarze", "lote", "numero de lote", "numero du lot", "charge", "chargennummer",
        "partita", "partie", "numer partii", "партия",
    )
    private const val TITLE_PROMINENCE = 1.4f
    private const val TITLE_MAX_GAP_IN_LINE_HEIGHTS = 5

    fun read(lines: List<OcrTextBlock>): List<Reading> {
        val recognized = lines.mapNotNull { line -> readLine(line, lines) }
        return recognized.groupBy(Reading::field).values.mapNotNull { readings ->
            // A repeated word does not break agreement, but two distinct printed values do.
            readings.distinctBy { it.value.lowercase(Locale.ROOT) }.singleOrNull()
        }
    }

    fun evidenceCaption(text: String): String? = evidenceCaptions[CoffeeMetadataNormalizer.normalizeSearch(text)]

    /** Bind a net-weight label to its own nearby cell before OCR reading order is flattened. */
    fun readLocatedNetWeights(lines: List<OcrTextBlock>): List<Reading> =
        lines.filter { it.hasLocation() }.mapNotNull { heading ->
            val inline = BagPrintedMass.afterNetCaption(heading.text)
            if (inline.isNotEmpty()) {
                Reading("weight", (inline.firstOrNull { it.metric } ?: inline.first()).value, heading)
            } else if (BagPrintedMass.isNetCaption(heading.text)) {
                val neighbors = lines.mapNotNull neighbor@ { neighbor ->
                    if (!neighbor.hasLocation()) return@neighbor null
                    val distance = captionValueDistance(heading, neighbor, lines) ?: return@neighbor null
                    val competesWithDose = lines.any {
                        it.hasLocation() && BagPrintedMass.isDoseCaption(it.text) &&
                            captionValueDistance(it, neighbor, lines)?.let { gap -> gap <= distance } == true
                    }
                    if (competesWithDose) return@neighbor null
                    val amounts = BagPrintedMass.read(neighbor.text)
                    val value = amounts.firstOrNull { it.metric } ?: amounts.firstOrNull() ?: return@neighbor null
                    Reading("weight", value.value, heading.join(neighbor)) to distance
                }
                val nearest = neighbors.minOfOrNull { it.second } ?: return@mapNotNull null
                neighbors.filter { it.second == nearest }.map { it.first }.distinctBy(Reading::value).singleOrNull()
            } else null
        }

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
        }
        if (direct != null || !forEnrichment) return direct
        return readTitleAboveProductSubtitle(lines)
            ?: readWrappedTitle(lines)
            ?: if (roasterReadings.isEmpty()) readEditionTitle(lines) else null
    }

    /** Title alternatives for Mindlayer to review. Each pair is from one OCR pass and one column. */
    fun nameShortlist(lines: List<OcrTextBlock>, corroboratedBrands: Set<String> = emptySet()): List<Reading> {
        val located = lines.filter { it.hasLocation() }.sortedBy { it.centerY }
        if (located.isEmpty()) return emptyList()
        val medianHeight = located.map { it.heightPx }.sorted()[located.size / 2]
        val brandText = brandCueKeys(located) + corroboratedBrands
        val splitBrand = splitBrandLines(located, corroboratedBrands)
        val titles = located.filter { line ->
            line.heightPx >= medianHeight && line !in splitBrand && isShortTitleLine(line, located, brandText)
        }.sortedByDescending { it.heightPx }
        return titles.flatMap { upper ->
            val lower = upper.nextTitleLine(located)
            val pair = lower?.takeIf {
                it !in splitBrand && (isShortTitleLine(it, located, brandText) || isBrewStyleContinuation(it.text) ||
                    isNumberedTitleContinuation(upper, it))
            }?.let {
                reading("name", "${upper.text.trim()} ${it.text.trim()}", upper.join(it))
            }
            listOfNotNull(pair, reading("name", upper.text.trim(), upper))
        }.distinctBy { printedTitleKey(it.value) }.take(MAX_SHORTLIST_PER_PASS)
    }

    fun corroboratedBrandKeys(passes: List<List<OcrTextBlock>>): Set<String> =
        passes.flatMap(::brandCueKeys).groupingBy { it }.eachCount().filterValues { it >= 2 }.keys

    private fun brandCueKeys(lines: List<OcrTextBlock>): Set<String> {
        val located = lines.filter { it.hasLocation() }.sortedBy { it.centerY }
        return located.flatMap { brandCueText(it, located).orEmpty() }.toSet()
    }

    private fun splitBrandLines(lines: List<OcrTextBlock>, brands: Set<String>): Set<OcrTextBlock> {
        if (brands.isEmpty()) return emptySet()
        return buildSet {
            for (left in lines) {
                val right = lines.filter { it.leftPx - left.right in 0..left.heightPx && left.sharesRow(it) }
                    .minByOrNull { it.leftPx } ?: continue
                val combined = CoffeeMetadataNormalizer.normalizeSearch(left.text + " " + right.text)
                if (combined in brands) {
                    add(left)
                    add(right)
                }
            }
        }
    }

    private fun isShortTitleLine(line: OcrTextBlock, lines: List<OcrTextBlock>, brandText: Set<String>): Boolean {
        val text = line.text.trim()
        val key = CoffeeMetadataNormalizer.normalizeSearch(text)
        val number = titleNumberSuffix.find(text)
        val base = number?.let { text.take(it.range.first) } ?: text
        return text.length <= MAX_TITLE_OPTION_CHARS && text.split(titleWhitespace).size <= MAX_TITLE_OPTION_WORDS &&
            isPossibleTitle(base) && !isPackageSubtitle(base) && base.none { it in ".,;!?/@" } &&
            base.count(Char::isDigit) <= 2 && key !in brandText &&
            (number == null || isNumberedTitleBase(base) && CoffeeMetadataNormalizer.normalizeSearch(base) !in brandText) &&
            contextField(line) == null && readLine(line, lines) == null
    }

    private fun isNumberedTitleContinuation(upper: OcrTextBlock, lower: OcrTextBlock): Boolean {
        val title = upper.text.trim()
        return isNumberedTitleBase(title) && !hasTitleNumber(title) && titleNumber.matches(lower.text.trim())
    }

    private fun isNumberedTitleBase(value: String): Boolean =
        !value.any(Char::isDigit) && CoffeeMetadataNormalizer.normalizeSearch(value) !in packageNumberHeadings

    fun hasTitleNumber(value: String): Boolean = titleNumberSuffix.containsMatchIn(value)

    /** Match spacing around a printed title number without changing either reading. */
    fun shortlistTitleKey(value: String): String = printedTitleKey(value).replace(titleNumberSuffix) {
        " " + it.value.replace(titleWhitespace, "")
    }

    private fun OcrTextBlock.nextTitleLine(lines: List<OcrTextBlock>): OcrTextBlock? =
        lines.firstOrNull { it.centerY > centerY && it.overlapsColumn(this, 0) }?.takeIf {
            centeredWith(it) && it.centerY - centerY <= heightPx * 1.5f &&
                it.heightPx >= heightPx * 0.4f && it.heightPx <= heightPx * 1.1f
        }

    private fun isBrewStyleContinuation(text: String): Boolean =
        CoffeeMetadataNormalizer.exactCanonicalKey("roastLevel", text, Locale.ENGLISH) in brewStyleKeys

    private val brewStyleKeys = listOf("Filter", "Espresso", "Omniroast").mapNotNull {
        CoffeeMetadataNormalizer.exactCanonicalKey("roastLevel", it, Locale.ENGLISH)
    }.toSet()
    private const val MAX_SHORTLIST_PER_PASS = 6
    private const val MAX_TITLE_OPTION_CHARS = 55
    private const val MAX_TITLE_OPTION_WORDS = 6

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

    private fun brandCueText(line: OcrTextBlock, lines: List<OcrTextBlock>): List<String>? {
        val label = CoffeeMetadataNormalizer.normalizeSearch(line.text)
        val separate = label in repeatRoasteryWords || label == "coffee"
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

    private fun contextField(line: OcrTextBlock): String? {
        val heading = captionHeading(line.text)
        return evidenceCaption(heading)?.takeIf { it in titleContextFields }
            ?: "roastLevel".takeIf { CoffeeMetadataNormalizer.normalizeSearch(heading) in profileHeadings }
            ?: "weight".takeIf { BagPrintedMass.startsWithNetCaption(line.text) }
    }

    private fun isPackageSubtitle(value: String): Boolean {
        val label = CoffeeMetadataNormalizer.normalizeSearch(value)
        return productSubtitle.matches(label) || editionSubtitle.matches(label) ||
            compactPackageSubtitle.matches(label.replace(" ", "")) ||
            BagLabelGrounding.isProductDescription(value)
    }

    fun printedTitleKey(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFC).trim().lowercase(Locale.ROOT).replace(titleWhitespace, " ")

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
        val close = subtitle.topPx - title.bottom in 0..title.heightPx
        if (!close || subtitle.heightPx > title.heightPx || !subtitle.centeredWith(title) ||
            !editionSubtitle.matches(CoffeeMetadataNormalizer.normalizeSearch(subtitle.text)) || !isPossibleTitle(title.text) ||
            BagLabelGrounding.isProductDescription(title.text)
        ) return null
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
        val candidates = belowRoaster.filter { line ->
            line.bottom <= firstDetail.topPx && line.overlapsColumn(roaster, roaster.heightPx) &&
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
            ?.let { reading("name", value, it) }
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
            weight.matches(text) -> "weight"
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
                weight.matches(text) -> "weight"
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

    private fun roasteryMarkerKey(text: String): String = CoffeeMetadataNormalizer.normalizeSearch(text).replace(" ", "")

    private fun readRoasteryTitleAnchor(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? {
        val value = CoffeeMetadataNormalizer.normalizeSearch(line.text)
        if (titleRoasteryWords.any { value.startsWith("$it ") || value.endsWith(" $it") }) {
            return reading("roaster", line.text.trim(), line)
        }
        if (value in coffeeBrandSubtitles && line.hasLocation()) {
            val brand = line.previousLabelLine(lines)?.takeIf { it.centeredWith(line) && it.heightPx >= line.heightPx &&
                isPossibleTitle(it.text) && !BagLabelGrounding.isProductDescription(it.text) } ?: return null
            return reading("roaster", brand.text.trim() + " " + line.text.trim(), brand.join(line))
        }
        if (value !in setOf("prazirna", "rosterei") || !line.hasLocation()) return null
        val brand = lines.filter { it.hasLocation() && it.topPx >= line.bottom && it.centeredWith(line) }
            .minByOrNull { it.topPx } ?: return null
        if (brand.topPx - line.bottom > maxOf(line.heightPx, brand.heightPx) || !isPossibleTitle(brand.text) ||
            BagLabelGrounding.isProductDescription(brand.text)
        ) return null
        return reading("roaster", "${line.text.trim()} ${brand.text.trim()}", line.join(brand))
    }

    private fun isPossibleTitle(text: String): Boolean {
        val value = text.trim()
        val standalone = value.length in 2..100 && value.count(Char::isLetter) >= 2 && ':' !in value && '：' !in value
        return standalone && !isCaption(value) && controlled.none { field ->
            CoffeeMetadataNormalizer.exactCanonicalKey(field, value, Locale.ENGLISH) != null
        }
    }

    private fun readLine(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? {
        val text = line.text.trim()
        val separator = text.indexOfFirst { it == ':' || it == '：' }
        val heading = (if (separator >= 0) text.substring(0, separator) else text).trim().lowercase(Locale.ROOT)
        val field = captionField(heading)
        if (field != null) {
            val inline = if (separator >= 0) text.substring(separator + 1).trim() else ""
            if (inline.isNotEmpty()) return reading(field, inline, line)
            if (separator < 0 && roasteryMarker.matches(text)) return readRoastery(line, lines)
            val neighbor = if (field in dateFields) dateNeighbor(line, lines) else valueNeighbor(line, lines)
            return neighbor?.let { reading(field, it.text.trim(), line.join(it)) }
        }
        val typedHeading = typedCaptions.firstOrNull { text.startsWith("$it ", ignoreCase = true) }
        if (typedHeading != null) return reading(captions.getValue(typedHeading), text.drop(typedHeading.length).trim(), line)
        return if (roasteryMarker.matches(text)) readRoastery(line, lines) else null
    }

    private fun reading(field: String, value: String, source: OcrTextBlock): Reading? =
        value.takeIf { validValue(field, it) }?.let { Reading(field, it, source) }

    private fun validValue(field: String, value: String): Boolean = when (field) {
        in controlled -> CoffeeMetadataNormalizer.exactCanonicalKey(field, value, Locale.ENGLISH) != null
        "weight" -> weight.matches(value)
        "altitude" -> altitude.matches(value)
        "roastDate", "expiryDate" -> DateParser.parseExact(value) != null
        else -> value.length in 2..100 && value.any(Char::isLetter) && !isCaption(value)
    }

    private fun isCaption(value: String): Boolean {
        val heading = captionHeading(value)
        return captionField(heading) != null || typedCaptions.any { heading.startsWith("$it ") }
    }

    private fun captionField(heading: String): String? =
        captions[heading] ?: dateCaptions[CoffeeMetadataNormalizer.normalizeSearch(heading)]

    private fun captionHeading(value: String): String =
        value.substringBefore(':').substringBefore('：').trim().lowercase(Locale.ROOT)

    private fun readRoastery(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? {
        if (!line.hasLocation()) return null
        val brand = lines.filter { it.hasLocation() && it.bottom <= line.topPx && it.centeredWith(line) }
            .maxByOrNull { it.bottom } ?: return null
        if (line.topPx - brand.bottom > maxOf(line.heightPx, brand.heightPx) * 2 || isCaption(brand.text)) return null
        if (brand.text.trim().count(Char::isLetter) < 2) return null
        val source = brand.join(line)
        return reading("roaster", "${brand.text.trim()} ${line.text.trim()}", source)
    }

    private fun dateNeighbor(heading: OcrTextBlock, lines: List<OcrTextBlock>): OcrTextBlock? {
        if (!heading.hasLocation()) return null
        val role = captionField(captionHeading(heading.text))
        val otherHeadings = lines.filter {
            it !== heading && it.hasLocation() && captionField(it.text.trim().trimEnd(':', '：').trim().lowercase(Locale.ROOT))
                .let { field -> field in dateFields && field != role }
        }
        val choices = lines.mapNotNull { value ->
            if (!value.hasLocation()) return@mapNotNull null
            val distance = captionValueDistance(heading, value, lines) ?: return@mapNotNull null
            if (DateParser.parseExact(value.text) == null) return@mapNotNull null
            if (otherHeadings.any { other -> captionValueDistance(other, value, lines)?.let { it <= distance } == true }) null
            else value to distance
        }
        val nearest = choices.minOfOrNull { it.second } ?: return null
        return choices.filter { it.second == nearest }.map { it.first }
            .distinctBy { DateParser.parseExact(it.text) }.singleOrNull()
    }

    private fun captionValueDistance(heading: OcrTextBlock, value: OcrTextBlock, lines: List<OcrTextBlock>): Float? {
        val height = maxOf(heading.heightPx, value.heightPx)
        val rightGap = value.leftPx - heading.right
        val rowOffset = abs(value.centerY - heading.centerY)
        if (rightGap >= 0 && rightGap <= heading.imageWidthPx * 0.4 && heading.sharesRow(value)) {
            // A caption for a different item can also appear on this row.
            val blocked = lines.any {
                it.hasLocation() && it.leftPx >= heading.right && it.right <= value.leftPx && heading.sharesRow(it)
            }
            return if (blocked) null else rightGap + rowOffset
        }
        val verticalGap = value.topPx - heading.bottom
        if (verticalGap in 0..(height * 1.5f).toInt() &&
            minOf(value.right, heading.right) > maxOf(value.leftPx, heading.leftPx)
        ) {
            val blocked = lines.any { line ->
                line.hasLocation() && line.topPx >= heading.bottom && line.bottom <= value.topPx &&
                    line.overlapsColumn(heading, 0) && line.overlapsColumn(value, 0)
            }
            if (!blocked) {
                val columnOffset = minOf(abs(value.leftPx - heading.leftPx).toFloat(), abs(value.centerX - heading.centerX))
                return verticalGap + columnOffset
            }
        }
        return null
    }

    private fun valueNeighbor(heading: OcrTextBlock, lines: List<OcrTextBlock>): OcrTextBlock? {
        if (!heading.hasLocation()) return null
        val neighbors = lines.filter { it !== heading && it.hasLocation() }
        val right = neighbors.filter { value ->
            value.leftPx >= heading.right && value.leftPx - heading.right <= heading.imageWidthPx * 0.4 &&
                heading.sharesRow(value)
        }.minWithOrNull(compareBy<OcrTextBlock> { abs(it.centerY - heading.centerY) }.thenBy { it.leftPx })
        if (right != null && !isCaption(right.text)) return right
        return neighbors.filter { value ->
            value.topPx >= heading.bottom && value.topPx - heading.bottom <= maxOf(heading.heightPx, value.heightPx) * 1.5 &&
                minOf(value.right, heading.right) > maxOf(value.leftPx, heading.leftPx)
        }.minByOrNull { it.topPx }?.takeUnless { isCaption(it.text) }
    }

    private fun OcrTextBlock.hasLocation(): Boolean = widthPx > 0 && heightPx > 0 && imageWidthPx > 0 && imageHeightPx > 0
    private val OcrTextBlock.right: Int get() = leftPx + widthPx
    private val OcrTextBlock.bottom: Int get() = topPx + heightPx
    private val OcrTextBlock.centerY: Float get() = topPx + heightPx / 2f
    private val OcrTextBlock.centerX: Float get() = leftPx + widthPx / 2f

    private fun OcrTextBlock.sharesRow(other: OcrTextBlock): Boolean =
        abs(centerY - other.centerY) <= minOf(heightPx, other.heightPx) * 0.55

    private fun OcrTextBlock.centeredWith(other: OcrTextBlock): Boolean =
        abs(centerX - other.centerX) <= maxOf(widthPx, other.widthPx) * 0.3

    private fun OcrTextBlock.overlapsColumn(other: OcrTextBlock, tolerance: Int): Boolean =
        leftPx <= other.right + tolerance && other.leftPx <= right + tolerance

    private fun OcrTextBlock.join(other: OcrTextBlock): OcrTextBlock {
        val left = minOf(leftPx, other.leftPx)
        val top = minOf(topPx, other.topPx)
        return OcrTextBlock(
            text = "${text.trim()}\n${other.text.trim()}",
            heightPx = maxOf(bottom, other.bottom) - top,
            topPx = top,
            leftPx = left,
            widthPx = maxOf(right, other.right) - left,
            imageWidthPx = imageWidthPx,
            imageHeightPx = imageHeightPx,
        )
    }
}
