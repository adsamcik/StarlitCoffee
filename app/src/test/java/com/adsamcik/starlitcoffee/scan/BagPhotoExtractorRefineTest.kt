package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionResult
import com.adsamcik.starlitcoffee.data.network.llm.LlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.llm.LlmRefineRequest
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.BagPhotoScanSupport
import com.adsamcik.starlitcoffee.util.CoffeeFilterVocabulary
import com.adsamcik.starlitcoffee.util.CoffeeVocabularyEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the post-translation refinement pass in
 * [BagPhotoExtractor.runRefineEnrichmentIfNeeded]: gating (provider support,
 * vocabulary present, something to suggest), authoritative-source exclusion, and
 * that close vocabulary candidates are offered to the LLM per field.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BagPhotoExtractorRefineTest {

    private class RefineProvider(
        private val supports: Boolean = true,
        private val available: Boolean = true,
        private val response: List<BagFieldCandidate> = emptyList(),
    ) : LlmInferenceProvider {
        var lastRequest: LlmRefineRequest? = null
            private set
        var refineCalls = 0
            private set

        override suspend fun extractBagFields(request: LlmExtractionRequest): LlmExtractionResult =
            LlmExtractionResult.Unavailable("stub")

        override fun isAvailable(): Boolean = available
        override fun supportsRefine(): Boolean = supports

        override suspend fun refineBagFields(request: LlmRefineRequest): LlmExtractionResult {
            refineCalls++
            lastRequest = request
            return LlmExtractionResult.Success(fieldCandidates = response)
        }
    }

    private val vocabulary = CoffeeFilterVocabulary(
        origins = listOf(
            CoffeeVocabularyEntry("Colombia"),
            CoffeeVocabularyEntry("Ethiopia"),
            CoffeeVocabularyEntry("Kenya"),
        ),
        processTypes = listOf(CoffeeVocabularyEntry("Washed", listOf("Wet Process"))),
        varieties = listOf(CoffeeVocabularyEntry("Geisha", listOf("Gesha"))),
        roastLevels = listOf(CoffeeVocabularyEntry("Light")),
    )

    private fun llmCandidate(field: String, value: String) = BagFieldCandidate(
        fieldName = field,
        value = value,
        sourceType = BagFieldSourceType.LLM,
        confidenceHint = BagFieldConfidence.HIGH,
        supportingText = "$field: $value",
    )

    private fun lookupCandidate(field: String, value: String) = BagFieldCandidate(
        fieldName = field,
        value = value,
        sourceType = BagFieldSourceType.BARCODE_LOOKUP,
        confidenceHint = BagFieldConfidence.HIGH,
    )

    private fun extractor(provider: LlmInferenceProvider) =
        BagPhotoExtractor(appContext = null, llmProvider = provider, vocabularyProvider = { vocabulary })

    @Test
    fun `refine offers close vocabulary candidates and folds the chosen value`() = runTest {
        val provider = RefineProvider(response = listOf(llmCandidate("variety", "Geisha")))

        val result = extractor(provider).runRefineEnrichmentIfNeeded(
            allCandidates = listOf(llmCandidate("variety", "Gesha")),
        )

        assertEquals(1, provider.refineCalls)
        assertEquals(setOf("variety"), provider.lastRequest?.fieldsNeeded)
        assertEquals(listOf("Geisha"), provider.lastRequest?.suggestionsByField?.get("variety"))
        assertEquals(listOf("Geisha"), result.map { it.value })
    }

    @Test
    fun `canonicalization wins final field resolution including repeated model readings`() = runTest {
        val provider = RefineProvider(response = listOf(llmCandidate("variety", "Geisha")))
        val candidates = mutableListOf(
            llmCandidate("variety", "Gesha").copy(supportingText = "Varietal: Gesha"),
            llmCandidate("variety", "Gesha").copy(supportingText = "Gesha"),
        )

        extractor(provider).applyRefineEnrichmentIfNeeded(candidates)

        assertEquals(1, provider.refineCalls)
        assertEquals("Geisha", BagPhotoScanSupport.resolveField("variety", candidates)?.value)
        assertTrue(BagPhotoScanSupport.resolveField("variety", candidates)?.supportingText.orEmpty().contains("Gesha"))
        assertTrue(candidates.none { it.value == "Gesha" })
    }

    @Test
    fun `a nearby vocabulary entry cannot replace an unsupported or unrecognized reading`() = runTest {
        val provider = RefineProvider(response = listOf(llmCandidate("origin", "Colombia"), llmCandidate("variety", "Geisha")))
        val originals = listOf(llmCandidate("origin", "Columbia"), llmCandidate("variety", "Gesha").copy(supportingText = null))
        val candidates = originals.toMutableList()

        assertTrue(extractor(provider).applyRefineEnrichmentIfNeeded(candidates).candidates.isEmpty())
        assertEquals(0, provider.refineCalls)
        assertEquals(originals, candidates)
    }

    @Test
    fun `unoffered refinement cannot replace a reading or inherit its evidence`() = runTest {
        val provider = RefineProvider(response = listOf(llmCandidate("variety", "Ethiopia")))
        val original = llmCandidate("variety", "Gesha")
        val candidates = mutableListOf(original)

        assertTrue(extractor(provider).applyRefineEnrichmentIfNeeded(candidates).candidates.isEmpty())
        assertEquals(1, provider.refineCalls)
        assertEquals(listOf(original), candidates)
    }

    @Test
    fun `uncertain refinement preserves the previous resolved value`() = runTest {
        val provider = RefineProvider(response = listOf(
            llmCandidate("variety", "Geisha").copy(confidenceHint = BagFieldConfidence.LOW),
        ))
        val candidates = mutableListOf(llmCandidate("variety", "Gesha"))

        extractor(provider).applyRefineEnrichmentIfNeeded(candidates)

        assertEquals("Gesha", BagPhotoScanSupport.resolveField("variety", candidates)?.value)
    }

    @Test
    fun `refine is skipped when the value is already canonical`() = runTest {
        val provider = RefineProvider(response = listOf(llmCandidate("origin", "Colombia")))

        val result = extractor(provider).runRefineEnrichmentIfNeeded(
            allCandidates = listOf(llmCandidate("origin", "Colombia")),
        )

        assertTrue(result.isEmpty())
        assertEquals(0, provider.refineCalls)
    }

    @Test
    fun `refine is skipped when the provider does not support it`() = runTest {
        val provider = RefineProvider(supports = false, response = listOf(llmCandidate("origin", "Colombia")))

        val result = extractor(provider).runRefineEnrichmentIfNeeded(
            allCandidates = listOf(llmCandidate("variety", "Gesha")),
        )

        assertTrue(result.isEmpty())
        assertEquals(0, provider.refineCalls)
    }

    @Test
    fun `refine is skipped without a vocabulary`() = runTest {
        val provider = RefineProvider(response = listOf(llmCandidate("origin", "Colombia")))
        val extractor = BagPhotoExtractor(
            appContext = null,
            llmProvider = provider,
            vocabularyProvider = { null },
        )

        val result = extractor.runRefineEnrichmentIfNeeded(
            allCandidates = listOf(llmCandidate("variety", "Gesha")),
        )

        assertTrue(result.isEmpty())
        assertEquals(0, provider.refineCalls)
    }

    @Test
    fun `refine excludes fields already pinned by an authoritative source`() = runTest {
        val provider = RefineProvider(response = emptyList())

        // variety is pinned by a barcode lookup as "Gesha" — a variant that WOULD
        // otherwise get the suggestion "Geisha"; being authoritative excludes it.
        extractor(provider).runRefineEnrichmentIfNeeded(
            allCandidates = listOf(lookupCandidate("variety", "Gesha")),
        )

        assertEquals(0, provider.refineCalls)
    }
}
