package com.example.intelligence

import com.example.data.local.DownloadedModelEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.Citation
import com.example.data.model.Conciseness
import com.example.data.model.ResponseStyle
import com.example.data.model.UserSettingsRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach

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

class JasperBrain(
    private val inputEngine: InputUnderstandingEngine,
    private val toolRegistry: ToolRegistry,
    private val localLlmEngine: LocalLlmEngine,
    private val fallbackEngine: FallbackReasoningEngine
) {
    fun processMessageStream(
        userId: String,
        userInput: String,
        conversationHistory: List<LocalMessageEntity>,
        memories: List<LocalMemoryEntity>,
        attachedDocs: List<SavedDocumentEntity>,
        activeModel: DownloadedModelEntity?,
        settings: UserSettingsRecord,
        isOnline: Boolean
    ): Flow<BrainStreamEvent> = flow {
        emit(BrainStreamEvent.Status("Understanding request..."))
        val understood = inputEngine.analyze(
            input = userInput,
            hasAttachedOrSavedDocs = attachedDocs.isNotEmpty()
        )

        // Sliding window context + compact older summary (keeps prompt lean and isolated)
        val recentMessages = conversationHistory.takeLast(6)
        val olderMessages = if (conversationHistory.size > 6) {
            conversationHistory.dropLast(6)
        } else emptyList()
        val olderSummary = summarizeOlderTurns(olderMessages)

        // Relevant account-specific memories
        val relevantMemories = if (settings.memoryEnabled) {
            selectRelevantMemories(memories, understood.entities)
        } else emptyList()

        // Propose memory save if explicit request
        val memoryProposal = if (
            understood.intent == TaskIntent.MEMORY_COMMAND &&
            !understood.containsSensitiveSecret &&
            settings.memoryEnabled &&
            !understood.memoryCandidate.isNullOrBlank()
        ) {
            understood.memoryCandidate
        } else null

        // Check if deterministic tool should always compute exact facts first (math, unit, date, weather)
        if (understood.intent in listOf(
                TaskIntent.MATH_CALCULATION,
                TaskIntent.UNIT_CONVERSION,
                TaskIntent.DATE_TIME,
                TaskIntent.WEATHER,
                TaskIntent.MEMORY_COMMAND
            )
        ) {
            emit(BrainStreamEvent.Status("Running ${understood.suggestedTools.firstOrNull() ?: "tool"}..."))
            val fb = fallbackEngine.respond(
                userId = userId,
                understood = understood,
                recentMessages = recentMessages,
                olderSummary = olderSummary,
                relevantMemories = relevantMemories,
                attachedDocs = attachedDocs,
                settings = settings,
                isOnline = isOnline
            )
            emit(
                BrainStreamEvent.Completed(
                    finalText = fb.markdownText,
                    engineMode = "Tool + Fallback Engine",
                    citations = fb.citations,
                    memoryProposal = memoryProposal
                )
            )
            return@flow
        }

        // If a local LLM model is selected, attempt real on-device inference
        if (activeModel != null) {
            emit(BrainStreamEvent.Status("Loading ${activeModel.displayName}..."))
            val loadRes = localLlmEngine.loadModel(activeModel.modelId, activeModel.localPath)
            if (loadRes.isSuccess) {
                val retrievedCitations = mutableListOf<Citation>()
                val knowledgeContext = if (understood.needsExternalKnowledge) {
                    emit(BrainStreamEvent.Status("Retrieving public knowledge..."))
                    val kRes = toolRegistry.executeKnowledgeSearch(
                        query = understood.originalText,
                        allowOnline = settings.webKnowledgeEnabled,
                        isOnline = isOnline,
                        preferDocs = understood.intent == TaskIntent.CODING_HELP
                    )
                    retrievedCitations.addAll(kRes.citations)
                    if (kRes.success) kRes.outputText else ""
                } else ""

                val docContext = if (attachedDocs.isNotEmpty()) {
                    attachedDocs.joinToString("\n\n") { doc ->
                        "Document '${doc.name}':\n${doc.extractedText.take(1500)}"
                    }
                } else ""

                val prompt = buildLlmPrompt(
                    userInput = userInput,
                    recentMessages = recentMessages,
                    olderSummary = olderSummary,
                    relevantMemories = relevantMemories,
                    knowledgeContext = knowledgeContext,
                    docContext = docContext,
                    settings = settings
                )

                val engineLabel = "Local LLM (${activeModel.displayName})"
                emit(BrainStreamEvent.Status("Generating on-device response..."))
                var latestText = ""
                var streamFailed: Throwable? = null

                localLlmEngine.generateStreaming(prompt)
                    .onEach { chunk ->
                        latestText = chunk
                        emit(BrainStreamEvent.TokenChunk(chunk, engineLabel))
                    }
                    .catch { err -> streamFailed = err }
                    .collect { }

                if (streamFailed == null && latestText.isNotBlank()) {
                    emit(
                        BrainStreamEvent.Completed(
                            finalText = latestText.trim(),
                            engineMode = engineLabel,
                            citations = if (settings.citationsEnabled) retrievedCitations else emptyList(),
                            memoryProposal = memoryProposal
                        )
                    )
                    return@flow
                } else {
                    // Honest fallback after local LLM inference error
                    val reason = streamFailed?.localizedMessage ?: "Model returned empty output"
                    emit(BrainStreamEvent.Status("Local model unavailable ($reason); switching to Fallback Engine..."))
                    val fb = fallbackEngine.respond(
                        userId = userId,
                        understood = understood,
                        recentMessages = recentMessages,
                        olderSummary = olderSummary,
                        relevantMemories = relevantMemories,
                        attachedDocs = attachedDocs,
                        settings = settings,
                        isOnline = isOnline
                    )
                    val note = "> **Note:** Local model `${activeModel.displayName}` could not complete inference ($reason). Showing verified Fallback Engine output.\n\n"
                    emit(
                        BrainStreamEvent.Completed(
                            finalText = note + fb.markdownText,
                            engineMode = "Fallback Engine (Model Recovery)",
                            citations = fb.citations,
                            memoryProposal = memoryProposal
                        )
                    )
                    return@flow
                }
            } else {
                val loadErr = loadRes.exceptionOrNull()?.localizedMessage ?: "Incompatible device/model"
                emit(BrainStreamEvent.Status("Model load skipped ($loadErr); using Fallback Engine..."))
                val fb = fallbackEngine.respond(
                    userId = userId,
                    understood = understood,
                    recentMessages = recentMessages,
                    olderSummary = olderSummary,
                    relevantMemories = relevantMemories,
                    attachedDocs = attachedDocs,
                    settings = settings,
                    isOnline = isOnline
                )
                val note = "> **Local Model Notice:** $loadErr\n\n"
                emit(
                    BrainStreamEvent.Completed(
                        finalText = note + fb.markdownText,
                        engineMode = "Fallback Engine",
                        citations = fb.citations,
                        memoryProposal = memoryProposal
                    )
                )
                return@flow
            }
        }

        // Standard honest Fallback Engine path
        if (understood.needsExternalKnowledge) {
            emit(BrainStreamEvent.Status("Searching free public knowledge sources..."))
        } else if (understood.intent == TaskIntent.DOCUMENT_ANALYSIS) {
            emit(BrainStreamEvent.Status("Analyzing document contents..."))
        } else {
            emit(BrainStreamEvent.Status("Synthesizing response..."))
        }

        val fb = fallbackEngine.respond(
            userId = userId,
            understood = understood,
            recentMessages = recentMessages,
            olderSummary = olderSummary,
            relevantMemories = relevantMemories,
            attachedDocs = attachedDocs,
            settings = settings,
            isOnline = isOnline
        )
        emit(
            BrainStreamEvent.Completed(
                finalText = fb.markdownText,
                engineMode = "Intelligent Fallback Engine",
                citations = fb.citations,
                memoryProposal = memoryProposal
            )
        )
    }

    private fun summarizeOlderTurns(older: List<LocalMessageEntity>): String {
        if (older.isEmpty()) return ""
        val userTopics = older.filter { it.role == "user" }.takeLast(4).map {
            it.content.replace(Regex("\\s+"), " ").take(90)
        }
        return if (userTopics.isEmpty()) "" else "Earlier topics: ${userTopics.joinToString(" | ")}"
    }

    private fun selectRelevantMemories(
        memories: List<LocalMemoryEntity>,
        entities: List<String>
    ): List<LocalMemoryEntity> {
        if (memories.isEmpty()) return emptyList()
        val prefs = memories.filter { it.type == "preference" || it.type == "communication" }
        val topicMatches = if (entities.isEmpty()) emptyList() else {
            memories.filter { mem ->
                val hay = "${mem.content} ${mem.keywords}".lowercase()
                entities.any { hay.contains(it) }
            }
        }
        return (prefs + topicMatches).distinctBy { it.id }.take(4)
    }

    private fun buildLlmPrompt(
        userInput: String,
        recentMessages: List<LocalMessageEntity>,
        olderSummary: String,
        relevantMemories: List<LocalMemoryEntity>,
        knowledgeContext: String,
        docContext: String,
        settings: UserSettingsRecord
    ): String = buildString {
        val style = ResponseStyle.fromWire(settings.responseStyle)
        val conciseness = Conciseness.fromWire(settings.conciseness)
        appendLine("You are Jasper, a calm, friendly, honest personal AI assistant.")
        appendLine("Style: ${style.label} (${style.description}). Conciseness: ${conciseness.label}. Language: ${settings.language}.")
        appendLine("Never invent facts or fake sources. If uncertain, state uncertainty clearly.")
        if (settings.customInstructions.isNotBlank()) {
            appendLine("User instructions: ${settings.customInstructions.take(400)}")
        }
        if (relevantMemories.isNotEmpty()) {
            appendLine("User memories:")
            relevantMemories.forEach { appendLine("- ${it.content}") }
        }
        if (olderSummary.isNotBlank()) {
            appendLine(olderSummary)
        }
        if (knowledgeContext.isNotBlank()) {
            appendLine("Retrieved factual context (cite if used):")
            appendLine(knowledgeContext.take(1400))
        }
        if (docContext.isNotBlank()) {
            appendLine("Attached document context:")
            appendLine(docContext.take(1400))
        }
        if (recentMessages.isNotEmpty()) {
            appendLine("Recent conversation:")
            recentMessages.takeLast(4).forEach { m ->
                appendLine("${m.role}: ${m.content.take(300)}")
            }
        }
        appendLine("user: $userInput")
        append("assistant:")
    }
}
