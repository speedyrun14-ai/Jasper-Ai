package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.JasperApplication
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.data.local.DeviceQwenDownloadPrefs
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
import com.example.data.local.ServerEndpointConfig
import com.example.data.model.AgentStatus
import com.example.data.model.AgentStep
import com.example.data.model.AttachmentInfo
import com.example.data.model.Citation
import com.example.data.model.JasperJson
import com.example.data.model.MemoryType
import com.example.data.model.UserSettingsRecord
import com.example.data.model.toJsonString
import com.example.data.remote.FirestoreConversationSyncTarget
import com.example.data.remote.KnowledgeItem
import com.example.data.remote.OfflineConversationSyncer
import com.example.core.verifyAndRefreshDeviceSession
import com.example.intelligence.AiDiagnosticSnapshot
import com.example.intelligence.BrainStreamEvent
import com.example.intelligence.CatalogModelSpec
import com.example.intelligence.CloudAiEngine
import com.example.intelligence.CloudflareImageClient
import com.example.intelligence.GenerationLifecycleState
import com.example.intelligence.GenerationSessionHandle
import com.example.intelligence.ImageGenerationResult
import com.example.intelligence.ImageQuotaStatus
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.ModelDownloadProgress
import com.example.intelligence.ModelDownloadState
import com.example.intelligence.ServerHealthResult
import com.example.intelligence.TaskIntent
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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

enum class GenerationState {
    IDLE,
    GENERATING,
    COMPLETED,
    FAILED,
    CANCELLED
}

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

    val serverConfig: StateFlow<ServerEndpointConfig> = prefsStore
        .observeServerConfig(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ServerEndpointConfig())

    val imageGatewayUrl: StateFlow<String> = prefsStore
        .observeImageGatewayUrl(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "")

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

    val bookmarkedMessages: StateFlow<List<LocalMessageEntity>> = db.messageDao()
        .observeBookmarkedMessages(currentUserId)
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

    val sharedOfflineModels: StateFlow<List<DownloadedModelEntity>> = modelManager
        .observeSharedModels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val deviceQwenPrefs: StateFlow<DeviceQwenDownloadPrefs> = modelManager
        .observeDeviceQwenPrefs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DeviceQwenDownloadPrefs())

    val sharedQwen3Model: StateFlow<DownloadedModelEntity?> = combine(
        sharedOfflineModels,
        deviceQwenPrefs
    ) { models, prefs ->
        val selected = prefs.selectedModelId.takeIf { it.isNotBlank() }?.let { id ->
            models.firstOrNull { it.modelId == id }
        }
        selected ?: models.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val knowledgeCache: StateFlow<List<KnowledgeCacheEntity>> = db.knowledgeCacheDao()
        .observeRecentCache(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val errorRecords: StateFlow<List<ErrorRecordEntity>> = db.errorRecordDao()
        .observeErrors(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val catalogModels: StateFlow<List<CatalogModelSpec>> = modelManager.discoveredCatalog
    val discoveryStatus: StateFlow<String?> = modelManager.discoveryStatus
    val downloadProgress: StateFlow<ModelDownloadProgress?> = modelManager.downloadProgress

    private val _deviceCapabilities = MutableStateFlow<DeviceCapabilityReport?>(null)
    val deviceCapabilities: StateFlow<DeviceCapabilityReport?> = _deviceCapabilities.asStateFlow()

    private val _aiDiagnostics = MutableStateFlow(app.performanceDiagnostics.snapshot())
    val aiDiagnostics: StateFlow<AiDiagnosticSnapshot> = _aiDiagnostics.asStateFlow()

    private val _loadedOfflineModelId = MutableStateFlow(localLlmEngine.currentLoadedModelId())
    val loadedOfflineModelId: StateFlow<String?> = _loadedOfflineModelId.asStateFlow()

    private val generationController = app.generationController

    private val sendGuardLock = Any()
    private val conversationSyncMutexes = ConcurrentHashMap<String, Mutex>()
    private fun conversationSyncMutex(convId: String): Mutex =
        conversationSyncMutexes.getOrPut(convId) { Mutex() }
    @Volatile
    private var lastAcceptedSendUptimeMs: Long = 0L
    @Volatile
    private var lastAcceptedSendKey: String = ""

    private val _pendingAttachments = MutableStateFlow<List<AttachmentInfo>>(emptyList())
    val pendingAttachments: StateFlow<List<AttachmentInfo>> = _pendingAttachments.asStateFlow()

    private val _isUploadingAttachment = MutableStateFlow(false)
    val isUploadingAttachment: StateFlow<Boolean> = _isUploadingAttachment.asStateFlow()

    private val _generatingImageConversationId = MutableStateFlow<String?>(null)

    private val _imageQuotaStatus = MutableStateFlow<ImageQuotaStatus?>(null)
    val imageQuotaStatus: StateFlow<ImageQuotaStatus?> = _imageQuotaStatus.asStateFlow()

    val isGeneratingImage: StateFlow<Boolean> = combine(
        generationController.snapshot,
        _generatingImageConversationId,
        _activeConversationId
    ) { snap, imageConvId, activeConvId ->
        snap.isGenerating && imageConvId != null && (imageConvId == activeConvId || activeConvId == null)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val isGenerating: StateFlow<Boolean> = combine(
        generationController.snapshot,
        _activeConversationId
    ) { snap, activeConvId ->
        snap.isGenerating && (snap.conversationId == activeConvId || activeConvId == null)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val generationState: StateFlow<GenerationState> = generationController.snapshot
        .map { snap ->
            when (snap.lifecycle) {
                GenerationLifecycleState.IDLE -> GenerationState.IDLE
                GenerationLifecycleState.PREPARING,
                GenerationLifecycleState.GENERATING -> GenerationState.GENERATING
                GenerationLifecycleState.COMPLETED -> GenerationState.COMPLETED
                GenerationLifecycleState.FAILED,
                GenerationLifecycleState.TIMED_OUT -> GenerationState.FAILED
                GenerationLifecycleState.CANCELLED -> GenerationState.CANCELLED
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, GenerationState.IDLE)

    val generationStatus: StateFlow<String> = combine(
        generationController.snapshot,
        _activeConversationId
    ) { snap, activeConvId ->
        if (snap.isGenerating && (snap.conversationId == activeConvId || activeConvId == null)) {
            snap.statusText
        } else {
            ""
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val streamingContent: StateFlow<String> = combine(
        generationController.snapshot,
        _activeConversationId
    ) { snap, activeConvId ->
        if (snap.isGenerating && (snap.conversationId == activeConvId || activeConvId == null)) {
            snap.streamingText
        } else {
            ""
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, "")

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

    private val _serverHealthResult = MutableStateFlow<ServerHealthResult?>(null)
    val serverHealthResult: StateFlow<ServerHealthResult?> = _serverHealthResult.asStateFlow()

    private val _isTestingServerConnection = MutableStateFlow(false)
    val isTestingServerConnection: StateFlow<Boolean> = _isTestingServerConnection.asStateFlow()

    private var activeAgentJob: Job? = null
    private var activeDownloadJob: Job? = null
    private var messagesSyncJob: Job? = null
    private var prewarmJob: Job? = null
    private val syncJobs = mutableListOf<Job>()
    private val qwenAutoDownloadScheduled = AtomicBoolean(false)

    private fun isSessionActive(): Boolean = runCatching {
        Firebase.auth.currentUser?.uid == currentUserId
    }.getOrDefault(false)

    val availableTools: List<ToolDescriptor> = app.toolRegistry.availableTools

    private val offlineSyncer by lazy {
        OfflineConversationSyncer(
            conversationDao = db.conversationDao(),
            messageDao = db.messageDao(),
            target = FirestoreConversationSyncTarget(firestore)
        )
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _deviceCapabilities.value = DeviceCapabilityChecker.inspect(app)
        }
        syncUserProfile(userDisplayName, userEmail, userPhotoUrl)
        startCloudSyncListeners()
        syncNotificationScheduleOnInit()
        evaluateOfflineModelOnEntry()
        observeConnectivityForOfflineSync()
    }

    private fun evaluateOfflineModelOnEntry() {
        viewModelScope.launch {
            modelManager.syncWorkManagerStatus()
            prefsStore.observeOnboardingDone(currentUserId).first { it }
            if (!isSessionActive() || !qwenAutoDownloadScheduled.compareAndSet(false, true)) return@launch
            modelManager.prepareOfflineRecommendationOnly()
        }
    }

    fun startOnboardingOfflineSetup() {
        viewModelScope.launch {
            _deviceCapabilities.value = withContext(Dispatchers.IO) { DeviceCapabilityChecker.inspect(app) }
            modelManager.syncWorkManagerStatus()
            modelManager.prepareOfflineRecommendationOnly()
        }
    }

    fun confirmAndDownloadModel(modelId: String? = null, wifiOnly: Boolean? = null) {
        viewModelScope.launch {
            val caps = withContext(Dispatchers.IO) { DeviceCapabilityChecker.inspect(app) }
            _deviceCapabilities.value = caps
            val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
            val spec = if (!modelId.isNullOrBlank()) {
                modelManager.findCatalogSpec(modelId)
            } else {
                null
            } ?: modelManager.resolveTargetModelSpec(caps, prefs)
            modelManager.startConfirmedDownload(
                spec = spec,
                wifiOnly = wifiOnly ?: prefs.wifiOnlyDownload,
                replaceExisting = true
            )
            _uiNotice.value = "Starting ${spec.displayName} download..."
        }
    }

    fun downloadCatalogModel(spec: CatalogModelSpec) {
        confirmAndDownloadModel(modelId = spec.modelId)
    }

    fun skipOfflineDownload() {
        viewModelScope.launch {
            modelManager.deferDownloadPrompt()
        }
    }

    private fun observeConnectivityForOfflineSync() {
        viewModelScope.launch {
            isOnline.collect { online ->
                modelManager.syncWorkManagerStatus()
                if (online && isSessionActive()) {
                    prewarmJob?.cancel()
                    prewarmJob = null
                    brain.resetRoutingCooldown()
                    runCatching { offlineSyncer.syncPendingForUser(currentUserId) }
                } else if (!online && isSessionActive()) {
                    scheduleSafeOfflinePrewarm()
                }
            }
        }
    }

    private fun scheduleSafeOfflinePrewarm() {
        if (!isSessionActive() || generationController.snapshot.value.isGenerating) return
        prewarmJob?.cancel()
        prewarmJob = viewModelScope.launch(Dispatchers.IO) {
            val candidate = modelManager.getReadySharedModelsOrdered(
                preferredModelId = settings.value.activeModelId
            ).firstOrNull()
            if (candidate != null && candidate.verified &&
                LocalLlmEngine.validateGgufFile(File(candidate.localPath))
            ) {
                runCatching {
                    localLlmEngine.prewarmIfIdle(
                        modelId = candidate.modelId,
                        modelPath = candidate.localPath,
                        minRamMb = candidate.minRamMb,
                        displayName = candidate.displayName
                    )
                }
            }
        }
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
                    val pendingIds = db.conversationDao().getPendingSyncConversations(currentUserId)
                        .map { it.id }
                        .toSet()
                    val entities = remoteList
                        .filterNot { it.id in pendingIds }
                        .map { r ->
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
                                updatedAtMillis = r.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                                syncPending = false
                            )
                        }
                    if (entities.isNotEmpty()) {
                        db.conversationDao().upsertAll(entities)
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
                    val pendingIds = db.messageDao().getPendingSyncMessages(currentUserId)
                        .map { it.id }
                        .toSet()
                    val existingById = db.messageDao().getMessagesOnce(currentUserId, conversationId)
                        .associateBy { it.id }
                    val toUpsert = remoteMsgs
                        .filterNot { it.id in pendingIds }
                        .map { m ->
                            val existing = existingById[m.id]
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
                                updatedAtMillis = m.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                                syncPending = false,
                                feedback = existing?.feedback ?: 0,
                                bookmarked = existing?.bookmarked ?: false
                            )
                        }
                    if (toUpsert.isNotEmpty()) {
                        db.messageDao().upsertAll(toUpsert)
                    }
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

    fun refreshAiDiagnostics() {
        _aiDiagnostics.value = app.performanceDiagnostics.snapshot()
        _loadedOfflineModelId.value = localLlmEngine.currentLoadedModelId()
    }

    fun toggleMessageFeedback(messageId: String, feedbackValue: Int) {
        viewModelScope.launch {
            val current = activeMessages.value.firstOrNull { it.id == messageId } ?: return@launch
            val next = if (current.feedback == feedbackValue) 0 else feedbackValue
            db.messageDao().updateFeedback(currentUserId, messageId, next)
        }
    }

    fun toggleMessageBookmark(messageId: String) {
        viewModelScope.launch {
            val current = activeMessages.value.firstOrNull { it.id == messageId }
                ?: bookmarkedMessages.value.firstOrNull { it.id == messageId }
                ?: return@launch
            val next = !current.bookmarked
            db.messageDao().updateBookmarked(currentUserId, messageId, next)
            _uiNotice.value = if (next) "Response saved to Bookmarks" else "Removed from Bookmarks"
        }
    }

    fun attachFile(uri: Uri, isImage: Boolean) {
        viewModelScope.launch {
            if (_pendingAttachments.value.size >= 5) {
                _uiNotice.value = "You can attach up to 5 items per message."
                return@launch
            }
            _isUploadingAttachment.value = true
            try {
                val res = docProcessor.processDocumentUri(currentUserId, uri, isImage)
                if (!isSessionActive()) return@launch
                res.fold(
                    onSuccess = { processed ->
                        val doc = processed.savedDocument
                        if (doc != null) {
                            db.savedDocumentDao().upsert(doc)
                            if (isOnline.value) {
                                app.applicationScope.launch {
                                    if (!isSessionActive()) return@launch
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
                            }
                        }
                        val remainingSlots = (5 - _pendingAttachments.value.size).coerceAtLeast(0)
                        val newAttachments = buildList {
                            add(processed.attachment)
                            addAll(processed.extraImageAttachments)
                        }.take(remainingSlots)
                        _pendingAttachments.value = _pendingAttachments.value + newAttachments
                        if (!processed.attachment.isImage) {
                            _uiNotice.value = "Attached ${processed.attachment.name}"
                        } else if (processed.extraImageAttachments.isNotEmpty()) {
                            val totalPages = 1 + processed.extraImageAttachments.size
                            _uiNotice.value = "Rendered $totalPages page(s) from scanned PDF"
                        }
                    },
                    onFailure = { e ->
                        _errorBanner.value = e.localizedMessage ?: "Failed to process file"
                        recordError("attachment", "Attachment processing failed", e.localizedMessage ?: "")
                    }
                )
            } finally {
                _isUploadingAttachment.value = false
            }
        }
    }

    fun removePendingAttachment(id: String) {
        val removed = _pendingAttachments.value.firstOrNull { it.id == id }
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.id == id }
        if (removed != null && removed.isImage) {
            docProcessor.deleteAttachmentFile(removed.localUri)
        }
    }

    fun sendMessage(rawText: String) {
        val trimmed = rawText.trim()
        val attachments = _pendingAttachments.value
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        if (_isUploadingAttachment.value) return

        val editing = _editingMessage.value
        if (editing != null) {
            if (trimmed.isBlank()) return
            val activeSnap = generationController.snapshot.value
            if (activeSnap.isGenerating) {
                app.performanceDiagnostics.recordDuplicateBlocked("edit_while_generating")
                return
            }
            _editingMessage.value = null
            submitEditedMessage(editing, trimmed)
            return
        }

        val isNewConv = _activeConversationId.value.isNullOrBlank()
        val convId = _activeConversationId.value ?: UUID.randomUUID().toString()

        val activeSnap = generationController.snapshot.value
        if (activeSnap.isGenerating) {
            if (activeSnap.conversationId == convId) {
                app.performanceDiagnostics.recordDuplicateBlocked("double_tap_send")
                return
            } else {
                // User switched chats and sent a new message elsewhere: cancel the stale background turn cleanly.
                stopGeneration()
            }
        }

        val effectivePrompt = when {
            trimmed.isNotBlank() -> trimmed
            attachments.any { it.isImage } && attachments.none { !it.isImage } ->
                "What is in this image?"
            else -> "Analyze the attached file(s)."
        }

        val sendKey = "$convId|${effectivePrompt.trim()}|${attachments.joinToString(",") { it.id }}"
        val nowUptime = android.os.SystemClock.uptimeMillis()
        val isDuplicateBurst = synchronized(sendGuardLock) {
            val recentMatch = (nowUptime - lastAcceptedSendUptimeMs) in 0L..450L && lastAcceptedSendKey == sendKey
            if (!recentMatch) {
                lastAcceptedSendUptimeMs = nowUptime
                lastAcceptedSendKey = sendKey
            }
            recentMatch
        }
        if (isDuplicateBurst) {
            app.performanceDiagnostics.recordDuplicateBlocked("rapid_duplicate_send")
            return
        }

        val session = generationController.startSession(
            conversationId = convId,
            initialStatus = "Sending..."
        ) ?: return

        _pendingAttachments.value = emptyList()
        if (isNewConv) {
            selectConversation(convId)
        }

        val job = app.applicationScope.launch {
            try {
                if (!isSessionActive() || !session.isCurrent()) {
                    session.tryCommitCancelled()
                    return@launch
                }

                val now = System.currentTimeMillis()
                val activeLabel = "Standard"
                val existingConv = if (isNewConv) {
                    null
                } else {
                    db.conversationDao().getConversationsOnce(currentUserId).firstOrNull { it.id == convId }
                }

                val convTitle = if (isNewConv || existingConv == null) {
                    val understood = inputEngine.analyze(
                        input = effectivePrompt,
                        hasAttachedOrSavedDocs = attachments.any { !it.isImage },
                        hasAttachedImages = attachments.any { it.isImage }
                    )
                    inputEngine.generateSmartTitle(effectivePrompt, understood.intent)
                } else {
                    existingConv.title
                }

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
                    updatedAtMillis = now,
                    syncPending = true
                )

                val dbSaved = runCatching {
                    db.messageDao().upsert(userMsg)
                    val msgCount = db.messageDao().getMessagesOnce(currentUserId, convId).count { !it.errorFlag }.toLong()
                    val convEntity = LocalConversationEntity(
                        id = convId,
                        userId = currentUserId,
                        title = convTitle,
                        archived = false,
                        pinned = existingConv?.pinned ?: false,
                        lastMessagePreview = effectivePrompt.take(160),
                        messageCount = msgCount.coerceAtLeast(1L),
                        modelUsed = activeLabel,
                        createdAtMillis = existingConv?.createdAtMillis ?: now,
                        updatedAtMillis = now,
                        syncPending = true
                    )
                    db.conversationDao().upsert(convEntity)
                    convEntity
                }

                val convEntity = dbSaved.getOrElse { err ->
                    recordError("database", "Could not save message locally", err.localizedMessage ?: "")
                    _errorBanner.value = "Unable to save your message locally. Please free storage space and try again."
                    session.tryCommitFailed()
                    return@launch
                }

                // Sync user message to Firestore concurrently so AI TTFT never stalls behind remote database I/O,
                // while serializing writes per conversation so assistant reply updates never race initial creation.
                if (isOnline.value) {
                    app.applicationScope.launch {
                        conversationSyncMutex(convId).withLock {
                            syncUserTurnToFirestore(
                                convId = convId,
                                convEntity = convEntity,
                                userMsg = userMsg,
                                isNewConv = isNewConv
                            )
                        }
                    }
                }

                executeAssistantGeneration(
                    session = session,
                    convId = convId,
                    prompt = effectivePrompt,
                    attachments = attachments,
                    forceOnlineRetry = false
                )
            } catch (e: CancellationException) {
                session.tryCommitCancelled()
                throw e
            } catch (e: Exception) {
                recordError("generation", "Failed to start message send", e.localizedMessage ?: "")
                session.tryCommitFailed()
            } finally {
                if (session.isCurrent()) {
                    session.tryCommitFailed()
                }
            }
        }
        session.attachJob(job)
    }

    private suspend fun syncUserTurnToFirestore(
        convId: String,
        convEntity: LocalConversationEntity,
        userMsg: LocalMessageEntity,
        isNewConv: Boolean
    ) {
        if (!isSessionActive()) return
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
        if (convRes.isSuccess) {
            db.conversationDao().markSynced(currentUserId, convId, convEntity.updatedAtMillis)
        } else {
            handleWriteResult(convRes, "conversations", "Failed to save conversation")
        }

        val msgRes = firestore.upsertMessage(
            userId = currentUserId,
            conversationId = convId,
            messageId = userMsg.id,
            role = "user",
            content = userMsg.content,
            engineMode = "user_input",
            citationsJson = "[]",
            attachmentsJson = userMsg.attachmentsJson,
            agentRunId = "",
            errorFlag = false,
            isNew = true
        )
        if (msgRes.isSuccess) {
            db.messageDao().markSynced(currentUserId, userMsg.id, userMsg.updatedAtMillis)
        } else {
            handleWriteResult(msgRes, "messages", "Failed to save message")
        }
    }

    private fun submitEditedMessage(original: LocalMessageEntity, newContent: String) {
        if (newContent.isBlank()) return
        val session = generationController.startSession(
            conversationId = original.conversationId,
            initialStatus = "Updating message..."
        ) ?: return

        val job = app.applicationScope.launch {
            try {
                if (!isSessionActive() || !session.isCurrent()) {
                    session.tryCommitCancelled()
                    return@launch
                }
                val now = System.currentTimeMillis()
                val updated = original.copy(
                    content = newContent,
                    updatedAtMillis = now,
                    syncPending = true
                )
                runCatching { db.messageDao().upsert(updated) }
                    .onFailure {
                        _errorBanner.value = "Could not update message locally."
                        session.tryCommitFailed()
                        return@launch
                    }

                val allMsgs = db.messageDao().getMessagesOnce(currentUserId, original.conversationId)
                val idx = allMsgs.indexOfFirst { it.id == original.id }
                val trailingIds = if (idx >= 0 && idx + 1 < allMsgs.size) {
                    allMsgs.drop(idx + 1).map { it.id }
                } else emptyList()
                for (trailingId in trailingIds) {
                    db.messageDao().deleteById(currentUserId, trailingId)
                }

                if (isOnline.value) {
                    app.applicationScope.launch {
                        if (!isSessionActive()) return@launch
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
                        if (editRes.isSuccess) {
                            db.messageDao().markSynced(currentUserId, original.id, now)
                        } else {
                            handleWriteResult(editRes, "messages", "Failed to update message")
                        }
                        for (trailingId in trailingIds) {
                            handleWriteResult(
                                firestore.deleteMessage(currentUserId, original.conversationId, trailingId),
                                "messages",
                                "Failed to remove outdated reply"
                            )
                        }
                    }
                }

                val origAttachments = parseAttachments(original.attachmentsJson)
                executeAssistantGeneration(
                    session = session,
                    convId = original.conversationId,
                    prompt = newContent,
                    attachments = origAttachments,
                    forceOnlineRetry = false
                )
            } catch (e: CancellationException) {
                session.tryCommitCancelled()
                throw e
            } catch (e: Exception) {
                recordError("generation", "Failed to regenerate edited message", e.localizedMessage ?: "")
                session.tryCommitFailed()
            } finally {
                if (session.isCurrent()) {
                    session.tryCommitFailed()
                }
            }
        }
        session.attachJob(job)
    }

    fun regenerateLastResponse() {
        val convId = _activeConversationId.value ?: return
        val session = generationController.startSession(
            conversationId = convId,
            initialStatus = "Preparing..."
        ) ?: return

        val job = app.applicationScope.launch {
            try {
                if (!isSessionActive() || !session.isCurrent()) {
                    session.tryCommitCancelled()
                    return@launch
                }
                val msgs = db.messageDao().getMessagesOnce(currentUserId, convId)
                val lastUser = msgs.lastOrNull { it.role == "user" }
                if (lastUser == null) {
                    session.tryCommitCancelled()
                    return@launch
                }
                val lastMsg = msgs.lastOrNull()
                if (lastMsg != null && lastMsg.role == "assistant") {
                    db.messageDao().deleteById(currentUserId, lastMsg.id)
                    if (isOnline.value) {
                        app.applicationScope.launch {
                            handleWriteResult(
                                firestore.deleteMessage(currentUserId, convId, lastMsg.id),
                                "messages",
                                "Failed to delete previous reply"
                            )
                        }
                    }
                }
                val lastAttachments = parseAttachments(lastUser.attachmentsJson)
                executeAssistantGeneration(
                    session = session,
                    convId = convId,
                    prompt = lastUser.content,
                    attachments = lastAttachments,
                    forceOnlineRetry = true
                )
            } catch (e: CancellationException) {
                session.tryCommitCancelled()
                throw e
            } catch (e: Exception) {
                recordError("generation", "Failed to regenerate reply", e.localizedMessage ?: "")
                session.tryCommitFailed()
            } finally {
                if (session.isCurrent()) {
                    session.tryCommitFailed()
                }
            }
        }
        session.attachJob(job)
    }

    fun retryFailedMessage(failedAssistantMsg: LocalMessageEntity) {
        val convId = failedAssistantMsg.conversationId
        val session = generationController.startSession(
            conversationId = convId,
            initialStatus = "Reconnecting..."
        ) ?: return

        val job = app.applicationScope.launch {
            try {
                if (!isSessionActive() || !session.isCurrent()) {
                    session.tryCommitCancelled()
                    return@launch
                }
                val connectedNow = app.networkMonitor.refreshConnectivity()
                if (connectedNow) {
                    verifyAndRefreshDeviceSession(forceRefresh = true)
                }
                db.messageDao().deleteById(currentUserId, failedAssistantMsg.id)
                if (connectedNow) {
                    app.applicationScope.launch {
                        handleWriteResult(
                            firestore.deleteMessage(currentUserId, convId, failedAssistantMsg.id),
                            "messages",
                            "Failed to remove error message"
                        )
                    }
                }
                val msgs = db.messageDao().getMessagesOnce(currentUserId, convId)
                val lastUser = msgs.lastOrNull { it.role == "user" }
                if (lastUser == null) {
                    session.tryCommitCancelled()
                    return@launch
                }
                val lastAttachments = parseAttachments(lastUser.attachmentsJson)
                executeAssistantGeneration(
                    session = session,
                    convId = convId,
                    prompt = lastUser.content,
                    attachments = lastAttachments,
                    forceOnlineRetry = true
                )
            } catch (e: CancellationException) {
                session.tryCommitCancelled()
                throw e
            } catch (e: Exception) {
                recordError("generation", "Retry failed", e.localizedMessage ?: "")
                session.tryCommitFailed()
            } finally {
                if (session.isCurrent()) {
                    session.tryCommitFailed()
                }
            }
        }
        session.attachJob(job)
    }

    private fun parseAttachments(json: String): List<AttachmentInfo> =
        runCatching { JasperJson.codec.decodeFromString<List<AttachmentInfo>>(json) }
            .getOrDefault(emptyList())

    private suspend fun executeAssistantGeneration(
        session: GenerationSessionHandle,
        convId: String,
        prompt: String,
        attachments: List<AttachmentInfo>,
        forceOnlineRetry: Boolean = false
    ) {
        val requestStartMillis = System.currentTimeMillis()
        generationController.markGenerating(session.requestId, "Preparing context...")

        try {
            val onlineNow = app.networkMonitor.refreshConnectivity()
            val history = db.messageDao().getMessagesOnce(currentUserId, convId)
            val mems = db.memoryDao().getMemoriesOnce(currentUserId)
            val allDocs = db.savedDocumentDao().getDocumentsOnce(currentUserId)

            val currentDocIds = attachments.mapNotNull { it.savedDocumentId.takeIf(String::isNotBlank) }.toSet()
            val convDocIds = history
                .flatMap { parseAttachments(it.attachmentsJson) }
                .mapNotNull { it.savedDocumentId.takeIf(String::isNotBlank) }
                .toSet()
            val lowerPrompt = prompt.lowercase()
            val mentionsDocs = lowerPrompt.contains("document") || lowerPrompt.contains("file") ||
                lowerPrompt.contains("pdf") || lowerPrompt.contains("uploaded") ||
                lowerPrompt.contains("summarize") || lowerPrompt.contains("csv") ||
                lowerPrompt.contains("excel") || lowerPrompt.contains("xlsx") ||
                lowerPrompt.contains("docx") || lowerPrompt.contains("sheet") ||
                lowerPrompt.contains("table") || lowerPrompt.contains("spreadsheet") ||
                lowerPrompt.contains("json") || lowerPrompt.contains("report") ||
                lowerPrompt.contains("attached")
            val relevantDocs = when {
                currentDocIds.isNotEmpty() -> allDocs.filter { it.id in currentDocIds }
                convDocIds.isNotEmpty() && attachments.none { it.isImage } -> allDocs.filter { it.id in convDocIds }
                attachments.any { it.isImage } -> emptyList()
                mentionsDocs -> allDocs.take(2)
                else -> emptyList()
            }

            // Skip querying cross-conversation previews unless user input references earlier discussions
            val quickIntent = inputEngine.analyze(
                input = prompt,
                hasAttachedOrSavedDocs = relevantDocs.isNotEmpty(),
                hasAttachedImages = attachments.any { it.isImage }
            )
            if (quickIntent.intent == TaskIntent.IMAGE_GENERATION) {
                executeCloudflareImageGeneration(
                    session = session,
                    convId = convId,
                    rawPrompt = prompt,
                    requestStartMillis = requestStartMillis
                )
                return
            }

            val orderedOffline = modelManager.getReadySharedModelsOrdered(
                preferredModelId = settings.value.activeModelId
            )
            val effectiveServerConfig = prefsStore.getEffectiveServerConfigOnce(currentUserId)
            if (onlineNow) {
                prewarmJob?.cancel()
                prewarmJob = null
            }

            if (quickIntent.intent == TaskIntent.FILE_CREATE_OR_EDIT) {
                val candidateDocs = (relevantDocs + allDocs).distinctBy { it.id }
                executeFileCreateOrEdit(
                    session = session,
                    convId = convId,
                    userPrompt = prompt,
                    candidateDocs = candidateDocs,
                    history = history,
                    memories = mems,
                    effectiveServerConfig = effectiveServerConfig,
                    orderedOffline = orderedOffline,
                    onlineNow = onlineNow,
                    requestStartMillis = requestStartMillis
                )
                return
            }

            val priorDiscussionContext = if (quickIntent.referencesEarlierConversation) {
                db.conversationDao().getConversationsOnce(currentUserId)
                    .filter { it.id != convId && !it.archived && it.lastMessagePreview.isNotBlank() }
                    .take(4)
                    .joinToString("\n") { conv -> "- ${conv.title}: ${conv.lastMessagePreview}" }
            } else ""

            var finalAnswer = ""
            var latestChunkText = ""
            var finalEngine = "Standard"
            var finalCitations = emptyList<Citation>()
            var memoryProposal: String? = null
            var streamError: String? = null
            val terminalObserved = AtomicBoolean(false)

            brain.processMessageStream(
                userId = currentUserId,
                userInput = prompt,
                conversationHistory = history,
                memories = mems,
                attachedDocs = relevantDocs,
                activeModel = orderedOffline.firstOrNull(),
                settings = settings.value,
                isOnline = onlineNow,
                attachments = attachments,
                serverConfig = effectiveServerConfig,
                priorDiscussionContext = priorDiscussionContext,
                forceOnlineRetry = forceOnlineRetry,
                fallbackOfflineModels = orderedOffline.drop(1)
            ).collect { event ->
                if (!session.isCurrent()) {
                    return@collect
                }
                when (event) {
                    is BrainStreamEvent.Status -> {
                        if (!terminalObserved.get()) {
                            session.onStatus(event.text)
                        }
                    }
                    is BrainStreamEvent.TokenChunk -> {
                        if (terminalObserved.get()) {
                            app.performanceDiagnostics.recordPostCompletionChunkBlocked("vm_after_terminal")
                        } else {
                            latestChunkText = event.fullTextSoFar
                            finalEngine = event.engineMode
                            session.onTokenChunk(event.fullTextSoFar, event.engineMode)
                        }
                    }
                    is BrainStreamEvent.Completed -> {
                        if (terminalObserved.compareAndSet(false, true)) {
                            finalAnswer = event.finalText
                            finalEngine = event.engineMode
                            finalCitations = event.citations
                            memoryProposal = event.memoryProposal
                        } else {
                            app.performanceDiagnostics.recordDuplicateBlocked("vm_duplicate_completed")
                        }
                    }
                    is BrainStreamEvent.Failed -> {
                        if (terminalObserved.compareAndSet(false, true)) {
                            streamError = event.errorMessage
                        } else {
                            app.performanceDiagnostics.recordDuplicateBlocked("vm_duplicate_failed")
                        }
                    }
                }
            }

            if (!isSessionActive() || !session.isCurrent()) {
                session.tryCommitCancelled()
                return
            }

            val errMsg = streamError
            if (errMsg != null) {
                val timedOut = errMsg.contains("timed out", ignoreCase = true)
                if (session.tryCommitFailed(timedOut = timedOut)) {
                    withContext(NonCancellable) {
                        saveAssistantMessage(
                            convId = convId,
                            content = errMsg,
                            engineMode = "Error",
                            citations = emptyList(),
                            errorFlag = true
                        )
                    }
                }
            } else {
                val answerToSave = finalAnswer.ifBlank { latestChunkText.trim() }
                if (answerToSave.isNotBlank()) {
                    if (session.tryCommitCompleted()) {
                        val savedMsgId = withContext(NonCancellable) {
                            saveAssistantMessage(
                                convId = convId,
                                content = answerToSave,
                                engineMode = finalEngine,
                                citations = finalCitations,
                                errorFlag = false
                            )
                        }
                        if (isSessionActive() && savedMsgId.isNotBlank()) {
                            maybeSendResponseReadyNotification(
                                convId = convId,
                                previewText = answerToSave,
                                destination = JasperNotificationHelper.DESTINATION_CHAT,
                                uniqueKey = "chat_$savedMsgId",
                                requestStartMillis = requestStartMillis
                            )
                            val proposal = memoryProposal
                            if (!proposal.isNullOrBlank() && settings.value.memoryEnabled) {
                                addMemory(MemoryType.PREFERENCE, proposal, convId)
                                _uiNotice.value = "Saved to your Memory"
                            }
                            if (settings.value.memoryEnabled) {
                                maybeUpdateLongTermConversationSummary(convId)
                            }
                        }
                    }
                } else if (session.tryCommitFailed()) {
                    withContext(NonCancellable) {
                        saveAssistantMessage(
                            convId = convId,
                            content = "Your response could not be generated cleanly. Your message is still saved—tap Retry.",
                            engineMode = "Error",
                            citations = emptyList(),
                            errorFlag = true
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            val snap = generationController.snapshot.value
            val partial = if (snap.requestId == session.requestId) snap.streamingText.trim() else ""
            session.tryCommitCancelled()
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
            if (isSessionActive() && session.tryCommitFailed()) {
                withContext(NonCancellable) {
                    saveAssistantMessage(
                        convId = convId,
                        content = CloudAiEngine.sanitizeServiceError(e),
                        engineMode = "Error",
                        citations = emptyList(),
                        errorFlag = true
                    )
                }
            }
        } finally {
            _generatingImageConversationId.value = null
            refreshAiDiagnostics()
        }
    }

    private suspend fun executeCloudflareImageGeneration(
        session: GenerationSessionHandle,
        convId: String,
        rawPrompt: String,
        requestStartMillis: Long
    ) {
        _generatingImageConversationId.value = convId
        generationController.markGenerating(session.requestId, "Generating image...")
        try {
            val onlineNow = app.networkMonitor.refreshConnectivity()
            if (!onlineNow) {
                if (session.tryCommitFailed()) {
                    withContext(NonCancellable) {
                        saveAssistantMessage(
                            convId = convId,
                            content = "Image generation requires an internet connection. Failed requests do not count toward your daily 7-image limit.",
                            engineMode = "Error",
                            citations = emptyList(),
                            errorFlag = true
                        )
                    }
                }
                return
            }

            val gatewayUrl = prefsStore.getEffectiveImageGatewayUrlOnce(currentUserId)
            val cleanPrompt = inputEngine.extractImageGenerationPrompt(rawPrompt)
            val result = app.cloudflareImageClient.generateImage(
                userId = currentUserId,
                gatewayBaseUrl = gatewayUrl,
                prompt = cleanPrompt
            )

            if (!isSessionActive() || !session.isCurrent()) {
                if (result is ImageGenerationResult.Success) {
                    runCatching { result.localFile.delete() }
                }
                session.tryCommitCancelled()
                return
            }

            when (result) {
                is ImageGenerationResult.Success -> {
                    _imageQuotaStatus.value = result.quota
                    val att = AttachmentInfo(
                        id = UUID.randomUUID().toString(),
                        name = result.fileName,
                        mimeType = result.mimeType,
                        sizeBytes = result.localFile.length(),
                        localUri = result.fileUriString,
                        isImage = true,
                        extractedPreview = cleanPrompt.take(180)
                    )
                    val remainingLine = "Generated image (${result.quota.remaining} of ${result.quota.dailyLimit} remaining today)."
                    if (session.tryCommitCompleted()) {
                        val savedMsgId = withContext(NonCancellable) {
                            saveAssistantMessage(
                                convId = convId,
                                content = remainingLine,
                                engineMode = "Image AI",
                                citations = emptyList(),
                                errorFlag = false,
                                attachments = listOf(att)
                            )
                        }
                        if (isSessionActive() && savedMsgId.isNotBlank()) {
                            maybeSendResponseReadyNotification(
                                convId = convId,
                                previewText = cleanPrompt.ifBlank { "Your generated image is ready." },
                                destination = JasperNotificationHelper.DESTINATION_CHAT,
                                uniqueKey = "img_$savedMsgId",
                                requestStartMillis = requestStartMillis,
                                titleOverride = "Jasper — Your image is ready."
                            )
                        }
                    }
                }

                is ImageGenerationResult.QuotaExhausted -> {
                    _imageQuotaStatus.value = result.quota
                    if (session.tryCommitCompleted()) {
                        withContext(NonCancellable) {
                            saveAssistantMessage(
                                convId = convId,
                                content = result.userMessage,
                                engineMode = "Quota",
                                citations = emptyList(),
                                errorFlag = false
                            )
                        }
                    }
                }

                is ImageGenerationResult.Failure -> {
                    if (session.tryCommitFailed()) {
                        withContext(NonCancellable) {
                            saveAssistantMessage(
                                convId = convId,
                                content = result.errorMessage,
                                engineMode = "Error",
                                citations = emptyList(),
                                errorFlag = result.retryable
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            session.tryCommitCancelled()
            throw e
        } catch (e: Exception) {
            recordError("image_generation", "Image generation failed", e.localizedMessage ?: "")
            if (isSessionActive() && session.tryCommitFailed()) {
                withContext(NonCancellable) {
                    saveAssistantMessage(
                        convId = convId,
                        content = "Image generation could not be completed. Failed requests do not count toward your daily 7-image limit.",
                        engineMode = "Error",
                        citations = emptyList(),
                        errorFlag = true
                    )
                }
            }
        } finally {
            if (_generatingImageConversationId.value == convId) {
                _generatingImageConversationId.value = null
            }
        }
    }

    private suspend fun executeFileCreateOrEdit(
        session: GenerationSessionHandle,
        convId: String,
        userPrompt: String,
        candidateDocs: List<SavedDocumentEntity>,
        history: List<LocalMessageEntity>,
        memories: List<LocalMemoryEntity>,
        effectiveServerConfig: ServerEndpointConfig,
        orderedOffline: List<DownloadedModelEntity>,
        onlineNow: Boolean,
        requestStartMillis: Long
    ) {
        val spec = app.documentGenerator.parseFileTaskSpec(userPrompt, candidateDocs)
        session.onStatus("Drafting ${spec.targetFileName}...")

        val formatGuide = when (spec.format) {
            com.example.files.DocumentGenerator.OutputFormat.CSV ->
                "Output valid CSV rows only (first line header, comma-separated, properly quoted if needed)."
            com.example.files.DocumentGenerator.OutputFormat.XLSX ->
                "Output clean tabular CSV rows (first line column headers, followed by data rows) that will be compiled into an Excel (.xlsx) workbook."
            com.example.files.DocumentGenerator.OutputFormat.JSON ->
                "Output valid, well-structured JSON only (no trailing prose)."
            com.example.files.DocumentGenerator.OutputFormat.PPTX ->
                "Output slide sections starting each slide with `# Slide Title` followed by concise bullet points."
            com.example.files.DocumentGenerator.OutputFormat.MARKDOWN ->
                "Output clean, structured Markdown starting with a `#` title."
            else ->
                "Output clean, well-structured document text with clear section headings."
        }

        val authoringPrompt = buildString {
            appendLine("Task: ${if (spec.isEdit) "Edit and update the attached/selected document" else "Create content for"} '${spec.targetFileName}' (${spec.format.displayLabel}).")
            appendLine(formatGuide)
            appendLine("Return ONLY the complete raw file body ready to save directly into '${spec.targetFileName}'. Do not add greetings, explanations, or sign-offs.")
            if (spec.isEdit && spec.sourceDocument != null) {
                appendLine()
                appendLine("[Existing file '${spec.sourceDocument.name}' content:]")
                appendLine(spec.sourceDocument.extractedText.take(9000))
            }
            appendLine()
            append("User instructions: $userPrompt")
        }

        var draftText = ""
        var draftError: String? = null
        var draftEngine = "Standard"
        val attachedForPrompt = listOfNotNull(spec.sourceDocument)

        brain.processMessageStream(
            userId = currentUserId,
            userInput = authoringPrompt,
            conversationHistory = history,
            memories = memories,
            attachedDocs = attachedForPrompt,
            activeModel = orderedOffline.firstOrNull(),
            settings = settings.value,
            isOnline = onlineNow,
            attachments = emptyList(),
            serverConfig = effectiveServerConfig,
            priorDiscussionContext = "",
            forceOnlineRetry = false,
            fallbackOfflineModels = orderedOffline.drop(1)
        ).collect { event ->
            if (!session.isCurrent()) return@collect
            when (event) {
                is BrainStreamEvent.TokenChunk -> {
                    draftText = event.fullTextSoFar
                    draftEngine = event.engineMode
                }
                is BrainStreamEvent.Completed -> {
                    draftText = event.finalText
                    draftEngine = event.engineMode
                }
                is BrainStreamEvent.Failed -> {
                    draftError = event.errorMessage
                }
                is BrainStreamEvent.Status -> {
                    session.onStatus("Drafting ${spec.targetFileName}...")
                }
            }
        }

        if (!isSessionActive() || !session.isCurrent()) {
            session.tryCommitCancelled()
            return
        }

        val resolvedDraft = draftText.trim()
        if (resolvedDraft.isBlank()) {
            val errMsg = draftError ?: "Unable to draft content for ${spec.targetFileName}. Please try again."
            if (session.tryCommitFailed()) {
                withContext(NonCancellable) {
                    saveAssistantMessage(
                        convId = convId,
                        content = errMsg,
                        engineMode = "Error",
                        citations = emptyList(),
                        errorFlag = true
                    )
                }
            }
            return
        }

        session.onStatus("Writing ${spec.format.displayLabel}...")
        val generated = app.documentGenerator.createOrEditFile(
            userId = currentUserId,
            spec = spec,
            generatedBody = resolvedDraft
        )

        generated.fold(
            onSuccess = { res ->
                val savedDoc = res.savedDocument
                withContext(NonCancellable) {
                    db.savedDocumentDao().upsert(savedDoc)
                    if (onlineNow) {
                        firestore.upsertFile(
                            userId = currentUserId,
                            fileId = savedDoc.id,
                            name = savedDoc.name,
                            mimeType = savedDoc.mimeType,
                            sizeBytes = savedDoc.sizeBytes,
                            extractedPreview = savedDoc.extractedText.take(600),
                            extractedText = savedDoc.extractedText,
                            wordCount = savedDoc.wordCount,
                            pageCount = savedDoc.pageCount,
                            isNew = true
                        )
                    }
                }
                val actionVerb = if (spec.isEdit) "updated your document and saved a non-destructive copy as" else "created"
                val sizeLabel = com.example.files.DocumentProcessor.formatFileSize(res.file.length())
                val replyText = "I $actionVerb **${res.file.name}** ($sizeLabel). Tap Preview, Save As, or Share below."
                if (session.tryCommitCompleted()) {
                    val savedMsgId = withContext(NonCancellable) {
                        saveAssistantMessage(
                            convId = convId,
                            content = replyText,
                            engineMode = draftEngine,
                            citations = emptyList(),
                            errorFlag = false,
                            attachments = listOf(res.attachment)
                        )
                    }
                    if (isSessionActive() && savedMsgId.isNotBlank()) {
                        maybeSendResponseReadyNotification(
                            convId = convId,
                            previewText = "${res.file.name} is ready",
                            destination = JasperNotificationHelper.DESTINATION_CHAT,
                            uniqueKey = "doc_$savedMsgId",
                            requestStartMillis = requestStartMillis
                        )
                    }
                }
            },
            onFailure = { err ->
                if (session.tryCommitFailed()) {
                    withContext(NonCancellable) {
                        saveAssistantMessage(
                            convId = convId,
                            content = "I could not write ${spec.targetFileName}: ${err.localizedMessage ?: "Storage error."}",
                            engineMode = "Error",
                            citations = emptyList(),
                            errorFlag = true
                        )
                    }
                }
            }
        )
    }

    private suspend fun maybeUpdateLongTermConversationSummary(convId: String) {
        val conv = db.conversationDao().getConversationsOnce(currentUserId).firstOrNull { it.id == convId } ?: return
        val msgs = db.messageDao().getMessagesOnce(currentUserId, convId)
            .filter { !it.errorFlag && it.engineMode != "Error" && it.content.isNotBlank() }
        // Summarize/refresh at 4, 8, 12... substantive turns so long-term summary stays fresh
        if (msgs.size < 4 || msgs.size % 4 != 0) return

        val recentUserPrompts = msgs.filter { it.role == "user" }
            .takeLast(3)
            .map { it.content.replace(Regex("\\s+"), " ").trim().take(120) }
        val lastReplySnippet = msgs.lastOrNull { it.role == "assistant" }
            ?.content?.replace(Regex("[#*`_\\s]+"), " ")?.trim()?.take(180).orEmpty()

        val summaryText = buildString {
            append("Topic '${conv.title}': ")
            append(recentUserPrompts.joinToString("; "))
            if (lastReplySnippet.isNotBlank()) {
                append(" — Latest outcome: $lastReplySnippet")
            }
        }.take(600)

        val existing = db.memoryDao().getMemoriesOnce(currentUserId).firstOrNull {
            it.sourceConversationId == convId && it.type == MemoryType.SUMMARY.wireValue
        }
        val now = System.currentTimeMillis()
        val keywords = inputEngine.extractKeywords(summaryText).joinToString(",")
        if (existing != null) {
            val updated = existing.copy(content = summaryText, keywords = keywords, updatedAtMillis = now)
            db.memoryDao().upsert(updated)
            firestore.upsertMemory(
                userId = currentUserId,
                memoryId = existing.id,
                type = MemoryType.SUMMARY,
                content = summaryText,
                keywords = keywords,
                sourceConversationId = convId,
                approvedByUser = true,
                isNew = false
            )
        } else {
            val id = UUID.randomUUID().toString()
            val created = LocalMemoryEntity(
                id = id,
                userId = currentUserId,
                type = MemoryType.SUMMARY.wireValue,
                content = summaryText,
                keywords = keywords,
                sourceConversationId = convId,
                approvedByUser = true,
                createdAtMillis = now,
                updatedAtMillis = now
            )
            db.memoryDao().upsert(created)
            firestore.upsertMemory(
                userId = currentUserId,
                memoryId = id,
                type = MemoryType.SUMMARY,
                content = summaryText,
                keywords = keywords,
                sourceConversationId = convId,
                approvedByUser = true,
                isNew = true
            )
        }
    }

    private suspend fun maybeSendResponseReadyNotification(
        convId: String,
        previewText: String,
        destination: String,
        uniqueKey: String,
        requestStartMillis: Long,
        titleOverride: String? = null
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

        val convTitle = db.conversationDao().getConversationsOnce(currentUserId)
            .firstOrNull { it.id == convId }?.title ?: "Jasper"
        JasperNotificationHelper.showResponseReadyNotification(
            context = app,
            userId = currentUserId,
            conversationId = convId,
            conversationTitle = convTitle,
            previewText = previewText,
            destination = destination,
            uniqueKey = uniqueKey,
            titleOverride = titleOverride
        )
    }

    private suspend fun saveAssistantMessage(
        convId: String,
        content: String,
        engineMode: String,
        citations: List<Citation>,
        errorFlag: Boolean,
        attachments: List<AttachmentInfo> = emptyList()
    ): String {
        if (!isSessionActive()) return ""
        val now = System.currentTimeMillis()
        val msgId = UUID.randomUUID().toString()
        val citationsJson = citations.toJsonString()
        val attachmentsJson = attachments.toJsonString()
        val entity = LocalMessageEntity(
            id = msgId,
            userId = currentUserId,
            conversationId = convId,
            role = "assistant",
            content = content,
            engineMode = engineMode,
            citationsJson = citationsJson,
            attachmentsJson = attachmentsJson,
            agentRunId = "",
            errorFlag = errorFlag,
            createdAtMillis = now,
            updatedAtMillis = now,
            syncPending = true
        )
        val localMsgWrite = runCatching { db.messageDao().upsert(entity) }
        if (localMsgWrite.isFailure) {
            val err = localMsgWrite.exceptionOrNull()
            recordError("database", "Failed to save assistant message locally", err?.localizedMessage ?: "")
            _errorBanner.value = "Unable to store assistant reply locally. Please check device storage."
            return ""
        }

        val conv = db.conversationDao().getConversationsOnce(currentUserId).firstOrNull { it.id == convId }
        var updatedConvForSync: LocalConversationEntity? = null
        if (conv != null) {
            val nonErrorCount = db.messageDao().getMessagesOnce(currentUserId, convId).count { !it.errorFlag }.toLong()
            val updatedPreview = if (errorFlag) {
                conv.lastMessagePreview
            } else {
                content.replace(ASSISTANT_PREVIEW_MARKUP_REGEX, "").take(160)
            }
            val updatedConv = conv.copy(
                lastMessagePreview = updatedPreview,
                messageCount = nonErrorCount.coerceAtLeast(1L),
                modelUsed = if (errorFlag) conv.modelUsed else engineMode,
                updatedAtMillis = now,
                syncPending = true
            )
            db.conversationDao().upsert(updatedConv)
            updatedConvForSync = updatedConv
        }

        if (isOnline.value) {
            app.applicationScope.launch {
                conversationSyncMutex(convId).withLock {
                    if (!isSessionActive()) return@launch
                    updatedConvForSync?.let { convToSync ->
                        val convSync = firestore.createOrUpdateConversation(
                            userId = currentUserId,
                            conversationId = convId,
                            title = convToSync.title,
                            archived = convToSync.archived,
                            pinned = convToSync.pinned,
                            lastMessagePreview = convToSync.lastMessagePreview,
                            messageCount = convToSync.messageCount,
                            modelUsed = convToSync.modelUsed,
                            isNew = false
                        )
                        if (convSync.isSuccess) {
                            db.conversationDao().markSynced(currentUserId, convId, convToSync.updatedAtMillis)
                        } else {
                            handleWriteResult(convSync, "conversations", "Failed to update conversation")
                        }
                    }
                    val msgSync = firestore.upsertMessage(
                        userId = currentUserId,
                        conversationId = convId,
                        messageId = msgId,
                        role = "assistant",
                        content = content,
                        engineMode = engineMode,
                        citationsJson = citationsJson,
                        attachmentsJson = attachmentsJson,
                        agentRunId = "",
                        errorFlag = errorFlag,
                        isNew = true
                    )
                    if (msgSync.isSuccess) {
                        db.messageDao().markSynced(currentUserId, msgId, entity.updatedAtMillis)
                    } else {
                        handleWriteResult(msgSync, "messages", "Failed to save assistant reply")
                    }
                }
            }
        }
        return msgId
    }

    fun stopGeneration() {
        prewarmJob?.cancel()
        prewarmJob = null
        localLlmEngine.cancelGeneration()
        generationController.cancelActive("user_stop")
    }

    companion object {
        private val ASSISTANT_PREVIEW_MARKUP_REGEX = Regex("[#*_`]")
    }

    // --- CONVERSATION MANAGEMENT ---

    fun renameConversation(conv: LocalConversationEntity, newTitle: String) {
        val clean = newTitle.trim().take(160)
        if (clean.isBlank()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = conv.copy(title = clean, updatedAtMillis = now, syncPending = true)
            db.conversationDao().upsert(updated)
            if (isOnline.value) {
                val res = firestore.createOrUpdateConversation(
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
                if (res.isSuccess) {
                    db.conversationDao().markSynced(currentUserId, conv.id, now)
                }
            }
        }
    }

    fun togglePinConversation(conv: LocalConversationEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = conv.copy(pinned = !conv.pinned, updatedAtMillis = now, syncPending = true)
            db.conversationDao().upsert(updated)
            if (isOnline.value) {
                val res = firestore.createOrUpdateConversation(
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
                if (res.isSuccess) {
                    db.conversationDao().markSynced(currentUserId, conv.id, now)
                }
            }
        }
    }

    fun toggleArchiveConversation(conv: LocalConversationEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = conv.copy(archived = !conv.archived, updatedAtMillis = now, syncPending = true)
            db.conversationDao().upsert(updated)
            if (updated.archived && _activeConversationId.value == conv.id) {
                _activeConversationId.value = null
            }
            if (isOnline.value) {
                val res = firestore.createOrUpdateConversation(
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
                if (res.isSuccess) {
                    db.conversationDao().markSynced(currentUserId, conv.id, now)
                }
            }
            _uiNotice.value = if (updated.archived) "Archived '${conv.title}'" else "Restored '${conv.title}'"
        }
    }

    fun deleteConversation(convId: String) {
        viewModelScope.launch {
            val msgs = db.messageDao().getMessagesOnce(currentUserId, convId)
            msgs.forEach { msg ->
                parseAttachments(msg.attachmentsJson)
                    .filter { it.isImage || it.localUri.startsWith("file:") }
                    .forEach { att ->
                        docProcessor.deleteAttachmentFile(att.localUri)
                    }
            }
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
            docProcessor.clearUserAttachmentCache(currentUserId)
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
                val speaker = if (m.role == "user") "You" else "Jasper"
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
        val clean = content.trim().replace(Regex("\\s+"), " ").take(2000)
        if (clean.isBlank()) return
        if (!settings.value.memoryEnabled) {
            _uiNotice.value = "Memory is currently disabled in Settings."
            return
        }
        viewModelScope.launch {
            val normalizedNew = clean.lowercase()
            val newTokens = inputEngine.extractKeywords(clean).toSet()
            val existingMemories = db.memoryDao().getMemoriesOnce(currentUserId)
            val existing = existingMemories.firstOrNull { mem ->
                val normalizedExisting = mem.content.trim().replace(Regex("\\s+"), " ").lowercase()
                if (normalizedExisting == normalizedNew) return@firstOrNull true
                if (normalizedExisting.length >= 16 &&
                    (normalizedNew.contains(normalizedExisting) || normalizedExisting.contains(normalizedNew))
                ) {
                    return@firstOrNull true
                }
                if (newTokens.size >= 2) {
                    val existingTokens = mem.keywords.split(",")
                        .map { it.trim().lowercase() }
                        .filter { it.isNotBlank() }
                        .toSet()
                        .ifEmpty { inputEngine.extractKeywords(normalizedExisting).toSet() }
                    if (existingTokens.isNotEmpty()) {
                        val unionSize = (newTokens + existingTokens).size
                        val overlap = newTokens.intersect(existingTokens).size
                        val jaccard = if (unionSize == 0) 0.0 else overlap.toDouble() / unionSize.toDouble()
                        if (jaccard >= 0.72) return@firstOrNull true
                    }
                }
                false
            }
            if (existing != null) {
                val now = System.currentTimeMillis()
                val keywords = newTokens.joinToString(",")
                val refreshed = existing.copy(
                    content = clean,
                    type = type.wireValue,
                    keywords = keywords,
                    updatedAtMillis = now
                )
                db.memoryDao().upsert(refreshed)
                firestore.upsertMemory(
                    userId = currentUserId,
                    memoryId = existing.id,
                    type = type,
                    content = clean,
                    keywords = keywords,
                    sourceConversationId = existing.sourceConversationId,
                    approvedByUser = true,
                    isNew = false
                )
                return@launch
            }

            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            val keywords = newTokens.joinToString(",")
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

    fun switchToMobileDataAndResumeDownload() {
        viewModelScope.launch {
            _deviceCapabilities.value = withContext(Dispatchers.IO) { DeviceCapabilityChecker.inspect(app) }
            modelManager.switchToMobileDataAndResume()
            _uiNotice.value = "Downloading offline assistant using mobile data..."
        }
    }

    fun setWifiOnlyDownload(enabled: Boolean) {
        viewModelScope.launch {
            modelManager.setWifiOnlyDownload(enabled)
        }
    }

    fun pauseQwen3Download() {
        viewModelScope.launch {
            modelManager.pauseQwen3Download()
            _uiNotice.value = "Offline model download paused"
        }
    }

    fun resumeOrRetryQwen3Download() {
        viewModelScope.launch {
            _deviceCapabilities.value = withContext(Dispatchers.IO) { DeviceCapabilityChecker.inspect(app) }
            modelManager.resumeOrRetryQwen3Download()
            _uiNotice.value = "Preparing offline AI..."
        }
    }

    fun verifyQwen3Model(modelId: String = "") {
        viewModelScope.launch {
            localLlmEngine.unloadModel()
            modelManager.verifyInstalledQwen3Model(modelId).fold(
                onSuccess = { verified ->
                    _uiNotice.value = "${verified.displayName} verified and ready"
                    if (!isOnline.value) {
                        scheduleSafeOfflinePrewarm()
                    }
                },
                onFailure = { e ->
                    _errorBanner.value = e.localizedMessage ?: "Model verification failed"
                }
            )
        }
    }

    fun dismissQwen3Banner() {
        viewModelScope.launch {
            modelManager.dismissDownloadBanner()
        }
    }

    fun cancelModelDownload() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        viewModelScope.launch {
            modelManager.cancelDownload()
            _uiNotice.value = "Offline model download cancelled"
        }
    }

    fun importLocalModel(uri: Uri) {
        viewModelScope.launch {
            localLlmEngine.unloadModel()
            modelManager.importLocalModelUri(currentUserId, uri).fold(
                onSuccess = {
                    _uiNotice.value = "Imported offline assistant"
                    _deviceCapabilities.value = withContext(Dispatchers.IO) { DeviceCapabilityChecker.inspect(app) }
                },
                onFailure = { e ->
                    _errorBanner.value = e.localizedMessage ?: "Failed to import model file"
                }
            )
        }
    }

    fun activateModel(modelId: String) {
        viewModelScope.launch {
            localLlmEngine.unloadModel()
            if (modelId.isBlank()) {
                if (settings.value.activeModelId.isNotBlank()) {
                    updateSettings(settings.value.copy(activeModelId = ""))
                }
                _uiNotice.value = "Using Standard online mode"
            } else {
                modelManager.selectOfflineModel(modelId)
                updateSettings(settings.value.copy(activeModelId = modelId))
                val name = modelManager.findCatalogSpec(modelId)?.displayName
                    ?: sharedOfflineModels.value.firstOrNull { it.modelId == modelId }?.displayName
                    ?: "Offline model"
                _uiNotice.value = "Active offline model: $name"
            }
        }
    }

    fun deleteDownloadedModel(entity: DownloadedModelEntity) {
        viewModelScope.launch {
            localLlmEngine.unloadModel()
            if (settings.value.activeModelId == entity.modelId) {
                updateSettings(settings.value.copy(activeModelId = ""))
            }
            modelManager.deleteModel(currentUserId, entity)
            _deviceCapabilities.value = withContext(Dispatchers.IO) { DeviceCapabilityChecker.inspect(app) }
            _uiNotice.value = "Removed offline assistant data"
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

    fun saveServerConfig(
        enabled: Boolean,
        baseUrl: String,
        modelName: String,
        replacementApiKey: String
    ) {
        viewModelScope.launch {
            val cleanUrl = ServerEndpointConfig.normalizeBaseUrl(baseUrl)
            val cleanModel = modelName.trim()
            val cleanReplacementKey = ServerEndpointConfig.sanitizeApiToken(replacementApiKey)

            if (enabled && !ServerEndpointConfig.isValidEndpointUrl(cleanUrl)) {
                _errorBanner.value = "Enter a valid HTTPS API endpoint URL before enabling custom API routing."
                return@launch
            }

            prefsStore.saveServerConfig(
                userId = currentUserId,
                config = ServerEndpointConfig(
                    enabled = enabled,
                    baseUrl = cleanUrl,
                    modelName = cleanModel,
                    apiToken = cleanReplacementKey
                )
            )
            brain.resetRoutingCooldown()
            _serverHealthResult.value = null
            _uiNotice.value = if (enabled) {
                "Online configuration updated"
            } else {
                "Standard online routing active"
            }
        }
    }

    fun testServerConnection(
        baseUrl: String,
        modelName: String,
        replacementApiKey: String
    ) {
        if (_isTestingServerConnection.value) return
        viewModelScope.launch {
            _isTestingServerConnection.value = true
            try {
                val existing = prefsStore.getEffectiveServerConfigOnce(currentUserId)
                val candidate = ServerEndpointConfig(
                    enabled = true,
                    baseUrl = ServerEndpointConfig.normalizeBaseUrl(baseUrl).ifBlank { existing.baseUrl },
                    modelName = modelName.trim().ifBlank { existing.modelName },
                    apiToken = ServerEndpointConfig.sanitizeApiToken(replacementApiKey)
                        .ifBlank { existing.apiToken }
                )
                val result = app.selfHostedAiClient.checkHealth(candidate)
                _serverHealthResult.value = result
                if (result.reachable) {
                    brain.resetRoutingCooldown()
                }
            } finally {
                _isTestingServerConnection.value = false
            }
        }
    }

    fun resetServerConfigToDefaults() {
        viewModelScope.launch {
            prefsStore.resetServerConfigToDefaults(currentUserId)
            brain.resetRoutingCooldown()
            _serverHealthResult.value = null
            _uiNotice.value = "Restored default routing"
        }
    }

    fun clearServerHealthResult() {
        _serverHealthResult.value = null
    }

    fun saveGeneratedImageToGallery(localUri: String) {
        if (localUri.isBlank()) return
        viewModelScope.launch {
            CloudflareImageClient.saveImageToGallery(app, localUri).fold(
                onSuccess = {
                    _uiNotice.value = "Saved image to Pictures/Jasper"
                },
                onFailure = { e ->
                    _errorBanner.value = e.localizedMessage ?: "Unable to save image to gallery."
                }
            )
        }
    }

    fun saveGeneratedFileToUri(attachment: AttachmentInfo, destUri: Uri) {
        if (attachment.localUri.isBlank()) return
        viewModelScope.launch {
            app.documentGenerator.copyDocumentToUri(attachment.localUri, destUri).fold(
                onSuccess = {
                    _uiNotice.value = "Saved '${attachment.name}'"
                },
                onFailure = { e ->
                    _errorBanner.value = e.localizedMessage ?: "Unable to save '${attachment.name}'."
                }
            )
        }
    }

    fun saveImageGatewayUrl(rawUrl: String) {
        viewModelScope.launch {
            val trimmed = rawUrl.trim()
            if (trimmed.isNotEmpty() && !ServerEndpointConfig.isValidEndpointUrl(ServerEndpointConfig.normalizeBaseUrl(trimmed))) {
                _errorBanner.value = "Enter a valid HTTPS backend URL for image generation."
                return@launch
            }
            prefsStore.saveImageGatewayUrl(currentUserId, trimmed)
            _uiNotice.value = if (trimmed.isEmpty()) "Image gateway reset to default" else "Image gateway URL saved"
            if (trimmed.isNotEmpty()) {
                refreshImageQuota()
            }
        }
    }

    fun refreshImageQuota() {
        viewModelScope.launch {
            val gatewayUrl = prefsStore.getEffectiveImageGatewayUrlOnce(currentUserId)
            if (gatewayUrl.isBlank()) {
                _uiNotice.value = "Configure your Jasper backend URL first to view live quota."
                return@launch
            }
            app.cloudflareImageClient.fetchQuota(gatewayUrl).fold(
                onSuccess = { quota ->
                    _imageQuotaStatus.value = quota
                    _uiNotice.value = "${quota.remaining} of ${quota.dailyLimit} image generations remaining today"
                },
                onFailure = { e ->
                    _errorBanner.value = e.localizedMessage ?: "Unable to check image quota."
                }
            )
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
        localLlmEngine.cancelGeneration()
        generationController.resetToIdle()
        activeAgentJob?.cancel()
        activeAgentJob = null
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        messagesSyncJob?.cancel()
        messagesSyncJob = null
        prewarmJob?.cancel()
        prewarmJob = null
        syncJobs.forEach { it.cancel() }
        syncJobs.clear()

        localLlmEngine.clearResponseCache()
        localLlmEngine.unloadModel()

        _isUploadingAttachment.value = false
        _activeConversationId.value = null
        _pendingAttachments.value = emptyList()
        _editingMessage.value = null
        _activeAgentRun.value = null
        _knowledgeExplorerResults.value = emptyList()
        _serverHealthResult.value = null
        _imageQuotaStatus.value = null
        _generatingImageConversationId.value = null
        _isTestingServerConnection.value = false
        _uiNotice.value = null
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
        activeAgentJob?.cancel()
        activeDownloadJob?.cancel()
        messagesSyncJob?.cancel()
        prewarmJob?.cancel()
        syncJobs.forEach { it.cancel() }
        syncJobs.clear()
        // Note: activeGenerationJob runs on app.applicationScope so brief Activity minimization/recreation
        // never drops an in-flight AI reply; it is still explicitly cancelled on sign-out or user Stop.
    }
}
