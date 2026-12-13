package com.example.intelligence

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.data.local.LocalMessageEntity
import com.example.data.local.ServerEndpointConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class DiscoveredModelEntry(
    val id: String,
    val ownedBy: String = "",
    val name: String = "",
    val chatCapable: Boolean = true
) {
    val vendorKey: String
        get() = id.substringBefore('/', ownedBy.ifBlank { "default" }).trim().lowercase()
}

data class ServerHealthResult(
    val reachable: Boolean,
    val statusMessage: String,
    val availableModels: List<String> = emptyList(),
    val latencyMs: Long = 0L
)

class SelfHostedAiClient(
    private val client: OkHttpClient = defaultPooledClient()
) {
    private data class CachedDiscovery(
        val fetchedAtMs: Long,
        val models: List<DiscoveredModelEntry>
    )

    private data class DiscoveryOutcome(
        val models: List<DiscoveredModelEntry>,
        val authRejected: Boolean = false
    )

    private class NonRecoverableEndpointException(
        message: String,
        cause: Throwable? = null
    ) : IllegalStateException(message, cause)

    private data class EndpointRuntimeSelection(
        @Volatile var activeModelId: String? = null,
        val failedModels: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    )

    private val discoveryCache = java.util.concurrent.ConcurrentHashMap<String, CachedDiscovery>()
    private val selectionCache = java.util.concurrent.ConcurrentHashMap<String, EndpointRuntimeSelection>()

    fun clearDiscoveryCaches() {
        discoveryCache.clear()
        selectionCache.clear()
    }

    suspend fun checkHealth(config: ServerEndpointConfig): ServerHealthResult = withContext(Dispatchers.IO) {
        val baseUrl = ServerEndpointConfig.normalizeBaseUrl(config.baseUrl)
        if (!ServerEndpointConfig.isValidEndpointUrl(baseUrl)) {
            return@withContext ServerHealthResult(
                reachable = false,
                statusMessage = "Enter a valid HTTPS server URL."
            )
        }

        val token = ServerEndpointConfig.sanitizeApiToken(config.apiToken)
        val protocol = ServerEndpointConfig.detectProtocol(baseUrl)
        val start = System.currentTimeMillis()
        try {
            if (protocol == ServerEndpointConfig.EndpointProtocol.GEMINI_NATIVE) {
                val modelsUrl = ServerEndpointConfig.resolveGeminiModelsUrl(baseUrl)
                val req = buildGetRequest(modelsUrl, token, protocol)
                client.newCall(req).execute().use { resp ->
                    val elapsed = System.currentTimeMillis() - start
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val discovered = parseDiscoveredModels(body, protocol)
                        val models = discovered.map { it.id }
                        if (discovered.isNotEmpty()) {
                            discoveryCache[discoveryCacheKey(baseUrl, protocol)] =
                                CachedDiscovery(System.currentTimeMillis(), discovered)
                        }
                        val msg = if (models.isNotEmpty()) {
                            "Connected (${elapsed} ms) • Models ready: ${models.take(4).joinToString(", ")}"
                        } else {
                            "Connected cleanly (${elapsed} ms)."
                        }
                        return@withContext ServerHealthResult(
                            reachable = true,
                            statusMessage = msg,
                            availableModels = models,
                            latencyMs = elapsed
                        )
                    }
                    return@withContext ServerHealthResult(
                        reachable = false,
                        statusMessage = formatHttpHealthFailure(resp.code, body, token)
                    )
                }
            }

            // Try OpenAI-compatible /models first (standard for OpenAI, OpenRouter, Groq, vLLM, Ollama, TokenDance)
            val modelsUrl = ServerEndpointConfig.resolveOpenAiModelsUrl(baseUrl)
            client.newCall(buildGetRequest(modelsUrl, token, protocol)).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val discovered = parseDiscoveredModels(body, protocol)
                    val models = discovered.map { it.id }
                    if (discovered.isNotEmpty()) {
                        discoveryCache[discoveryCacheKey(baseUrl, protocol)] =
                            CachedDiscovery(System.currentTimeMillis(), discovered)
                    }
                    val msg = if (models.isNotEmpty()) {
                        "Connected (${elapsed} ms) • Models: ${models.take(4).joinToString(", ")}"
                    } else {
                        "Connected cleanly (${elapsed} ms)."
                    }
                    return@withContext ServerHealthResult(
                        reachable = true,
                        statusMessage = msg,
                        availableModels = models,
                        latencyMs = elapsed
                    )
                }
                if (resp.code == 401 || resp.code == 403) {
                    return@withContext ServerHealthResult(
                        reachable = false,
                        statusMessage = formatHttpHealthFailure(resp.code, body, token)
                    )
                }
            }

            // Fallback to self-hosted /health endpoint
            client.newCall(buildGetRequest("$baseUrl/health", token, protocol)).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val models = parseDiscoveredModels(body, protocol).map { it.id }
                    val detail = if (models.isNotEmpty()) {
                        "Connected (${elapsed} ms) • Available models: ${models.take(4).joinToString(", ")}"
                    } else {
                        "Server responded cleanly (${elapsed} ms)."
                    }
                    return@withContext ServerHealthResult(
                        reachable = true,
                        statusMessage = detail,
                        availableModels = models,
                        latencyMs = elapsed
                    )
                }
                if (resp.code == 401 || resp.code == 403) {
                    return@withContext ServerHealthResult(
                        reachable = false,
                        statusMessage = formatHttpHealthFailure(resp.code, body, token)
                    )
                }
            }

            ServerHealthResult(
                reachable = false,
                statusMessage = "Endpoint did not return active AI models. Check the Base URL and API key."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val safeMsg = ServerEndpointConfig.redactSecrets(e.message.orEmpty(), listOf(token))
            Log.e(TAG, "Online API health check failed: $safeMsg")
            ServerHealthResult(
                reachable = false,
                statusMessage = "Could not connect to the configured AI endpoint. Verify the Base URL and internet access."
            )
        }
    }

    fun generateStreaming(
        config: ServerEndpointConfig,
        systemInstructions: String,
        priorHistory: List<LocalMessageEntity>,
        promptBlock: String,
        imageBitmaps: List<Bitmap> = emptyList()
    ): Flow<String> = flow {
        if (!config.isConfiguredAndEnabled) {
            throw IllegalStateException("Configured AI endpoint is not enabled or has an invalid URL.")
        }

        val baseUrl = ServerEndpointConfig.normalizeBaseUrl(config.baseUrl)
        val token = ServerEndpointConfig.sanitizeApiToken(config.apiToken)
        val protocol = ServerEndpointConfig.detectProtocol(baseUrl)
        val configuredHint = config.modelName.trim()
        val fallbackDefaultModel = ServerEndpointConfig.resolveEffectiveModel(config)
        val selection = selectionCache.getOrPut(selectionCacheKey(baseUrl, protocol, configuredHint)) {
            EndpointRuntimeSelection()
        }

        val activeCallRef = AtomicReference<Call?>(null)
        val cancellationHook = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                activeCallRef.get()?.cancel()
            }
        }

        // Build initial candidate queue:
        // - If we already discovered & verified a working model for this endpoint, use it immediately (0 extra calls).
        // - If the configured model is an explicit model ID (e.g., "gpt-4o-mini", "o3-mini"), send it directly first.
        // - If the configured model is broad/non-specific (e.g., "OpenAI", "default", blank), query GET /models first.
        val candidateQueue = ArrayDeque<String>()
        val queuedSet = LinkedHashSet<String>()
        fun enqueueCandidate(id: String) {
            val clean = id.trim()
            if (clean.isNotBlank() && queuedSet.add(clean)) {
                candidateQueue.addLast(clean)
            }
        }

        var discoveryAttemptedThisCall = false
        var cachedDiscovered: List<DiscoveredModelEntry> = discoveryCache[discoveryCacheKey(baseUrl, protocol)]
            ?.takeIf { System.currentTimeMillis() - it.fetchedAtMs <= DISCOVERY_CACHE_TTL_MS }
            ?.models
            .orEmpty()

        val hasImages = imageBitmaps.isNotEmpty()
        val maxModelAttempts = if (hasImages) MAX_VISION_RECOVERY_ATTEMPTS else MAX_MODEL_RECOVERY_ATTEMPTS

        val residentActive = selection.activeModelId?.takeIf { it !in selection.failedModels }
        val discoveredHasVision = cachedDiscovered.any { it.id !in selection.failedModels && isLikelyVisionModelId(it.id) }
        if (residentActive != null && (!hasImages || isLikelyVisionModelId(residentActive) || !discoveredHasVision)) {
            enqueueCandidate(residentActive)
        } else if (isExplicitConcreteModelId(configuredHint) && (!hasImages || isLikelyVisionModelId(configuredHint) || !discoveredHasVision)) {
            enqueueCandidate(configuredHint)
        } else {
            discoveryAttemptedThisCall = true
            val outcome = discoverModels(baseUrl, token, protocol, forceRefresh = cachedDiscovered.isEmpty())
            if (outcome.authRejected) {
                throw IllegalStateException("Your configured AI server rejected the credentials (HTTP 401).")
            }
            cachedDiscovered = outcome.models
            rankCandidatesFromDiscovery(
                discovered = cachedDiscovered,
                configuredHint = configuredHint,
                failedModels = selection.failedModels,
                preferDiversity = true,
                preferVision = hasImages,
                maxTotal = if (hasImages) MAX_VISION_RECOVERY_ATTEMPTS else MAX_DISCOVERY_CANDIDATES
            ).forEach { enqueueCandidate(it) }
            if (candidateQueue.isEmpty()) {
                enqueueCandidate(fallbackDefaultModel)
            }
        }

        val accumulated = StringBuilder()
        var emittedInStream = false
        var lastError: Throwable? = null
        var modelTries = 0

        try {
            while (candidateQueue.isNotEmpty() && modelTries < maxModelAttempts) {
                val modelId = candidateQueue.removeFirst()
                modelTries++

                val request = buildChatRequest(
                    baseUrl = baseUrl,
                    token = token,
                    protocol = protocol,
                    modelId = modelId,
                    systemInstructions = systemInstructions,
                    priorHistory = priorHistory,
                    promptBlock = promptBlock,
                    imageBitmaps = imageBitmaps,
                    stream = true
                )

                var transientAttempt = 0
                val maxTransientAttempts = 2
                var shouldProbeNextModel = false

                while (transientAttempt < maxTransientAttempts) {
                    transientAttempt++
                    accumulated.clear()
                    emittedInStream = false
                    try {
                        var retryTransientHttp = false
                        val call = client.newCall(request)
                        activeCallRef.set(call)
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                val code = response.code
                                val errBody = response.body?.string().orEmpty().take(4096)
                                val rawDetail = extractSseOrJsonError(errBody).orEmpty()
                                val safeDetail = ServerEndpointConfig.redactSecrets(rawDetail, listOf(token))
                                Log.e(
                                    TAG,
                                    "Online AI API request failed HTTP $code (model=$modelId, attempt=$transientAttempt, protocol=$protocol): $safeDetail"
                                )

                                if (isWholeEndpointAuthFailure(code, rawDetail)) {
                                    throw NonRecoverableEndpointException(
                                        buildHttpFailureMessage(
                                            code = code,
                                            protocol = protocol,
                                            modelId = modelId,
                                            safeDetail = safeDetail
                                        )
                                    )
                                }

                                if (isRecoverableModelHttpFailure(code, rawDetail, hasImages)) {
                                    selection.failedModels.add(modelId)
                                    if (selection.activeModelId == modelId) {
                                        selection.activeModelId = null
                                    }
                                    lastError = IllegalStateException(
                                        buildHttpFailureMessage(
                                            code = code,
                                            protocol = protocol,
                                            modelId = modelId,
                                            safeDetail = safeDetail
                                        )
                                    )
                                    shouldProbeNextModel = true
                                    return@use
                                }

                                if (code in TRANSIENT_HTTP_CODES && transientAttempt < maxTransientAttempts) {
                                    retryTransientHttp = true
                                    return@use
                                }
                                throw NonRecoverableEndpointException(
                                    buildHttpFailureMessage(
                                        code = code,
                                        protocol = protocol,
                                        modelId = modelId,
                                        safeDetail = safeDetail
                                    )
                                )
                            }

                            val body = response.body
                                ?: throw IllegalStateException("Configured AI server returned an empty body.")
                            val contentType = response.header("Content-Type").orEmpty().lowercase()

                            if (!contentType.contains("text/event-stream")) {
                                val raw = body.string()
                                extractSseOrJsonError(raw)?.let { err ->
                                    throw IllegalStateException(
                                        ServerEndpointConfig.redactSecrets(err, listOf(token))
                                    )
                                }
                                val full = parseNonStreamingReply(raw, protocol)
                                if (full.isNotBlank()) {
                                    val cleaned = ResponseBehaviorPolicy.sanitizeModelOutput(full)
                                    if (cleaned.isNotBlank() && !ResponseBehaviorPolicy.isMalformedOrRepetitive(cleaned)) {
                                        accumulated.append(cleaned)
                                        emittedInStream = true
                                        emit(cleaned)
                                    }
                                }
                            } else {
                                val reader = BufferedReader(InputStreamReader(body.byteStream()))
                                reader.use { br ->
                                    var line: String?
                                    var chunkIdx = 0
                                    var lastEmitted = ""
                                    val eventDataBuffer = StringBuilder()

                                    suspend fun processEventPayload(jsonPart: String) {
                                        if (jsonPart == "[DONE]" || jsonPart.isEmpty()) return
                                        extractSseOrJsonError(jsonPart)?.let { err ->
                                            throw IllegalStateException(
                                                ServerEndpointConfig.redactSecrets(err, listOf(token))
                                            )
                                        }
                                        val piece = parseSseDelta(jsonPart, protocol)
                                        if (piece.isNotEmpty()) {
                                            accumulated.append(piece)
                                            chunkIdx++
                                            val preview = ResponseBehaviorPolicy.sanitizeStreamingPreview(accumulated.toString())
                                            if (preview.isNotBlank() && preview != lastEmitted) {
                                                val ok = if (chunkIdx % 6 == 0) {
                                                    !ResponseBehaviorPolicy.isMalformedOrRepetitive(preview)
                                                } else true
                                                if (ok) {
                                                    lastEmitted = preview
                                                    emittedInStream = true
                                                    emit(preview)
                                                }
                                            }
                                        }
                                    }

                                    while (br.readLine().also { line = it } != null) {
                                        val currentLine = line ?: break
                                        val trimmed = currentLine.trim()
                                        if (trimmed.isEmpty()) {
                                            if (eventDataBuffer.isNotEmpty()) {
                                                processEventPayload(eventDataBuffer.toString().trim())
                                                eventDataBuffer.clear()
                                            }
                                            continue
                                        }
                                        if (!trimmed.startsWith("data:")) continue
                                        val payloadLine = trimmed.removePrefix("data:").trim()
                                        if (payloadLine == "[DONE]") {
                                            if (eventDataBuffer.isNotEmpty()) {
                                                processEventPayload(eventDataBuffer.toString().trim())
                                                eventDataBuffer.clear()
                                            }
                                            break
                                        }
                                        // Fast path for standard single-line JSON SSE events
                                        if (eventDataBuffer.isEmpty() && payloadLine.startsWith("{") && payloadLine.endsWith("}")) {
                                            processEventPayload(payloadLine)
                                        } else {
                                            if (eventDataBuffer.isNotEmpty()) eventDataBuffer.append('\n')
                                            eventDataBuffer.append(payloadLine)
                                            val candidate = eventDataBuffer.toString().trim()
                                            if (candidate.startsWith("{") && candidate.endsWith("}") && isCompleteJsonObject(candidate)) {
                                                processEventPayload(candidate)
                                                eventDataBuffer.clear()
                                            }
                                        }
                                    }
                                    if (eventDataBuffer.isNotEmpty()) {
                                        processEventPayload(eventDataBuffer.toString().trim())
                                        eventDataBuffer.clear()
                                    }
                                }
                            }
                        }
                        if (shouldProbeNextModel) break
                        if (retryTransientHttp) {
                            kotlinx.coroutines.delay(450L * transientAttempt)
                            continue
                        }
                        val finalCleaned = ResponseBehaviorPolicy.sanitizeModelOutput(accumulated.toString())
                        if (finalCleaned.isBlank() || ResponseBehaviorPolicy.isMalformedOrRepetitive(finalCleaned)) {
                            lastError = IllegalStateException("Your configured AI server returned an empty or malformed response.")
                            if (!emittedInStream) {
                                selection.failedModels.add(modelId)
                                if (selection.activeModelId == modelId) selection.activeModelId = null
                                shouldProbeNextModel = true
                            }
                            break
                        }
                        // Success! Cache this working model ID for instant subsequent requests.
                        selection.activeModelId = modelId
                        selection.failedModels.remove(modelId)
                        if (finalCleaned != accumulated.toString().trim()) {
                            emit(finalCleaned)
                        }
                        return@flow
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: NonRecoverableEndpointException) {
                        throw e
                    } catch (e: IllegalStateException) {
                        if (emittedInStream) throw e
                        lastError = e
                        val msg = e.message.orEmpty()
                        if (msg.contains("rejected the credentials", ignoreCase = true)) {
                            throw e
                        }
                        if (msg.contains("model", ignoreCase = true) ||
                            msg.contains("quota", ignoreCase = true) ||
                            msg.contains("upstream", ignoreCase = true) ||
                            msg.contains("HTTP 402", ignoreCase = true) ||
                            msg.contains("HTTP 404", ignoreCase = true)
                        ) {
                            selection.failedModels.add(modelId)
                            if (selection.activeModelId == modelId) selection.activeModelId = null
                            shouldProbeNextModel = true
                            break
                        }
                        throw e
                    } catch (e: Exception) {
                        val safeCause = ServerEndpointConfig.redactSecrets(e.message.orEmpty(), listOf(token))
                        Log.e(TAG, "Online AI streaming error (model=$modelId, attempt=$transientAttempt): $safeCause")
                        val isUnreachableHost = e is java.net.UnknownHostException ||
                            e is java.net.ConnectException ||
                            e.cause is java.net.UnknownHostException ||
                            e.cause is java.net.ConnectException
                        if (isUnreachableHost) {
                            throw NonRecoverableEndpointException(
                                "Unable to reach your configured AI server. Please check the URL and try again.",
                                e
                            )
                        }
                        if (!emittedInStream && accumulated.isEmpty() && transientAttempt < maxTransientAttempts) {
                            kotlinx.coroutines.delay(400L * transientAttempt)
                            continue
                        }
                        lastError = IllegalStateException(
                            "Unable to reach your configured AI server. Please check the URL and try again.",
                            e
                        )
                        if (!emittedInStream && candidateQueue.isNotEmpty()) {
                            shouldProbeNextModel = true
                            break
                        }
                        throw lastError
                    } finally {
                        activeCallRef.set(null)
                    }
                }

                // If the attempted model failed and we haven't refreshed GET /models yet, discover available models now!
                if (shouldProbeNextModel && !emittedInStream && !discoveryAttemptedThisCall && modelTries < maxModelAttempts) {
                    discoveryAttemptedThisCall = true
                    val outcome = discoverModels(baseUrl, token, protocol, forceRefresh = true)
                    if (outcome.authRejected) {
                        throw (lastError ?: IllegalStateException("Your configured AI server rejected the credentials (HTTP 401)."))
                    }
                    cachedDiscovered = outcome.models
                    rankCandidatesFromDiscovery(
                        discovered = cachedDiscovered,
                        configuredHint = configuredHint,
                        failedModels = selection.failedModels,
                        preferDiversity = true,
                        preferVision = hasImages,
                        maxTotal = if (hasImages) MAX_VISION_RECOVERY_ATTEMPTS else MAX_DISCOVERY_CANDIDATES
                    ).forEach { enqueueCandidate(it) }
                }
            }
        } finally {
            cancellationHook?.dispose()
            activeCallRef.getAndSet(null)?.cancel()
        }

        throw (lastError ?: IllegalStateException("Your configured AI server returned an empty or malformed response."))
    }.flowOn(Dispatchers.IO)

    private fun discoverModels(
        baseUrl: String,
        token: String,
        protocol: ServerEndpointConfig.EndpointProtocol,
        forceRefresh: Boolean
    ): DiscoveryOutcome {
        val cacheKey = discoveryCacheKey(baseUrl, protocol)
        if (!forceRefresh) {
            val cached = discoveryCache[cacheKey]
            if (cached != null && System.currentTimeMillis() - cached.fetchedAtMs <= DISCOVERY_CACHE_TTL_MS) {
                return DiscoveryOutcome(cached.models)
            }
        }

        val modelsUrl = if (protocol == ServerEndpointConfig.EndpointProtocol.GEMINI_NATIVE) {
            ServerEndpointConfig.resolveGeminiModelsUrl(baseUrl)
        } else {
            ServerEndpointConfig.resolveOpenAiModelsUrl(baseUrl)
        }
        return try {
            client.newCall(buildGetRequest(modelsUrl, token, protocol)).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 401 || resp.code == 403) {
                    Log.w(TAG, "Model discovery rejected credentials HTTP ${resp.code}")
                    return DiscoveryOutcome(emptyList(), authRejected = true)
                }
                if (resp.isSuccessful) {
                    val models = parseDiscoveredModels(body, protocol)
                    if (models.isNotEmpty()) {
                        discoveryCache[cacheKey] = CachedDiscovery(System.currentTimeMillis(), models)
                        Log.i(TAG, "Discovered ${models.size} models from configured endpoint")
                    }
                    return DiscoveryOutcome(models)
                }
                DiscoveryOutcome(emptyList())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val safe = ServerEndpointConfig.redactSecrets(e.message.orEmpty(), listOf(token))
            Log.w(TAG, "Model discovery call failed: $safe")
            DiscoveryOutcome(emptyList())
        }
    }

    private fun isWholeEndpointAuthFailure(code: Int, rawDetail: String): Boolean {
        if (code != 401 && code != 403) return false
        val lower = rawDetail.lowercase()
        // Multi-provider gateways (like OpenRouter/TokenDance) sometimes emit HTTP 401 "User not found" / "upstream_error"
        // when one upstream vendor route is disabled for an otherwise valid key that passed GET /v1/models.
        if (lower.contains("upstream_error") || lower.contains("user not found")) {
            return false
        }
        return lower.contains("incorrect api key") ||
            lower.contains("invalid api key") ||
            lower.contains("invalid_api_key") ||
            lower.contains("invalid token") ||
            lower.contains("expired api key") ||
            lower.contains("missing authorization") ||
            lower.isBlank()
    }

    private fun isRecoverableModelHttpFailure(code: Int, rawDetail: String, hasImages: Boolean = false): Boolean {
        return when (code) {
            402, 404 -> true
            401, 403 -> !isWholeEndpointAuthFailure(code, rawDetail)
            400, 415, 422 -> {
                val lower = rawDetail.lowercase()
                val visionModelMismatch = hasImages && (
                    lower.contains("vision") ||
                        lower.contains("image") ||
                        lower.contains("multimodal") ||
                        lower.contains("must be a string") ||
                        lower.contains("content")
                    )
                visionModelMismatch ||
                    lower.contains("model") ||
                    lower.contains("not found") ||
                    lower.contains("does not exist") ||
                    lower.contains("unsupported") ||
                    lower.contains("unavailable") ||
                    lower.contains("deprecated") ||
                    lower.contains("provider") ||
                    lower.contains("upstream") ||
                    lower.contains("not enabled") ||
                    lower.contains("unknown")
            }
            else -> false
        }
    }

    private fun discoveryCacheKey(baseUrl: String, protocol: ServerEndpointConfig.EndpointProtocol): String =
        "$protocol|${ServerEndpointConfig.normalizeBaseUrl(baseUrl)}"

    private fun selectionCacheKey(
        baseUrl: String,
        protocol: ServerEndpointConfig.EndpointProtocol,
        configuredModel: String
    ): String = "$protocol|${ServerEndpointConfig.normalizeBaseUrl(baseUrl)}|${configuredModel.trim().lowercase()}"

    private fun buildGetRequest(
        url: String,
        token: String,
        protocol: ServerEndpointConfig.EndpointProtocol
    ): Request {
        val builder = Request.Builder().url(url).get()
        if (token.isNotBlank()) {
            when (protocol) {
                ServerEndpointConfig.EndpointProtocol.GEMINI_NATIVE ->
                    builder.header("x-goog-api-key", token)
                ServerEndpointConfig.EndpointProtocol.OPENAI_COMPATIBLE ->
                    builder.header("Authorization", "Bearer $token")
            }
        }
        return builder.build()
    }

    private fun buildChatRequest(
        baseUrl: String,
        token: String,
        protocol: ServerEndpointConfig.EndpointProtocol,
        modelId: String,
        systemInstructions: String,
        priorHistory: List<LocalMessageEntity>,
        promptBlock: String,
        imageBitmaps: List<Bitmap>,
        stream: Boolean
    ): Request {
        return when (protocol) {
            ServerEndpointConfig.EndpointProtocol.GEMINI_NATIVE -> {
                val url = if (stream) {
                    ServerEndpointConfig.resolveGeminiStreamUrl(baseUrl, modelId)
                } else {
                    ServerEndpointConfig.resolveGeminiGenerateUrl(baseUrl, modelId)
                }
                val payload = buildGeminiNativePayload(
                    systemInstructions = systemInstructions,
                    priorHistory = priorHistory,
                    promptBlock = promptBlock,
                    imageBitmaps = imageBitmaps
                )
                Request.Builder()
                    .url(url)
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .header("Accept", if (stream) "text/event-stream" else "application/json")
                    .apply {
                        if (token.isNotBlank()) {
                            header("x-goog-api-key", token)
                        }
                    }
                    .build()
            }

            ServerEndpointConfig.EndpointProtocol.OPENAI_COMPATIBLE -> {
                val url = ServerEndpointConfig.resolveOpenAiChatCompletionsUrl(baseUrl)
                val payload = JSONObject().apply {
                    put("model", modelId)
                    put("stream", stream)
                    if (!isFixedSamplingReasoningModel(modelId)) {
                        put("temperature", 0.65)
                    }
                    put("messages", buildOpenAiMessagesJson(systemInstructions, priorHistory, promptBlock, imageBitmaps))
                }
                Request.Builder()
                    .url(url)
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .header("Accept", if (stream) "text/event-stream" else "application/json")
                    .apply {
                        if (token.isNotBlank()) {
                            header("Authorization", "Bearer $token")
                        }
                    }
                    .build()
            }
        }
    }

    private fun buildOpenAiMessagesJson(
        systemInstructions: String,
        priorHistory: List<LocalMessageEntity>,
        promptBlock: String,
        imageBitmaps: List<Bitmap>
    ): JSONArray {
        val arr = JSONArray()
        arr.put(
            JSONObject().apply {
                put("role", "system")
                put("content", systemInstructions)
            }
        )
        val usable = prepareBoundedHistory(priorHistory)
        for ((role, text) in usable) {
            arr.put(
                JSONObject().apply {
                    put("role", role)
                    put("content", text)
                }
            )
        }
        val finalUserMessage = JSONObject().apply {
            put("role", "user")
            if (imageBitmaps.isEmpty()) {
                put("content", promptBlock)
            } else {
                val parts = JSONArray()
                parts.put(JSONObject().apply {
                    put("type", "text")
                    put("text", promptBlock)
                })
                imageBitmaps.take(4).forEach { bitmap ->
                    val b64 = encodeBitmapJpegBase64(bitmap)
                    if (b64.isNotBlank()) {
                        parts.put(
                            JSONObject().apply {
                                put("type", "image_url")
                                put(
                                    "image_url",
                                    JSONObject().apply { put("url", "data:image/jpeg;base64,$b64") }
                                )
                            }
                        )
                    }
                }
                put("content", parts)
            }
        }
        arr.put(finalUserMessage)
        return arr
    }

    private fun buildGeminiNativePayload(
        systemInstructions: String,
        priorHistory: List<LocalMessageEntity>,
        promptBlock: String,
        imageBitmaps: List<Bitmap>
    ): JSONObject {
        val contents = JSONArray()
        val usable = prepareBoundedHistory(priorHistory)
        for ((rawRole, text) in usable) {
            val role = if (rawRole == "user") "user" else "model"
            contents.put(
                JSONObject().apply {
                    put("role", role)
                    put(
                        "parts",
                        JSONArray().apply {
                            put(JSONObject().apply { put("text", text) })
                        }
                    )
                }
            )
        }

        val currentParts = JSONArray().apply {
            imageBitmaps.take(4).forEach { bitmap ->
                val b64 = encodeBitmapJpegBase64(bitmap)
                if (b64.isNotBlank()) {
                    put(
                        JSONObject().apply {
                            put(
                                "inline_data",
                                JSONObject().apply {
                                    put("mime_type", "image/jpeg")
                                    put("data", b64)
                                }
                            )
                        }
                    )
                }
            }
            put(JSONObject().apply { put("text", promptBlock) })
        }
        contents.put(
            JSONObject().apply {
                put("role", "user")
                put("parts", currentParts)
            }
        )

        return JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().apply {
                    put(
                        "parts",
                        JSONArray().apply {
                            put(JSONObject().apply { put("text", systemInstructions) })
                        }
                    )
                }
            )
            put("contents", contents)
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.65)
                    put("maxOutputTokens", 4096)
                }
            )
        }
    }

    private fun prepareBoundedHistory(priorHistory: List<LocalMessageEntity>): List<Pair<String, String>> {
        val cleaned = priorHistory
            .filter { !it.errorFlag && it.content.isNotBlank() && it.engineMode != "Error" }
            .takeLast(14)
        val mergedReversed = mutableListOf<Pair<String, String>>()
        var remainingChars = MAX_HISTORY_CONTEXT_CHARS
        for (msg in cleaned.asReversed()) {
            if (remainingChars <= 0) break
            val role = if (msg.role == "user") "user" else "assistant"
            val snippet = msg.content.trim().take(minOf(2400, remainingChars))
            if (snippet.isEmpty()) continue
            val last = mergedReversed.lastOrNull()
            if (last != null && last.first == role && last.second == snippet) {
                continue
            }
            mergedReversed += role to snippet
            remainingChars -= snippet.length
        }
        return mergedReversed.asReversed()
    }

    private fun encodeBitmapJpegBase64(bitmap: Bitmap): String = runCatching {
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    }.getOrDefault("")

    private fun parseModelNamesFromBody(body: String): List<String> =
        parseDiscoveredModels(body, ServerEndpointConfig.EndpointProtocol.OPENAI_COMPATIBLE).map { it.id }

    internal fun parseDiscoveredModels(
        rawBody: String,
        protocol: ServerEndpointConfig.EndpointProtocol = ServerEndpointConfig.EndpointProtocol.OPENAI_COMPATIBLE
    ): List<DiscoveredModelEntry> {
        val body = rawBody.trim()
        if (body.isBlank()) return emptyList()
        val parsed = mutableListOf<DiscoveredModelEntry>()
        val seenIds = HashSet<String>()

        fun addEntry(rawId: String, ownedBy: String = "", name: String = "", chatCapable: Boolean = true) {
            val cleanId = rawId.trim().removePrefix("models/")
            if (cleanId.isNotBlank() && seenIds.add(cleanId)) {
                parsed.add(
                    DiscoveredModelEntry(
                        id = cleanId,
                        ownedBy = ownedBy.trim(),
                        name = name.trim(),
                        chatCapable = chatCapable && !isNonChatModelId(cleanId)
                    )
                )
            }
        }

        fun extractFromArray(arr: org.json.JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                when (val item = arr.opt(i)) {
                    is JSONObject -> {
                        val rawId = item.optNonNullString("id")
                            .ifBlank { item.optNonNullString("model") }
                            .ifBlank { item.optNonNullString("name") }
                        val ownedBy = item.optNonNullString("owned_by")
                        val displayName = item.optNonNullString("name")
                            .ifBlank { item.optNonNullString("displayName") }
                        val typeField = item.optNonNullString("type").lowercase()
                        val methods = item.optJSONArray("supportedGenerationMethods")
                        val supportsGenerateContent = if (methods != null && methods.length() > 0) {
                            (0 until methods.length()).any { idx ->
                                val m = methods.optString(idx, "")
                                m.contains("generateContent", ignoreCase = true) || m.contains("chat", ignoreCase = true)
                            }
                        } else true
                        val typeChatOk = typeField !in setOf("embedding", "embeddings", "audio", "tts", "asr", "image", "moderation", "rerank")
                        val isCapable = (protocol != ServerEndpointConfig.EndpointProtocol.GEMINI_NATIVE || supportsGenerateContent) && typeChatOk
                        addEntry(rawId, ownedBy, displayName, isCapable)
                    }
                    is String -> addEntry(item)
                }
            }
        }

        return try {
            if (body.startsWith("[")) {
                extractFromArray(JSONArray(body))
            } else {
                val json = JSONObject(body)
                extractFromArray(
                    json.optJSONArray("data")
                        ?: json.optJSONArray("models")
                        ?: json.optJSONArray("available_models")
                )
                if (parsed.isEmpty()) {
                    val active = json.optNonNullString("active_model").ifBlank { json.optNonNullString("model") }
                    if (active.isNotBlank()) addEntry(active)
                }
            }
            parsed
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractSseOrJsonError(rawJson: String): String? = try {
        val root = JSONObject(rawJson)
        val errObj = root.optJSONObject("error")
        val msg = errObj?.optString("message").orEmpty()
            .ifBlank {
                val rawErr = root.opt("error")
                if (rawErr is String) rawErr else ""
            }
            .ifBlank { root.optString("detail") }
            .ifBlank { root.optString("message") }
        msg.takeIf { it.isNotBlank() }?.take(220)
    } catch (_: Exception) {
        null
    }

    private fun buildHttpFailureMessage(
        code: Int,
        protocol: ServerEndpointConfig.EndpointProtocol,
        modelId: String,
        safeDetail: String
    ): String {
        val hint = safeDetail
            .replace("gemini", "cloud", ignoreCase = true)
            .takeIf { it.isNotBlank() && !it.equals("bad_request", ignoreCase = true) }
        return when (code) {
            401, 403 -> "Your configured AI server rejected the credentials (HTTP $code). Verify your configured API key."
            402 -> "Your configured AI server quota or spending limit was reached (HTTP 402)."
            404 -> {
                if (protocol == ServerEndpointConfig.EndpointProtocol.GEMINI_NATIVE) {
                    "Configured AI model '$modelId' or endpoint path was not found (HTTP 404). Check the Model Name and Base URL."
                } else {
                    "The configured server does not expose chat completions for '$modelId' (HTTP 404). Check Base URL and Model Name."
                }
            }
            400 -> if (hint != null) {
                "Configured AI server rejected the request: $hint"
            } else {
                "Configured AI server rejected the request format (HTTP 400)."
            }
            429 -> "Your configured AI server is temporarily busy (rate limit). Please tap Retry."
            503 -> "Your configured AI server is online, but no model runtime is loaded yet."
            else -> if (hint != null) {
                "Your configured AI server returned HTTP $code: $hint"
            } else {
                "Your configured AI server returned HTTP $code."
            }
        }
    }

    private fun formatHttpHealthFailure(code: Int, body: String, token: String): String {
        val detail = ServerEndpointConfig.redactSecrets(
            extractSseOrJsonError(body).orEmpty(),
            listOf(token)
        )
        return when (code) {
            401, 403 -> "Endpoint rejected the API key (HTTP $code)."
            404 -> "Endpoint URL responded HTTP 404. Check the Base URL format."
            else -> if (detail.isNotBlank()) {
                "Endpoint check returned HTTP $code: $detail"
            } else {
                "Endpoint check returned HTTP $code."
            }
        }
    }

    private fun parseSseDelta(rawJson: String, protocol: ServerEndpointConfig.EndpointProtocol): String = try {
        val root = JSONObject(rawJson)
        if (protocol == ServerEndpointConfig.EndpointProtocol.GEMINI_NATIVE || root.has("candidates")) {
            return extractGeminiTextFromRoot(root)
        }
        val choices = root.optJSONArray("choices") ?: return ""
        if (choices.length() == 0) return ""
        val first = choices.optJSONObject(0) ?: return ""
        val delta = first.optJSONObject("delta")
        if (delta != null) {
            delta.optNonNullString("content")
        } else {
            first.optJSONObject("message")?.optNonNullString("content").orEmpty()
        }
    } catch (_: Exception) {
        ""
    }

    private fun parseNonStreamingReply(rawJson: String, protocol: ServerEndpointConfig.EndpointProtocol): String = try {
        val root = JSONObject(rawJson)
        if (protocol == ServerEndpointConfig.EndpointProtocol.GEMINI_NATIVE || root.has("candidates")) {
            return extractGeminiTextFromRoot(root)
        }
        val choices = root.optJSONArray("choices") ?: return ""
        if (choices.length() == 0) return ""
        val first = choices.optJSONObject(0) ?: return ""
        first.optJSONObject("message")?.optNonNullString("content").orEmpty()
    } catch (_: Exception) {
        ""
    }

    private fun extractGeminiTextFromRoot(root: JSONObject): String {
        val candidates = root.optJSONArray("candidates") ?: return ""
        if (candidates.length() == 0) return ""
        val first = candidates.optJSONObject(0) ?: return ""
        val content = first.optJSONObject("content") ?: return ""
        val parts = content.optJSONArray("parts") ?: return ""
        return buildString {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                val txt = part.optNonNullString("text")
                if (txt.isNotEmpty()) append(txt)
            }
        }
    }

    private fun JSONObject.optNonNullString(key: String): String =
        if (has(key) && !isNull(key)) optString(key, "") else ""

    private fun isFixedSamplingReasoningModel(modelId: String): Boolean {
        val normalized = modelId.trim().lowercase()
        val bareId = normalized.substringAfter('/')
        return normalized.startsWith("o1") ||
            normalized.startsWith("o3") ||
            normalized.startsWith("o4") ||
            normalized.startsWith("gpt-5") ||
            bareId.startsWith("o1") ||
            bareId.startsWith("o3") ||
            bareId.startsWith("o4") ||
            bareId.startsWith("gpt-5")
    }

    internal fun isExplicitConcreteModelId(rawModelName: String): Boolean {
        val m = rawModelName.trim()
        if (m.isBlank() || m.equals("default", ignoreCase = true) || m.equals("auto", ignoreCase = true)) {
            return false
        }
        return m.any { it == '/' || it == '-' || it == '_' || it == ':' || it == '.' || it.isDigit() }
    }

    internal fun isLikelyVisionModelId(id: String): Boolean {
        val lower = id.lowercase()
        return lower.contains("gpt-4o") ||
            lower.contains("gpt-4.1") ||
            lower.contains("gpt-4.5") ||
            lower.contains("gpt-5") ||
            lower.contains("gpt-6") ||
            lower.contains("gemini") ||
            lower.contains("claude-3") ||
            lower.contains("claude-4") ||
            lower.contains("-vl") ||
            lower.contains("vision") ||
            lower.contains("pixtral") ||
            lower.contains("llava") ||
            lower.contains("internvl") ||
            lower.contains("minicpm-v")
    }

    internal fun rankCandidatesFromDiscovery(
        discovered: List<DiscoveredModelEntry>,
        configuredHint: String,
        failedModels: Set<String> = emptySet(),
        preferDiversity: Boolean = true,
        preferVision: Boolean = false,
        maxTotal: Int = MAX_DISCOVERY_CANDIDATES
    ): List<String> {
        if (discovered.isEmpty()) return emptyList()
        val eligible = discovered.filter { it.chatCapable && it.id !in failedModels }
            .ifEmpty { discovered.filter { it.id !in failedModels } }
        if (eligible.isEmpty()) return emptyList()

        val hint = configuredHint.trim().lowercase()
        val ordered = mutableListOf<String>()
        val seen = HashSet<String>()

        fun addId(id: String) {
            if (ordered.size < maxTotal && seen.add(id)) ordered.add(id)
        }

        val hasAnyVisionCandidate = eligible.any { isLikelyVisionModelId(it.id) }

        // 1. Exact ID match (unless vision is needed and the exact ID is non-vision while vision models exist)
        if (hint.isNotBlank()) {
            eligible.firstOrNull { it.id.equals(hint, ignoreCase = true) }?.let { entry ->
                if (!preferVision || isLikelyVisionModelId(entry.id) || !hasAnyVisionCandidate) {
                    addId(entry.id)
                }
            }
        }

        fun scoreChatModel(entry: DiscoveredModelEntry): Int {
            val lower = entry.id.lowercase()
            var s = 0
            if (preferVision && isLikelyVisionModelId(lower)) s += 120
            if (lower.contains("flash")) s += 40
            if (lower.contains("mini")) s += 35
            if (lower.contains("luna")) s += 32
            if (lower.contains("turbo") || lower.contains("chat")) s += 25
            if (lower.contains("max") || lower.contains("pro") || lower.contains("sonnet")) s += 15
            if (lower.contains(":free")) s += 5
            if (lower.contains("preview")) s -= 5
            return s
        }

        // 2. Family / vendor match (respecting vision preference when multimodal models are available)
        if (hint.isNotBlank() && !hint.equals("default", true) && !hint.equals("auto", true)) {
            val familyMatches = eligible
                .filter { entry ->
                    val matchesHint = entry.id.lowercase().startsWith("$hint/") ||
                        entry.ownedBy.equals(hint, ignoreCase = true) ||
                        entry.id.contains(hint, ignoreCase = true) ||
                        (hint == "openai" && entry.id.lowercase().contains("gpt"))
                    val visionOk = !preferVision || isLikelyVisionModelId(entry.id) || !hasAnyVisionCandidate
                    matchesHint && visionOk
                }
                .sortedByDescending { scoreChatModel(it) }
            val familyLimit = if (preferDiversity) 2 else familyMatches.size
            familyMatches.take(familyLimit).forEach { addId(it.id) }
        }

        // 3. Remaining models ranked by vendor diversity first (with vision models first on multimodal requests)
        val remainingPool = eligible
            .filter { it.id !in seen }
            .sortedByDescending { scoreChatModel(it) }
        val poolForRounds = if (preferVision && hasAnyVisionCandidate) {
            remainingPool.filter { isLikelyVisionModelId(it.id) }
        } else {
            remainingPool
        }
        val byVendor = poolForRounds.groupBy { it.vendorKey }

        if (preferDiversity) {
            // Round 1: top 1 representative per vendor
            byVendor.values.forEach { list ->
                list.firstOrNull()?.let { addId(it.id) }
            }
            // Round 2: second representative per vendor if capacity remains
            byVendor.values.forEach { list ->
                list.getOrNull(1)?.let { addId(it.id) }
            }
        }
        eligible.filter { it.id !in seen }
            .sortedByDescending { scoreChatModel(it) }
            .forEach { addId(it.id) }

        return ordered
    }

    private fun isNonChatModelId(id: String): Boolean {
        val lower = id.lowercase()
        return lower.contains("whisper") ||
            lower.contains("tts") ||
            lower.contains("dall-e") ||
            lower.contains("embedding") ||
            lower.contains("moderation") ||
            lower.contains("rerank") ||
            lower.contains("imagen") ||
            lower.contains("sora") ||
            lower.contains("transcribe") ||
            lower.contains("realtime")
    }

    private fun isCompleteJsonObject(raw: String): Boolean = try {
        JSONObject(raw)
        true
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val TAG = "SelfHostedAiClient"
        private const val DISCOVERY_CACHE_TTL_MS = 5 * 60_000L
        private const val MAX_HISTORY_CONTEXT_CHARS = 16_000
        private const val MAX_DISCOVERY_CANDIDATES = 24
        private const val MAX_MODEL_RECOVERY_ATTEMPTS = 24
        private const val MAX_VISION_RECOVERY_ATTEMPTS = 3
        private val TRANSIENT_HTTP_CODES = setOf(429, 502, 503, 504)
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultPooledClient(): OkHttpClient = OkHttpClient.Builder()
            .connectionPool(okhttp3.ConnectionPool(5, 5, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
