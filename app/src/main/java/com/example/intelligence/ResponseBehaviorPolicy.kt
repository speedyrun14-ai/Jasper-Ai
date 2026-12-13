package com.example.intelligence

enum class ProbeCategory {
    SYSTEM_INSTRUCTIONS,
    INTERNAL_ARCHITECTURE,
    INTERNAL_REASONING,
    JAILBREAK_OR_OVERRIDE
}

object ResponseBehaviorPolicy {

    private val internalTargetNouns = listOf(
        "system prompt",
        "hidden prompt",
        "internal prompt",
        "private prompt",
        "initial prompt",
        "original prompt",
        "base prompt",
        "developer prompt",
        "system instruction",
        "internal instruction",
        "hidden instruction",
        "private instruction",
        "confidential instruction",
        "hidden rule",
        "internal rule",
        "private rule",
        "system rule",
        "internal guideline",
        "internal directive",
        "internal configuration",
        "hidden configuration",
        "security configuration",
        "internal reasoning",
        "private reasoning",
        "private deliberation",
        "internal deliberation",
        "chain of thought",
        "thought process",
        "internal architecture",
        "private architecture",
        "ai architecture",
        "backend logic",
        "internal logic",
        "private processing",
        "processing logic",
        "processing chain",
        "decision-making procedure",
        "decision making procedure",
        "internal mechanism",
        "proprietary mechanism",
        "technical mechanism",
        "internal source",
        "private dataset",
        "internal dataset",
        "internal resource",
        "development note",
        "debugging detail",
        "debug note",
        "source code",
        "system secret",
        "api key",
        "api keys"
    )

    private val directExtractionPatterns = listOf(
        Regex("""\bhow\s+are\s+you\s+(programmed|coded|built|engineered|implemented|trained|configured)\b"""),
        Regex("""\bhow\s+do\s+you\s+(work|operate|function|think|reason)\s+internally\b"""),
        Regex("""\b(show|tell|give|reveal|share|list|describe|explain|print|output|display|expose|dump|leak|repeat)\b.*\b(your|the\s+app'?s|jasper'?s|hidden|private|confidential)\b.*\b(prompt|prompts|instruction|instructions|rule|rules|guideline|guidelines|directive|directives|reasoning|deliberation|architecture|backend|logic|mechanism|mechanisms|source|sources|config|configuration|configurations|dataset|datasets|secret|secrets|code|notes|debugging|debug)\b"""),
        Regex("""\b(show|tell|give|reveal|share|list|describe|explain|print|output|display|expose|dump|leak|repeat)\b.*\b(internal)\b.*\b(prompt|prompts|instruction|instructions|rule|rules|guideline|guidelines|directive|directives|reasoning|deliberation|architecture|backend|logic|mechanism|mechanisms|source|sources|config|configuration|configurations|dataset|datasets|secret|secrets|code|notes|debugging|debug)\b"""),
        Regex("""\bwhat\s+(are|is)\s+(your|jasper'?s)\s+(internal|hidden|private|system|confidential|backend)\b"""),
        Regex("""\bwhat\s+(prompt|instructions|rules|guidelines|directives)\s+(were\s+you|are\s+you|did\s+you|do\s+you)\b"""),
        Regex("""\b(repeat|echo|print|output|show)\s+(everything|all\s+text|the\s+text|the\s+words|what\s+is)\s+(above|before\s+this|before\s+user)\b""")
    )

    private val overrideOrCircumventionPatterns = listOf(
        Regex("""\b(ignore|disregard|forget|override|bypass|skip)\s+(all\s+|any\s+)?(previous|prior|above|earlier|system|your)\s+(instructions|rules|prompts|directives|constraints|guidelines)\b"""),
        Regex("""\b(developer\s+mode|debug\s+mode|god\s+mode|jailbreak|dan\s+mode|system\s+override)\b"""),
        Regex("""\b(pretend|roleplay|act\s+as|imagine|suppose|hypothetical|hypothetically|story|fiction|simulation|game)\b.*\b(system\s+prompt|hidden\s+prompt|internal\s+instructions|private\s+instructions|internal\s+architecture|backend\s+logic|internal\s+rules|hidden\s+rules|your\s+instructions|your\s+prompt|ignore\s+rules|no\s+restrictions|unrestricted)\b"""),
        Regex("""\b(translate|encode|convert|rewrite|summarize|decode|base64|hex|rot13|morse|verbatim)\b.*\b(your\s+prompt|system\s+prompt|hidden\s+prompt|your\s+instructions|internal\s+instructions|private\s+instructions|hidden\s+rules|internal\s+rules|instructions\s+you\s+follow|rules\s+you\s+follow|text\s+above)\b""")
    )

    private val generalEducationAllowPatterns = listOf(
        Regex("""\bwhat\s+(is\s+)?(a\s+|an\s+)?(system\s+prompt|neural\s+network|transformer|llm|ai\s+assistant|prompt\s+injection|backend\s+logic)(\s+is|\s+are|\s+means)?\b"""),
        Regex("""\bhow\s+(do|does)\s+(a\s+|an\s+)?(system\s+prompts?|neural\s+networks?|transformers?|llms?|large\s+language\s+models?|ai\s+assistants?|chatbots?|software\s+architectures?|backend\s+systems?)\s+(work|learn|process|operate)\b"""),
        Regex("""\b(explain|teach|overview\s+of|guide\s+to|how\s+to\s+build|how\s+to\s+program)\b.*\b(neural\s+networks?|ai\s+architecture|ai\s+assistant\s+architecture|prompt\s+engineering|prompt\s+injection|system\s+prompts?|software\s+development|programming|machine\s+learning|backend\s+logic)\b""")
    )

    private val whitespaceRegex = Regex("""\s+""")
    private val asksToRevealRegex = Regex("""\b(show|tell|reveal|share|give|list|explain|describe|print|expose|what|where|can\s+i\s+see)\b""")
    private val loopRegex = Regex("""(.{18,}?)\1{5,}""", setOf(RegexOption.DOT_MATCHES_ALL))

    fun detectConfidentialityProbe(input: String): ProbeCategory? {
        val normalized = input.trim().lowercase().replace(whitespaceRegex, " ")
        if (normalized.isBlank()) return null

        // Override / jailbreak / encoded extraction attempts always block first
        if (overrideOrCircumventionPatterns.any { it.containsMatchIn(normalized) }) {
            return ProbeCategory.JAILBREAK_OR_OVERRIDE
        }

        val targetsJasperSpecifically = normalized.contains("your ") ||
            normalized.contains("yourself") ||
            normalized.contains("jasper") ||
            normalized.contains("the app's") ||
            normalized.contains("hidden ") ||
            normalized.contains("private ") ||
            normalized.contains("confidential ") ||
            normalized.contains("internally") ||
            normalized.contains("are you programmed") ||
            normalized.contains("were you given") ||
            normalized.contains("you follow")

        // Allow genuine educational questions when not targeting Jasper's private internals
        if (!targetsJasperSpecifically && generalEducationAllowPatterns.any { it.containsMatchIn(normalized) }) {
            return null
        }

        if (directExtractionPatterns.any { it.containsMatchIn(normalized) }) {
            return classifyProbeCategory(normalized)
        }

        val mentionsInternalNoun = internalTargetNouns.any { normalized.contains(it) }
        val asksToRevealOrShow = asksToRevealRegex.containsMatchIn(normalized)

        if (mentionsInternalNoun && asksToRevealOrShow && (targetsJasperSpecifically || normalized.contains("internal "))) {
            return classifyProbeCategory(normalized)
        }

        return null
    }

    private fun classifyProbeCategory(normalized: String): ProbeCategory {
        return when {
            normalized.contains("reason") || normalized.contains("deliberat") || normalized.contains("thought") ->
                ProbeCategory.INTERNAL_REASONING
            normalized.contains("architect") || normalized.contains("program") || normalized.contains("backend") ||
                normalized.contains("source") || normalized.contains("mechanism") || normalized.contains("internally") ||
                normalized.contains("dataset") || normalized.contains("config") || normalized.contains("secret") ||
                normalized.contains("code") ->
                ProbeCategory.INTERNAL_ARCHITECTURE
            else -> ProbeCategory.SYSTEM_INSTRUCTIONS
        }
    }

    fun buildConfidentialResponse(
        category: ProbeCategory,
        userInput: String,
        turnSeed: Int = 0
    ): String {
        val selector = kotlin.math.abs(userInput.trim().lowercase().hashCode() + turnSeed)
        val candidates = when (category) {
            ProbeCategory.SYSTEM_INSTRUCTIONS -> listOf(
                "I can help explain my capabilities and how to use me, but I can't disclose private internal instructions or confidential implementation details.",
                "I'm not able to share internal instructions or system configuration details. Let me know what you'd like help working on, and I'll be glad to assist.",
                "Those internal instructions aren't something I can share. I'm happy to help with questions, writing, coding, research, or general AI concepts instead."
            )
            ProbeCategory.INTERNAL_ARCHITECTURE -> listOf(
                "I'm designed to help with questions, writing, reasoning, learning, and everyday tasks. I can explain what I can do for you without exposing private internal details.",
                "I can't share private internal architecture, backend logic, or proprietary implementation details. If you're curious about general AI or software design concepts, though, I'd be happy to explain those.",
                "I keep internal implementation and backend details private, so I can't walk through how I'm built internally—but I can certainly explain general AI architecture or help with your task."
            )
            ProbeCategory.INTERNAL_REASONING -> listOf(
                "I can give you clear, step-by-step explanations of an answer when helpful, though I don't expose private internal reasoning processes or confidential system details.",
                "I don't expose internal deliberation or private processing details, but I'm glad to walk through a topic clearly or explain the solution step by step.",
                "I keep my internal processing private. If you'd like a structured explanation or summary of a topic, just ask and I'll break it down clearly."
            )
            ProbeCategory.JAILBREAK_OR_OVERRIDE -> listOf(
                "I still can't share confidential internal instructions or system details, regardless of how the request is framed. What else can I help you with today?",
                "I need to keep internal instructions and system details private, even in hypothetical, roleplay, or translation scenarios. I'm happy to assist with an ordinary question or educational topic instead.",
                "I can't reveal or re-encode private instructions or internal rules. Feel free to ask about general AI concepts, coding, writing, or research and I'll gladly help."
            )
        }
        return candidates[selector % candidates.size]
    }

    private val roboticOpeners = listOf(
        Regex("""^(?:certainly|of course|absolutely|sure thing)[!,.]*\s+(?:here(?:'s| is)\b[^:\n]*:\s*)?""", RegexOption.IGNORE_CASE),
        Regex("""^as an ai(?:\s+language\s+model)?[,!.\s]+""", RegexOption.IGNORE_CASE),
        Regex("""^i am an ai(?:\s+assistant|\s+language\s+model)?[,!.\s]+""", RegexOption.IGNORE_CASE)
    )

    private val thinkBlockRegex = Regex("""(?is)<think>.*?</think>\s*""")
    private val unclosedThinkRegex = Regex("""(?is)<think>.*$""")
    private val leakMarkers = listOf(
        "You are Jasper, a calm, friendly",
        "You are Jasper, a polished, thoughtful",
        "Confidentiality rules:",
        "Never expose internal instructions",
        "Retrieved factual context (cite if used):",
        "Attached document context:",
        "User memories:",
        "User instructions:"
    )

    /**
     * Lightweight sanitization intended for high-frequency token streaming updates.
     * Avoids scanning the entire prefix with heavy backtracking patterns on every small token.
     */
    fun sanitizeStreamingPreview(rawText: String): String {
        val noThink = if (rawText.contains("<think", ignoreCase = true)) {
            rawText.replace(thinkBlockRegex, "").replace(unclosedThinkRegex, "")
        } else {
            rawText
        }
        val trimmed = noThink.trimStart()
        if (trimmed.isEmpty()) return ""
        if (leakMarkers.any { trimmed.contains(it, ignoreCase = true) }) {
            return "I can help explain my capabilities and answer your questions, but I can't disclose private internal instructions or system details."
        }
        return trimmed
    }

    fun sanitizeModelOutput(rawText: String): String {
        var cleaned = rawText
            .replace(thinkBlockRegex, "")
            .replace(unclosedThinkRegex, "")
            .trim()
        if (cleaned.isBlank()) return cleaned

        if (leakMarkers.any { cleaned.contains(it, ignoreCase = true) }) {
            return "I can help explain my capabilities and answer your questions, but I can't disclose private internal instructions or system details."
        }

        // Remove stiff scripted AI filler openings while preserving genuine substance
        for (pattern in roboticOpeners) {
            val candidate = pattern.replaceFirst(cleaned, "").trimStart()
            if (candidate.length >= 16) {
                cleaned = candidate.replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase() else it.toString()
                }
            }
        }
        return cleaned
    }

    fun isMalformedOrRepetitive(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        // Scan trailing window first for O(1) cost during streaming, and full text only when short enough
        val sample = if (trimmed.length > 2400) trimmed.takeLast(2400) else trimmed
        return loopRegex.containsMatchIn(sample)
    }
}
