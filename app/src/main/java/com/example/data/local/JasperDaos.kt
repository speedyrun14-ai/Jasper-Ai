package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations WHERE userId = :userId ORDER BY pinned DESC, updatedAtMillis DESC")
    fun observeConversations(userId: String): Flow<List<LocalConversationEntity>>

    @Query("SELECT * FROM conversations WHERE userId = :userId ORDER BY pinned DESC, updatedAtMillis DESC")
    suspend fun getConversationsOnce(userId: String): List<LocalConversationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<LocalConversationEntity>)

    @Query("SELECT * FROM conversations WHERE userId = :userId AND syncPending = 1 ORDER BY updatedAtMillis ASC")
    suspend fun getPendingSyncConversations(userId: String): List<LocalConversationEntity>

    @Query("UPDATE conversations SET syncPending = 0 WHERE userId = :userId AND id = :conversationId AND updatedAtMillis <= :syncedUpToMillis")
    suspend fun markSynced(userId: String, conversationId: String, syncedUpToMillis: Long)

    @Query("DELETE FROM conversations WHERE userId = :userId AND id = :conversationId")
    suspend fun deleteById(userId: String, conversationId: String)

    @Query("DELETE FROM conversations WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE userId = :userId AND conversationId = :conversationId ORDER BY createdAtMillis ASC")
    fun observeMessages(userId: String, conversationId: String): Flow<List<LocalMessageEntity>>

    @Query("SELECT * FROM messages WHERE userId = :userId AND conversationId = :conversationId ORDER BY createdAtMillis ASC")
    suspend fun getMessagesOnce(userId: String, conversationId: String): List<LocalMessageEntity>

    @Query("SELECT * FROM messages WHERE userId = :userId AND content LIKE '%' || :query || '%' ORDER BY createdAtMillis DESC LIMIT 40")
    suspend fun searchMessages(userId: String, query: String): List<LocalMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<LocalMessageEntity>)

    @Query("SELECT * FROM messages WHERE userId = :userId AND syncPending = 1 ORDER BY createdAtMillis ASC")
    suspend fun getPendingSyncMessages(userId: String): List<LocalMessageEntity>

    @Query("UPDATE messages SET syncPending = 0 WHERE userId = :userId AND id = :messageId AND updatedAtMillis <= :syncedUpToMillis")
    suspend fun markSynced(userId: String, messageId: String, syncedUpToMillis: Long)

    @Query("DELETE FROM messages WHERE userId = :userId AND conversationId = :conversationId")
    suspend fun deleteForConversation(userId: String, conversationId: String)

    @Query("DELETE FROM messages WHERE userId = :userId AND id = :messageId")
    suspend fun deleteById(userId: String, messageId: String)

    @Query("UPDATE messages SET feedback = :feedback WHERE userId = :userId AND id = :messageId")
    suspend fun updateFeedback(userId: String, messageId: String, feedback: Int)

    @Query("UPDATE messages SET bookmarked = :bookmarked WHERE userId = :userId AND id = :messageId")
    suspend fun updateBookmarked(userId: String, messageId: String, bookmarked: Boolean)

    @Query("SELECT * FROM messages WHERE userId = :userId AND bookmarked = 1 ORDER BY updatedAtMillis DESC")
    fun observeBookmarkedMessages(userId: String): Flow<List<LocalMessageEntity>>

    @Query("DELETE FROM messages WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories WHERE userId = :userId ORDER BY updatedAtMillis DESC")
    fun observeMemories(userId: String): Flow<List<LocalMemoryEntity>>

    @Query("SELECT * FROM memories WHERE userId = :userId ORDER BY updatedAtMillis DESC")
    suspend fun getMemoriesOnce(userId: String): List<LocalMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalMemoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<LocalMemoryEntity>)

    @Query("DELETE FROM memories WHERE userId = :userId AND id = :memoryId")
    suspend fun deleteById(userId: String, memoryId: String)

    @Query("DELETE FROM memories WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE userId = :userId ORDER BY updatedAtMillis DESC")
    fun observeNotes(userId: String): Flow<List<LocalNoteEntity>>

    @Query("SELECT * FROM notes WHERE userId = :userId ORDER BY updatedAtMillis DESC")
    suspend fun getNotesOnce(userId: String): List<LocalNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalNoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<LocalNoteEntity>)

    @Query("DELETE FROM notes WHERE userId = :userId AND id = :noteId")
    suspend fun deleteById(userId: String, noteId: String)

    @Query("DELETE FROM notes WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface AgentRunDao {
    @Query("SELECT * FROM agent_runs WHERE userId = :userId ORDER BY createdAtMillis DESC")
    fun observeRuns(userId: String): Flow<List<LocalAgentRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalAgentRunEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<LocalAgentRunEntity>)

    @Query("DELETE FROM agent_runs WHERE userId = :userId AND id = :runId")
    suspend fun deleteById(userId: String, runId: String)

    @Query("DELETE FROM agent_runs WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface DownloadedModelDao {
    @Query("SELECT * FROM downloaded_models WHERE userId = :userId ORDER BY downloadedAtMillis DESC")
    fun observeModels(userId: String): Flow<List<DownloadedModelEntity>>

    @Query("SELECT * FROM downloaded_models WHERE userId = :userId AND modelId = :modelId LIMIT 1")
    fun observeModel(userId: String, modelId: String): Flow<DownloadedModelEntity?>

    @Query("SELECT * FROM downloaded_models WHERE userId = :userId AND modelId = :modelId LIMIT 1")
    suspend fun getModel(userId: String, modelId: String): DownloadedModelEntity?

    @Query("SELECT * FROM downloaded_models WHERE userId = :userId")
    suspend fun getModelsOnce(userId: String): List<DownloadedModelEntity>

    @Query("SELECT COUNT(*) FROM downloaded_models WHERE localPath = :localPath AND userId != :excludingUserId")
    suspend fun countOtherUsersReferencingPath(localPath: String, excludingUserId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadedModelEntity)

    @Query("DELETE FROM downloaded_models WHERE userId = :userId AND modelId = :modelId")
    suspend fun deleteById(userId: String, modelId: String)

    @Query("DELETE FROM downloaded_models WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface SavedDocumentDao {
    @Query("SELECT * FROM saved_documents WHERE userId = :userId ORDER BY createdAtMillis DESC")
    fun observeDocuments(userId: String): Flow<List<SavedDocumentEntity>>

    @Query("SELECT * FROM saved_documents WHERE userId = :userId ORDER BY createdAtMillis DESC")
    suspend fun getDocumentsOnce(userId: String): List<SavedDocumentEntity>

    @Query("SELECT * FROM saved_documents WHERE userId = :userId AND id = :docId LIMIT 1")
    suspend fun getDocumentById(userId: String, docId: String): SavedDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedDocumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<SavedDocumentEntity>)

    @Query("DELETE FROM saved_documents WHERE userId = :userId AND id = :docId")
    suspend fun deleteById(userId: String, docId: String)

    @Query("DELETE FROM saved_documents WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface KnowledgeCacheDao {
    @Query("SELECT * FROM knowledge_cache WHERE userId = :userId AND (queryKey LIKE '%' || :term || '%' OR title LIKE '%' || :term || '%') ORDER BY cachedAtMillis DESC LIMIT 12")
    suspend fun searchCache(userId: String, term: String): List<KnowledgeCacheEntity>

    @Query("SELECT * FROM knowledge_cache WHERE userId = :userId ORDER BY cachedAtMillis DESC LIMIT 40")
    fun observeRecentCache(userId: String): Flow<List<KnowledgeCacheEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<KnowledgeCacheEntity>)

    @Query("DELETE FROM knowledge_cache WHERE userId = :userId")
    suspend fun clearCacheForUser(userId: String)
}

@Dao
interface ErrorRecordDao {
    @Query("SELECT * FROM error_records WHERE userId = :userId ORDER BY createdAtMillis DESC LIMIT 50")
    fun observeErrors(userId: String): Flow<List<ErrorRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ErrorRecordEntity)

    @Query("DELETE FROM error_records WHERE userId = :userId")
    suspend fun clearForUser(userId: String)
}
