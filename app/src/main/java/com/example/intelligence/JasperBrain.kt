package com.example.intelligence

import android.graphics.Bitmap
import android.util.Log
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.local.ServerEndpointConfig
import com.example.data.model.AttachmentInfo
import com.example.data.model.Citation
import com.example.data.model.Conciseness
import com.example.data.model.UserSettingsRecord
import com.example.files.DocumentProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

sealed interface BrainStreamEvent {
    data class Status(val text: String) : BrainStreamEvent
    data class TokenChunk(val fullTextSoFar: String, val engineMode: String) : BrainStreamEvent
    data class Completed(
        val finalText: String,
        val engineMode: String,
        val citations: List<Citation>,
        val memoryProposal: String? = null
    ) : BrainStreamEvent
    data class Failed(val errorMessage: String) : BrainStreamEvent
}

enum class RoutingPreference {
    ONLINE_PRIMARY,
    OFFLINE_COOLDOWN_FALLBACK,
    OFFLINE_ONLY
}

class JasperBrain(
    private val inputEngine: InputUnderstandingEngine,
    private val toolRegistry: ToolRegistry,
    private val localLlmEngine: LocalLlmEngine,
    private val fallbackEngine: FallbackReasoningEngine,
    private val cloudAiEngine: CloudAiEngine? = null,
    private val documentProcessor: DocumentProcessor? = null,
    private val onlineRouterOverride: OnlineProviderRouter? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val diagnostics: AiPerformanceDiagnostics = AiPerformanceDiagnostics.shared,
    private val selfHostedAiClient: SelfHostedAiClient? = null
) {
    private val onlineRouter: OnlineProviderRouter? =
        onlineRouterOverride ?: cloudAiEngine?.let {
            OnlineProviderRouter.createDefault(
                cloudAiEngine = it,
                selfHostedAiClient = selfHostedAiClient ?: SelfHostedAiClient(),
                toolRegistry = toolRegistry
            )
        }

    private val consecutiveOnlineFailures = AtomicInteger(0)
    private val offlineCooldownUntilMs = AtomicLong(0L)

    fun currentRoutingPreference(isOnline: Boolean, hasReadyLocalModel: Boolean): RoutingPreference {
        if (!isOnline || onlineRouter == null) return RoutingPreference.OFFLINE_ONLY
        val now = clockMillis()
        return if (hasReadyLocalModel && offlineCooldownUntilMs.get() > now) {
            RoutingPreference.OFFLINE_COOLDOWN_FALLBACK
        } else {
            RoutingPreference.ONLINE_PRIMARY
        }
    }

    fun resetRoutingCooldown() {
        consecutiveOnlineFailures.set(0)
        offlineCooldownUntilMs.set(0L)
        onlineRouter?.resetCooldowns()
    }

    private fun recordOnlineSuccess() {
        consecutiveOnlineFailures.set(0)
        offlineCooldownUntilMs.set(0L)
    }

    private fun recordOnlineFailure() {
        val count = consecutiveOnlineFailures.incrementAndGet()
        if (count >= HYSTERESIS_FAILURE_THRESHOLD) {
            offlineCooldownUntilMs.set(clockMillis() + ROUTING_HYSTERESIS_COOLDOWN_MS)
        }
    }

    fun processMessageStream(
        userId: String,
        userInput: String,
        conversationHistory: List<LocalMessageEntity>,
        memories: List<LocalMemoryEntity>,
        attachedDocs: List<SavedDocumentEntity>,
        activeModel: DownloadedModelEntity? = null,
        settings: UserSettingsRecord,
        isOnline: Boolean,
        attachments: List<AttachmentInfo> = emptyList(),
        serverConfig: ServerEndpointConfig = ServerEndpointConfig(),
        priorDiscussionContext: String = "",
        forceOnlineRetry: Boolean = false,
        fallbackOfflineModels: List<DownloadedModelEntity> = emptyList()
    ): Flow<BrainStreamEvent> = flow {
        val streamTerminalEmitted = java.util.concurrent.atomic.AtomicBoolean(false)
        suspend fun emitTokenSafe(fullTextSoFar: String, engineMode: String) {
            if (streamTerminalEmitted.get()) {
                diagnostics.recordPostCompletionChunkBlocked("jasper_brain")
                return
            }
            emit(BrainStreamEvent.TokenChunk(fullTextSoFar, engineMode))
        }
        suspend fun emitCompletedOnce(event: BrainStreamEvent.Completed) {
            if (streamTerminalEmitted.compareAndSet(false, true)) {
                emit(event)
            } else {
                diagnostics.recordDuplicateBlocked("brain_duplicate_completed")
            }
        }
        suspend fun emitFailedOnce(errorMessage: String) {
            if (streamTerminalEmitted.compareAndSet(false, true)) {
                emit(BrainStreamEvent.Failed(errorMessage))
            } else {
                diagnostics.recordDuplicateBlocked("brain_duplicate_failed")
            }
        }

        emit(BrainStreamEvent.Status("Thinking..."))

        if (forceOnlineRetry) {
            resetRoutingCooldown()
        }

        // Filter out previous error messages & trailing duplicate of the just-persisted user turn
        val cleanHistory = conversationHistory
            .filter { !it.errorFlag && it.engineMode != "Error" && it.content.isNotBlank() }

        val priorHistory = if (
            cleanHistory.isNotEmpty() &&
            cleanHistory.last().role == "user" &&
            cleanHistory.last().content.trim() == userInput.trim()
        ) {
            cleanHistory.dropLast(1)
        } else {
            cleanHistory
        }

        // Confidentiality & prompt-protection check across all modes and accounts
        val probeCategory = ResponseBehaviorPolicy.detectConfidentialityProbe(userInput)
        if (probeCategory != null) {
            val reply = ResponseBehaviorPolicy.buildConfidentialResponse(
                category = probeCategory,
                userInput = userInput,
                turnSeed = priorHistory.size
            )
            emitCompletedOnce(
                BrainStreamEvent.Completed(
                    finalText = reply,
                    engineMode = "Standard",
                    citations = emptyList(),
                    memoryProposal = null
                )
            )
            return@flow
        }

        val imageAttachments = attachments.filter { it.isImage }
        val understood = inputEngine.analyze(
            input = userInput,
            hasAttachedOrSavedDocs = attachedDocs.isNotEmpty(),
            hasAttachedImages = imageAttachments.isNotEmpty()
        )

        // Layer A: Short-term memory (current conversation window + earlier-turn summary)
        val recentMessages = priorHistory.takeLast(10)
        val olderMessages = if (priorHistory.size > 10) {
            priorHistory.dropLast(10)
        } else emptyList()
        val olderSummary = summarizeOlderTurns(olderMessages)

        // Layer C: Retrieval memory (semantic/relevance scoring + deduplication)
        val relevantMemories = if (settings.memoryEnabled) {
            selectRelevantMemories(
                memories = memories,
                entities = understood.entities,
                userInput = userInput,
                boostSummaries = understood.referencesEarlierConversation
            )
        } else emptyList()

        val memoryProposal = if (
            understood.intent == TaskIntent.MEMORY_COMMAND &&
            !understood.containsSensitiveSecret &&
            settings.memoryEnabled &&
            !understood.memoryCandidate.isNullOrBlank()
        ) {
            understood.memoryCandidate
        } else null

        // 1. Multimodal image understanding (strictly requires online vision model; never fake with text-only local GGUF)
        if (understood.intent == TaskIntent.IMAGE_ANALYSIS) {
            emit(BrainStreamEvent.Status("Inspecting image..."))
            val processor = documentProcessor
            if (processor == null) {
                emitFailedOnce("Image inspection is unavailable right now.")
                return@flow
            }
            val decodedBitmaps = mutableListOf<Bitmap>()
            var lastDecodeError: Throwable? = null
            try {
                for (att in imageAttachments) {
                    val res = processor.loadImageBitmapForModel(att)
                    res.onSuccess { decodedBitmaps += it }
                    res.onFailure { lastDecodeError = it }
                }
                if (decodedBitmaps.isEmpty()) {
                    val msg = lastDecodeError?.let { CloudAiEngine.sanitizeServiceError(it) }
                        ?: "Could not open the attached image. Please re-attach it and try again."
                    emitFailedOnce(msg)
                    return@flow
                }
                if (!isOnline || onlineRouter == null) {
                    emitFailedOnce("Visual image analysis requires an internet connection. Reconnect and tap Retry.")
                    return@flow
                }

                emit(BrainStreamEvent.Status("Analyzing visual details..."))
                var latestText = ""
                var latestEngine = "Standard"
                onlineRouter.streamWithFailover(
                    OnlineAiRequest(
                        userInput = userInput,
                        priorHistory = priorHistory,
                        imageBitmaps = decodedBitmaps,
                        attachedDocs = attachedDocs,
                        relevantMemories = relevantMemories,
                        referenceContext = "",
                        settings = settings,
                        serverConfig = serverConfig,
                        forceBypassCooldown = forceOnlineRetry,
                        taskIntent = understood.intent
                    )
                ).collect { chunk ->
                    latestText = chunk.textSoFar
                    latestEngine = chunk.engineMode
                    emitTokenSafe(latestText, latestEngine)
                }

                val sanitized = ResponseBehaviorPolicy.sanitizeModelOutput(latestText)
                if (sanitized.isNotBlank() && !ResponseBehaviorPolicy.isMalformedOrRepetitive(sanitized)) {
                    recordOnlineSuccess()
                    emitCompletedOnce(
                        BrainStreamEvent.Completed(
                            finalText = sanitized,
                            engineMode = latestEngine,
                            citations = emptyList(),
                            memoryProposal = memoryProposal
                        )
                    )
                } else {
                    emitFailedOnce("Jasper couldn't generate a clear answer for this image. Tap Retry to try again.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitFailedOnce(CloudAiEngine.sanitizeServiceError(e))
            } finally {
                decodedBitmaps.forEach { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
            return@flow
        }

        // 2. Deterministic tools handle exact calculations, conversions, dates, weather, and explicit memory saves
        if (understood.intent in listOf(
                TaskIntent.MATH_CALCULATION,
                TaskIntent.UNIT_CONVERSION,
                TaskIntent.DATE_TIME,
                TaskIntent.WEATHER,
                TaskIntent.MEMORY_COMMAND
            )
        ) {
            val statusText = when (understood.intent) {
                TaskIntent.MATH_CALCULATION -> "Calculating..."
                TaskIntent.UNIT_CONVERSION -> "Converting units..."
                TaskIntent.DATE_TIME -> "Checking calendar..."
                TaskIntent.WEATHER -> "Checking weather..."
                TaskIntent.MEMORY_COMMAND -> "Updating preferences..."
                else -> "Working on it..."
            }
            emit(BrainStreamEvent.Status(statusText))
            val fb = fallbackEngine.respond(
                userId = userId,
                understood = understood,
                recentMessages = recentMessages,
                olderSummary = olderSummary,
                relevantMemories = relevantMemories,
                attachedDocs = attachedDocs,
                settings = settings,
                isOnline = isOnline,
                priorDiscussionSummary = priorDiscussionContext
            )
            emitCompletedOnce(
                BrainStreamEvent.Completed(
                    finalText = fb.markdownText,
                    engineMode = "Standard",
                    citations = fb.citations,
                    memoryProposal = memoryProposal
                )
            )
            return@flow
        }

        val orderedOfflineCandidates = buildList {
            activeModel?.let { add(it) }
            fallbackOfflineModels.forEach { candidate ->
                if (none { it.modelId == candidate.modelId }) {
                    add(candidate)
                }
            }
        }.filter { it.verified && LocalLlmEngine.validateGgufFile(File(it.localPath)) }

        val notesContext = if (understood.intent == TaskIntent.NOTE_ACTION) {
            toolRegistry.executeNotesSearch(userId, understood.originalText).outputText
        } else ""

        val earlierContextBlock = if (understood.referencesEarlierConversation && priorDiscussionContext.isNotBlank()) {
            "Earlier discussion context:\n$priorDiscussionContext"
        } else ""

        val routingPref = currentRoutingPreference(
            isOnline = isOnline,
            hasReadyLocalModel = orderedOfflineCandidates.isNotEmpty()
        )

        // 3. Online Primary AI Path (skipped temporarily only during short hysteresis cooldown after repeated failures)
        if (routingPref == RoutingPreference.ONLINE_PRIMARY && isOnline && onlineRouter != null) {
            val retrievedCitations = mutableListOf<Citation>()
            val explicitSourcesRequested = FallbackReasoningEngine.userRequestedSources(userInput)
            val needsReferenceLookup = settings.webKnowledgeEnabled &&
                (understood.intent == TaskIntent.RESEARCH_REPORT || explicitSourcesRequested)

            val referenceContext = if (needsReferenceLookup) {
                emit(BrainStreamEvent.Status("Checking references..."))
                val kRes = toolRegistry.executeKnowledgeSearch(
                    userId = userId,
                    query = understood.originalText,
                    allowOnline = true,
                    isOnline = true,
                    preferDocs = understood.intent == TaskIntent.CODING_HELP
                )
                if (kRes.success) {
                    retrievedCitations.addAll(kRes.citations)
                    kRes.outputText
                } else ""
            } else ""

            val combinedRef = listOf(referenceContext, notesContext, earlierContextBlock, olderSummary)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")

            emit(BrainStreamEvent.Status("Thinking..."))

            var latestText = ""
            var latestEngine = "Standard"
            var emittedOnlineTokens = false
            val providerCitations = mutableListOf<Citation>()

            try {
                onlineRouter.streamWithFailover(
                    OnlineAiRequest(
                        userInput = userInput,
                        priorHistory = priorHistory,
                        imageBitmaps = emptyList(),
                        attachedDocs = attachedDocs,
                        relevantMemories = relevantMemories,
                        referenceContext = combinedRef,
                        settings = settings,
                        serverConfig = serverConfig,
                        forceBypassCooldown = forceOnlineRetry,
                        taskIntent = understood.intent
                    )
                ).collect { chunk ->
                    emittedOnlineTokens = true
                    latestText = chunk.textSoFar
                    latestEngine = chunk.engineMode
                    if (chunk.citations.isNotEmpty()) {
                        providerCitations.clear()
                        providerCitations.addAll(chunk.citations)
                    }
                    emitTokenSafe(latestText, latestEngine)
                }

                val finalClean = ResponseBehaviorPolicy.sanitizeModelOutput(latestText)
                if (finalClean.isNotBlank() && !ResponseBehaviorPolicy.isMalformedOrRepetitive(finalClean)) {
                    recordOnlineSuccess()
                    val finalCitations = when {
                        !settings.citationsEnabled -> emptyList()
                        providerCitations.isNotEmpty() -> providerCitations.toList()
                        understood.intent == TaskIntent.RESEARCH_REPORT || explicitSourcesRequested -> retrievedCitations
                        else -> emptyList()
                    }
                    emitCompletedOnce(
                        BrainStreamEvent.Completed(
                            finalText = finalClean,
                            engineMode = latestEngine,
                            citations = finalCitations,
                            memoryProposal = memoryProposal
                        )
                    )
                    return@flow
                } else if (!emittedOnlineTokens) {
                    recordOnlineFailure()
                    if (orderedOfflineCandidates.isNotEmpty()) {
                        emit(BrainStreamEvent.Status("Preparing offline reply..."))
                        val switched = tryOfflineModelsWithFallback(
                            candidates = orderedOfflineCandidates,
                            userInput = userInput,
                            priorHistory = priorHistory,
                            attachedDocs = attachedDocs,
                            relevantMemories = relevantMemories,
                            referenceContext = combinedRef,
                            settings = settings,
                            citations = emptyList(),
                            memoryProposal = memoryProposal,
                            taskIntent = understood.intent,
                            streamTerminalEmitted = streamTerminalEmitted
                        )
                        if (switched || streamTerminalEmitted.get()) return@flow
                    }
                }
                emitFailedOnce("Your response could not be generated cleanly. Your message is still saved—tap Retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errorKind = CloudAiEngine.classifyServiceError(e)
                val nonFallbackFatal = errorKind == AiErrorKind.AUTH_EXPIRED ||
                    errorKind == AiErrorKind.INVALID_ATTACHMENT
                if (!emittedOnlineTokens && !nonFallbackFatal) {
                    recordOnlineFailure()
                }
                // Fail over cleanly to downloaded local model (Priority 4) when zero online tokens have streamed
                if (!emittedOnlineTokens && !nonFallbackFatal && orderedOfflineCandidates.isNotEmpty()) {
                    emit(BrainStreamEvent.Status("Preparing offline reply..."))
                    val switched = tryOfflineModelsWithFallback(
                        candidates = orderedOfflineCandidates,
                        userInput = userInput,
                        priorHistory = priorHistory,
                        attachedDocs = attachedDocs,
                        relevantMemories = relevantMemories,
                        referenceContext = combinedRef,
                        settings = settings,
                        citations = emptyList(),
                        memoryProposal = memoryProposal,
                        taskIntent = understood.intent,
                        streamTerminalEmitted = streamTerminalEmitted
                    )
                    if (switched || streamTerminalEmitted.get()) return@flow
                }
                // For direct conversational utility (greetings, "Bhai tum kaise ho?", recall, simplify),
                // respond warmly without exposing an error card even if no offline model is installed.
                if (!emittedOnlineTokens && !nonFallbackFatal &&
                    FallbackReasoningEngine.isDirectConversationalUtility(understood)
                ) {
                    val fb = fallbackEngine.respond(
                        userId = userId,
                        understood = understood,
                        recentMessages = recentMessages,
                        olderSummary = olderSummary,
                        relevantMemories = relevantMemories,
                        attachedDocs = attachedDocs,
                        settings = settings,
                        isOnline = false,
                        priorDiscussionSummary = priorDiscussionContext
                    )
                    emitCompletedOnce(
                        BrainStreamEvent.Completed(
                            finalText = fb.markdownText,
                            engineMode = "Standard",
                            citations = fb.citations,
                            memoryProposal = memoryProposal
                        )
                    )
                    return@flow
                }
                emitFailedOnce(CloudAiEngine.sanitizeServiceError(e))
            }
            return@flow
        }

        // 4. Offline Local Model Path (strictly device-local; never hits online APIs)
        val offlineRefContext = listOf(notesContext, earlierContextBlock, olderSummary)
            .filter { it.isNotBlank() }
            .joinToString("\n\n")

        if (orderedOfflineCandidates.isNotEmpty()) {
            val handledOffline = tryOfflineModelsWithFallback(
                candidates = orderedOfflineCandidates,
                userInput = userInput,
                priorHistory = priorHistory,
                attachedDocs = attachedDocs,
                relevantMemories = relevantMemories,
                referenceContext = offlineRefContext,
                settings = settings,
                citations = emptyList(),
                memoryProposal = memoryProposal,
                taskIntent = understood.intent,
                streamTerminalEmitted = streamTerminalEmitted
            )
            if (handledOffline || streamTerminalEmitted.get()) return@flow
        }

        // 5. Offline Deterministic Fallback Path (strictly offline cache, tools & local docs; never touches network)
        when {
            understood.needsExternalKnowledge -> emit(BrainStreamEvent.Status("Checking saved references..."))
            understood.intent == TaskIntent.DOCUMENT_ANALYSIS -> emit(BrainStreamEvent.Status("Reading document..."))
            else -> emit(BrainStreamEvent.Status("Preparing response..."))
        }

        val fb = fallbackEngine.respond(
            userId = userId,
            understood = understood,
            recentMessages = recentMessages,
            olderSummary = olderSummary,
            relevantMemories = relevantMemories,
            attachedDocs = attachedDocs,
            settings = settings,
            isOnline = false,
            priorDiscussionSummary = priorDiscussionContext
        )
        emitCompletedOnce(
            BrainStreamEvent.Completed(
                finalText = fb.markdownText,
                engineMode = "Standard",
                citations = fb.citations,
                memoryProposal = memoryProposal
            )
        )
    }

    private suspend fun FlowCollector<BrainStreamEvent>.tryOfflineModelsWithFallback(
        candidates: List<DownloadedModelEntity>,
        userInput: String,
        priorHistory: List<LocalMessageEntity>,
        attachedDocs: List<SavedDocumentEntity>,
        relevantMemories: List<LocalMemoryEntity>,
        referenceContext: String,
        settings: UserSettingsRecord,
        citations: List<Citation>,
        memoryProposal: String?,
        taskIntent: TaskIntent,
        streamTerminalEmitted: java.util.concurrent.atomic.AtomicBoolean
    ): Boolean {
        val emittedAnyChunk = java.util.concurrent.atomic.AtomicBoolean(false)
        for ((index, model) in candidates.withIndex()) {
            if (streamTerminalEmitted.get() || emittedAnyChunk.get()) {
                return false
            }
            if (index > 0) {
                emit(BrainStreamEvent.Status("Preparing response..."))
                localLlmEngine.unloadModel()
            }
            val succeeded = tryLocalModelInference(
                model = model,
                userInput = userInput,
                priorHistory = priorHistory,
                attachedDocs = attachedDocs,
                relevantMemories = relevantMemories,
                referenceContext = referenceContext,
                settings = settings,
                citations = citations,
                memoryProposal = memoryProposal,
                taskIntent = taskIntent,
                streamTerminalEmitted = streamTerminalEmitted,
                emittedAnyChunk = emittedAnyChunk
            )
            if (succeeded) return true
        }
        return false
    }

    private suspend fun FlowCollector<BrainStreamEvent>.tryLocalModelInference(
        model: DownloadedModelEntity,
        userInput: String,
        priorHistory: List<LocalMessageEntity>,
        attachedDocs: List<SavedDocumentEntity>,
        relevantMemories: List<LocalMemoryEntity>,
        referenceContext: String,
        settings: UserSettingsRecord,
        citations: List<Citation>,
        memoryProposal: String?,
        taskIntent: TaskIntent,
        streamTerminalEmitted: java.util.concurrent.atomic.AtomicBoolean,
        emittedAnyChunk: java.util.concurrent.atomic.AtomicBoolean
    ): Boolean {
        if (!localLlmEngine.isModelLoaded(model.modelId)) {
            emit(BrainStreamEvent.Status("Thinking..."))
            val loadRes = localLlmEngine.loadModel(
                modelId = model.modelId,
                modelPath = model.localPath,
                minRamMb = model.minRamMb,
                displayName = model.displayName
            )
            if (loadRes.isFailure) {
                Log.w(TAG, "Local model load failed (${model.modelId}): ${loadRes.exceptionOrNull()?.message}")
                return false
            }
        }

        val engineModeLabel = if (model.modelId == LocalModelManager.QWEN3_MODEL_ID) {
            ENGINE_MODE_OFFLINE_QWEN3
        } else {
            "Offline ${model.displayName}"
        }

        emit(BrainStreamEvent.Status("Drafting response..."))
        val useNoThinkDirective = LocalLlmEngine.isQwen3Family(model.modelId, model.displayName)
        val isTier1 = model.minRamMb <= 2900L
        val (systemPrompt, userPrompt) = LocalLlmEngine.buildLocalPrompts(
            userInput = userInput,
            priorHistory = priorHistory,
            attachedDocs = attachedDocs,
            relevantMemories = relevantMemories,
            referenceContext = referenceContext,
            settings = settings,
            useNoThinkDirective = useNoThinkDirective,
            memoryPressure = localLlmEngine.currentMemoryPressure(),
            contextSize = localLlmEngine.currentContextSize(),
            isTier1Lightweight = isTier1
        )
        val adaptiveMaxTokens = LocalLlmEngine.recommendedMaxTokens(
            userInput = userInput,
            intent = taskIntent,
            conciseness = Conciseness.fromWire(settings.conciseness)
        )
        val adaptiveTimeoutMs = when {
            taskIntent == TaskIntent.CONVERSATIONAL && userInput.length <= 120 -> 25_000L
            Conciseness.fromWire(settings.conciseness) == Conciseness.CONCISE -> 28_000L
            else -> LocalLlmEngine.DEFAULT_INFERENCE_TIMEOUT_MS
        }

        var latestText = ""
        return try {
            localLlmEngine.generateStreaming(
                prompt = userPrompt,
                temperature = 0.62f,
                topK = 40,
                systemPrompt = systemPrompt,
                maxTokens = adaptiveMaxTokens,
                inferenceTimeoutMs = adaptiveTimeoutMs,
                userQueryHint = userInput
            ).collect { chunk ->
                if (streamTerminalEmitted.get()) {
                    diagnostics.recordPostCompletionChunkBlocked("brain_local_token")
                    return@collect
                }
                emittedAnyChunk.set(true)
                latestText = chunk
                emit(BrainStreamEvent.TokenChunk(chunk, engineModeLabel))
            }

            val clean = ResponseBehaviorPolicy.sanitizeModelOutput(latestText)
            if (clean.isNotBlank() && !ResponseBehaviorPolicy.isMalformedOrRepetitive(clean)) {
                if (streamTerminalEmitted.compareAndSet(false, true)) {
                    emit(
                        BrainStreamEvent.Completed(
                            finalText = clean,
                            engineMode = engineModeLabel,
                            citations = citations,
                            memoryProposal = memoryProposal
                        )
                    )
                } else {
                    diagnostics.recordDuplicateBlocked("brain_local_completed")
                }
                true
            } else {
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Local model generation failed (${model.modelId}): ${t.message}")
            localLlmEngine.unloadModel()
            false
        }
    }

    internal fun summarizeOlderTurns(older: List<LocalMessageEntity>): String {
        val usable = older.filter { !it.errorFlag && it.engineMode != "Error" && it.content.isNotBlank() }
        if (usable.isEmpty()) return ""
        val userTopics = usable.filter { it.role == "user" }.takeLast(4).map {
            it.content.replace(WHITESPACE_REGEX, " ").take(100)
        }
        return if (userTopics.isEmpty()) "" else "Earlier topics in this chat: ${userTopics.joinToString(" | ")}"
    }

    internal fun selectRelevantMemories(
        memories: List<LocalMemoryEntity>,
        entities: List<String>,
        userInput: String,
        boostSummaries: Boolean = false
    ): List<LocalMemoryEntity> {
        if (memories.isEmpty()) return emptyList()
        val queryTokens = (entities + inputEngine.extractKeywords(userInput))
            .map { it.lowercase() }
            .distinct()
        val queryBigrams = charBigrams(userInput.lowercase())
        val now = System.currentTimeMillis()
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L

        val scored = memories.map { mem ->
            val haystack = "${mem.content} ${mem.keywords}".lowercase()
            val memTokens = inputEngine.extractKeywords(haystack).toSet()

            val exactHits = queryTokens.count { q ->
                haystack.contains(q)
            }
            val stemHits = queryTokens.count { q ->
                q.length >= 4 && memTokens.any { mt ->
                    val prefixLen = min(4, min(mt.length, q.length))
                    mt.startsWith(q.take(prefixLen)) || q.startsWith(mt.take(prefixLen))
                }
            }
            val memBigrams = charBigrams(haystack)
            val bigramSim = jaccard(queryBigrams, memBigrams)
            val bigramScore = (bigramSim * 12.0).toInt()

            val typeBoost = when (mem.type.lowercase()) {
                "preference", "communication" -> 5
                "project" -> if (boostSummaries) 10 else 4
                "summary" -> if (boostSummaries) 12 else 2
                else -> 1
            }
            val recencyBoost = if (now - mem.updatedAtMillis <= sevenDaysMs) 3 else 0
            val totalScore = (exactHits * 6) + (stemHits * 2) + bigramScore + typeBoost + recencyBoost
            mem to totalScore
        }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<LocalMemoryEntity, Int>> { it.second }
                    .thenByDescending { it.first.updatedAtMillis }
            )

        // Semantic deduplication so redundant memories do not waste prompt budget
        val selected = mutableListOf<LocalMemoryEntity>()
        val selectedTokenSets = mutableListOf<Set<String>>()
        for ((mem, _) in scored) {
            if (selected.any { it.id == mem.id }) continue
            val tokens = inputEngine.extractKeywords(mem.content).toSet()
            val isDuplicate = tokens.isNotEmpty() && selectedTokenSets.any { prev ->
                jaccard(tokens, prev) >= 0.68
            }
            if (!isDuplicate) {
                selected.add(mem)
                selectedTokenSets.add(tokens)
            }
            if (selected.size >= 6) break
        }
        return selected
    }

    private fun charBigrams(text: String): Set<String> {
        val normalized = text.replace(WHITESPACE_REGEX, " ").trim()
        if (normalized.length < 2) return emptySet()
        return (0 until normalized.length - 1)
            .map { normalized.substring(it, it + 2) }
            .toSet()
    }

    private fun <T> jaccard(a: Set<T>, b: Set<T>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.intersect(b).size.toDouble()
        val union = (a.size + b.size - inter)
        return if (union <= 0.0) 0.0 else inter / union
    }

    companion object {
        private const val TAG = "JasperBrain"
        const val ENGINE_MODE_OFFLINE_QWEN3 = "Offline Qwen3"
        private const val HYSTERESIS_FAILURE_THRESHOLD = 2
        private const val ROUTING_HYSTERESIS_COOLDOWN_MS = 30_000L
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
