package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.network.llm.LlmCombineRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionResult
import com.adsamcik.starlitcoffee.data.network.llm.LlmInferenceProvider
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.KnownFieldValues
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the final combine/reconciliation pass orchestration in
 * [BagPhotoExtractor.runCombineEnrichmentIfNeeded]: gating (both passes must
 * contribute, provider must support it), and retaining only choices supported
 * by the earlier reads.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BagPhotoExtractorCombineTest {

    private class CombineProvider(
        private val supports: Boolean = true,
        private val available: Boolean = true,
        private val response: List<BagFieldCandidate> = emptyList(),
    ) : LlmInferenceProvider {
        var lastRequest: LlmCombineRequest? = null
            private set
        var combineCalls = 0
            private set

        override suspend fun extractBagFields(request: LlmExtractionRequest): LlmExtractionResult =
            LlmExtractionResult.Unavailable("stub")

        override fun isAvailable(): Boolean = available
        override fun supportsCombine(): Boolean = supports

        override suspend fun combineBagFields(request: LlmCombineRequest): LlmExtractionResult {
            combineCalls++
            lastRequest = request
            return LlmExtractionResult.Success(fieldCandidates = response)
        }
    }

    private fun llmCandidate(field: String, value: String) = BagFieldCandidate(
        fieldName = field,
        value = value,
        sourceType = BagFieldSourceType.LLM,
        confidenceHint = BagFieldConfidence.HIGH,
    )

    private fun lookupCandidate(field: String, value: String) = BagFieldCandidate(
        fieldName = field,
        value = value,
        sourceType = BagFieldSourceType.BARCODE_LOOKUP,
        confidenceHint = BagFieldConfidence.HIGH,
    )

    private fun extractor(provider: LlmInferenceProvider) =
        BagPhotoExtractor(appContext = null, llmProvider = provider)

    @Test
    fun `combine can choose an earlier reading with its original evidence and confidence`() = runTest {
        val provider = CombineProvider(response = listOf(
            llmCandidate("origin", "Colombia"), llmCandidate("processType", "Invented"),
        ))
        val text = listOf(llmCandidate("origin", "Colmbia"), llmCandidate("processType", "Honey"))
        val supported = llmCandidate("origin", "Colombia").copy(
            supportingText = "ORIGIN: COLOMBIA", confidenceHint = BagFieldConfidence.MEDIUM,
        )
        val vision = listOf(supported, llmCandidate("processType", "Washed"))

        val result = extractor(provider).runCombineEnrichmentIfNeeded(
            textPassCandidates = text,
            visionPassCandidates = vision,
            allCandidates = text + vision,
            knownFieldValues = KnownFieldValues.EMPTY,
        )

        assertEquals(1, provider.combineCalls)
        assertEquals(listOf(supported), result)
        assertEquals(setOf("origin", "processType"), provider.lastRequest?.fieldsNeeded)
    }

    @Test
    fun `combine is skipped when the vision pass produced nothing`() = runTest {
        val provider = CombineProvider(response = listOf(llmCandidate("name", "Tumbaga")))

        val result = extractor(provider).runCombineEnrichmentIfNeeded(
            textPassCandidates = listOf(llmCandidate("name", "Tumbaga")),
            visionPassCandidates = emptyList(),
            allCandidates = listOf(llmCandidate("name", "Tumbaga")),
            knownFieldValues = KnownFieldValues.EMPTY,
        )

        assertTrue(result.isEmpty())
        assertEquals(0, provider.combineCalls)
    }

    @Test
    fun `combine is skipped when the provider does not support it`() = runTest {
        val provider = CombineProvider(supports = false, response = listOf(llmCandidate("name", "X")))

        val result = extractor(provider).runCombineEnrichmentIfNeeded(
            textPassCandidates = listOf(llmCandidate("name", "A")),
            visionPassCandidates = listOf(llmCandidate("name", "B")),
            allCandidates = listOf(llmCandidate("name", "A")),
            knownFieldValues = KnownFieldValues.EMPTY,
        )

        assertTrue(result.isEmpty())
        assertEquals(0, provider.combineCalls)
    }

    @Test
    fun `combine excludes fields already pinned by an authoritative source`() = runTest {
        val provider = CombineProvider(response = listOf(llmCandidate("name", "Acme")))
        val text = listOf(llmCandidate("name", "Tumbaga"), llmCandidate("origin", "Kolumbie"), llmCandidate("region", "Huia"))
        val vision = listOf(llmCandidate("name", "Acme"), llmCandidate("origin", "Colombia"), llmCandidate("region", "Huila"))
        val all = text + vision + lookupCandidate("origin", "Colombia")

        val result = extractor(provider).runCombineEnrichmentIfNeeded(
            textPassCandidates = text,
            visionPassCandidates = vision,
            allCandidates = all,
            knownFieldValues = KnownFieldValues.EMPTY,
        )

        val requested = provider.lastRequest?.fieldsNeeded
        assertEquals(setOf("region"), requested)
        assertNull("origin must not be sent to combine", requested?.firstOrNull { it == "origin" })
        assertTrue(result.isEmpty())
    }

    @Test
    fun `combine skips fields where both passes already agree`() = runTest {
        val provider = CombineProvider(response = emptyList())
        val text = listOf(llmCandidate("region", "Huila"))
        val vision = listOf(llmCandidate("region", "Huila"))

        val result = extractor(provider).runCombineEnrichmentIfNeeded(
            textPassCandidates = text,
            visionPassCandidates = vision,
            allCandidates = text + vision,
            knownFieldValues = KnownFieldValues.EMPTY,
        )

        assertTrue(result.isEmpty())
        assertEquals(0, provider.combineCalls)
    }
}
