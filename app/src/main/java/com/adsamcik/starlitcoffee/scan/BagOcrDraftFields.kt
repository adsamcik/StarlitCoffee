package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.util.CoffeeCountryDictionaries
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.DateParser
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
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
    private val typed = controlled + setOf("weight", "altitude", "roastDate", "expiryDate")
    private val typedCaptions = captions.keys.filter { captions[it] in typed }.sortedByDescending(String::length)
    private val roasteryMarker = Regex("roastery|(?:coffee )?roasters|rösterei|pražírna", RegexOption.IGNORE_CASE)
    private val weight = Regex("""\d{1,4}(?:[.,]\d{1,3})?\s*(?:g|kg|oz|lb)""", RegexOption.IGNORE_CASE)
    private val altitude = Regex("""\d{2,4}(?:\s*[-–—]\s*\d{2,4})?\s*(?:m|masl|m\s*a\.?s\.?l\.?)?""", RegexOption.IGNORE_CASE)

    fun read(lines: List<OcrTextBlock>): List<Reading> {
        val recognized = lines.mapNotNull { line -> readLine(line, lines) }
        return recognized.groupBy(Reading::field).values.mapNotNull { readings ->
            // A repeated word does not break agreement, but two distinct printed values do.
            readings.distinctBy { it.value.lowercase(Locale.ROOT) }.singleOrNull()
        }
    }

    /** A standalone title must sit between the roaster and the first printed detail. */
    fun readUncaptionedName(lines: List<OcrTextBlock>): Reading? {
        val readings = lines.mapNotNull { readLine(it, lines) }
        if (readings.any { it.field == "name" }) return null
        val roaster = readings.filter { it.field == "roaster" }
            .distinctBy { it.value.lowercase(Locale.ROOT) }.singleOrNull()?.source
            ?.takeIf { it.hasLocation() } ?: return null
        val firstDetail = readings.asSequence()
            .filter { it.field != "roaster" }
            .map(Reading::source)
            .filter { it.hasLocation() && it.topPx >= roaster.bottom }
            .minByOrNull { it.topPx } ?: return null
        val title = lines.singleOrNull {
            it.hasLocation() && it.topPx >= roaster.bottom && it.bottom <= firstDetail.topPx
        } ?: return null
        val value = title.text.trim()
        val titleLayout = title.centeredWith(roaster) && title.heightPx >= firstDetail.heightPx * 1.4f &&
            title.topPx - roaster.bottom <= title.heightPx * 3 && firstDetail.topPx - title.bottom <= title.heightPx * 3
        val distinctTitle = ':' !in value && '：' !in value &&
            roaster.text.lineSequence().none { it.trim().equals(value, ignoreCase = true) }
        return if (titleLayout && distinctTitle) reading("name", value, title) else null
    }

    private fun readLine(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? {
        val text = line.text.trim()
        val separator = text.indexOfFirst { it == ':' || it == '：' }
        val heading = (if (separator >= 0) text.substring(0, separator) else text).trim().lowercase(Locale.ROOT)
        val field = captions[heading]
        if (field != null) {
            val inline = if (separator >= 0) text.substring(separator + 1).trim() else ""
            if (inline.isNotEmpty()) return reading(field, inline, line)
            if (separator < 0 && roasteryMarker.matches(text)) return readRoastery(line, lines)
            val neighbor = valueNeighbor(line, lines)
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
        val heading = value.substringBefore(':').substringBefore('：').trim().lowercase(Locale.ROOT)
        return heading in captions || typedCaptions.any { heading.startsWith("$it ") }
    }

    private fun readRoastery(line: OcrTextBlock, lines: List<OcrTextBlock>): Reading? {
        if (!line.hasLocation()) return null
        val brand = lines.filter { it.hasLocation() && it.bottom <= line.topPx && it.centeredWith(line) }
            .maxByOrNull { it.bottom } ?: return null
        if (line.topPx - brand.bottom > maxOf(line.heightPx, brand.heightPx) * 2 || isCaption(brand.text)) return null
        if (brand.text.trim().count(Char::isLetter) < 2) return null
        val source = brand.join(line)
        return reading("roaster", "${brand.text.trim()} ${line.text.trim()}", source)
    }

    private fun valueNeighbor(heading: OcrTextBlock, lines: List<OcrTextBlock>): OcrTextBlock? {
        if (!heading.hasLocation()) return null
        val neighbors = lines.filter { it !== heading && it.hasLocation() }
        val right = neighbors.filter { value ->
            value.leftPx >= heading.right && value.leftPx - heading.right <= heading.imageWidthPx * 0.4 &&
                abs(value.centerY - heading.centerY) <= minOf(heading.heightPx, value.heightPx) * 0.55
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

    private fun OcrTextBlock.centeredWith(other: OcrTextBlock): Boolean =
        abs(centerX - other.centerX) <= maxOf(widthPx, other.widthPx) * 0.3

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
