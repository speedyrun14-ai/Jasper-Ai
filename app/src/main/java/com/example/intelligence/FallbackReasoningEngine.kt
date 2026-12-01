package com.example.intelligence

import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.Citation
import com.example.data.model.Conciseness
import com.example.data.model.ResponseStyle
import com.example.data.model.UserSettingsRecord
import com.example.files.DocumentProcessor

data class FallbackResponse(
    val markdownText: String,
    val citations: List<Citation>,
    val toolSummary: String? = null
)

class FallbackReasoningEngine(
    private val toolRegistry: ToolRegistry,
    private val documentProcessor: DocumentProcessor
) {
    suspend fun respond(
        userId: String,
        understood: UnderstoodInput,
        recentMessages: List<LocalMessageEntity>,
        olderSummary: String,
        relevantMemories: List<LocalMemoryEntity>,
        attachedDocs: List<SavedDocumentEntity>,
        settings: UserSettingsRecord,
        isOnline: Boolean
    ): FallbackResponse {
        ResponseBehaviorPolicy.detectConfidentialityProbe(understood.originalText)?.let { category ->
            return FallbackResponse(
                markdownText = ResponseBehaviorPolicy.buildConfidentialResponse(
                    category = category,
                    userInput = understood.originalText,
                    turnSeed = recentMessages.size
                ),
                citations = emptyList()
            )
        }

        val style = ResponseStyle.fromWire(settings.responseStyle)
        val conciseness = Conciseness.fromWire(settings.conciseness)
        val citations = mutableListOf<Citation>()

        val introPrefix = when (style) {
            ResponseStyle.FRIENDLY -> "Here you go:\n\n"
            ResponseStyle.TECHNICAL -> ""
            ResponseStyle.ACADEMIC -> "Here is a structured overview:\n\n"
            ResponseStyle.BALANCED -> ""
        }

        val coreBody = when (understood.intent) {
            TaskIntent.MATH_CALCULATION -> {
                val expr = understood.mathExpression ?: understood.originalText
                val res = toolRegistry.executeCalculator(expr)
                if (res.success) {
                    "${introPrefix}**Calculation Result**\n\n${res.outputText}"
                } else {
                    "I couldn't evaluate that expression (${res.errorMessage}). Try standard arithmetic such as `(42 * 18) / 3` or `sqrt(144) + 5^2`."
                }
            }

            TaskIntent.UNIT_CONVERSION -> {
                val res = toolRegistry.executeUnitConversion(understood.originalText)
                if (res.success) {
                    "${introPrefix}**Unit Conversion**\n\n${res.outputText}"
                } else {
                    res.errorMessage ?: "I couldn't parse that conversion. Try something like `25 km to miles` or `72 F to C`."
                }
            }

            TaskIntent.DATE_TIME -> {
                val res = toolRegistry.executeDateCalculation(understood.originalText)
                "${introPrefix}**Date & Calendar**\n\n${res.outputText}"
            }

            TaskIntent.WEATHER -> {
                val loc = understood.weatherLocation ?: "London"
                val res = toolRegistry.executeWeatherLookup(
                    location = loc,
                    allowOnline = settings.webKnowledgeEnabled,
                    isOnline = isOnline
                )
                citations.addAll(res.citations)
                if (res.success) {
                    "${introPrefix}**Weather — $loc**\n\n${res.outputText}"
                } else {
                    res.outputText
                }
            }

            TaskIntent.DOCUMENT_ANALYSIS -> {
                if (attachedDocs.isEmpty()) {
                    val toolRes = toolRegistry.executeDocumentAnalysis(userId, understood.originalText)
                    toolRes.outputText
                } else {
                    val doc = attachedDocs.first()
                    val summary = documentProcessor.summarizeDocumentExtractively(
                        doc.extractedText,
                        maxSentences = when (conciseness) {
                            Conciseness.CONCISE -> 3
                            Conciseness.DETAILED -> 5
                            Conciseness.COMPREHENSIVE -> 7
                        }
                    )
                    val passages = documentProcessor.searchDocumentPassages(
                        doc.extractedText,
                        understood.originalText,
                        maxPassages = 3
                    )
                    buildString {
                        append(introPrefix)
                        appendLine("### Document Summary: `${doc.name}`")
                        appendLine("- **Format:** `${doc.mimeType}` • **Words:** ${doc.wordCount} • **Pages:** ${doc.pageCount}")
                        appendLine()
                        appendLine("**Key Points**")
                        appendLine(summary)
                        if (passages.isNotEmpty() && conciseness != Conciseness.CONCISE) {
                            appendLine()
                            appendLine("**Relevant Passages**")
                            passages.forEachIndexed { idx, p ->
                                appendLine("${idx + 1}. $p")
                                appendLine()
                            }
                        }
                    }
                }
            }

            TaskIntent.CODING_HELP -> {
                val hasSnippet = understood.originalText.contains("```") || understood.originalText.contains("{")
                val codeTool = if (hasSnippet) toolRegistry.executeCodeHelper(understood.originalText) else null
                val knowledgeTool = if (understood.needsExternalKnowledge) {
                    toolRegistry.executeKnowledgeSearch(
                        userId = userId,
                        query = understood.originalText,
                        allowOnline = settings.webKnowledgeEnabled,
                        isOnline = isOnline,
                        preferDocs = true
                    ).also { citations.addAll(it.citations) }
                } else null

                buildString {
                    append(introPrefix)
                    if (codeTool != null) {
                        appendLine(codeTool.outputText)
                        appendLine()
                    }
                    if (knowledgeTool != null && knowledgeTool.success) {
                        appendLine(knowledgeTool.outputText)
                    } else if (codeTool == null) {
                        appendLine("I can look up programming references and inspect code structure right away.")
                        appendLine()
                        appendLine("If you paste a snippet inside triple backticks (```` ``` ````), I can check syntax delimiters and formatting—or you can activate an on-device language model in **Models** for full code generation and refactoring.")
                    }
                }
            }

            TaskIntent.NOTE_ACTION -> {
                val res = toolRegistry.executeNotesSearch(userId, understood.originalText)
                "${introPrefix}**Saved Notes**\n\n${res.outputText}"
            }

            TaskIntent.KNOWLEDGE_LOOKUP, TaskIntent.RESEARCH_REPORT -> {
                val searchRes = toolRegistry.executeKnowledgeSearch(
                    userId = userId,
                    query = understood.originalText,
                    allowOnline = settings.webKnowledgeEnabled,
                    isOnline = isOnline,
                    preferDocs = false
                )
                citations.addAll(searchRes.citations)
                buildString {
                    append(introPrefix)
                    if (searchRes.success) {
                        appendLine(searchRes.outputText)
                        if (understood.prefersTableOrList && citations.size >= 2) {
                            appendLine()
                            appendLine("| Topic | Source | Reference |")
                            appendLine("| --- | --- | --- |")
                            citations.forEach { c ->
                                appendLine("| ${c.title} | ${c.source} | ${c.url} |")
                            }
                        }
                    } else {
                        appendLine(searchRes.outputText)
                        appendLine()
                        appendLine("If you'd like, you can also attach a document to analyze, run a calculation or conversion, or check a specific topic when online.")
                    }
                }
            }

            TaskIntent.MEMORY_COMMAND -> {
                if (understood.containsSensitiveSecret) {
                    "For your security, I won't save passwords, API keys, or sensitive credentials to Memory."
                } else if (!settings.memoryEnabled) {
                    "Memory is currently paused in **Settings**. You can turn it back on anytime if you'd like me to remember preferences for future chats."
                } else {
                    "${introPrefix}Got it—I'll remember: **\"${understood.memoryCandidate}\"**."
                }
            }

            TaskIntent.CONVERSATIONAL -> {
                buildConversationalFallback(
                    userId = userId,
                    understood = understood,
                    recentMessages = recentMessages,
                    relevantMemories = relevantMemories,
                    settings = settings,
                    isOnline = isOnline,
                    citationsOut = citations
                )
            }
        }

        val finalText = if (settings.language != "English" && understood.intent == TaskIntent.CONVERSATIONAL) {
            "$coreBody\n\n_Your preferred language is set to ${settings.language}. Replies currently default to English unless a multilingual on-device model is active in **Models**._"
        } else {
            coreBody
        }

        return FallbackResponse(
            markdownText = finalText.trim(),
            citations = if (settings.citationsEnabled) citations else emptyList()
        )
    }

    private suspend fun buildConversationalFallback(
        userId: String,
        understood: UnderstoodInput,
        recentMessages: List<LocalMessageEntity>,
        relevantMemories: List<LocalMemoryEntity>,
        settings: UserSettingsRecord,
        isOnline: Boolean,
        citationsOut: MutableList<Citation>
    ): String {
        val lower = understood.originalText.lowercase().trim()
        val isGreeting = Regex("""^(hi|hello|hey|good morning|good afternoon|good evening|yo)[!?. ]*$""")
            .matches(lower)
        val isThanks = Regex("""^(thanks|thank you|thx|cheers|appreciate it)[!?. ]*$""")
            .matches(lower)

        if (isGreeting) {
            return "Hello! How can I help you today? Feel free to ask a question, look up a topic, analyze a document, or run a quick calculation."
        }
        if (isThanks) {
            return "You're welcome! Let me know if there's anything else you'd like help with."
        }

        if (lower.contains("who are you") || lower.contains("what can you do") ||
            lower.contains("how can you help") || lower.contains("what do you do")
        ) {
            return buildString {
                appendLine("I'm **Jasper**, your personal AI assistant. Here are a few ways I can help:")
                appendLine()
                appendLine("- **Questions & Research:** Look up topics, definitions, weather, and developer documentation with reference links.")
                appendLine("- **Documents & Notes:** Summarize uploaded PDFs or text files, find specific passages, and organize saved notes.")
                appendLine("- **Math, Units & Dates:** Evaluate calculations, convert measurements, and calculate calendar dates.")
                appendLine("- **Multi-Step Tasks:** Break down research goals and compile structured summaries in the **Agent** tab.")
                appendLine("- **On-Device Models:** Optionally activate a local model in the **Models** tab for open-ended writing and offline text generation.")
            }
        }

        // Try contextual reference lookup if the prompt names a clear topic
        if (understood.entities.size >= 2 && settings.webKnowledgeEnabled && isOnline) {
            val lookup = toolRegistry.executeKnowledgeSearch(
                userId = userId,
                query = understood.originalText,
                allowOnline = true,
                isOnline = true,
                preferDocs = false
            )
            if (lookup.success) {
                citationsOut.addAll(lookup.citations)
                return lookup.outputText
            }
        }

        val memHint = if (relevantMemories.isNotEmpty() && settings.memoryEnabled) {
            "\n\nI also have your saved preference in mind: *${relevantMemories.first().content}*."
        } else ""

        return buildString {
            append("I'm not able to generate open-ended conversational text right now without an active language model enabled on your device.")
            append(memHint)
            appendLine()
            appendLine()
            appendLine("Here's what I can help with right away:")
            appendLine("- Answer factual or technical questions with verifiable references")
            appendLine("- Evaluate math expressions, unit conversions, date calculations, or weather checks")
            appendLine("- Summarize and search uploaded documents or saved notes")
            appendLine("- Or you can activate an on-device model in **Models** for full generative writing and brainstorming")
        }
    }
}
