package com.example.ui.navigation

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.JasperApplication
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.notifications.JasperNotificationHelper
import com.example.ui.screens.AgentWorkspaceScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.JasperSplashScreen
import com.example.ui.screens.KnowledgeHubScreen
import com.example.ui.screens.ModelsScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperPrimaryContainer
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperTheme
import com.example.viewmodel.JasperViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.serialization.Serializable

@Serializable data object ChatRoute
@Serializable data object AgentRoute
@Serializable data object KnowledgeRoute
@Serializable data object ModelsRoute
@Serializable data object SettingsRoute

private data class TopDestination<T : Any>(
    val route: T,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topDestinations = listOf(
    TopDestination(
        route = ChatRoute,
        label = "Chat",
        selectedIcon = Icons.AutoMirrored.Filled.Chat,
        unselectedIcon = Icons.AutoMirrored.Outlined.Chat,
        testTag = "nav_chat"
    ),
    TopDestination(
        route = AgentRoute,
        label = "Agent",
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_agent"
    ),
    TopDestination(
        route = KnowledgeRoute,
        label = "Knowledge",
        selectedIcon = Icons.AutoMirrored.Filled.MenuBook,
        unselectedIcon = Icons.AutoMirrored.Outlined.MenuBook,
        testTag = "nav_knowledge"
    ),
    TopDestination(
        route = ModelsRoute,
        label = "Models",
        selectedIcon = Icons.Filled.Memory,
        unselectedIcon = Icons.Outlined.Memory,
        testTag = "nav_models"
    ),
    TopDestination(
        route = SettingsRoute,
        label = "Settings",
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings"
    )
)

@Composable
fun JasperApp() {
    val context = LocalContext.current
    val app = context.applicationContext as JasperApplication
    val currentUser by remember { Firebase.auth.authStateFlow() }
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    var showSplash by rememberSaveable { mutableStateOf(true) }

    if (showSplash) {
        JasperTheme {
            JasperSplashScreen(onFinished = { showSplash = false })
        }
        return
    }

    val user = currentUser
    if (user == null) {
        JasperTheme {
            AuthScreen(onAuthSuccess = { /* authStateFlow updates automatically */ })
        }
        return
    }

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

        val settings by vm.settings.collectAsStateWithLifecycle()
        val onboardingDone by vm.onboardingDone.collectAsStateWithLifecycle()

        JasperTheme(fontScale = settings.fontScale.toFloat().coerceIn(0.85f, 1.35f)) {
            var pendingOpenModelsAfterOnboarding by remember { mutableStateOf(false) }

            if (!onboardingDone) {
                OnboardingScreen(
                    onComplete = { vm.completeOnboarding() },
                    onOpenModelsAfterOnboarding = { pendingOpenModelsAfterOnboarding = true }
                )
            } else {
                AuthenticatedJasperShell(
                    userId = user.uid,
                    userDisplayName = user.displayName ?: "Jasper User",
                    userEmail = user.email,
                    userPhotoUrl = user.photoUrl?.toString(),
                    vm = vm,
                    initialOpenModels = pendingOpenModelsAfterOnboarding,
                    onConsumedInitialOpenModels = { pendingOpenModelsAfterOnboarding = false }
                )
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
    vm: JasperViewModel,
    initialOpenModels: Boolean,
    onConsumedInitialOpenModels: () -> Unit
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
    val editingMessage by vm.editingMessage.collectAsStateWithLifecycle()
    val isGenerating by vm.isGenerating.collectAsStateWithLifecycle()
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

    val capabilities by vm.deviceCapabilities.collectAsStateWithLifecycle()
    val downloadedModels by vm.downloadedModels.collectAsStateWithLifecycle()
    val catalogModels by vm.catalogModels.collectAsStateWithLifecycle()
    val downloadProgress by vm.downloadProgress.collectAsStateWithLifecycle()
    val discoveryStatus by vm.discoveryStatus.collectAsStateWithLifecycle()

    val memories by vm.memories.collectAsStateWithLifecycle()
    val errorRecords by vm.errorRecords.collectAsStateWithLifecycle()

    val pendingLaunchTarget by app.pendingNotificationLaunch.collectAsStateWithLifecycle()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.markNotificationPermissionAsked()
        if (granted) {
            vm.refreshNotificationSchedule()
        }
    }

    LaunchedEffect(userId, notificationPreferences.notificationsEnabled, notificationPreferences.permissionAskedOnce) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            notificationPreferences.notificationsEnabled &&
            !notificationPreferences.permissionAskedOnce &&
            !JasperNotificationHelper.hasNotificationPermission(context)
        ) {
            vm.markNotificationPermissionAsked()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val activeModelLabel = remember(downloadedModels, settings.activeModelId) {
        downloadedModels.firstOrNull { it.modelId == settings.activeModelId }?.displayName
            ?: "Standard"
    }

    LaunchedEffect(uiNotice) {
        val msg = uiNotice
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.dismissNotice()
        }
    }

    fun navigateTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(currentDestination, activeConversationId) {
        val destKey = when {
            currentDestination?.hasRoute(AgentRoute::class) == true -> JasperNotificationHelper.DESTINATION_AGENT
            currentDestination?.hasRoute(ChatRoute::class) == true -> JasperNotificationHelper.DESTINATION_CHAT
            currentDestination?.hasRoute(KnowledgeRoute::class) == true -> "knowledge"
            currentDestination?.hasRoute(ModelsRoute::class) == true -> "models"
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
                JasperNotificationHelper.DESTINATION_AGENT -> {
                    navigateTopLevel(AgentRoute)
                }
                else -> {
                    if (target.conversationId.isNotBlank()) {
                        vm.selectConversation(target.conversationId)
                        JasperNotificationHelper.cancelResponseReadyNotification(context, target.conversationId)
                    }
                    navigateTopLevel(ChatRoute)
                }
            }
        }
        app.consumeNotificationLaunchTarget()
    }

    LaunchedEffect(initialOpenModels) {
        if (initialOpenModels) {
            onConsumedInitialOpenModels()
            navigateTopLevel(ModelsRoute)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 600.dp

        Scaffold(
            containerColor = JasperBackground,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!isWideScreen) {
                    NavigationBar(
                        containerColor = JasperSurface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        topDestinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = JasperAccent,
                                    selectedTextColor = JasperAccent,
                                    indicatorColor = JasperPrimaryContainer,
                                    unselectedIconColor = JasperTextSecondary,
                                    unselectedTextColor = JasperTextSecondary
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWideScreen) {
                    NavigationRail(
                        containerColor = JasperSurface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        topDestinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = JasperAccent,
                                    selectedTextColor = JasperAccent,
                                    indicatorColor = JasperPrimaryContainer,
                                    unselectedIconColor = JasperTextSecondary,
                                    unselectedTextColor = JasperTextSecondary
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = ChatRoute
                    ) {
                        composable<ChatRoute> {
                            ChatScreen(
                                isWideScreen = isWideScreen,
                                conversations = conversations,
                                activeConversationId = activeConversationId,
                                messages = activeMessages,
                                pendingAttachments = pendingAttachments,
                                editingMessage = editingMessage,
                                activeModelLabel = activeModelLabel,
                                settings = settings,
                                isOnline = isOnline,
                                isGenerating = isGenerating,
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
                                onBeginEditMessage = vm::beginEditMessage,
                                onCancelEdit = vm::cancelEditMessage,
                                onAttachUri = vm::attachFile,
                                onRemoveAttachment = vm::removePendingAttachment,
                                onRenameConversation = vm::renameConversation,
                                onTogglePin = vm::togglePinConversation,
                                onToggleArchive = vm::toggleArchiveConversation,
                                onDeleteConversation = vm::deleteConversation,
                                onExportConversation = vm::exportConversationAsMarkdown,
                                onOpenModels = { navigateTopLevel(ModelsRoute) }
                            )
                        }
                        composable<AgentRoute> {
                            AgentWorkspaceScreen(
                                activeRun = activeAgentRun,
                                pastRuns = pastAgentRuns,
                                pendingPermission = pendingPermission,
                                isOnline = isOnline,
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
                                onUploadDocument = { uri -> vm.attachFile(uri, isImage = false) },
                                onDeleteDocument = vm::deleteDocument,
                                onAskJasper = { prompt ->
                                    vm.startNewChat()
                                    navigateTopLevel(ChatRoute)
                                    vm.sendMessage(prompt)
                                },
                                onSearchKnowledge = vm::runKnowledgeExplorerSearch,
                                onClearKnowledgeCache = vm::clearKnowledgeCache,
                                onSaveNote = vm::saveNote,
                                onDeleteNote = vm::deleteNote
                            )
                        }
                        composable<ModelsRoute> {
                            ModelsScreen(
                                capabilities = capabilities,
                                downloadedModels = downloadedModels,
                                catalogModels = catalogModels,
                                activeModelId = settings.activeModelId,
                                downloadProgress = downloadProgress,
                                discoveryStatus = discoveryStatus,
                                isOnline = isOnline,
                                onRefreshCapabilities = vm::refreshDeviceCapabilities,
                                onRefreshDiscovery = vm::refreshModelDiscovery,
                                onDownloadModel = vm::downloadCatalogModel,
                                onCancelDownload = vm::cancelModelDownload,
                                onImportLocalModel = vm::importLocalModel,
                                onActivateModel = vm::activateModel,
                                onDeleteModel = vm::deleteDownloadedModel
                            )
                        }
                        composable<SettingsRoute> {
                            SettingsScreen(
                                userId = userId,
                                userDisplayName = userDisplayName,
                                userEmail = userEmail,
                                userPhotoUrl = userPhotoUrl,
                                activeModelLabel = activeModelLabel,
                                settings = settings,
                                notificationPreferences = notificationPreferences,
                                memories = memories,
                                availableTools = vm.availableTools,
                                errorRecords = errorRecords,
                                onUpdateSettings = vm::updateSettings,
                                onUpdateNotificationPreferences = vm::updateNotificationPreferences,
                                onRefreshNotificationSchedule = vm::refreshNotificationSchedule,
                                onMarkNotificationPermissionAsked = vm::markNotificationPermissionAsked,
                                onAddMemory = { type, content -> vm.addMemory(type, content) },
                                onUpdateMemory = vm::updateMemory,
                                onDeleteMemory = vm::deleteMemory,
                                onClearAllMemories = vm::clearAllMemories,
                                onClearAllChats = vm::clearAllChatHistory,
                                onExportAllDataJson = vm::exportAllUserDataJson,
                                onReopenOnboarding = vm::reopenOnboarding,
                                onOpenModels = { navigateTopLevel(ModelsRoute) },
                                onSignOut = {
                                    signOut(
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onBeforeFirebaseSignOut = { vm.prepareForSignOut() }
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
