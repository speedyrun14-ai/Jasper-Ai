package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.JasperDatabase
import com.example.data.local.KnowledgeCacheEntity
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.PreferencesDataStore
import com.example.data.model.MemoryType
import com.example.data.model.ResponseStyle
import com.example.data.model.UserSettingsRecord
import com.example.files.DocumentProcessor
import androidx.compose.ui.test.performClick
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.example.data.local.NotificationPreferences
import com.example.data.model.AttachmentInfo
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.JasperSplashScreen
import com.example.ui.screens.PostAuthSetupScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.JasperTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var inMemoryDb: JasperDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("1:1234567890:android:test")
                    .setApiKey("test-api-key")
                    .setProjectId("test-project")
                    .build()
            )
        }
        inMemoryDb = Room.inMemoryDatabaseBuilder(context, JasperDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        inMemoryDb.close()
    }

    @Test
    fun `app name matches Jasper`() {
        val appName = context.getString(R.string.app_name)
        assertEquals("Jasper", appName)
    }

    @Test
    fun `room database strictly isolates conversations and memories per userId`() = runBlocking {
        val now = System.currentTimeMillis()
        inMemoryDb.conversationDao().upsert(
            LocalConversationEntity(
                id = "c1",
                userId = "user_alpha",
                title = "Alpha Private Chat",
                archived = false,
                pinned = false,
                lastMessagePreview = "Secret alpha note",
                messageCount = 1L,
                modelUsed = "Standard",
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
        inMemoryDb.conversationDao().upsert(
            LocalConversationEntity(
                id = "c2",
                userId = "user_beta",
                title = "Beta Private Chat",
                archived = false,
                pinned = false,
                lastMessagePreview = "Beta note",
                messageCount = 1L,
                modelUsed = "Standard",
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
        inMemoryDb.memoryDao().upsert(
            LocalMemoryEntity(
                id = "m1",
                userId = "user_alpha",
                type = MemoryType.PREFERENCE.wireValue,
                content = "Prefers Kotlin examples",
                keywords = "kotlin",
                sourceConversationId = "c1",
                approvedByUser = true,
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )

        val alphaConvs = inMemoryDb.conversationDao().getConversationsOnce("user_alpha")
        val betaConvs = inMemoryDb.conversationDao().getConversationsOnce("user_beta")
        val betaMems = inMemoryDb.memoryDao().getMemoriesOnce("user_beta")

        assertEquals(1, alphaConvs.size)
        assertEquals("Alpha Private Chat", alphaConvs.first().title)
        assertEquals(1, betaConvs.size)
        assertEquals("Beta Private Chat", betaConvs.first().title)
        assertTrue(betaMems.isEmpty())
    }

    @Test
    fun `room database isolates downloaded models and knowledge cache per userId`() = runBlocking {
        val now = System.currentTimeMillis()
        inMemoryDb.downloadedModelDao().upsert(
            DownloadedModelEntity(
                modelId = "qwen_0_5b",
                userId = "user_alpha",
                displayName = "Qwen 2.5 0.5B",
                repoId = "repo",
                fileName = "model.task",
                downloadUrl = "https://example.com/model.task",
                localPath = "/tmp/user_alpha/model.task",
                expectedSizeBytes = 100L,
                actualSizeBytes = 100L,
                sha256Hex = "abc",
                verified = true,
                minRamMb = 1024L,
                parameterLabel = "0.5B",
                quantization = "INT4",
                engineType = "local_task",
                downloadedAtMillis = now
            )
        )
        inMemoryDb.downloadedModelDao().upsert(
            DownloadedModelEntity(
                modelId = "qwen_0_5b",
                userId = "user_beta",
                displayName = "Qwen 2.5 0.5B",
                repoId = "repo",
                fileName = "model.task",
                downloadUrl = "https://example.com/model.task",
                localPath = "/tmp/user_beta/model.task",
                expectedSizeBytes = 100L,
                actualSizeBytes = 100L,
                sha256Hex = "def",
                verified = true,
                minRamMb = 1024L,
                parameterLabel = "0.5B",
                quantization = "INT4",
                engineType = "local_task",
                downloadedAtMillis = now
            )
        )

        inMemoryDb.knowledgeCacheDao().upsertAll(
            listOf(
                KnowledgeCacheEntity(
                    id = "k1",
                    userId = "user_alpha",
                    queryKey = "kotlin coroutines",
                    source = "Wikipedia",
                    title = "Kotlin Coroutines Alpha",
                    url = "https://example.com/a",
                    summary = "Alpha summary",
                    cachedAtMillis = now
                ),
                KnowledgeCacheEntity(
                    id = "k1",
                    userId = "user_beta",
                    queryKey = "kotlin coroutines",
                    source = "Wikipedia",
                    title = "Kotlin Coroutines Beta",
                    url = "https://example.com/b",
                    summary = "Beta summary",
                    cachedAtMillis = now
                )
            )
        )

        assertEquals(1, inMemoryDb.downloadedModelDao().getModelsOnce("user_alpha").size)
        assertEquals(1, inMemoryDb.downloadedModelDao().getModelsOnce("user_beta").size)
        assertEquals(
            "/tmp/user_alpha/model.task",
            inMemoryDb.downloadedModelDao().getModel("user_alpha", "qwen_0_5b")?.localPath
        )

        inMemoryDb.knowledgeCacheDao().clearCacheForUser("user_alpha")
        val alphaCache = inMemoryDb.knowledgeCacheDao().searchCache("user_alpha", "kotlin")
        val betaCache = inMemoryDb.knowledgeCacheDao().searchCache("user_beta", "kotlin")
        assertTrue(alphaCache.isEmpty())
        assertEquals(1, betaCache.size)
        assertEquals("Kotlin Coroutines Beta", betaCache.first().title)
    }

    @Test
    fun `room migration 1 to 2 preserves downloaded models and knowledge cache without data loss`() = runBlocking {
        val dbFile = context.getDatabasePath("migration_test_1_2.db")
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `downloaded_models` (
                            `modelId` TEXT NOT NULL,
                            `userId` TEXT NOT NULL,
                            `displayName` TEXT NOT NULL,
                            `repoId` TEXT NOT NULL,
                            `fileName` TEXT NOT NULL,
                            `downloadUrl` TEXT NOT NULL,
                            `localPath` TEXT NOT NULL,
                            `expectedSizeBytes` INTEGER NOT NULL,
                            `actualSizeBytes` INTEGER NOT NULL,
                            `sha256Hex` TEXT NOT NULL,
                            `verified` INTEGER NOT NULL,
                            `minRamMb` INTEGER NOT NULL,
                            `parameterLabel` TEXT NOT NULL,
                            `quantization` TEXT NOT NULL,
                            `engineType` TEXT NOT NULL,
                            `downloadedAtMillis` INTEGER NOT NULL,
                            PRIMARY KEY(`modelId`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `knowledge_cache` (
                            `id` TEXT NOT NULL,
                            `queryKey` TEXT NOT NULL,
                            `source` TEXT NOT NULL,
                            `title` TEXT NOT NULL,
                            `url` TEXT NOT NULL,
                            `summary` TEXT NOT NULL,
                            `cachedAtMillis` INTEGER NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO `downloaded_models` VALUES (
                            'qwen_0_5b', 'legacy_user', 'Qwen 2.5 0.5B', 'repo', 'model.task',
                            'https://example.com/m', '/files/m.task', 100, 100, 'abc', 1, 1024,
                            '0.5B', 'INT4', 'local_task', 12345
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO `knowledge_cache` VALUES (
                            'legacy_k1', 'compose', 'Reference', 'Compose State', 'https://example.com', 'Summary', 12345
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val v1Db = helper.writableDatabase
        JasperDatabase.MIGRATION_1_2.migrate(v1Db)

        val modelsCursor = v1Db.query("SELECT userId, modelId, displayName FROM downloaded_models")
        assertTrue(modelsCursor.moveToFirst())
        assertEquals("legacy_user", modelsCursor.getString(0))
        assertEquals("qwen_0_5b", modelsCursor.getString(1))
        assertEquals("Qwen 2.5 0.5B", modelsCursor.getString(2))
        modelsCursor.close()

        val cacheCursor = v1Db.query("SELECT userId, id, title FROM knowledge_cache")
        assertTrue(cacheCursor.moveToFirst())
        assertEquals("", cacheCursor.getString(0))
        assertEquals("legacy_k1", cacheCursor.getString(1))
        assertEquals("Compose State", cacheCursor.getString(2))
        cacheCursor.close()

        helper.close()
        dbFile.delete()
        Unit
    }

    @Test
    fun `preferences datastore persists settings and notification preferences per user`() = runBlocking {
        val store = PreferencesDataStore(context)
        val settingsA = UserSettingsRecord(
            userId = "uid_a",
            responseStyle = ResponseStyle.TECHNICAL.wireValue,
            webKnowledgeEnabled = false,
            fontScale = 1.2
        )
        store.saveLocalSettings("uid_a", settingsA)
        store.setOnboardingDone("uid_a", true)
        store.saveNotificationPreferences(
            "uid_a",
            NotificationPreferences(
                notificationsEnabled = true,
                dailyEngagementEnabled = false,
                responseReadyEnabled = true,
                lastEngagementIndex = 3,
                permissionAskedOnce = true
            )
        )

        val loadedA = store.observeLocalSettings("uid_a").first()
        val loadedB = store.observeLocalSettings("uid_b").first()
        val doneA = store.observeOnboardingDone("uid_a").first()
        val doneB = store.observeOnboardingDone("uid_b").first()
        val notifA = store.getNotificationPreferencesOnce("uid_a")
        val notifB = store.getNotificationPreferencesOnce("uid_b")

        assertEquals(ResponseStyle.TECHNICAL.wireValue, loadedA.responseStyle)
        assertFalse(loadedA.webKnowledgeEnabled)
        assertEquals(ResponseStyle.BALANCED.wireValue, loadedB.responseStyle)
        assertTrue(loadedB.webKnowledgeEnabled)
        assertTrue(doneA)
        assertFalse(doneB)

        assertFalse(notifA.dailyEngagementEnabled)
        assertEquals(3, notifA.lastEngagementIndex)
        assertTrue(notifA.permissionAskedOnce)
        assertTrue(notifB.dailyEngagementEnabled)
        assertEquals(-1, notifB.lastEngagementIndex)
    }

    @Test
    fun `device capability checker flags incompatible ABI and low storage honestly`() {
        val x86Report = DeviceCapabilityReport(
            totalRamMb = 8192L,
            availableRamMb = 4096L,
            freeStorageMb = 10000L,
            cpuCores = 8,
            supportedAbis = listOf("x86_64"),
            isArm64 = false,
            supportsMediaPipeLocalLlm = false,
            recommendedMaxModelMb = 0L,
            limitationSummary = "x86_64 emulator"
        )
        val x86Fit = DeviceCapabilityChecker.checkModelFit(x86Report, 520L, 2400L)
        assertFalse(x86Fit.compatible)
        assertTrue(x86Fit.reason.contains("arm64-v8a"))

        val lowStorageArm64 = DeviceCapabilityReport(
            totalRamMb = 8192L,
            availableRamMb = 4096L,
            freeStorageMb = 300L,
            cpuCores = 8,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            supportsMediaPipeLocalLlm = true,
            recommendedMaxModelMb = 3200L,
            limitationSummary = "ok"
        )
        val storageFit = DeviceCapabilityChecker.checkModelFit(lowStorageArm64, 520L, 2400L)
        assertFalse(storageFit.compatible)
        assertFalse(storageFit.canDownload)
        assertTrue(storageFit.reason.contains("Insufficient storage"))
    }

    @Test
    fun `document processor extracts key summary and passages`() {
        val processor = DocumentProcessor(context)
        val sampleText = """
            Kotlin coroutines provide lightweight concurrency for Android apps without blocking the main thread.
            Structured concurrency ensures child coroutines cancel automatically when a ViewModel scope clears.
            Weather forecasting relies on atmospheric pressure, temperature gradients, and satellite telemetry.
            Flow streams emit sequential values asynchronously and integrate cleanly with Jetpack Compose state.
        """.trimIndent()

        val summary = processor.summarizeDocumentExtractively(sampleText, maxSentences = 2)
        val passages = processor.searchDocumentPassages(sampleText, "coroutines ViewModel", maxPassages = 2)

        assertTrue(summary.isNotBlank())
        assertTrue(passages.isNotEmpty())
        assertTrue(passages.first().contains("coroutines", ignoreCase = true))
    }

    @Test
    fun `auth screen displays clean welcome branding without top badge and Continue with Google and Apple CTAs`() {
        composeRule.setContent {
            JasperTheme {
                AuthScreen(onAuthSuccess = {})
            }
        }
        composeRule.onNodeWithText("Jasper AI").assertDoesNotExist()
        composeRule.onNodeWithText("Welcome to Jasper").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to continue your creative workspace.").assertIsDisplayed()
        composeRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed()
        composeRule.onNodeWithTag("apple_sign_in_button").assertIsDisplayed()
        composeRule.onNodeWithText("Jasper AI · Google & Apple Sign-In").assertIsDisplayed()
        composeRule.onNodeWithText("Forgot password?").assertDoesNotExist()
        composeRule.onNodeWithText("Create an account").assertDoesNotExist()
        composeRule.onNodeWithText("CloudFirestore", substring = true).assertDoesNotExist()
    }

    @Test
    fun `post auth setup screen progresses through offline ai step and notification permission step`() {
        var autoSetupStarted = false
        var useMobileDataClicked = false
        var completed = false

        composeRule.setContent {
            JasperTheme {
                PostAuthSetupScreen(
                    deviceQwenPrefs = com.example.data.local.DeviceQwenDownloadPrefs(
                        status = com.example.intelligence.ModelDownloadState.WAITING_FOR_WIFI.wireValue,
                        downloadedBytes = 128L * 1024L * 1024L,
                        totalBytes = 512L * 1024L * 1024L
                    ),
                    downloadProgress = null,
                    sharedModelReady = false,
                    permissionAskedOnce = false,
                    onStartAutoSetup = { autoSetupStarted = true },
                    onUseMobileData = { useMobileDataClicked = true },
                    onPauseDownload = {},
                    onResumeOrRetryDownload = {},
                    onComplete = { completed = true }
                )
            }
        }

        assertTrue(autoSetupStarted)
        composeRule.onNodeWithTag("post_auth_setup_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Offline AI Setup").assertIsDisplayed()
        composeRule.onNodeWithText("1 / 2").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_use_mobile_data_button").performScrollTo().performClick()
        assertTrue(useMobileDataClicked)

        composeRule.onNodeWithTag("setup_step1_continue_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("2 / 2").assertIsDisplayed()
        composeRule.onNodeWithText("Stay Updated on Replies").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_allow_notifications_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("setup_skip_notifications_button").performScrollTo().performClick()
        assertTrue(completed)
    }

    @Test
    fun `post auth setup screen IDLE requires explicit consent and does not auto start download`() {
        var confirmDownloadClicked = false
        var skipClicked = false
        composeRule.setContent {
            JasperTheme {
                PostAuthSetupScreen(
                    deviceQwenPrefs = com.example.data.local.DeviceQwenDownloadPrefs(
                        selectedModelId = com.example.intelligence.LocalModelManager.QWEN3_0_6B_MODEL_ID,
                        status = com.example.intelligence.ModelDownloadState.IDLE.wireValue,
                        totalBytes = 396705472L
                    ),
                    downloadProgress = null,
                    sharedModelReady = false,
                    deviceCapabilities = DeviceCapabilityReport(
                        totalRamMb = 4096L,
                        availableRamMb = 2048L,
                        freeStorageMb = 8192L,
                        cpuCores = 8,
                        supportedAbis = listOf("arm64-v8a"),
                        isArm64 = true,
                        supportsMediaPipeLocalLlm = true,
                        recommendedMaxModelMb = 1600L,
                        limitationSummary = "Ready"
                    ),
                    onStartAutoSetup = {},
                    onConfirmDownload = { confirmDownloadClicked = true },
                    onSkipDownload = { skipClicked = true },
                    onUseMobileData = {},
                    onPauseDownload = {},
                    onResumeOrRetryDownload = {},
                    onComplete = {}
                )
            }
        }

        composeRule.onNodeWithText("Optional Offline AI").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_confirm_download_button").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(confirmDownloadClicked)
        composeRule.onNodeWithTag("setup_step1_continue_button").performScrollTo().performClick()
        assertTrue(skipClicked)
    }

    @Test
    @Config(sdk = [30], qualifiers = "w412dp-h915dp-xxhdpi")
    fun `post auth setup screen skips notification step completely on Android below 13`() {
        var completed = false
        composeRule.setContent {
            JasperTheme {
                PostAuthSetupScreen(
                    deviceQwenPrefs = com.example.data.local.DeviceQwenDownloadPrefs(
                        status = com.example.intelligence.ModelDownloadState.IDLE.wireValue
                    ),
                    downloadProgress = null,
                    sharedModelReady = false,
                    onStartAutoSetup = {},
                    onUseMobileData = {},
                    onPauseDownload = {},
                    onResumeOrRetryDownload = {},
                    onComplete = { completed = true }
                )
            }
        }

        composeRule.onNodeWithText("Step 1 of 2").assertDoesNotExist()
        composeRule.onNodeWithTag("setup_step1_continue_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Stay Updated on Replies").assertDoesNotExist()
        assertTrue(completed)
    }

    @Test
    fun `settings hub navigates cleanly to notifications, memory, data controls, and about without removed sections`() {
        var latestNotifPrefs: NotificationPreferences? = null
        var navigatedBack = false
        composeRule.setContent {
            JasperTheme {
                SettingsScreen(
                    userId = "user_1234567890",
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    settings = UserSettingsRecord(userId = "user_1234567890"),
                    notificationPreferences = NotificationPreferences(notificationsEnabled = true),
                    memories = emptyList(),
                    onNavigateBack = { navigatedBack = true },
                    onUpdateSettings = {},
                    onUpdateNotificationPreferences = { latestNotifPrefs = it },
                    onAddMemory = { _, _ -> },
                    onUpdateMemory = { _, _, _ -> },
                    onDeleteMemory = {},
                    onClearAllMemories = {},
                    onClearAllChats = {},
                    onExportAllDataJson = { "{}" },
                    onSignOut = {}
                )
            }
        }
        composeRule.onNodeWithText("Ada Lovelace").assertIsDisplayed()
        composeRule.onNodeWithTag("sign_out_button").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_hub_appearance").assertDoesNotExist()
        composeRule.onNodeWithText("Obsidian Matte").assertDoesNotExist()

        // Hub -> Notifications
        composeRule.onNodeWithTag("settings_hub_notifications").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("switch_notifications_master").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(false, latestNotifPrefs?.notificationsEnabled)
        composeRule.onNodeWithTag("navigate_back_button").performClick()
        composeRule.waitForIdle()

        // Hub -> Memory
        composeRule.onNodeWithTag("settings_hub_memory").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("switch_memory_master").assertIsDisplayed()
        composeRule.onNodeWithTag("memory_search_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("navigate_back_button").performClick()
        composeRule.waitForIdle()

        // Hub -> Privacy & Files (Private Server & Onboarding Replay removed)
        composeRule.onNodeWithTag("settings_hub_privacy_files").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_data_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("test_server_connection_button").assertDoesNotExist()
        composeRule.onNodeWithTag("reopen_onboarding_button").assertDoesNotExist()
        composeRule.onNodeWithTag("navigate_back_button").performClick()
        composeRule.waitForIdle()

        // Hub -> About
        composeRule.onNodeWithTag("settings_hub_about").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("about_privacy_policy_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("navigate_back_button").performClick()
        composeRule.waitForIdle()

        // Hub -> Back to Chat
        composeRule.onNodeWithTag("navigate_back_button").assertIsDisplayed().performClick()
        assertTrue(navigatedBack)
    }

    @Test
    fun `video splash screen displays centered mp4 surface without extra text or progress bars`() {
        context.resources.openRawResourceFd(R.raw.jasper_splash_animation).use { afd ->
            assertTrue("Splash MP4 raw resource must be non-empty", afd.length > 1024L)
        }
        composeRule.setContent {
            JasperTheme {
                JasperSplashScreen(onFinished = {})
            }
        }
        composeRule.mainClock.advanceTimeBy(700L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jasper_loading_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_video_surface").assertIsDisplayed()
        composeRule.onNodeWithText("Personal AI Assistant").assertDoesNotExist()
        composeRule.onNodeWithText("Starting Jasper...").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w800dp-h360dp-xxhdpi")
    fun `video splash screen fits cleanly on landscape phone dimensions`() {
        composeRule.setContent {
            JasperTheme {
                JasperSplashScreen(onFinished = {})
            }
        }
        composeRule.mainClock.advanceTimeBy(700L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jasper_loading_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_video_surface").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1024dp-h768dp-xhdpi")
    fun `video splash screen fits cleanly on tablet dimensions`() {
        composeRule.setContent {
            JasperTheme {
                JasperSplashScreen(onFinished = {})
            }
        }
        composeRule.mainClock.advanceTimeBy(700L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("jasper_loading_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_video_surface").assertIsDisplayed()
    }

    @Test
    fun `chat screen has no bottom nav, keeps drawer closed on launch, and opens drawer on hamburger tap`() {
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = null,
                    messages = emptyList(),
                    pendingAttachments = emptyList(),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u1"),
                    isOnline = true,
                    isGenerating = false,
                    generationStatus = "",
                    streamingContent = "",
                    errorBanner = null,
                    onDismissError = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onSendMessage = {},
                    onStopGeneration = {},
                    onRegenerate = {},
                    onRetryFailed = {},
                    onBeginEditMessage = {},
                    onCancelEdit = {},
                    onAttachUri = { _, _ -> },
                    onRemoveAttachment = {},
                    onRenameConversation = { _, _ -> },
                    onTogglePin = {},
                    onToggleArchive = {},
                    onDeleteConversation = {},
                    onExportConversation = { "" },
                    onOpenAgent = {},
                    onOpenKnowledge = {},
                    onOpenSettings = {},
                    onSignOut = {}
                )
            }
        }

        // Bottom nav must be completely absent
        composeRule.onNodeWithTag("nav_chat").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_agent").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_knowledge").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_models").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_settings").assertDoesNotExist()

        // Home empty state & 2x2 suggestion cards matching reference design
        composeRule.onNodeWithTag("jasper_orb_avatar").assertIsDisplayed()
        composeRule.onNodeWithTag("home_greeting_text").assertIsDisplayed()
        composeRule.onNodeWithText("How can I help you today?").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_chip_surprise").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_chip_writing").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_chip_summarize").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_chip_ideas").assertIsDisplayed()

        // Drawer MUST be closed initially (not open on launch)
        composeRule.onNodeWithTag("drawer_new_chat_button").assertDoesNotExist()

        // Tapping hamburger menu opens the drawer onscreen without Offline Models entry
        composeRule.onNodeWithTag("chat_history_drawer_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_new_chat_button").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_models_button").assertDoesNotExist()
    }

    @Test
    fun `chat composer shows pending image preview strip and removes image on tap`() {
        var removedId: String? = null
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = null,
                    messages = emptyList(),
                    pendingAttachments = listOf(
                        AttachmentInfo(
                            id = "img_1",
                            name = "sample.jpg",
                            mimeType = "image/jpeg",
                            isImage = true,
                            localUri = "file:///tmp/sample.jpg"
                        )
                    ),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u1"),
                    isOnline = true,
                    isGenerating = false,
                    generationStatus = "",
                    streamingContent = "",
                    errorBanner = null,
                    onDismissError = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onSendMessage = {},
                    onStopGeneration = {},
                    onRegenerate = {},
                    onRetryFailed = {},
                    onBeginEditMessage = {},
                    onCancelEdit = {},
                    onAttachUri = { _, _ -> },
                    onRemoveAttachment = { removedId = it },
                    onRenameConversation = { _, _ -> },
                    onTogglePin = {},
                    onToggleArchive = {},
                    onDeleteConversation = {},
                    onExportConversation = { "" },
                    onOpenAgent = {},
                    onOpenKnowledge = {},
                    onOpenSettings = {},
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithTag("composer_image_preview_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("remove_attachment_img_1").assertIsDisplayed().performClick()
        assertEquals("img_1", removedId)
    }

    @Test
    fun `chat composer shows attachment upload progress bar while processing files`() {
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = null,
                    messages = emptyList(),
                    pendingAttachments = emptyList(),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u1"),
                    isOnline = true,
                    isGenerating = false,
                    isUploadingAttachment = true,
                    generationStatus = "",
                    streamingContent = "",
                    errorBanner = null,
                    onDismissError = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onSendMessage = {},
                    onStopGeneration = {},
                    onRegenerate = {},
                    onRetryFailed = {},
                    onBeginEditMessage = {},
                    onCancelEdit = {},
                    onAttachUri = { _, _ -> },
                    onRemoveAttachment = {},
                    onRenameConversation = { _, _ -> },
                    onTogglePin = {},
                    onToggleArchive = {},
                    onDeleteConversation = {},
                    onExportConversation = { "" },
                    onOpenAgent = {},
                    onOpenKnowledge = {},
                    onOpenSettings = {},
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithTag("composer_attachment_progress").assertIsDisplayed()
        composeRule.onNodeWithText("Processing attachment...").assertIsDisplayed()
    }

    @Test
    fun `settings hub navigates to chat history and help support sections`() {
        var restoredConvId: String? = null
        val archivedConv = LocalConversationEntity(
            id = "arch_1",
            userId = "u1",
            title = "Archived Kotlin Thread",
            archived = true,
            pinned = false,
            lastMessagePreview = "Saved chat",
            messageCount = 4L,
            modelUsed = "Standard",
            createdAtMillis = 1000L,
            updatedAtMillis = 2000L
        )
        composeRule.setContent {
            JasperTheme {
                SettingsScreen(
                    userId = "u1",
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    settings = UserSettingsRecord(userId = "u1"),
                    memories = emptyList(),
                    conversations = listOf(archivedConv),
                    onUpdateSettings = {},
                    onAddMemory = { _, _ -> },
                    onUpdateMemory = { _, _, _ -> },
                    onDeleteMemory = {},
                    onClearAllMemories = {},
                    onToggleArchiveConversation = { restoredConvId = it.id },
                    onClearAllChats = {},
                    onExportAllDataJson = { "{}" },
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithTag("settings_hub_memory").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Archived Kotlin Thread").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("restore_chat_arch_1").performScrollTo().performClick()
        assertEquals("arch_1", restoredConvId)

        composeRule.onNodeWithTag("navigate_back_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_hub_about").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("help_support_section").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `markdown text renders display math block and code copy button`() {
        composeRule.setContent {
            JasperTheme {
                com.example.ui.components.MarkdownText(
                    markdown = """
                        $$
                        A = \pi r^2 + \sqrt{x}
                        $$

                        ```kotlin
                        val answer = 42
                        ```
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithTag("math_block_card").assertIsDisplayed()
        composeRule.onNodeWithText("A = π r² + √(x)").assertIsDisplayed()
        composeRule.onNodeWithTag("copy_code_button").assertIsDisplayed()
    }

    @Test
    fun `chat composer plus menu reveals camera, gallery, document options and top profile button`() {
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = null,
                    messages = emptyList(),
                    pendingAttachments = emptyList(),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u1"),
                    isOnline = true,
                    isGenerating = false,
                    generationStatus = "",
                    streamingContent = "",
                    errorBanner = null,
                    onDismissError = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onSendMessage = {},
                    onStopGeneration = {},
                    onRegenerate = {},
                    onRetryFailed = {},
                    onBeginEditMessage = {},
                    onCancelEdit = {},
                    onAttachUri = { _, _ -> },
                    onRemoveAttachment = {},
                    onRenameConversation = { _, _ -> },
                    onTogglePin = {},
                    onToggleArchive = {},
                    onDeleteConversation = {},
                    onExportConversation = { "" },
                    onOpenAgent = {},
                    onOpenKnowledge = {},
                    onOpenSettings = {},
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithTag("top_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("top_profile_menu_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_plus_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("attach_camera_button").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_image_button").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_document_button").assertIsDisplayed()
    }

    @Test
    fun `notification permission rationale card invokes allow and dismiss callbacks`() {
        var allowClicked = false
        var dismissClicked = false
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = null,
                    messages = emptyList(),
                    pendingAttachments = emptyList(),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u1"),
                    isOnline = true,
                    isGenerating = false,
                    generationStatus = "",
                    streamingContent = "",
                    errorBanner = null,
                    onDismissError = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onSendMessage = {},
                    onStopGeneration = {},
                    onRegenerate = {},
                    onRetryFailed = {},
                    onBeginEditMessage = {},
                    onCancelEdit = {},
                    onAttachUri = { _, _ -> },
                    onRemoveAttachment = {},
                    onRenameConversation = { _, _ -> },
                    onTogglePin = {},
                    onToggleArchive = {},
                    onDeleteConversation = {},
                    onExportConversation = { "" },
                    onOpenAgent = {},
                    onOpenKnowledge = {},
                    onOpenSettings = {},
                    onSignOut = {},
                    showNotificationPermissionBanner = true,
                    onAllowNotificationPermission = { allowClicked = true },
                    onDismissNotificationPermission = { dismissClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("notification_permission_card").assertIsDisplayed()
        composeRule.onNodeWithTag("notification_permission_allow_button").assertIsDisplayed().performClick()
        assertTrue(allowClicked)
        composeRule.onNodeWithTag("notification_permission_dismiss_button").assertIsDisplayed().performClick()
        assertTrue(dismissClicked)
    }

    @Test
    fun `attachment chip displays format badge and formatted file size`() {
        composeRule.setContent {
            JasperTheme {
                com.example.ui.components.AttachmentChip(
                    attachment = AttachmentInfo(
                        id = "doc_1",
                        name = "quarterly-report.docx",
                        mimeType = DocumentProcessor.MIME_DOCX,
                        sizeBytes = 15360L,
                        isImage = false,
                        localUri = "content://doc/1"
                    )
                )
            }
        }

        composeRule.onNodeWithText("quarterly-report.docx").assertIsDisplayed()
        composeRule.onNodeWithText("DOCX • 15 KB").assertIsDisplayed()
    }

    @Test
    fun `chat screen omits header logo, JASPER title, new chat icon, timestamps, assistant label, and offline banner`() {
        val now = System.currentTimeMillis()
        val messages = listOf(
            com.example.data.local.LocalMessageEntity(
                id = "u_1",
                userId = "u1",
                conversationId = "c1",
                role = "user",
                content = "How are you?",
                engineMode = "user_input",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = now,
                updatedAtMillis = now
            ),
            com.example.data.local.LocalMessageEntity(
                id = "a_1",
                userId = "u1",
                conversationId = "c1",
                role = "assistant",
                content = "I am doing great, thanks for asking!",
                engineMode = "Standard",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = now + 50L,
                updatedAtMillis = now + 50L
            )
        )
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = "c1",
                    messages = messages,
                    pendingAttachments = emptyList(),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u1"),
                    isOnline = false,
                    isGenerating = false,
                    generationStatus = "",
                    streamingContent = "",
                    errorBanner = null,
                    onDismissError = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onSendMessage = {},
                    onStopGeneration = {},
                    onRegenerate = {},
                    onRetryFailed = {},
                    onBeginEditMessage = {},
                    onCancelEdit = {},
                    onAttachUri = { _, _ -> },
                    onRemoveAttachment = {},
                    onRenameConversation = { _, _ -> },
                    onTogglePin = {},
                    onToggleArchive = {},
                    onDeleteConversation = {},
                    onExportConversation = { "" },
                    onOpenAgent = {},
                    onOpenKnowledge = {},
                    onOpenSettings = {},
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithTag("new_chat_button").assertDoesNotExist()
        composeRule.onNodeWithText("JASPER").assertDoesNotExist()
        composeRule.onNodeWithText("Jasper").assertDoesNotExist()
        composeRule.onNodeWithText("You're offline. Using local AI.", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("How are you?").assertIsDisplayed()
        composeRule.onNodeWithText("I am doing great, thanks for asking!").assertIsDisplayed()
    }

    @Test
    fun `splash screen launches directly into video animation on initial frame`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            JasperTheme {
                JasperSplashScreen(onFinished = {})
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("jasper_loading_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_video_surface").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_stage1_logo").assertDoesNotExist()
    }
}
