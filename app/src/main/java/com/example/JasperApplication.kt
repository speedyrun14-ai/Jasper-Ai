package com.example

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.os.Bundle
import com.example.core.NetworkMonitor
import com.example.data.local.JasperDatabase
import com.example.data.local.PreferencesDataStore
import com.example.data.remote.FirestoreRepository
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentGenerator
import com.example.files.DocumentProcessor
import com.example.intelligence.AgentEngine
import com.example.intelligence.AiGenerationController
import com.example.intelligence.AiPerformanceDiagnostics
import com.example.intelligence.CloudAiEngine
import com.example.intelligence.CloudflareImageClient
import com.example.intelligence.FallbackReasoningEngine
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.JasperBrain
import com.example.intelligence.KnowledgeRetrievalEngine
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.LocalModelManager
import com.example.intelligence.SelfHostedAiClient
import com.example.intelligence.ToolRegistry
import com.example.notifications.JasperNotificationHelper
import com.example.notifications.NotificationLaunchTarget
import com.google.firebase.firestore.FirebaseFirestore
import okhttp3.OkHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class JasperApplication : Application() {
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val performanceDiagnostics: AiPerformanceDiagnostics = AiPerformanceDiagnostics.shared
    val generationController: AiGenerationController by lazy { AiGenerationController(performanceDiagnostics) }
    val sharedOkHttpClient: OkHttpClient by lazy { SelfHostedAiClient.defaultPooledClient() }

    val database: JasperDatabase by lazy { JasperDatabase.getInstance(this) }
    val preferencesDataStore: PreferencesDataStore by lazy { PreferencesDataStore(this) }
    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(this) }
    val knowledgeApiService: KnowledgeApiService by lazy { KnowledgeApiService(sharedOkHttpClient) }
    val documentProcessor: DocumentProcessor by lazy { DocumentProcessor(this) }
    val documentGenerator: DocumentGenerator by lazy { DocumentGenerator(this) }

    val firestoreRepository: FirestoreRepository by lazy {
        val db = FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
        FirestoreRepository(db)
    }

    val knowledgeRetrievalEngine: KnowledgeRetrievalEngine by lazy {
        KnowledgeRetrievalEngine(knowledgeApiService, database.knowledgeCacheDao())
    }

    val toolRegistry: ToolRegistry by lazy {
        ToolRegistry(
            knowledgeEngine = knowledgeRetrievalEngine,
            apiService = knowledgeApiService,
            documentDao = database.savedDocumentDao(),
            documentProcessor = documentProcessor,
            noteDao = database.noteDao()
        )
    }

    val inputUnderstandingEngine: InputUnderstandingEngine by lazy { InputUnderstandingEngine() }
    val localLlmEngine: LocalLlmEngine by lazy {
        LocalLlmEngine(this, diagnostics = performanceDiagnostics)
    }
    val localModelManager: LocalModelManager by lazy {
        LocalModelManager(
            context = this,
            modelDao = database.downloadedModelDao(),
            apiService = knowledgeApiService,
            prefsStore = preferencesDataStore,
            localLlmEngine = localLlmEngine,
            networkMonitor = networkMonitor
        )
    }
    val selfHostedAiClient: SelfHostedAiClient by lazy { SelfHostedAiClient(sharedOkHttpClient) }
    val cloudflareImageClient: CloudflareImageClient by lazy {
        CloudflareImageClient(this, sharedOkHttpClient)
    }
    val cloudAiEngine: CloudAiEngine by lazy {
        CloudAiEngine(selfHostedAiClient, diagnostics = performanceDiagnostics)
    }
    val fallbackReasoningEngine: FallbackReasoningEngine by lazy {
        FallbackReasoningEngine(toolRegistry, documentProcessor)
    }
    val jasperBrain: JasperBrain by lazy {
        JasperBrain(
            inputEngine = inputUnderstandingEngine,
            toolRegistry = toolRegistry,
            localLlmEngine = localLlmEngine,
            fallbackEngine = fallbackReasoningEngine,
            cloudAiEngine = cloudAiEngine,
            documentProcessor = documentProcessor,
            diagnostics = performanceDiagnostics,
            selfHostedAiClient = selfHostedAiClient
        )
    }
    val agentEngine: AgentEngine by lazy {
        AgentEngine(inputUnderstandingEngine, toolRegistry)
    }

    private val _isAppInForeground = MutableStateFlow(false)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _visibleDestination = MutableStateFlow(JasperNotificationHelper.DESTINATION_CHAT)
    val visibleDestination: StateFlow<String> = _visibleDestination.asStateFlow()

    private val _visibleConversationId = MutableStateFlow<String?>(null)
    val visibleConversationId: StateFlow<String?> = _visibleConversationId.asStateFlow()

    private val _pendingNotificationLaunch = MutableStateFlow<NotificationLaunchTarget?>(null)
    val pendingNotificationLaunch: StateFlow<NotificationLaunchTarget?> = _pendingNotificationLaunch.asStateFlow()

    private var startedActivityCount = 0

    override fun onCreate() {
        super.onCreate()
        JasperNotificationHelper.createNotificationChannels(this)
        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) {
                    startedActivityCount++
                    _isAppInForeground.value = startedActivityCount > 0
                }
                override fun onActivityResumed(activity: Activity) {
                    _isAppInForeground.value = true
                }
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) {
                    startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
                    _isAppInForeground.value = startedActivityCount > 0
                }
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            }
        )
    }

    fun updateVisibleLocation(destination: String, conversationId: String?) {
        _visibleDestination.value = destination
        _visibleConversationId.value = conversationId
        if (_isAppInForeground.value && destination == JasperNotificationHelper.DESTINATION_CHAT && !conversationId.isNullOrBlank()) {
            JasperNotificationHelper.cancelResponseReadyNotification(this, conversationId)
        }
    }

    fun setNotificationLaunchTarget(target: NotificationLaunchTarget?) {
        if (target != null) {
            _pendingNotificationLaunch.value = target
        }
    }

    fun consumeNotificationLaunchTarget() {
        _pendingNotificationLaunch.value = null
    }

    fun clearSessionTransientState() {
        _pendingNotificationLaunch.value = null
        _visibleConversationId.value = null
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val shouldUnload = if (localLlmEngine.isGenerating()) {
            // Never tear down native model weights mid-generation unless Android signals critical OS termination pressure
            @Suppress("DEPRECATION")
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        } else {
            // Keep model warm on quick TRIM_MEMORY_UI_HIDDEN app switches; free under genuine memory pressure
            @Suppress("DEPRECATION")
            (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL && level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) ||
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        }
        if (shouldUnload) {
            applicationScope.launch {
                localLlmEngine.unloadModel()
            }
        }
    }
}
