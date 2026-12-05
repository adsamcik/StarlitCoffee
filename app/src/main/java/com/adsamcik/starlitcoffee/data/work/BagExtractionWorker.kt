package com.adsamcik.starlitcoffee.data.work

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.StarlitCoffeeApp
import com.adsamcik.starlitcoffee.data.db.AppDatabase
import com.adsamcik.starlitcoffee.data.network.OpenFoodFactsClient
import com.adsamcik.starlitcoffee.data.network.SafeQrLinkMetadataExplorer
import com.adsamcik.starlitcoffee.data.network.llm.LlmResultCache
import com.adsamcik.starlitcoffee.data.network.llm.StubLlmInferenceProvider
import com.adsamcik.starlitcoffee.data.repository.CoffeeBagRepository
import com.adsamcik.starlitcoffee.notification.NotificationChannels
import com.adsamcik.starlitcoffee.notification.withStarlitSmallIcon
import com.adsamcik.starlitcoffee.scan.BagPhotoExtractor
import com.adsamcik.starlitcoffee.scan.ScanDeadline
import com.adsamcik.starlitcoffee.util.BagPhotoProcessingResult
import com.adsamcik.starlitcoffee.util.LlmEnrichmentStatus
import com.adsamcik.starlitcoffee.util.ScanProgress
import com.adsamcik.starlitcoffee.util.ScanStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import dev.tracebox.Tracebox
import dev.tracebox.api.LogTemplate

private object BagExtractionWorkerTraceboxTemplates {
    val BAG_EXTRACTION_WORKER_FAILED = LogTemplate.of("Bag extraction worker failed")
    val COULD_NOT_PERSIST_FAILED_BAG_EXTRACTION_RESULT = LogTemplate.of("Could not persist failed bag extraction result")
    val COULD_NOT_DELETE_TERMINAL_SCAN_CHECKPOINT = LogTemplate.of("Could not delete terminal scan checkpoint")
    val COULD_NOT_PROMOTE_BAG_EXTRACTION_TO_A = LogTemplate.of("Could not promote bag extraction to a foreground service; continuing as background work")
    val MISSING_NOTIFICATION_PERMISSION_FOR_SCAN_PROGRESS_UPDATE = LogTemplate.of("Missing notification permission for scan progress update")
    val FAILED_TO_UPDATE_SCAN_PROGRESS_NOTIFICATION = LogTemplate.of("Failed to update scan progress notification")
    val COULD_NOT_PERSIST_BAG_ANALYSIS_CHECKPOINT = LogTemplate.of("Could not persist bag analysis checkpoint")
    val BAG_ANALYSIS_PREVIEW_IS_TOO_LARGE_FOR = LogTemplate.of("Bag analysis preview is too large for WorkManager progress data")
    val COULD_NOT_PERSIST_COFFEE_DRAFT_PREVIEW = LogTemplate.of("Could not persist coffee draft preview")
}

class BagExtractionWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private var latestProgress: ScanProgress? = null
    private var latestPreviewJson: String? = null
    private var latestPartialResult: BagPhotoProcessingResult? = null
    private var activeSessionId: String? = null
    private var activeGenerationId: String? = null
    private var scanTelemetry: BagScanRunTelemetry? = null
    private val foregroundNotificationId = foregroundNotificationId(id)

    override suspend fun doWork(): Result {
        val workId = id.toString()
        activeSessionId = inputData.getString(KEY_SESSION_ID)?.takeIf(String::isNotBlank)
        activeGenerationId = inputData.getString(KEY_GENERATION_ID)?.takeIf(String::isNotBlank)
        if (!draftAcceptsResult()) return Result.success()
        val manifestPath = inputData.getString(KEY_INPUT_MANIFEST)
        val fallbackReviewContext =
            decodeBagReviewContext(inputData.getString(KEY_REVIEW_CONTEXT_JSON))
        // WorkManager may restart this worker after the result file is durable but
        // before its terminal state is committed. Replaying the immutable result
        // keeps that window idempotent; reconciliation owns manifest deletion.
        return replayStoredBagExtractionResultOrRun(
            storedResult = BagExtractionResultStore.read(applicationContext, workId),
            fallbackReviewContext = fallbackReviewContext,
            onReplay = { replay -> completeTerminalResult(workId, replay, replayed = true) },
            runExtraction = {
                runExtraction(
                    workId = workId,
                    manifestPath = manifestPath,
                    fallbackReviewContext = fallbackReviewContext,
                )
            },
        )
    }

    private suspend fun runExtraction(
        workId: String,
        manifestPath: String?,
        fallbackReviewContext: BagReviewContext?,
    ): Result {
        var photosCsv = ""
        var reviewContext = fallbackReviewContext
        return try {
            val input = BagExtractionInputStore.read(
                applicationContext,
                checkNotNull(manifestPath) { "Bag extraction input manifest is missing" },
            )
            photosCsv = input.photoUrisCsv
            activeSessionId = input.sessionId.takeIf(String::isNotBlank) ?: activeSessionId
            activeGenerationId = input.generationId.takeIf(String::isNotBlank) ?: activeGenerationId
            if (!draftAcceptsResult()) return Result.success()
            reviewContext = input.reviewContext ?: reviewContext
            val photoUris = photosCsv.split(",").map(String::trim).filter(String::isNotBlank)
            val runLlm = inputData.getBoolean(KEY_RUN_LLM, true)
            startScanTelemetry(workId, input, reviewContext, runLlm)
            if (photoUris.isEmpty()) {
                return completeEmptyExtraction(workId, photosCsv, reviewContext)
            }
            restoreCheckpointPreview(workId, photosCsv)

            // Real work ahead (OCR + on-device LLM passes, potentially minutes on
            // a slow device). Promote to a foreground service so the OS keeps this
            // process alive while the user is in another app — the LLM runs in the
            // Mindlayer process over a binder, and if our process is reclaimed the
            // binder drops and the whole pipeline restarts from scratch.
            enterForeground()

            val knownValues = decodeKnownFieldValues(input.knownValuesJson)
            val result = withContext(checkNotNull(scanTelemetry).identity) {
                buildExtractor().extract(
                    photoUris = photoUris,
                    knownFieldValues = knownValues,
                    runLlm = runLlm,
                    deadline = ScanDeadline.fromStartedAt(input.createdAtMillis),
                    onProgress = ::publishProgress,
                    onPartialResult = ::publishPreview,
                ).copy(capturedPhotoUris = photosCsv)
            }.let { retainBagExtractionPartial(it, latestPartialResult) }
            if (!draftAcceptsResult()) {
                scanTelemetry?.cancel()
                return Result.success()
            }
            persistDraftResult(result, workId, terminal = true)
            val storedResult = BagExtractionResultStore.writeIfAbsent(
                applicationContext,
                workId,
                successful = true,
                resultJson = result.encodeToStoredJson(),
                reviewContext = reviewContext,
            )
            completeTerminalResult(workId, storedResult.toTerminalReplay(reviewContext))
        } catch (error: CancellationException) {
            scanTelemetry?.cancel()
            throw error
        } catch (error: Exception) {
            Tracebox.log.error(error, BagExtractionWorkerTraceboxTemplates.BAG_EXTRACTION_WORKER_FAILED)
            val failureResult = bagExtractionFailureResult(
                latestPartialResult = latestPartialResult,
                checkpointJson = BagExtractionCheckpointStore.read(applicationContext, workId),
                capturedPhotoUris = photosCsv,
            )
            try {
                if (!draftAcceptsResult()) {
                    scanTelemetry?.cancel()
                    return Result.success()
                }
                persistDraftResult(failureResult, workId, terminal = true)
                val storedResult = BagExtractionResultStore.writeIfAbsent(
                    applicationContext,
                    workId,
                    successful = false,
                    resultJson = failureResult.encodeToStoredJson(),
                    reviewContext = reviewContext,
                )
                completeTerminalResult(workId, storedResult.toTerminalReplay(reviewContext))
            } catch (persistenceError: CancellationException) {
                scanTelemetry?.cancel()
                throw persistenceError
            } catch (persistenceError: Exception) {
                Tracebox.log.error(persistenceError, BagExtractionWorkerTraceboxTemplates.COULD_NOT_PERSIST_FAILED_BAG_EXTRACTION_RESULT)
                scanTelemetry?.finish(failureResult, successful = false)
                Result.retry()
            }
        }
    }

    private fun startScanTelemetry(
        workId: String,
        input: BagExtractionInput,
        reviewContext: BagReviewContext?,
        runLlm: Boolean,
    ) {
        scanTelemetry = BagScanRunTelemetry(
            identity = bagScanDiagnosticContext(
                activeSessionId, activeGenerationId, workId, input.photoUrisCsv, reviewContext,
            ),
            runAttempt = runAttemptCount,
            aiRequested = runLlm,
        ).also { it.start(System.currentTimeMillis() - input.createdAtMillis) }
    }

    private fun completeEmptyExtraction(
        workId: String,
        photosCsv: String,
        reviewContext: BagReviewContext?,
    ): Result {
        val emptyResult = BagPhotoProcessingResult(capturedPhotoUris = photosCsv)
        val storedResult = BagExtractionResultStore.writeIfAbsent(
            applicationContext,
            workId,
            successful = true,
            resultJson = emptyResult.encodeToStoredJson(),
            reviewContext = reviewContext,
        )
        return completeTerminalResult(
            workId = workId,
            replay = storedResult.toTerminalReplay(reviewContext),
        )
    }

    private fun completeTerminalResult(
        workId: String,
        replay: BagExtractionTerminalReplay,
        replayed: Boolean = false,
    ): Result {
        runCatching { BagExtractionCheckpointStore.delete(applicationContext, workId) }
            .onFailure { error -> Tracebox.log.error(
                error,
                BagExtractionWorkerTraceboxTemplates.COULD_NOT_DELETE_TERMINAL_SCAN_CHECKPOINT,
            ) }
        if (draftAcceptsResult()) {
            val result = replay.result ?: BagPhotoProcessingResult()
            val telemetry = scanTelemetry ?: BagScanRunTelemetry(
                identity = bagScanDiagnosticContext(
                    activeSessionId, activeGenerationId, workId,
                    result.capturedPhotoUris, decodeBagReviewContext(replay.outputData.getString(KEY_REVIEW_CONTEXT_JSON)),
                ),
                runAttempt = runAttemptCount,
            )
            telemetry.finish(result, replay.successful, replayed)
            BagExtractionScheduler.enqueueCompletionNotification(
                applicationContext,
                workId,
                waitForTerminal = true,
            )
        } else {
            scanTelemetry?.cancel()
        }
        return if (replay.successful) {
            Result.success(replay.outputData)
        } else {
            Result.failure(replay.outputData)
        }
    }

    /**
     * Promote the worker to a foreground service for the duration of the
     * pipeline. Best-effort: if the platform refuses the promotion (e.g. a
     * background-start restriction on a corner-case launch path) we log it and
     * keep running as ordinary background work rather than failing the scan —
     * producing the result reliably matters more than the service guarantee.
     */
    private suspend fun enterForeground() {
        try {
            setForeground(getForegroundInfo())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Tracebox.log.error(
                error,
                BagExtractionWorkerTraceboxTemplates.COULD_NOT_PROMOTE_BAG_EXTRACTION_TO_A,
            )
        }
    }

    /**
     * Mirror a pipeline [progress] snapshot to both observers: WorkManager's
     * progress data (read by the in-app analyzing screen via WorkInfo) and the
     * ongoing foreground-service notification. The worker runs as a foreground
     * service for the whole pipeline, so this low-priority notification is
     * visible throughout (not only once backgrounded); re-posting under the same
     * id updates the stage label and progress bar in place.
     */
    private fun publishProgress(progress: ScanProgress) {
        if (draftAcceptsResult()) scanTelemetry?.progress(progress)
        latestProgress = progress
        publishWorkProgress(progress)
        try {
            NotificationManagerCompat.from(applicationContext)
                .notify(foregroundNotificationId, buildProgressNotification(progress))
        } catch (security: SecurityException) {
            Tracebox.log.error(security, BagExtractionWorkerTraceboxTemplates.MISSING_NOTIFICATION_PERMISSION_FOR_SCAN_PROGRESS_UPDATE)
        } catch (error: Exception) {
            Tracebox.log.error(error, BagExtractionWorkerTraceboxTemplates.FAILED_TO_UPDATE_SCAN_PROGRESS_NOTIFICATION)
        }
    }

    private fun publishPreview(result: BagPhotoProcessingResult) {
        if (!draftAcceptsResult()) return
        val preview = retainBagExtractionPreview(result, latestPartialResult)
        if (preview.hasDeterministicScanData()) latestPartialResult = preview
        persistDraftResult(preview, id.toString(), terminal = false)
        scanTelemetry?.partial(preview)
        if (preview.hasDeterministicScanData()) {
            runCatching {
                BagExtractionCheckpointStore.write(
                    applicationContext,
                    id.toString(),
                    preview.encodeToStoredJson(),
                )
            }.onFailure { error ->
                Tracebox.log.error(error, BagExtractionWorkerTraceboxTemplates.COULD_NOT_PERSIST_BAG_ANALYSIS_CHECKPOINT)
            }
        }
        latestPreviewJson = preview.encodeForProgressJson()
        if (latestPreviewJson == null) {
            Tracebox.log.warn(BagExtractionWorkerTraceboxTemplates.BAG_ANALYSIS_PREVIEW_IS_TOO_LARGE_FOR)
        }
        latestProgress?.let(::publishWorkProgress)
    }

    private fun restoreCheckpointPreview(workId: String, photosCsv: String) {
        latestPartialResult = BagExtractionCheckpointStore.read(applicationContext, workId)
            ?.let { runCatching { decodeBagExtractionResult(it) }.getOrNull() }
            ?.takeIf { it.hasDeterministicScanData() }
        publishPreview(latestPartialResult ?: BagPhotoProcessingResult(capturedPhotoUris = photosCsv))
    }

    private fun draftAcceptsResult(): Boolean {
        val sessionId = activeSessionId ?: return true
        val generationId = activeGenerationId ?: return true
        val draft = BagDraftStore.read(applicationContext, sessionId) ?: return true
        return draft.isActive && (draft.generationId == null || draft.generationId == generationId)
    }

    private fun persistDraftResult(
        result: BagPhotoProcessingResult,
        workId: String,
        terminal: Boolean,
    ) {
        val sessionId = activeSessionId ?: return
        val generationId = activeGenerationId ?: return
        runCatching {
            BagDraftStore.applyResult(
                context = applicationContext,
                sessionId = sessionId,
                generationId = generationId,
                workId = workId,
                result = result,
                terminal = terminal,
            )
        }.onFailure { error ->
            Tracebox.log.error(error, BagExtractionWorkerTraceboxTemplates.COULD_NOT_PERSIST_COFFEE_DRAFT_PREVIEW)
        }
    }

    private fun publishWorkProgress(progress: ScanProgress) {
        val data = latestPreviewJson?.let { previewJson ->
            workDataOf(
                KEY_PROGRESS_STAGE to progress.stage.name,
                KEY_PROGRESS_INDEX to progress.stepIndex,
                KEY_PROGRESS_COUNT to progress.stepCount,
                KEY_PROGRESS_PREVIEW_JSON to previewJson,
            )
        } ?: workDataOf(
            KEY_PROGRESS_STAGE to progress.stage.name,
            KEY_PROGRESS_INDEX to progress.stepIndex,
            KEY_PROGRESS_COUNT to progress.stepCount,
        )
        setProgressAsync(data)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        NotificationChannels.ensureBagScanProgressChannel(applicationContext)
        return buildForegroundInfo(buildProgressNotification(progress = null))
    }

    /**
     * Wrap the progress [notification] in a [ForegroundInfo]. On API 29+ the
     * service is tagged `dataSync` (local on-device processing of user data);
     * Android 14+ rejects a typeless foreground service, and the matching
     * `FOREGROUND_SERVICE_DATA_SYNC` permission plus the `SystemForegroundService`
     * type merge are declared in the manifest. `shortService` is deliberately not
     * used — its hard ~3-minute cap conflicts with the long, device-dependent LLM
     * inference budget.
     */
    private fun buildForegroundInfo(notification: Notification): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                foregroundNotificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(foregroundNotificationId, notification)
        }

    private fun buildProgressNotification(progress: ScanProgress?): Notification {
        NotificationChannels.ensureBagScanProgressChannel(applicationContext)
        val builder = NotificationCompat.Builder(
            applicationContext,
            NotificationChannels.BAG_SCAN_PROGRESS_ID,
        )
            .withStarlitSmallIcon()
            .setContentTitle(applicationContext.getString(R.string.notif_scan_progress_title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (progress == null || progress.stepCount <= 0) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setContentText(applicationContext.getString(progress.stage.notificationLabelRes()))
            builder.setProgress(progress.stepCount, progress.stepIndex, false)
        }
        return builder.build()
    }

    private fun buildExtractor(): BagPhotoExtractor {
        val db = AppDatabase.getInstance(applicationContext)
        val app = applicationContext as? StarlitCoffeeApp
        return BagPhotoExtractor(
            appContext = applicationContext,
            coffeeBagRepository = CoffeeBagRepository(
                db.coffeeBagDao(), db.coffeeIdentityDao(), com.adsamcik.starlitcoffee.data.repository.TransactionRunner.room(db),
                tastingDao = db.coffeeTastingDao(),
            ),
            qrLinkMetadataExplorer = SafeQrLinkMetadataExplorer(),
            llmProvider = app?.llmProvider ?: StubLlmInferenceProvider(),
            ocrService = app?.ocrService,
            userBarcodeStemDao = db.userBarcodeStemDao(),
            openFoodFactsLookup = { OpenFoodFactsClient.lookupBarcode(it) },
            llmCache = LlmResultCache(),
        )
    }

    companion object {
        const val KEY_INPUT_MANIFEST = "input_manifest"
        const val KEY_SESSION_ID = "session_id"
        const val KEY_GENERATION_ID = "generation_id"
        const val KEY_RUN_LLM = "run_llm"
        const val KEY_RESULT_JSON = "result_json"
        const val KEY_RESULT_STORED = "result_stored"
        const val KEY_REVIEW_CONTEXT_JSON = "review_context_json"
        const val KEY_NOTIFY_ON_COMPLETE = "notify_on_complete"
        const val KEY_PROGRESS_STAGE = "progress_stage"
        const val KEY_PROGRESS_INDEX = "progress_index"
        const val KEY_PROGRESS_COUNT = "progress_count"
        const val KEY_PROGRESS_PREVIEW_JSON = "progress_preview_json"
        private const val FOREGROUND_NOTIFICATION_ID_NAMESPACE = 0x20000000
        private const val FOREGROUND_NOTIFICATION_ID_MASK = 0x1FFFFFFF

        internal fun shouldNotifyOnCompletion(inputData: androidx.work.Data): Boolean =
            inputData.getBoolean(KEY_NOTIFY_ON_COMPLETE, false)

        internal fun foregroundNotificationId(workId: java.util.UUID): Int =
            (workId.hashCode() and FOREGROUND_NOTIFICATION_ID_MASK) or FOREGROUND_NOTIFICATION_ID_NAMESPACE
    }
}

/** A failed later stage must not replace already recognized fields with an empty result. */
internal fun bagExtractionFailureResult(
    latestPartialResult: BagPhotoProcessingResult?,
    checkpointJson: String?,
    capturedPhotoUris: String,
): BagPhotoProcessingResult {
    val partial = latestPartialResult?.takeIf { it.hasDeterministicScanData() }
        ?: checkpointJson?.let { runCatching { decodeBagExtractionResult(it) }.getOrNull() }
        ?: BagPhotoProcessingResult()
    return partial.copy(
        capturedPhotoUris = capturedPhotoUris.takeIf(String::isNotBlank) ?: partial.capturedPhotoUris,
        llmStatus = com.adsamcik.starlitcoffee.util.LlmEnrichmentStatus.UNAVAILABLE,
    )
}

/** An interrupted restart can finish before producing a new partial; retain only this work's data. */
internal fun retainBagExtractionPartial(
    terminalResult: BagPhotoProcessingResult,
    latestPartialResult: BagPhotoProcessingResult?,
): BagPhotoProcessingResult {
    return when (terminalResult.llmStatus) {
        LlmEnrichmentStatus.FAILED,
        LlmEnrichmentStatus.UNAVAILABLE,
        LlmEnrichmentStatus.AUTHORIZATION_REQUIRED,
        LlmEnrichmentStatus.SETUP_REQUIRED,
        LlmEnrichmentStatus.TIMED_OUT -> retainBagExtractionPreview(terminalResult, latestPartialResult)
        LlmEnrichmentStatus.SUCCEEDED,
        LlmEnrichmentStatus.NOT_RUN -> terminalResult
    }
}

/** Early OCR metadata from the same immutable work must not erase recovered field evidence. */
internal fun retainBagExtractionPreview(
    incoming: BagPhotoProcessingResult,
    latestPartialResult: BagPhotoProcessingResult?,
): BagPhotoProcessingResult {
    if (incoming.fieldEvidence.isNotEmpty() || latestPartialResult == null) return incoming
    return latestPartialResult.copy(
        capturedPhotoUris = incoming.capturedPhotoUris ?: latestPartialResult.capturedPhotoUris,
        llmStatus = incoming.llmStatus,
        photoAnalyses = incoming.photoAnalyses.ifEmpty { latestPartialResult.photoAnalyses },
        detectedBarcode = incoming.detectedBarcode ?: latestPartialResult.detectedBarcode,
        detectedQrUrl = incoming.detectedQrUrl ?: latestPartialResult.detectedQrUrl,
        offLookupName = incoming.offLookupName ?: latestPartialResult.offLookupName,
        offLookupRoaster = incoming.offLookupRoaster ?: latestPartialResult.offLookupRoaster,
        thumbnailFocus = incoming.thumbnailFocus ?: latestPartialResult.thumbnailFocus,
        reviewHints = incoming.reviewHints,
    )
}

internal fun bagExtractionTerminalOutput(reviewContext: BagReviewContext?): androidx.work.Data =
    androidx.work.Data.Builder()
        .putBoolean(BagExtractionWorker.KEY_RESULT_STORED, true)
        .also { builder ->
            encodeBagReviewContext(reviewContext)?.let { encoded ->
                builder.putString(BagExtractionWorker.KEY_REVIEW_CONTEXT_JSON, encoded)
            }
        }
        .build()

internal data class BagExtractionTerminalReplay(
    val successful: Boolean,
    val outputData: androidx.work.Data,
    val result: BagPhotoProcessingResult? = null,
)

internal fun StoredBagExtractionResult.toTerminalReplay(
    fallbackReviewContext: BagReviewContext?,
): BagExtractionTerminalReplay = BagExtractionTerminalReplay(
    successful = successful,
    outputData = bagExtractionTerminalOutput(reviewContext ?: fallbackReviewContext),
    result = runCatching { decodeBagExtractionResult(resultJson) }.getOrNull(),
)

internal inline fun <T> replayStoredBagExtractionResultOrRun(
    storedResult: StoredBagExtractionResult?,
    fallbackReviewContext: BagReviewContext?,
    onReplay: (BagExtractionTerminalReplay) -> T,
    runExtraction: () -> T,
): T = storedResult
    ?.toTerminalReplay(fallbackReviewContext)
    ?.let(onReplay)
    ?: runExtraction()

/**
 * Notification body label for a pipeline stage. Kept here (worker layer) so the
 * [ScanStage] enum stays UI-resource free; the in-app analyzing screen has its
 * own richer mapping.
 */
private fun ScanStage.notificationLabelRes(): Int = when (this) {
    ScanStage.OCR -> R.string.scan_stage_ocr
    ScanStage.BARCODE_LOOKUP -> R.string.scan_stage_barcode
    ScanStage.LLM_EXTRACT -> R.string.scan_stage_llm
    ScanStage.LABEL_CROP -> R.string.scan_stage_crop
    ScanStage.VISION -> R.string.scan_stage_vision
    ScanStage.COMBINING -> R.string.scan_stage_combine
    ScanStage.FINALIZING -> R.string.scan_stage_finalizing
}
