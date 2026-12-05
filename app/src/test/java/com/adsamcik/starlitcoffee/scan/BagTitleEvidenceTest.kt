package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.util.BagCaptureQuality
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoAnalysis
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BagTitleEvidenceTest {
    @Test
    fun `a model title can be grounded in two aligned printed lines`() {
        val lines = listOf(line("Cedar Ridge", 100, 140, 180, 34), line("Espresso", 137, 182, 106, 19))
        val grounding = label("Cedar Ridge\nEspresso\nNET WEIGHT: 250 g")
        val model = field("Cedar Ridge Espresso", BagFieldSourceType.LLM).copy(previewUri = null, previewRect = null)

        assertTrue(grounding.textCandidates(listOf(model)).isEmpty())
        val resolved = grounding.textCandidates(listOf(model), locateSplitTitle = { title ->
            BagOcrTitles.matchSplitTitle(title, lines)?.let {
                field(it.value).copy(supportingText = it.source.text, previewRect = it.source.normalizedBounds())
            }
        }).single()
        assertEquals("Cedar Ridge Espresso", resolved.value)
        assertEquals("Cedar Ridge\nEspresso", resolved.supportingText)
        assertEquals("front", resolved.previewUri)
        assertTrue(resolved.previewRect != null)
        assertEquals(BagFieldConfidence.MEDIUM, resolved.confidenceHint)
        assertNull(BagOcrTitles.matchSplitTitle("Cedar Ridge Espresso", listOf(lines[0], lines[1].copy(leftPx = 355))))
    }

    @Test
    fun `an unseen title can be read but a saved name needs current label evidence`() {
        val grounding = label("ROASTED BY: Pine Beacon Coffee\nHarbor Steps")
        val readings = listOf(
            field("Harbor Steps", BagFieldSourceType.LLM),
            field("Saved Blend", BagFieldSourceType.LLM).copy(supportingText = "Saved Blend"),
            field("Pine Beacon Coffee", BagFieldSourceType.LLM),
        )
        assertEquals(listOf("Harbor Steps"), grounding.textCandidates(readings).map { it.value })
    }

    @Test
    fun `title readings across panels preserve the original front diacritics`() {
        val front = field("Svítání")
        val back = field("Svitani", side = BagCaptureSide.BACK)
        assertEquals(front, selectEnrichmentTitle(listOf(front, back)))
        assertNull(selectEnrichmentTitle(listOf(front, back.copy(value = "Zátiší"))))
        assertNull(selectEnrichmentTitle(listOf(front.copy(previewRect = null), back)))
        assertNull(selectEnrichmentTitle(listOf(front, back.copy(previewRect = null))))
        assertNull(selectEnrichmentTitle(listOf(front.copy(value = "はる"), back.copy(value = "ばる"))))
    }

    @Test
    fun `equivalent numbered titles prefer an original crop over an unlocated reading`() {
        val front = field("River Stone No.4")
        val back = field("River Stone No. 4", side = BagCaptureSide.BACK)
        assertEquals(back, selectEnrichmentTitle(listOf(front.copy(previewRect = null), back)))
        assertEquals(front, selectEnrichmentTitle(listOf(front, back)))
    }

    private fun field(
        text: String,
        source: BagFieldSourceType = BagFieldSourceType.OCR,
        side: BagCaptureSide = BagCaptureSide.FRONT,
    ): BagFieldCandidate = BagFieldCandidate(
        "name", text, sourceType = source, side = side, confidenceHint = BagFieldConfidence.HIGH,
        previewUri = if (side == BagCaptureSide.FRONT) "front" else "back",
        previewRect = line(text, 100, 140, 180, 34).normalizedBounds(),
    )

    private fun line(text: String, x: Int, y: Int, width: Int, height: Int) =
        OcrTextBlock(text, height, y, x, width, 500, 700)

    private fun label(text: String): BagLabelGrounding = BagLabelGrounding(
        listOf(BagPhotoAnalysis("front", BagCaptureSide.FRONT, BagCaptureQuality(30f, 0f, 0f, 0f, 1, true), text)),
    )
}
