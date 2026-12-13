package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "conversations",
    indices = [Index("userId"), Index("updatedAtMillis")]
)
data class LocalConversationEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val archived: Boolean,
    val pinned: Boolean,
    val lastMessagePreview: String,
    val messageCount: Long,
    val modelUsed: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val syncPending: Boolean = false
)

@Entity(
    tableName = "messages",
    indices = [Index("userId"), Index("conversationId"), Index("createdAtMillis")]
)
data class LocalMessageEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val conversationId: String,
    val role: String,
    val content: String,
    val engineMode: String,
    val citationsJson: String,
    val attachmentsJson: String,
    val agentRunId: String,
    val errorFlag: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val syncPending: Boolean = false,
    val feedback: Int = 0, // -1 = thumbs down, 0 = none, 1 = thumbs up
    val bookmarked: Boolean = false
)

@Entity(
    tableName = "memories",
    indices = [Index("userId")]
)
data class LocalMemoryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val type: String,
    val content: String,
    val keywords: String,
    val sourceConversationId: String,
    val approvedByUser: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "notes",
    indices = [Index("userId")]
)
data class LocalNoteEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val content: String,
    val tags: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "agent_runs",
    indices = [Index("userId")]
)
data class LocalAgentRunEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val goal: String,
    val status: String,
    val stepsJson: String,
    val finalSummary: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "downloaded_models",
    primaryKeys = ["userId", "modelId"],
    indices = [Index("userId")]
)
data class DownloadedModelEntity(
    val modelId: String,
    val userId: String,
    val displayName: String,
    val repoId: String,
    val fileName: String,
    val downloadUrl: String,
    val localPath: String,
    val expectedSizeBytes: Long,
    val actualSizeBytes: Long,
    val sha256Hex: String,
    val verified: Boolean,
    val minRamMb: Long,
    val parameterLabel: String,
    val quantization: String,
    val engineType: String, // mediapipe_task
    val downloadedAtMillis: Long
)

@Entity(
    tableName = "saved_documents",
    indices = [Index("userId")]
)
data class SavedDocumentEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sourceUri: String,
    val extractedText: String,
    val wordCount: Int,
    val pageCount: Int,
    val createdAtMillis: Long
)

@Entity(
    tableName = "knowledge_cache",
    primaryKeys = ["userId", "id"],
    indices = [Index("userId"), Index("queryKey")]
)
data class KnowledgeCacheEntity(
    val id: String,
    val userId: String = "",
    val queryKey: String,
    val source: String,
    val title: String,
    val url: String,
    val summary: String,
    val cachedAtMillis: Long
)

@Entity(
    tableName = "error_records",
    indices = [Index("userId")]
)
data class ErrorRecordEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val area: String,
    val message: String,
    val details: String,
    val createdAtMillis: Long
)
