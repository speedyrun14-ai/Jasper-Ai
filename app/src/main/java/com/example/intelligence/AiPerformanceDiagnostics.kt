package com.example.intelligence

import android.util.Log
import com.example.BuildConfig
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Developer-only telemetry snapshot for measuring real inference latency,
 * TTFT, throughput, memory estimates, failures, and concurrency guards.
 * Never exposed in end-user UI and never stores keys, tokens, or user text.
 */
data class AiDiagnosticSnapshot(
    val onlineRequestCount: Int = 0,
    val onlineSuccessCount: Int = 0,
    val onlineFailureCount: Int = 0,
    val onlineRetryCount: Int = 0,
    val onlineFallbackSwitchCount: Int = 0,
    val lastOnlineLatencyMs: Long = 0L,
    val avgOnlineLatencyMs: Long = 0L,
    val lastOnlineTtftMs: Long = 0L,
    val avgOnlineTtftMs: Long = 0L,
    val lastOnlineTotalGenerationMs: Long = 0L,
    val offlineModelLoadCount: Int = 0,
    val offlineInitFailureCount: Int = 0,
    val lastOfflineLoadTimeMs: Long = 0L,
    val offlineGenerationCount: Int = 0,
    val lastOfflineGenerationMs: Long = 0L,
    val lastOfflinePromptEvalMs: Long = 0L,
    val lastOfflineNativeGenMs: Long = 0L,
    val lastOfflineTokensGenerated: Int = 0,
    val lastOfflineTokensPerSec: Float = 0f,
    val avgOfflineTokensPerSec: Float = 0f,
    val estimatedLoadedModelRamMb: Long = 0L,
    val cancelledCount: Int = 0,
    val timedOutCount: Int = 0,
    val duplicateGenerationBlockedCount: Int = 0,
    val postCompletionChunkBlockedCount: Int = 0
)

class AiPerformanceDiagnostics(
    private val debugLoggingEnabled: Boolean = BuildConfig.DEBUG
) {
    private val onlineRequests = AtomicInteger(0)
    private val onlineSuccesses = AtomicInteger(0)
    private val onlineFailures = AtomicInteger(0)
    private val onlineRetries = AtomicInteger(0)
    private val onlineFallbackSwitches = AtomicInteger(0)

    private val lastOnlineLatency = AtomicLong(0L)
    private val totalOnlineLatency = AtomicLong(0L)
    private val lastOnlineTtft = AtomicLong(0L)
    private val totalOnlineTtft = AtomicLong(0L)
    private val ttftSamples = AtomicInteger(0)
    private val lastOnlineTotalGen = AtomicLong(0L)

    private val offlineLoads = AtomicInteger(0)
    private val offlineInitFailures = AtomicInteger(0)
    private val lastOfflineLoadMs = AtomicLong(0L)
    private val offlineGenerations = AtomicInteger(0)
    private val lastOfflineGenMs = AtomicLong(0L)
    private val lastOfflinePromptEvalMs = AtomicLong(0L)
    private val lastOfflineNativeGenMs = AtomicLong(0L)
    private val lastOfflineTokens = AtomicInteger(0)
    private val lastOfflineTpsX100 = AtomicInteger(0)
    private val totalOfflineTpsX100 = AtomicLong(0L)
    private val tpsSamples = AtomicInteger(0)
    private val estimatedModelRamMb = AtomicLong(0L)

    private val cancelled = AtomicInteger(0)
    private val timedOut = AtomicInteger(0)
    private val duplicateBlocked = AtomicInteger(0)
    private val postCompletionBlocked = AtomicInteger(0)

    fun recordOnlineRequestStarted() {
        onlineRequests.incrementAndGet()
    }

    fun recordOnlineRetry() {
        onlineRetries.incrementAndGet()
    }

    fun recordOnlineFallbackSwitch(modelTag: String) {
        onlineFallbackSwitches.incrementAndGet()
        logDebug("online_fallback modelTag=$modelTag")
    }

    fun recordOnlineSuccess(ttftMs: Long, totalMs: Long, modelTag: String) {
        val count = onlineSuccesses.incrementAndGet()
        val safeTotal = totalMs.coerceAtLeast(0L)
        val safeTtft = ttftMs.coerceAtLeast(0L)
        lastOnlineLatency.set(safeTotal)
        totalOnlineLatency.addAndGet(safeTotal)
        lastOnlineTotalGen.set(safeTotal)
        if (safeTtft > 0L) {
            lastOnlineTtft.set(safeTtft)
            totalOnlineTtft.addAndGet(safeTtft)
            ttftSamples.incrementAndGet()
        }
        logDebug(
            "online_success count=$count model=$modelTag ttftMs=$safeTtft totalMs=$safeTotal"
        )
    }

    fun recordOnlineFailure(kind: AiErrorKind, elapsedMs: Long, timedOutFailure: Boolean = false) {
        onlineFailures.incrementAndGet()
        if (timedOutFailure) {
            timedOut.incrementAndGet()
        }
        logDebug("online_failure kind=${kind.name} elapsedMs=${elapsedMs.coerceAtLeast(0L)}")
    }

    fun recordOfflineModelLoaded(modelId: String, loadTimeMs: Long, estimatedRamMb: Long) {
        offlineLoads.incrementAndGet()
        lastOfflineLoadMs.set(loadTimeMs.coerceAtLeast(0L))
        estimatedModelRamMb.set(estimatedRamMb.coerceAtLeast(0L))
        logDebug(
            "offline_model_loaded modelId=$modelId loadTimeMs=${loadTimeMs.coerceAtLeast(0L)} estRamMb=${estimatedRamMb.coerceAtLeast(0L)}"
        )
    }

    fun recordOfflineModelUnloaded() {
        estimatedModelRamMb.set(0L)
    }

    fun recordOfflineInitFailure(modelId: String, reason: String) {
        offlineInitFailures.incrementAndGet()
        estimatedModelRamMb.set(0L)
        logDebug("offline_init_failure modelId=$modelId reason=${reason.take(80)}")
    }

    fun recordOfflineGeneration(
        modelId: String,
        generationMs: Long,
        tokensGenerated: Int,
        tokensPerSec: Float,
        promptEvalTimeMs: Long = 0L,
        nativeGenTimeMs: Long = 0L
    ) {
        offlineGenerations.incrementAndGet()
        lastOfflineGenMs.set(generationMs.coerceAtLeast(0L))
        lastOfflinePromptEvalMs.set(promptEvalTimeMs.coerceAtLeast(0L))
        lastOfflineNativeGenMs.set(nativeGenTimeMs.coerceAtLeast(0L))
        lastOfflineTokens.set(tokensGenerated.coerceAtLeast(0))
        val effectiveTps = when {
            tokensPerSec > 0.01f -> tokensPerSec
            tokensGenerated > 0 && generationMs > 0L ->
                (tokensGenerated.toFloat() * 1000f) / generationMs.toFloat()
            else -> 0f
        }
        val scaled = (effectiveTps * 100f).toInt().coerceAtLeast(0)
        lastOfflineTpsX100.set(scaled)
        if (scaled > 0) {
            totalOfflineTpsX100.addAndGet(scaled.toLong())
            tpsSamples.incrementAndGet()
        }
        logDebug(
            "offline_gen modelId=$modelId genMs=${generationMs.coerceAtLeast(0L)} promptEvalMs=${promptEvalTimeMs.coerceAtLeast(0L)} nativeGenMs=${nativeGenTimeMs.coerceAtLeast(0L)} tokens=$tokensGenerated tokPerSec=${"%.2f".format(effectiveTps)}"
        )
    }

    fun recordCancelled(source: String) {
        val count = cancelled.incrementAndGet()
        logDebug("generation_cancelled source=$source count=$count")
    }

    fun recordTimedOut(source: String) {
        val count = timedOut.incrementAndGet()
        logDebug("generation_timeout source=$source count=$count")
    }

    fun recordDuplicateBlocked(reason: String) {
        val count = duplicateBlocked.incrementAndGet()
        logDebug("duplicate_generation_blocked reason=$reason count=$count")
    }

    fun recordPostCompletionChunkBlocked(source: String) {
        val count = postCompletionBlocked.incrementAndGet()
        logDebug("post_completion_chunk_blocked source=$source count=$count")
    }

    fun snapshot(): AiDiagnosticSnapshot {
        val succ = onlineSuccesses.get()
        val ttftCount = ttftSamples.get()
        val tpsCount = tpsSamples.get()
        return AiDiagnosticSnapshot(
            onlineRequestCount = onlineRequests.get(),
            onlineSuccessCount = succ,
            onlineFailureCount = onlineFailures.get(),
            onlineRetryCount = onlineRetries.get(),
            onlineFallbackSwitchCount = onlineFallbackSwitches.get(),
            lastOnlineLatencyMs = lastOnlineLatency.get(),
            avgOnlineLatencyMs = if (succ > 0) totalOnlineLatency.get() / succ else 0L,
            lastOnlineTtftMs = lastOnlineTtft.get(),
            avgOnlineTtftMs = if (ttftCount > 0) totalOnlineTtft.get() / ttftCount else 0L,
            lastOnlineTotalGenerationMs = lastOnlineTotalGen.get(),
            offlineModelLoadCount = offlineLoads.get(),
            offlineInitFailureCount = offlineInitFailures.get(),
            lastOfflineLoadTimeMs = lastOfflineLoadMs.get(),
            offlineGenerationCount = offlineGenerations.get(),
            lastOfflineGenerationMs = lastOfflineGenMs.get(),
            lastOfflinePromptEvalMs = lastOfflinePromptEvalMs.get(),
            lastOfflineNativeGenMs = lastOfflineNativeGenMs.get(),
            lastOfflineTokensGenerated = lastOfflineTokens.get(),
            lastOfflineTokensPerSec = lastOfflineTpsX100.get() / 100f,
            avgOfflineTokensPerSec = if (tpsCount > 0) {
                (totalOfflineTpsX100.get().toFloat() / tpsCount.toFloat()) / 100f
            } else 0f,
            estimatedLoadedModelRamMb = estimatedModelRamMb.get(),
            cancelledCount = cancelled.get(),
            timedOutCount = timedOut.get(),
            duplicateGenerationBlockedCount = duplicateBlocked.get(),
            postCompletionChunkBlockedCount = postCompletionBlocked.get()
        )
    }

    fun resetForTesting() {
        onlineRequests.set(0)
        onlineSuccesses.set(0)
        onlineFailures.set(0)
        onlineRetries.set(0)
        onlineFallbackSwitches.set(0)
        lastOnlineLatency.set(0L)
        totalOnlineLatency.set(0L)
        lastOnlineTtft.set(0L)
        totalOnlineTtft.set(0L)
        ttftSamples.set(0)
        lastOnlineTotalGen.set(0L)
        offlineLoads.set(0)
        offlineInitFailures.set(0)
        lastOfflineLoadMs.set(0L)
        offlineGenerations.set(0)
        lastOfflineGenMs.set(0L)
        lastOfflinePromptEvalMs.set(0L)
        lastOfflineNativeGenMs.set(0L)
        lastOfflineTokens.set(0)
        lastOfflineTpsX100.set(0)
        totalOfflineTpsX100.set(0L)
        tpsSamples.set(0)
        estimatedModelRamMb.set(0L)
        cancelled.set(0)
        timedOut.set(0)
        duplicateBlocked.set(0)
        postCompletionBlocked.set(0)
    }

    private fun logDebug(message: String) {
        if (debugLoggingEnabled) {
            runCatching { Log.d(TAG, message) }
        }
    }

    companion object {
        private const val TAG = "JasperAiPerf"
        val shared = AiPerformanceDiagnostics()
    }
}
