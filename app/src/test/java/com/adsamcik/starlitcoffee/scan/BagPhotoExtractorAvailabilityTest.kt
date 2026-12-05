package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.network.llm.LlmCombineRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionResult
import com.adsamcik.starlitcoffee.data.network.llm.LlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.llm.LlmRefineRequest
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import com.adsamcik.starlitcoffee.util.BagFieldConfidence
import com.adsamcik.starlitcoffee.util.BagFieldSourceType
import com.adsamcik.starlitcoffee.util.CoffeeFilterVocabulary
import com.adsamcik.starlitcoffee.util.CoffeeVocabularyEntry
import com.adsamcik.starlitcoffee.util.KnownFieldValues
import com.adsamcik.starlitcoffee.util.LlmEnrichmentStatus
import com.adsamcik.starlitcoffee.util.RecognitionCapability
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BagPhotoExtractorAvailabilityTest {
    @Test
    fun `skipped unavailable provider preserves explicit recovery capability`() = runTest {
        availabilityCases.forEach { (capability, status) ->
            val provider = UnavailableProvider(capability, available = false)
            val partialStatuses = mutableListOf<LlmEnrichmentStatus>()
            val result = extractor(provider).extract(
                photoUris = listOf("file:///missing-photo.jpg"),
                knownFieldValues = KnownFieldValues.EMPTY,
                onPartialResult = { partialStatuses += it.llmStatus },
            )

            assertEquals(status, result.llmStatus)
            assertTrue(partialStatuses.contains(status))
            assertEquals(0, provider.calls)
            assertFalse(result.shouldSuggestRetake)
        }
    }

    @Test
    fun `text attempt preserves classified unavailable result without retrying`() = runTest {
        availabilityCases.forEach { (capability, status) ->
            val provider = UnavailableProvider(capability)
            val outcome = extractor(provider).tryLlmEnrichment(
                photoBytes = byteArrayOf(1),
                existingFields = emptyMap(),
                fieldsNeeded = setOf("name"),
                rawOcrText = "Label text",
                knownFieldValues = KnownFieldValues.EMPTY,
            )

            assertEquals(status, outcome.status)
            assertTrue(outcome.candidates.isEmpty())
            assertEquals(1, provider.calls)
        }
    }

    @Test
    fun `text receives related saved identities while translation still receives only label text`() = runTest {
        val requests = mutableListOf<LlmExtractionRequest>()
        val provider = object : LlmInferenceProvider {
            override fun isAvailable() = true
            override suspend fun extractBagFields(request: LlmExtractionRequest): LlmExtractionResult {
                requests.add(request)
                return LlmExtractionResult.Success(emptyList())
            }
        }
        val extractor = extractor(provider)
        val label = "--- FRONT ---\nPine Beacon Coffee\nJarní Haj\nOrigins\nRannl Mlha\n晨光\nKeep in a cool place"
        val library = KnownFieldValues(
            names = (1..15).map { "Unrelated coffee $it" } + listOf("Jarní Háj", "Ranní Mlha", "晨光", "A", "Front"),
            roasters = listOf("Pine Beacon", "Unrelated Roaster"),
        )
        extractor.tryLlmEnrichment(
            photoBytes = byteArrayOf(1),
            existingFields = emptyMap(),
            fieldsNeeded = setOf("name", "roaster"),
            rawOcrText = label,
            knownFieldValues = library,
            translationInput = "Origins",
        )

        assertEquals(1, requests.size)
        val request = requests.single()
        assertEquals(listOf("Jarní Háj", "晨光", "Ranní Mlha"), request.knownFieldValues?.names)
        assertEquals(listOf("Pine Beacon"), request.knownFieldValues?.roasters)
        assertEquals(label, request.rawOcrText)
        assertEquals("Origins", request.translationInput)
    }

    @Test
    fun `vision attempt preserves authorization setup and transient outcomes`() = runTest {
        availabilityCases.forEach { (capability, status) ->
            val provider = UnavailableProvider(capability)
            val outcome = extractor(provider).tryVisionLlmEnrichment(
                photoBytes = byteArrayOf(1),
                existingFields = emptyMap(),
                fieldsNeeded = setOf("name"),
                knownFieldValues = KnownFieldValues.EMPTY,
            )

            assertEquals(status, outcome.status)
            assertTrue(outcome.candidates.isEmpty())
            assertEquals(1, provider.calls)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `vision can return after thirty seconds and stops at forty five seconds without retrying`() = runTest {
        val name = candidate("name", "Valley Morning")
        val cases = listOf(
            Triple(35_000L, LlmEnrichmentStatus.SUCCEEDED, 35_000L),
            Triple(50_000L, LlmEnrichmentStatus.TIMED_OUT, 45_000L),
        )
        for ((replyDelayMs, status, durationMs) in cases) {
            var requests = 0
            val provider = object : LlmInferenceProvider {
                override fun isAvailable() = true

                override suspend fun extractBagFields(request: LlmExtractionRequest): LlmExtractionResult =
                    error("Only vision should run")

                override suspend fun extractBagFieldsWithVision(request: LlmExtractionRequest): LlmExtractionResult {
                    requests++
                    delay(replyDelayMs)
                    return LlmExtractionResult.Success(listOf(name))
                }
            }
            val startedAt = testScheduler.currentTime
            val outcome = extractor(provider).tryVisionLlmEnrichment(
                photoBytes = byteArrayOf(1),
                existingFields = emptyMap(),
                fieldsNeeded = setOf("name"),
                knownFieldValues = KnownFieldValues.EMPTY,
            )

            assertEquals(status, outcome.status)
            assertEquals(if (status == LlmEnrichmentStatus.SUCCEEDED) listOf(name) else emptyList(), outcome.candidates)
            assertEquals(durationMs, testScheduler.currentTime - startedAt)
            assertEquals(1, requests)
        }
    }

    @Test
    fun `combine retains explicit blockers after earlier passes produced values`() = runTest {
        availabilityCases.forEach { (capability, status) ->
            val provider = UnavailableProvider(capability)
            val text = listOf(candidate("origin", "Colmbia"))
            val vision = listOf(candidate("origin", "Colombia"))
            val outcome = extractor(provider).runCombineEnrichmentOutcomeIfNeeded(
                textPassCandidates = text,
                visionPassCandidates = vision,
                allCandidates = text + vision,
                knownFieldValues = KnownFieldValues.EMPTY,
            )

            assertEquals(status, outcome.status)
            assertEquals(capability != RecognitionCapability.TEMPORARILY_UNAVAILABLE, outcome.requiresUserAction)
            assertTrue(outcome.candidates.isEmpty())
            assertEquals(1, provider.calls)
        }
    }

    @Test
    fun `refine retains explicit blockers after earlier passes produced values`() = runTest {
        availabilityCases.forEach { (capability, status) ->
            val provider = UnavailableProvider(capability)
            val outcome = extractor(provider).runRefineEnrichmentOutcomeIfNeeded(
                allCandidates = listOf(candidate("variety", "Gesha").copy(supportingText = "Varietal: Gesha")),
            )

            assertEquals(status, outcome.status)
            assertEquals(capability != RecognitionCapability.TEMPORARILY_UNAVAILABLE, outcome.requiresUserAction)
            assertTrue(outcome.candidates.isEmpty())
            assertEquals(1, provider.calls)
        }
    }

    private fun extractor(provider: LlmInferenceProvider) = BagPhotoExtractor(
        appContext = null,
        llmProvider = provider,
        vocabularyProvider = {
            CoffeeFilterVocabulary(
                origins = listOf(CoffeeVocabularyEntry("Colombia")),
                varieties = listOf(CoffeeVocabularyEntry("Geisha", listOf("Gesha"))),
            )
        },
    )

    private fun candidate(field: String, value: String) = BagFieldCandidate(
        fieldName = field,
        value = value,
        sourceType = BagFieldSourceType.LLM,
        confidenceHint = BagFieldConfidence.HIGH,
    )

    private class UnavailableProvider(
        private val capability: RecognitionCapability,
        private val available: Boolean = true,
    ) : LlmInferenceProvider {
        var calls = 0
            private set

        override fun isAvailable(): Boolean = available
        override fun unavailableCapability(): RecognitionCapability = capability
        override fun supportsVision(): Boolean = true
        override fun supportsCombine(): Boolean = true
        override fun supportsRefine(): Boolean = true
        override suspend fun extractBagFields(request: LlmExtractionRequest): LlmExtractionResult = unavailable()
        override suspend fun extractBagFieldsWithVision(request: LlmExtractionRequest): LlmExtractionResult = unavailable()
        override suspend fun combineBagFields(request: LlmCombineRequest): LlmExtractionResult = unavailable()
        override suspend fun refineBagFields(request: LlmRefineRequest): LlmExtractionResult = unavailable()

        private fun unavailable(): LlmExtractionResult {
            calls += 1
            return LlmExtractionResult.Unavailable("Diagnostic detail", capability = capability)
        }
    }

    private companion object {
        val availabilityCases = listOf(
            RecognitionCapability.AUTHORIZATION_REQUIRED to LlmEnrichmentStatus.AUTHORIZATION_REQUIRED,
            RecognitionCapability.ASSET_SETUP_REQUIRED to LlmEnrichmentStatus.SETUP_REQUIRED,
            RecognitionCapability.TEMPORARILY_UNAVAILABLE to LlmEnrichmentStatus.UNAVAILABLE,
        )
    }
}
