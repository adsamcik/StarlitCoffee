package com.adsamcik.starlitcoffee.scan.observability

import com.adsamcik.starlitcoffee.domain.scandiagnostics.LlmPassDiagnostic
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanDiagnosticContext
import com.adsamcik.starlitcoffee.domain.scandiagnostics.ScanInferenceMilestone
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanStageCaptureTest {
    @Test
    fun `typed capture persists through missing durable history and keeps scan identity`() = runTest {
        val context = ScanDiagnosticContext(sessionKey = 11, generationKey = 12, workKey = 13)
        val otherContext = ScanDiagnosticContext(sessionKey = 21, generationKey = 22, workKey = 23)
        ScanStageCapture.open(11).use { capture ->
            withContext(otherContext) { observeScanStep(ScanStep.MODEL_VISION) {} }
            withContext(context) {
                val recorder = TraceboxLlmDiagnosticsRecorder()
                val observe = recorder.inferenceMilestoneObserver(LlmPassDiagnostic.Pass.TRANSLATE, context)
                observe(ScanInferenceMilestone.SUBMITTED)
                recorder.record(LlmPassDiagnostic(
                    timestampMs = 0, pass = LlmPassDiagnostic.Pass.TRANSLATE, status = LlmPassDiagnostic.Status.TIMEOUT,
                    elapsedMs = 15_002, maxTokens = 4096, promptCharLen = 800, outputCharLen = 0,
                    sessionKey = 11, generationKey = 12, workKey = 13,
                ))
                observeScanStep(ScanStep.MODEL_VISION, budgetMs = 30_000) {}
            }
            val snapshot = capture.snapshot()
            assertEquals(0, snapshot.dropped)
            assertEquals(listOf("SUBMITTED", "TRANSLATE", "MODEL_VISION"), snapshot.events.map { it.name })
            assertTrue(snapshot.events.all { it.session == 11L && it.generation == 12L && it.work == 13L })
            assertEquals(15_002L, snapshot.events[1].ms)
            assertEquals(800, snapshot.events[1].promptChars)
            assertEquals(30_000L, snapshot.events[2].budgetMs)
            assertTrue(snapshot.events.zipWithNext().all { (first, second) -> first.atMs <= second.atMs })
        }
    }

    @Test
    fun `bounded capture counts excess and detaches on close`() {
        val context = ScanDiagnosticContext(sessionKey = 31)
        val event = ScanStepDiagnostic(context, ScanStep.OCR_PASS, ScanStepResult(ScanStepOutcome.OK), 1, null, null, null)
        ScanStageCapture.open(31).use { capture ->
            repeat(520) { ScanStageCapture.record(event) }
            assertEquals(512, capture.snapshot().events.size)
            assertEquals(8, capture.snapshot().dropped)
        }
        ScanStageCapture.record(event)
        ScanStageCapture.open(31).use { capture ->
            assertTrue(capture.snapshot().events.isEmpty())
        }
    }

    @Test
    fun `snapshot marks acquired requests whose cleanup has not finished`() {
        ScanStageCapture.open(41).use { capture ->
            val observe = TraceboxLlmDiagnosticsRecorder().inferenceMilestoneObserver(
                LlmPassDiagnostic.Pass.VISION, ScanDiagnosticContext(sessionKey = 41),
            )
            observe(ScanInferenceMilestone.SUBMITTED)
            assertTrue(capture.snapshot().pendingRequests.isEmpty())
            observe(ScanInferenceMilestone.SLOT_ACQUIRED)
            val request = capture.snapshot().events.last().request
            assertEquals(listOf(request), capture.snapshot().pendingRequests)
            observe(ScanInferenceMilestone.CALLER_CANCELLED)
            assertEquals(listOf(request), capture.snapshot().pendingRequests)
            observe(ScanInferenceMilestone.TEARDOWN_FINISHED)
            assertTrue(capture.snapshot().pendingRequests.isEmpty())
        }
    }
}
