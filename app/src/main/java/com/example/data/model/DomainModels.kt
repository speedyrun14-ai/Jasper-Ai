package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object JasperJson {
    val codec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
}

enum class ResponseStyle(val wireValue: String, val label: String, val description: String) {
    BALANCED("balanced", "Balanced", "Clear, calm, and structured"),
    FRIENDLY("friendly", "Friendly", "Warm, conversational, and encouraging"),
    TECHNICAL("technical", "Technical", "Direct, precise, engineering-focused"),
    ACADEMIC("academic", "Academic", "Formal, rigorous, citation-forward");

    companion object {
        fun fromWire(value: String?): ResponseStyle =
            entries.firstOrNull { it.wireValue == value } ?: BALANCED
    }
}

enum class Conciseness(val wireValue: String, val label: String) {
    CONCISE("concise", "Concise"),
    DETAILED("detailed", "Detailed"),
    COMPREHENSIVE("comprehensive", "Comprehensive");

    companion object {
        fun fromWire(value: String?): Conciseness =
            entries.firstOrNull { it.wireValue == value } ?: DETAILED
    }
}

enum class MemoryType(val wireValue: String, val label: String) {
    PREFERENCE("preference", "Preference"),
    COMMUNICATION("communication", "Communication"),
    FACT("fact", "Approved Fact"),
    PROJECT("project", "Project Context"),
    SUMMARY("summary", "Conversation Summary"),
    CONTEXT("context", "Recurring Context");

    companion object {
        fun fromWire(value: String?): MemoryType =
            entries.firstOrNull { it.wireValue == value } ?: FACT
    }
}

enum class AgentStatus(val wireValue: String, val label: String) {
    PLANNING("planning", "Planning"),
    RUNNING("running", "Running"),
    AWAITING_PERMISSION("awaiting_permission", "Awaiting Permission"),
    COMPLETED("completed", "Completed"),
    FAILED("failed", "Failed"),
    CANCELLED("cancelled", "Cancelled");

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED

    companion object {
        fun fromWire(value: String?): AgentStatus =
            entries.firstOrNull { it.wireValue == value } ?: PLANNING
    }
}

@Serializable
data class Citation(
    val id: String = "",
    val title: String = "",
    val url: String = "",
    val source: String = "",
    val snippet: String = "",
    val retrievedAtMillis: Long = 0L
)

@Serializable
data class AttachmentInfo(
    val id: String = "",
    val name: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val localUri: String = "",
    val isImage: Boolean = false,
    val extractedPreview: String = "",
    val savedDocumentId: String = ""
)

@Serializable
data class AgentStep(
    val stepIndex: Int = 0,
    val title: String = "",
    val description: String = "",
    val toolName: String = "",
    val toolInputSummary: String = "",
    val status: String = "pending", // pending, running, awaiting_permission, completed, failed, cancelled
    val outputSummary: String = "",
    val errorMessage: String = "",
    val requiresPermission: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ConversationRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "New conversation",
    val archived: Boolean = false,
    val pinned: Boolean = false,
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    val modelUsed: String = "fallback",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MessageRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val conversationId: String = "",
    val role: String = "user", // user, assistant, system
    val content: String = "",
    val engineMode: String = "fallback",
    val citationsJson: String = "[]",
    val attachmentsJson: String = "[]",
    val agentRunId: String = "",
    val errorFlag: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedCitations(): List<Citation> =
        runCatching { JasperJson.codec.decodeFromString<List<Citation>>(citationsJson) }
            .getOrDefault(emptyList())

    fun parsedAttachments(): List<AttachmentInfo> =
        runCatching { JasperJson.codec.decodeFromString<List<AttachmentInfo>>(attachmentsJson) }
            .getOrDefault(emptyList())
}

@Keep
@IgnoreExtraProperties
data class MemoryRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val type: String = MemoryType.FACT.wireValue,
    val content: String = "",
    val keywords: String = "",
    val sourceConversationId: String = "",
    val approvedByUser: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class NoteRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val tags: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FileRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val extractedPreview: String = "",
    val extractedText: String = "",
    val wordCount: Long = 0L,
    val pageCount: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AgentRunRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val goal: String = "",
    val status: String = AgentStatus.PLANNING.wireValue,
    val stepsJson: String = "[]",
    val finalSummary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedSteps(): List<AgentStep> =
        runCatching { JasperJson.codec.decodeFromString<List<AgentStep>>(stepsJson) }
            .getOrDefault(emptyList())
}

@Keep
@IgnoreExtraProperties
data class UserSettingsRecord(
    @DocumentId val id: String = "settings",
    val userId: String = "",
    val responseStyle: String = ResponseStyle.BALANCED.wireValue,
    val conciseness: String = Conciseness.DETAILED.wireValue,
    val language: String = "English",
    val customInstructions: String = "",
    val memoryEnabled: Boolean = true,
    val webKnowledgeEnabled: Boolean = true,
    val citationsEnabled: Boolean = true,
    val confirmActionsEnabled: Boolean = true,
    val animationsEnabled: Boolean = true,
    val fontScale: Double = 1.0,
    val compactChatLayout: Boolean = false,
    val activeModelId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@JvmName("citationsToJsonString")
fun List<Citation>.toJsonString(): String =
    runCatching { JasperJson.codec.encodeToString(this) }.getOrDefault("[]")

@JvmName("attachmentsToJsonString")
fun List<AttachmentInfo>.toJsonString(): String =
    runCatching { JasperJson.codec.encodeToString(this) }.getOrDefault("[]")

@JvmName("agentStepsToJsonString")
fun List<AgentStep>.toJsonString(): String =
    runCatching { JasperJson.codec.encodeToString(this) }.getOrDefault("[]")
