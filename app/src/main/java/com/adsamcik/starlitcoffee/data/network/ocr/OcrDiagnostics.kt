package com.adsamcik.starlitcoffee.data.network.ocr

import android.graphics.Bitmap
import com.adsamcik.starlitcoffee.scan.observability.ScanOcrProvider
import com.adsamcik.starlitcoffee.scan.observability.ScanStep
import com.adsamcik.starlitcoffee.scan.observability.ScanStepOutcome
import com.adsamcik.starlitcoffee.scan.observability.ScanStepReason
import com.adsamcik.starlitcoffee.scan.observability.ScanStepResult
import com.adsamcik.starlitcoffee.scan.observability.observeScanStep

internal fun RecognizedText?.ocrStepResult(): ScanStepResult {
    val hasText = !this?.fullText.isNullOrBlank()
    return ScanStepResult(
        outcome = if (hasText) ScanStepOutcome.OK else ScanStepOutcome.EMPTY,
        blocks = this?.blocks?.size ?: 0,
        lines = this?.blocks?.sumOf { it.lines.size } ?: 0,
        chars = this?.fullText?.length ?: 0,
        reason = ScanStepReason.NO_TEXT.takeUnless { hasText },
    )
}

internal suspend fun OcrService.observeRecognition(bitmap: Bitmap, provider: ScanOcrProvider): RecognizedText? =
    observeScanStep(ScanStep.OCR_PROVIDER, provider = provider, describe = { reading: RecognizedText? -> reading.ocrStepResult() }) {
        recognize(bitmap)
    }
