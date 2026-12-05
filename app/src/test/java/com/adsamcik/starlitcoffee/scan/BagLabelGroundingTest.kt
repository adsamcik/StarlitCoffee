package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.work.BagDraftField
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldCheckpoint
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDecision
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldDiagnostic
import com.adsamcik.starlitcoffee.scan.observability.ScanFieldReason
import com.adsamcik.starlitcoffee.util.BagCaptureQuality
import com.adsamcik.starlitcoffee.util.BagCaptureSide
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoAnalysis
import com.adsamcik.starlitcoffee.util.BagPhotoRect
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BagLabelGroundingTest {
    @Test
    fun `translation receives only unresolved descriptive lines from the photographed label`() {
        val titled = BagFieldEvidence("name", "Cedar Valley", sourceType = BagFieldSourceType.OCR,
            confidence = BagFieldConfidence.MEDIUM, supportingText = "Cedar Valley", previewUri = "front",
            previewRect = BagPhotoRect(0.2f, 0.2f, 0.6f, 0.3f))
        val printed = "Origin | Peru\nProcess | Washed"
        val ocr = listOf(
            field("origin", "Peru", "Origin | Peru"),
            field("processType", "Washed", "Process | Washed"),
        ).map { it.copy(sourceType = BagFieldSourceType.OCR) }
        val front = "31\nCedar Valley\n$printed"
        assertNull(label(front, ocrCandidates = ocr, title = titled).translationInput())
        val tasting = "Chuť: švestka, lískový ořech"
        assertEquals(tasting, label(front, "$tasting\n\n$tasting", ocrCandidates = ocr, title = titled).translationInput())
        assertEquals("Chuť bez titulku", label("Chuť bez titulku").translationInput())
        val merged = "Variety | Caturra · $tasting"
        val variety = field("variety", "Caturra", merged).copy(sourceType = BagFieldSourceType.OCR)
        assertEquals(merged, label(merged, ocrCandidates = listOf(variety)).translationInput())
    }

    @Test
    fun `low review confidence and formatting variants do not translate known numeric rows`() {
        val source = "Elevation | 1 400–1 550 m.a.s.l."
        val alternate = "Elevation | 1 400 1550 m. a. s. l."
        val ocr = field("altitude", "1400-1550 m", source).copy(
            sourceType = BagFieldSourceType.OCR, confidenceHint = BagFieldConfidence.LOW,
        )
        assertNull(label("$source\n\n$alternate", ocrCandidates = listOf(ocr)).translationInput())
        val extra = "$alternate · Chuť: švestka"
        assertEquals(extra, label("$source\n\n$extra", ocrCandidates = listOf(ocr)).translationInput())
    }

    @Test
    fun `translation skips English label boilerplate and bounds a recipe-relevant multilingual hint`() {
        val english = "Cedar Valley\nREGION\nGuji\nTASTING NOTES\nBlueberry, Honey\nROAST PROFILE\nLIGHT\nDARK\nStore cool and dry"
        assertNull(label(english).translationInput())
        val bilingual = "Tasting Notes: fraise, jasmin, citron"
        assertEquals(
            "$bilingual\nTorréfaction: claire",
            label("$bilingual\nTorréfaction: claire").translationInput(),
        )
        assertEquals("Bezkofeinová", label("Bezkofeinová").translationInput())
        assertEquals("svetle prazeni", label("svetle prazeni\nPressure 9 bar").translationInput())

        val tasting = "Chuť\nšvestka, lískový ořech"
        val longUnrelatedText = "Long document outside the label\n".repeat(40)
        val localizedRows = (1..50).joinToString("\n") { "Zpracování: místní výraz $it" }
        val input = requireNotNull(label(english, "$longUnrelatedText$tasting\n$localizedRows").translationInput())
        assertTrue(input.startsWith(tasting))
        assertTrue(input.length <= 480)
        assertTrue(input.lines().drop(2).all { it.startsWith("Zpracování: ") })
        assertTrue(input.lines().last().last().isDigit())
    }

    @Test
    fun `translated descriptors must match the captioned source meaning`() {
        val source = "Zpracovani: promyté\nChut: hagebutte, med, rybíz"
        val grounding = label(source)
        val process = field("processType", "Washed")
        val notes = field("tastingNotes", "currant, rosehip, honey")

        val grounded = grounding.textCandidates(listOf(process, notes))
        assertEquals(listOf("Washed", "currant, rosehip, honey"), grounded.map { it.value })
        assertEquals(source.lines(), grounded.map { it.supportingText })
        assertTrue(grounding.textCandidates(listOf(
            field("processType", "Honey"),
            field("tastingNotes", "currant, rosehip, honey, yuzu"),
        )).isEmpty())
        assertTrue(label("Lot: hagebutte, med, rybíz").textCandidates(listOf(notes)).isEmpty())
        assertEquals("Chut: Ribiz, šipka, med", label("Chut: Ribiz, šipka, med").textCandidates(listOf(notes)).single().supportingText)
        assertTrue(label("Chut: Ribiz, med").textCandidates(listOf(field("tastingNotes", "currant, honey"))).isEmpty())
    }

    @Test
    fun `vision can act on a marked scale or an unresolved caption on the selected photo`() {
        val grounding = label("43\nColombia", "Farm: La Esperanza\nRoast Profile\n1 2 3 4 5")
        assertEquals(setOf("origin"), grounding.fieldsWithVisionEvidence("front"))
        val recoverable = grounding.fieldsWithVisionEvidence("back")
        assertTrue("farm" in recoverable)
        assertTrue("roastLevel" in recoverable)
        assertTrue("roastLevel" in label("Roast Profile\nMedium-Light").fieldsWithVisionEvidence("front"))
        assertTrue("isDecaf" !in label("Decaf\nRegular Coffee").fieldsWithVisionEvidence("front"))
        val farm = field("farm", "La Esperanza", "Farm: La Esperanza").copy(sourceType = BagFieldSourceType.OCR)
        assertTrue("farm" !in label("Farm: La Esperanza", ocrCandidates = listOf(farm)).fieldsWithVisionEvidence("front"))
        assertTrue(label("43").fieldsWithVisionEvidence("front").isEmpty())
    }

    @Test
    fun `resolution reports when sanitization drops a resolved candidate before review`() = runTest {
        val weight = BagFieldEvidence("weight", "unreadable", sourceType = BagFieldSourceType.OCR, confidence = BagFieldConfidence.HIGH)
        val events = mutableListOf<ScanFieldDiagnostic>()
        withContext(ScanDiagnosticContext(sessionKey = 7)) {
            recordFieldResolution(ScanFieldCheckpoint.FINAL_RESOLUTION, mapOf("weight" to weight), listOf("weight"),
                emit = { events += it })
        }
        assertTrue(events.all { it.field == BagDraftField.WEIGHT })
        assertEquals(listOf(ScanFieldDecision.REJECTED, ScanFieldDecision.MISSING), events.map { it.decision })
        assertEquals(ScanFieldReason.SANITIZATION_REMOVED, events.first().reason)
    }
    @Test
    fun `name diagnostics distinguish a wrong role from text without supporting evidence`() {
        val printedRoaster = field("roaster", "Portside", "Portside\nPRAŽÍRNA KÁVY")
            .copy(sourceType = BagFieldSourceType.OCR, previewUri = "front")
        val grounding = label("Portside\nPRAŽÍRNA KÁVY\nGranite Trail", ocrCandidates = listOf(printedRoaster))
        val events = mutableListOf<Pair<ScanFieldDecision, ScanFieldReason?>>()
        val result = grounding.textCandidates(
            listOf(field("name", "Portside"), field("name", "Missing Label"), field("name", "Granite Trail")),
        ) { fieldName, source, decision, reason ->
            assertEquals("name", fieldName)
            assertEquals(BagFieldSourceType.LLM, source)
            events += decision to reason
        }
        assertEquals("Granite Trail", result.single().value)
        assertEquals(listOf(
            ScanFieldDecision.REJECTED to ScanFieldReason.CONFLICTING_ROLE,
            ScanFieldDecision.REJECTED to ScanFieldReason.UNSUPPORTED_EVIDENCE,
            ScanFieldDecision.GROUNDED to null,
        ), events)
    }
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
    fun `pipe rows retain their own role and altitude evidence`() {
        val grounding = label("Roastery | North Axis\nVariety | Bourbon\nElevation | 1 350–1 850 m. a. s. I.")
        val resolved = grounding.textCandidates(listOf(field("roaster", "North Axis"), field("altitude", "1350–1850 m")))

        assertEquals(listOf("Roastery | North Axis", "Elevation | 1 350–1 850 m. a. s. I."), resolved.map { it.supportingText })
        assertTrue(grounding.textCandidates(listOf(field("roaster", "Variety | Bourbon"))).isEmpty())
    }

    @Test
    fun `unsupported visual claims and duplicate identities abstain`() {
        val grounding = label("Delight\nWHOLE BEAN COFFEE")
        assertTrue(grounding.textCandidates(listOf(field("name", "Light"), field("roaster", "Invented"))).isEmpty())
        assertTrue(grounding.textCandidates(listOf(field("name", "Delight"), field("roaster", "Delight"))).isEmpty())

        val candidate = field("name", "Missing from OCR", "Missing from OCR")
        assertTrue(grounding.visionCandidates(listOf(candidate), "front").isEmpty())
        assertTrue(!label("Filter Roast", "ROAST PROFILE\nFilter\nEspresso").canReadMarkedRoastScale("back"))
    }

    @Test
    fun `printed roast style is a fallback and a separate marked scale can supply the degree`() {
        val grounding = label("ROAST\nFilter Roast", "ROAST PROFILE\nLIGHT\nDARK")
        val printed = requireNotNull(grounding.printedRoast)
        assertEquals("Filter", printed.value)
        assertEquals("Filter Roast", printed.supportingText)
        assertEquals("front", printed.previewUri)
        assertTrue(grounding.textCandidates(listOf(field("roastLevel", "LIGHT"))).isEmpty())
        assertTrue("roastLevel" !in grounding.fieldsWithVisionEvidence("front"))
        assertTrue("roastLevel" in grounding.fieldsWithVisionEvidence("back"))
        val candidate = field("roastLevel", "Medium-Light", "2nd of 5 roast dots filled")
        val reading = grounding.visionCandidates(listOf(candidate), "back").single()
        assertTrue(grounding.isGroundedRoastMark(reading))
        assertEquals(BagFieldConfidence.LOW, reading.confidenceHint)
        assertTrue(grounding.visionCandidates(listOf(candidate), "front").isEmpty())
        val explicit = label("ROAST\nFilter Roast\nRoast: Medium", "ROAST PROFILE\nLIGHT\nDARK")
        assertEquals("Medium", explicit.printedRoast?.value)
        assertTrue(explicit.visionCandidates(listOf(candidate), "back").isEmpty())
    }

    @Test
    fun `scale endpoints abstain unless the visual position supports the proposed intensity`() {
        val grounding = label("Roast profile\nLIGHT\nDARK")
        assertNull(grounding.printedRoast)
        assertTrue(grounding.textCandidates(listOf(field("roastLevel", "Light"))).isEmpty())
        assertTrue(grounding.visionCandidates(listOf(field("roastLevel", "Medium", "printed word 'MEDIUM'")), "front").isEmpty())
        assertTrue(grounding.visionCandidates(listOf(field("roastLevel", "Light", "2nd of 5 dots filled")), "front").isEmpty())

        val visual = grounding.visionCandidates(
            listOf(field("roastLevel", "Medium-Light", "2nd of 5 dots filled")), "front",
        ).single()
        assertEquals(BagFieldConfidence.LOW, visual.confidenceHint)
        assertEquals(BagFieldConfidence.LOW, label("Roast level\n1 2 3 4 5").visionCandidates(
            listOf(field("roastLevel", "Medium-Light", "2nd of 5 roast dots marked")), "front",
        ).single().confidenceHint)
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
        assertTrue(splitAcrossPasses.textCandidates(
            listOf(field("expiryDate", "2026-03-03")),
        ).isEmpty())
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
    fun `a real quote from the wrong field cannot produce a draft value`() {
        val grounding = label("250 g\nORIGIN: COLOMBIA")
        val evidence = grounding.textCandidates(listOf(
            field("origin", "Ethiopia", "250 g"), field("origin", "Colombia", "ORIGIN: COLOMBIA"),
        ))
        assertEquals("Colombia", evidence.single().value)
        assertEquals("ORIGIN: COLOMBIA", evidence.single().supportingText)
    }

    @Test
    fun `standalone names retain their line without borrowing roaster or category text`() {
        val grounding = label("PRAZIRNA Brighton\nBrighton\nWHOLE BEAN COFFEE\nCedar Valley\nPŮVOD: Peru")
        val guesses = listOf("Brighton", "CK Brighton", "Whole Bean Coffee", "BRIGHTON Cedar Valley", "Cedar Valley")
        val fields = guesses.flatMap { grounding.textCandidates(listOf(field("name", it))) }
        assertEquals(listOf("Cedar Valley"), fields.map { it.value })
        assertEquals("Cedar Valley", fields.single().supportingText)
    }

    @Test
    fun `growing region producer and cultivar need their specific role and not just printed text`() {
        val grounding = label("ROASTERY: North Arch\nHoney Garden\nCOUNTRY: Guatemala\nPORTLAND, OR\n100% ARABICA\n" +
            "Oblast: Huehuetenango\nFarma: La Esperanza\nOdruda: Bourbon\nZpracovani: Prané")
        val guesses = listOf(field("region", "PORTLAND, OR"), field("region", "Guatemala"),
            field("farm", "Honey Garden"), field("variety", "100% Arabica"), field("farm", "North Arch"),
            field("region", "Huehuetenango"), field("farm", "La Esperanza"), field("variety", "Bourbon"),
            field("processType", "Washed"))

        val accepted = grounding.textCandidates(guesses)
        assertEquals(listOf("Huehuetenango", "La Esperanza", "Bourbon", "Washed"), accepted.map { it.value })
        assertTrue(accepted.all { it.supportingText?.contains(':') == true })
        assertEquals(accepted, grounding.visionCandidates(guesses, "front"))
    }

    @Test
    fun `a bare date or brew suggestion cannot become a roast field`() {
        val grounding = label("BEST BREWED AS\nEspresso\n2026-09-03\n250")
        val candidates = listOf(field("roastLevel", "Espresso"), field("roastDate", "2026-09-03"),
            field("weight", "250 g"), field("altitude", "250 m"), field("isDecaf", "true", "Decaf coffee"))
        assertTrue(grounding.visionCandidates(candidates, "front").isEmpty())
    }

    @Test
    fun `a compact sticker does not justify an invented boundary after the country`() {
        val grounding = label("Alder Coffee Peru Loma Verde-\nDecaffeinated coffee\nBatch #8")
        assertTrue(grounding.textCandidates(listOf(field("name", "Alder Coffee Peru Loma Verde"),
            field("name", "Loma Verde"), field("origin", "Peru"))).isEmpty())
        val title = label("Alder Coffee Peru Loma Verde-\nDecaffeinated coffee", "PRODUCT: Peru Loma Verde")
            .textCandidates(listOf(field("name", "Peru Loma Verde"))).single()
        assertEquals("Peru Loma Verde", title.value)
        assertEquals("PRODUCT: Peru Loma Verde", title.supportingText)
    }

    @Test
    fun `a leading roastery role and business address cannot become name or growing origin`() {
        val grounding = label("PRAZIRNA\nMODRA LOUKA\nJasna Hora\nROASTED IN\nNORWAY", "Packed in Sweden")
        val guesses = listOf(field("name", "MODRA LOUKA"), field("roaster", "PRAZIRNA"), field("origin", "Norway"),
            field("origin", "Sweden"))
        assertTrue(grounding.textCandidates(guesses).isEmpty())
        assertTrue(grounding.textCandidates(listOf(field("roaster", "PRAZIRNA"))).isEmpty())
        assertTrue(grounding.textCandidates(listOf(field("name", "PRAZIRNA"))).isEmpty())
        assertEquals("Jasna Hora", grounding.textCandidates(listOf(field("name", "Jasna Hora"))).single().value)
    }

    @Test
    fun `a coffee suffix on a structured label needs help to distinguish brand and name`() {
        val name = field("name", "North Arch Coffee")
        assertTrue(label("North Arch Coffee\nSmall Lot\nOrigin: Peru\nProcess: Washed").textCandidates(listOf(name)).isEmpty())
        assertEquals("North Arch Coffee", label("North Arch Coffee\nLimited edition").textCandidates(listOf(name)).single().value)
        assertEquals("North Arch Coffee", label("PRODUCT NAME: North Arch Coffee\nOrigin: Peru\nProcess: Washed")
            .textCandidates(listOf(name)).single().value)
    }

    @Test
    fun `a contradictory roaster does not discard a distinct printed name`() {
        val grounding = label("Pine Street\nROASTERY\nEvening Trail\nPRODUCER: El Roble")
        val candidates = listOf(field("name", "Evening Trail"), field("roaster", "El Roble"))

        val accepted = grounding.textCandidates(candidates).single()
        assertEquals("Evening Trail", accepted.value)
        assertEquals("Evening Trail", accepted.supportingText)
    }

    @Test
    fun `a printed street address and a detached identifier cannot become the roaster`() {
        val address = "Maple Lane 2712/26, North Town"
        val code = "G2371"
        val grounding = label("ROASTED BY: Juniper Roasters\n$address\n$code", code)
        val candidates = listOf(field("roaster", address), field("roaster", code), field("roaster", "Juniper Roasters"))
        assertEquals(listOf("Juniper Roasters"), grounding.textCandidates(candidates).map { it.value })
        assertTrue(grounding.visionCandidates(candidates.take(2), "back").isEmpty())
        assertEquals(code, label("PRODUCT NAME: $code").textCandidates(listOf(field("name", code))).single().value)
    }

    @Test
    fun `keeps the printed package mass with alternate units and legal marks`() {
        val grounding = label("BREW SUGGESTION\nDose: 18 g\nNet Wt. 12 oz. (340 g) ℮")
        val net = requireNotNull(grounding.printedWeight)
        assertEquals("340 g", net.value)
        assertEquals("Net Wt. 12 oz. (340 g) ℮", net.supportingText)
        assertEquals("front", net.previewUri)
        assertEquals("340 g", grounding.textCandidates(listOf(field("weight", "12 oz"))).single().value)
        assertTrue(grounding.textCandidates(listOf(field("weight", "18 g"), field("weight", "341 g"))).isEmpty())
        assertEquals("250g", label("ČISTÁ HMOTNOST\n250ge").printedWeight?.value)
    }

    @Test
    fun `rejects unprinted weights brew doses and conflicting package amounts`() {
        for (text in listOf("Dose\n18 g", "Serving size\n18 g", "Use 18 g of coffee", "NET WT: 18", "NET WT: 18 g / 1 lb")) {
            val grounding = label(text)
            assertNull(text, grounding.printedWeight)
            assertTrue(text, grounding.visionCandidates(listOf(field("weight", "18 g", "18 g")), "front").isEmpty())
        }
        val conflicting = label("NET WT: 250 g", "NET WT: 300 g")
        assertNull(conflicting.printedWeight)
        assertTrue(conflicting.textCandidates(listOf(field("weight", "250 g"))).isEmpty())
        assertNull(label("250 g\n500 g", "250 g").printedWeight)
    }

    @Test
    fun `recipe sections and malformed net labels cannot fall back to a bare mass`() {
        for (ingredient in listOf("COFFEE", "WHOLE BEAN COFFEE")) {
            val text = "BREW SUGGESTION\n" + ingredient + "\n18 g\nTIME\n2:45"
            val grounding = label(text)
            assertNull(grounding.printedWeight)
            assertTrue(grounding.textCandidates(listOf(field("weight", "18 g"))).isEmpty())
        }
        val malformed = label("NET WT: 18 g / 1 lb\nWHOLE BEAN COFFEE\n250 g")
        assertNull(malformed.printedWeight)
        assertTrue(malformed.textCandidates(listOf(field("weight", "250 g"))).isEmpty())
        val repeated = label("BREW SUGGESTION\nWATER\n250 g\nNET WEIGHT\n250 g")
        assertEquals("NET WEIGHT\n250 g", repeated.printedWeight?.supportingText)
    }

    @Test
    fun `a misread ounce unit needs an agreeing independently printed metric value`() {
        val grounding = label("NET WEIGHT: 40Z / 113 g")
        assertEquals("113 g", grounding.printedWeight?.value)
        assertEquals("NET WEIGHT: 40Z / 113 g", grounding.printedWeight?.supportingText)
        assertNull(label("NET WEIGHT: 40Z").printedWeight)
        assertNull(label("NET WEIGHT: 4 0Z / 227 g").printedWeight)
    }

    @Test
    fun `a model weight grounded on an existing photo reading cannot vote for that same evidence`() {
        val printed = field("weight", "340 g", "Net WT: 340 g").copy(
            sourceType = BagFieldSourceType.OCR, previewUri = "front",
        )
        val grounding = label("Net WT: 340 g", ocrCandidates = listOf(printed))
        assertTrue(grounding.textCandidates(listOf(field("weight", "340g"))).isEmpty())
        assertEquals("340 g", grounding.printedWeight?.value)
    }

    @Test
    fun `a model title cannot vote again for a supported title from the same transformed photo`() {
        val printed = field("name", "Cedar Point", "Cedar Point").copy(
            sourceType = BagFieldSourceType.OCR, previewUri = "front",
        )
        val grounding = label("Cedar Point", ocrCandidates = listOf(printed))
        assertTrue(grounding.textCandidates(listOf(field("name", "Cedar Point"))).isEmpty())
    }

    @Test
    fun `a located package weight still checks a clear caption from another photo`() {
        val front = field("weight", "250 g", "NET WEIGHT\n250 g").copy(
            sourceType = BagFieldSourceType.OCR, previewUri = "front",
        )
        val contradicts = label("NET WEIGHT\n250 g", "NET WEIGHT: 300 g", locatedWeights = listOf(front))
        assertNull(contradicts.printedWeight)
        assertTrue(contradicts.textCandidates(listOf(field("weight", "250 g"))).isEmpty())
        val consistent = label("NET WEIGHT\n250 g", "NET WEIGHT: 250 g", locatedWeights = listOf(front))
        assertEquals(front, consistent.printedWeight)
    }

    @Test
    fun `an OCR-confused gram suffix needs the literal amount on a different photo`() {
        val both = label("250 g", "NET WT. 250 9")
        assertEquals("250 g", both.printedWeight?.value)
        assertEquals("250 g", both.printedWeight?.supportingText)
        assertNull(label("250 g\nNET WT. 250 9").printedWeight)
        assertNull(label("250 g", "NET WT. 300 9").printedWeight)
        assertNull(label("250 g", "NET WT. 250 9\n\nNET WT. 300 9").printedWeight)
        assertNull(label("WHOLE BEAN COFFEE\n300 g\nOther text\n250 g", "NET WT. 250 9").printedWeight)
    }

    @Test
    fun `a product title next to a misordered date caption is still the product title`() {
        val grounding = label("Cedar Point", "BEST BEFORE\nCEDAR POINT\n25 JAN 2027")
        val accepted = grounding.textCandidates(listOf(field("name", "Cedar Point"))).single()
        assertEquals("Cedar Point", accepted.value)
        assertEquals("front", accepted.previewUri)
    }

    @Test
    fun `a joined model name can lose a corroborated brand but needs a complete title on both photos`() {
        val candidates = listOf(field("name", "North Arch Quiet Valley"), field("roaster", "North Arch"))
        val front = "North Arch\nCOFFEE\nQuiet Valley"
        val back = "NORTH ARCH COFFEE\nQUIET VALLEY"
        assertEquals("Quiet Valley", label(front, back).textCandidates(candidates)
            .single { it.fieldName == "name" }.value)
        assertTrue(label(front, "NORTH ARCH COFFEE").textCandidates(candidates).none { it.fieldName == "name" })
        assertTrue(label("North Arch\nQuiet Valley", "QUIET VALLEY").textCandidates(candidates).none { it.fieldName == "name" })
        val explicit = field("name", "North Arch Quiet Valley", "PRODUCT NAME: North Arch Quiet Valley")
            .copy(sourceType = BagFieldSourceType.OCR, previewUri = "front")
        val complete = label(front + "\nPRODUCT NAME: North Arch Quiet Valley", back, ocrCandidates = listOf(explicit))
        assertTrue(complete.textCandidates(candidates).none { it.fieldName == "name" })
    }

    @Test
    fun `package form or agreeing sides can establish a standalone weight`() {
        val front = label("WHOLE BEAN COFFEE\n250 g ℮").printedWeight
        assertEquals("250 g", front?.value)
        assertEquals("WHOLE BEAN COFFEE\n250 g ℮", front?.supportingText)
        assertEquals("250 g", label("250 g", "250g e").printedWeight?.value)
        assertNull(label("250 g").printedWeight)
    }

    private fun label(
        front: String,
        back: String? = null,
        ocrCandidates: List<BagFieldCandidate> = emptyList(),
        title: BagFieldEvidence? = null,
        locatedWeights: List<BagFieldCandidate> = emptyList(),
    ) =
        BagLabelGrounding(buildList {
            val quality = BagCaptureQuality(30f, 0f, 0f, 0f, 1, true)
            add(BagPhotoAnalysis("front", BagCaptureSide.FRONT, quality, front))
            back?.let { add(BagPhotoAnalysis("back", BagCaptureSide.BACK, quality, it)) }
        }, ocrCandidates, title, locatedWeights)

    private fun field(name: String, value: String, evidence: String? = null) =
        BagFieldCandidate(
            name, value, sourceType = BagFieldSourceType.LLM, supportingText = evidence,
            confidenceHint = BagFieldConfidence.HIGH,
        )
}
