package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionRequest
import com.adsamcik.starlitcoffee.data.network.llm.LlmExtractionResult
import com.adsamcik.starlitcoffee.data.network.llm.LlmInferenceProvider
import com.adsamcik.starlitcoffee.data.network.llm.MindlayerLlmCallGate
import com.adsamcik.starlitcoffee.util.BagFieldCandidate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the silent auto-recovery for transient bag-photo LLM failures: a
 * retryable failure is retried (up to the attempt cap) before the user ever sees
 * a result, a non-retryable failure is not, and a recovered run reports success.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BagPhotoExtractorRetryTest {

    private class SequencedProvider(
        private val results: List<LlmExtractionResult>,
    ) : LlmInferenceProvider {
        var calls = 0
            private set

        override suspend fun extractBagFields(request: LlmExtractionRequest): LlmExtractionResult {
            val result = results[minOf(calls, results.size - 1)]
            calls++
            return result
        }

        override fun isAvailable() = true
    }

    private fun extractor(provider: LlmInferenceProvider) =
        BagPhotoExtractor(appContext = null, llmProvider = provider)

    private fun request() = LlmExtractionRequest(
        imageBytes = ByteArray(0),
        existingFields = emptyMap(),
        fieldsNeeded = setOf("name"),
        rawOcrText = "Some OCR text",
    )

    private fun failure(retryable: Boolean) = LlmExtractionResult.Failed("boom", retryable = retryable)

    private fun success() = LlmExtractionResult.Success(fieldCandidates = emptyList<BagFieldCandidate>())

    @Test
    fun `retryable failure then success recovers silently`() = runTest {
        val provider = SequencedProvider(listOf(failure(retryable = true), success()))

        val result = extractor(provider).runLlmExtractionWithRetry(request())

        assertTrue(result is LlmExtractionResult.Success)
        assertEquals(2, provider.calls)
    }

    @Test
    fun `gives up after the attempt cap when every retry fails`() = runTest {
        val provider = SequencedProvider(listOf(failure(retryable = true)))

        val result = extractor(provider).runLlmExtractionWithRetry(request())

        assertTrue(result is LlmExtractionResult.Failed)
        assertEquals(3, provider.calls)
    }

    @Test
    fun `non-retryable failure is not retried`() = runTest {
        val provider = SequencedProvider(listOf(failure(retryable = false), success()))

        val result = extractor(provider).runLlmExtractionWithRetry(request())

        assertTrue(result is LlmExtractionResult.Failed)
        assertEquals(1, provider.calls)
    }

    @Test
    fun `stalled inference is canceled and another attempt starts with scan time remaining`() = runTest {
        var attempts = 0
        val provider = object : LlmInferenceProvider {
            override fun isAvailable() = true
            override suspend fun extractBagFields(request: LlmExtractionRequest): LlmExtractionResult {
                attempts++
                if (attempts == 1) awaitCancellation()
                return success()
            }
        }
        val deadline = ScanDeadline.startingNow(nowEpochMs = { 1 + testScheduler.currentTime })

        assertTrue(deadline.runEnrichment { extractor(provider).runLlmExtractionWithRetry(request()) } is LlmExtractionResult.Success)
        assertEquals(2, attempts)
        assertEquals(60_600L, testScheduler.currentTime)
    }

    @Test
    fun `waiting for an occupied inference slot consumes the attempt budget`() = runTest {
        launch { MindlayerLlmCallGate.withPermit { delay(60_300) } }
        runCurrent()
        val provider = SequencedProvider(listOf(success()))

        val result = extractor(provider).runLlmExtractionWithRetry(request())

        assertTrue(result is LlmExtractionResult.Success)
        assertEquals(1, provider.calls)
        assertEquals(60_600L, testScheduler.currentTime)
    }
}
