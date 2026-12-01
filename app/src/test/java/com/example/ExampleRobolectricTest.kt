package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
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
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.JasperSplashScreen
import com.example.ui.screens.OnboardingScreen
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
    fun `auth screen displays clean welcome branding and Continue with Google CTA`() {
        composeRule.setContent {
            JasperTheme {
                AuthScreen(onAuthSuccess = {})
            }
        }
        composeRule.onNodeWithText("Meet Jasper").assertIsDisplayed()
        composeRule.onNodeWithText("Your assistant for questions, ideas, learning and everyday tasks.").assertIsDisplayed()
        composeRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed()
        composeRule.onNodeWithText("Private & Account-Isolated").assertDoesNotExist()
        composeRule.onNodeWithText("No paid AI API key required").assertDoesNotExist()
        composeRule.onNodeWithText("CloudFirestore", substring = true).assertDoesNotExist()
    }

    @Test
    fun `onboarding screen displays first slide and skip CTA`() {
        composeRule.setContent {
            JasperTheme {
                OnboardingScreen(
                    onComplete = {},
                    onOpenModelsAfterOnboarding = {}
                )
            }
        }
        composeRule.onNodeWithText("Meet Jasper").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_skip_button").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_next_button").assertIsDisplayed()
    }

    @Test
    fun `settings screen shows memory manager, notifications controls, and obsidian crimson theme`() {
        var latestNotifPrefs: NotificationPreferences? = null
        composeRule.setContent {
            JasperTheme {
                SettingsScreen(
                    userId = "user_1234567890",
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "user_1234567890"),
                    notificationPreferences = NotificationPreferences(notificationsEnabled = true),
                    memories = emptyList(),
                    availableTools = emptyList(),
                    errorRecords = emptyList(),
                    onUpdateSettings = {},
                    onUpdateNotificationPreferences = { latestNotifPrefs = it },
                    onAddMemory = { _, _ -> },
                    onUpdateMemory = { _, _, _ -> },
                    onDeleteMemory = {},
                    onClearAllMemories = {},
                    onClearAllChats = {},
                    onExportAllDataJson = { "{}" },
                    onReopenOnboarding = {},
                    onOpenModels = {},
                    onSignOut = {}
                )
            }
        }
        composeRule.onNodeWithText("Ada Lovelace").assertIsDisplayed()
        composeRule.onNodeWithTag("sign_out_button").assertIsDisplayed()
        composeRule.onNodeWithTag("open_memory_manager").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("Notifications"))
        composeRule.onNodeWithTag("switch_notifications_master").performClick()
        composeRule.waitForIdle()
        assertEquals(false, latestNotifPrefs?.notificationsEnabled)
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("Obsidian & Crimson Signature Theme"))
        composeRule.onNodeWithText("Obsidian & Crimson Signature Theme").assertIsDisplayed()
    }

    @Test
    fun `animated splash screen displays logo and branding`() {
        composeRule.setContent {
            JasperTheme {
                JasperSplashScreen(onFinished = {})
            }
        }
        composeRule.onNodeWithTag("jasper_loading_screen").assertIsDisplayed()
        composeRule.onNodeWithText("JASPER").assertIsDisplayed()
    }
}
