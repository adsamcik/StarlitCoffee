package com.adsamcik.starlitcoffee.scan.observability

import android.content.Context
import com.adsamcik.mindlayer.sdk.InferenceBackend
import com.adsamcik.mindlayer.sdk.InferenceEvent
import com.adsamcik.mindlayer.sdk.Mindlayer
import com.adsamcik.mindlayer.sdk.MindlayerException
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.network.llm.mindlayerInferenceGate
import com.adsamcik.starlitcoffee.util.MindlayerAvailability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

data class ConnectionTestResult(
    val status: ConnectionStatus,
    val engineInfo: EngineInfoSnapshot?,
    val testResult: TestResult?,
    val errorMessage: String?,
)

enum class ConnectionStatus { DISCONNECTED, CONNECTING, INITIALIZING, CONNECTED, ERROR }

data class EngineInfoSnapshot(
    val modelId: String,
    val modelSizeBytes: Long,
    val backend: String,
    val maxTokens: Int,
    val initTimeSeconds: Float,
    val prefillToksPerSec: Float,
    val decodeToksPerSec: Float,
)

data class TestResult(
    val prompt: String,
    val response: String,
    val latencyMs: Long,
    val tokenCount: Int,
)

private const val ENGINE_INITIALIZING_CODE_NAME = "ENGINE_INITIALIZING"
private const val ENGINE_INITIALIZING_WIRE = "engine_initializing"

/**
 * True when [throwable] is the Mindlayer service's retryable
 * `ENGINE_INITIALIZING` signal — the on-device engine is still warming up (a
 * one-time 5–10 s cost), not a terminal failure. The service explicitly marks
 * this code retryable, so the diagnostic must surface it as a transient
 * "initializing" state rather than a red error. Detected by the typed
 * [MindlayerException] code name, with the wire message as a fallback for
 * paths that surface the signal as a plain throwable.
 */
internal fun isEngineInitializing(throwable: Throwable): Boolean {
    if (throwable.message?.contains(ENGINE_INITIALIZING_WIRE, ignoreCase = true) == true) {
        return true
    }
    return (throwable as? MindlayerException)?.codeName == ENGINE_INITIALIZING_CODE_NAME
}

/**
 * Map a caught throwable to a result: the retryable engine-initializing signal
 * becomes [ConnectionStatus.INITIALIZING] with no error banner; anything else
 * is a genuine [ConnectionStatus.ERROR] with the message surfaced.
 */
internal fun errorResultFor(throwable: Throwable): ConnectionTestResult =
    if (isEngineInitializing(throwable)) {
        ConnectionTestResult(
            status = ConnectionStatus.INITIALIZING,
            engineInfo = null,
            testResult = null,
            errorMessage = null,
        )
    } else {
        ConnectionTestResult(
            status = ConnectionStatus.ERROR,
            engineInfo = null,
            testResult = null,
            errorMessage = throwable.message ?: "Unknown error",
        )
    }

/**
 * Debug/settings-screen diagnostic only.
 *
 * Production LLM paths must use the app-scoped provider singleton plus
 * LlmCallGate. This tester creates a short-lived connection, with the shared
 * native lease holding it through cleanup so it cannot overlap a scan request.
 */
object MindlayerConnectionTester {
    private const val CONNECTION_TIMEOUT_MS = 10_000L

    suspend fun testConnection(context: Context): ConnectionTestResult {
        if (!MindlayerAvailability.isSupported(context)) return unsupportedDeviceResult(context)
        val mindlayer = Mindlayer.connect(context.applicationContext)
        return try {
            val connected = withTimeoutOrNull(CONNECTION_TIMEOUT_MS) {
                mindlayer.awaitConnected(kotlin.time.Duration.INFINITE)
                true
            }
            if (connected != true) {
                return connectionTimeoutResult()
            }

            val engineInfo = try {
                val info = mindlayer.getEngineInfo()
                EngineInfoSnapshot(
                    modelId = info.modelId,
                    modelSizeBytes = info.modelSizeBytes,
                    backend = info.backend,
                    maxTokens = info.maxTokens,
                    initTimeSeconds = info.initTimeSeconds,
                    prefillToksPerSec = info.lastPrefillToksPerSec,
                    decodeToksPerSec = info.lastDecodeToksPerSec,
                )
            } catch (_: Exception) {
                null
            }

            ConnectionTestResult(
                status = ConnectionStatus.CONNECTED,
                engineInfo = engineInfo,
                testResult = null,
                errorMessage = null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorResultFor(e)
        } finally {
            mindlayer.disconnect()
        }
    }

    suspend fun runTestPrompt(context: Context): ConnectionTestResult {
        if (!MindlayerAvailability.isSupported(context)) return unsupportedDeviceResult(context)
        return mindlayerInferenceGate.withLeaseWithin(CONNECTION_TIMEOUT_MS) { runTestPromptOwned(context) }
            ?: ConnectionTestResult(
                status = ConnectionStatus.ERROR,
                engineInfo = null,
                testResult = null,
                errorMessage = "NATIVE_LEASE_TIMEOUT · ${context.getString(R.string.action_try_label_again)}",
            )
    }

    private fun unsupportedDeviceResult(context: Context) = ConnectionTestResult(
        status = ConnectionStatus.ERROR,
        engineInfo = null,
        testResult = null,
        errorMessage = context.getString(R.string.msg_mindlayer_requires_android),
    )

    private fun connectionTimeoutResult() = ConnectionTestResult(
        status = ConnectionStatus.DISCONNECTED,
        engineInfo = null,
        testResult = null,
        errorMessage = "Connection timed out after 10s",
    )

    private suspend fun runTestPromptOwned(context: Context): ConnectionTestResult {
        val mindlayer = Mindlayer.connect(context.applicationContext)
        return try {
            val connected = withTimeoutOrNull(CONNECTION_TIMEOUT_MS) {
                mindlayer.awaitConnected(kotlin.time.Duration.INFINITE)
                true
            }
            if (connected != true) {
                return connectionTimeoutResult()
            }

            val engineInfo = try {
                val info = mindlayer.getEngineInfo()
                EngineInfoSnapshot(
                    modelId = info.modelId,
                    modelSizeBytes = info.modelSizeBytes,
                    backend = info.backend,
                    maxTokens = info.maxTokens,
                    initTimeSeconds = info.initTimeSeconds,
                    prefillToksPerSec = info.lastPrefillToksPerSec,
                    decodeToksPerSec = info.lastDecodeToksPerSec,
                )
            } catch (_: Exception) {
                null
            }

            val prompt = "What is the capital of Ethiopia? Reply in one word."
            val responseText = StringBuilder()
            var tokenCount = 0
            val startMs = System.currentTimeMillis()

            // v1 canonical ephemeral one-shot. The infer{} bridge replays a
            // Started → TextDelta → Done stream (token-level streaming is not
            // exposed through this path in alpha), so tokenCount reflects the
            // number of delta frames rather than true decode tokens.
            val handle = mindlayer.infer {
                ephemeralSession {
                    systemPrompt = "You are a helpful assistant. Be very brief."
                    maxTokens = 256
                    backend = InferenceBackend.CPU
                }
                text(prompt)
                outputText()
            }
            handle.events.collect { event ->
                when (event) {
                    is InferenceEvent.TextDelta -> {
                        responseText.append(event.text)
                        tokenCount++
                    }
                    // Surface the SDK error message via a generic
                    // RuntimeException; the diagnostic harness then catches
                    // it and reports the failure to the user. Wrapping in
                    // a domain-specific exception type would just be ceremony.
                    is InferenceEvent.Error -> {
                        @Suppress("TooGenericExceptionThrown")
                        throw RuntimeException(event.message)
                    }
                    else -> { /* Started, Done, Metrics — no action needed */ }
                }
            }

            val latencyMs = System.currentTimeMillis() - startMs

            ConnectionTestResult(
                status = ConnectionStatus.CONNECTED,
                engineInfo = engineInfo,
                testResult = TestResult(
                    prompt = prompt,
                    response = responseText.toString().trim(),
                    latencyMs = latencyMs,
                    tokenCount = tokenCount,
                ),
                errorMessage = null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorResultFor(e)
        } finally {
            mindlayer.disconnect()
        }
    }

}
