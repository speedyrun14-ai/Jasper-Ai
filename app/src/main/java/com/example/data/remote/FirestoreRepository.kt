package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.model.AgentRunRecord
import com.example.data.model.AgentStatus
import com.example.data.model.Conciseness
import com.example.data.model.ConversationRecord
import com.example.data.model.FileRecord
import com.example.data.model.MemoryRecord
import com.example.data.model.MemoryType
import com.example.data.model.MessageRecord
import com.example.data.model.NoteRecord
import com.example.data.model.ResponseStyle
import com.example.data.model.UserProfile
import com.example.data.model.UserSettingsRecord
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        }
        if (expectedUserId != null && uid != expectedUserId) {
            throw IllegalStateException("Signed-in user changed; refusing cross-user Firestore operation.")
        }
        return uid
    }

    private fun <T> Flow<T>.logAndRethrowIfActive(
        uid: String,
        operationType: OperationType,
        path: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    suspend fun upsertUserProfile(
        userId: String,
        displayName: String,
        email: String?,
        photoUrl: String?
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            requireUserId(userId)
            val safeName = displayName.trim().ifBlank { "Jasper User" }.take(120)
            val docRef = db.collection("users").document(userId)
            val existing = docRef.get().await()
            if (existing.exists()) {
                val updates = mutableMapOf<String, Any?>(
                    "displayName" to safeName,
                    "email" to email?.take(200),
                    "photoUrl" to photoUrl?.take(1000),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.update(updates).await()
            } else {
                val payload = mutableMapOf<String, Any?>(
                    "userId" to userId,
                    "displayName" to safeName,
                    "email" to email?.take(200),
                    "photoUrl" to photoUrl?.take(1000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeConversations(userId: String): Flow<List<ConversationRecord>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/conversations"
        emitAll(
            db.collection("users").document(uid).collection("conversations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        ConversationRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowIfActive(uid, OperationType.LIST, path)
        )
    }

    suspend fun createOrUpdateConversation(
        userId: String,
        conversationId: String,
        title: String,
        archived: Boolean,
        pinned: Boolean,
        lastMessagePreview: String,
        messageCount: Long,
        modelUsed: String,
        isNew: Boolean
    ): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId"
        return try {
            requireUserId(userId)
            val docRef = db.collection("users").document(userId)
                .collection("conversations").document(conversationId)
            val safeTitle = title.trim().ifBlank { "New conversation" }.take(160)
            val safePreview = lastMessagePreview.take(400)
            val safeModel = modelUsed.take(120)
            val safeCount = messageCount.coerceIn(0L, 50000L)

            if (isNew) {
                val payload = mapOf(
                    "userId" to userId,
                    "title" to safeTitle,
                    "archived" to archived,
                    "pinned" to pinned,
                    "lastMessagePreview" to safePreview,
                    "messageCount" to safeCount,
                    "modelUsed" to safeModel,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val existingSnap = docRef.get().await()
                if (!existingSnap.exists()) {
                    val payload = mapOf(
                        "userId" to userId,
                        "title" to safeTitle,
                        "archived" to archived,
                        "pinned" to pinned,
                        "lastMessagePreview" to safePreview,
                        "messageCount" to safeCount,
                        "modelUsed" to safeModel,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    docRef.set(payload).await()
                } else {
                    docRef.update(
                        mapOf(
                            "title" to safeTitle,
                            "archived" to archived,
                            "pinned" to pinned,
                            "lastMessagePreview" to safePreview,
                            "messageCount" to safeCount,
                            "modelUsed" to safeModel,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(userId: String, conversationId: String): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId"
        return try {
            requireUserId(userId)
            val convRef = db.collection("users").document(userId)
                .collection("conversations").document(conversationId)
            val msgs = convRef.collection("messages").get().await()
            for (chunk in msgs.documents.chunked(450)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            convRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeMessages(userId: String, conversationId: String): Flow<List<MessageRecord>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/conversations/$conversationId/messages"
        emitAll(
            db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        MessageRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowIfActive(uid, OperationType.LIST, path)
        )
    }

    suspend fun upsertMessage(
        userId: String,
        conversationId: String,
        messageId: String,
        role: String,
        content: String,
        engineMode: String,
        citationsJson: String,
        attachmentsJson: String,
        agentRunId: String,
        errorFlag: Boolean,
        isNew: Boolean
    ): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId(userId)
            val safeRole = if (role in listOf("user", "assistant", "system")) role else "assistant"
            val safeContent = content.ifBlank { " " }.take(50000)
            val docRef = db.collection("users").document(userId)
                .collection("conversations").document(conversationId)
                .collection("messages").document(messageId)

            val fullPayload = mapOf(
                "userId" to userId,
                "conversationId" to conversationId,
                "role" to safeRole,
                "content" to safeContent,
                "engineMode" to engineMode.take(120),
                "citationsJson" to citationsJson.take(25000),
                "attachmentsJson" to attachmentsJson.take(25000),
                "agentRunId" to agentRunId.take(128),
                "errorFlag" to errorFlag,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew || !docRef.get().await().exists()) {
                docRef.set(fullPayload).await()
            } else {
                docRef.update(
                    mapOf(
                        "content" to safeContent,
                        "engineMode" to engineMode.take(120),
                        "citationsJson" to citationsJson.take(25000),
                        "attachmentsJson" to attachmentsJson.take(25000),
                        "agentRunId" to agentRunId.take(128),
                        "errorFlag" to errorFlag,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(userId: String, conversationId: String, messageId: String): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId(userId)
            db.collection("users").document(userId)
                .collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeMemories(userId: String): Flow<List<MemoryRecord>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/memories"
        emitAll(
            db.collection("users").document(uid).collection("memories")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        MemoryRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowIfActive(uid, OperationType.LIST, path)
        )
    }

    suspend fun upsertMemory(
        userId: String,
        memoryId: String,
        type: MemoryType,
        content: String,
        keywords: String,
        sourceConversationId: String,
        approvedByUser: Boolean,
        isNew: Boolean
    ): Result<Unit> {
        val path = "users/$userId/memories/$memoryId"
        return try {
            requireUserId(userId)
            val safeContent = content.trim().take(2000)
            require(safeContent.isNotEmpty()) { "Memory content cannot be empty" }
            val docRef = db.collection("users").document(userId)
                .collection("memories").document(memoryId)
            val fullPayload = mapOf(
                "userId" to userId,
                "type" to type.wireValue,
                "content" to safeContent,
                "keywords" to keywords.take(400),
                "sourceConversationId" to sourceConversationId.take(128),
                "approvedByUser" to approvedByUser,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew || !docRef.get().await().exists()) {
                docRef.set(fullPayload).await()
            } else {
                docRef.update(
                    mapOf(
                        "type" to type.wireValue,
                        "content" to safeContent,
                        "keywords" to keywords.take(400),
                        "approvedByUser" to approvedByUser,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> {
        val path = "users/$userId/memories/$memoryId"
        return try {
            requireUserId(userId)
            db.collection("users").document(userId).collection("memories")
                .document(memoryId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun clearAllMemories(userId: String): Result<Unit> {
        val path = "users/$userId/memories"
        return try {
            requireUserId(userId)
            val snap = db.collection("users").document(userId).collection("memories").get().await()
            for (doc in snap.documents) {
                doc.reference.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeNotes(userId: String): Flow<List<NoteRecord>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/notes"
        emitAll(
            db.collection("users").document(uid).collection("notes")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        NoteRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowIfActive(uid, OperationType.LIST, path)
        )
    }

    suspend fun upsertNote(
        userId: String,
        noteId: String,
        title: String,
        content: String,
        tags: String,
        isNew: Boolean
    ): Result<Unit> {
        val path = "users/$userId/notes/$noteId"
        return try {
            requireUserId(userId)
            val safeTitle = title.trim().ifBlank { "Untitled Note" }.take(200)
            val docRef = db.collection("users").document(userId).collection("notes").document(noteId)
            val fullPayload = mapOf(
                "userId" to userId,
                "title" to safeTitle,
                "content" to content.take(25000),
                "tags" to tags.take(400),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew || !docRef.get().await().exists()) {
                docRef.set(fullPayload).await()
            } else {
                docRef.update(
                    mapOf(
                        "title" to safeTitle,
                        "content" to content.take(25000),
                        "tags" to tags.take(400),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteNote(userId: String, noteId: String): Result<Unit> {
        val path = "users/$userId/notes/$noteId"
        return try {
            requireUserId(userId)
            db.collection("users").document(userId).collection("notes")
                .document(noteId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeFiles(userId: String): Flow<List<FileRecord>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/files"
        emitAll(
            db.collection("users").document(uid).collection("files")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        FileRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowIfActive(uid, OperationType.LIST, path)
        )
    }

    suspend fun upsertFile(
        userId: String,
        fileId: String,
        name: String,
        mimeType: String,
        sizeBytes: Long,
        extractedPreview: String,
        extractedText: String,
        wordCount: Int,
        pageCount: Int,
        isNew: Boolean = true
    ): Result<Unit> {
        val path = "users/$userId/files/$fileId"
        return try {
            requireUserId(userId)
            val safeName = name.trim().ifBlank { "Document" }.take(240)
            val safeMime = mimeType.trim().ifBlank { "application/octet-stream" }.take(120)
            val safeSize = sizeBytes.coerceIn(0L, 52_428_800L)
            val safePreview = extractedPreview.take(1000)
            val safeText = extractedText.take(100_000)
            val safeWords = wordCount.coerceIn(0, 500_000)
            val safePages = pageCount.coerceIn(1, 5000)

            val docRef = db.collection("users").document(userId).collection("files").document(fileId)
            val fullPayload = mapOf(
                "userId" to userId,
                "name" to safeName,
                "mimeType" to safeMime,
                "sizeBytes" to safeSize,
                "extractedPreview" to safePreview,
                "extractedText" to safeText,
                "wordCount" to safeWords,
                "pageCount" to safePages,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isNew || !docRef.get().await().exists()) {
                docRef.set(fullPayload).await()
            } else {
                docRef.update(
                    mapOf(
                        "name" to safeName,
                        "extractedPreview" to safePreview,
                        "extractedText" to safeText,
                        "wordCount" to safeWords,
                        "pageCount" to safePages,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteFile(userId: String, fileId: String): Result<Unit> {
        val path = "users/$userId/files/$fileId"
        return try {
            requireUserId(userId)
            db.collection("users").document(userId).collection("files")
                .document(fileId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeAgentRuns(userId: String): Flow<List<AgentRunRecord>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/agent_runs"
        emitAll(
            db.collection("users").document(uid).collection("agent_runs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        AgentRunRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowIfActive(uid, OperationType.LIST, path)
        )
    }

    suspend fun createAgentRun(
        userId: String,
        runId: String,
        goal: String,
        status: AgentStatus,
        stepsJson: String,
        finalSummary: String
    ): Result<Unit> {
        val path = "users/$userId/agent_runs/$runId"
        return try {
            requireUserId(userId)
            db.collection("users").document(userId).collection("agent_runs").document(runId)
                .set(
                    mapOf(
                        "userId" to userId,
                        "goal" to goal.trim().ifBlank { "Agent task" }.take(2000),
                        "status" to status.wireValue,
                        "stepsJson" to stepsJson.take(50000),
                        "finalSummary" to finalSummary.take(25000),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAgentRun(
        userId: String,
        runId: String,
        status: AgentStatus,
        stepsJson: String,
        finalSummary: String,
        goal: String = "Agent task"
    ): Result<Unit> {
        val path = "users/$userId/agent_runs/$runId"
        return try {
            requireUserId(userId)
            val docRef = db.collection("users").document(userId).collection("agent_runs").document(runId)
            if (!docRef.get().await().exists()) {
                docRef.set(
                    mapOf(
                        "userId" to userId,
                        "goal" to goal.trim().ifBlank { "Agent task" }.take(2000),
                        "status" to status.wireValue,
                        "stepsJson" to stepsJson.take(50000),
                        "finalSummary" to finalSummary.take(25000),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "status" to status.wireValue,
                        "stepsJson" to stepsJson.take(50000),
                        "finalSummary" to finalSummary.take(25000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeSettings(userId: String): Flow<UserSettingsRecord?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/preferences/settings"
        emitAll(
            db.collection("users").document(uid).collection("preferences").document("settings")
                .snapshots()
                .map { snap ->
                    snap.toObject(
                        UserSettingsRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowIfActive(uid, OperationType.GET, path)
        )
    }

    suspend fun saveSettings(userId: String, settings: UserSettingsRecord): Result<Unit> {
        val path = "users/$userId/preferences/settings"
        return try {
            requireUserId(userId)
            val docRef = db.collection("users").document(userId)
                .collection("preferences").document("settings")
            val safeStyle = ResponseStyle.fromWire(settings.responseStyle).wireValue
            val safeConciseness = Conciseness.fromWire(settings.conciseness).wireValue
            val safeLang = settings.language.trim().ifBlank { "English" }.take(40)
            val safeScale = settings.fontScale.coerceIn(0.8, 1.4)

            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "responseStyle" to safeStyle,
                        "conciseness" to safeConciseness,
                        "language" to safeLang,
                        "customInstructions" to settings.customInstructions.take(2000),
                        "memoryEnabled" to settings.memoryEnabled,
                        "webKnowledgeEnabled" to settings.webKnowledgeEnabled,
                        "citationsEnabled" to settings.citationsEnabled,
                        "confirmActionsEnabled" to settings.confirmActionsEnabled,
                        "animationsEnabled" to settings.animationsEnabled,
                        "fontScale" to safeScale,
                        "compactChatLayout" to settings.compactChatLayout,
                        "activeModelId" to settings.activeModelId.take(200),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to userId,
                        "responseStyle" to safeStyle,
                        "conciseness" to safeConciseness,
                        "language" to safeLang,
                        "customInstructions" to settings.customInstructions.take(2000),
                        "memoryEnabled" to settings.memoryEnabled,
                        "webKnowledgeEnabled" to settings.webKnowledgeEnabled,
                        "citationsEnabled" to settings.citationsEnabled,
                        "confirmActionsEnabled" to settings.confirmActionsEnabled,
                        "animationsEnabled" to settings.animationsEnabled,
                        "fontScale" to safeScale,
                        "compactChatLayout" to settings.compactChatLayout,
                        "activeModelId" to settings.activeModelId.take(200),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }
}
