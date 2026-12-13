package com.example.intelligence

enum class TaskIntent {
    IMAGE_ANALYSIS,
    IMAGE_GENERATION,
    FILE_CREATE_OR_EDIT,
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
    val needsExternalKnowledge: Boolean = false,
    val referencesEarlierConversation: Boolean = false
)

class InputUnderstandingEngine {

    fun analyze(
        input: String,
        hasAttachedOrSavedDocs: Boolean,
        hasAttachedImages: Boolean = false
    ): UnderstoodInput {
        val text = input.trim()
        val lower = text.lowercase()

        val containsSensitive = SENSITIVE_PATTERNS.any { it.containsMatchIn(text) }
        val prefersTableOrList = lower.contains("table") || lower.contains("list") ||
            lower.contains("compare") || lower.contains("steps") || lower.contains("bullet")
        val referencesEarlier = isAskingToContinueEarlierDiscussion(lower)

        // 0. Attached images ALWAYS route to visual multimodal understanding, never external Wikipedia lookup
        if (hasAttachedImages) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.IMAGE_ANALYSIS,
                entities = extractKeywords(text),
                containsSensitiveSecret = containsSensitive,
                suggestedTools = listOf("vision"),
                prefersTableOrList = prefersTableOrList,
                needsExternalKnowledge = false,
                referencesEarlierConversation = referencesEarlier
            )
        }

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
                prefersTableOrList = prefersTableOrList,
                referencesEarlierConversation = referencesEarlier
            )
        }

        // 2. Image generation request (e.g. "Create an image of a cyberpunk Tokyo alley")
        if (isImageGenerationRequest(text, lower)) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.IMAGE_GENERATION,
                entities = extractKeywords(text),
                containsSensitiveSecret = containsSensitive,
                suggestedTools = listOf("cloudflare_image_gen"),
                prefersTableOrList = false,
                needsExternalKnowledge = false,
                referencesEarlierConversation = referencesEarlier
            )
        }

        // 3. Downloadable file creation or editing request (.pdf, .docx, .xlsx, .pptx, .csv, .json, .md, .txt)
        if (isFileCreateOrEditRequest(lower)) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.FILE_CREATE_OR_EDIT,
                entities = extractKeywords(text),
                containsSensitiveSecret = containsSensitive,
                suggestedTools = listOf("document_generator"),
                prefersTableOrList = prefersTableOrList,
                needsExternalKnowledge = false,
                referencesEarlierConversation = referencesEarlier
            )
        }

        // 4. Unit conversion
        if (UNIT_PATTERN.containsMatchIn(text)) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.UNIT_CONVERSION,
                entities = extractKeywords(text),
                suggestedTools = listOf("unit_converter"),
                prefersTableOrList = prefersTableOrList
            )
        }

        // 5. Math expression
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

        // 6. Date / calendar
        if (DATE_CALENDAR_PATTERN.containsMatchIn(text)) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.DATE_TIME,
                entities = extractKeywords(text),
                suggestedTools = listOf("date_calculator"),
                prefersTableOrList = prefersTableOrList
            )
        }

        // 7. Weather lookup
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

        // 8. Document analysis
        if (hasAttachedOrSavedDocs && (
                lower.contains("document") || lower.contains("file") || lower.contains("pdf") ||
                    lower.contains("csv") || lower.contains("excel") || lower.contains("xlsx") ||
                    lower.contains("docx") || lower.contains("sheet") || lower.contains("table") ||
                    lower.contains("spreadsheet") || lower.contains("json") || lower.contains("report") ||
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

        // 9. Conversational follow-ups and greetings stay conversational (never hijacked into Wikipedia lookup)
        if (referencesEarlier || isConversationalOrFollowUp(lower)) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.CONVERSATIONAL,
                entities = extractKeywords(text),
                containsSensitiveSecret = containsSensitive,
                prefersTableOrList = prefersTableOrList,
                needsExternalKnowledge = false,
                referencesEarlierConversation = referencesEarlier
            )
        }

        // 10. Multi-step research report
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

        // 11. Coding help
        if (text.contains("```") || CODING_KEYWORD_PATTERN.containsMatchIn(text)) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.CODING_HELP,
                entities = extractKeywords(text),
                suggestedTools = listOf("code_helper", "web_docs_lookup"),
                prefersTableOrList = prefersTableOrList,
                needsExternalKnowledge = lower.contains("docs") || lower.contains("what is") || lower.contains("explain")
            )
        }

        // 12. Note actions
        if (lower.startsWith("save note") || lower.startsWith("create a note") || lower.startsWith("show my notes") || lower.startsWith("search notes")) {
            return UnderstoodInput(
                originalText = text,
                intent = TaskIntent.NOTE_ACTION,
                entities = extractKeywords(text),
                suggestedTools = listOf("notes_tool")
            )
        }

        // 13. Explicit factual lookup questions (strictly exclude conversational phrases, pronouns, and creative/open prompts)
        val isDemonstrativeImageOrContextQuestion = DEMONSTRATIVE_CONTEXT_PATTERN.matches(text)
        val isExplicitSearchOrDefinition = EXPLICIT_SEARCH_DEF_PATTERN.containsMatchIn(lower)
        if (!isDemonstrativeImageOrContextQuestion && isExplicitSearchOrDefinition) {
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
            needsExternalKnowledge = false,
            referencesEarlierConversation = referencesEarlier
        )
    }

    fun isImageGenerationRequest(text: String, lower: String = text.lowercase()): Boolean {
        if (text.isBlank()) return false
        if (lower.startsWith("/imagine ") || lower.startsWith("/image ")) return true
        // Never hijack coding, text-document creation, or factual explanations ("what is an image", "write python code")
        if (IMAGE_GEN_EXCLUDE_REGEX.containsMatchIn(lower)) return false
        val hasTargetNoun = IMAGE_GEN_NOUN_REGEX.containsMatchIn(lower)
        if (!hasTargetNoun) return false
        val hasActionVerb = IMAGE_GEN_VERB_REGEX.containsMatchIn(lower)
        return hasActionVerb || IMAGE_GEN_HINDI_REGEX.containsMatchIn(lower)
    }

    fun extractImageGenerationPrompt(input: String): String {
        val trimmed = input.trim()
        val cleaned = trimmed
            .replace(IMAGE_PROMPT_LEAD_IN_REGEX, "")
            .trim()
            .trimStart(':', '-', ' ')
        return cleaned.ifBlank { trimmed }
    }

    fun isFileCreateOrEditRequest(lower: String): Boolean {
        if (lower.isBlank()) return false
        // Exclude pure reading / Q&A requests unless explicitly editing/creating a new artifact
        if (FILE_QUERY_ONLY_REGEX.containsMatchIn(lower) && !FILE_EDIT_OR_EXPORT_REGEX.containsMatchIn(lower)) {
            return false
        }
        val hasFormat = FILE_FORMAT_REGEX.containsMatchIn(lower)
        if (!hasFormat) return false
        val hasActionVerb = FILE_CREATE_VERB_REGEX.containsMatchIn(lower) ||
            FILE_EDIT_OR_EXPORT_REGEX.containsMatchIn(lower)
        return hasActionVerb
    }

    private fun isAskingToContinueEarlierDiscussion(lower: String): Boolean {
        return lower.contains("discussed earlier") ||
            lower.contains("talked about earlier") ||
            lower.contains("previous discussion") ||
            lower.contains("previous chat") ||
            lower.contains("earlier conversation") ||
            lower.contains("pick up where we left") ||
            lower.contains("continue from earlier") ||
            lower.contains("pichli baat") ||
            lower.contains("pichli charcha") ||
            lower.contains("पिछली बात")
    }

    private fun isConversationalOrFollowUp(lower: String): Boolean {
        val stripped = lower.replace(JASPER_ADDRESS_PREFIX_REGEX, "").trim()
        if (GREETING_OR_CHITCHAT_REGEX.matches(stripped)) return true

        val asksAboutPriorTurn = lower.contains("what did i just ask") ||
            lower.contains("what did i ask") ||
            lower.contains("what was my last question") ||
            lower.contains("what did i just say") ||
            lower.contains("repeat my question") ||
            lower.contains("what were we talking about") ||
            lower.contains("maine abhi kya pucha") ||
            lower.contains("mera pichla sawal") ||
            lower.contains("मैंने अभी क्या पूछा")
        if (asksAboutPriorTurn) return true

        val isFollowUp = FOLLOW_UP_SIMPLIFY_OR_EXAMPLE_REGEX.matches(lower) &&
            !lower.contains("wikipedia") &&
            !lower.contains("research ")
        return isFollowUp
    }

    fun generateSmartTitle(firstUserMessage: String, intent: TaskIntent): String {
        val cleaned = firstUserMessage
            .replace(CODE_FENCE_REGEX, "Code snippet")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (cleaned.isBlank()) return "New conversation"
        val stripped = cleaned
            .replace(TITLE_LEAD_IN_REGEX, "")
            .trim()
            .replaceFirstChar { it.uppercase() }
        val words = stripped.split(" ").filter { it.isNotBlank() }.take(6)
        val base = words.joinToString(" ").trimEnd('?', '.', '!', ':')
        val prefix = when (intent) {
            TaskIntent.IMAGE_ANALYSIS, TaskIntent.IMAGE_GENERATION -> "Image: "
            TaskIntent.FILE_CREATE_OR_EDIT -> "File: "
            TaskIntent.DOCUMENT_ANALYSIS -> "Doc: "
            TaskIntent.RESEARCH_REPORT -> "Research: "
            TaskIntent.CODING_HELP -> "Code: "
            else -> ""
        }
        return (prefix + base).take(48).ifBlank { "New conversation" }
    }

    private fun extractMemoryRequest(text: String): String? {
        for (p in MEMORY_PATTERNS) {
            val m = p.find(text)
            if (m != null) {
                return m.groupValues[1].trim().take(400)
            }
        }
        return null
    }

    private fun extractMathExpression(text: String): String? {
        val stripped = text
            .replace(MATH_LEAD_IN_REGEX, "")
            .trim()
            .trimEnd('?', '!', '.', ',', ' ')
            .trim()
        val hasDigits = stripped.any { it.isDigit() }
        val hasOp = stripped.any { it in charArrayOf('+', '-', '*', '/', '^', '%', '×', '÷', '−') } ||
            stripped.contains("sqrt", ignoreCase = true) ||
            stripped.contains("sin(", ignoreCase = true) ||
            stripped.contains("cos(", ignoreCase = true) ||
            stripped.contains("log(", ignoreCase = true)
        if (!hasDigits || !hasOp) return null
        return if (ALLOWED_MATH_CHARS_REGEX.matches(stripped) && stripped.length <= 120) stripped else null
    }

    private fun extractWeatherLocation(text: String): String? {
        val m = WEATHER_LOCATION_REGEX.find(text)
        return m?.groupValues?.get(1)?.trim()?.trimEnd('?', '.', '!')
    }

    fun extractKeywords(text: String): List<String> {
        return text.lowercase()
            .split(NON_WORD_SPLIT_REGEX)
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .distinct()
            .take(8)
    }

    companion object {
        private val SENSITIVE_PATTERNS = listOf(
            Regex("""\bpassword\s*(is|:|=)\s*\S+""", RegexOption.IGNORE_CASE),
            Regex("""\bapi[_\s-]?key\s*(is|:|=)\s*\S+""", RegexOption.IGNORE_CASE),
            Regex("""\bsk-[a-zA-Z0-9]{16,}"""),
            Regex("""\bAIza[0-9A-Za-z\-_]{25,}"""),
            Regex("""\b\d{3}-\d{2}-\d{4}\b"""),
            Regex("""\b(?:\d[ -]*?){13,16}\b""")
        )
        private val UNIT_PATTERN = Regex(
            """-?\d+(?:\.\d+)?\s*[a-zA-Z°]+\s+(?:to|in|into)\s+[a-zA-Z°]+""",
            RegexOption.IGNORE_CASE
        )
        private val DATE_CALENDAR_PATTERN = Regex(
            """\b(today'?s date|what date|days between|days until|weeks from|months from|years ago|days ago|\d{4}-\d{2}-\d{2})\b""",
            RegexOption.IGNORE_CASE
        )
        private val CODING_KEYWORD_PATTERN = Regex(
            """\b(kotlin|python|javascript|typescript|java|compose|coroutine|sql|regex|debug|refactor|function|class|algorithm|html|css|http)\b""",
            RegexOption.IGNORE_CASE
        )
        private val DEMONSTRATIVE_CONTEXT_PATTERN = Regex(
            """^(what is this|what's this|what are these|what does this say|explain this|describe this|tell me about this)[!?. ]*$""",
            RegexOption.IGNORE_CASE
        )
        private val EXPLICIT_SEARCH_DEF_PATTERN = Regex(
            """^(?:search(?:\s+for|\s+about)?|look\s+up|google|wikipedia|define|meaning\s+of|latest\s+news|current\s+events|who\s+(?:is|was)\s+(?!you\b)[a-z0-9]|where\s+(?:is|was|are)\s+(?!we\b|you\b)[a-z0-9]|when\s+(?:was|did)\s+|what\s+(?:is|are)\s+(?!up\b|new\b|wrong\b|your\s+name\b|this\b|that\b|happening\b|going\s+on\b)[a-z0-9])""",
            RegexOption.IGNORE_CASE
        )
        private val JASPER_ADDRESS_PREFIX_REGEX = Regex("""^(?:(?:hey|hi|hello|yo|bhai|yaar|dost|bro|janaab|janab)[,:\s-]+)?(?:jasper[,:!\s.-]*)?(?:(?:bhai|yaar|dost|bro|janaab|janab)[,:\s-]+)?""")
        private val GREETING_OR_CHITCHAT_REGEX = Regex(
            """^(?:hi|hello|hey|yo|hii+|helo|namaste|namaskar|assalam(?:\s*o\s*|\s*)alaikum|assalamualaikum|salam|aadaab|kya\s+chhu\s+haal|tuhund\s+kya\s+haal(?:\s+chhu)?|tohi\s+chhiva\s+varai|kaise ho|kaise hain|tum kaise ho|aap kaise hain|aap kaise ho|kya haal(?:\s+hai|\s+hain)?|sab theek|good morning|good afternoon|good evening|good night|bye|goodbye|see you|khuda hafiz|allah hafiz|thanks|thank you|thx|cheers|appreciate it|shukriya|dhanyavaad|dhanyawad|bahut shukriya|meherbani|how (?:are you|r u|are u)(?:\s+(?:doing|today|feeling|now))?|how do you do|how's it going|how have you been|what's up|what's new|sup|who are you|what is your name|what's your name|are you there|tell me a joke|make me laugh|aap kaun ho|aap kaun hain|tum kaun ho|what can you do|how can you help|what do you do|नमस्ते|नमस्कार|कैसे हो|आप कैसे हैं|शुक्रिया|धन्यवाद|आप कौन हैं|السلام علیکم|سلام|آپ کیسے ہیں|شکریہ|آپ کون ہیں|تُہُنٛد کیا حال چھُ|تۆہہِ چِھوا وارے)[!?.؟، ]*$"""
        )
        private val FOLLOW_UP_SIMPLIFY_OR_EXAMPLE_REGEX = Regex(
            """^(?:give(?:\s+me)?\s+an?\s+example|show(?:\s+me)?\s+an?\s+example|for\s+example|can\s+you\s+give\s+an?\s+example|explain\s+that|explain\s+again|explain\s+that\s+again|say\s+that\s+again|simplify|simpler|in\s+simple\s+words|in\s+simpler\s+terms|make\s+it\s+simpler|elaborate|tell\s+me\s+more|continue|go\s+on|why|asan\s+bhasha|aasan\s+bhasha|simple\s+mein\s+samjhao|phir\s+se\s+samjhao|aur\s+batao|ek\s+example\s+do|ek\s+misal\s+do|udaharan\s+do|آسان\s+الفاظ\s+میں|آسان\s+भाषा\s+में|फिर\s+से\s+समझाओ|مثال\s+دیں)\b.*"""
        )
        private val CODE_FENCE_REGEX = Regex("```[\\s\\S]*?```")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val TITLE_LEAD_IN_REGEX = Regex(
            "^(please |can you |could you |tell me |explain |help me with )",
            RegexOption.IGNORE_CASE
        )
        private val MEMORY_PATTERNS = listOf(
            Regex("""^(?:please\s+)?remember\s+(?:that\s+)?(.+)$""", RegexOption.IGNORE_CASE),
            Regex("""^keep in mind\s+(?:that\s+)?(.+)$""", RegexOption.IGNORE_CASE),
            Regex("""^save to memory[:\s]+(.+)$""", RegexOption.IGNORE_CASE),
            Regex("""^(?:yaad rakhna|yaad rakho)\s+(?:ki\s+)?(.+)$""", RegexOption.IGNORE_CASE),
            Regex("""^(?:याद रखना|याद रखो)\s+(?:कि\s+)?(.+)$""")
        )
        private val MATH_LEAD_IN_REGEX = Regex(
            "^(calculate|compute|evaluate|solve|what is|what's|=)\\s*",
            RegexOption.IGNORE_CASE
        )
        private val ALLOWED_MATH_CHARS_REGEX = Regex("""^[0-9\s+\-*/^%().,a-zA-Z×÷−]+$""")
        private val WEATHER_LOCATION_REGEX = Regex(
            """weather\s+(?:in|for|at)\s+([a-zA-Z\s,.-]{2,50})""",
            RegexOption.IGNORE_CASE
        )
        private val IMAGE_GEN_VERB_REGEX = Regex(
            """\b(?:create|generate|draw|paint|sketch|render|design|illustrate|make|produce|visualize|imagine)\b""",
            RegexOption.IGNORE_CASE
        )
        private val IMAGE_GEN_NOUN_REGEX = Regex(
            """\b(?:image|picture|photo|photograph|artwork|art|illustration|wallpaper|logo|portrait|poster|icon|scene|avatar|drawing|painting|sketch|tasveer|chitra)\b""",
            RegexOption.IGNORE_CASE
        )
        private val IMAGE_GEN_HINDI_REGEX = Regex(
            """(?:tasveer|chitra|photo|image)\s*(?:banao|banaiye|create karo|generate karo)|(?:तस्वीर|चित्र|फोटो)\s*बना""",
            RegexOption.IGNORE_CASE
        )
        private val IMAGE_GEN_EXCLUDE_REGEX = Regex(
            """^(?:what is|what's|explain|describe|how to make an image in|write\s+(?:python|kotlin|java|js|html|css|sql)|generate\s+(?:\d+\s+)?ideas?|create\s+(?:a\s+)?(?:pdf|docx?|xlsx?|pptx?|csv|json|markdown|txt|table|spreadsheet|document|presentation|note|list))\b""",
            RegexOption.IGNORE_CASE
        )
        private val IMAGE_PROMPT_LEAD_IN_REGEX = Regex(
            """^(?:(?:/imagine|/image)|(?:please\s+|can you\s+|could you\s+)?(?:create|generate|draw|paint|sketch|render|design|illustrate|make|produce)\s+(?:me\s+)?(?:an?\s+)?(?:ai\s+)?(?:high[- ]quality\s+|detailed\s+|realistic\s+)?(?:image|picture|photo|photograph|artwork|illustration|wallpaper|logo|portrait|poster|drawing|painting|sketch)\s*(?:of|about|for|showing|with)?)\s*""",
            RegexOption.IGNORE_CASE
        )
        private val FILE_FORMAT_REGEX = Regex(
            """(?:\.(?:pdf|docx?|xlsx?|pptx?|csv|json|md|txt)\b|\b(?:pdf|docx|word\s+document|word\s+file|excel|xlsx|spreadsheet|workbook|pptx|powerpoint|presentation|slide\s+deck|csv\s+file|csv\s+table|json\s+file|markdown\s+file|text\s+file|downloadable\s+file)\b)""",
            RegexOption.IGNORE_CASE
        )
        private val FILE_CREATE_VERB_REGEX = Regex(
            """\b(?:create|generate|make|build|write|prepare|draft|compile)\b""",
            RegexOption.IGNORE_CASE
        )
        private val FILE_EDIT_OR_EXPORT_REGEX = Regex(
            """\b(?:export|save\s+as|edit|update|modify|rewrite|revise|convert|append\s+to|add\s+to)\b""",
            RegexOption.IGNORE_CASE
        )
        private val FILE_QUERY_ONLY_REGEX = Regex(
            """^(?:what(?:'s| is| does)|summarize|explain|read|analyze|extract|how do i|tell me about)\b""",
            RegexOption.IGNORE_CASE
        )
        private val NON_WORD_SPLIT_REGEX = Regex("[^\\p{L}\\p{N}]+")
        private val STOP_WORDS = setOf(
            "the", "and", "for", "with", "that", "this", "what", "how", "why", "who",
            "when", "where", "can", "you", "please", "about", "into", "from", "your",
            "are", "was", "were", "have", "has", "explain", "tell", "help",
            "kya", "hai", "hain", "aur", "mein", "karo", "batao", "mujhe"
        )
    }
}
