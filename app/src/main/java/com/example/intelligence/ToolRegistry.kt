package com.example.intelligence

import com.example.data.local.NoteDao
import com.example.data.local.SavedDocumentDao
import com.example.data.model.Citation
import com.example.data.model.MemoryType
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentProcessor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

data class ToolDescriptor(
    val name: String,
    val category: String,
    val description: String,
    val inputSchema: String,
    val requiresNetwork: Boolean,
    val requiresUserConfirmation: Boolean
)

data class ToolExecutionResult(
    val toolName: String,
    val success: Boolean,
    val outputText: String,
    val citations: List<Citation> = emptyList(),
    val errorMessage: String? = null
)

class ToolRegistry(
    private val knowledgeEngine: KnowledgeRetrievalEngine,
    private val apiService: KnowledgeApiService,
    private val documentDao: SavedDocumentDao,
    private val documentProcessor: DocumentProcessor,
    private val noteDao: NoteDao
) {
    val availableTools: List<ToolDescriptor> = listOf(
        ToolDescriptor(
            name = "calculator",
            category = "Productivity",
            description = "Evaluates arithmetic, powers, roots, logs, and trigonometric expressions.",
            inputSchema = "{ expression: String }",
            requiresNetwork = false,
            requiresUserConfirmation = false
        ),
        ToolDescriptor(
            name = "unit_converter",
            category = "Productivity",
            description = "Converts length, weight, temperature, volume, speed, data size, and time units.",
            inputSchema = "{ value: Double, fromUnit: String, toUnit: String }",
            requiresNetwork = false,
            requiresUserConfirmation = false
        ),
        ToolDescriptor(
            name = "date_calculator",
            category = "Productivity",
            description = "Calculates date differences, future/past offsets, and current calendar info.",
            inputSchema = "{ query: String }",
            requiresNetwork = false,
            requiresUserConfirmation = false
        ),
        ToolDescriptor(
            name = "wikipedia_search",
            category = "Knowledge",
            description = "Searches Wikipedia & Wikidata for verified summaries and source URLs.",
            inputSchema = "{ query: String }",
            requiresNetwork = true,
            requiresUserConfirmation = false
        ),
        ToolDescriptor(
            name = "web_docs_lookup",
            category = "Knowledge",
            description = "Queries DuckDuckGo Instant Answers and MDN Web Docs.",
            inputSchema = "{ query: String }",
            requiresNetwork = true,
            requiresUserConfirmation = false
        ),
        ToolDescriptor(
            name = "weather_lookup",
            category = "Knowledge",
            description = "Fetches current weather conditions for a location.",
            inputSchema = "{ location: String }",
            requiresNetwork = true,
            requiresUserConfirmation = false
        ),
        ToolDescriptor(
            name = "document_analyzer",
            category = "Files",
            description = "Extracts passages, statistics, and summaries from uploaded PDF/TXT/MD/CSV/JSON files.",
            inputSchema = "{ query: String }",
            requiresNetwork = false,
            requiresUserConfirmation = false
        ),
        ToolDescriptor(
            name = "code_helper",
            category = "Coding",
            description = "Checks bracket balance, line metrics, and formats/explains code snippets.",
            inputSchema = "{ codeOrPrompt: String }",
            requiresNetwork = false,
            requiresUserConfirmation = false
        ),
        ToolDescriptor(
            name = "notes_tool",
            category = "Productivity",
            description = "Searches or creates persistent user notes (creation requests confirmation).",
            inputSchema = "{ action: 'list'|'create', title?: String, content?: String }",
            requiresNetwork = false,
            requiresUserConfirmation = true
        ),
        ToolDescriptor(
            name = "memory_tool",
            category = "Memory",
            description = "Saves user-approved context memories when memory is enabled.",
            inputSchema = "{ content: String, type: MemoryType }",
            requiresNetwork = false,
            requiresUserConfirmation = true
        )
    )

    suspend fun executeCalculator(expression: String): ToolExecutionResult {
        val res = MathEvaluator.evaluate(expression)
        return res.fold(
            onSuccess = {
                val formatted = MathEvaluator.formatResult(it)
                ToolExecutionResult(
                    toolName = "calculator",
                    success = true,
                    outputText = "`$expression` = **$formatted**"
                )
            },
            onFailure = {
                ToolExecutionResult(
                    toolName = "calculator",
                    success = false,
                    outputText = "",
                    errorMessage = it.localizedMessage ?: "Invalid expression"
                )
            }
        )
    }

    fun executeUnitConversion(rawQuery: String): ToolExecutionResult {
        val pattern = Regex(
            """(-?\d+(?:\.\d+)?)\s*([a-zA-Z°]+)\s+(?:to|in|into)\s+([a-zA-Z°]+)""",
            RegexOption.IGNORE_CASE
        )
        val match = pattern.find(rawQuery)
            ?: return ToolExecutionResult(
                toolName = "unit_converter",
                success = false,
                outputText = "",
                errorMessage = "Could not parse conversion pattern (e.g., '25 km to miles' or '72 F to C')."
            )

        val value = match.groupValues[1].toDoubleOrNull()
            ?: return ToolExecutionResult("unit_converter", false, "", errorMessage = "Invalid number")
        val from = normalizeUnit(match.groupValues[2])
        val to = normalizeUnit(match.groupValues[3])

        val converted = convertUnits(value, from, to)
            ?: return ToolExecutionResult(
                toolName = "unit_converter",
                success = false,
                outputText = "",
                errorMessage = "Unsupported conversion between '$from' and '$to'."
            )

        val formatted = MathEvaluator.formatResult(converted)
        return ToolExecutionResult(
            toolName = "unit_converter",
            success = true,
            outputText = "$value $from = **$formatted $to**"
        )
    }

    fun executeDateCalculation(query: String): ToolExecutionResult {
        val today = LocalDate.now()
        val lower = query.lowercase()
        val isoDates = Regex("""\d{4}-\d{2}-\d{2}""").findAll(query).mapNotNull {
            runCatching { LocalDate.parse(it.value) }.getOrNull()
        }.toList()

        if (isoDates.size >= 2) {
            val days = ChronoUnit.DAYS.between(isoDates[0], isoDates[1])
            return ToolExecutionResult(
                toolName = "date_calculator",
                success = true,
                outputText = "Between **${isoDates[0]}** and **${isoDates[1]}**: **${kotlin.math.abs(days)} days** (${days} signed days)."
            )
        }

        val addMatch = Regex("""(\d+)\s+(day|days|week|weeks|month|months|year|years)\s+(from now|ago|from today|later)?""", RegexOption.IGNORE_CASE)
            .find(lower)
        if (addMatch != null) {
            val amount = addMatch.groupValues[1].toLongOrNull() ?: 0L
            val unit = addMatch.groupValues[2]
            val isAgo = lower.contains("ago") || lower.contains("before")
            val signed = if (isAgo) -amount else amount
            val target = when {
                unit.startsWith("day") -> today.plusDays(signed)
                unit.startsWith("week") -> today.plusWeeks(signed)
                unit.startsWith("month") -> today.plusMonths(signed)
                unit.startsWith("year") -> today.plusYears(signed)
                else -> today
            }
            val fmt = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault())
            return ToolExecutionResult(
                toolName = "date_calculator",
                success = true,
                outputText = "${if (isAgo) "$amount $unit ago" else "$amount $unit from today"}: **${target.format(fmt)}** (`$target`)."
            )
        }

        val fmt = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault())
        return ToolExecutionResult(
            toolName = "date_calculator",
            success = true,
            outputText = "Today's date is **${today.format(fmt)}** (`$today`)."
        )
    }

    suspend fun executeKnowledgeSearch(
        userId: String,
        query: String,
        allowOnline: Boolean,
        isOnline: Boolean,
        preferDocs: Boolean = false
    ): ToolExecutionResult {
        val result = knowledgeEngine.search(userId, query, allowOnline, isOnline, preferDocs)
        if (result.items.isEmpty()) {
            val errMsg = if (!allowOnline) {
                "Online knowledge retrieval is disabled in Settings, and no matching offline cache entry was found."
            } else if (!isOnline) {
                "Device is offline and no cached article matched '$query'."
            } else {
                "No public encyclopedic entries matched '$query'."
            }
            return ToolExecutionResult(
                toolName = if (preferDocs) "web_docs_lookup" else "wikipedia_search",
                success = false,
                outputText = errMsg,
                errorMessage = result.sourceErrors.joinToString("; ").ifBlank { errMsg }
            )
        }
        val body = result.items.joinToString("\n\n") { item ->
            "### ${item.title}\n${item.summary}"
        }
        return ToolExecutionResult(
            toolName = if (preferDocs) "web_docs_lookup" else "wikipedia_search",
            success = true,
            outputText = body,
            citations = result.items.map { it.toCitation() }
        )
    }

    suspend fun searchLiveKnowledgeItems(
        userId: String,
        query: String,
        preferDocs: Boolean = false
    ): KnowledgeSearchResult = knowledgeEngine.search(
        userId = userId,
        query = query,
        allowOnline = true,
        isOnline = true,
        preferDocs = preferDocs
    )

    suspend fun executeWeatherLookup(location: String, allowOnline: Boolean, isOnline: Boolean): ToolExecutionResult {
        if (!allowOnline || !isOnline) {
            return ToolExecutionResult(
                toolName = "weather_lookup",
                success = false,
                outputText = "Weather lookup requires an active internet connection and Online Knowledge enabled.",
                errorMessage = "Offline or disabled"
            )
        }
        return apiService.fetchOpenMeteoWeather(location).fold(
            onSuccess = { item ->
                ToolExecutionResult(
                    toolName = "weather_lookup",
                    success = true,
                    outputText = item.summary,
                    citations = listOf(item.toCitation())
                )
            },
            onFailure = { e ->
                ToolExecutionResult(
                    toolName = "weather_lookup",
                    success = false,
                    outputText = "Unable to fetch weather for '$location': ${e.localizedMessage}",
                    errorMessage = e.localizedMessage
                )
            }
        )
    }

    suspend fun executeDocumentAnalysis(userId: String, query: String): ToolExecutionResult {
        val docs = documentDao.getDocumentsOnce(userId)
        if (docs.isEmpty()) {
            return ToolExecutionResult(
                toolName = "document_analyzer",
                success = false,
                outputText = "No uploaded text or PDF documents found for your account.",
                errorMessage = "No documents"
            )
        }
        val targetDoc = docs.first()
        val summary = documentProcessor.summarizeDocumentExtractively(targetDoc.extractedText, maxSentences = 4)
        val passages = documentProcessor.searchDocumentPassages(targetDoc.extractedText, query, maxPassages = 3)
        val text = buildString {
            appendLine("**Document:** `${targetDoc.name}` (${targetDoc.wordCount} words, ${targetDoc.pageCount} page(s))")
            appendLine()
            appendLine("**Key Takeaways (Extractive):**")
            appendLine(summary)
            if (passages.isNotEmpty()) {
                appendLine()
                appendLine("**Most Relevant Passages:**")
                passages.forEachIndexed { i, p ->
                    appendLine("${i + 1}. $p")
                    appendLine()
                }
            }
        }
        return ToolExecutionResult(
            toolName = "document_analyzer",
            success = true,
            outputText = text.trim()
        )
    }

    fun executeCodeHelper(promptOrCode: String): ToolExecutionResult {
        val codeMatch = Regex("```[a-zA-Z]*\\n([\\s\\S]*?)```").find(promptOrCode)
        val code = codeMatch?.groupValues?.get(1) ?: promptOrCode
        val lines = code.lines()
        val openParens = code.count { it == '(' }
        val closeParens = code.count { it == ')' }
        val openBraces = code.count { it == '{' }
        val closeBraces = code.count { it == '}' }
        val openBrackets = code.count { it == '[' }
        val closeBrackets = code.count { it == ']' }

        val balanceIssues = mutableListOf<String>()
        if (openParens != closeParens) balanceIssues.add("Parentheses mismatch: `(`=$openParens vs `)`=$closeParens")
        if (openBraces != closeBraces) balanceIssues.add("Braces mismatch: `{`=$openBraces vs `}`=$closeBraces")
        if (openBrackets != closeBrackets) balanceIssues.add("Brackets mismatch: `[`=$openBrackets vs `]`=$closeBrackets")

        val report = buildString {
            appendLine("**Static Code Inspection**")
            appendLine("- Lines: ${lines.size}, Non-empty lines: ${lines.count { it.isNotBlank() }}")
            if (balanceIssues.isEmpty()) {
                appendLine("- Delimiter balance: All `()`, `{}`, `[]` delimiters are balanced.")
            } else {
                appendLine("- Potential syntax issues detected:")
                balanceIssues.forEach { appendLine("  - $it") }
            }
        }
        return ToolExecutionResult(
            toolName = "code_helper",
            success = true,
            outputText = report.trim()
        )
    }

    suspend fun executeNotesSearch(userId: String, query: String): ToolExecutionResult {
        val notes = noteDao.getNotesOnce(userId)
        val matches = if (query.isBlank()) notes.take(5) else {
            val tokens = query.lowercase().split(Regex("\\s+")).filter { it.length >= 3 }
            notes.filter { note ->
                val hay = "${note.title} ${note.content} ${note.tags}".lowercase()
                tokens.any { hay.contains(it) }
            }.ifEmpty { notes.take(3) }
        }
        if (matches.isEmpty()) {
            return ToolExecutionResult("notes_tool", true, "No saved notes matched your query.")
        }
        val text = matches.joinToString("\n\n") { "**${it.title}**\n${it.content.take(300)}" }
        return ToolExecutionResult("notes_tool", true, text)
    }

    private fun normalizeUnit(u: String): String = when (u.lowercase().trim()) {
        "km", "kilometer", "kilometers" -> "km"
        "m", "meter", "meters" -> "m"
        "cm", "centimeter", "centimeters" -> "cm"
        "mm", "millimeter", "millimeters" -> "mm"
        "mi", "mile", "miles" -> "miles"
        "ft", "foot", "feet" -> "ft"
        "in", "inch", "inches" -> "in"
        "yd", "yard", "yards" -> "yd"
        "kg", "kilogram", "kilograms" -> "kg"
        "g", "gram", "grams" -> "g"
        "lb", "lbs", "pound", "pounds" -> "lb"
        "oz", "ounce", "ounces" -> "oz"
        "c", "°c", "celsius" -> "C"
        "f", "°f", "fahrenheit" -> "F"
        "k", "kelvin" -> "K"
        "l", "liter", "liters" -> "L"
        "ml", "milliliter", "milliliters" -> "mL"
        "gal", "gallon", "gallons" -> "gal"
        "mb", "megabyte", "megabytes" -> "MB"
        "gb", "gigabyte", "gigabytes" -> "GB"
        "tb", "terabyte", "terabytes" -> "TB"
        "kb", "kilobyte", "kilobytes" -> "KB"
        else -> u
    }

    private fun convertUnits(value: Double, from: String, to: String): Double? {
        // Temperature
        if (from in listOf("C", "F", "K") && to in listOf("C", "F", "K")) {
            val celsius = when (from) {
                "C" -> value
                "F" -> (value - 32.0) * 5.0 / 9.0
                "K" -> value - 273.15
                else -> return null
            }
            return when (to) {
                "C" -> celsius
                "F" -> celsius * 9.0 / 5.0 + 32.0
                "K" -> celsius + 273.15
                else -> null
            }
        }
        // Length -> meters
        val lengthFactors = mapOf(
            "mm" to 0.001, "cm" to 0.01, "m" to 1.0, "km" to 1000.0,
            "in" to 0.0254, "ft" to 0.3048, "yd" to 0.9144, "miles" to 1609.344
        )
        if (from in lengthFactors && to in lengthFactors) {
            return value * lengthFactors[from]!! / lengthFactors[to]!!
        }
        // Mass -> grams
        val massFactors = mapOf("g" to 1.0, "kg" to 1000.0, "oz" to 28.349523125, "lb" to 453.59237)
        if (from in massFactors && to in massFactors) {
            return value * massFactors[from]!! / massFactors[to]!!
        }
        // Volume -> mL
        val volFactors = mapOf("mL" to 1.0, "L" to 1000.0, "gal" to 3785.411784)
        if (from in volFactors && to in volFactors) {
            return value * volFactors[from]!! / volFactors[to]!!
        }
        // Data -> KB (1024-based)
        val dataFactors = mapOf("KB" to 1.0, "MB" to 1024.0, "GB" to 1048576.0, "TB" to 1073741824.0)
        if (from in dataFactors && to in dataFactors) {
            return value * dataFactors[from]!! / dataFactors[to]!!
        }
        return null
    }
}
