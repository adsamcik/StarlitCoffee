package com.adsamcik.starlitcoffee.data.network.ocr

import android.graphics.Bitmap
import com.adsamcik.starlitcoffee.scan.observability.ScanOcrProvider
import com.adsamcik.starlitcoffee.scan.observability.ScanStep
import com.adsamcik.starlitcoffee.scan.observability.ScanStepOutcome
import com.adsamcik.starlitcoffee.scan.observability.ScanStepReason
import com.adsamcik.starlitcoffee.scan.observability.ScanStepResult
import com.adsamcik.starlitcoffee.scan.observability.observeScanStep
import kotlinx.coroutines.CancellationException

/** Uses [primary] when ready and falls back without exposing providers to UI. */
class FallbackOcrService(
    private val primary: OcrService,
    private val fallback: OcrService,
) : OcrService {
    override fun close() {
        primary.close()
        fallback.close()
    }

    override suspend fun isAvailable(): Boolean = safelyAvailable(primary) || safelyAvailable(fallback)

    override suspend fun recognize(bitmap: Bitmap): RecognizedText? = runWithFallback(
        primaryAvailable = {
            observeScanStep(ScanStep.OCR_PROVIDER_READY, provider = ScanOcrProvider.MINDLAYER, describe = { ready: Boolean ->
                if (ready) ScanStepResult(ScanStepOutcome.OK)
                else ScanStepResult(ScanStepOutcome.UNAVAILABLE, reason = ScanStepReason.CAPABILITY_UNAVAILABLE)
            }) { primary.isAvailable() }
        },
        primaryCall = { primary.observeRecognition(bitmap, ScanOcrProvider.MINDLAYER) },
        fallbackCall = { fallback.observeRecognition(bitmap, ScanOcrProvider.ML_KIT) },
    )

    private suspend fun safelyAvailable(service: OcrService): Boolean = try {
        service.isAvailable()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        false
    }
}

internal suspend fun <T> runWithFallback(
    primaryAvailable: suspend () -> Boolean,
    primaryCall: suspend () -> T?,
    fallbackCall: suspend () -> T?,
): T? {
    val primaryResult = try {
        if (primaryAvailable()) primaryCall() else null
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
    if (primaryResult != null) return primaryResult
    return try {
        fallbackCall()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}
