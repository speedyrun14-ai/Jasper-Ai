package com.example.intelligence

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
        if (ResponseBehaviorPolicy.detectConfidentialityProbe(goal) != null) {
            return AgentPlan(
                goal = goal,
                steps = listOf(
                    AgentStep(
                        stepIndex = 0,
                        title = "Review Request",
                        description = "Respond clearly while keeping internal details private.",
                        toolName = "policy_guard",
                        toolInputSummary = "Standard response",
                        status = "pending",
                        requiresPermission = false
                    )
                )
            )
        }

        val understood = inputEngine.analyze(goal, hasAttachedOrSavedDocs = hasDocuments)
        val steps = mutableListOf<AgentStep>()
        var idx = 0

        steps.add(
            AgentStep(
                stepIndex = idx++,
                title = "Understand Goal",
                description = "Identify key topics and select the best steps for your request.",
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
                        title = "Calculate Expression",
                        description = "Compute the requested mathematical expression.",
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
                        description = "Convert between the requested units.",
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
                        title = "Check Current Weather",
                        description = "Look up current weather conditions for the requested location.",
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
                        title = "Analyze Document",
                        description = "Review your uploaded file and extract key passages.",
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
                        description = "Review formatting and syntax delimiters.",
                        toolName = "code_helper",
                        toolInputSummary = goal.take(120),
                        status = "pending"
                    )
                )
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Look Up Developer Documentation",
                        description = "Check relevant technical references and documentation.",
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
                        title = "Research Topic Overview",
                        description = "Gather background information and key facts.",
                        toolName = "wikipedia_search",
                        toolInputSummary = goal,
                        status = "pending"
                    )
                )
                steps.add(
                    AgentStep(
                        stepIndex = idx++,
                        title = "Cross-Check Supporting References",
                        description = "Verify additional reference details and links.",
                        toolName = "web_docs_lookup",
                        toolInputSummary = goal,
                        status = "pending"
                    )
                )
                if (hasDocuments) {
                    steps.add(
                        AgentStep(
                            stepIndex = idx++,
                            title = "Review Uploaded Documents",
                            description = "Check your saved files for relevant context.",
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
                    title = "Save Summary to Notes",
                    description = "Save the finished report to your Notes (asks permission first).",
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
                title = "Compile Final Report",
                description = "Organize findings and verified sources into a clear summary.",
                toolName = "report_synthesizer",
                toolInputSummary = "Summarize findings",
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
        ResponseBehaviorPolicy.detectConfidentialityProbe(goal)?.let { category ->
            val safeReply = ResponseBehaviorPolicy.buildConfidentialResponse(category, goal)
            return AgentStepExecutionOutput(
                updatedStep = step.copy(
                    status = "completed",
                    outputSummary = safeReply
                )
            )
        }

        return when (step.toolName) {
            "policy_guard" -> {
                val safeReply = ResponseBehaviorPolicy.buildConfidentialResponse(
                    ProbeCategory.SYSTEM_INSTRUCTIONS,
                    goal
                )
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = "completed",
                        outputSummary = safeReply
                    )
                )
            }
            "input_analyzer" -> {
                val understood = inputEngine.analyze(goal, hasAttachedOrSavedDocs = false)
                val focus = understood.entities.joinToString(", ").ifBlank { goal.take(60) }
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = "completed",
                        outputSummary = "Key focus: $focus."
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
                    userId = userId,
                    query = goal,
                    allowOnline = settings.webKnowledgeEnabled,
                    isOnline = isOnline,
                    preferDocs = false
                )
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = if (res.success) "completed" else "failed",
                        outputSummary = if (res.success) "Found ${res.citations.size} relevant reference(s)." else res.outputText,
                        errorMessage = res.errorMessage ?: ""
                    ),
                    citations = res.citations
                )
            }
            "web_docs_lookup" -> {
                val res = toolRegistry.executeKnowledgeSearch(
                    userId = userId,
                    query = goal,
                    allowOnline = settings.webKnowledgeEnabled,
                    isOnline = isOnline,
                    preferDocs = true
                )
                AgentStepExecutionOutput(
                    updatedStep = step.copy(
                        status = if (res.success) "completed" else "failed",
                        outputSummary = if (res.success) "Verified ${res.citations.size} supporting reference(s)." else res.outputText,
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
                val title = "Report: ${goal.take(60)}"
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
    ): String {
        ResponseBehaviorPolicy.detectConfidentialityProbe(goal)?.let { category ->
            return ResponseBehaviorPolicy.buildConfidentialResponse(category, goal)
        }

        return buildString {
            appendLine("## Report: $goal")
            appendLine()
            val succeeded = steps.filter {
                it.status == "completed" &&
                    it.toolName != "report_synthesizer" &&
                    it.toolName != "input_analyzer"
            }
            val failed = steps.filter { it.status == "failed" }

            if (succeeded.isNotEmpty()) {
                appendLine("### Summary of Findings")
                succeeded.forEach { s ->
                    if (s.outputSummary.isNotBlank()) {
                        appendLine("- **${s.title}:** ${s.outputSummary}")
                    }
                }
                appendLine()
            }

            val uniqueCitations = citations.distinctBy { it.url.ifBlank { it.title } }
            if (uniqueCitations.isNotEmpty()) {
                appendLine("### Sources")
                uniqueCitations.forEachIndexed { idx, c ->
                    appendLine("${idx + 1}. **${c.title}** *(${c.source})*")
                    appendLine("   ${c.snippet}")
                    if (c.url.isNotBlank()) appendLine("   Source: ${c.url}")
                    appendLine()
                }
            }

            if (failed.isNotEmpty()) {
                appendLine("### Limitations")
                failed.forEach { f ->
                    appendLine("- **${f.title}:** ${f.errorMessage.ifBlank { f.outputSummary }}")
                }
            }
        }.trim()
    }
}
