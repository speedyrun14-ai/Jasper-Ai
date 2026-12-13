package com.example.ui.navigation

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.JasperApplication
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.notifications.JasperNotificationHelper
import com.example.ui.screens.AgentWorkspaceScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.JasperSplashScreen
import com.example.ui.screens.KnowledgeHubScreen
import com.example.ui.screens.PostAuthSetupScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.settings.SettingsSection
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurfaceContainerHigh
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTheme
import com.example.viewmodel.JasperViewModel
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable data object ChatRoute
@Serializable data object AgentRoute
@Serializable data object KnowledgeRoute
@Serializable data class SettingsRoute(val openOfflineAi: Boolean = false)

@Composable
fun JasperApp() {
    val context = LocalContext.current
    val app = context.applicationContext as JasperApplication
    var currentUser by remember { mutableStateOf<FirebaseUser?>(null) }
    var authResolved by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val auth = withContext(Dispatchers.IO) {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            Firebase.auth
        }
        currentUser = auth.currentUser
        authResolved = true
        auth.authStateFlow().collect { currentUser = it }
    }

    var showSplash by rememberSaveable { mutableStateOf(true) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(JasperBackground)
    ) {
        Crossfade(
            targetState = showSplash,
            animationSpec = tween(durationMillis = 260),
            label = "jasper_splash_transition"
        ) { splashVisible ->
            if (splashVisible) {
                JasperTheme(fontScale = 1.0f) {
                    JasperSplashScreen(onFinished = { showSplash = false })
                }
            } else if (!authResolved) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(JasperBackground)
                )
            } else {
                val user = currentUser
                if (user == null) {
                    JasperTheme(fontScale = 1.0f) {
                        AuthScreen(onAuthSuccess = { /* authStateFlow updates automatically */ })
                    }
                } else {
                    key(user.uid) {
                        val vm: JasperViewModel = viewModel(
                            key = user.uid,
                            factory = viewModelFactory {
                                initializer {
                                    JasperViewModel(
                                        app = app,
                                        currentUserId = user.uid,
                                        userDisplayName = user.displayName ?: "Jasper User",
                                        userEmail = user.email,
                                        userPhotoUrl = user.photoUrl?.toString()
                                    )
                                }
                            }
                        )

                        val onboardingDone by vm.onboardingDone.collectAsStateWithLifecycle()
                        val deviceQwenPrefs by vm.deviceQwenPrefs.collectAsStateWithLifecycle()
                        val downloadProgress by vm.downloadProgress.collectAsStateWithLifecycle()
                        val sharedQwen3Model by vm.sharedQwen3Model.collectAsStateWithLifecycle()
                        val notificationPreferences by vm.notificationPreferences.collectAsStateWithLifecycle()
                        val deviceCapabilities by vm.deviceCapabilities.collectAsStateWithLifecycle()

                        JasperTheme(fontScale = 1.0f) {
                            if (!onboardingDone) {
                                PostAuthSetupScreen(
                                    deviceQwenPrefs = deviceQwenPrefs,
                                    downloadProgress = downloadProgress,
                                    sharedModelReady = sharedQwen3Model != null,
                                    permissionAskedOnce = notificationPreferences.permissionAskedOnce,
                                    deviceCapabilities = deviceCapabilities,
                                    onStartAutoSetup = vm::startOnboardingOfflineSetup,
                                    onConfirmDownload = { vm.confirmAndDownloadModel() },
                                    onSkipDownload = vm::skipOfflineDownload,
                                    onToggleWifiOnly = vm::setWifiOnlyDownload,
                                    onUseMobileData = vm::switchToMobileDataAndResumeDownload,
                                    onPauseDownload = vm::pauseQwen3Download,
                                    onResumeOrRetryDownload = vm::resumeOrRetryQwen3Download,
                                    onMarkNotificationPermissionAsked = vm::markNotificationPermissionAsked,
                                    onRefreshNotificationSchedule = vm::refreshNotificationSchedule,
                                    onComplete = { vm.completeOnboarding() }
                                )
                            } else {
                                AuthenticatedJasperShell(
                                    userId = user.uid,
                                    userDisplayName = user.displayName ?: "Jasper User",
                                    userEmail = user.email,
                                    userPhotoUrl = user.photoUrl?.toString(),
                                    vm = vm
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedJasperShell(
    userId: String,
    userDisplayName: String,
    userEmail: String?,
    userPhotoUrl: String?,
    vm: JasperViewModel
) {
    val context = LocalContext.current
    val app = context.applicationContext as JasperApplication
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val settings by vm.settings.collectAsStateWithLifecycle()
    val notificationPreferences by vm.notificationPreferences.collectAsStateWithLifecycle()
    val isOnline by vm.isOnline.collectAsStateWithLifecycle()
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val activeConversationId by vm.activeConversationId.collectAsStateWithLifecycle()
    val activeMessages by vm.activeMessages.collectAsStateWithLifecycle()
    val pendingAttachments by vm.pendingAttachments.collectAsStateWithLifecycle()
    val isUploadingAttachment by vm.isUploadingAttachment.collectAsStateWithLifecycle()
    val editingMessage by vm.editingMessage.collectAsStateWithLifecycle()
    val isGenerating by vm.isGenerating.collectAsStateWithLifecycle()
    val isGeneratingImage by vm.isGeneratingImage.collectAsStateWithLifecycle()
    val imageQuotaStatus by vm.imageQuotaStatus.collectAsStateWithLifecycle()
    val imageGatewayUrl by vm.imageGatewayUrl.collectAsStateWithLifecycle()
    val generationStatus by vm.generationStatus.collectAsStateWithLifecycle()
    val streamingContent by vm.streamingContent.collectAsStateWithLifecycle()
    val errorBanner by vm.errorBanner.collectAsStateWithLifecycle()
    val uiNotice by vm.uiNotice.collectAsStateWithLifecycle()

    val activeAgentRun by vm.activeAgentRun.collectAsStateWithLifecycle()
    val pastAgentRuns by vm.agentRuns.collectAsStateWithLifecycle()
    val pendingPermission by vm.pendingPermissionPrompt.collectAsStateWithLifecycle()

    val documents by vm.documents.collectAsStateWithLifecycle()
    val notes by vm.notes.collectAsStateWithLifecycle()
    val knowledgeCache by vm.knowledgeCache.collectAsStateWithLifecycle()
    val explorerResults by vm.knowledgeExplorerResults.collectAsStateWithLifecycle()
    val isSearchingKnowledge by vm.isSearchingKnowledge.collectAsStateWithLifecycle()

    val memories by vm.memories.collectAsStateWithLifecycle()
    val bookmarkedMessages by vm.bookmarkedMessages.collectAsStateWithLifecycle()
    val sharedQwen3Model by vm.sharedQwen3Model.collectAsStateWithLifecycle()
    val sharedOfflineModels by vm.sharedOfflineModels.collectAsStateWithLifecycle()
    val catalogModels by vm.catalogModels.collectAsStateWithLifecycle()
    val deviceQwenPrefs by vm.deviceQwenPrefs.collectAsStateWithLifecycle()
    val qwen3DownloadProgress by vm.downloadProgress.collectAsStateWithLifecycle()
    val deviceCapabilities by vm.deviceCapabilities.collectAsStateWithLifecycle()
    val aiDiagnostics by vm.aiDiagnostics.collectAsStateWithLifecycle()
    val loadedOfflineModelId by vm.loadedOfflineModelId.collectAsStateWithLifecycle()

    val pendingLaunchTarget by app.pendingNotificationLaunch.collectAsStateWithLifecycle()

    var permissionRefreshTick by remember { mutableStateOf(0) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.markNotificationPermissionAsked()
        permissionRefreshTick++
        if (granted) {
            vm.refreshNotificationSchedule()
        }
    }

    val showNotificationPermissionBanner = remember(
        userId,
        notificationPreferences.notificationsEnabled,
        notificationPreferences.permissionAskedOnce,
        permissionRefreshTick
    ) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            notificationPreferences.notificationsEnabled &&
            !notificationPreferences.permissionAskedOnce &&
            !JasperNotificationHelper.hasNotificationPermission(context)
    }

    LaunchedEffect(uiNotice) {
        val msg = uiNotice
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.dismissNotice()
        }
    }

    fun openSecondaryRoute(route: Any) {
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    fun returnToChat() {
        val popped = navController.popBackStack(ChatRoute, inclusive = false)
        if (!popped) {
            navController.navigate(ChatRoute) {
                popUpTo(ChatRoute) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(currentDestination, activeConversationId) {
        val destKey = when {
            currentDestination?.hasRoute(AgentRoute::class) == true -> JasperNotificationHelper.DESTINATION_AGENT
            currentDestination?.hasRoute(ChatRoute::class) == true -> JasperNotificationHelper.DESTINATION_CHAT
            currentDestination?.hasRoute(KnowledgeRoute::class) == true -> "knowledge"
            currentDestination?.hasRoute(SettingsRoute::class) == true -> "settings"
            else -> JasperNotificationHelper.DESTINATION_CHAT
        }
        app.updateVisibleLocation(destKey, activeConversationId)
    }

    LaunchedEffect(pendingLaunchTarget, userId) {
        val target = pendingLaunchTarget ?: return@LaunchedEffect
        val accountMatches = target.userId.isBlank() || target.userId == userId
        if (accountMatches) {
            when (target.destination) {
                JasperNotificationHelper.DESTINATION_AGENT -> openSecondaryRoute(AgentRoute)
                JasperNotificationHelper.DESTINATION_OFFLINE_AI -> openSecondaryRoute(SettingsRoute(openOfflineAi = true))
                else -> {
                    if (target.conversationId.isNotBlank()) {
                        vm.selectConversation(target.conversationId)
                        JasperNotificationHelper.cancelResponseReadyNotification(context, target.conversationId)
                    }
                    returnToChat()
                }
            }
        }
        app.consumeNotificationLaunchTarget()
    }

    val performSignOut: () -> Unit = {
        signOut(
            credentialManager = credentialManager,
            scope = scope,
            onBeforeFirebaseSignOut = { vm.prepareForSignOut() }
        )
    }

    JasperTheme(fontScale = settings.fontScale.toFloat()) {
        Scaffold(
            containerColor = JasperBackground,
            contentWindowInsets = WindowInsets(0),
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = JasperSurfaceContainerHigh,
                        contentColor = JasperTextPrimary,
                        actionColor = JasperPrimary
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
            NavHost(
                navController = navController,
                startDestination = ChatRoute
            ) {
                composable<ChatRoute> {
                    ChatScreen(
                        userDisplayName = userDisplayName,
                        userEmail = userEmail,
                        userPhotoUrl = userPhotoUrl,
                        conversations = conversations,
                        activeConversationId = activeConversationId,
                        messages = activeMessages,
                        pendingAttachments = pendingAttachments,
                        editingMessage = editingMessage,
                        activeModelLabel = if (!isOnline && sharedQwen3Model != null) {
                            "Offline"
                        } else {
                            "Standard"
                        },
                        settings = settings,
                        isOnline = isOnline,
                        isGenerating = isGenerating,
                        isUploadingAttachment = isUploadingAttachment,
                        generationStatus = generationStatus,
                        streamingContent = streamingContent,
                        errorBanner = errorBanner,
                        onDismissError = vm::dismissError,
                        onSelectConversation = vm::selectConversation,
                        onNewChat = vm::startNewChat,
                        onSendMessage = vm::sendMessage,
                        onStopGeneration = vm::stopGeneration,
                        onRegenerate = vm::regenerateLastResponse,
                        onRetryFailed = vm::retryFailedMessage,
                        onFeedbackMessage = vm::toggleMessageFeedback,
                        onToggleBookmark = vm::toggleMessageBookmark,
                        onBeginEditMessage = vm::beginEditMessage,
                        onCancelEdit = vm::cancelEditMessage,
                        onAttachUri = vm::attachFile,
                        onRemoveAttachment = vm::removePendingAttachment,
                        onRenameConversation = vm::renameConversation,
                        onTogglePin = vm::togglePinConversation,
                        onToggleArchive = vm::toggleArchiveConversation,
                        onDeleteConversation = vm::deleteConversation,
                        onExportConversation = vm::exportConversationAsMarkdown,
                        onOpenAgent = { openSecondaryRoute(AgentRoute) },
                        onOpenKnowledge = { openSecondaryRoute(KnowledgeRoute) },
                        onOpenSettings = { openSecondaryRoute(SettingsRoute()) },
                        onSignOut = performSignOut,
                        showNotificationPermissionBanner = showNotificationPermissionBanner,
                        onAllowNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onDismissNotificationPermission = {
                            vm.markNotificationPermissionAsked()
                        },
                        sharedQwen3Model = sharedQwen3Model,
                        deviceQwenPrefs = deviceQwenPrefs,
                        qwen3DownloadProgress = qwen3DownloadProgress,
                        onOpenOfflineAiSettings = { openSecondaryRoute(SettingsRoute(openOfflineAi = true)) },
                        onPauseQwen3Download = vm::pauseQwen3Download,
                        onResumeQwen3Download = vm::resumeOrRetryQwen3Download,
                        onDismissQwen3Banner = vm::dismissQwen3Banner,
                        onCancelQwen3Download = vm::cancelModelDownload,
                        onUseMobileDataDownload = vm::switchToMobileDataAndResumeDownload,
                        isGeneratingImage = isGeneratingImage,
                        imageQuotaStatus = imageQuotaStatus,
                        onSaveImageToGallery = vm::saveGeneratedImageToGallery,
                        onSaveGeneratedFile = vm::saveGeneratedFileToUri
                    )
                }
                composable<AgentRoute> {
                    AgentWorkspaceScreen(
                        activeRun = activeAgentRun,
                        pastRuns = pastAgentRuns,
                        pendingPermission = pendingPermission,
                        isOnline = isOnline,
                        onNavigateBack = { navController.popBackStack() },
                        onStartTask = vm::startAgentTask,
                        onStopTask = vm::stopAgentTask,
                        onRespondPermission = vm::respondToAgentPermission
                    )
                }
                composable<KnowledgeRoute> {
                    KnowledgeHubScreen(
                        documents = documents,
                        notes = notes,
                        knowledgeCache = knowledgeCache,
                        explorerResults = explorerResults,
                        isSearchingKnowledge = isSearchingKnowledge,
                        animationsEnabled = settings.animationsEnabled,
                        isOnline = isOnline,
                        webKnowledgeEnabled = settings.webKnowledgeEnabled,
                        onNavigateBack = { navController.popBackStack() },
                        onUploadDocument = { uri -> vm.attachFile(uri, isImage = false) },
                        onDeleteDocument = vm::deleteDocument,
                        onAskJasper = { prompt ->
                            vm.startNewChat()
                            returnToChat()
                            vm.sendMessage(prompt)
                        },
                        onSearchKnowledge = vm::runKnowledgeExplorerSearch,
                        onClearKnowledgeCache = vm::clearKnowledgeCache,
                        onSaveNote = vm::saveNote,
                        onDeleteNote = vm::deleteNote
                    )
                }
                composable<SettingsRoute> { backStackEntry ->
                    val route = backStackEntry.toRoute<SettingsRoute>()
                    LaunchedEffect(Unit) {
                        vm.refreshAiDiagnostics()
                    }
                    SettingsScreen(
                        userId = userId,
                        userDisplayName = userDisplayName,
                        userEmail = userEmail,
                        userPhotoUrl = userPhotoUrl,
                        settings = settings,
                        notificationPreferences = notificationPreferences,
                        memories = memories,
                        conversations = conversations,
                        bookmarkedMessages = bookmarkedMessages,
                        onNavigateBack = { navController.popBackStack() },
                        onUpdateSettings = vm::updateSettings,
                        onUpdateNotificationPreferences = vm::updateNotificationPreferences,
                        onRefreshNotificationSchedule = vm::refreshNotificationSchedule,
                        onMarkNotificationPermissionAsked = vm::markNotificationPermissionAsked,
                        onAddMemory = { type, content -> vm.addMemory(type, content) },
                        onUpdateMemory = vm::updateMemory,
                        onDeleteMemory = vm::deleteMemory,
                        onClearAllMemories = vm::clearAllMemories,
                        onRemoveBookmark = vm::toggleMessageBookmark,
                        onToggleArchiveConversation = vm::toggleArchiveConversation,
                        onDeleteConversation = vm::deleteConversation,
                        onClearAllChats = vm::clearAllChatHistory,
                        onClearKnowledgeCache = vm::clearKnowledgeCache,
                        onExportAllDataJson = vm::exportAllUserDataJson,
                        onSignOut = performSignOut,
                        initialSection = if (route.openOfflineAi) SettingsSection.AI_MODELS else SettingsSection.HUB,
                        deviceCapabilities = deviceCapabilities,
                        sharedQwen3Model = sharedQwen3Model,
                        deviceQwenPrefs = deviceQwenPrefs,
                        qwen3DownloadProgress = qwen3DownloadProgress,
                        onPauseQwen3Download = vm::pauseQwen3Download,
                        onResumeOrRetryQwen3Download = vm::resumeOrRetryQwen3Download,
                        onVerifyQwen3Model = { vm.verifyQwen3Model() },
                        catalogModels = catalogModels,
                        installedOfflineModels = sharedOfflineModels,
                        onCancelQwen3Download = vm::cancelModelDownload,
                        onDeleteOfflineModel = vm::deleteDownloadedModel,
                        onToggleWifiOnlyDownload = vm::setWifiOnlyDownload,
                        onUseMobileDataDownload = vm::switchToMobileDataAndResumeDownload,
                        onDownloadCatalogModel = vm::downloadCatalogModel,
                        onActivateOfflineModel = vm::activateModel,
                        isOnline = isOnline,
                        aiDiagnostics = aiDiagnostics,
                        loadedOfflineModelId = loadedOfflineModelId,
                        imageGatewayUrl = imageGatewayUrl,
                        imageQuotaStatus = imageQuotaStatus,
                        onSaveImageGatewayUrl = vm::saveImageGatewayUrl,
                        onRefreshImageQuota = vm::refreshImageQuota
                    )
                }
            }
        }
    }
    }
}
