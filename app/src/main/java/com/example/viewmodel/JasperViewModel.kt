package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.JasperApplication
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.ErrorRecordEntity
import com.example.data.local.KnowledgeCacheEntity
import com.example.data.local.LocalAgentRunEntity
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.LocalNoteEntity
import com.example.data.local.NotificationPreferences
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.AgentStatus
import com.example.data.model.AgentStep
import com.example.data.model.AttachmentInfo
import com.example.data.model.Citation
import com.example.data.model.MemoryType
import com.example.data.model.UserSettingsRecord
import com.example.data.model.toJsonString
import com.example.data.remote.KnowledgeItem
import com.example.intelligence.BrainStreamEvent
import com.example.intelligence.CatalogModelSpec
import com.example.intelligence.ModelDownloadProgress
import com.example.intelligence.ToolDescriptor
import com.example.notifications.DailyNotificationScheduler
import com.example.notifications.JasperNotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PendingPermissionPrompt(
    val title: String,
    val description: String,
    val toolName: String,
    val deferred: CompletableDeferred<Boolean>
)

data class ActiveAgentUiState(
    val runId: String,
    val goal: String,
    val status: AgentStatus,
    val steps: List<AgentStep>,
    val finalReport: String = "",
    val citations: List<Citation> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class JasperViewModel(
    private val app: JasperApplication,
    private val currentUserId: String,
    userDisplayName: String,
    userEmail: String?,
    userPhotoUrl: String?
) : ViewModel() {

    private val db = app.database
    private val firestore = app.firestoreRepository
    private val prefsStore = app.preferencesDataStore
    private val brain = app.jasperBrain
    private val agentEngine = app.agentEngine
    private val modelManager = app.localModelManager
    private val docProcessor = app.documentProcessor
    private val inputEngine = app.inputUnderstandingEngine
    private val localLlmEngine = app.localLlmEngine

    val isOnline: StateFlow<Boolean> = app.networkMonitor.isOnline

    val onboardingDone: StateFlow<Boolean> = prefsStore.observeOnboardingDone(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    val settings: StateFlow<UserSettingsRecord> = prefsStore.observeLocalSettings(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UserSettingsRecord(userId = currentUserId))

    val notificationPreferences: StateFlow<NotificationPreferences> = prefsStore
        .observeNotificationPreferences(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), NotificationPreferences())

    val conversations: StateFlow<List<LocalConversationEntity>> = db.conversationDao()
        .observeConversations(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    val activeMessages: StateFlow<List<LocalMessageEntity>> = _activeConversationId
        .flatMapLatest { convId ->
            if (convId.isNullOrBlank()) flowOf(emptyList())
            else db.messageDao().observeMessages(currentUserId, convId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val memories: StateFlow<List<LocalMemoryEntity>> = db.memoryDao()
        .observeMemories(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val notes: StateFlow<List<LocalNoteEntity>> = db.noteDao()
        .observeNotes(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val documents: StateFlow<List<SavedDocumentEntity>> = db.savedDocumentDao()
        .observeDocuments(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val agentRuns: StateFlow<List<LocalAgentRunEntity>> = db.agentRunDao()
        .observeRuns(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val downloadedModels: StateFlow<List<DownloadedModelEntity>> = db.downloadedModelDao()
        .observeModels(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val knowledgeCache: StateFlow<List<KnowledgeCacheEntity>> = db.knowledgeCacheDao()
        .observeRecentCache(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val errorRecords: StateFlow<List<ErrorRecordEntity>> = db.errorRecordDao()
        .observeErrors(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val catalogModels: StateFlow<List<CatalogModelSpec>> = modelManager.discoveredCatalog
    val discoveryStatus: StateFlow<String?> = modelManager.discoveryStatus
    val downloadProgress: StateFlow<ModelDownloadProgress?> = modelManager.downloadProgress

    private val _deviceCapabilities = MutableStateFlow(DeviceCapabilityChecker.inspect(app))
    val deviceCapabilities: StateFlow<DeviceCapabilityReport> = _deviceCapabilities.asStateFlow()

    private val _pendingAttachments = MutableStateFlow<List<AttachmentInfo>>(emptyList())
    val pendingAttachments: StateFlow<List<AttachmentInfo>> = _pendingAttachments.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _generationStatus = MutableStateFlow("")
    val generationStatus: StateFlow<String> = _generationStatus.asStateFlow()

    private val _streamingContent = MutableStateFlow("")
    val streamingContent: StateFlow<String> = _streamingContent.asStateFlow()

    private val _activeAgentRun = MutableStateFlow<ActiveAgentUiState?>(null)
    val activeAgentRun: StateFlow<ActiveAgentUiState?> = _activeAgentRun.asStateFlow()

    private val _pendingPermissionPrompt = MutableStateFlow<PendingPermissionPrompt?>(null)
    val pendingPermissionPrompt: StateFlow<PendingPermissionPrompt?> = _pendingPermissionPrompt.asStateFlow()

    private val _knowledgeExplorerResults = MutableStateFlow<List<KnowledgeItem>>(emptyList())
    val knowledgeExplorerResults: StateFlow<List<KnowledgeItem>> = _knowledgeExplorerResults.asStateFlow()

    private val _isSearchingKnowledge = MutableStateFlow(false)
    val isSearchingKnowledge: StateFlow<Boolean> = _isSearchingKnowledge.asStateFlow()

    private val _uiNotice = MutableStateFlow<String?>(null)
    val uiNotice: StateFlow<String?> = _uiNotice.asStateFlow()

    private val _errorBanner = MutableStateFlow<String?>(null)
    val errorBanner: StateFlow<String?> = _errorBanner.asStateFlow()

    private val _editingMessage = MutableStateFlow<LocalMessageEntity?>(null)
    val editingMessage: StateFlow<LocalMessageEntity?> = _editingMessage.asStateFlow()

    private var activeGenerationJob: Job? = null
    private var activeAgentJob: Job? = null
    private var activeDownloadJob: Job? = null
    private var messagesSyncJob: Job? = null
    private val syncJobs = mutableListOf<Job>()

    private fun isSessionActive(): Boolean = runCatching {
        Firebase.auth.currentUser?.uid == currentUserId
    }.getOrDefault(false)

    val availableTools: List<ToolDescriptor> = app.toolRegistry.availableTools

    init {
        syncUserProfile(userDisplayName, userEmail, userPhotoUrl)
        startCloudSyncListeners()
        syncNotificationScheduleOnInit()
    }

    private fun syncNotificationScheduleOnInit() {
        viewModelScope.launch {
            val prefs = prefsStore.getNotificationPreferencesOnce(currentUserId)
            DailyNotificationScheduler.syncSchedule(app, currentUserId, prefs)
        }
    }

    private fun syncUserProfile(name: String, email: String?, photoUrl: String?) {
        viewModelScope.launch {
            firestore.upsertUserProfile(currentUserId, name, email, photoUrl)
                .onFailure { recordError("profile_sync", "Failed to sync profile", it.localizedMessage ?: "") }
        }
    }

    private fun startCloudSyncListeners() {
        syncJobs.forEach { it.cancel() }
        syncJobs.clear()

        // Sync Conversations
        syncJobs += viewModelScope.launch {
            firestore.observeConversations(currentUserId)
                .catch { error ->
                    unwrapAndLogSyncError("conversations", error)
                }
                .collect { remoteList ->
                    val entities = remoteList.map { r ->
                        LocalConversationEntity(
                            id = r.id,
                            userId = r.userId.ifBlank { currentUserId },
                            title = r.title,
                            archived = r.archived,
                            pinned = r.pinned,
                            lastMessagePreview = r.lastMessagePreview,
                            messageCount = r.messageCount,
                            modelUsed = r.modelUsed,
                            createdAtMillis = r.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                            updatedAtMillis = r.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                        )
                    }
                    db.conversationDao().upsertAll(entities)
                    if (_activeConversationId.value == null) {
                        val firstActive = entities.firstOrNull { !it.archived }
                        if (firstActive != null) {
                            selectConversation(firstActive.id)
                        }
                    }
                }
        }

        // Sync Memories
        syncJobs += viewModelScope.launch {
            firestore.observeMemories(currentUserId)
                .catch { error -> unwrapAndLogSyncError("memories", error) }
                .collect { remoteList ->
                    db.memoryDao().upsertAll(
                        remoteList.map { r ->
                            LocalMemoryEntity(
                                id = r.id,
                                userId = r.userId.ifBlank { currentUserId },
                                type = r.type,
                                content = r.content,
                                keywords = r.keywords,
                                sourceConversationId = r.sourceConversationId,
                                approvedByUser = r.approvedByUser,
                                createdAtMillis = r.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                                updatedAtMillis = r.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                            )
                        }
                    )
                }
        }

        // Sync Notes
        syncJobs += viewModelScope.launch {
            firestore.observeNotes(currentUserId)
                .catch { error -> unwrapAndLogSyncError("notes", error) }
                .collect { remoteList ->
                    db.noteDao().upsertAll(
                        remoteList.map { r ->
                            LocalNoteEntity(
                                id = r.id,
                                userId = r.userId.ifBlank { currentUserId },
                                title = r.title,
                                content = r.content,
                                tags = r.tags,
                                createdAtMillis = r.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                                updatedAtMillis = r.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                            )
                        }
                    )
                }
        }

        // Sync Uploaded Files
        syncJobs += viewModelScope.launch {
            firestore.observeFiles(currentUserId)
                .catch { error -> unwrapAndLogSyncError("files", error) }
                .collect { remoteList ->
                    val existingUris = db.savedDocumentDao().getDocumentsOnce(currentUserId)
                        .associate { it.id to it.sourceUri }
                    db.savedDocumentDao().upsertAll(
                        remoteList.map { r ->
                            SavedDocumentEntity(
                                id = r.id,
                                userId = r.userId.ifBlank { currentUserId },
                                name = r.name,
                                mimeType = r.mimeType,
                                sizeBytes = r.sizeBytes,
                                sourceUri = existingUris[r.id] ?: "",
                                extractedText = r.extractedText,
                                wordCount = r.wordCount.toInt(),
                                pageCount = r.pageCount.toInt().coerceAtLeast(1),
                                createdAtMillis = r.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                            )
                        }
                    )
                }
        }

        // Sync Agent Runs
        syncJobs += viewModelScope.launch {
            firestore.observeAgentRuns(currentUserId)
                .catch { error -> unwrapAndLogSyncError("agent_runs", error) }
                .collect { remoteList ->
                    db.agentRunDao().upsertAll(
                        remoteList.map { r ->
                            LocalAgentRunEntity(
                                id = r.id,
                                userId = r.userId.ifBlank { currentUserId },
                                goal = r.goal,
                                status = r.status,
                                stepsJson = r.stepsJson,
                                finalSummary = r.finalSummary,
                                createdAtMillis = r.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                                updatedAtMillis = r.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                            )
                        }
                    )
                }
        }

        // Sync Settings
        syncJobs += viewModelScope.launch {
            firestore.observeSettings(currentUserId)
                .catch { error -> unwrapAndLogSyncError("settings", error) }
                .collect { remote ->
                    if (remote != null) {
                        prefsStore.saveLocalSettings(currentUserId, remote)
                    }
                }
        }
    }

    private suspend fun unwrapAndLogSyncError(area: String, error: Throwable) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.w("JasperVM", "Sync error ($area): ${root.message}")
        recordError(area, "Sync paused — using saved offline data", root.localizedMessage ?: "")
    }

    private fun handleWriteResult(result: Result<Unit>, area: String, fallbackTitle: String) {
        result.onFailure { error ->
            val details = error.localizedMessage ?: "Sync error"
            recordError(area, fallbackTitle, details)
            val isTransientOffline = !isOnline.value ||
                (error is FirebaseFirestoreException && error.code == FirebaseFirestoreException.Code.UNAVAILABLE)
            if (!isTransientOffline) {
                _errorBanner.value = "Could not sync changes: $details"
            }
        }
    }

    fun selectConversation(conversationId: String?) {
        _activeConversationId.value = conversationId
        messagesSyncJob?.cancel()
        if (conversationId.isNullOrBlank()) return
        messagesSyncJob = viewModelScope.launch {
            firestore.observeMessages(currentUserId, conversationId)
                .catch { error -> unwrapAndLogSyncError("messages", error) }
                .collect { remoteMsgs ->
                    db.messageDao().upsertAll(
                        remoteMsgs.map { m ->
                            LocalMessageEntity(
                                id = m.id,
                                userId = m.userId.ifBlank { currentUserId },
                                conversationId = m.conversationId.ifBlank { conversationId },
                                role = m.role,
                                content = m.content,
                                engineMode = m.engineMode,
                                citationsJson = m.citationsJson,
                                attachmentsJson = m.attachmentsJson,
                                agentRunId = m.agentRunId,
                                errorFlag = m.errorFlag,
                                createdAtMillis = m.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                                updatedAtMillis = m.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                            )
                        }
                    )
                }
        }
    }

    fun startNewChat() {
        stopGeneration()
        _editingMessage.value = null
        _pendingAttachments.value = emptyList()
        _activeConversationId.value = null
        messagesSyncJob?.cancel()
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            prefsStore.setOnboardingDone(currentUserId, true)
        }
    }

    fun reopenOnboarding() {
        viewModelScope.launch {
            prefsStore.setOnboardingDone(currentUserId, false)
        }
    }

    fun dismissNotice() {
        _uiNotice.value = null
    }

    fun dismissError() {
        _errorBanner.value = null
    }

    fun beginEditMessage(msg: LocalMessageEntity) {
        _editingMessage.value = msg
    }

    fun cancelEditMessage() {
        _editingMessage.value = null
    }

    fun attachFile(uri: Uri, isImage: Boolean) {
        viewModelScope.launch {
            val res = docProcessor.processDocumentUri(currentUserId, uri, isImage)
            if (!isSessionActive()) return@launch
            res.fold(
                onSuccess = { processed ->
                    val doc = processed.savedDocument
                    if (doc != null) {
                        db.savedDocumentDao().upsert(doc)
                        val remoteRes = firestore.upsertFile(
                            userId = currentUserId,
                            fileId = doc.id,
                            name = doc.name,
                            mimeType = doc.mimeType,
                            sizeBytes = doc.sizeBytes,
                            extractedPreview = processed.attachment.extractedPreview,
                            extractedText = doc.extractedText,
                            wordCount = doc.wordCount,
                            pageCount = doc.pageCount,
                            isNew = true
                        )
                        handleWriteResult(remoteRes, "files", "Failed to sync uploaded file")
                    }
                    _pendingAttachments.value = _pendingAttachments.value + processed.attachment
                    _uiNotice.value = "Attached ${processed.attachment.name}"
                },
                onFailure = { e ->
                    _errorBanner.value = e.localizedMessage ?: "Failed to process file"
                    recordError("attachment", "Attachment processing failed", e.localizedMessage ?: "")
                }
            )
        }
    }

    fun removePendingAttachment(id: String) {
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.id == id }
    }

    fun sendMessage(rawText: String) {
        val trimmed = rawText.trim()
        val attachments = _pendingAttachments.value
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        if (_isGenerating.value) return

        val editing = _editingMessage.value
        if (editing != null) {
            _editingMessage.value = null
            submitEditedMessage(editing, trimmed)
            return
        }

        val effectivePrompt = if (trimmed.isNotBlank()) trimmed else "Analyze the attached file(s)."
        _pendingAttachments.value = emptyList()

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val isNewConv = _activeConversationId.value.isNullOrBlank()
            val convId = _activeConversationId.value ?: UUID.randomUUID().toString()
            val currentSettings = settings.value
            val activeModel = downloadedModels.value.firstOrNull { it.modelId == currentSettings.activeModelId }

            val convTitle = if (isNewConv) {
                val intent = inputEngine.analyze(effectivePrompt, attachments.isNotEmpty()).intent
                inputEngine.generateSmartTitle(effectivePrompt, intent)
            } else {
                conversations.value.firstOrNull { it.id == convId }?.title ?: "Conversation"
            }

            val existingCount = if (isNewConv) 0L else {
                conversations.value.firstOrNull { it.id == convId }?.messageCount ?: 0L
            }

            val convEntity = LocalConversationEntity(
                id = convId,
                userId = currentUserId,
                title = convTitle,
                archived = false,
                pinned = conversations.value.firstOrNull { it.id == convId }?.pinned ?: false,
                lastMessagePreview = effectivePrompt.take(160),
                messageCount = existingCount + 1L,
                modelUsed = activeModel?.displayName ?: "Standard",
                createdAtMillis = conversations.value.firstOrNull { it.id == convId }?.createdAtMillis ?: now,
                updatedAtMillis = now
            )
            db.conversationDao().upsert(convEntity)
            if (isNewConv) {
                selectConversation(convId)
            }

            // Persist user message locally and to Firestore
            val userMsgId = UUID.randomUUID().toString()
            val attachmentsJson = attachments.toJsonString()
            val userMsg = LocalMessageEntity(
                id = userMsgId,
                userId = currentUserId,
                conversationId = convId,
                role = "user",
                content = effectivePrompt,
                engineMode = "user_input",
                citationsJson = "[]",
                attachmentsJson = attachmentsJson,
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = now,
                updatedAtMillis = now
            )
            db.messageDao().upsert(userMsg)

            val convRes = firestore.createOrUpdateConversation(
                userId = currentUserId,
                conversationId = convId,
                title = convEntity.title,
                archived = convEntity.archived,
                pinned = convEntity.pinned,
                lastMessagePreview = convEntity.lastMessagePreview,
                messageCount = convEntity.messageCount,
                modelUsed = convEntity.modelUsed,
                isNew = isNewConv
            )
            handleWriteResult(convRes, "conversations", "Failed to save conversation")

            val msgRes = firestore.upsertMessage(
                userId = currentUserId,
                conversationId = convId,
                messageId = userMsgId,
                role = "user",
                content = effectivePrompt,
                engineMode = "user_input",
                citationsJson = "[]",
                attachmentsJson = attachmentsJson,
                agentRunId = "",
                errorFlag = false,
                isNew = true
            )
            handleWriteResult(msgRes, "messages", "Failed to save message")

            runAssistantGeneration(convId, effectivePrompt, attachments, activeModel)
        }
    }

    private fun submitEditedMessage(original: LocalMessageEntity, newContent: String) {
        if (newContent.isBlank()) return
        if (_isGenerating.value) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = original.copy(content = newContent, updatedAtMillis = now)
            db.messageDao().upsert(updated)
            val editRes = firestore.upsertMessage(
                userId = currentUserId,
                conversationId = original.conversationId,
                messageId = original.id,
                role = original.role,
                content = newContent,
                engineMode = original.engineMode,
                citationsJson = original.citationsJson,
                attachmentsJson = original.attachmentsJson,
                agentRunId = original.agentRunId,
                errorFlag = false,
                isNew = false
            )
            handleWriteResult(editRes, "messages", "Failed to update message")

            // Remove trailing assistant replies after the edited message and regenerate
            val allMsgs = db.messageDao().getMessagesOnce(currentUserId, original.conversationId)
            val idx = allMsgs.indexOfFirst { it.id == original.id }
            if (idx >= 0 && idx + 1 < allMsgs.size) {
                for (trailing in allMsgs.drop(idx + 1)) {
                    db.messageDao().deleteById(currentUserId, trailing.id)
                    handleWriteResult(
                        firestore.deleteMessage(currentUserId, original.conversationId, trailing.id),
                        "messages",
                        "Failed to remove outdated reply"
                    )
                }
            }
            val activeModel = downloadedModels.value.firstOrNull { it.modelId == settings.value.activeModelId }
            runAssistantGeneration(original.conversationId, newContent, emptyList(), activeModel)
        }
    }

    fun regenerateLastResponse() {
        val convId = _activeConversationId.value ?: return
        if (_isGenerating.value) return
        viewModelScope.launch {
            val msgs = db.messageDao().getMessagesOnce(currentUserId, convId)
            val lastUser = msgs.lastOrNull { it.role == "user" } ?: return@launch
            val lastMsg = msgs.lastOrNull()
            if (lastMsg != null && lastMsg.role == "assistant") {
                db.messageDao().deleteById(currentUserId, lastMsg.id)
                handleWriteResult(
                    firestore.deleteMessage(currentUserId, convId, lastMsg.id),
                    "messages",
                    "Failed to delete previous reply"
                )
            }
            val activeModel = downloadedModels.value.firstOrNull { it.modelId == settings.value.activeModelId }
            runAssistantGeneration(convId, lastUser.content, emptyList(), activeModel)
        }
    }

    fun retryFailedMessage(failedAssistantMsg: LocalMessageEntity) {
        if (_isGenerating.value) return
        val convId = failedAssistantMsg.conversationId
        viewModelScope.launch {
            db.messageDao().deleteById(currentUserId, failedAssistantMsg.id)
            handleWriteResult(
                firestore.deleteMessage(currentUserId, convId, failedAssistantMsg.id),
                "messages",
                "Failed to remove error message"
            )
            val msgs = db.messageDao().getMessagesOnce(currentUserId, convId)
            val lastUser = msgs.lastOrNull { it.role == "user" } ?: return@launch
            val activeModel = downloadedModels.value.firstOrNull { it.modelId == settings.value.activeModelId }
            runAssistantGeneration(convId, lastUser.content, emptyList(), activeModel)
        }
    }

    private fun runAssistantGeneration(
        convId: String,
        prompt: String,
        attachments: List<AttachmentInfo>,
        activeModel: DownloadedModelEntity?
    ) {
        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            val requestStartMillis = System.currentTimeMillis()
            _isGenerating.value = true
            _generationStatus.value = "Preparing context..."
            _streamingContent.value = ""

            try {
                val history = db.messageDao().getMessagesOnce(currentUserId, convId)
                val mems = db.memoryDao().getMemoriesOnce(currentUserId)
                val allDocs = db.savedDocumentDao().getDocumentsOnce(currentUserId)
                val attachedDocIds = attachments.mapNotNull { it.savedDocumentId.takeIf(String::isNotBlank) }.toSet()
                val relevantDocs = if (attachedDocIds.isNotEmpty()) {
                    allDocs.filter { it.id in attachedDocIds }
                } else {
                    allDocs.take(2)
                }

                var finalAnswer = ""
                var finalEngine = "Standard"
                var finalCitations = emptyList<Citation>()
                var memoryProposal: String? = null
                var streamError: String? = null

                brain.processMessageStream(
                    userId = currentUserId,
                    userInput = prompt,
                    conversationHistory = history,
                    memories = mems,
                    attachedDocs = relevantDocs,
                    activeModel = activeModel,
                    settings = settings.value,
                    isOnline = isOnline.value
                ).collect { event ->
                    when (event) {
                        is BrainStreamEvent.Status -> _generationStatus.value = event.text
                        is BrainStreamEvent.TokenChunk -> {
                            _streamingContent.value = event.fullTextSoFar
                            finalAnswer = event.fullTextSoFar
                            finalEngine = event.engineMode
                        }
                        is BrainStreamEvent.Completed -> {
                            finalAnswer = event.finalText
                            finalEngine = event.engineMode
                            finalCitations = event.citations
                            memoryProposal = event.memoryProposal
                        }
                        is BrainStreamEvent.Failed -> {
                            streamError = event.errorMessage
                        }
                    }
                }

                if (!isSessionActive()) return@launch

                if (streamError != null) {
                    withContext(NonCancellable) {
                        saveAssistantMessage(
                            convId = convId,
                            content = "I encountered an error while processing your request: $streamError",
                            engineMode = "Error",
                            citations = emptyList(),
                            errorFlag = true
                        )
                    }
                } else {
                    val savedMsgId = withContext(NonCancellable) {
                        saveAssistantMessage(
                            convId = convId,
                            content = finalAnswer,
                            engineMode = finalEngine,
                            citations = finalCitations,
                            errorFlag = false
                        )
                    }
                    if (isSessionActive()) {
                        maybeSendResponseReadyNotification(
                            convId = convId,
                            previewText = finalAnswer,
                            destination = JasperNotificationHelper.DESTINATION_CHAT,
                            uniqueKey = "chat_$savedMsgId",
                            requestStartMillis = requestStartMillis
                        )
                        val proposal = memoryProposal
                        if (!proposal.isNullOrBlank() && settings.value.memoryEnabled) {
                            addMemory(MemoryType.PREFERENCE, proposal, convId)
                            _uiNotice.value = "Saved to your Memory"
                        }
                    }
                }
            } catch (e: CancellationException) {
                val partial = _streamingContent.value.trim()
                if (partial.isNotBlank() && isSessionActive()) {
                    withContext(NonCancellable) {
                        saveAssistantMessage(
                            convId = convId,
                            content = "$partial\n\n_Generation stopped._",
                            engineMode = "Stopped",
                            citations = emptyList(),
                            errorFlag = false
                        )
                    }
                }
                throw e
            } catch (e: Exception) {
                recordError("generation", "Assistant generation failed", e.localizedMessage ?: "")
                if (isSessionActive()) {
                    withContext(NonCancellable) {
                        saveAssistantMessage(
                            convId = convId,
                            content = "Unable to complete response: ${e.localizedMessage ?: "Unexpected error"}. Tap Retry to try again.",
                            engineMode = "Error",
                            citations = emptyList(),
                            errorFlag = true
                        )
                    }
                }
            } finally {
                _isGenerating.value = false
                _generationStatus.value = ""
                _streamingContent.value = ""
            }
        }
    }

    private suspend fun maybeSendResponseReadyNotification(
        convId: String,
        previewText: String,
        destination: String,
        uniqueKey: String,
        requestStartMillis: Long
    ) {
        val prefs = prefsStore.getNotificationPreferencesOnce(currentUserId)
        if (!prefs.notificationsEnabled || !prefs.responseReadyEnabled) return

        val elapsed = System.currentTimeMillis() - requestStartMillis
        val isAwayFromApp = !app.isAppInForeground.value
        val isViewingElsewhere = app.visibleDestination.value != destination ||
            (destination == JasperNotificationHelper.DESTINATION_CHAT && app.visibleConversationId.value != convId)

        val shouldNotify = (isAwayFromApp && elapsed >= 1_200L) ||
            (!isAwayFromApp && isViewingElsewhere && elapsed >= 2_500L)
        if (!shouldNotify) return

        val convTitle = conversations.value.firstOrNull { it.id == convId }?.title ?: "Jasper"
        JasperNotificationHelper.showResponseReadyNotification(
            context = app,
            userId = currentUserId,
            conversationId = convId,
            conversationTitle = convTitle,
            previewText = previewText,
            destination = destination,
            uniqueKey = uniqueKey
        )
    }

    private suspend fun saveAssistantMessage(
        convId: String,
        content: String,
        engineMode: String,
        citations: List<Citation>,
        errorFlag: Boolean
    ): String {
        if (!isSessionActive()) return ""
        val now = System.currentTimeMillis()
        val msgId = UUID.randomUUID().toString()
        val citationsJson = citations.toJsonString()
        val entity = LocalMessageEntity(
            id = msgId,
            userId = currentUserId,
            conversationId = convId,
            role = "assistant",
            content = content,
            engineMode = engineMode,
            citationsJson = citationsJson,
            attachmentsJson = "[]",
            agentRunId = "",
            errorFlag = errorFlag,
            createdAtMillis = now,
            updatedAtMillis = now
        )
        db.messageDao().upsert(entity)

        val conv = conversations.value.firstOrNull { it.id == convId }
        if (conv != null) {
            val updatedConv = conv.copy(
                lastMessagePreview = content.replace(Regex("[#*_`]"), "").take(160),
                messageCount = conv.messageCount + 1L,
                modelUsed = engineMode,
                updatedAtMillis = now
            )
            db.conversationDao().upsert(updatedConv)
            handleWriteResult(
                firestore.createOrUpdateConversation(
                    userId = currentUserId,
                    conversationId = convId,
                    title = updatedConv.title,
                    archived = updatedConv.archived,
                    pinned = updatedConv.pinned,
                    lastMessagePreview = updatedConv.lastMessagePreview,
                    messageCount = updatedConv.messageCount,
                    modelUsed = updatedConv.modelUsed,
                    isNew = false
                ),
                "conversations",
                "Failed to update conversation"
            )
        }

        handleWriteResult(
            firestore.upsertMessage(
                userId = currentUserId,
                conversationId = convId,
                messageId = msgId,
                role = "assistant",
                content = content,
                engineMode = engineMode,
                citationsJson = citationsJson,
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = errorFlag,
                isNew = true
            ),
            "messages",
            "Failed to save assistant reply"
        )
        return msgId
    }

    fun stopGeneration() {
        localLlmEngine.cancelGeneration()
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _isGenerating.value = false
        _generationStatus.value = ""
    }

    // --- CONVERSATION MANAGEMENT ---

    fun renameConversation(conv: LocalConversationEntity, newTitle: String) {
        val clean = newTitle.trim().take(160)
        if (clean.isBlank()) return
        viewModelScope.launch {
            val updated = conv.copy(title = clean, updatedAtMillis = System.currentTimeMillis())
            db.conversationDao().upsert(updated)
            firestore.createOrUpdateConversation(
                userId = currentUserId,
                conversationId = conv.id,
                title = updated.title,
                archived = updated.archived,
                pinned = updated.pinned,
                lastMessagePreview = updated.lastMessagePreview,
                messageCount = updated.messageCount,
                modelUsed = updated.modelUsed,
                isNew = false
            )
        }
    }

    fun togglePinConversation(conv: LocalConversationEntity) {
        viewModelScope.launch {
            val updated = conv.copy(pinned = !conv.pinned, updatedAtMillis = System.currentTimeMillis())
            db.conversationDao().upsert(updated)
            firestore.createOrUpdateConversation(
                userId = currentUserId,
                conversationId = conv.id,
                title = updated.title,
                archived = updated.archived,
                pinned = updated.pinned,
                lastMessagePreview = updated.lastMessagePreview,
                messageCount = updated.messageCount,
                modelUsed = updated.modelUsed,
                isNew = false
            )
        }
    }

    fun toggleArchiveConversation(conv: LocalConversationEntity) {
        viewModelScope.launch {
            val updated = conv.copy(archived = !conv.archived, updatedAtMillis = System.currentTimeMillis())
            db.conversationDao().upsert(updated)
            if (updated.archived && _activeConversationId.value == conv.id) {
                _activeConversationId.value = null
            }
            firestore.createOrUpdateConversation(
                userId = currentUserId,
                conversationId = conv.id,
                title = updated.title,
                archived = updated.archived,
                pinned = updated.pinned,
                lastMessagePreview = updated.lastMessagePreview,
                messageCount = updated.messageCount,
                modelUsed = updated.modelUsed,
                isNew = false
            )
            _uiNotice.value = if (updated.archived) "Archived '${conv.title}'" else "Restored '${conv.title}'"
        }
    }

    fun deleteConversation(convId: String) {
        viewModelScope.launch {
            db.messageDao().deleteForConversation(currentUserId, convId)
            db.conversationDao().deleteById(currentUserId, convId)
            if (_activeConversationId.value == convId) {
                _activeConversationId.value = null
            }
            firestore.deleteConversation(currentUserId, convId)
            _uiNotice.value = "Conversation deleted"
        }
    }

    fun clearAllChatHistory() {
        viewModelScope.launch {
            val list = db.conversationDao().getConversationsOnce(currentUserId)
            for (c in list) {
                firestore.deleteConversation(currentUserId, c.id)
            }
            db.messageDao().clearAllForUser(currentUserId)
            db.conversationDao().clearAllForUser(currentUserId)
            _activeConversationId.value = null
            _uiNotice.value = "All chat history cleared"
        }
    }

    suspend fun exportConversationAsMarkdown(convId: String): String {
        val conv = conversations.value.firstOrNull { it.id == convId }
        val msgs = db.messageDao().getMessagesOnce(currentUserId, convId)
        return buildString {
            appendLine("# ${conv?.title ?: "Jasper Conversation"}")
            appendLine()
            msgs.forEach { m ->
                val speaker = when {
                    m.role == "user" -> "You"
                    m.engineMode.isBlank() ||
                        m.engineMode == "Standard" ||
                        m.engineMode.contains("Fallback", ignoreCase = true) -> "Jasper"
                    else -> "Jasper (${m.engineMode})"
                }
                appendLine("### $speaker")
                appendLine(m.content)
                appendLine()
            }
        }
    }

    suspend fun exportAllUserDataJson(): String {
        val convs = db.conversationDao().getConversationsOnce(currentUserId)
        val mems = db.memoryDao().getMemoriesOnce(currentUserId)
        val userNotes = db.noteDao().getNotesOnce(currentUserId)
        val root = JSONObject()
        root.put("userId", currentUserId)
        root.put("exportedAtMillis", System.currentTimeMillis())

        val convArr = JSONArray()
        for (c in convs) {
            val cObj = JSONObject()
            cObj.put("id", c.id)
            cObj.put("title", c.title)
            cObj.put("archived", c.archived)
            cObj.put("pinned", c.pinned)
            val msgs = db.messageDao().getMessagesOnce(currentUserId, c.id)
            val msgArr = JSONArray()
            msgs.forEach { m ->
                msgArr.put(JSONObject().apply {
                    put("role", m.role)
                    put("content", m.content)
                    put("engineMode", m.engineMode)
                })
            }
            cObj.put("messages", msgArr)
            convArr.put(cObj)
        }
        root.put("conversations", convArr)

        val memArr = JSONArray()
        mems.forEach { mem ->
            memArr.put(JSONObject().apply {
                put("type", mem.type)
                put("content", mem.content)
            })
        }
        root.put("memories", memArr)

        val noteArr = JSONArray()
        userNotes.forEach { n ->
            noteArr.put(JSONObject().apply {
                put("title", n.title)
                put("content", n.content)
            })
        }
        root.put("notes", noteArr)
        return root.toString(2)
    }

    // --- MEMORY MANAGEMENT ---

    fun addMemory(type: MemoryType, content: String, sourceConvId: String = "") {
        val clean = content.trim().take(2000)
        if (clean.isBlank()) return
        if (!settings.value.memoryEnabled) {
            _uiNotice.value = "Memory is currently disabled in Settings."
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            val keywords = inputEngine.extractKeywords(clean).joinToString(",")
            val entity = LocalMemoryEntity(
                id = id,
                userId = currentUserId,
                type = type.wireValue,
                content = clean,
                keywords = keywords,
                sourceConversationId = sourceConvId,
                approvedByUser = true,
                createdAtMillis = now,
                updatedAtMillis = now
            )
            db.memoryDao().upsert(entity)
            firestore.upsertMemory(
                userId = currentUserId,
                memoryId = id,
                type = type,
                content = clean,
                keywords = keywords,
                sourceConversationId = sourceConvId,
                approvedByUser = true,
                isNew = true
            )
        }
    }

    fun updateMemory(entity: LocalMemoryEntity, newContent: String, newType: MemoryType) {
        val clean = newContent.trim().take(2000)
        if (clean.isBlank()) return
        viewModelScope.launch {
            val keywords = inputEngine.extractKeywords(clean).joinToString(",")
            val updated = entity.copy(
                content = clean,
                type = newType.wireValue,
                keywords = keywords,
                updatedAtMillis = System.currentTimeMillis()
            )
            db.memoryDao().upsert(updated)
            firestore.upsertMemory(
                userId = currentUserId,
                memoryId = entity.id,
                type = newType,
                content = clean,
                keywords = keywords,
                sourceConversationId = entity.sourceConversationId,
                approvedByUser = true,
                isNew = false
            )
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            db.memoryDao().deleteById(currentUserId, memoryId)
            firestore.deleteMemory(currentUserId, memoryId)
        }
    }

    fun clearAllMemories() {
        viewModelScope.launch {
            db.memoryDao().clearAllForUser(currentUserId)
            firestore.clearAllMemories(currentUserId)
            _uiNotice.value = "All personal memories cleared"
        }
    }

    // --- NOTES & DOCUMENTS ---

    fun saveNote(title: String, content: String, tags: String = "", existingId: String? = null) {
        val cleanTitle = title.trim().ifBlank { "Untitled Note" }.take(200)
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val id = existingId ?: UUID.randomUUID().toString()
            val isNew = existingId == null
            val entity = LocalNoteEntity(
                id = id,
                userId = currentUserId,
                title = cleanTitle,
                content = content.take(25000),
                tags = tags.take(400),
                createdAtMillis = now,
                updatedAtMillis = now
            )
            db.noteDao().upsert(entity)
            handleWriteResult(
                firestore.upsertNote(currentUserId, id, cleanTitle, entity.content, entity.tags, isNew = isNew),
                "notes",
                "Failed to sync note"
            )
            _uiNotice.value = "Note saved"
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            db.noteDao().deleteById(currentUserId, noteId)
            handleWriteResult(firestore.deleteNote(currentUserId, noteId), "notes", "Failed to delete note")
        }
    }

    fun deleteDocument(docId: String) {
        viewModelScope.launch {
            db.savedDocumentDao().deleteById(currentUserId, docId)
            handleWriteResult(firestore.deleteFile(currentUserId, docId), "files", "Failed to delete file")
        }
    }

    // --- KNOWLEDGE EXPLORER ---

    fun runKnowledgeExplorerSearch(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch {
            _isSearchingKnowledge.value = true
            val res = app.knowledgeRetrievalEngine.search(
                userId = currentUserId,
                query = query,
                allowOnline = settings.value.webKnowledgeEnabled,
                isOnline = isOnline.value,
                preferDocs = true
            )
            _knowledgeExplorerResults.value = res.items
            if (res.items.isEmpty() && res.sourceErrors.isNotEmpty()) {
                _errorBanner.value = res.sourceErrors.first()
            }
            _isSearchingKnowledge.value = false
        }
    }

    fun clearKnowledgeCache() {
        viewModelScope.launch {
            db.knowledgeCacheDao().clearCacheForUser(currentUserId)
            _uiNotice.value = "Offline knowledge cache cleared"
        }
    }

    // --- AGENT ENGINE ---

    fun startAgentTask(goal: String, saveAsNote: Boolean) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isBlank()) return
        if (activeAgentJob?.isActive == true) return

        activeAgentJob = viewModelScope.launch {
            val agentStartMillis = System.currentTimeMillis()
            val runId = UUID.randomUUID().toString()
            val plan = agentEngine.buildPlan(
                goal = cleanGoal,
                hasDocuments = documents.value.isNotEmpty(),
                saveSummaryNote = saveAsNote
            )
            val steps = plan.steps.toMutableList()
            val collectedCitations = mutableListOf<Citation>()

            _activeAgentRun.value = ActiveAgentUiState(
                runId = runId,
                goal = cleanGoal,
                status = AgentStatus.RUNNING,
                steps = steps.toList()
            )

            val now = System.currentTimeMillis()
            val initialRun = LocalAgentRunEntity(
                id = runId,
                userId = currentUserId,
                goal = cleanGoal,
                status = AgentStatus.RUNNING.wireValue,
                stepsJson = steps.toJsonString(),
                finalSummary = "",
                createdAtMillis = now,
                updatedAtMillis = now
            )
            db.agentRunDao().upsert(initialRun)
            firestore.createAgentRun(
                userId = currentUserId,
                runId = runId,
                goal = cleanGoal,
                status = AgentStatus.RUNNING,
                stepsJson = initialRun.stepsJson,
                finalSummary = ""
            )

            try {
                for (i in steps.indices) {
                    val step = steps[i]

                    // Permission check before sensitive/external state-changing actions
                    if (step.requiresPermission && settings.value.confirmActionsEnabled) {
                        steps[i] = step.copy(status = "awaiting_permission")
                        _activeAgentRun.value = _activeAgentRun.value?.copy(
                            status = AgentStatus.AWAITING_PERMISSION,
                            steps = steps.toList()
                        )
                        val deferred = CompletableDeferred<Boolean>()
                        _pendingPermissionPrompt.value = PendingPermissionPrompt(
                            title = step.title,
                            description = step.description,
                            toolName = step.toolName,
                            deferred = deferred
                        )
                        val approved = deferred.await()
                        _pendingPermissionPrompt.value = null
                        if (!approved) {
                            steps[i] = step.copy(
                                status = "cancelled",
                                errorMessage = "Denied by user permission policy"
                            )
                            _activeAgentRun.value = _activeAgentRun.value?.copy(
                                status = AgentStatus.RUNNING,
                                steps = steps.toList()
                            )
                            continue
                        }
                    }

                    steps[i] = step.copy(status = "running")
                    _activeAgentRun.value = _activeAgentRun.value?.copy(
                        status = AgentStatus.RUNNING,
                        steps = steps.toList()
                    )

                    val execOut = agentEngine.executeStep(
                        userId = currentUserId,
                        goal = cleanGoal,
                        step = steps[i],
                        priorOutputs = steps.toList(),
                        priorCitations = collectedCitations,
                        settings = settings.value,
                        isOnline = isOnline.value
                    )
                    steps[i] = execOut.updatedStep
                    collectedCitations.addAll(execOut.citations)

                    if (execOut.noteToSave != null) {
                        saveNote(
                            title = execOut.noteToSave.first,
                            content = execOut.noteToSave.second,
                            tags = "agent,research"
                        )
                    }

                    _activeAgentRun.value = _activeAgentRun.value?.copy(
                        steps = steps.toList(),
                        citations = collectedCitations.distinctBy { it.url.ifBlank { it.title } }
                    )
                }

                if (!isSessionActive()) return@launch
                val report = agentEngine.buildFinalReport(cleanGoal, steps, collectedCitations)
                val finalStepsJson = steps.toJsonString()
                _activeAgentRun.value = _activeAgentRun.value?.copy(
                    status = AgentStatus.COMPLETED,
                    steps = steps.toList(),
                    finalReport = report,
                    citations = collectedCitations.distinctBy { it.url.ifBlank { it.title } }
                )

                val doneRun = initialRun.copy(
                    status = AgentStatus.COMPLETED.wireValue,
                    stepsJson = finalStepsJson,
                    finalSummary = report.take(25000),
                    updatedAtMillis = System.currentTimeMillis()
                )
                db.agentRunDao().upsert(doneRun)
                handleWriteResult(
                    firestore.updateAgentRun(
                        userId = currentUserId,
                        runId = runId,
                        status = AgentStatus.COMPLETED,
                        stepsJson = finalStepsJson,
                        finalSummary = doneRun.finalSummary,
                        goal = cleanGoal
                    ),
                    "agent_runs",
                    "Failed to save task result"
                )
                maybeSendResponseReadyNotification(
                    convId = "",
                    previewText = report,
                    destination = JasperNotificationHelper.DESTINATION_AGENT,
                    uniqueKey = "agent_$runId",
                    requestStartMillis = agentStartMillis
                )
            } catch (e: CancellationException) {
                _pendingPermissionPrompt.value = null
                if (isSessionActive()) {
                    withContext(NonCancellable) {
                        val cancelledSteps = steps.map {
                            if (it.status == "pending" || it.status == "running" || it.status == "awaiting_permission") {
                                it.copy(status = "cancelled")
                            } else it
                        }
                        val stepsJson = cancelledSteps.toJsonString()
                        _activeAgentRun.value = _activeAgentRun.value?.copy(
                            status = AgentStatus.CANCELLED,
                            steps = cancelledSteps
                        )
                        db.agentRunDao().upsert(
                            initialRun.copy(
                                status = AgentStatus.CANCELLED.wireValue,
                                stepsJson = stepsJson,
                                finalSummary = "Task cancelled by user.",
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                        firestore.updateAgentRun(
                            userId = currentUserId,
                            runId = runId,
                            status = AgentStatus.CANCELLED,
                            stepsJson = stepsJson,
                            finalSummary = "Task cancelled by user.",
                            goal = cleanGoal
                        )
                    }
                }
                throw e
            } catch (e: Exception) {
                _pendingPermissionPrompt.value = null
                if (isSessionActive()) {
                    val failedStepsJson = steps.toJsonString()
                    _activeAgentRun.value = _activeAgentRun.value?.copy(
                        status = AgentStatus.FAILED,
                        finalReport = "Agent task failed: ${e.localizedMessage}"
                    )
                    db.agentRunDao().upsert(
                        initialRun.copy(
                            status = AgentStatus.FAILED.wireValue,
                            stepsJson = failedStepsJson,
                            finalSummary = e.localizedMessage ?: "Agent execution error",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                    handleWriteResult(
                        firestore.updateAgentRun(
                            userId = currentUserId,
                            runId = runId,
                            status = AgentStatus.FAILED,
                            stepsJson = failedStepsJson,
                            finalSummary = e.localizedMessage ?: "Agent execution error",
                            goal = cleanGoal
                        ),
                        "agent_runs",
                        "Failed to update task error"
                    )
                }
            }
        }
    }

    fun respondToAgentPermission(approved: Boolean) {
        _pendingPermissionPrompt.value?.deferred?.complete(approved)
    }

    fun stopAgentTask() {
        _pendingPermissionPrompt.value?.deferred?.complete(false)
        activeAgentJob?.cancel()
        activeAgentJob = null
    }

    // --- LOCAL MODEL MANAGEMENT ---

    fun refreshDeviceCapabilities() {
        _deviceCapabilities.value = DeviceCapabilityChecker.inspect(app)
    }

    fun refreshModelDiscovery() {
        viewModelScope.launch {
            modelManager.refreshHuggingFaceDiscovery()
        }
    }

    fun downloadCatalogModel(spec: CatalogModelSpec) {
        if (activeDownloadJob?.isActive == true) {
            _uiNotice.value = "A model download is already in progress."
            return
        }
        activeDownloadJob = viewModelScope.launch {
            val caps = DeviceCapabilityChecker.inspect(app)
            _deviceCapabilities.value = caps
            modelManager.downloadModel(currentUserId, spec, caps).fold(
                onSuccess = { downloaded ->
                    _uiNotice.value = "Downloaded & verified ${downloaded.displayName}"
                    refreshDeviceCapabilities()
                },
                onFailure = { e ->
                    if (e !is CancellationException) {
                        _errorBanner.value = e.localizedMessage ?: "Model download failed"
                        recordError("model_download", "Model download failed", e.localizedMessage ?: "")
                    }
                }
            )
        }
    }

    fun cancelModelDownload() {
        modelManager.cancelActiveDownload()
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        _uiNotice.value = "Download cancelled"
    }

    fun importLocalModel(uri: Uri) {
        viewModelScope.launch {
            modelManager.importLocalModelUri(currentUserId, uri).fold(
                onSuccess = { imported ->
                    _uiNotice.value = "Imported ${imported.displayName}"
                    refreshDeviceCapabilities()
                },
                onFailure = { e ->
                    _errorBanner.value = e.localizedMessage ?: "Failed to import model file"
                }
            )
        }
    }

    fun activateModel(modelId: String) {
        viewModelScope.launch {
            if (modelId.isBlank()) {
                localLlmEngine.unloadModel()
                updateSettings(settings.value.copy(activeModelId = ""))
                _uiNotice.value = "Switched to Standard Mode"
                return@launch
            }
            val model = downloadedModels.value.firstOrNull { it.modelId == modelId } ?: return@launch
            val loadRes = localLlmEngine.loadModel(model.modelId, model.localPath)
            loadRes.fold(
                onSuccess = {
                    updateSettings(settings.value.copy(activeModelId = modelId))
                    _uiNotice.value = "Activated ${model.displayName}"
                },
                onFailure = { e ->
                    _errorBanner.value = e.localizedMessage ?: "Model could not be loaded on this device"
                    recordError("model_load", "Model failed to load", e.localizedMessage ?: "")
                }
            )
        }
    }

    fun deleteDownloadedModel(entity: DownloadedModelEntity) {
        viewModelScope.launch {
            if (settings.value.activeModelId == entity.modelId) {
                localLlmEngine.unloadModel()
                updateSettings(settings.value.copy(activeModelId = ""))
            }
            modelManager.deleteModel(currentUserId, entity)
            refreshDeviceCapabilities()
            _uiNotice.value = "Removed ${entity.displayName}"
        }
    }

    // --- SETTINGS ---

    fun updateSettings(newSettings: UserSettingsRecord) {
        val scoped = newSettings.copy(userId = currentUserId)
        viewModelScope.launch {
            prefsStore.saveLocalSettings(currentUserId, scoped)
            firestore.saveSettings(currentUserId, scoped)
        }
    }

    fun updateNotificationPreferences(updated: NotificationPreferences) {
        viewModelScope.launch {
            prefsStore.saveNotificationPreferences(currentUserId, updated)
            DailyNotificationScheduler.syncSchedule(
                context = app,
                userId = currentUserId,
                prefs = updated,
                forceReschedule = updated.notificationsEnabled && updated.dailyEngagementEnabled
            )
        }
    }

    fun refreshNotificationSchedule() {
        viewModelScope.launch {
            val prefs = prefsStore.getNotificationPreferencesOnce(currentUserId)
            DailyNotificationScheduler.syncSchedule(
                context = app,
                userId = currentUserId,
                prefs = prefs
            )
        }
    }

    fun markNotificationPermissionAsked() {
        viewModelScope.launch {
            prefsStore.markNotificationPermissionAsked(currentUserId)
        }
    }

    suspend fun prepareForSignOut() {
        _pendingPermissionPrompt.value?.deferred?.complete(false)
        _pendingPermissionPrompt.value = null
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        activeAgentJob?.cancel()
        activeAgentJob = null
        modelManager.cancelActiveDownload()
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        messagesSyncJob?.cancel()
        messagesSyncJob = null
        syncJobs.forEach { it.cancel() }
        syncJobs.clear()

        localLlmEngine.cancelGeneration()
        localLlmEngine.unloadModel()

        _isGenerating.value = false
        _generationStatus.value = ""
        _streamingContent.value = ""
        _activeConversationId.value = null
        _pendingAttachments.value = emptyList()
        _editingMessage.value = null
        _activeAgentRun.value = null
        _errorBanner.value = null

        DailyNotificationScheduler.cancelDailyEngagement(app)
        app.clearSessionTransientState()
    }

    private fun recordError(area: String, message: String, details: String) {
        viewModelScope.launch {
            db.errorRecordDao().insert(
                ErrorRecordEntity(
                    id = UUID.randomUUID().toString(),
                    userId = currentUserId,
                    area = area,
                    message = message,
                    details = details.take(1000),
                    createdAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        activeGenerationJob?.cancel()
        activeAgentJob?.cancel()
        activeDownloadJob?.cancel()
        messagesSyncJob?.cancel()
        syncJobs.forEach { it.cancel() }
        syncJobs.clear()
        localLlmEngine.cancelGeneration()
    }
}
