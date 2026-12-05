package com.adsamcik.starlitcoffee.viewmodel

import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldEvidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [BagVisionPlanner] — the gating + merge policy for the bag
 * scan vision second pass. Verifies vision is triggered for unsettled
 * visual-only fields, skipped for authoritatively/confidently resolved ones,
 * and that vision candidates can never override an authoritative value.
 */
class BrewBagVisionTest {

    private fun evidence(
        field: String,
        source: BagFieldSourceType,
        confidence: BagFieldConfidence,
    ) = BagFieldEvidence(
        fieldName = field,
        value = "value",
        sourceType = source,
        confidence = confidence,
    )

    private fun candidate(field: String) = BagFieldCandidate(
        fieldName = field,
        value = "Medium-Light",
        sourceType = BagFieldSourceType.LLM,
        confidenceHint = BagFieldConfidence.HIGH,
    )

    private fun lowCandidate(field: String) = BagFieldCandidate(
        fieldName = field,
        value = "Medium-Light",
        sourceType = BagFieldSourceType.LLM,
        confidenceHint = BagFieldConfidence.LOW,
    )

    // --- selectVisionFields ---

    @Test
    fun `selectVisionFields keeps unresolved fields with evidence from the selected photo`() {
        val fields = BagVisionPlanner.selectVisionFields(emptyMap(), BagVisionPlanner.VISION_WORTHY_FIELDS)
        assertEquals(BagVisionPlanner.VISION_WORTHY_FIELDS, fields)
    }

    @Test
    fun `missing fields do not trigger vision without label evidence`() {
        assertTrue(BagVisionPlanner.selectVisionFields(emptyMap(), emptySet()).isEmpty())
        assertEquals(setOf("farm"), BagVisionPlanner.selectVisionFields(emptyMap(), setOf("farm", "weight")))
    }

    @Test
    fun `a grounded scale proposal can replace the local style suggestion without replacing a lookup`() {
        val style = evidence("roastLevel", BagFieldSourceType.CONSENSUS, BagFieldConfidence.HIGH).copy(value = "Filter")
        val mark = lowCandidate("roastLevel")
        val resolved = mapOf("roastLevel" to style)
        assertTrue(BagVisionPlanner.selectVisionFields(resolved, setOf("roastLevel")).isEmpty())
        assertEquals(setOf("roastLevel"), BagVisionPlanner.selectVisionFields(
            resolved, setOf("roastLevel"), markedRoastScale = true,
        ))
        assertTrue(BagVisionPlanner.filterVisionCandidates(listOf(mark), resolved).isEmpty())
        assertEquals(listOf(mark), BagVisionPlanner.filterVisionCandidates(
            listOf(mark), resolved, isGroundedRoastMark = { it == mark },
        ))
        val fromBarcode = mapOf("roastLevel" to style.copy(sourceType = BagFieldSourceType.BARCODE_LOOKUP))
        assertTrue(BagVisionPlanner.selectVisionFields(
            fromBarcode, setOf("roastLevel"), markedRoastScale = true,
        ).isEmpty())
        assertTrue(BagVisionPlanner.filterVisionCandidates(
            listOf(mark), fromBarcode, isGroundedRoastMark = { it == mark },
        ).isEmpty())
    }

    @Test
    fun `a medium confidence reading with a quoted location stays in review without another inference`() {
        val reading = evidence("variety", BagFieldSourceType.OCR, BagFieldConfidence.MEDIUM)
            .copy(supportingText = "Variety | Bourbon", previewRect = BagPhotoRect(0.1f, 0.3f, 0.7f, 0.4f))
        assertTrue(BagVisionPlanner.selectVisionFields(mapOf("variety" to reading), setOf("variety")).isEmpty())
        assertEquals(setOf("variety"), BagVisionPlanner.selectVisionFields(
            mapOf("variety" to reading.copy(previewRect = null)), setOf("variety"),
        ))
        val resolved = mapOf("variety" to reading.copy(value = "Bourbon"))
        val secondReading = BagFieldCandidate("variety", "Caturra", sourceType = BagFieldSourceType.OCR,
            supportingText = "Variety | Caturra")
        val conflicts = BagVisionPlanner.conflictingPrintedFields(resolved, listOf(secondReading))
        assertEquals(setOf("variety"), BagVisionPlanner.selectVisionFields(resolved, setOf("variety"), conflicts))
    }

    @Test
    fun `vision-worthy fields cover identity and concept fields, not structural ones`() {
        val fields = BagVisionPlanner.VISION_WORTHY_FIELDS
        // Identity + concept fields the cropped-label vision pass re-reads so the
        // combine pass can reconcile them (especially names).
        listOf("name", "roaster", "origin", "variety", "processType", "roastLevel", "isDecaf")
            .forEach { assertTrue("$it should be vision-worthy", it in fields) }
        // Structural numeric/date fields stay with OCR (more reliable on digits).
        listOf("weight", "altitude", "roastDate", "expiryDate")
            .forEach { assertFalse("$it should NOT be vision-worthy", it in fields) }
    }

    @Test
    fun `selectVisionFields excludes a field resolved by barcode lookup`() {
        val resolved = mapOf(
            "roastLevel" to evidence("roastLevel", BagFieldSourceType.BARCODE_LOOKUP, BagFieldConfidence.HIGH),
        )
        val fields = BagVisionPlanner.selectVisionFields(resolved, setOf("roastLevel", "isDecaf"))
        assertFalse("roastLevel resolved by barcode should not need vision", "roastLevel" in fields)
        assertTrue("isDecaf is still unresolved", "isDecaf" in fields)
    }

    @Test
    fun `selectVisionFields still includes a field only the text LLM guessed`() {
        // The resolver weights LLM highly, so a hallucinated visual field can
        // resolve to HIGH; for visual fields we re-verify against the image.
        val resolved = mapOf(
            "roastLevel" to evidence("roastLevel", BagFieldSourceType.LLM, BagFieldConfidence.HIGH),
        )
        assertTrue("roastLevel" in BagVisionPlanner.selectVisionFields(resolved, setOf("roastLevel")))
    }

    @Test
    fun `selectVisionFields excludes a high-confidence OCR read`() {
        val resolved = mapOf(
            "roastLevel" to evidence("roastLevel", BagFieldSourceType.OCR, BagFieldConfidence.HIGH),
        )
        assertFalse("roastLevel" in BagVisionPlanner.selectVisionFields(resolved, setOf("roastLevel")))
    }

    @Test
    fun `selectVisionFields includes a low-confidence OCR read`() {
        val resolved = mapOf(
            "roastLevel" to evidence("roastLevel", BagFieldSourceType.OCR, BagFieldConfidence.LOW),
        )
        assertTrue("roastLevel" in BagVisionPlanner.selectVisionFields(resolved, setOf("roastLevel")))
    }

    // --- filterVisionCandidates ---

    @Test
    fun `filterVisionCandidates keeps a candidate that fills a gap`() {
        val kept = BagVisionPlanner.filterVisionCandidates(listOf(candidate("roastLevel")), emptyMap())
        assertEquals(1, kept.size)
    }

    @Test
    fun `filterVisionCandidates drops a candidate that would override a barcode value`() {
        val resolved = mapOf(
            "roastLevel" to evidence("roastLevel", BagFieldSourceType.BARCODE_LOOKUP, BagFieldConfidence.HIGH),
        )
        val kept = BagVisionPlanner.filterVisionCandidates(listOf(candidate("roastLevel")), resolved)
        assertTrue("vision must not override an authoritative value", kept.isEmpty())
    }

    @Test
    fun `filterVisionCandidates keeps a candidate refining a weak text-LLM value`() {
        val resolved = mapOf(
            "roastLevel" to evidence("roastLevel", BagFieldSourceType.LLM, BagFieldConfidence.HIGH),
        )
        val kept = BagVisionPlanner.filterVisionCandidates(listOf(candidate("roastLevel")), resolved)
        assertEquals(1, kept.size)
    }

    // --- Idea #7: low-confidence vision abstention calibration ---

    @Test
    fun `filterVisionCandidates drops a low-confidence candidate overriding a present value`() {
        val resolved = mapOf(
            "roastLevel" to evidence("roastLevel", BagFieldSourceType.LLM, BagFieldConfidence.MEDIUM),
        )
        val kept = BagVisionPlanner.filterVisionCandidates(listOf(lowCandidate("roastLevel")), resolved)
        assertTrue("an uncertain vision guess must not clobber a present value", kept.isEmpty())
    }

    @Test
    fun `filterVisionCandidates keeps a low-confidence candidate that only fills a gap`() {
        val kept = BagVisionPlanner.filterVisionCandidates(listOf(lowCandidate("roastLevel")), emptyMap())
        assertEquals("an uncertain vision read may still fill an empty field", 1, kept.size)
    }

    // --- isAuthoritativelySettled ---

    @Test
    fun `isAuthoritativelySettled is true only for authoritative sources`() {
        assertTrue(
            BagVisionPlanner.isAuthoritativelySettled(
                evidence("origin", BagFieldSourceType.CONSENSUS, BagFieldConfidence.HIGH),
            ),
        )
        assertFalse(
            "a confident LLM read is not authoritative",
            BagVisionPlanner.isAuthoritativelySettled(
                evidence("origin", BagFieldSourceType.LLM, BagFieldConfidence.HIGH),
            ),
        )
        assertFalse(BagVisionPlanner.isAuthoritativelySettled(null))
    }
}
