package com.adsamcik.starlitcoffee.data.network.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import com.adsamcik.mindlayer.ServiceCapabilities
import com.adsamcik.mindlayer.ModelReadinessItem
import com.adsamcik.mindlayer.sdk.Mindlayer
import com.adsamcik.mindlayer.sdk.OcrProfile
import com.adsamcik.mindlayer.sdk.OcrResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import kotlin.time.Duration.Companion.seconds
import dev.tracebox.Tracebox
import com.adsamcik.starlitcoffee.scan.observability.ScanOcrProvider
import com.adsamcik.starlitcoffee.scan.observability.ScanStep
import com.adsamcik.starlitcoffee.scan.observability.ScanStepOutcome
import com.adsamcik.starlitcoffee.scan.observability.ScanStepResult
import com.adsamcik.starlitcoffee.scan.observability.observeScanStep
import dev.tracebox.api.LogTemplate
import dev.tracebox.api.argument

private object MindlayerOcrServiceTraceboxTemplates {
    val OCR_CAPABILITY_NOT_ADVERTISED_BY_MINDLAYER_SERVICE = LogTemplate.of("OCR capability not advertised by Mindlayer service")
    val PNG_ENCODE_RETURNED_NULL_SKIPPING_OCR = LogTemplate.of("PNG encode returned null — skipping OCR")
    val OCR_CALL_FAILED = LogTemplate.of("OCR call failed: {}")
    val CAPABILITY_CHECK_FAILED = LogTemplate.of("Capability check failed: {}")
}

class MindlayerModelSetupRequiredException(
    val family: String,
) : Exception("Mindlayer model setup is required for $family")

/**
 * OCR service that uses Mindlayer's PaddleOCR-backed one-shot image API
 * ([Mindlayer.ocr]) for single-image recognition.
 *
 * Each call PNG-encodes the bitmap, runs a single [Mindlayer.ocr] pass with the
 * `GeneralDocument` profile and bounding boxes enabled, awaits the
 * [OcrResult], and assembles a [RecognizedText] in image pixel coordinates.
 *
 * # Why one-shot per call (and not a long-lived session)
 *
 * Starlit Coffee scans coffee bags from the gallery and the live camera. The
 * gallery path is one image at a time. The live camera could in principle
 * stream into a long-lived multi-frame session, but the current
 * `LiveScanAnalyzer` architecture treats each frame independently for ML Kit
 * text-block counts. Migrating it to a continuous session is a larger refactor;
 * for now we use the one-shot API, which is API-compatible with the ML Kit
 * one-shot pattern.
 *
 * # Coordinate space
 *
 * The v1 SDK returns [OcrLine.boundingBox] already de-normalized to
 * `[left, top, right, bottom]` source-image pixels, so no normalization math is
 * needed here. The boxes are axis-aligned: per-line rotation (which the legacy
 * normalized-quad API carried) is not available, so [cornerPoints] are the four
 * corners of the axis-aligned rectangle and `ImagePreprocessor.computeAlignment`
 * sees a horizontal line angle.
 *
 * # Capability degradation
 *
 * If the connected Mindlayer service does not advertise
 * [ServiceCapabilities.FEATURE_OCR_IMAGE_ONESHOT] (older service, OCR feature
 * flag off, asset pack still extracting), [recognize] logs a warning and
 * returns `null`. The bag-photo path then tries the bundled recognizer before
 * continuing to LLM enrichment. OCR's own time limit also returns `null`,
 * while caller cancellation and the overall scan deadline still propagate.
 */
class MindlayerOcrService(
    private val mindlayer: Mindlayer,
) : OcrService {

    /**
     * Convenience for tests / manual wiring — resolves the process-shared
     * Mindlayer client ([Mindlayer.shared]) so OCR shares one binding and a
     * single consent/resume flow with the LLM provider (PR #172).
     */
    constructor(context: Context) : this(Mindlayer.shared(context.applicationContext))

    /**
     * Only the *positive* outcome is cached — once the service has advertised
     * [ServiceCapabilities.FEATURE_OCR_IMAGE_ONESHOT] it won't stop supporting
     * it, so further checks can short-circuit. A negative result must NOT be
     * cached: OCR engine warm-up (PaddleOCR model load, GPU->CPU fallback,
     * etc.) can take a few seconds after the client binds, so the very first
     * check can easily race a still-initializing engine. Mindlayer's own SDK
     * hit and fixed the identical bug at its layer (`MindlayerImpl.Bug #6` —
     * a lifetime-of-instance capability cache that pinned an early `false`
     * forever); permanently caching the negative result here would silently
     * reintroduce that same bug one layer up, disabling OCR for the rest of
     * the process even after the service becomes ready.
     */
    @Volatile
    private var capabilityAvailable: Boolean = false

    /**
     * No-op: the Mindlayer client is process-shared ([Mindlayer.shared]); it is
     * torn down once at app shutdown via [Mindlayer.disconnectShared].
     */
    override fun close() {
        // Intentionally empty; shared client lifecycle is owned by the app.
    }

    /** Cheap check used by callers that want to short-circuit empty bitmaps. */
    override suspend fun isAvailable(): Boolean = ensureCapability(throwOnSetupRequired = false)

    /**
     * Recognise text in [bitmap]. Returns `null` if OCR is unavailable or the
     * call failed or timed out before producing a result. Logs detail; model
     * setup requirements and caller cancellation still propagate.
     */
    override suspend fun recognize(bitmap: Bitmap): RecognizedText? {
        if (!ensureCapability(throwOnSetupRequired = true)) {
            Tracebox.log.warn(MindlayerOcrServiceTraceboxTemplates.OCR_CAPABILITY_NOT_ADVERTISED_BY_MINDLAYER_SERVICE)
            return null
        }

        val pngBytes = withContext(Dispatchers.Default) { encodePng(bitmap) } ?: run {
            Tracebox.log.warn(MindlayerOcrServiceTraceboxTemplates.PNG_ENCODE_RETURNED_NULL_SKIPPING_OCR)
            return null
        }

        return recognizePng(pngBytes)
    }

    /** The one-shot call boundary, separate from Android bitmap encoding. */
    internal suspend fun recognizePng(pngBytes: ByteArray): RecognizedText? = runCatching {
        // Only this scope's timeout becomes null. Caller cancellation and
        // independently nested timeouts must continue through the fallback chain.
        val recognized = observeScanStep(
            ScanStep.OCR_ENGINE,
            provider = ScanOcrProvider.MINDLAYER,
            describe = { result: RecognizedText? -> result?.ocrStepResult() ?: ScanStepResult(ScanStepOutcome.TIMED_OUT) },
        ) {
            withTimeoutOrNull(SESSION_TIMEOUT_MS) {
                val result = mindlayer.ocr {
                    image(pngBytes, "image/png")
                    profile(OcrProfile.GeneralDocument)
                    emitBoundingBoxes()
                }.awaitResult()
                buildRecognizedText(result)
            }
        }
        currentCoroutineContext().ensureActive()
        if (recognized == null) {
            Tracebox.log.warn(LogTemplate.of("Mindlayer OCR call reached its time limit"))
        }
        // A successful SDK call can still find no text. Treat that as no reading
        // so the bundled recognizer can try the same image.
        recognized?.takeIf { it.fullText.isNotBlank() }
    }.onFailure { error ->
        if (error is CancellationException) throw error
        currentCoroutineContext().ensureActive()
        Tracebox.log.error(error, MindlayerOcrServiceTraceboxTemplates.OCR_CALL_FAILED, argument(error.message))
    }.getOrNull()

    private suspend fun ensureCapability(throwOnSetupRequired: Boolean): Boolean {
        if (capabilityAvailable) return true
        return try {
            val caps = mindlayer.awaitConnected(CONNECTION_TIMEOUT)
            val supported = caps.supports(ServiceCapabilities.FEATURE_OCR_IMAGE_ONESHOT)
            if (supported) capabilityAvailable = true
            if (!supported && throwOnSetupRequired) {
                throwIfOcrModelSetupRequired()
            }
            supported
        } catch (_: TimeoutCancellationException) {
            // awaitConnected owns its bounded SDK wait. An inactive caller
            // still throws here, preserving user cancellation and ScanDeadline.
            currentCoroutineContext().ensureActive()
            Tracebox.log.warn(LogTemplate.of("Mindlayer OCR connection check reached its time limit"))
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: MindlayerModelSetupRequiredException) {
            throw e
        } catch (e: Exception) {
            // The SDK can translate a caller timeout into CONNECT_TIMEOUT.
            currentCoroutineContext().ensureActive()
            Tracebox.log.error(e, MindlayerOcrServiceTraceboxTemplates.CAPABILITY_CHECK_FAILED, argument(e.message))
            false
        }
    }

    private suspend fun throwIfOcrModelSetupRequired() {
        val readiness = mindlayer.getModelReadiness()
            .item(ModelReadinessItem.FAMILY_OCR)
        if (readiness?.state == ModelReadinessItem.STATE_SETUP_REQUIRED) {
            throw MindlayerModelSetupRequiredException(ModelReadinessItem.FAMILY_OCR)
        }
    }

    companion object {
        /** Overall budget for a single one-shot OCR call. */
        internal const val SESSION_TIMEOUT_MS: Long = 60_000L

        private val CONNECTION_TIMEOUT = 5.seconds

        /** PNG quality — PNG is lossless so this is effectively the compression level. */
        private const val PNG_QUALITY: Int = 100

        internal fun encodePng(bitmap: Bitmap): ByteArray? {
            return try {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)
                out.toByteArray()
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Build a [RecognizedText] from a one-shot [OcrResult]. One
         * [RecognizedTextBlock] is emitted per recognised line so the existing
         * field-extraction pipeline (which iterates blocks) keeps working.
         */
        internal fun buildRecognizedText(result: OcrResult): RecognizedText {
            val blocks = result.lines.map { line ->
                val rect = line.boundingBox?.let { rectFromBox(it) }
                val corners = rect?.let { cornerPointsFromRect(it) }
                val recognizedLine = RecognizedTextLine(
                    text = line.text,
                    boundingBox = rect,
                    cornerPoints = corners,
                )
                RecognizedTextBlock(
                    text = line.text,
                    boundingBox = rect,
                    lines = listOf(recognizedLine),
                )
            }
            val fullText = result.lines.joinToString("\n") { it.text }.trim()
            return RecognizedText(fullText = fullText, blocks = blocks)
        }

        /**
         * Convert a `[left, top, right, bottom]` pixel box into a [Rect].
         * Returns `null` for malformed or degenerate boxes.
         */
        internal fun rectFromBox(box: List<Int>): Rect? {
            if (box.size != BOX_COMPONENT_COUNT) return null
            val left = box[0]
            val top = box[1]
            val right = box[2]
            val bottom = box[3]
            if (left >= right || top >= bottom) return null
            return Rect(left, top, right, bottom)
        }

        /** Four corner points clockwise from top-left for an axis-aligned [rect]. */
        internal fun cornerPointsFromRect(rect: Rect): Array<Point> = arrayOf(
            Point(rect.left, rect.top),
            Point(rect.right, rect.top),
            Point(rect.right, rect.bottom),
            Point(rect.left, rect.bottom),
        )

        private const val BOX_COMPONENT_COUNT: Int = 4
    }
}
