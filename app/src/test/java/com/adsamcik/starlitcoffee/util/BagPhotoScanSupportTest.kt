package com.adsamcik.starlitcoffee.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class BagPhotoScanSupportTest {
    @Test
    fun `two model readings grounded to one identity quote do not become consensus`() {
        val candidate = BagFieldCandidate(
            fieldName = "roaster",
            value = "Cedar Works",
            sourceType = BagFieldSourceType.LLM,
            confidenceHint = BagFieldConfidence.LOW,
            supportingText = "Roasted by Cedar Works",
            previewUri = "front",
        )
        val repeated = candidate.copy(supportingText = "ROASTED BY\nCEDAR WORKS")
        val shared = requireNotNull(BagPhotoScanSupport.resolveField("roaster", listOf(candidate, repeated)))
        assertEquals(BagFieldSourceType.LLM, shared.sourceType)
        assertEquals(BagFieldConfidence.LOW, shared.confidence)

        val separate = repeated.copy(previewUri = "back")
        val corroborated = requireNotNull(BagPhotoScanSupport.resolveField("roaster", listOf(candidate, separate)))
        assertEquals(BagFieldSourceType.CONSENSUS, corroborated.sourceType)
    }

    // --- Canonical Grouping ---

    @Test
    fun `resolveField groups multilingual aliases by canonical key`() {
        val resolved = BagPhotoScanSupport.resolveField(
            fieldName = "origin",
            candidates = listOf(
                BagFieldCandidate(
                    fieldName = "origin",
                    value = "Ethiopia",
                    rawValue = "Ethiopia",
                    canonicalKey = "ETHIOPIA",
                    sourceType = BagFieldSourceType.OCR,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
                BagFieldCandidate(
                    fieldName = "origin",
                    value = "Ethiopia",
                    rawValue = "Etiopie",
                    canonicalKey = "ETHIOPIA",
                    sourceType = BagFieldSourceType.OCR,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
            ),
        )

        assertNotNull(resolved)
        assertEquals(BagFieldSourceType.CONSENSUS, resolved!!.sourceType)
        assertEquals("ETHIOPIA", resolved.canonicalKey)
        assertEquals("Ethiopia", resolved.value)
    }

    @Test
    fun `buildPrefill carries field confidence into OCR prefill`() {
        val prefill = BagPhotoScanSupport.buildPrefill(
            resolvedFields = mapOf(
                "origin" to BagFieldEvidence(
                    fieldName = "origin",
                    value = "Ethiopia",
                    sourceType = BagFieldSourceType.CONSENSUS,
                    confidence = BagFieldConfidence.HIGH,
                ),
                "variety" to BagFieldEvidence(
                    fieldName = "variety",
                    value = "SL28",
                    sourceType = BagFieldSourceType.OCR,
                    confidence = BagFieldConfidence.MEDIUM,
                ),
            ),
        )

        assertEquals("Ethiopia", prefill.origin)
        assertEquals(BagFieldConfidence.HIGH, prefill.fieldConfidence["origin"])
        assertEquals(BagFieldConfidence.MEDIUM, prefill.fieldConfidence["variety"])
    }

    @Test
    fun `buildPrefill maps decaf evidence into OCR prefill`() {
        val prefill = BagPhotoScanSupport.buildPrefill(
            resolvedFields = mapOf(
                "isDecaf" to BagFieldEvidence(
                    fieldName = "isDecaf",
                    value = "Decaf",
                    canonicalKey = "true",
                    sourceType = BagFieldSourceType.CONSENSUS,
                    confidence = BagFieldConfidence.HIGH,
                ),
            ),
        )

        assertEquals(true, prefill.isDecaf)
        assertEquals(BagFieldConfidence.HIGH, prefill.fieldConfidence["isDecaf"])
    }

    @Test
    fun `buildPrefill maps explicit false to non-decaf`() {
        // Regression: the LLM (text-only OCR path) routinely returns
        // `isDecaf: false` as a primitive in its structured JSON, which
        // serialises into the candidate's `value` as the string "false".
        // The previous implementation looked at `containsKey("isDecaf")`
        // and treated any presence as truth, so a perfectly-confident
        // "this bag is NOT decaf" signal rendered as the rose-of-decaf
        // chip in the review sheet. Verify the explicit false now
        // round-trips as false.
        val prefill = BagPhotoScanSupport.buildPrefill(
            resolvedFields = mapOf(
                "isDecaf" to BagFieldEvidence(
                    fieldName = "isDecaf",
                    value = "false",
                    canonicalKey = "false",
                    sourceType = BagFieldSourceType.LLM,
                    confidence = BagFieldConfidence.HIGH,
                ),
            ),
        )

        assertEquals(false, prefill.isDecaf)
    }

    @Test
    fun `buildPrefill returns null isDecaf when no candidate present`() {
        val prefill = BagPhotoScanSupport.buildPrefill(
            resolvedFields = mapOf(
                "origin" to BagFieldEvidence(
                    fieldName = "origin",
                    value = "Ethiopia",
                    canonicalKey = "ethiopia",
                    sourceType = BagFieldSourceType.OCR,
                    confidence = BagFieldConfidence.HIGH,
                ),
            ),
        )

        assertEquals(null, prefill.isDecaf)
    }

    @Test
    fun `buildPrefill keeps malformed decaf evidence unknown`() {
        val prefill = BagPhotoScanSupport.buildPrefill(
            resolvedFields = mapOf(
                "isDecaf" to BagFieldEvidence(
                    fieldName = "isDecaf",
                    value = "maybe",
                    sourceType = BagFieldSourceType.LLM,
                    confidence = BagFieldConfidence.MEDIUM,
                ),
            ),
        )

        assertEquals(null, prefill.isDecaf)
    }

    @Test
    fun `authoritative barcode evidence wins over repeated LLM disagreement`() {
        val resolved = BagPhotoScanSupport.resolveField(
            fieldName = "origin",
            candidates = listOf(
                BagFieldCandidate(
                    fieldName = "origin",
                    value = "Colombia",
                    sourceType = BagFieldSourceType.LOCAL_BARCODE_MATCH,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
                BagFieldCandidate(
                    fieldName = "origin",
                    value = "Ethiopia",
                    sourceType = BagFieldSourceType.LLM,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
                BagFieldCandidate(
                    fieldName = "origin",
                    value = "Ethiopia",
                    sourceType = BagFieldSourceType.LLM,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
                BagFieldCandidate(
                    fieldName = "origin",
                    value = "Ethiopia",
                    sourceType = BagFieldSourceType.LLM,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
            ),
        )

        assertNotNull(resolved)
        assertEquals("Colombia", resolved!!.value)
        assertEquals(BagFieldSourceType.LOCAL_BARCODE_MATCH, resolved.sourceType)
        assertEquals(BagFieldConfidence.HIGH, resolved.confidence)
    }

    @Test
    fun `LLM-only evidence is capped below high confidence`() {
        val resolved = BagPhotoScanSupport.resolveField(
            fieldName = "origin",
            candidates = listOf(
                BagFieldCandidate(
                    fieldName = "origin",
                    value = "Ethiopia",
                    sourceType = BagFieldSourceType.LLM,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
            ),
        )

        assertNotNull(resolved)
        assertEquals(BagFieldConfidence.MEDIUM, resolved!!.confidence)
    }

    @Test
    fun `resolveField keeps authoritative representative over multilingual OCR alias`() {
        val resolved = BagPhotoScanSupport.resolveField(
            fieldName = "origin",
            candidates = listOf(
                BagFieldCandidate(
                    fieldName = "origin",
                    value = "Etiopie",
                    rawValue = "Etiopie",
                    canonicalKey = "ETHIOPIA",
                    sourceType = BagFieldSourceType.OCR,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
                BagFieldCandidate(
                    fieldName = "origin",
                    value = "Ethiopia",
                    rawValue = "Etiopie",
                    canonicalKey = "ETHIOPIA",
                    sourceType = BagFieldSourceType.LOCAL_BARCODE_MATCH,
                    confidenceHint = BagFieldConfidence.HIGH,
                ),
            ),
        )

        assertNotNull(resolved)
        assertEquals(BagFieldSourceType.LOCAL_BARCODE_MATCH, resolved!!.sourceType)
        assertEquals("Ethiopia", resolved.value)
        assertEquals("Etiopie", resolved.rawValue)
        assertEquals("ETHIOPIA", resolved.canonicalKey)
        assertEquals(BagFieldConfidence.HIGH, resolved.confidence)
    }

    // --- Review hints ---

    private fun evidence(field: String): BagFieldEvidence = BagFieldEvidence(
        fieldName = field,
        value = "value",
        sourceType = BagFieldSourceType.OCR,
        confidence = BagFieldConfidence.MEDIUM,
    )

    @Test
    fun `buildReviewHints warns to retake when no fields read and service was available`() {
        val hints = BagPhotoScanSupport.buildReviewHints(
            photoAnalyses = emptyList(),
            resolvedFields = emptyMap(),
            scanServiceUnavailable = false,
        )
        val retake = hints.single { it.severity == BagReviewSeverity.WARNING }
        assertEquals(
            "Could not read any fields — retake the photo or add details manually.",
            retake.message,
        )
    }

    @Test
    fun `buildReviewHints suppresses retake warning when scan service was unavailable`() {
        val hints = BagPhotoScanSupport.buildReviewHints(
            photoAnalyses = emptyList(),
            resolvedFields = emptyMap(),
            scanServiceUnavailable = true,
        )
        // No misleading "retake the photo" warning — the empty result is the
        // service being down, not a bad photo. The LLM-status card owns that
        // message and the retry action.
        assertEquals(emptyList<BagPhotoReviewHint>(), hints)
        assertEquals(0, hints.count { it.severity == BagReviewSeverity.WARNING })
    }

    @Test
    fun `buildReviewHints still flags missing critical fields when some were read`() {
        // origin resolved but name/roaster missing — informational, not a retake.
        val hints = BagPhotoScanSupport.buildReviewHints(
            photoAnalyses = emptyList(),
            resolvedFields = mapOf("origin" to evidence("origin")),
            scanServiceUnavailable = true,
        )
        val info = hints.single()
        assertEquals(BagReviewSeverity.INFO, info.severity)
        assertEquals(0, hints.count { it.severity == BagReviewSeverity.WARNING })
    }

    @Test
    fun `buildReviewHints emits no critical hints when name and roaster are present`() {
        val hints = BagPhotoScanSupport.buildReviewHints(
            photoAnalyses = emptyList(),
            resolvedFields = mapOf("name" to evidence("name"), "roaster" to evidence("roaster")),
        )
        assertEquals(emptyList<BagPhotoReviewHint>(), hints)
    }
}
