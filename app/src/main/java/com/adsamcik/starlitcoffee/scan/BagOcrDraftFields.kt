package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.model.DecafProcess
import com.adsamcik.starlitcoffee.util.CoffeeCountryDictionaries
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.DateParser
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import java.util.Locale
import kotlin.math.abs

/** Reads printed caption/value pairs. */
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
    private val foldedCaptions = captions.filterValues { it in dateFields || it == "processType" || it == "tastingNotes" }
        .entries.groupBy({ CoffeeMetadataNormalizer.normalizeSearch(it.key) }, { it.value })
        .mapNotNull { (label, fields) -> fields.distinct().singleOrNull()?.let { label to it } }.toMap()
    private val evidenceCaptions = captions.entries
        .groupBy({ CoffeeMetadataNormalizer.normalizeSearch(it.key) }, { it.value })
        .mapNotNull { (label, fields) -> fields.distinct().singleOrNull()?.let { label to it } }.toMap() +
        mapOf("oblast" to "region", "pestitelska oblast" to "region")
    private val typed = controlled + dateFields + setOf("weight", "altitude")
    private val typedCaptions = captions.keys.filter { captions[it] in typed }.sortedByDescending(String::length)
    private val roasteryMarker = Regex("roastery|(?:coffee )?roasters|rösterei|pražírna", RegexOption.IGNORE_CASE)
    private val weight = Regex("""\d{1,4}(?:[.,]\d{1,3})?\s*(?:g|kg|oz|lb)""", RegexOption.IGNORE_CASE)
    private val sugarcaneDecaf = Regex("""(?:^| )(?:(?:ea|ethyl acetate) )?sugar ?cane(?: (?:ea|ethyl acetate))? decaf(?:feinated)?$""")
    private val decafSuffix = Regex("""(?:^| )decaf(?:feinated)?$""")

    fun read(lines: List<OcrTextBlock>): List<Reading> {
        val recognized = lines.flatMap { line -> readLineFields(line, lines) }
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

    fun isPossibleTitle(text: String): Boolean {
        val value = text.trim()
        val standalone = value.length in 2..100 && value.count(Char::isLetter) >= 2
        return standalone && isUncaptionedTitleText(value)
    }

    fun isUncaptionedTitleText(value: String): Boolean =
        value.any(Char::isLetter) && captionBoundary(value) < 0 && !isCaption(value) && controlled.none { field ->
            CoffeeMetadataNormalizer.exactCanonicalKey(field, value, Locale.ENGLISH) != null
        }

    fun readLine(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? = readLineFields(line, lines).firstOrNull()

    private fun readLineFields(line: OcrTextBlock, lines: List<OcrTextBlock>): List<Reading> =
        findCaptionValue(line, lines)?.let { printed ->
            if (printed.field == "processType") readProcess(printed)
            else listOfNotNull(reading(printed.field, printed.value, printed.source))
        }.orEmpty()

    private fun findCaptionValue(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? {
        val text = line.text.trim()
        val separator = captionBoundary(text)
        val field = captionField(captionHeading(text))
        if (field != null) {
            val inline = if (separator >= 0) text.substring(separator + 1).trim() else ""
            // Proximity to a heading does not select one of several printed roast options.
            val neighbor = when {
                inline.isNotEmpty() -> return Reading(field, inline, line)
                separator < 0 && roasteryMarker.matches(text) -> return readRoastery(line, lines)
                field == "roastLevel" && hasCompetingRoastOptions(lines.asSequence().map { it.text }) -> null
                field in dateFields -> dateNeighbor(line, lines)
                else -> valueNeighbor(line, lines, field)
            }
            return neighbor?.let { Reading(field, it.text.trim(), line.join(it)) }
        }
        val typedHeading = typedCaptions.firstOrNull { text.startsWith("$it ", ignoreCase = true) }
        if (typedHeading != null) return Reading(captions.getValue(typedHeading), text.drop(typedHeading.length).trim(), line)
        return if (roasteryMarker.matches(text)) readRoastery(line, lines) else null
    }

    private fun readProcess(printed: Reading): List<Reading> {
        reading(printed.field, printed.value, printed.source)?.let { return listOf(it) }
        if (!CoffeeMetadataNormalizer.containsDecafMarker(printed.value)) return emptyList()
        val value = CoffeeMetadataNormalizer.normalizeSearch(printed.value)
        val sugarcane = sugarcaneDecaf.find(value)
        val suffix = sugarcane ?: decafSuffix.find(value) ?: return emptyList()
        val prefix = value.take(suffix.range.first)
        val processing = CoffeeMetadataNormalizer.normalizeField("processType", prefix, Locale.ENGLISH)
            ?.takeIf { CoffeeMetadataNormalizer.exactCanonicalKey("processType", prefix, Locale.ENGLISH) != null }
        if (prefix.isNotEmpty() && processing == null) return emptyList()
        return buildList {
            processing?.let { add(printed.copy(value = it.value)) }
            add(printed.copy(field = "isDecaf", value = "true"))
            if (sugarcane != null) add(printed.copy(field = "decafProcess", value = DecafProcess.EA_SUGARCANE.name))
        }
    }

    fun reading(field: String, value: String, source: OcrTextBlock): Reading? {
        val cleanValue = if (field == "altitude") normalizePrintedAltitude(value) else value.takeIf { validValue(field, it) }
        return cleanValue?.let { Reading(field, it, source) }
    }

    private fun validValue(field: String, value: String): Boolean = when (field) {
        in controlled -> CoffeeMetadataNormalizer.exactCanonicalKey(field, value, Locale.ENGLISH) != null
        "weight" -> weight.matches(value)
        "roastDate", "expiryDate" -> DateParser.parseExact(value) != null
        else -> value.length in 2..100 && value.any(Char::isLetter) && !isCaption(value)
    }

    private fun isCaption(value: String): Boolean {
        val heading = captionHeading(value)
        return isBareCaption(value) || captionField(heading) != null || typedCaptions.any { heading.startsWith("$it ") }
    }

    fun captionField(heading: String): String? =
        captions[heading] ?: foldedCaptions[CoffeeMetadataNormalizer.normalizeSearch(heading)]

    fun isWeightReading(text: String): Boolean = weight.matches(text)

    fun captionHeading(value: String): String =
        value.take(captionBoundary(value).takeIf { it >= 0 } ?: value.length).trim().lowercase(Locale.ROOT)

    fun hasCompetingRoastOptions(text: Sequence<String>): Boolean = text
        .mapNotNull { CoffeeMetadataNormalizer.exactCanonicalKey("roastLevel", it, Locale.ENGLISH) }
        .distinct().drop(1).any()

    fun readRoastery(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? {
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
            it !== heading && it.hasLocation() && captionField(captionHeading(it.text))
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

    private fun valueNeighbor(heading: OcrTextBlock, lines: List<OcrTextBlock>, field: String): OcrTextBlock? {
        if (!heading.hasLocation()) return null
        val neighbors = lines.filter { it !== heading && it.hasLocation() }
        val rightNeighbors = neighbors.filter { it.leftPx >= heading.right && it.leftPx - heading.right <= heading.imageWidthPx * 0.4 }
        val right = rightNeighbors.filter(heading::sharesRow)
            .minWithOrNull(compareBy<OcrTextBlock> { abs(it.centerY - heading.centerY) }.thenBy { it.leftPx })
        if (right != null && !isCaption(right.text)) return right
        if (field == "tastingNotes") {
            // A photographed table can slope between columns. Relax the row check only when
            // one nearby cell is independently recognizable as tasting terms and has no competing caption.
            val angledNotes = rightNeighbors.filter { value ->
                val allowance = maxOf(heading.heightPx, value.heightPx) + (value.leftPx - heading.right) * 0.12f
                abs(value.centerY - heading.centerY) <= allowance && !isCaption(value.text) &&
                    (CoffeeMetadataNormalizer.exactCanonicalKey(field, value.text, Locale.ENGLISH) != null ||
                        CoffeeMetadataNormalizer.correctOcrTastingNotes(value.text, Locale.ENGLISH) != null) &&
                    neighbors.none { other -> claimsRightCell(other, value) }
            }.distinctBy { CoffeeMetadataNormalizer.normalizeSearch(it.text) }.singleOrNull()
            if (angledNotes != null) return angledNotes
        }
        return neighbors.filter { value ->
            value.topPx >= heading.bottom && value.topPx - heading.bottom <= maxOf(heading.heightPx, value.heightPx) * 1.5 &&
                minOf(value.right, heading.right) > maxOf(value.leftPx, heading.leftPx)
        }.minByOrNull { it.topPx }?.takeUnless { isCaption(it.text) }
    }

    private fun claimsRightCell(heading: OcrTextBlock, value: OcrTextBlock): Boolean {
        val gap = value.leftPx - heading.right
        if (gap < 0 || gap > heading.imageWidthPx * 0.4f || !heading.sharesRow(value)) return false
        if (captionBoundary(heading.text) >= 0 && !isBareCaption(heading.text)) return false
        val field = captionField(captionHeading(heading.text)) ?: return false
        return reading(field, value.text, value) != null
    }
}

internal fun captionBoundary(value: String): Int = value.indexOfFirst { it == ':' || it == '：' || it == '|' || it == '｜' }

internal fun isBareCaption(value: String): Boolean =
    captionBoundary(value).let { it >= 0 && value.substring(it + 1).isBlank() }

private const val ELEVATION_ENDPOINT = """(?:\d[\p{Zs}\t]+\d{3}|\d{2,4})"""
private val printedAltitude = Regex(
    """($ELEVATION_ENDPOINT)(?:[\s\p{Zs}]*[-–—−][\s\p{Zs}]*($ELEVATION_ENDPOINT))?[\s\p{Zs}]*(m(?:[\s\p{Zs}.]*a[\s\p{Zs}.]*s[\s\p{Zs}.]*[lI])?\.?)?""",
    RegexOption.IGNORE_CASE,
)

internal fun normalizePrintedAltitude(text: String): String? {
    val match = printedAltitude.matchEntire(text.trim()) ?: return null
    val (first, last, unit) = match.destructured
    val range = listOf(first, last).filter(String::isNotEmpty).joinToString("-") { it.filter(Char::isDigit) }
    return if (unit.isEmpty()) range else "$range m"
}

internal fun OcrTextBlock.hasLocation(): Boolean = widthPx > 0 && heightPx > 0 && imageWidthPx > 0 && imageHeightPx > 0
internal val OcrTextBlock.right: Int get() = leftPx + widthPx
internal val OcrTextBlock.bottom: Int get() = topPx + heightPx
internal val OcrTextBlock.centerY: Float get() = topPx + heightPx / 2f
internal val OcrTextBlock.centerX: Float get() = leftPx + widthPx / 2f

internal fun OcrTextBlock.sharesRow(other: OcrTextBlock): Boolean =
    abs(centerY - other.centerY) <= minOf(heightPx, other.heightPx) * 0.55

internal fun OcrTextBlock.centeredWith(other: OcrTextBlock): Boolean =
    abs(centerX - other.centerX) <= maxOf(widthPx, other.widthPx) * 0.3

internal fun OcrTextBlock.overlapsColumn(other: OcrTextBlock, tolerance: Int): Boolean =
    leftPx <= other.right + tolerance && other.leftPx <= right + tolerance

internal fun OcrTextBlock.join(other: OcrTextBlock): OcrTextBlock {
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
