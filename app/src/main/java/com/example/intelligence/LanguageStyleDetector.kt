package com.example.intelligence

enum class DetectedLanguage {
    ENGLISH,
    HINGLISH,
    HINDI,
    URDU,
    KASHMIRI
}

data class LanguageStyleResolution(
    val language: DetectedLanguage,
    val preferUrduScript: Boolean = false
)

/**
 * Automatically detects the natural language and script of a user turn across
 * English, Hinglish (Latin-script Hindi/Urdu), Hindi (Devanagari), Urdu
 * (Nastaliq/Arabic script or polite Roman Urdu), and Kashmiri (Koshur in
 * Perso-Arabic or Roman script), while respecting explicit language requests
 * (e.g. "Explain AI in Hinglish", "in Kashmiri") or language settings.
 */
object LanguageStyleDetector {

    private val URDU_SCRIPT_REGEX = Regex("[\\u0600-\\u06FF\\u0750-\\u077F\\uFB50-\\uFDFF\\uFE70-\\uFEFF]")
    private val KASHMIRI_SCRIPT_CHAR_REGEX = Regex("[\\u0622\\u0672\\u0673\\u06C6\\u06C9\\u06CE\\u06D0\\u08A8\\u06C4\\u06BE]")
    private val KASHMIRI_SPECIFIC_CHAR_REGEX = Regex("[\\u0672\\u0673\\u06C4\\u06C6\\u06C9\\u06CE\\u08A8]")
    private val DEVANAGARI_SCRIPT_REGEX = Regex("[\\u0900-\\u097F]")
    private val EXPLICIT_KASHMIRI_REGEX = Regex(
        """\b(?:in\s+kashmiri|kashmiri\s+mein|kashmiri\s+me|in\s+koshur|koshur\s+mein|کٲشُر|کٲشِر|کٲشر|کشمیری\s+میں)\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXPLICIT_HINGLISH_REGEX = Regex(
        """\b(?:in\s+hinglish|hinglish\s+mein|hinglish\s+me|hinglish)\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXPLICIT_HINDI_REGEX = Regex(
        """\b(?:in\s+hindi|hindi\s+mein|hindi\s+me|हिंदी\s+में)\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXPLICIT_URDU_REGEX = Regex(
        """\b(?:in\s+urdu|urdu\s+mein|urdu\s+me|اردو\s+میں)\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXPLICIT_ENGLISH_REGEX = Regex(
        """\b(?:in\s+english|english\s+mein|english\s+me)\b""",
        RegexOption.IGNORE_CASE
    )

    private val KASHMIRI_ROMAN_MARKERS = setOf(
        "koshur", "kashur", "kashmiri", "tuhund", "myon", "chhus", "chhas", "chhuk",
        "chhukh", "chhu", "chha", "varai", "warai", "waaryah", "waryah", "aslam",
        "poz", "ti", "tohi", "toh", "kya", "chhiv", "chhi", "rozan", "wandan",
        "shukriya", "panun", "kath", "katha", "bahaar"
    )

    private val KASHMIRI_STRONG_ROMAN_SIGNALS = setOf(
        "koshur", "kashur", "tuhund", "myon", "chhus", "chhas", "chhuk",
        "chhukh", "varai", "warai", "waaryah", "waryah", "chhiv", "panun"
    )

    private val URDU_ROMAN_MARKERS = setOf(
        "assalam", "assalamualaikum", "salam", "walaikum", "janaab", "janab",
        "meherbani", "shukriya", "khush", "mizaj", "tashreef", "bataiye",
        "kijiye", "aadaab", "farq", "madad", "mashwara", "behtareen",
        "shandar", "zaroor", "bilkul", "baraye", "karam", "khuda", "hafiz"
    )

    private val HINGLISH_MARKERS = setOf(
        "bhai", "yaar", "dost", "namaste", "namaskar", "kaise", "kaisa", "kaisi",
        "kya", "haal", "hai", "hain", "hoon", "hum", "tum", "aap", "mera",
        "meri", "mere", "tumhara", "aapka", "karo", "krna", "karna", "karke",
        "samjhao", "samjha", "batao", "btao", "chahiye", "matlab", "kyu", "kyun",
        "kyunki", "agar", "lekin", "magar", "theek", "thik", "sab", "nahi",
        "nahin", "haan", "hanji", "accha", "acha", "bahut", "bohot", "yaad",
        "rakhna", "rakho", "asan", "aasan", "bhasha", "mein", "pe", "par",
        "se", "ko", "ka", "ki", "ke", "abhi", "pucha", "puchha", "pichla",
        "sawal", "jawab", "farq", "fark", "aur", "ek", "do", "udaharan",
        "dhanyawad", "dhanyavaad", "shukriya", "madad", "sakhte", "sakta",
        "sakti", "raha", "rahi", "rahe", "hun", "ho"
    )

    private val STRONG_HINGLISH_SIGNALS = setOf(
        "bhai", "yaar", "namaste", "namaskar", "kaise", "kya", "haal", "hain",
        "hoon", "aap", "tum", "samjhao", "batao", "chahiye", "matlab", "kyu",
        "kyun", "kyunki", "theek", "nahi", "nahin", "haan", "accha", "acha",
        "bahut", "yaad", "rakhna", "aasan", "asan", "bhasha", "pucha", "sawal",
        "dhanyawad", "dhanyavaad", "shukriya", "sakta", "sakti", "farq"
    )

    private val WORD_SPLIT_REGEX = Regex("[^\\p{L}\\p{N}]+")

    fun resolve(userInput: String, preferredLanguageSetting: String = "English"): LanguageStyleResolution {
        val text = userInput.trim()

        // 1. Explicit language directives in the message itself always win
        when {
            EXPLICIT_KASHMIRI_REGEX.containsMatchIn(text) -> {
                val hasPersoArabic = URDU_SCRIPT_REGEX.containsMatchIn(text) || KASHMIRI_SCRIPT_CHAR_REGEX.containsMatchIn(text)
                return LanguageStyleResolution(DetectedLanguage.KASHMIRI, preferUrduScript = hasPersoArabic)
            }
            EXPLICIT_URDU_REGEX.containsMatchIn(text) -> {
                val hasUrduScript = URDU_SCRIPT_REGEX.containsMatchIn(text)
                return LanguageStyleResolution(DetectedLanguage.URDU, preferUrduScript = hasUrduScript)
            }
            EXPLICIT_HINDI_REGEX.containsMatchIn(text) -> {
                return LanguageStyleResolution(
                    language = DetectedLanguage.HINDI,
                    preferUrduScript = false
                )
            }
            EXPLICIT_HINGLISH_REGEX.containsMatchIn(text) -> {
                return LanguageStyleResolution(DetectedLanguage.HINGLISH, preferUrduScript = false)
            }
            EXPLICIT_ENGLISH_REGEX.containsMatchIn(text) -> {
                return LanguageStyleResolution(DetectedLanguage.ENGLISH, preferUrduScript = false)
            }
        }

        // 2. Native scripts (Kashmiri Perso-Arabic vs Urdu / Arabic vs Devanagari Hindi)
        if (KASHMIRI_SPECIFIC_CHAR_REGEX.containsMatchIn(text)) {
            return LanguageStyleResolution(DetectedLanguage.KASHMIRI, preferUrduScript = true)
        }
        if (URDU_SCRIPT_REGEX.containsMatchIn(text)) {
            return if (preferredLanguageSetting.equals("Kashmiri", ignoreCase = true)) {
                LanguageStyleResolution(DetectedLanguage.KASHMIRI, preferUrduScript = true)
            } else {
                LanguageStyleResolution(DetectedLanguage.URDU, preferUrduScript = true)
            }
        }
        if (DEVANAGARI_SCRIPT_REGEX.containsMatchIn(text)) {
            return LanguageStyleResolution(DetectedLanguage.HINDI, preferUrduScript = false)
        }

        // 3. Romanized Kashmiri / Urdu / Hinglish lexicon detection
        val tokens = text.lowercase()
            .split(WORD_SPLIT_REGEX)
            .filter { it.isNotBlank() }

        val kashmiriStrongHits = tokens.count { it in KASHMIRI_STRONG_ROMAN_SIGNALS }
        val kashmiriTotalHits = tokens.count { it in KASHMIRI_ROMAN_MARKERS }
        if (kashmiriStrongHits >= 1 || kashmiriTotalHits >= 2) {
            return LanguageStyleResolution(DetectedLanguage.KASHMIRI, preferUrduScript = false)
        }

        val urduSpecificHits = tokens.count { it in URDU_ROMAN_MARKERS }
        val hinglishTotalHits = tokens.count { it in HINGLISH_MARKERS }
        val strongHits = tokens.count { it in STRONG_HINGLISH_SIGNALS }

        if (urduSpecificHits >= 1 && (hinglishTotalHits >= 1 || tokens.any { it in setOf("assalam", "assalamualaikum", "salam", "janaab", "janab", "meherbani", "mizaj", "aadaab") })) {
            val isExplicitGreetingUrdu = tokens.any { it in setOf("assalam", "assalamualaikum", "salam", "janaab", "janab", "mizaj", "aadaab", "meherbani") }
            if (isExplicitGreetingUrdu) {
                return LanguageStyleResolution(DetectedLanguage.URDU, preferUrduScript = false)
            }
        }

        // Avoid false positives on short English words that happen to overlap ("ho", "do", "me", "se", "par", "hum")
        val hasRealHinglishSignal = strongHits >= 1 || hinglishTotalHits >= 2
        if (hasRealHinglishSignal) {
            return LanguageStyleResolution(DetectedLanguage.HINGLISH, preferUrduScript = false)
        }

        // 4. Explicit user preference in Settings (when not "English" or "Auto")
        val setting = preferredLanguageSetting.trim()
        return when {
            setting.equals("Hinglish", ignoreCase = true) ->
                LanguageStyleResolution(DetectedLanguage.HINGLISH, preferUrduScript = false)
            setting.equals("Hindi", ignoreCase = true) ->
                LanguageStyleResolution(DetectedLanguage.HINDI, preferUrduScript = false)
            setting.equals("Urdu", ignoreCase = true) ->
                LanguageStyleResolution(DetectedLanguage.URDU, preferUrduScript = true)
            setting.equals("Kashmiri", ignoreCase = true) ->
                LanguageStyleResolution(DetectedLanguage.KASHMIRI, preferUrduScript = false)
            else -> LanguageStyleResolution(DetectedLanguage.ENGLISH, preferUrduScript = false)
        }
    }

    fun promptDirective(userInput: String, preferredLanguageSetting: String): String {
        val resolved = resolve(userInput, preferredLanguageSetting)
        return when (resolved.language) {
            DetectedLanguage.KASHMIRI -> if (resolved.preferUrduScript) {
                "Reply naturally in polite, warm Kashmiri (Koshur) using Perso-Arabic Kashmiri script (کٲشُر)."
            } else {
                "Reply naturally in polite, warm Roman Kashmiri (Koshur) matching the user's conversational tone."
            }
            DetectedLanguage.HINGLISH ->
                "Reply naturally in Hinglish (warm conversational Hindi-English mix in Latin/English script, clear and friendly)."
            DetectedLanguage.HINDI ->
                "Reply naturally in clear, polite Hindi (using Devanagari script if the user wrote in Devanagari, or clear natural Hindi matching their tone)."
            DetectedLanguage.URDU -> if (resolved.preferUrduScript) {
                "Reply naturally in polite, clear Urdu using Urdu script (اردو)."
            } else {
                "Reply naturally in polite, warm Roman Urdu matching the user's conversational tone."
            }
            DetectedLanguage.ENGLISH -> when {
                preferredLanguageSetting.equals("Auto", ignoreCase = true) ->
                    "Reply naturally in the same language and script as the user's message."
                preferredLanguageSetting.isNotBlank() &&
                    !preferredLanguageSetting.equals("English", ignoreCase = true) ->
                    "Reply naturally in $preferredLanguageSetting."
                else ->
                    "Automatically match the user's language and script naturally (English, Hinglish, Hindi, Urdu, or Kashmiri)."
            }
        }
    }
}
