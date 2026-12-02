package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.network.llm.LlmNameOption
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagPhotoRect
import java.text.Normalizer

private const val MAX_MODEL_NAME_OPTIONS = 5
private val latinDiacritics = Regex("""(\p{sc=Latin})\p{Mn}+""")

/** Use the original front spelling when both panels identify the same title with different accents. */
internal fun selectEnrichmentTitle(readings: List<BagFieldCandidate>): BagFieldCandidate? {
    val distinct = readings.distinctBy { BagOcrDraftFields.printedTitleKey(it.value) }
    distinct.singleOrNull()?.let { return it }
    val front = distinct.singleOrNull { it.side == BagCaptureSide.FRONT && it.previewRect != null } ?: return null
    val back = readings.filter { it.side == BagCaptureSide.BACK && it.previewRect != null }
    if (back.isEmpty()) return null
    fun withoutDiacritics(reading: BagFieldCandidate): String =
        Normalizer.normalize(BagOcrDraftFields.printedTitleKey(reading.value), Normalizer.Form.NFD)
            .replace(latinDiacritics, "$1")
    val key = withoutDiacritics(front)
    return front.takeIf { distinct.all { withoutDiacritics(it) == key } }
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
    val ordered = readings.groupBy { BagOcrDraftFields.shortlistTitleKey(it.evidence.value) }
        .map { (exactKey, matches) ->
            // The strongest spelling evidence comes from another photo.
            // Reprocessing the same photo does not add another view.
            val photos = matches.mapNotNullTo(mutableSetOf()) { it.evidence.previewUri }
            exactLinesByPhoto.forEach { (uri, lines) -> if (exactKey in lines) photos.add(uri) }
            val numbered = BagOcrDraftFields.hasTitleNumber(matches.first().evidence.value)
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
