package com.example.intelligence

import android.content.Context
import android.util.Log
import com.example.core.DeviceCapabilityChecker
import com.google.common.util.concurrent.ListenableFuture
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class LocalLlmEngine(private val context: Context) {

    private val mutex = Mutex()
    private var llmInference: LlmInference? = null
    private var loadedModelId: String? = null
    private var loadedModelPath: String? = null

    @Volatile
    private var activeFuture: ListenableFuture<String>? = null

    fun isModelLoaded(modelId: String): Boolean =
        llmInference != null && loadedModelId == modelId

    suspend fun loadModel(modelId: String, modelPath: String): Result<Unit> = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (llmInference != null && loadedModelId == modelId && loadedModelPath == modelPath) {
                    return@withContext Result.success(Unit)
                }

                val caps = DeviceCapabilityChecker.inspect(context)
                if (!caps.isArm64) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "MediaPipe local LLM native runtime requires an arm64-v8a device (current ABI: ${caps.supportedAbis.firstOrNull() ?: "unknown"}). Jasper will use Fallback Engine."
                        )
                    )
                }

                val file = File(modelPath)
                if (!file.exists() || file.length() < 1024L) {
                    return@withContext Result.failure(
                        IllegalStateException("Model file not found or empty at $modelPath")
                    )
                }

                unloadInternal()

                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(modelPath)
                    .setMaxTokens(1024)
                    .build()

                llmInference = LlmInference.createFromOptions(context.applicationContext, options)
                loadedModelId = modelId
                loadedModelPath = modelPath
                Result.success(Unit)
            } catch (e: UnsatisfiedLinkError) {
                Log.e("LocalLlmEngine", "Native library error loading model", e)
                unloadInternal()
                Result.failure(
                    IllegalStateException("Device native architecture cannot load MediaPipe LLM binary: ${e.localizedMessage}")
                )
            } catch (e: Throwable) {
                Log.e("LocalLlmEngine", "Failed to load model", e)
                unloadInternal()
                Result.failure(
                    IllegalStateException("Unable to load local model: ${e.localizedMessage ?: e.javaClass.simpleName}")
                )
            }
        }
    }

    fun generateStreaming(
        prompt: String,
        temperature: Float = 0.6f,
        topK: Int = 40
    ): Flow<String> = callbackFlow {
        val inference = llmInference
        if (inference == null) {
            close(IllegalStateException("No local model is currently loaded."))
            return@callbackFlow
        }

        var session: LlmInferenceSession? = null
        try {
            val sessionOptions = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(temperature)
                .setTopK(topK)
                .build()
            session = LlmInferenceSession.createFromOptions(inference, sessionOptions)
            session.addQueryChunk(prompt.take(3200))

            val accumulated = StringBuilder()
            val future = session.generateResponseAsync { partialResult, done ->
                if (!partialResult.isNullOrEmpty()) {
                    accumulated.append(partialResult)
                    trySend(accumulated.toString())
                }
                if (done) {
                    close()
                }
            }
            activeFuture = future
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            close(e)
        }

        awaitClose {
            activeFuture?.cancel(true)
            activeFuture = null
            runCatching { session?.close() }
        }
    }

    fun cancelGeneration() {
        activeFuture?.cancel(true)
        activeFuture = null
    }

    suspend fun unloadModel() = mutex.withLock {
        unloadInternal()
    }

    private fun unloadInternal() {
        runCatching { activeFuture?.cancel(true) }
        activeFuture = null
        runCatching { llmInference?.close() }
        llmInference = null
        loadedModelId = null
        loadedModelPath = null
    }
}
