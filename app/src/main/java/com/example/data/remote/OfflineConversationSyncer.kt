package com.example.data.remote

import com.example.data.local.ConversationDao
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.MessageDao
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface ConversationSyncTarget {
    suspend fun pushConversation(userId: String, conv: LocalConversationEntity): Result<Unit>
    suspend fun pushMessage(userId: String, msg: LocalMessageEntity): Result<Unit>
}

class FirestoreConversationSyncTarget(
    private val firestore: FirestoreRepository
) : ConversationSyncTarget {
    override suspend fun pushConversation(userId: String, conv: LocalConversationEntity): Result<Unit> =
        firestore.createOrUpdateConversation(
            userId = userId,
            conversationId = conv.id,
            title = conv.title,
            archived = conv.archived,
            pinned = conv.pinned,
            lastMessagePreview = conv.lastMessagePreview,
            messageCount = conv.messageCount,
            modelUsed = conv.modelUsed,
            isNew = false
        )

    override suspend fun pushMessage(userId: String, msg: LocalMessageEntity): Result<Unit> =
        firestore.upsertMessage(
            userId = userId,
            conversationId = msg.conversationId,
            messageId = msg.id,
            role = msg.role,
            content = msg.content,
            engineMode = msg.engineMode,
            citationsJson = msg.citationsJson,
            attachmentsJson = msg.attachmentsJson,
            agentRunId = msg.agentRunId,
            errorFlag = msg.errorFlag,
            isNew = false
        )
}

class OfflineConversationSyncer(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val target: ConversationSyncTarget
) {
    private val syncMutex = Mutex()

    suspend fun syncPendingForUser(userId: String): Int = syncMutex.withLock {
        var syncedCount = 0
        val pendingConvs = conversationDao.getPendingSyncConversations(userId)
        for (conv in pendingConvs) {
            val res = target.pushConversation(userId, conv)
            if (res.isSuccess) {
                conversationDao.markSynced(userId, conv.id, conv.updatedAtMillis)
                syncedCount++
            }
        }

        val pendingMsgs = messageDao.getPendingSyncMessages(userId)
        for (msg in pendingMsgs) {
            val res = target.pushMessage(userId, msg)
            if (res.isSuccess) {
                messageDao.markSynced(userId, msg.id, msg.updatedAtMillis)
                syncedCount++
            }
        }
        syncedCount
    }
}
