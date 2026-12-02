package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.network.llm.LlmNameOption
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.Reading
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.isPossibleTitle
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.readLine
import com.adsamcik.starlitcoffee.scan.BagOcrDraftFields.reading
import com.adsamcik.starlitcoffee.scan.BagOcrTitles.brandCueText
import com.adsamcik.starlitcoffee.scan.BagOcrTitles.contextField
import com.adsamcik.starlitcoffee.scan.BagOcrTitles.isPackageSubtitle
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagPhotoRect
import com.adsamcik.starlitcoffee.util.CoffeeMetadataNormalizer
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import java.util.Locale

private const val MAX_MODEL_NAME_OPTIONS = 5

/** Use the original front spelling when both panels identify the same title with different accents. */
internal fun selectEnrichmentTitle(readings: List<BagFieldCandidate>): BagFieldCandidate? {
    val distinct = readings.sortedBy { it.previewRect == null }.distinctBy { shortlistTitleKey(it.value) }
    distinct.singleOrNull()?.let { return it }
    val front = distinct.singleOrNull { it.side == BagCaptureSide.FRONT && it.previewRect != null } ?: return null
    val back = readings.filter { it.side == BagCaptureSide.BACK && it.previewRect != null }
    if (back.isEmpty()) return null
    val key = printedTitleComparisonKey(front.value)
    return front.takeIf { distinct.all { printedTitleComparisonKey(it.value) == key } }
}

internal data class NameOptionReading(
    val evidence: BagFieldCandidate,
    val rect: BagPhotoRect,
    val passIndex: Int,
    val rank: Int,
)

internal data class ScanNameOption(val option: LlmNameOption, val evidence: BagFieldCandidate)

private data class RankedNameReading(val reading: NameOptionReading, val photos: Int, val passes: Int)

internal fun rankNameOptions(
    readings: List<NameOptionReading>,
    exactLinesByPhoto: Map<String, Set<String>>,
): List<ScanNameOption> {
    val ordered = readings.groupBy { shortlistTitleKey(it.evidence.value) }
        .map { (exactKey, matches) ->
            // The strongest spelling evidence comes from another photo.
            // Reprocessing the same photo does not add another view.
            val photos = matches.mapNotNullTo(mutableSetOf()) { it.evidence.previewUri }
            exactLinesByPhoto.forEach { (uri, lines) -> if (exactKey in lines) photos.add(uri) }
            val numbered = hasTitleNumber(matches.first().evidence.value)
            val best = matches.minWith(compareBy<NameOptionReading> { it.evidence.previewRect == null }
                .thenBy { numbered && it.evidence.supportingText?.contains('\n') == true }
                .thenBy { it.evidence.side != BagCaptureSide.FRONT }.thenBy { it.passIndex }.thenBy { it.rank })
            RankedNameReading(best, photos.size.coerceAtLeast(1), matches.size)
        }.sortedWith(compareByDescending<RankedNameReading> { it.photos }
            .thenBy { it.reading.evidence.side == BagCaptureSide.BACK }
            .thenByDescending { it.passes }.thenBy { it.reading.rank }.thenBy { it.reading.passIndex })
        .take(MAX_MODEL_NAME_OPTIONS)

    return ordered.mapIndexed { index, (reading, photos) ->
        val evidence = reading.evidence
        val rect = reading.rect
        ScanNameOption(
            LlmNameOption(
                id = "N${index + 1}",
                text = evidence.value,
                side = evidence.side?.name.orEmpty(),
                left = (rect.leftFraction * 100).toInt(),
                top = (rect.topFraction * 100).toInt(),
                height = ((rect.bottomFraction - rect.topFraction) * 100).toInt(),
                photoCount = photos,
            ),
            evidence,
        )
    }
}

/** Title alternatives for Mindlayer to review. Each pair is from one OCR pass and one column. */
internal fun readNameShortlist(lines: List<OcrTextBlock>, corroboratedBrands: Set<String> = emptySet()): List<Reading> {
    val located = lines.filter { it.hasLocation() }.sortedBy { it.centerY }
    if (located.isEmpty()) return emptyList()
    val medianHeight = located.map { it.heightPx }.sorted()[located.size / 2]
    val brandText = brandCueKeys(located) + corroboratedBrands
    val splitBrand = splitBrandLines(located, corroboratedBrands)
    val titles = located.filter { line ->
        line.heightPx >= medianHeight && line !in splitBrand && isShortTitleLine(line, located, brandText)
    }.sortedByDescending { it.heightPx }
    return titles.flatMap { upper ->
        val pair = upper.nextTitleLine(located)?.takeUnless { it in splitBrand }?.let { lower ->
            upper.readNumberedTitle(lower) ?: lower.takeIf {
                isShortTitleLine(it, located, brandText) || isBrewStyleContinuation(it.text)
            }?.let { reading("name", "${upper.text.trim()} ${it.text.trim()}", upper.join(it)) }
        }
        listOfNotNull(pair, reading("name", upper.text.trim(), upper))
    }.distinctBy { printedTitleKey(it.value) }.take(MAX_SHORTLIST_PER_PASS)
}

internal fun corroboratedBrandKeys(passes: List<List<OcrTextBlock>>): Set<String> =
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
    val base = printedTitleBase(text)
    return text.length <= MAX_TITLE_OPTION_CHARS && printedTitleKey(text).split(' ').size <= MAX_TITLE_OPTION_WORDS &&
        isPossibleTitle(base) && !isPackageSubtitle(base) && base.none { it in ".,;!?/@" } &&
        base.count(Char::isDigit) <= 2 && key !in brandText &&
        (base == text || isNumberedTitleBase(base) && CoffeeMetadataNormalizer.normalizeSearch(base) !in brandText) &&
        contextField(line) == null && readLine(line, lines) == null
}

private fun isBrewStyleContinuation(text: String): Boolean =
    CoffeeMetadataNormalizer.exactCanonicalKey("roastLevel", text, Locale.ENGLISH) in brewStyleKeys

private val brewStyleKeys = listOf("Filter", "Espresso", "Omniroast").mapNotNull {
    CoffeeMetadataNormalizer.exactCanonicalKey("roastLevel", it, Locale.ENGLISH)
}.toSet()
private const val MAX_SHORTLIST_PER_PASS = 6
private const val MAX_TITLE_OPTION_CHARS = 55
private const val MAX_TITLE_OPTION_WORDS = 6
