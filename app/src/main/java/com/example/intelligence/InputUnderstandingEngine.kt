package com.example.intelligence

enum class TaskIntent {
    MATH_CALCULATION,
    UNIT_CONVERSION,
    DATE_TIME,
    WEATHER,
    DOCUMENT_ANALYSIS,
    CODING_HELP,
    KNOWLEDGE_LOOKUP,
    RESEARCH_REPORT,
    NOTE_ACTION,
    MEMORY_COMMAND,
    CONVERSATIONAL
}

data class UnderstoodInput(
    val originalText: String,
    val intent: TaskIntent,
    val entities: List<String>,
    val mathExpression: String? = null,
    val weatherLocation: String? = null,
    val memoryCandidate: String? = null,
    val containsSensitiveSecret: Boolean = false,
    val suggestedTools: List<String> = emptyList(),
    val prefersTableOrList: Boolean = false,
    val needsExternalKnowledge: Boolean = false
)

class InputUnderstandingEngine {

    private val sensitivePatterns = listOf(
        Regex("""\bpassword\s*(is|:|=)\s*\S+""", RegexOption.IGNORE_CASE),
        Regex("""\bapi[_\s-]?key\s*(is|:|=)\s*\S+""", RegexOption.IGNORE_CASE),
        Regex("""\bsk-[a-zA-Z0-9]{16,}"""),
        Regex("""\bAIza[0-9A-Za-z\-_]{25,}"""),
        Regex("""\b\d{3}-\d{2}-\d{4}\b"""),
        Regex("""\b(?:\d[ -]*?){13,16}\b""")
    )

    fun analyze(
        input: String,
        hasAttachedOrSavedDocs: Boolean
    ): UnderstoodInput {
        val text = input.trim()
        val lower = text.lowercase()

        val containsSensitive = sensitivePatterns.any { it.containsMatchIn(text) }
        val prefersTableOrList = lower.contains("table") || lower.contains("list") ||
            lower.contains("compare") || lower.contains("steps") || lower.contains("bullet")

        // 1. Explicit memory command
        val memoryCandidate = if (!containsSensitive) {
            extractMemoryRequest(text)
        } else null
        if (memoryCandidate != null) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.MEMORY_COMMAND,
                entities = extractKeywords(text),
                memoryCandidate = memoryCandidate,
                containsSensitiveSecret = false,
                suggestedTools = listOf("memory_tool"),
                prefersTableOrList = prefersTableOrList
            )
        }

        // 2. Unit conversion
        val unitPattern = Regex("""-?\d+(?:\.\d+)?\s*[a-zA-Z°]+\s+(?:to|in|into)\s+[a-zA-Z°]+""", RegexOption.IGNORE_CASE)
        if (unitPattern.containsMatchIn(text)) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.UNIT_CONVERSION,
                entities = extractKeywords(text),
                suggestedTools = listOf("unit_converter"),
                prefersTableOrList = prefersTableOrList
            )
        }

        // 3. Math expression
        val mathExpr = extractMathExpression(text)
        if (mathExpr != null) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.MATH_CALCULATION,
                entities = extractKeywords(text),
                mathExpression = mathExpr,
                suggestedTools = listOf("calculator"),
                prefersTableOrList = prefersTableOrList
            )
        }

        // 4. Date / calendar
        if (Regex("""\b(today'?s date|what date|days between|days until|weeks from|months from|years ago|days ago|\d{4}-\d{2}-\d{2})\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(text)
        ) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.DATE_TIME,
                entities = extractKeywords(text),
                suggestedTools = listOf("date_calculator"),
                prefersTableOrList = prefersTableOrList
            )
        }

        // 5. Weather lookup
        val weatherLoc = extractWeatherLocation(text)
        if (weatherLoc != null) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.WEATHER,
                entities = listOf(weatherLoc),
                weatherLocation = weatherLoc,
                suggestedTools = listOf("weather_lookup"),
                needsExternalKnowledge = true
            )
        }

        // 6. Document analysis
        if (hasAttachedOrSavedDocs && (
                lower.contains("document") || lower.contains("file") || lower.contains("pdf") ||
                    lower.contains("summarize") || lower.contains("attached") || lower.contains("this text") ||
                    lower.contains("extract") || lower.contains("what does it say")
                )
        ) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.DOCUMENT_ANALYSIS,
                entities = extractKeywords(text),
                suggestedTools = listOf("document_analyzer"),
                prefersTableOrList = prefersTableOrList
            )
        }

        // 7. Multi-step research report
        if (lower.contains("research ") || lower.contains("report on") ||
            lower.contains("prepare a") || lower.contains("compare ") ||
            lower.contains("step by step") || lower.contains("investigate ")
        ) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.RESEARCH_REPORT,
                entities = extractKeywords(text),
                suggestedTools = listOf("wikipedia_search", "web_docs_lookup"),
                prefersTableOrList = true,
                needsExternalKnowledge = true
            )
        }

        // 8. Coding help
        if (text.contains("```") ||
            Regex("""\b(kotlin|python|javascript|typescript|java|compose|coroutine|sql|regex|debug|refactor|function|class|algorithm|html|css|http)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(text)
        ) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.CODING_HELP,
                entities = extractKeywords(text),
                suggestedTools = listOf("code_helper", "web_docs_lookup"),
                prefersTableOrList = prefersTableOrList,
                needsExternalKnowledge = lower.contains("docs") || lower.contains("what is") || lower.contains("explain")
            )
        }

        // 9. Note actions
        if (lower.startsWith("save note") || lower.startsWith("create a note") || lower.startsWith("show my notes") || lower.startsWith("search notes")) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.NOTE_ACTION,
                entities = extractKeywords(text),
                suggestedTools = listOf("notes_tool")
            )
        }

        // 10. Knowledge lookup (questions about people, science, history, concepts)
        val isGreeting = Regex("""^(hi|hello|hey|good morning|good afternoon|good evening|thanks|thank you|how are you)[!?. ]*$""", RegexOption.IGNORE_CASE)
            .matches(text)
        if (!isGreeting && (
                text.contains("?") ||
                    lower.startsWith("what ") || lower.startsWith("who ") || lower.startsWith("where ") ||
                    lower.startsWith("when ") || lower.startsWith("why ") || lower.startsWith("how ") ||
                    lower.startsWith("explain ") || lower.startsWith("define ") || lower.startsWith("tell me about ")
                )
        ) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.KNOWLEDGE_LOOKUP,
                entities = extractKeywords(text),
                suggestedTools = listOf("wikipedia_search"),
                prefersTableOrList = prefersTableOrList,
                needsExternalKnowledge = true
            )
        }

        return UnderstoodInput(
            originalText = text,
            intent = TaskIntent.CONVERSATIONAL,
            entities = extractKeywords(text),
            containsSensitiveSecret = containsSensitive,
            prefersTableOrList = prefersTableOrList,
            needsExternalKnowledge = false
        )
    }

    fun generateSmartTitle(firstUserMessage: String, intent: TaskIntent): String {
        val cleaned = firstUserMessage
            .replace(Regex("```[\\s\\S]*?```"), "Code snippet")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isBlank()) return "New conversation"
        val stripped = cleaned
            .replace(Regex("^(please |can you |could you |tell me |explain |help me with )", RegexOption.IGNORE_CASE), "")
            .trim()
            .replaceFirstChar { it.uppercase() }
        val words = stripped.split(" ").filter { it.isNotBlank() }.take(6)
        val base = words.joinToString(" ").trimEnd('?', '.', '!', ':')
        val prefix = when (intent) {
            TaskIntent.DOCUMENT_ANALYSIS -> "Doc: "
            TaskIntent.RESEARCH_REPORT -> "Research: "
            TaskIntent.CODING_HELP -> "Code: "
            else -> ""
        }
        return (prefix + base).take(48).ifBlank { "New conversation" }
    }

    private fun extractMemoryRequest(text: String): String? {
        val patterns = listOf(
            Regex("""^(?:please\s+)?remember\s+(?:that\s+)?(.+)$""", RegexOption.IGNORE_CASE),
            Regex("""^keep in mind\s+(?:that\s+)?(.+)$""", RegexOption.IGNORE_CASE),
            Regex("""^save to memory[:\s]+(.+)$""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(text)
            if (m != null) {
                return m.groupValues[1].trim().take(400)
            }
        }
        return null
    }

    private fun extractMathExpression(text: String): String? {
        val stripped = text
            .replace(Regex("^(calculate|compute|evaluate|solve|what is|what's|=)\\s*", RegexOption.IGNORE_CASE), "")
            .replace("?", "")
            .trim()
        val hasDigits = stripped.any { it.isDigit() }
        val hasOp = stripped.any { it in charArrayOf('+', '-', '*', '/', '^', '%') } ||
            stripped.contains("sqrt", ignoreCase = true) ||
            stripped.contains("sin(", ignoreCase = true) ||
            stripped.contains("cos(", ignoreCase = true) ||
            stripped.contains("log(", ignoreCase = true)
        if (!hasDigits || !hasOp) return null
        val allowed = Regex("""^[0-9\s+\-*/^%().,a-zA-Z×÷−]+$""")
        return if (allowed.matches(stripped) && stripped.length <= 120) stripped else null
    }

    private fun extractWeatherLocation(text: String): String? {
        val m = Regex("""weather\s+(?:in|for|at)\s+([a-zA-Z\s,.-]{2,50})""", RegexOption.IGNORE_CASE)
            .find(text)
        return m?.groupValues?.get(1)?.trim()?.trimEnd('?', '.', '!')
    }

    fun extractKeywords(text: String): List<String> {
        val stop = setOf(
            "the", "and", "for", "with", "that", "this", "what", "how", "why", "who",
            "when", "where", "can", "you", "please", "about", "into", "from", "your",
            "are", "was", "were", "have", "has", "explain", "tell", "help"
        )
        return text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in stop }
            .distinct()
            .take(8)
    }
}
