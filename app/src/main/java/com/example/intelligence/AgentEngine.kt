package com.example.intelligence

import com.example.data.model.AgentStatus
import com.example.data.model.AgentStep
import com.example.data.model.Citation
import com.example.data.model.UserSettingsRecord

data class AgentPlan(
    val goal: String,
    val steps: List<AgentStep>
)

data class AgentStepExecutionOutput(
    val updatedStep: AgentStep,
    val citations: List<Citation> = emptyList(),
    val noteToSave: Pair<String, String>? = null
)

class AgentEngine(
    private val inputEngine: InputUnderstandingEngine,
    private val toolRegistry: ToolRegistry
) {
    fun buildPlan(goal: String, hasDocuments: Boolean, saveSummaryNote: Boolean): AgentPlan {
        val understood = inputEngine.analyze(goal, hasAttachedOrSavedDocs = hasDocuments)
        val steps = mutableListOf<AgentStep>()
        var idx = 0

        steps.add(
            AgentStep(
                stepIndex = idx++,
                title = "Analyze Goal & Constraints",
                description = "Classify task intent (${understood.intent.name.lowercase().replace('_', ' ')}) and select verifiable tools.",
                toolName = "input_analyzer",
                toolInputSummary = goal.take(120),
                status = "pending",
                requiresPermission = false
            )
        )

        when (understood.intent) {
            TaskIntent.MATH_CALCULATION -> {
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Evaluate Mathematical Expression",
                        description = "Run deterministic recursive-descent math parser.",
                        toolName = "calculator",
                        toolInputSummary = understood.mathExpression ?: goal,
                        status = "pending"
                    )
                )
            }
            TaskIntent.UNIT_CONVERSION -> {
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Convert Units",
                        description = "Perform exact unit conversion.",
                        toolName = "unit_converter",
                        toolInputSummary = goal,
                        status = "pending"
                    )
                )
            }
            TaskIntent.WEATHER -> {
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Query Open-Meteo Weather API",
                        description = "Fetch real-time meteorological readings.",
                        toolName = "weather_lookup",
                        toolInputSummary = understood.weatherLocation ?: goal,
                        status = "pending"
                    )
                )
            }
            TaskIntent.DOCUMENT_ANALYSIS -> {
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Extract & Analyze Document",
                        description = "Parse uploaded document text and rank matching passages.",
                        toolName = "document_analyzer",
                        toolInputSummary = goal,
                        status = "pending"
                    )
                )
            }
            TaskIntent.CODING_HELP -> {
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Inspect Code Structure",
                        description = "Run static delimiter and line structure check.",
                        toolName = "code_helper",
                        toolInputSummary = goal.take(120),
                        status = "pending"
                    )
                )
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Search Developer Documentation",
                        description = "Query MDN Web Docs & Wikipedia/Wikidata references.",
                        toolName = "web_docs_lookup",
                        toolInputSummary = goal,
                        status = "pending"
                    )
                )
            }
            else -> {
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Search Wikipedia & Wikidata",
                        description = "Retrieve primary encyclopedic summaries and canonical URLs.",
                        toolName = "wikipedia_search",
                        toolInputSummary = goal,
                        status = "pending"
                    )
                )
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Cross-Check Instant Knowledge & Docs",
                        description = "Query DuckDuckGo Instant Answers and MDN references.",
                        toolName = "web_docs_lookup",
                        toolInputSummary = goal,
                        status = "pending"
                    )
                )
                if (hasDocuments) {
                    steps.add(
                        AgentStep(
                            stepIndex = idx++,
                            title = "Check Local Uploaded Documents",
                            description = "Cross-reference user's uploaded PDF/text files.",
                            toolName = "document_analyzer",
                            toolInputSummary = goal,
                            status = "pending"
                        )
                    )
                }
            }
        }

        if (saveSummaryNote) {
            steps.add(
                AgentStep(
                    stepIndex = idx++,
                    title = "Save Research Report to Notes",
                    description = "Persist the synthesized report into your account Notes (requires permission).",
                    toolName = "notes_tool",
                    toolInputSummary = "Save note: ${goal.take(60)}",
                    status = "pending",
                    requiresPermission = true
                )
            )
        }

        steps.add(
            AgentStep(
                stepIndex = idx,
                title = "Compile Structured Report",
                description = "Organize verified findings, limitations, and source citations.",
                toolName = "report_synthesizer",
                toolInputSummary = "Synthesize ${steps.size} step results",
                status = "pending"
            )
        )

        return AgentPlan(goal = goal, steps = steps)
    }

    suspend fun executeStep(
        userId: String,
        goal: String,
        step: AgentStep,
        priorOutputs: List<AgentStep>,
        priorCitations: List<Citation>,
        settings: UserSettingsRecord,
        isOnline: Boolean
    ): AgentStepExecutionOutput {
        return when (step.toolName) {
            "input_analyzer" -> {
                val understood = inputEngine.analyze(goal, hasAttachedOrSavedDocs = false)
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = "completed",
                        outputSummary = "Classified intent: ${understood.intent.name}; keywords: ${understood.entities.joinToString(", ").ifBlank { "none" }}."
                    )
                )
            }
            "calculator" -> {
                val res = toolRegistry.executeCalculator(step.toolInputSummary)
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = if (res.success) "completed" else "failed",
                        outputSummary = res.outputText,
                        errorMessage = res.errorMessage ?: ""
                    )
                )
            }
            "unit_converter" -> {
                val res = toolRegistry.executeUnitConversion(step.toolInputSummary)
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = if (res.success) "completed" else "failed",
                        outputSummary = res.outputText,
                        errorMessage = res.errorMessage ?: ""
                    )
                )
            }
            "weather_lookup" -> {
                val res = toolRegistry.executeWeatherLookup(
                    location = step.toolInputSummary,
                    allowOnline = settings.webKnowledgeEnabled,
                    isOnline = isOnline
                )
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = if (res.success) "completed" else "failed",
                        outputSummary = res.outputText,
                        errorMessage = res.errorMessage ?: ""
                    ),
                    citations = res.citations
                )
            }
            "wikipedia_search" -> {
                val res = toolRegistry.executeKnowledgeSearch(
                    query = goal,
                    allowOnline = settings.webKnowledgeEnabled,
                    isOnline = isOnline,
                    preferDocs = false
                )
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = if (res.success) "completed" else "failed",
                        outputSummary = if (res.success) "Retrieved ${res.citations.size} Wikipedia/Wikidata source(s)." else res.outputText,
                        errorMessage = res.errorMessage ?: ""
                    ),
                    citations = res.citations
                )
            }
            "web_docs_lookup" -> {
                val res = toolRegistry.executeKnowledgeSearch(
                    query = goal,
                    allowOnline = settings.webKnowledgeEnabled,
                    isOnline = isOnline,
                    preferDocs = true
                )
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = if (res.success) "completed" else "failed",
                        outputSummary = if (res.success) "Cross-checked ${res.citations.size} public/doc source(s)." else res.outputText,
                        errorMessage = res.errorMessage ?: ""
                    ),
                    citations = res.citations
                )
            }
            "document_analyzer" -> {
                val res = toolRegistry.executeDocumentAnalysis(userId, goal)
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = if (res.success) "completed" else "failed",
                        outputSummary = res.outputText.take(800),
                        errorMessage = res.errorMessage ?: ""
                    )
                )
            }
            "code_helper" -> {
                val res = toolRegistry.executeCodeHelper(goal)
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = "completed",
                        outputSummary = res.outputText
                    )
                )
            }
            "notes_tool" -> {
                val report = buildFinalReport(goal, priorOutputs, priorCitations)
                val title = "Agent Report: ${goal.take(60)}"
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = "completed",
                        outputSummary = "Saved report to Notes as '$title'."
                    ),
                    noteToSave = title to report
                )
            }
            else -> {
                val report = buildFinalReport(goal, priorOutputs, priorCitations)
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = "completed",
                        outputSummary = report
                    )
                )
            }
        }
    }

    fun buildFinalReport(
        goal: String,
        steps: List<AgentStep>,
        citations: List<Citation>
    ): String = buildString {
        appendLine("## Agent Report: $goal")
        appendLine()
        val succeeded = steps.filter { it.status == "completed" && it.toolName != "report_synthesizer" }
        val failed = steps.filter { it.status == "failed" }

        if (succeeded.isNotEmpty()) {
            appendLine("### Executed Findings")
            succeeded.forEach { s ->
                if (s.outputSummary.isNotBlank()) {
                    appendLine("- **${s.title}** (`${s.toolName}`): ${s.outputSummary}")
                }
            }
            appendLine()
        }

        val uniqueCitations = citations.distinctBy { it.url.ifBlank { it.title } }
        if (uniqueCitations.isNotEmpty()) {
            appendLine("### Verified Sources")
            uniqueCitations.forEachIndexed { idx, c ->
                appendLine("${idx + 1}. **${c.title}** *(${c.source})*")
                appendLine("   ${c.snippet}")
                if (c.url.isNotBlank()) appendLine("   Source: ${c.url}")
                appendLine()
            }
        }

        if (failed.isNotEmpty()) {
            appendLine("### Limitations & Unreachable Steps")
            failed.forEach { f ->
                appendLine("- **${f.title}:** ${f.errorMessage.ifBlank { f.outputSummary }}")
            }
        }
    }.trim()
}
