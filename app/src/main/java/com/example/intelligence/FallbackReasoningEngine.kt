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
        isOnline: Boolean,
        priorDiscussionSummary: String = ""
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
            TaskIntent.IMAGE_ANALYSIS -> {
                "I can't inspect images while offline. Connect to the internet and tap **Retry**, or describe what's in the image and I'll do my best to help."
            }

            TaskIntent.IMAGE_GENERATION -> {
                "AI image generation requires an internet connection. Reconnect and send your prompt again to generate an image."
            }

            TaskIntent.FILE_CREATE_OR_EDIT -> {
                "To generate or edit a downloadable file (`.txt`, `.md`, `.csv`, `.json`, `.pdf`, `.docx`, `.xlsx`, `.pptx`), tell me what content you want inside the file."
            }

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
                        appendLine("Paste your code snippet inside triple backticks (```` ``` ````) and I can inspect syntax structure, or connect online for full code generation and debugging help.")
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
                    olderSummary = olderSummary,
                    relevantMemories = relevantMemories,
                    settings = settings,
                    isOnline = isOnline,
                    priorDiscussionSummary = priorDiscussionSummary,
                    citationsOut = citations
                )
            }
        }

        val includeCitations = settings.citationsEnabled &&
            (understood.intent == TaskIntent.RESEARCH_REPORT ||
                understood.intent == TaskIntent.WEATHER ||
                userRequestedSources(understood.originalText))

        return FallbackResponse(
            markdownText = coreBody.trim(),
            citations = if (includeCitations) citations else emptyList()
        )
    }

    private suspend fun buildConversationalFallback(
        userId: String,
        understood: UnderstoodInput,
        recentMessages: List<LocalMessageEntity>,
        olderSummary: String,
        relevantMemories: List<LocalMemoryEntity>,
        settings: UserSettingsRecord,
        isOnline: Boolean,
        priorDiscussionSummary: String,
        citationsOut: MutableList<Citation>
    ): String {
        val lower = understood.originalText.lowercase().trim()
        val stripped = lower.replace(GREETING_PREFIX_REGEX, "").trim()
        val isGreeting = GREETING_REGEX.matches(stripped)
        val isThanks = THANKS_REGEX.matches(stripped)
        val isHowAreYou = HOW_ARE_YOU_REGEX.matches(stripped)

        val lang = LanguageStyleDetector.resolve(understood.originalText, settings.language)

        if (isGreeting) {
            return when {
                lower.contains("namaste") || lower.contains("namaskar") || lower.contains("नमस्ते") || lower.contains("नमस्कार") ->
                    "Namaste! 🙏 Main aapki kya madad kar sakta hoon?"
                lower.contains("assalam") || lower.contains("salam") || lower.contains("السلام") || lower.contains("سلام") ->
                    if (lang.preferUrduScript) "وعلیکم السلام! 😊 میں آپ کی کیا مدد کر سکتا ہوں؟"
                    else "Walaikum Assalam! 😊 Bataiye, aaj main aapki kya madad kar sakta hoon?"
                lang.language == DetectedLanguage.HINGLISH ->
                    "Hey! 👋 Haan bolo, main aapki kya madad kar sakta hoon?"
                lang.language == DetectedLanguage.HINDI ->
                    "नमस्ते! 👋 बताइए, आज मैं आपकी किस तरह मदद कर सकता हूँ?"
                lang.language == DetectedLanguage.URDU ->
                    if (lang.preferUrduScript) "السلام علیکم! 👋 بتائیے، آج میں آپ کی کیا مدد کر سکتا ہوں؟"
                    else "Assalam o Alaikum! 👋 Bataiye, aaj main aapki kya madad kar sakta hoon?"
                lang.language == DetectedLanguage.KASHMIRI ->
                    if (lang.preferUrduScript) "آداب! 👋 ؤنِو، از کیا مدد ہیکہٕ بہٕ تُہُنٛد کٔرِتھ؟"
                    else "Aadaab! 👋 Waniw, az kya madad heka bi tuhund karith?"
                else -> "Hello! 👋 How can I help you today?"
            }
        }
        if (isHowAreYou) {
            return when (lang.language) {
                DetectedLanguage.HINGLISH ->
                    "Main bilkul theek hoon bhai! 😊 Shukriya poochhne ke liye. Aaj kis cheez mein madad chahiye?"
                DetectedLanguage.HINDI ->
                    "मैं बिल्कुल ठीक हूँ! 😊 पूछने के लिए धन्यवाद। बताइए, आज मैं आपकी क्या मदद कर सकता हूँ?"
                DetectedLanguage.URDU -> if (lang.preferUrduScript) {
                    "میں بالکل ٹھیک ہوں! 😊 پوچھنے کا شکریہ۔ بتائیے، آج میں آپ کی کیا مدد کر سکتا ہوں؟"
                } else {
                    "Main bilkul theek hoon! 😊 Poochhne ka shukriya. Bataiye, aaj kis kaam mein madad karoon?"
                }
                DetectedLanguage.KASHMIRI -> if (lang.preferUrduScript) {
                    "بہٕ چھُس بالکل وارے! 😊 پرٕژھنہٕ خٲطرٕ شُکریہ۔ ؤنِو، از کَتھ کٲمِہ منٛز کرٕ تُہٕنٛز مدد؟"
                } else {
                    "Bi chhus bilkul warai! 😊 Prichhna khaatir shukriya. Waniw, az kath kaamih manz kari tuhinz madad?"
                }
                DetectedLanguage.ENGLISH ->
                    "I'm doing great! 😊 Thanks for asking! What would you like to work on today?"
            }
        }
        if (isThanks) {
            return when (lang.language) {
                DetectedLanguage.HINGLISH -> "Koi baat nahi! 😊 Aur kuch help chahiye toh zaroor batana."
                DetectedLanguage.HINDI -> "आपका स्वागत है! 😊 अगर कोई और मदद चाहिए तो बताइए।"
                DetectedLanguage.URDU -> if (lang.preferUrduScript) {
                    "کوئی بات نہیں! 😊 اگر مزید مدد درکار ہو تو ضرور بتائیے۔"
                } else {
                    "Koi baat nahi! 😊 Agar aur koi madad chahiye toh zaroor bataiye."
                }
                DetectedLanguage.KASHMIRI -> if (lang.preferUrduScript) {
                    "کینہہ پرواے چھُنہٕ! 😊 بیٚیہِ کانٛہہ مدد آسِہ تہٕ ؤنِو۔"
                } else {
                    "Kenh parwaay chhuna! 😊 Beyi kaanh madad aasih ti waniw."
                }
                DetectedLanguage.ENGLISH ->
                    "You're welcome! 😊 Let me know if there's anything else I can help with."
            }
        }

        if (understood.referencesEarlierConversation) {
            val summaryBlock = listOf(
                priorDiscussionSummary,
                olderSummary,
                relevantMemories.filter { it.type == "summary" || it.type == "project" }
                    .joinToString("\n") { "- ${it.content}" }
            ).filter { it.isNotBlank() }.joinToString("\n\n")
            if (summaryBlock.isNotBlank()) {
                return when (lang.language) {
                    DetectedLanguage.HINGLISH ->
                        "Humne pehle ye cover kiya tha:\n\n$summaryBlock\n\nIsmein se kis hisse se aage badhna hai?"
                    DetectedLanguage.HINDI ->
                        "हमने पहले यह चर्चा की थी:\n\n$summaryBlock\n\nआप किस हिस्से से आगे बढ़ना चाहेंगे?"
                    DetectedLanguage.URDU -> if (lang.preferUrduScript) {
                        "ہم نے پہلے اس موضوع پر بات کی تھی:\n\n$summaryBlock\n\nآپ کس حصے سے آگے بڑھنا چاہیں گے؟"
                    } else {
                        "Humne pehle is mauzu par baat ki thi:\n\n$summaryBlock\n\nAap kis hisse se aage badhna chahenge?"
                    }
                    DetectedLanguage.KASHMIRI -> if (lang.preferUrduScript) {
                        "اسہِ اوس برونٛہہ یِہ کَتھ کٔرمٕژ:\n\n$summaryBlock\n\nتُہؠ کٔمِہ حصٕہ پیٹھہٕ برونٛہہ پَکٕنؠ یِژھِو؟"
                    } else {
                        "Asih oas bronth yih kath kirmits:\n\n$summaryBlock\n\nToh kamih hissa pyetha bronth pakun yichhiv?"
                    }
                    DetectedLanguage.ENGLISH ->
                        "Here's what we covered earlier:\n\n$summaryBlock\n\nWhat part would you like to pick up from?"
                }
            }
            return when (lang.language) {
                DetectedLanguage.HINGLISH ->
                    "Is account mein abhi koi purani saved discussion nahi mili. Jo topic start karna ho batao, wahin se shuru karte hain!"
                else ->
                    "I don't see an earlier saved topic yet in this account. Tell me what you'd like to continue and we can jump right back in."
            }
        }

        if (lower.contains("what did i just ask") || lower.contains("what did i ask") ||
            lower.contains("what was my last question") || lower.contains("what did i just say") ||
            lower.contains("repeat my question") ||
            lower.contains("maine abhi kya pucha") || lower.contains("mera pichla sawal") ||
            lower.contains("मैंने अभी क्या पूछा") || lower.contains("میرا پچھلا سوال")
        ) {
            val prevUserMsg = recentMessages.lastOrNull {
                it.role == "user" && it.content.trim().lowercase() != lower
            }
            return if (prevUserMsg != null) {
                when (lang.language) {
                    DetectedLanguage.HINGLISH -> "Aapka pichhla sawal tha:\n\n> ${prevUserMsg.content.trim()}"
                    DetectedLanguage.HINDI -> "आपका पिछला सवाल था:\n\n> ${prevUserMsg.content.trim()}"
                    DetectedLanguage.URDU -> if (lang.preferUrduScript) {
                        "آپ کا پچھلا سوال یہ تھا:\n\n> ${prevUserMsg.content.trim()}"
                    } else {
                        "Aapka pichhla sawal yeh tha:\n\n> ${prevUserMsg.content.trim()}"
                    }
                    DetectedLanguage.KASHMIRI -> if (lang.preferUrduScript) {
                        "تُہُنٛد برونٛہہ مِیون سوال اوس:\n\n> ${prevUserMsg.content.trim()}"
                    } else {
                        "Tuhund bronthmyon sawal oas:\n\n> ${prevUserMsg.content.trim()}"
                    }
                    DetectedLanguage.ENGLISH -> "Your previous question was:\n\n> ${prevUserMsg.content.trim()}"
                }
            } else {
                when (lang.language) {
                    DetectedLanguage.HINGLISH -> "Yeh is conversation ka aapka pehla sawal hai."
                    DetectedLanguage.HINDI -> "यह इस बातचीत का आपका पहला सवाल है।"
                    DetectedLanguage.URDU -> if (lang.preferUrduScript) {
                        "یہ اس گفتگو کا آپ کا پہلا سوال ہے۔"
                    } else {
                        "Yeh is guftagu ka aapka pehla sawal hai."
                    }
                    DetectedLanguage.KASHMIRI -> if (lang.preferUrduScript) {
                        "یِہ چھُ یَتھ کتھ باتھہِ منٛز تُہُنٛد گوڈٕنیوک سوال۔"
                    } else {
                        "Yih chhu yath kath baathih manz tuhund godnyuk sawal."
                    }
                    DetectedLanguage.ENGLISH -> "This is your first question in our current conversation."
                }
            }
        }

        if (lower.contains("explain that") || lower.contains("explain again") ||
            lower.contains("in simple words") || lower.contains("simpler") || lower.contains("simplify") ||
            lower.contains("asan bhasha") || lower.contains("aasan bhasha") ||
            lower.contains("simple mein samjhao") || lower.contains("phir se samjhao") ||
            lower.contains("आसान भाषा में") || lower.contains("फिर से समझाओ") ||
            lower.contains("آسان الفاظ میں")
        ) {
            val lastAssistantMsg = recentMessages.lastOrNull {
                it.role == "assistant" && !it.errorFlag && it.content.isNotBlank()
            }
            if (lastAssistantMsg != null) {
                val summary = documentProcessor.summarizeDocumentExtractively(lastAssistantMsg.content, maxSentences = 3)
                return when (lang.language) {
                    DetectedLanguage.HINGLISH -> "Aasan shabdon mein:\n\n$summary"
                    DetectedLanguage.HINDI -> "सरल शब्दों में:\n\n$summary"
                    DetectedLanguage.URDU -> if (lang.preferUrduScript) "آسان الفاظ میں:\n\n$summary" else "Aasan alfaaz mein:\n\n$summary"
                    DetectedLanguage.KASHMIRI -> if (lang.preferUrduScript) "آسان لفظن منٛز:\n\n$summary" else "Aasan lafzan manz:\n\n$summary"
                    DetectedLanguage.ENGLISH -> "In simpler terms:\n\n$summary"
                }
            }
        }

        if (EXAMPLE_FOLLOW_UP_REGEX.containsMatchIn(lower)) {
            val prevTopic = recentMessages.lastOrNull {
                it.role == "user" && !it.errorFlag && it.content.trim().lowercase() != lower
            }?.content?.trim()?.take(100)
            val prevAssistant = recentMessages.lastOrNull {
                it.role == "assistant" && !it.errorFlag && it.content.isNotBlank()
            }?.let { documentProcessor.summarizeDocumentExtractively(it.content, maxSentences = 2) }
            if (!prevTopic.isNullOrBlank()) {
                return buildString {
                    if (lang.language == DetectedLanguage.HINGLISH) {
                        append("**\"$prevTopic\"** ke liye full custom example generate karne ke liye internet connect karein ya **Settings** se offline model download karein. ")
                    } else {
                        append("To build an interactive example for **\"$prevTopic\"**, connect online or download an offline model in **Settings**. ")
                    }
                    if (!prevAssistant.isNullOrBlank()) {
                        appendLine()
                        appendLine()
                        append("Core point from earlier: $prevAssistant")
                    }
                }.trim()
            }
        }

        if (lower.contains("who are you") || lower.contains("what is your name") ||
            lower.contains("what's your name") || lower.contains("what can you do") ||
            lower.contains("how can you help") || lower.contains("what do you do") ||
            lower.contains("aap kaun ho") || lower.contains("aap kaun hain") || lower.contains("tum kaun ho") ||
            lower.contains("आप कौन हैं") || lower.contains("آپ کون ہیں")
        ) {
            return when (lang.language) {
                DetectedLanguage.HINGLISH -> buildString {
                    appendLine("Main **Jasper** hoon, aapka personal AI assistant! Main in cheezon mein madad kar sakta hoon:")
                    appendLine()
                    appendLine("- **Sawalon aur Writing mein:** Concepts samjhana, coding help, drafts likhna, aur ideas brainstorm karna.")
                    appendLine("- **Images aur Files:** Photos analyze karna, ya PDF, DOCX, XLSX, CSV, TXT files summarize karna.")
                    appendLine("- **Math, Units aur Dates:** Instant calculations, unit conversions, aur calendar dates nikalna.")
                    appendLine("- **Workspace aur Notes:** **Agent Workspace** aur **Files & Notes** mein tasks manage karna.")
                }
                DetectedLanguage.URDU -> if (lang.preferUrduScript) {
                    "میں **Jasper** ہوں، آپ کا ذاتی AI اسسٹنٹ! میں آپ کی تحریر، کوڈنگ، تصاویر اور دستاویزات کو سمجھنے، اور روزمرہ سوالات کے جوابات دینے میں مدد کر سکتا ہوں۔"
                } else {
                    "Main **Jasper** hoon, aapka personal AI assistant! Main writing, coding, images aur documents analyze karne, aur daily sawalon mein aapki madad kar sakta hoon."
                }
                DetectedLanguage.HINDI ->
                    "मैं **Jasper** हूँ, आपका पर्सनल AI असिस्टेंट! मैं सवालों के जवाब देने, कोडिंग, लेखन, इमेज और दस्तावेज़ समझने में आपकी मदद कर सकता हूँ।"
                DetectedLanguage.KASHMIRI -> if (lang.preferUrduScript) {
                    "بہٕ چھُس **Jasper**، تُہُنٛد ذٲتی AI مددگار! بہٕ ہیکہٕ تُہِہ لیکھنَس، کوڈِنٛگ، فوٹو تہٕ دستاویز سمجھنس تہٕ روزمرہ سوالن منٛز مدد کٔرِتھ۔"
                } else {
                    "Bi chhus **Jasper**, tuhund zaati AI madadgaar! Bi heka tohih leekhnas, coding, photo ti dastaweez samjhnas ti rozmarrah sawalan manz madad karith."
                }
                DetectedLanguage.ENGLISH -> buildString {
                    appendLine("I'm **Jasper**, your personal AI assistant. Here are a few ways I can help:")
                    appendLine()
                    appendLine("- **Questions & Writing:** Brainstorm ideas, draft messages, explain concepts, and help with code.")
                    appendLine("- **Images & Files:** Upload photos for visual inspection, or summarize PDFs and text documents.")
                    appendLine("- **Math, Units & Dates:** Evaluate calculations, convert measurements, and calculate calendar dates.")
                    appendLine("- **Workspace & Notes:** Run structured tasks in **Agent Workspace** or organize notes in **Files & Notes**.")
                }
            }
        }

        val memHint = if (relevantMemories.isNotEmpty() && settings.memoryEnabled) {
            "\n\nI also have your preference in mind: *${relevantMemories.first().content}*."
        } else ""

        return buildString {
            when (lang.language) {
                DetectedLanguage.HINGLISH -> {
                    if (!isOnline) {
                        append("Abhi offline mode mein hoon—complete AI answers ke liye offline model download karein ya internet se connect karein.")
                    } else {
                        append("Haan bilkul! Thoda aur detail mein batao ki aapko kis topic par help chahiye.")
                    }
                    append(memHint)
                    appendLine()
                    appendLine()
                    appendLine("Abhi main bina kisi delay ke yeh bhi kar sakta hoon:")
                    appendLine("- Math calculations, unit conversions aur date math")
                    appendLine("- Uploaded documents aur saved notes summarize/search karna")
                    appendLine("- Purani chat aur saved preferences yaad rakhna")
                }
                DetectedLanguage.HINDI -> {
                    if (!isOnline) {
                        append("अभी ऑफ़लाइन मोड सक्रिय है—पूरे उत्तर के लिए ऑफ़लाइन मॉडल डाउनलोड करें या इंटरनेट से जुड़ें।")
                    } else {
                        append("मैं यहीं हूँ—कृपया थोड़ा और विस्तार से बताइए कि आपको किस विषय में मदद चाहिए।")
                    }
                    append(memHint)
                }
                DetectedLanguage.URDU -> {
                    if (lang.preferUrduScript) {
                        append(if (!isOnline) "اس وقت آف لائن موڈ ہے—مکمل جوابات کے لیے آف لائن ماڈل ڈاؤن لوڈ کریں یا انٹرنیٹ سے منسلک ہوں۔" else "جی بالکل! براہ کرم تھوڑی مزید تفصیل بتائیے کہ آپ کو کس موضوع پر مدد چاہیے۔")
                    } else {
                        append(if (!isOnline) "Abhi offline mode hai—mukammal jawabaat ke liye offline model download karein ya internet se connect karein." else "Ji bilkul! Bara-e-karam thodi mazeed tafseel bataiye ke aapko kis mauzu par madad chahiye.")
                    }
                    append(memHint)
                }
                DetectedLanguage.KASHMIRI -> {
                    if (lang.preferUrduScript) {
                        append(if (!isOnline) "وۄنہِ چھُ آف لائن موڈ—مکمل جواباتن خٲطرٕ آف لائن ماڈل ڈاؤن لوڈ کٔرِو یا انٹرنیٹَس سۭتؠ جُڑِو۔" else "بلکل! مہربٲنی کٔرِتھ تھوڑا مزید وَنِو زِ تُہِہ کَتھ موضوعس پیٹھ مدد یِژھان چِھو۔")
                    } else {
                        append(if (!isOnline) "Woni chhu offline mode—mukammal jawabaatan khaatir offline model download kariw ya internetas seeth judiw." else "Bilkul! Meherbaani karith thoda mazeed waniw zi tohih kath mauzuas pyeth madad yichhan chhiw.")
                    }
                    append(memHint)
                }
                DetectedLanguage.ENGLISH -> {
                    if (!isOnline) {
                        append("I can answer that best once an offline model is downloaded or you reconnect to the internet.")
                    } else {
                        append("I'm right here—tell me a little more about what you'd like help with, and we can work through it together.")
                    }
                    append(memHint)
                    appendLine()
                    appendLine()
                    appendLine("Right now, I can also help directly with:")
                    appendLine("- Math calculations, unit conversions, and date math")
                    appendLine("- Summarizing or searching your uploaded documents and saved notes")
                    appendLine("- Recalling saved preferences and earlier chat topics")
                }
            }
        }
    }

    companion object {
        private val SOURCES_REGEX = Regex("""\b(source|sources|citation|citations|cite|reference|references|link|links)\b""")
        private val GREETING_PREFIX_REGEX = Regex("""^(?:(?:hey|hi|hello|yo|bhai|yaar|dost|bro|janaab|janab)[,:\s-]+)?(?:jasper[,:!\s.-]*)?(?:(?:bhai|yaar|dost|bro|janaab|janab)[,:\s-]+)?""")
        private val GREETING_REGEX = Regex("""^(hi|hello|hey|hii+|helo|namaste|namaskar|assalam(?:\s*o\s*|\s*)alaikum|assalamualaikum|salam|aadaab|good morning|good afternoon|good evening|good night|yo|bye|goodbye|see you|khuda hafiz|allah hafiz|नमस्ते|नमस्कार|السلام علیکم|سلام|آداب)[!?.؟، ]*$""")
        private val THANKS_REGEX = Regex("""^(thanks|thank you|thx|cheers|appreciate it|shukriya|dhanyavaad|dhanyawad|bahut shukriya|meherbani|शुक्रिया|धन्यवाद|شکریہ|شُکریہ)[!?.؟، ]*$""")
        private val HOW_ARE_YOU_REGEX = Regex("""^(how are you(?:\s+(?:doing|today|feeling|now))?|how's it going|how have you been|what's up|what's new|sup|kaise ho|kaise hain|tum kaise ho|aap kaise hain|aap kaise ho|kya haal(?:\s+hai|\s+hain)?|sab theek|kya chhu haal|tuhund kya haal(?: chhu)?|tohi chhiva varai|कैसे हो|आप कैसे हैं|آپ کیسے ہیں|تُہُنٛد کیا حال چھُ|تۆہہِ چِھوا وارے)[!?.؟، ]*$""")
        private val EXAMPLE_FOLLOW_UP_REGEX = Regex("""\b(give\s+(?:me\s+)?an?\s+example|show\s+(?:me\s+)?an?\s+example|for\s+example|ek\s+example\s+do|ek\s+misal\s+do|udaharan\s+do|example\s+please|مثال\s+دیں)\b""")

        fun userRequestedSources(input: String): Boolean =
            SOURCES_REGEX.containsMatchIn(input.lowercase())

        fun isDirectConversationalUtility(understood: UnderstoodInput): Boolean {
            if (understood.intent != TaskIntent.CONVERSATIONAL) return false
            if (understood.referencesEarlierConversation) return true
            val lower = understood.originalText.lowercase().trim()
            val stripped = lower.replace(GREETING_PREFIX_REGEX, "").trim()
            val isGreeting = GREETING_REGEX.matches(stripped)
            val isThanks = THANKS_REGEX.matches(stripped)
            val isHowAreYou = HOW_ARE_YOU_REGEX.matches(stripped)
            val isMetaOrRecall = lower.contains("what did i just ask") ||
                lower.contains("what did i ask") ||
                lower.contains("what was my last question") ||
                lower.contains("what did i just say") ||
                lower.contains("repeat my question") ||
                lower.contains("maine abhi kya pucha") ||
                lower.contains("mera pichla sawal") ||
                lower.contains("मैंने अभी क्या पूछा") ||
                lower.contains("میرا پچھلا سوال") ||
                lower.contains("explain that") ||
                lower.contains("explain again") ||
                lower.contains("in simple words") ||
                lower.contains("simpler") ||
                lower.contains("simplify") ||
                lower.contains("asan bhasha") ||
                lower.contains("aasan bhasha") ||
                lower.contains("simple mein samjhao") ||
                lower.contains("phir se samjhao") ||
                lower.contains("who are you") ||
                lower.contains("what is your name") ||
                lower.contains("what's your name") ||
                lower.contains("what can you do") ||
                lower.contains("how can you help") ||
                lower.contains("what do you do") ||
                lower.contains("aap kaun ho") ||
                lower.contains("aap kaun hain") ||
                lower.contains("tum kaun ho") ||
                lower.contains("आप कौन हैं") ||
                lower.contains("آپ کون ہیں")
            return isGreeting || isThanks || isHowAreYou || isMetaOrRecall
        }
    }
}
