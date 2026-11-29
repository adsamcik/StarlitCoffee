package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.util.BagCaptureQuality
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoAnalysis
import com.adsamcik.starlitcoffee.util.BagPhotoRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BagLabelGroundingTest {
    @Test
    fun `located title keeps its role when Mindlayer combines decoration and roaster text`() {
        val title = BagFieldEvidence("name", "Quiet Trail", sourceType = BagFieldSourceType.OCR,
            confidence = BagFieldConfidence.MEDIUM, supportingText = "Quiet Trail", previewUri = "front",
            previewRect = BagPhotoRect(0.2f, 0.2f, 0.6f, 0.3f))
        val grounding = label("CROWN\nOLD PIER\nROASTERY\nQuiet Trail\nORIGIN: Kenya", title = title)
        val model = listOf(field("name", "Crown Old Pier"), field("roaster", "Quiet Trail"),
            field("origin", "Kenya", "ORIGIN: Kenya"))

        assertEquals(listOf("origin"), grounding.textCandidates(model).map { it.fieldName })
        assertEquals(listOf("origin"), grounding.visionCandidates(model, "front").map { it.fieldName })
        assertTrue(grounding.textCandidates(listOf(field("name", "Quiet Trail"))).isEmpty())
        assertEquals("Old Pier", grounding.textCandidates(listOf(field("roaster", "Old Pier"))).single().value)
        assertEquals("Quiet Trail", label("Quiet Trail\nROASTERS", title = title).textCandidates(
            listOf(field("roaster", "Quiet Trail")),
        ).single().value)
    }

    @Test
    fun `an independently read roaster cannot become the product name`() {
        val printedRoaster = field("roaster", "Portside", "Portside\nPRAŽÍRNA KÁVY")
            .copy(sourceType = BagFieldSourceType.OCR, previewUri = "front")
        val grounding = label("Portside\nPRAŽÍRNA KÁVY\nGranite Trail", ocrCandidates = listOf(printedRoaster))

        assertTrue(grounding.textCandidates(listOf(field("name", "Portside"))).isEmpty())
        assertEquals("Granite Trail", grounding.textCandidates(listOf(field("name", "Granite Trail"))).single().value)
    }

    @Test
    fun `decaf descriptions stay out of names without rejecting a distinct decaf title`() {
        for (description in listOf("Decaf", "Caffeine-Free Coffee", "Coffee without caffeine", "BEZKOFEINOVAKÂVA", "Káva bez kofeinu")) {
            val grounding = label("$description\nEvening Trail Decaf")
            val guess = field("name", description, description)
            assertTrue(description, grounding.textCandidates(listOf(guess)).isEmpty())
            assertTrue(description, grounding.visionCandidates(listOf(guess), "front").isEmpty())
            assertEquals("Evening Trail Decaf", grounding.textCandidates(listOf(field("name", "Evening Trail Decaf"))).single().value)
            assertEquals("true", grounding.textCandidates(listOf(field("isDecaf", "true"))).single().value)
        }
    }

    @Test
    fun `a prominently printed decaf description does not suppress a grounded product name`() {
        val badge = BagFieldEvidence("name", "Decaf Coffee", sourceType = BagFieldSourceType.OCR,
            confidence = BagFieldConfidence.MEDIUM, supportingText = "Decaf Coffee", previewUri = "front",
            previewRect = BagPhotoRect(0.2f, 0.2f, 0.6f, 0.3f))
        val grounding = label("Decaf Coffee\nEvening Trail Decaf", title = badge)

        assertEquals("Evening Trail Decaf", grounding.textCandidates(listOf(field("name", "Evening Trail Decaf"))).single().value)
    }

    @Test
    fun `a printed roastery marker rejects a swapped identity pair`() {
        val grounding = label("North Axis\nROASTERY\nMoonlit Orchard\nORIGIN: Ethiopia")
        assertTrue(grounding.textCandidates(listOf(
            field("name", "North Axis"), field("roaster", "Moonlit Orchard"),
        )).isEmpty())

        val accepted = grounding.textCandidates(listOf(
            field("name", "Moonlit Orchard", "unverified quote"), field("roaster", "North Axis Roastery"),
        ))
        assertEquals(listOf("Moonlit Orchard", "North Axis\nROASTERY"), accepted.map { it.supportingText })
        assertTrue(accepted.all { it.previewUri == "front" })
    }

    @Test
    fun `printed producer evidence prevents product and farm swaps in both model passes`() {
        val producer = field("farm", "Halo Beriti", "PRODUCER:\nHalo Beriti")
            .copy(sourceType = BagFieldSourceType.OCR)
        val grounding = label("Moonlit Orchard", "PRODUCER:\nHalo Beriti", listOf(producer))
        val swapped = listOf(field("name", "Halo Beriti"), field("farm", "Moonlit Orchard"))

        assertTrue(grounding.textCandidates(swapped).isEmpty())
        assertTrue(grounding.visionCandidates(swapped, "front").isEmpty())
        assertEquals("Moonlit Orchard", grounding.textCandidates(listOf(
            field("name", "Moonlit Orchard"), field("farm", "Halo Beriti"),
        )).single().value)
    }

    @Test
    fun `explicit shared roles retain their own evidence when the producer is read first`() {
        val producer = field("farm", "Halo Beriti", "PRODUCER: Halo Beriti").copy(sourceType = BagFieldSourceType.OCR)
        val grounding = label(
            "PRODUCER: Halo Beriti",
            "PRODUCT:\nHalo Beriti\nROASTED BY Halo Beriti",
            listOf(producer),
        )
        val accepted = grounding.textCandidates(listOf(field("name", "Halo Beriti"), field("roaster", "Halo Beriti")))

        assertEquals(listOf("PRODUCT:\nHalo Beriti", "ROASTED BY Halo Beriti"), accepted.map { it.supportingText })
        assertTrue(accepted.all { it.previewUri == "back" })
    }

    @Test
    fun `unsupported text and duplicate identities abstain while visual readings remain reviewable`() {
        val grounding = label("Delight\nWHOLE BEAN COFFEE")
        assertTrue(grounding.textCandidates(listOf(field("name", "Light"), field("roaster", "Invented"))).isEmpty())
        assertTrue(grounding.textCandidates(listOf(field("name", "Delight"), field("roaster", "Delight"))).isEmpty())

        val candidate = field("name", "Missing from OCR", "Missing from OCR")
        val visual = grounding.visionCandidates(listOf(candidate), "front").single()
        assertEquals(BagFieldConfidence.LOW, visual.confidenceHint)
        assertEquals("front", visual.previewUri)
        assertNull(visual.supportingText)
    }

    @Test
    fun `printed roast purpose wins over scale endpoints and a visual intensity`() {
        val grounding = label("ROAST\nFilter Roast", "ROAST PROFILE\nLIGHT\nDARK")
        val printed = requireNotNull(grounding.printedRoast)
        assertEquals("Filter", printed.value)
        assertEquals("Filter Roast", printed.supportingText)
        assertEquals("front", printed.previewUri)
        assertTrue(grounding.textCandidates(listOf(field("roastLevel", "LIGHT"))).isEmpty())
        assertTrue(grounding.visionCandidates(
            listOf(field("roastLevel", "Medium-Light", "2nd of 5 roast dots filled")), "back",
        ).isEmpty())
    }

    @Test
    fun `scale endpoints abstain unless the visual position supports the proposed intensity`() {
        val grounding = label("Roast profile\nLIGHT\nDARK")
        assertNull(grounding.printedRoast)
        assertTrue(grounding.textCandidates(listOf(field("roastLevel", "Light"))).isEmpty())
        assertTrue(grounding.visionCandidates(listOf(field("roastLevel", "Light", "2nd of 5 dots filled")), "front").isEmpty())

        val visual = grounding.visionCandidates(
            listOf(field("roastLevel", "Medium-Light", "2nd of 5 dots filled")), "front",
        ).single()
        assertEquals(BagFieldConfidence.LOW, visual.confidenceHint)
    }

    @Test
    fun `copied expiry and inferred regular coffee are rejected`() {
        val grounding = label("Datum pražení: 03.03.2026\nBezkofeinová káva")
        val fields = grounding.textCandidates(listOf(
            field("roastDate", "2026-03-03"), field("expiryDate", "2026-03-03"), field("isDecaf", "false"),
        ))
        assertEquals(listOf("roastDate"), fields.map { it.fieldName })
        assertEquals("Datum pražení: 03.03.2026", fields.single().supportingText)
        assertEquals("Bezkofeinová káva", grounding.textCandidates(listOf(field("isDecaf", "true"))).single().supportingText)
        assertTrue(label("Whole bean").textCandidates(listOf(field("isDecaf", "false"))).isEmpty())
        assertTrue(label("Whole bean").textCandidates(listOf(field("processType", "Decaf"))).isEmpty())
    }

    @Test
    fun `a labelled date cannot lend its role to the next line or OCR pass`() {
        assertTrue(label("Best before: 2026-09-03\nLOT 2026-03-03").textCandidates(
            listOf(field("expiryDate", "2026-03-03")),
        ).isEmpty())
        val splitAcrossPasses = label("Best before\n\n2026-03-03")
        assertEquals(BagFieldConfidence.LOW, splitAcrossPasses.textCandidates(
            listOf(field("expiryDate", "2026-03-03")),
        ).single().confidenceHint)
        val genuineDate = label("Best before\n2026-09-03")
        assertEquals("Best before\n2026-09-03", genuineDate.textCandidates(
            listOf(field("expiryDate", "2026-09-03")),
        ).single().supportingText)
    }

    @Test
    fun `localized OCR date pairs take precedence over the model and flattened OCR order`() {
        val roast = field("roastDate", "05.03.26", "Datum pražení\n05.03.26")
            .copy(sourceType = BagFieldSourceType.OCR, previewUri = "front", side = BagCaptureSide.FRONT)
        val expiry = field("expiryDate", "05.09.26", "Minimální trvanlivost do\n05.09.26")
            .copy(sourceType = BagFieldSourceType.OCR, previewUri = "front", side = BagCaptureSide.FRONT)
        val flattened = "Datum pražení\n05.09.26\n05.03.26"
        val grounding = label(flattened, ocrCandidates = listOf(roast, expiry))
        val copied = listOf(field("roastDate", "2026-09-05"), field("expiryDate", "2026-03-05"))

        assertTrue(grounding.textCandidates(copied).isEmpty())
        assertTrue(grounding.visionCandidates(copied, "front").isEmpty())
        assertTrue(label(flattened, ocrCandidates = listOf(expiry)).textCandidates(copied.take(1)).isEmpty())
        assertTrue(grounding.textCandidates(listOf(field("roastDate", "2026-03-05"))).isEmpty())
    }

    @Test
    fun `month-only labels do not ground a fabricated day`() {
        val candidate = field("expiryDate", "2026-08")
        assertEquals("Best before: 2026-08", label("Best before: 2026-08")
            .textCandidates(listOf(candidate)).single().supportingText)

        val printedMonth = field("expiryDate", "August 2026", "Best before: August 2026")
            .copy(sourceType = BagFieldSourceType.OCR)
        assertTrue(label("Best before: August 2026", ocrCandidates = listOf(printedMonth))
            .textCandidates(listOf(candidate.copy(value = "2026-08-01"))).isEmpty())
    }

    @Test
    fun `local roast labels keep their printed style`() {
        assertEquals("Espresso", label("ROESTUNG: Espresso").printedRoast?.value)
        assertEquals("Filter", label("TORRÉFACTION: Filtre").printedRoast?.value)
    }

    @Test
    fun `unmarked choices do not ground roast or decaf and a negative mark cannot support a visual roast`() {
        val grounding = label("ROAST\nFILTER\nESPRESSO\nOMNI\nREGULAR / DECAF")
        assertNull(grounding.printedRoast)
        assertTrue(grounding.textCandidates(listOf(
            field("roastLevel", "Filter"), field("isDecaf", "true"), field("isDecaf", "false"),
        )).isEmpty())
        val joinedHeading = label("ROAST: FILTER\nESPRESSO")
        assertNull(joinedHeading.printedRoast)
        assertTrue(joinedHeading.textCandidates(listOf(field("roastLevel", "Espresso"))).isEmpty())
        assertTrue(grounding.visionCandidates(
            listOf(field("roastLevel", "Medium-Light", "2nd of 5 dots not filled")), "front",
        ).isEmpty())
        assertEquals("Medium", label("Roast profile\nMedium").textCandidates(
            listOf(field("roastLevel", "Medium")),
        ).single().value)
    }

    @Test
    fun `a real quote from the wrong field is not offered as evidence`() {
        val grounding = label("250 g\nORIGIN: COLOMBIA")
        val evidence = grounding.textCandidates(listOf(
            field("origin", "Ethiopia", "250 g"), field("origin", "Colombia", "ORIGIN: COLOMBIA"),
        ))
        assertNull(evidence.first().supportingText)
        assertEquals("ORIGIN: COLOMBIA", evidence.last().supportingText)
    }

    private fun label(
        front: String,
        back: String? = null,
        ocrCandidates: List<BagFieldCandidate> = emptyList(),
        title: BagFieldEvidence? = null,
    ) =
        BagLabelGrounding(buildList {
            val quality = BagCaptureQuality(30f, 0f, 0f, 0f, 1, true)
            add(BagPhotoAnalysis("front", BagCaptureSide.FRONT, quality, front))
            back?.let { add(BagPhotoAnalysis("back", BagCaptureSide.BACK, quality, it)) }
        }, ocrCandidates, title)

    private fun field(name: String, value: String, evidence: String? = null) =
        BagFieldCandidate(
            name, value, sourceType = BagFieldSourceType.LLM, supportingText = evidence,
            confidenceHint = BagFieldConfidence.HIGH,
        )
}
