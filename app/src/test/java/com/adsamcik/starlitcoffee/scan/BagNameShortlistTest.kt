package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmNameOption
import com.adsamcik.starlitcoffee.data.network.llm.MindlayerLlmInferenceProvider
import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmPassDiagnostic
import com.adsamcik.starlitcoffee.util.BagCaptureQuality
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoAnalysis
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BagNameShortlistTest {
    @Test
    fun `a centered display line can continue a title without joining a neighboring column`() {
        val heading = line("Cedar Ridge", 100, 140, 180, 34)
        val subtitle = line("Espresso", 137, 182, 106, 19)
        val detail = line("NET WEIGHT: 250 g", 100, 252, 168, 12)
        val otherColumn = line("Side Story", 350, 171, 90, 18)
        val options = readNameShortlist(listOf(heading, subtitle, detail, otherColumn))
        assertEquals("Cedar Ridge Espresso", options.first().value)
        assertEquals("Cedar Ridge\nEspresso", options.first().source.text)
        assertTrue(options.none { it.value.contains("Cedar Ridge Side Story") })
        assertTrue(options.none { it.value == "Espresso" })
    }

    @Test
    fun `a selected option grounds the exact same-photo text without trusting the model quote`() {
        val grounding = label("Cedar Ridge\nEspresso\nNET WEIGHT: 250 g")
        val evidence = BagFieldCandidate(
            "name", "Cedar Ridge Espresso", sourceType = BagFieldSourceType.OCR,
            supportingText = "Cedar Ridge\nEspresso", previewUri = "front",
            side = BagCaptureSide.FRONT, previewRect = line("Cedar Ridge", 100, 140, 180, 34).normalizedBounds(),
        )
        val pick = BagFieldCandidate(
            "name", "N1", sourceType = BagFieldSourceType.LLM,
            confidenceHint = BagFieldConfidence.HIGH, supportingText = "wrong quote", previewUri = "wrong photo",
        )
        assertTrue(grounding.acceptsShortlistEvidence(evidence))
        val selected = grounding.textCandidates(listOf(pick), mapOf("N1" to evidence)).single()
        assertEquals(evidence.value, selected.value)
        assertEquals(evidence.supportingText, selected.supportingText)
        assertEquals(evidence.previewRect, selected.previewRect)
        assertEquals("front", selected.previewUri)
        assertEquals(BagFieldConfidence.MEDIUM, selected.confidenceHint)
        assertTrue(grounding.textCandidates(listOf(pick.copy(value = "N9")), mapOf("N1" to evidence)).isEmpty())
        assertTrue(grounding.textCandidates(listOf(pick.copy(value = evidence.value)), mapOf("N1" to evidence)).isEmpty())
        assertTrue(grounding.textCandidates(listOf(pick.copy(value = evidence.value))).isEmpty())
    }

    @Test
    fun `a corroborated brand is excluded even when the front has lost its brand marker`() {
        val brand = line("Pine Beacon", 90, 48, 195, 55)
        val title = line("Cedar Ridge", 100, 140, 180, 34)
        val front = listOf(brand, title, line("Espresso", 137, 182, 106, 19))
        val back = listOf(line("PINE BEACON COFFEE", 94, 470, 240, 14))
        val anotherPass = listOf(line("Pine Beacon Coffee", 90, 463, 234, 17))
        val onePass = corroboratedBrandKeys(listOf(back))
        assertTrue(readNameShortlist(front, onePass).any { it.value == brand.text })

        val confirmed = corroboratedBrandKeys(listOf(back, anotherPass))
        val options = readNameShortlist(front, confirmed)
        assertFalse(options.any { it.value == brand.text })
        assertEquals("Cedar Ridge Espresso", options.first().value)
        val sharedWord = front.map { if (it == brand) it.copy(text = "Beacon") else it }
        assertTrue(readNameShortlist(sharedWord, confirmed).any { it.value == "Beacon" })
        val splitBrand = front - brand + listOf(line("Pine", 90, 48, 80, 55), line("Beacon", 179, 48, 106, 55))
        assertFalse(readNameShortlist(splitBrand, confirmed).any { it.value in setOf("Pine", "Beacon") })
    }

    @Test
    fun `blank labels and roaster text cannot supply an eligible title`() {
        assertTrue(readNameShortlist(emptyList()).isEmpty())
        val evidence = BagFieldCandidate(
            "name", "Pine Beacon Coffee", sourceType = BagFieldSourceType.OCR,
            supportingText = "Pine Beacon Coffee", previewUri = "front",
        )
        val grounding = label("ROASTED BY: Pine Beacon Coffee")
        assertFalse(grounding.acceptsShortlistEvidence(evidence))
    }

    @Test
    fun `a small literal title survives taller text and corroboration puts it first`() {
        val title = line("Cedar Ridge", 120, 310, 170, 8)
        val distractions = List(7) { index ->
            line("Display lettering ${('A'.code + index).toChar()}", 330, 40 + 75 * index, 155, 27)
        }
        val detailLines = listOf(
            line("Torréfaction", 20, 395, 100, 11), line("Région", 20, 430, 80, 11),
            line("Variété", 20, 465, 80, 11), line("Poids", 20, 500, 60, 11),
            line("Altitude", 20, 535, 80, 11), line("Processus", 20, 570, 92, 11),
            line("Origine", 20, 605, 80, 11),
        )
        val readings = readNameShortlist(distractions + title + detailLines)
        val read = readings.single { it.value == title.text }
        val evidence = option(read.value, "front", 0).evidence
        val grounding = label("Torréfaction\n${read.value}\nVARIÉTÉ: Bourbon")
        assertTrue(grounding.acceptsShortlistEvidence(evidence))
        val candidates = readings.mapIndexed { rank, reading -> option(reading.value, "front", 0).copy(rank = rank) }
        val ranked = rankNameOptions(candidates, mapOf("back" to setOf("cedar ridge")))
        assertEquals("Cedar Ridge", ranked.first().option.text)
    }

    @Test
    fun `short and long printed names stay eligible while recognized package details do not`() {
        val longName = "The Quiet Road Through the Valley Beyond the Old Observatory Where the Cedar Trees Meet the Morning Light"
        val smallTitle = line("雪", 200, 200, 18, 8)
        val longTitle = line(longName, 30, 270, 420, 10)
        val details = listOf(
            line("Roaster: Pine Beacon", 40, 350, 240, 24),
            line("Roast: Espresso", 40, 400, 220, 22),
            line("NET WEIGHT: 250 g", 40, 450, 220, 23),
            line("Keep the bag sealed. Store in a cool place away from direct sunlight.", 40, 480, 300, 20),
        )

        val readings = readNameShortlist(listOf(smallTitle, longTitle) + details)
        assertEquals(listOf(longName, smallTitle.text), readings.map { it.value })
        assertEquals(longName, readings.first().source.text)
        val evidence = option(longName, "front", 0).evidence
        assertTrue(label(longName).acceptsShortlistEvidence(evidence))

        val edition = line("N°4", 220, 282, 40, 8)
        assertEquals(listOf("$longName N°4", longName), readNameShortlist(listOf(longTitle, edition)).map { it.value })

        val roastery = edition.copy(text = "Roastery")
        assertTrue(readNameShortlist(listOf(longTitle, roastery)).isEmpty())
        assertEquals(listOf(longName), readNameShortlist(listOf(longTitle, roastery.copy(text = "Coffee"))).map { it.value })
    }

    @Test
    fun `a spaced roastery marker corroborates the logo on another panel`() {
        val brand = line("Pine Beacon", 100, 65, 160, 30)
        val marker = line("TORRÉ FACTEUR", 112, 98, 136, 18)
        val otherReading = marker.copy(text = "TORREFACTEUR")
        val brands = corroboratedBrandKeys(listOf(listOf(brand, marker), listOf(brand, otherReading)))
        val candidates = readNameShortlist(listOf(brand, line("Cedar Ridge", 104, 161, 150, 34)), brands)
        assertEquals(listOf("Cedar Ridge"), candidates.map { it.value })
    }

    @Test
    fun `agreement across photos outranks repeated variants on just one photo`() {
        val readings = List(3) { pass -> option("Silver Grove", "front", pass) } +
            option("Jarní Háj", "front", 1)
        val lines = mapOf(
            "front" to setOf("silver grove", "jarní háj"),
            "back" to setOf("jarní háj", "jarní háj is roasted locally"),
        )
        val options = rankNameOptions(readings, lines)
        assertEquals(listOf("Jarní Háj", "Silver Grove"), options.map { it.option.text })
        assertEquals(listOf(2, 1), options.map { it.option.photoCount })
        assertEquals("front", options.first().evidence.previewUri)
    }

    @Test
    fun `accent differences do not count as agreement or rewrite the printed name`() {
        val readings = listOf(option("Jarni Haj", "front", 0), option("Jarní Háj", "back", 0))
        val options = rankNameOptions(readings, mapOf("front" to setOf("jarni haj"), "back" to setOf("jarní háj")))
        assertEquals(listOf("Jarni Haj", "Jarní Háj"), options.map { it.option.text })
        assertTrue(options.all { it.option.photoCount == 1 })
    }

    @Test
    fun `title readings across panels preserve the original front diacritics`() {
        val front = option("Svítání", "front", 0).evidence
        val back = option("Svitani", "back", 0).evidence
        assertEquals(front, selectEnrichmentTitle(listOf(front, back)))
        assertEquals(null, selectEnrichmentTitle(listOf(front, back.copy(value = "Zátiší"))))
        assertEquals(null, selectEnrichmentTitle(listOf(front.copy(previewRect = null), back)))
        assertEquals(null, selectEnrichmentTitle(listOf(front, back.copy(previewRect = null))))
        // A meaningful mark in a non-Latin script is not a Latin spelling variant.
        assertEquals(null, selectEnrichmentTitle(listOf(front.copy(value = "はる"), back.copy(value = "ばる"))))
    }

    @Test
    fun `equivalent numbered titles prefer an original crop over an unlocated reading`() {
        val front = option("River Stone No.4", "front", 0).evidence
        val back = option("River Stone No. 4", "back", 0).evidence
        assertEquals(back, selectEnrichmentTitle(listOf(front.copy(previewRect = null), back)))
        assertEquals(front, selectEnrichmentTitle(listOf(front, back)))
    }

    @Test
    fun `a centered number completes the title but package identifiers do not become names`() {
        val upper = line("River Stone", 100, 140, 180, 34)
        val number = line("No.4", 155, 175, 70, 28)
        val details = listOf(
            line("LOT No. 9", 100, 230, 120, 25), line("NET WEIGHT: 250 g", 100, 260, 168, 12),
            line("Šarže č. 14", 100, 289, 120, 25), line("Lote n° 7", 100, 324, 120, 25),
        )
        val split = readNameShortlist(listOf(upper, number) + details)
        assertEquals(listOf("River Stone No.4", "River Stone"), split.map { it.value })
        assertEquals("River Stone\nNo.4", split.first().source.text)
        val single = readNameShortlist(listOf(upper.copy(text = "RIVER STONE No. 4")) + details)
        assertEquals(listOf("RIVER STONE No. 4"), single.map { it.value })
        val separate = readNameShortlist(listOf(upper, number.copy(leftPx = 355)) + details)
        assertEquals(listOf("River Stone"), separate.map { it.value })
    }

    @Test
    fun `separate panel layouts corroborate a printed number and favor its complete single line`() {
        val front = option("River Stone No.4", "front", 0).let {
            it.copy(evidence = it.evidence.copy(supportingText = "River Stone\nNo.4"))
        }
        val back = option("RIVER STONE No. 4", "back", 0)
        val options = rankNameOptions(listOf(front, back, option("River Stone", "front", 1)), emptyMap())
        assertEquals(listOf("RIVER STONE No. 4", "River Stone"), options.map { it.option.text })
        assertEquals(2, options.first().option.photoCount)
        assertEquals(back.evidence, options.first().evidence)
    }

    @Test
    fun `a matching original crop anchors the draft on that photo`() {
        val options = rankNameOptions(
            listOf(option("Cedar Ridge", "front", 1), option("CEDAR RIDGE", "back", 0)),
            emptyMap(),
        )
        val selected = options.single()
        assertEquals("back", selected.evidence.previewUri)
        assertEquals("CEDAR RIDGE", selected.option.text)
        assertEquals("CEDAR RIDGE", selected.evidence.supportingText)
        assertEquals(2, selected.option.photoCount)
    }

    @Test
    fun `both extraction prompts request an id without changing the translation pass`() {
        val request = LlmExtractionRequest(
            byteArrayOf(), emptyMap(), setOf("name", "origin"), "--- FRONT ---\nCedar Ridge",
            nameShortlist = listOf(LlmNameOption("N1", "Cedar Ridge", "FRONT", 20, 45, 8, photoCount = 2)),
        )
        for (compact in listOf(false, true)) {
            val prompt = MindlayerLlmInferenceProvider.buildExtractionPrompt(request, compact, "English concept evidence")
            assertTrue(prompt.contains("\"id\":\"N1\""))
            assertTrue(prompt.contains("Omit name if unsure"))
            assertTrue(prompt.contains("\"photoCount\":2"))
            assertEquals(!compact, prompt.contains("English concept evidence"))
            val system = if (compact) {
                MindlayerLlmInferenceProvider.buildCompactSystemPrompt(LlmPassDiagnostic.Pass.TEXT, shortlist = true)
            } else {
                MindlayerLlmInferenceProvider.buildSystemPrompt(extended = true, shortlist = true)
            }
            assertTrue(system.contains("return only the supplied OCR option ID"))
            assertFalse(system.contains("Copy the complete product title verbatim"))
            assertFalse(system.contains("Copy only the complete product title into name"))
        }
        val baseline = request.copy(nameShortlist = emptyList())
        assertFalse(MindlayerLlmInferenceProvider.buildExtractionPrompt(baseline).contains("OCR title options"))
        assertFalse(MindlayerLlmInferenceProvider.buildTranslatePrompt(request.rawOcrText.orEmpty()).contains("OCR title options"))
    }

    private fun option(text: String, uri: String, pass: Int): NameOptionReading {
        val rect = requireNotNull(line(text, 100, 140, 180, 34).normalizedBounds())
        val evidence = BagFieldCandidate(
            "name", text, sourceType = BagFieldSourceType.OCR, supportingText = text,
            previewUri = uri, previewRect = rect.takeIf { pass == 0 },
            side = if (uri == "front") BagCaptureSide.FRONT else BagCaptureSide.BACK,
        )
        return NameOptionReading(evidence, rect, pass, rank = 0)
    }

    private fun line(text: String, x: Int, y: Int, width: Int, height: Int) =
        OcrTextBlock(text, height, y, x, width, 500, 700)

    private fun label(text: String): BagLabelGrounding = BagLabelGrounding(
        listOf(BagPhotoAnalysis("front", BagCaptureSide.FRONT, BagCaptureQuality(30f, 0f, 0f, 0f, 1, true), text)),
    )
}
