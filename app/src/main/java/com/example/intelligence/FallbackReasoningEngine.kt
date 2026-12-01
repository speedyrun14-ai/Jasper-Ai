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
        val style = ResponseStyle.fromWire(settings.responseStyle)
        val conciseness = Conciseness.fromWire(settings.conciseness)
        val citations = mutableListOf<Citation>()

        val introPrefix = when (style) {
            ResponseStyle.FRIENDLY -> "Sure — here's what I found:\n\n"
            ResponseStyle.TECHNICAL -> ""
            ResponseStyle.ACADEMIC -> "Based on verified local tools and available sources:\n\n"
            ResponseStyle.BALANCED -> ""
        }

        val memoryBlock = if (relevantMemories.isNotEmpty() && settings.memoryEnabled) {
            val memList = relevantMemories.take(2).joinToString("; ") { it.content }
            "\n\n> **Context applied from your memory:** $memList"
        } else ""

        val coreBody = when (understood.intent) {
            TaskIntent.MATH_CALCULATION -> {
                val expr = understood.mathExpression ?: understood.originalText
                val res = toolRegistry.executeCalculator(expr)
                if (res.success) {
                    "${introPrefix}**Calculation Result**\n\n${res.outputText}$memoryBlock"
                } else {
                    "I couldn't evaluate that expression cleanly (${res.errorMessage}). Try standard arithmetic like `(42 * 18) / 3` or `sqrt(144) + 5^2`."
                }
            }

            TaskIntent.UNIT_CONVERSION -> {
                val res = toolRegistry.executeUnitConversion(understood.originalText)
                if (res.success) {
                    "${introPrefix}**Unit Conversion**\n\n${res.outputText}$memoryBlock"
                } else {
                    res.errorMessage ?: "Could not parse conversion."
                }
            }

            TaskIntent.DATE_TIME -> {
                val res = toolRegistry.executeDateCalculation(understood.originalText)
                "${introPrefix}**Date Calculation**\n\n${res.outputText}$memoryBlock"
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
                    "${introPrefix}**Live Weather (Open-Meteo)**\n\n${res.outputText}$memoryBlock"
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
                        appendLine("### Document Analysis: `${doc.name}`")
                        appendLine("- **Format:** `${doc.mimeType}` • **Words:** ${doc.wordCount} • **Pages:** ${doc.pageCount}")
                        appendLine()
                        appendLine("**Extractive Summary:**")
                        appendLine(summary)
                        if (passages.isNotEmpty() && conciseness != Conciseness.CONCISE) {
                            appendLine()
                            appendLine("**Matching Passages for Your Query:**")
                            passages.forEachIndexed { idx, p ->
                                appendLine("${idx + 1}. $p")
                                appendLine()
                            }
                        }
                        appendLine()
                        append("_Analyzed using deterministic extractive text ranking (Fallback Engine — no local LLM active)._")
                    }
                }
            }

            TaskIntent.CODING_HELP -> {
                val codeTool = toolRegistry.executeCodeHelper(understood.originalText)
                val knowledgeTool = if (understood.needsExternalKnowledge) {
                    toolRegistry.executeKnowledgeSearch(
                        query = understood.originalText,
                        allowOnline = settings.webKnowledgeEnabled,
                        isOnline = isOnline,
                        preferDocs = true
                    ).also { citations.addAll(it.citations) }
                } else null

                buildString {
                    append(introPrefix)
                    if (understood.originalText.contains("```") || understood.originalText.contains("{")) {
                        appendLine(codeTool.outputText)
                        appendLine()
                    }
                    if (knowledgeTool != null && knowledgeTool.success) {
                        appendLine("**Documentation & Reference Findings:**")
                        appendLine(knowledgeTool.outputText)
                        appendLine()
                    } else {
                        appendLine("**Structured Engineering Checklist:**")
                        appendLine("- Break the task into small, testable functions with explicit input/output types.")
                        appendLine("- Handle nullability, cancellation, and error states explicitly rather than swallowing exceptions.")
                        appendLine("- Paste a code snippet inside triple backticks (```` ``` ````) if you'd like static delimiter and structure inspection, or activate a local LLM in **Models** for full code generation.")
                    }
                    append(memoryBlock)
                }
            }

            TaskIntent.NOTE_ACTION -> {
                val res = toolRegistry.executeNotesSearch(userId, understood.originalText)
                "${introPrefix}**Saved Notes**\n\n${res.outputText}"
            }

            TaskIntent.KNOWLEDGE_LOOKUP, TaskIntent.RESEARCH_REPORT -> {
                val searchRes = toolRegistry.executeKnowledgeSearch(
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
                            appendLine("| Source | Topic | Link |")
                            appendLine("| --- | --- | --- |")
                            citations.forEach { c ->
                                appendLine("| ${c.source} | ${c.title} | ${c.url} |")
                            }
                        }
                    } else {
                        appendLine(searchRes.outputText)
                        appendLine()
                        appendLine("**What I can still help with right now:**")
                        appendLine("- Mathematical expressions & unit conversions")
                        appendLine("- Date calculations & saved document extraction")
                        appendLine("- Multi-step structured research via the **Agent** tab when online")
                    }
                    append(memoryBlock)
                    appendLine()
                    appendLine("_Mode: **Intelligent Fallback Engine** (retrieval + deterministic tools; install an optional local model in **Models** for generative synthesis)._")
                }
            }

            TaskIntent.MEMORY_COMMAND -> {
                if (understood.containsSensitiveSecret) {
                    "For your security, I will not store passwords, API keys, or sensitive credentials in Memory."
                } else if (!settings.memoryEnabled) {
                    "Personal Memory is currently disabled in **Settings -> Personalization -> Memory**. Enable it there if you want me to save preferences and facts."
                } else {
                    "${introPrefix}Got it — I've noted that preference: **\"${understood.memoryCandidate}\"**."
                }
            }

            TaskIntent.CONVERSATIONAL -> {
                buildConversationalFallback(
                    understood = understood,
                    recentMessages = recentMessages,
                    olderSummary = olderSummary,
                    relevantMemories = relevantMemories,
                    settings = settings,
                    isOnline = isOnline,
                    citationsOut = citations
                )
            }
        }

        val finalText = if (settings.language != "English" && understood.intent == TaskIntent.CONVERSATIONAL) {
            "$coreBody\n\n_Language preference is set to ${settings.language}. Fallback responses are primarily authored in English unless a multilingual local model is activated in Models._"
        } else {
            coreBody
        }

        return FallbackResponse(
            markdownText = finalText.trim(),
            citations = if (settings.citationsEnabled) citations else emptyList()
        )
    }

    private suspend fun buildConversationalFallback(
        understood: UnderstoodInput,
        recentMessages: List<LocalMessageEntity>,
        olderSummary: String,
        relevantMemories: List<LocalMemoryEntity>,
        settings: UserSettingsRecord,
        isOnline: Boolean,
        citationsOut: MutableList<Citation>
    ): String {
        val lower = understood.originalText.lowercase()
        val isGreeting = Regex("""^(hi|hello|hey|good morning|good afternoon|good evening|yo)[!?. ]*$""")
            .matches(lower)

        if (isGreeting) {
            return buildString {
                appendLine("Hello! I'm **Jasper**, running in **Intelligent Fallback Mode** (no local LLM loaded yet, and zero paid API keys needed).")
                appendLine()
                appendLine("Here is what I can genuinely do for you right now:")
                appendLine("- **Public Knowledge Retrieval:** Ask factual questions and I'll query Wikipedia, Wikidata, DuckDuckGo, MDN, or Open-Meteo with source links.")
                appendLine("- **Document Intelligence:** Attach a PDF, TXT, MD, CSV, or JSON file and ask for summaries or specific passages.")
                appendLine("- **Math, Units & Dates:** Evaluate expressions (`sqrt(256) * 3`), convert units (`72 F to C`), or compute date differences.")
                appendLine("- **Autonomous Agent Tab:** Plan and run multi-step research tasks with real tool execution.")
                appendLine("- **Local Open-Source LLM:** Visit **Models** to download or import a `.task` model for full offline generative reasoning.")
            }
        }

        if (lower.contains("who are you") || lower.contains("what can you do") || lower.contains("how do you work")) {
            return buildString {
                appendLine("I'm **Jasper**, your personal AI assistant designed around an honest hybrid intelligence architecture:")
                appendLine()
                appendLine("1. **No Paid API Keys:** I never require Gemini, OpenAI, or Claude API keys.")
                appendLine("2. **Optional On-Device Models:** In **Models**, you can download open-source MediaPipe `.task` weights or import your own `.task` file for offline generative inference.")
                appendLine("3. **Intelligent Fallback Engine (Active Now):** When no local model is loaded, I combine deterministic NLP intent routing, math/unit/date/code tools, extractive PDF/text analysis, and free public knowledge APIs.")
                appendLine("4. **Private Synced Memory:** Everything is isolated to your Google account in Cloud Firestore and cached locally via Room.")
            }
        }

        // Try contextual knowledge lookup if it looks like a topic query (>= 2 meaningful words)
        if (understood.entities.size >= 2 && settings.webKnowledgeEnabled && isOnline) {
            val lookup = toolRegistry.executeKnowledgeSearch(
                query = understood.originalText,
                allowOnline = true,
                isOnline = true,
                preferDocs = false
            )
            if (lookup.success) {
                citationsOut.addAll(lookup.citations)
                return buildString {
                    appendLine(lookup.outputText)
                    appendLine()
                    appendLine("_Mode: **Intelligent Fallback Engine** (retrieved from public sources). For open-ended creative writing or conversational reasoning, activate a local model in **Models**._")
                }
            }
        }

        val contextHint = if (recentMessages.size > 1 || olderSummary.isNotBlank()) {
            "I'm tracking the ${recentMessages.size} recent messages in this conversation."
        } else ""
        val memHint = if (relevantMemories.isNotEmpty() && settings.memoryEnabled) {
            " Relevant memory: *${relevantMemories.first().content}*."
        } else ""

        return buildString {
            appendLine("I understood your message (${understood.entities.joinToString(", ").ifBlank { "general prompt" }}).$contextHint$memHint")
            appendLine()
            appendLine("**Honest Capability Note:** Jasper is currently running in **Intelligent Fallback Mode** (no local LLM weights are active on-device), so I do not generate open-ended LLM prose without an actual model.")
            appendLine()
            appendLine("To get an immediate, real result right now, you can:")
            appendLine("- Ask a specific factual or research question (e.g., *\"Explain CRISPR gene editing\"*) for live Wikipedia/Wikidata synthesis.")
            appendLine("- Run a calculation, unit conversion, date diff, or weather query.")
            appendLine("- Attach a PDF or text document to analyze.")
            appendLine("- Open **Models** to download or import an open-source local `.task` model.")
        }
    }
}
