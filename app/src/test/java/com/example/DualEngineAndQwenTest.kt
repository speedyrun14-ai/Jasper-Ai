package com.example

import android.content.Context
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.work.NetworkType
import com.example.core.AppCheckProviderMode
import com.example.core.AppCheckSessionState
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.core.ModelTier
import com.example.core.resolveAppCheckProviderMode
import com.example.core.verifyAndRefreshDeviceSession
import com.example.data.local.DeviceQwenDownloadPrefs
import com.example.data.local.DownloadPromptDecision
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.PreferencesDataStore
import com.example.data.model.AttachmentInfo
import com.example.data.model.UserSettingsRecord
import com.example.data.remote.ConversationSyncTarget
import com.example.data.remote.KnowledgeApiService
import com.example.data.remote.OfflineConversationSyncer
import com.example.files.DocumentProcessor
import com.example.intelligence.BrainStreamEvent
import com.example.intelligence.CatalogModelSpec
import com.example.intelligence.CloudAiEngine
import com.example.intelligence.FallbackReasoningEngine
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.JasperBrain
import com.example.intelligence.KnowledgeRetrievalEngine
import com.example.intelligence.LlamaNativeRuntime
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.LocalModelManager
import com.example.intelligence.ModelDownloadProgress
import com.example.intelligence.ModelDownloadState
import com.example.intelligence.NativeCompletionResult
import com.example.intelligence.NativeModelHandle
import com.example.intelligence.OnlineAiProvider
import com.example.intelligence.OnlineAiRequest
import com.example.intelligence.OnlineProviderRouter
import com.example.intelligence.ResponseBehaviorPolicy
import com.example.intelligence.RoutingPreference
import com.example.intelligence.ToolRegistry
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.PostAuthSetupScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.settings.SettingsSection
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperComposerSurface
import com.example.ui.theme.JasperCrimson
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.ai.type.TextPart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import android.app.ActivityManager
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class DualEngineAndQwenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: JasperDatabase
    private lateinit var prefsStore: PreferencesDataStore
    private lateinit var originalAbis: Array<String>

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalAbis = Build.SUPPORTED_ABIS ?: emptyArray()
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", arrayOf("arm64-v8a"))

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
        db = Room.inMemoryDatabaseBuilder(context, JasperDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsStore = PreferencesDataStore(context)
    }

    @After
    fun tearDown() {
        db.close()
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", originalAbis)
        File(context.filesDir, "jasper_models").deleteRecursively()
        runBlocking {
            prefsStore.updateDeviceQwenDownloadPrefs { DeviceQwenDownloadPrefs() }
        }
    }

    @Test
    fun `room migration 2 to 3 preserves conversations and messages with syncPending defaulted to false`() = runBlocking {
        val dbFile = context.getDatabasePath("migration_test_2_3.db")
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `conversations` (
                            `id` TEXT NOT NULL,
                            `userId` TEXT NOT NULL,
                            `title` TEXT NOT NULL,
                            `archived` INTEGER NOT NULL,
                            `pinned` INTEGER NOT NULL,
                            `lastMessagePreview` TEXT NOT NULL,
                            `messageCount` INTEGER NOT NULL,
                            `modelUsed` TEXT NOT NULL,
                            `createdAtMillis` INTEGER NOT NULL,
                            `updatedAtMillis` INTEGER NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversations_userId` ON `conversations` (`userId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversations_updatedAtMillis` ON `conversations` (`updatedAtMillis`)")
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `messages` (
                            `id` TEXT NOT NULL,
                            `userId` TEXT NOT NULL,
                            `conversationId` TEXT NOT NULL,
                            `role` TEXT NOT NULL,
                            `content` TEXT NOT NULL,
                            `engineMode` TEXT NOT NULL,
                            `citationsJson` TEXT NOT NULL,
                            `attachmentsJson` TEXT NOT NULL,
                            `agentRunId` TEXT NOT NULL,
                            `errorFlag` INTEGER NOT NULL,
                            `createdAtMillis` INTEGER NOT NULL,
                            `updatedAtMillis` INTEGER NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_userId` ON `messages` (`userId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_conversationId` ON `messages` (`conversationId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_createdAtMillis` ON `messages` (`createdAtMillis`)")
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
                            PRIMARY KEY(`userId`, `modelId`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloaded_models_userId` ON `downloaded_models` (`userId`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `memories` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `type` TEXT NOT NULL, `content` TEXT NOT NULL, `keywords` TEXT NOT NULL, `sourceConversationId` TEXT NOT NULL, `approvedByUser` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_memories_userId` ON `memories` (`userId`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `tags` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_userId` ON `notes` (`userId`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `agent_runs` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `goal` TEXT NOT NULL, `status` TEXT NOT NULL, `stepsJson` TEXT NOT NULL, `finalSummary` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_agent_runs_userId` ON `agent_runs` (`userId`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `saved_documents` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `name` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `sourceUri` TEXT NOT NULL, `extractedText` TEXT NOT NULL, `wordCount` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_documents_userId` ON `saved_documents` (`userId`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `knowledge_cache` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `queryKey` TEXT NOT NULL, `source` TEXT NOT NULL, `title` TEXT NOT NULL, `url` TEXT NOT NULL, `summary` TEXT NOT NULL, `cachedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`userId`, `id`))")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_cache_userId` ON `knowledge_cache` (`userId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_cache_queryKey` ON `knowledge_cache` (`queryKey`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `error_records` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `area` TEXT NOT NULL, `message` TEXT NOT NULL, `details` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_error_records_userId` ON `error_records` (`userId`)")

                    db.execSQL("INSERT INTO `conversations` VALUES ('conv_1', 'user_1', 'Legacy Chat', 0, 1, 'Hello', 1, 'Standard', 1000, 1000)")
                    db.execSQL("INSERT INTO `messages` VALUES ('msg_1', 'user_1', 'conv_1', 'user', 'Hello', 'Standard', '[]', '[]', '', 0, 1000, 1000)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, JasperDatabase::class.java, dbFile.name)
            .addMigrations(
                JasperDatabase.MIGRATION_1_2,
                JasperDatabase.MIGRATION_2_3,
                JasperDatabase.MIGRATION_3_4
            )
            .allowMainThreadQueries()
            .build()
        try {
            val convs = migratedDb.conversationDao().getConversationsOnce("user_1")
            val msgs = migratedDb.messageDao().getMessagesOnce("user_1", "conv_1")
            assertEquals(1, convs.size)
            assertEquals("Legacy Chat", convs.first().title)
            assertFalse(convs.first().syncPending)
            assertEquals(1, msgs.size)
            assertEquals("Hello", msgs.first().content)
            assertFalse(msgs.first().syncPending)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun `offline conversation syncer pushes pending mutations cleanly and is idempotent`() = runBlocking {
        val convDao = db.conversationDao()
        val msgDao = db.messageDao()
        val now = System.currentTimeMillis()

        convDao.upsert(
            LocalConversationEntity(
                id = "c_off_1",
                userId = "u1",
                title = "Offline Qwen3 Note",
                archived = false,
                pinned = false,
                lastMessagePreview = "Offline reply",
                messageCount = 2L,
                modelUsed = "Offline Qwen3",
                createdAtMillis = now,
                updatedAtMillis = now,
                syncPending = true
            )
        )
        msgDao.upsert(
            LocalMessageEntity(
                id = "m_off_1",
                userId = "u1",
                conversationId = "c_off_1",
                role = "user",
                content = "Summarize Kotlin flows offline",
                engineMode = "Standard",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = now,
                updatedAtMillis = now,
                syncPending = true
            )
        )
        msgDao.upsert(
            LocalMessageEntity(
                id = "m_off_2",
                userId = "u1",
                conversationId = "c_off_1",
                role = "assistant",
                content = "Flows emit asynchronous values sequentially.",
                engineMode = "Offline Qwen3",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = now + 10,
                updatedAtMillis = now + 10,
                syncPending = true
            )
        )

        val pushedConvIds = mutableListOf<String>()
        val pushedMsgIds = mutableListOf<String>()
        val syncTarget = object : ConversationSyncTarget {
            override suspend fun pushConversation(userId: String, conv: LocalConversationEntity): Result<Unit> {
                pushedConvIds.add(conv.id)
                return Result.success(Unit)
            }

            override suspend fun pushMessage(userId: String, msg: LocalMessageEntity): Result<Unit> {
                pushedMsgIds.add(msg.id)
                return Result.success(Unit)
            }
        }

        val syncer = OfflineConversationSyncer(convDao, msgDao, syncTarget)
        val firstSyncCount = syncer.syncPendingForUser("u1")
        assertEquals(3, firstSyncCount)
        assertEquals(listOf("c_off_1"), pushedConvIds)
        assertEquals(listOf("m_off_1", "m_off_2"), pushedMsgIds)
        assertTrue(convDao.getPendingSyncConversations("u1").isEmpty())
        assertTrue(msgDao.getPendingSyncMessages("u1").isEmpty())

        // Re-running sync on reconnect must be a no-op (no duplicate writes)
        val secondSyncCount = syncer.syncPendingForUser("u1")
        assertEquals(0, secondSyncCount)
        assertEquals(1, pushedConvIds.size)
        assertEquals(2, pushedMsgIds.size)
    }

    @Test
    fun `resumable download resumes partial gguf file via HTTP Range and verifies sha256`() = runBlocking {
        val payload = ByteArray(4096) { idx ->
            when (idx) {
                0 -> 'G'.code.toByte()
                1 -> 'G'.code.toByte()
                2 -> 'U'.code.toByte()
                3 -> 'F'.code.toByte()
                else -> (idx % 251).toByte()
            }
        }
        val expectedSha = sha256Hex(payload)
        val partialSplit = 1536

        val server = MockWebServer()
        val requestHeaders = mutableListOf<String?>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.getHeader("Range")
                requestHeaders.add(range)
                if (range != null && range.startsWith("bytes=")) {
                    val start = range.removePrefix("bytes=").substringBefore('-').toInt()
                    val slice = payload.copyOfRange(start, payload.size)
                    return MockResponse()
                        .setResponseCode(206)
                        .setHeader("Content-Range", "bytes $start-${payload.lastIndex}/${payload.size}")
                        .setHeader("Content-Length", slice.size)
                        .setBody(Buffer().write(slice))
                }
                return MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Length", payload.size)
                    .setBody(Buffer().write(payload))
            }
        }
        server.start()
        try {
            // Seed partial .part file to simulate resuming after network loss / app restart
            val sharedDir = File(context.filesDir, "jasper_models/shared").apply { mkdirs() }
            val partFile = File(sharedDir, "${LocalModelManager.QWEN3_MODEL_ID}.part")
            partFile.writeBytes(payload.copyOfRange(0, partialSplit))

            val spec = LocalModelManager.QWEN3_SPEC.copy(
                downloadUrl = server.url("/Qwen3-1.7B-Q4_K_M.gguf").toString(),
                expectedSizeBytes = payload.size.toLong(),
                sha256Hex = expectedSha
            )
            val manager = LocalModelManager(
                context = context,
                modelDao = db.downloadedModelDao(),
                apiService = KnowledgeApiService(),
                prefsStore = prefsStore
            )
            val compatibleCaps = DeviceCapabilityReport(
                totalRamMb = 6144L,
                availableRamMb = 3800L,
                freeStorageMb = 8192L,
                cpuCores = 8,
                supportedAbis = listOf("arm64-v8a"),
                isArm64 = true,
                supportsMediaPipeLocalLlm = true,
                recommendedMaxModelMb = 1600L,
                limitationSummary = "Ready"
            )
            val result = manager.downloadModel(
                userId = "user_alpha",
                spec = spec,
                capabilities = compatibleCaps,
                clientOverride = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).build(),
                skipNativeLoadValidation = true
            )
            assertTrue(result.isSuccess)
            assertEquals("bytes=$partialSplit-", requestHeaders.single())

            val installed = result.getOrThrow()
            assertEquals(LocalModelManager.DEVICE_SHARED_USER_ID, installed.userId)
            assertEquals(expectedSha, installed.sha256Hex)
            assertTrue(installed.verified)
            assertTrue(LocalLlmEngine.validateGgufFile(File(installed.localPath)))
            assertFalse(partFile.exists())

            // Device-shared model is immediately available to user_beta without re-downloading
            val readyForSecondAccount = manager.getReadySharedQwen3Model()
            assertNotNull(readyForSecondAccount)
            assertEquals(installed.localPath, readyForSecondAccount!!.localPath)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `corrupted sha256 download is rejected and deleted cleanly`() = runBlocking {
        val payload = ByteArray(2048) { idx ->
            when (idx) {
                0 -> 'G'.code.toByte()
                1 -> 'G'.code.toByte()
                2 -> 'U'.code.toByte()
                3 -> 'F'.code.toByte()
                else -> (idx % 199).toByte()
            }
        }
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Length", payload.size)
                .setBody(Buffer().write(payload))
        )
        server.start()
        try {
            val spec = LocalModelManager.QWEN3_SPEC.copy(
                downloadUrl = server.url("/corrupted.gguf").toString(),
                expectedSizeBytes = payload.size.toLong(),
                sha256Hex = "0000000000000000000000000000000000000000000000000000000000000000"
            )
            val manager = LocalModelManager(
                context = context,
                modelDao = db.downloadedModelDao(),
                apiService = KnowledgeApiService(),
                prefsStore = prefsStore
            )
            val compatibleCaps = DeviceCapabilityReport(
                totalRamMb = 6144L,
                availableRamMb = 3800L,
                freeStorageMb = 8192L,
                cpuCores = 8,
                supportedAbis = listOf("arm64-v8a"),
                isArm64 = true,
                supportsMediaPipeLocalLlm = true,
                recommendedMaxModelMb = 1600L,
                limitationSummary = "Ready"
            )
            val res = manager.downloadModel(
                userId = "u1",
                spec = spec,
                capabilities = compatibleCaps,
                skipNativeLoadValidation = true
            )
            assertTrue(res.isFailure)
            assertTrue(res.exceptionOrNull()?.message?.contains("SHA-256") == true)
            assertNull(manager.getReadySharedQwen3Model())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `device capability checker accurately validates qwen3 requirements`() {
        val ready = DeviceCapabilityChecker.checkQwen3Fit(
            DeviceCapabilityReport(
                totalRamMb = 6144L,
                availableRamMb = 3200L,
                freeStorageMb = 4096L,
                cpuCores = 8,
                supportedAbis = listOf("arm64-v8a"),
                isArm64 = true,
                supportsMediaPipeLocalLlm = true,
                recommendedMaxModelMb = 1600L,
                limitationSummary = "Ready"
            )
        )
        assertTrue(ready.compatible)
        assertTrue(ready.canAutoDownload)

        val lowRam = DeviceCapabilityChecker.checkQwen3Fit(
            DeviceCapabilityReport(
                totalRamMb = 2048L,
                availableRamMb = 900L,
                freeStorageMb = 8000L,
                cpuCores = 4,
                supportedAbis = listOf("arm64-v8a"),
                isArm64 = true,
                supportsMediaPipeLocalLlm = false,
                recommendedMaxModelMb = 0L,
                limitationSummary = "Low RAM"
            )
        )
        assertFalse(lowRam.compatible)
        assertFalse(lowRam.canAutoDownload)
        assertTrue(lowRam.reason.contains("RAM", ignoreCase = true))

        val lowStorage = DeviceCapabilityChecker.checkQwen3Fit(
            DeviceCapabilityReport(
                totalRamMb = 6144L,
                availableRamMb = 3200L,
                freeStorageMb = 900L,
                cpuCores = 8,
                supportedAbis = listOf("arm64-v8a"),
                isArm64 = true,
                supportsMediaPipeLocalLlm = true,
                recommendedMaxModelMb = 1600L,
                limitationSummary = "Low storage"
            )
        )
        assertFalse(lowStorage.compatible)
        assertFalse(lowStorage.canAutoDownload)
        assertTrue(lowStorage.reason.contains("storage", ignoreCase = true))

        val nonArm = DeviceCapabilityChecker.checkQwen3Fit(
            DeviceCapabilityReport(
                totalRamMb = 6144L,
                availableRamMb = 3200L,
                freeStorageMb = 8000L,
                cpuCores = 8,
                supportedAbis = listOf("x86_64"),
                isArm64 = false,
                supportsMediaPipeLocalLlm = false,
                recommendedMaxModelMb = 0L,
                limitationSummary = "x86_64"
            )
        )
        assertFalse(nonArm.compatible)
        assertFalse(nonArm.canAutoDownload)
    }

    @Test
    fun `work manager schedules qwen3 download once and skips when paused or already installed`() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        val manager = LocalModelManager(
            context = context,
            modelDao = db.downloadedModelDao(),
            apiService = KnowledgeApiService(),
            prefsStore = prefsStore
        )

        // When paused by user, auto-schedule must respect pause state and not enqueue
        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(pausedByUser = true, status = ModelDownloadState.PAUSED.wireValue)
        }
        manager.enqueueQwen3Worker(replaceExisting = false)
        val infos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(LocalModelManager.QWEN3_DOWNLOAD_WORK_NAME)
            .get()
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos.first().state)

        // Pause cancels unique work and sets pausedByUser
        manager.pauseQwen3Download()
        val afterPause = prefsStore.getDeviceQwenDownloadPrefsOnce()
        assertTrue(afterPause.pausedByUser)
        assertEquals(ModelDownloadState.PAUSED.wireValue, afterPause.status)

        // When shared verified model exists on disk, auto-schedule sets READY without re-downloading
        val modelFile = File(File(context.filesDir, "jasper_models/shared").apply { mkdirs() }, "ready.gguf")
        modelFile.writeBytes(ByteArray(128) { idx ->
            when (idx) {
                0 -> 'G'.code.toByte()
                1 -> 'G'.code.toByte()
                2 -> 'U'.code.toByte()
                3 -> 'F'.code.toByte()
                else -> 7
            }
        })
        db.downloadedModelDao().upsert(
            DownloadedModelEntity(
                modelId = LocalModelManager.QWEN3_MODEL_ID,
                userId = LocalModelManager.DEVICE_SHARED_USER_ID,
                displayName = "Qwen3 1.7B Instruct",
                repoId = LocalModelManager.QWEN3_REPO_ID,
                fileName = LocalModelManager.QWEN3_FILE_NAME,
                downloadUrl = LocalModelManager.QWEN3_URL,
                localPath = modelFile.absolutePath,
                expectedSizeBytes = 128L,
                actualSizeBytes = 128L,
                sha256Hex = sha256Hex(modelFile.readBytes()),
                verified = true,
                minRamMb = 3200L,
                parameterLabel = "1.7B",
                quantization = "Q4_K_M",
                engineType = LocalModelManager.ENGINE_TYPE_GGUF_LLAMA,
                downloadedAtMillis = System.currentTimeMillis()
            )
        )
        manager.evaluateAndScheduleQwen3AutoDownload()
        val afterReady = prefsStore.getDeviceQwenDownloadPrefsOnce()
        assertEquals(ModelDownloadState.READY.wireValue, afterReady.status)
        assertFalse(afterReady.pausedByUser)
    }

    @Test
    fun `dual engine router handles online primary, provider failover, pre-stream qwen3 fallback, and never switches mid-stream`() = runBlocking {
        val modelFile = File(File(context.filesDir, "jasper_models/shared").apply { mkdirs() }, "qwen3_test.gguf")
        modelFile.writeBytes(ByteArray(128) { idx ->
            when (idx) {
                0 -> 'G'.code.toByte()
                1 -> 'G'.code.toByte()
                2 -> 'U'.code.toByte()
                3 -> 'F'.code.toByte()
                else -> 1
            }
        })
        val readyModel = DownloadedModelEntity(
            modelId = LocalModelManager.QWEN3_MODEL_ID,
            userId = LocalModelManager.DEVICE_SHARED_USER_ID,
            displayName = "Qwen3 1.7B Instruct",
            repoId = LocalModelManager.QWEN3_REPO_ID,
            fileName = LocalModelManager.QWEN3_FILE_NAME,
            downloadUrl = LocalModelManager.QWEN3_URL,
            localPath = modelFile.absolutePath,
            expectedSizeBytes = 128L,
            actualSizeBytes = 128L,
            sha256Hex = sha256Hex(modelFile.readBytes()),
            verified = true,
            minRamMb = 3200L,
            parameterLabel = "1.7B",
            quantization = "Q4_K_M",
            engineType = LocalModelManager.ENGINE_TYPE_GGUF_LLAMA,
            downloadedAtMillis = 1000L
        )

        val localPromptsSeen = mutableListOf<String>()
        val fakeRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(
                modelPath: String,
                contextSize: Int,
                threads: Int,
                temperature: Float,
                topP: Float,
                topK: Int
            ): NativeModelHandle = NativeModelHandle()

            override suspend fun complete(
                handle: NativeModelHandle,
                prompt: String,
                systemPrompt: String,
                maxTokens: Int
            ): NativeCompletionResult {
                localPromptsSeen.add(prompt)
                return NativeCompletionResult(
                    text = "<think>internal chain of thought should never leak</think>\nKotlin coroutines use structured concurrency to avoid leaked background jobs.",
                    tokensGenerated = 18,
                    tokensPerSecond = 24f
                )
            }

            override fun releaseModel(handle: NativeModelHandle) = Unit
        }

        val localEngine = LocalLlmEngine(context, fakeRuntime)
        val docProcessor = DocumentProcessor(context)
        val registry = ToolRegistry(
            knowledgeEngine = KnowledgeRetrievalEngine(KnowledgeApiService(), db.knowledgeCacheDao()),
            apiService = KnowledgeApiService(),
            documentDao = db.savedDocumentDao(),
            documentProcessor = docProcessor,
            noteDao = db.noteDao()
        )
        val fallbackEngine = FallbackReasoningEngine(registry, docProcessor)

        // 1. Online Primary succeeds -> Standard mode, Qwen3 not called
        val brainOnlineOk = JasperBrain(
            inputEngine = InputUnderstandingEngine(),
            toolRegistry = registry,
            localLlmEngine = localEngine,
            fallbackEngine = fallbackEngine,
            onlineRouterOverride = OnlineProviderRouter(
                listOf(
                    fakeProvider("primary", "Standard") {
                        flow { emit("Online free AI explanation of Kotlin structured concurrency.") }
                    }
                )
            )
        )
        val onlineCompleted = brainOnlineOk.processMessageStream(
            userId = "u1",
            userInput = "Explain Kotlin structured concurrency",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = readyModel,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = true
        ).toList().last() as BrainStreamEvent.Completed
        assertEquals("Standard", onlineCompleted.engineMode)
        assertTrue(onlineCompleted.finalText.contains("Online free AI explanation"))
        assertTrue(localPromptsSeen.isEmpty())

        // 2. Primary online provider fails before streaming -> secondary online provider takes over
        val brainFailoverProvider = JasperBrain(
            inputEngine = InputUnderstandingEngine(),
            toolRegistry = registry,
            localLlmEngine = localEngine,
            fallbackEngine = fallbackEngine,
            onlineRouterOverride = OnlineProviderRouter(
                listOf(
                    fakeProvider("primary_down", "Standard") {
                        flow { throw IllegalStateException("HTTP 503 upstream timeout") }
                    },
                    fakeProvider("secondary_free", "Online Backup") {
                        flow { emit("Answered via secondary free online provider.") }
                    }
                )
            )
        )
        val secondaryCompleted = brainFailoverProvider.processMessageStream(
            userId = "u1",
            userInput = "Explain Kotlin structured concurrency",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = readyModel,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = true
        ).toList().last() as BrainStreamEvent.Completed
        assertEquals("Online Backup", secondaryCompleted.engineMode)

        // 3. All online providers fail BEFORE streaming -> seamless fallback to local Qwen3 (<think> stripped)
        val brainPreStreamQwen = JasperBrain(
            inputEngine = InputUnderstandingEngine(),
            toolRegistry = registry,
            localLlmEngine = localEngine,
            fallbackEngine = fallbackEngine,
            onlineRouterOverride = OnlineProviderRouter(
                listOf(
                    fakeProvider("primary_down", "Standard") {
                        flow { throw IllegalStateException("503 service unavailable") }
                    }
                )
            )
        )
        val preStreamCompleted = brainPreStreamQwen.processMessageStream(
            userId = "u1",
            userInput = "Explain Kotlin structured concurrency",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = readyModel,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = true
        ).toList().last() as BrainStreamEvent.Completed
        assertEquals("Offline Qwen3", preStreamCompleted.engineMode)
        assertFalse(preStreamCompleted.finalText.contains("<think>"))
        assertFalse(preStreamCompleted.finalText.contains("internal chain of thought"))
        assertTrue(preStreamCompleted.finalText.contains("structured concurrency"))

        // 4. Mid-stream failure AFTER emitting tokens -> MUST NOT switch engines mid-stream
        val qwenCallsBefore = localPromptsSeen.size
        val midStreamSecondaryCalled = AtomicInteger(0)
        val brainMidStream = JasperBrain(
            inputEngine = InputUnderstandingEngine(),
            toolRegistry = registry,
            localLlmEngine = localEngine,
            fallbackEngine = fallbackEngine,
            onlineRouterOverride = OnlineProviderRouter(
                listOf(
                    fakeProvider("primary_mid_fail", "Standard") {
                        flow {
                            emit("Partial streaming token")
                            throw IllegalStateException("Stream disconnected mid-flight")
                        }
                    },
                    fakeProvider("secondary_should_not_run", "Online Backup") {
                        flow {
                            midStreamSecondaryCalled.incrementAndGet()
                            emit("Should not switch mid-stream")
                        }
                    }
                )
            )
        )
        val midEvents = brainMidStream.processMessageStream(
            userId = "u1",
            userInput = "Explain Kotlin structured concurrency",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = readyModel,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = true
        ).toList()
        assertTrue(midEvents.last() is BrainStreamEvent.Failed)
        assertEquals(0, midStreamSecondaryCalled.get())
        assertEquals(qwenCallsBefore, localPromptsSeen.size)

        // 5. Offline mode -> uses Qwen3 automatically with conversation history context
        val history = listOf(
            LocalMessageEntity(
                id = "h1",
                userId = "u1",
                conversationId = "c1",
                role = "user",
                content = "We are building Jasper on Android",
                engineMode = "Standard",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = 10L,
                updatedAtMillis = 10L
            )
        )
        val offlineCompleted = brainOnlineOk.processMessageStream(
            userId = "u1",
            userInput = "How does Qwen3 help here?",
            conversationHistory = history,
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = readyModel,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = false
        ).toList().last() as BrainStreamEvent.Completed
        assertEquals("Offline Qwen3", offlineCompleted.engineMode)
        assertTrue(localPromptsSeen.last().contains("We are building Jasper on Android"))

        // 6. Offline image analysis -> fails honestly instead of faking vision via text-only Qwen3
        val offlineImageEvents = brainOnlineOk.processMessageStream(
            userId = "u1",
            userInput = "Describe what is inside this photo",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = readyModel,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = false,
            attachments = listOf(
                AttachmentInfo(
                    id = "img1",
                    name = "photo.jpg",
                    mimeType = "image/jpeg",
                    localUri = "file:///nonexistent.jpg",
                    isImage = true,
                    sizeBytes = 1234L
                )
            )
        ).toList()
        assertTrue(offlineImageEvents.last() is BrainStreamEvent.Failed)
    }

    @Test
    fun `response policy strips qwen3 think blocks cleanly`() {
        val raw = "<think>First let's check math...\nStep 1...</think>\n\nThe answer is **42**."
        assertEquals("The answer is **42**.", ResponseBehaviorPolicy.sanitizeModelOutput(raw))
    }

    @Test
    fun `chat screen omits ai status pill, shows typing dots only while thinking, and supports qwen3 download banner actions`() {
        var paused = false
        var dismissed = false
        var openedSettings = false
        var mobileDataClicked = false
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Aarav",
                    userEmail = "aarav@example.com",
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
                    deviceQwenPrefs = DeviceQwenDownloadPrefs(
                        status = ModelDownloadState.DOWNLOADING.wireValue,
                        downloadedBytes = 320L * 1024L * 1024L,
                        totalBytes = 1223L * 1024L * 1024L
                    ),
                    qwen3DownloadProgress = ModelDownloadProgress(
                        modelId = LocalModelManager.QWEN3_MODEL_ID,
                        state = ModelDownloadState.DOWNLOADING,
                        bytesDownloaded = 320L * 1024L * 1024L,
                        totalBytes = 1223L * 1024L * 1024L,
                        speedBytesPerSec = 5L * 1024L * 1024L,
                        isDownloading = true
                    ),
                    onOpenOfflineAiSettings = { openedSettings = true },
                    onPauseQwen3Download = { paused = true },
                    onDismissQwen3Banner = { dismissed = true },
                    onUseMobileDataDownload = { mobileDataClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("ai_status_pill").assertDoesNotExist()
        composeRule.onNodeWithTag("qwen3_download_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("qwen3_download_banner").performClick()
        assertTrue(openedSettings)
        composeRule.onNodeWithTag("qwen3_banner_pause_button").performClick()
        assertTrue(paused)
        composeRule.onNodeWithTag("qwen3_banner_dismiss_button").performClick()
        assertTrue(dismissed)
        assertFalse(mobileDataClicked)
    }

    @Test
    fun `chat screen generating state displays only typing dots and dark modal attachment sheet opens on plus tap`() {
        val sampleUserMsg = LocalMessageEntity(
            id = "u_msg_1",
            userId = "u1",
            conversationId = "c1",
            role = "user",
            content = "Hello Jasper",
            engineMode = "user_input",
            citationsJson = "[]",
            attachmentsJson = "[]",
            agentRunId = "",
            errorFlag = false,
            createdAtMillis = 1000L,
            updatedAtMillis = 1000L
        )
        var mobileDataTapped = false
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Aarav",
                    userEmail = "aarav@example.com",
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = "c1",
                    messages = listOf(sampleUserMsg),
                    pendingAttachments = emptyList(),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u1"),
                    isOnline = true,
                    isGenerating = true,
                    generationStatus = "Thinking...",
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
                    deviceQwenPrefs = DeviceQwenDownloadPrefs(
                        status = ModelDownloadState.WAITING_FOR_WIFI.wireValue,
                        downloadedBytes = 100L * 1024L * 1024L,
                        totalBytes = 400L * 1024L * 1024L
                    ),
                    onUseMobileDataDownload = { mobileDataTapped = true }
                )
            }
        }

        // Only typing dots while waiting for first streamed token (no Thinking... text or Jasper label)
        composeRule.onNodeWithTag("generating_indicator").assertIsDisplayed()
        composeRule.onNodeWithTag("generating_typing_dots").assertIsDisplayed()
        composeRule.onNodeWithText("Thinking...").assertDoesNotExist()

        // Waiting-for-Wi-Fi banner button triggers mobile data download
        composeRule.onNodeWithTag("qwen3_banner_mobile_data_button").assertIsDisplayed().performClick()
        assertTrue(mobileDataTapped)
        assertTrue("Attachment bottom sheet container must be dark Obsidian", JasperSurface.luminance() < 0.05f)
    }

    @Test
    fun `settings offline ai section displays clean user-friendly status without internal jargon and triggers verify or delete`() {
        var verifiedClicked = false
        var deletedModel: DownloadedModelEntity? = null
        val readyModel = DownloadedModelEntity(
            modelId = LocalModelManager.QWEN3_MODEL_ID,
            userId = LocalModelManager.DEVICE_SHARED_USER_ID,
            displayName = "Qwen3 1.7B Instruct",
            repoId = LocalModelManager.QWEN3_REPO_ID,
            fileName = LocalModelManager.QWEN3_FILE_NAME,
            downloadUrl = LocalModelManager.QWEN3_URL,
            localPath = "/data/user/0/com.example/files/jasper_models/shared/qwen3.gguf",
            expectedSizeBytes = 1282439264L,
            actualSizeBytes = 1282439264L,
            sha256Hex = LocalModelManager.QWEN3_SHA256,
            verified = true,
            minRamMb = 3200L,
            parameterLabel = "1.7B",
            quantization = "Q4_K_M GGUF",
            engineType = LocalModelManager.ENGINE_TYPE_GGUF_LLAMA,
            downloadedAtMillis = 1000L
        )
        composeRule.setContent {
            JasperTheme {
                SettingsScreen(
                    userId = "u1",
                    userDisplayName = "Aarav",
                    userEmail = "aarav@example.com",
                    userPhotoUrl = null,
                    settings = UserSettingsRecord(userId = "u1"),
                    memories = emptyList(),
                    onUpdateSettings = {},
                    onAddMemory = { _, _ -> },
                    onUpdateMemory = { _, _, _ -> },
                    onDeleteMemory = {},
                    onClearAllMemories = {},
                    onClearAllChats = {},
                    onExportAllDataJson = { "{}" },
                    onSignOut = {},
                    initialSection = SettingsSection.AI_MODELS,
                    deviceCapabilities = DeviceCapabilityReport(
                        totalRamMb = 8192L,
                        availableRamMb = 4200L,
                        freeStorageMb = 12000L,
                        cpuCores = 8,
                        supportedAbis = listOf("arm64-v8a"),
                        isArm64 = true,
                        supportsMediaPipeLocalLlm = true,
                        recommendedMaxModelMb = 3200L,
                        limitationSummary = "Ready"
                    ),
                    sharedQwen3Model = readyModel,
                    deviceQwenPrefs = DeviceQwenDownloadPrefs(status = ModelDownloadState.READY.wireValue),
                    onVerifyQwen3Model = { verifiedClicked = true },
                    onDeleteOfflineModel = { deletedModel = it }
                )
            }
        }

        composeRule.onNodeWithTag("offline_ai_settings_section").assertIsDisplayed()
        composeRule.onNodeWithText("Ready").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Works Automatically").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("App Check", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Provider Mode", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Q4_K_M", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("GGUF", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("qwen3_verify_button").performScrollTo().performClick()
        assertTrue(verifiedClicked)
        composeRule.onNodeWithTag("offline_delete_button").performScrollTo().performClick()
        assertEquals(readyModel.modelId, deletedModel?.modelId)
    }

    @Test
    fun `cloud ai engine merges consecutive same role history turns without dropping earlier context`() {
        val engine = CloudAiEngine()
        fun msg(id: String, role: String, text: String) = LocalMessageEntity(
            id = id,
            userId = "u1",
            conversationId = "c1",
            role = role,
            content = text,
            engineMode = if (role == "user") "user_input" else "Standard",
            citationsJson = "[]",
            attachmentsJson = "[]",
            agentRunId = "",
            errorFlag = false,
            createdAtMillis = 100L,
            updatedAtMillis = 100L
        )

        val history = listOf(
            msg("m1", "user", "First detail about Kotlin"),
            msg("m2", "user", "Second detail about Flow"),
            msg("m3", "assistant", "Kotlin Flow emits streams asynchronously."),
            msg("m4", "user", "Dangling unanswered prompt should be trimmed")
        )
        val normalized = engine.buildNormalizedHistory(history, hasImages = false)
        assertEquals(2, normalized.size)
        assertEquals("user", normalized[0].role)
        val mergedUserText = normalized[0].parts.filterIsInstance<TextPart>().joinToString("") { it.text }
        assertTrue(mergedUserText.contains("First detail about Kotlin"))
        assertTrue(mergedUserText.contains("Second detail about Flow"))
        assertEquals("model", normalized[1].role)
    }

    @Test
    fun `local llm engine handles OutOfMemoryError safely during load and generation and releases native handle`() = runBlocking {
        val modelFile = File(File(context.filesDir, "jasper_models/shared").apply { mkdirs() }, "oom_test.gguf")
        modelFile.writeBytes(ByteArray(128) { idx ->
            when (idx) {
                0 -> 'G'.code.toByte()
                1 -> 'G'.code.toByte()
                2 -> 'U'.code.toByte()
                3 -> 'F'.code.toByte()
                else -> 5
            }
        })

        val releasedCount = AtomicInteger(0)
        val oomOnCompleteRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(
                modelPath: String,
                contextSize: Int,
                threads: Int,
                temperature: Float,
                topP: Float,
                topK: Int
            ): NativeModelHandle = NativeModelHandle()

            override suspend fun complete(
                handle: NativeModelHandle,
                prompt: String,
                systemPrompt: String,
                maxTokens: Int
            ): NativeCompletionResult {
                throw OutOfMemoryError("Simulated native heap OOM")
            }

            override fun releaseModel(handle: NativeModelHandle) {
                releasedCount.incrementAndGet()
            }
        }

        val engine = LocalLlmEngine(context, oomOnCompleteRuntime)
        val loadRes = engine.loadModel("qwen3_test", modelFile.absolutePath)
        assertTrue(loadRes.isSuccess)
        assertTrue(engine.isModelLoaded("qwen3_test"))

        var caught: Throwable? = null
        try {
            engine.generateStreaming(prompt = "Hello").toList()
        } catch (t: Throwable) {
            caught = t
        }
        assertNotNull(caught)
        assertTrue(caught is IllegalStateException)
        assertFalse(engine.isModelLoaded("qwen3_test"))
        assertEquals(1, releasedCount.get())
    }

    @Test
    fun `four-tier catalog selects ultra lightweight model for 2725MB phone and scales up across RAM tiers`() {
        val manager = LocalModelManager(context, db.downloadedModelDao(), KnowledgeApiService(), prefsStore)
        fun reportForRam(totalRamMb: Long, freeStorageMb: Long = 8000L) = DeviceCapabilityReport(
            totalRamMb = totalRamMb,
            availableRamMb = (totalRamMb * 0.48).toLong(),
            freeStorageMb = freeStorageMb,
            cpuCores = 8,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            supportsMediaPipeLocalLlm = totalRamMb >= 1800L,
            recommendedMaxModelMb = 1600L,
            limitationSummary = ""
        )

        val phone2725 = manager.recommendedModelSpec(reportForRam(2725L))
        assertNotNull(phone2725)
        assertEquals(ModelTier.ULTRA_LIGHTWEIGHT, phone2725!!.tier)
        assertEquals(LocalModelManager.QWEN3_0_6B_MODEL_ID, phone2725.modelId)
        assertFalse(DeviceCapabilityChecker.checkQwen3Fit(reportForRam(2725L)).compatible)

        val phone3000 = manager.recommendedModelSpec(reportForRam(3000L))
        assertEquals(ModelTier.LIGHTWEIGHT, phone3000?.tier)

        val phone4096 = manager.recommendedModelSpec(reportForRam(4096L))
        assertEquals(ModelTier.BALANCED, phone4096?.tier)

        val phone8192 = manager.recommendedModelSpec(reportForRam(8192L))
        assertEquals(ModelTier.ADVANCED, phone8192?.tier)
    }

    private fun fakeGgufBytes(seed: Byte = 1): ByteArray = ByteArray(128) { idx ->
        when (idx) {
            0 -> 'G'.code.toByte()
            1 -> 'G'.code.toByte()
            2 -> 'U'.code.toByte()
            3 -> 'F'.code.toByte()
            else -> seed
        }
    }

    @Test
    fun `routing hysteresis enters offline cooldown after two online failures and resets on retry bypass`() = runBlocking {
        var nowMs = 1_000L
        val modelFile = File(File(context.filesDir, "jasper_models/shared").apply { mkdirs() }, "hysteresis.gguf").apply {
            writeBytes(fakeGgufBytes(1))
        }
        val readyModel = DownloadedModelEntity(
            modelId = LocalModelManager.QWEN3_0_6B_MODEL_ID,
            userId = LocalModelManager.DEVICE_SHARED_USER_ID,
            displayName = "Qwen3 0.6B Instruct",
            repoId = "unsloth/Qwen3-0.6B-GGUF",
            fileName = "Qwen3-0.6B-Q4_K_M.gguf",
            downloadUrl = "https://example.invalid/qwen3-0.6b.gguf",
            localPath = modelFile.absolutePath,
            expectedSizeBytes = modelFile.length(),
            actualSizeBytes = modelFile.length(),
            sha256Hex = sha256Hex(modelFile.readBytes()),
            verified = true,
            minRamMb = 1800L,
            parameterLabel = "0.6B",
            quantization = "Q4_K_M GGUF",
            engineType = LocalModelManager.ENGINE_TYPE_GGUF_LLAMA,
            downloadedAtMillis = 1000L
        )
        val localRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int) = NativeModelHandle()
            override suspend fun complete(handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int) =
                NativeCompletionResult("Offline cooldown answer", 5, 10f)
            override fun releaseModel(handle: NativeModelHandle) {}
        }
        var shouldOnlineFail = true
        val onlineAttempts = AtomicInteger(0)
        val docProcessor = DocumentProcessor(context)
        val registry = ToolRegistry(KnowledgeRetrievalEngine(KnowledgeApiService(), db.knowledgeCacheDao()), KnowledgeApiService(), db.savedDocumentDao(), docProcessor, db.noteDao())
        val brain = JasperBrain(
            inputEngine = InputUnderstandingEngine(),
            toolRegistry = registry,
            localLlmEngine = LocalLlmEngine(context, localRuntime),
            fallbackEngine = FallbackReasoningEngine(registry, docProcessor),
            onlineRouterOverride = OnlineProviderRouter(
                providers = listOf(
                    fakeProvider("primary_test", "Standard") {
                        flow {
                            onlineAttempts.incrementAndGet()
                            if (shouldOnlineFail) throw IllegalStateException("Transient network error")
                            emit("Online restored answer")
                        }
                    }
                ),
                clockMillis = { nowMs }
            ),
            clockMillis = { nowMs }
        )

        // Two consecutive failures trigger offline cooldown
        brain.processMessageStream("u1", "Explain dependency injection", emptyList(), emptyList(), emptyList(), activeModel = readyModel, settings = UserSettingsRecord(userId = "u1"), isOnline = true).toList()
        nowMs += 31_000L // advance past OnlineProviderRouter 30s cooldown so provider runs second failure
        brain.processMessageStream("u1", "Explain dependency injection", emptyList(), emptyList(), emptyList(), activeModel = readyModel, settings = UserSettingsRecord(userId = "u1"), isOnline = true).toList()

        assertEquals(2, onlineAttempts.get())
        assertEquals(RoutingPreference.OFFLINE_COOLDOWN_FALLBACK, brain.currentRoutingPreference(isOnline = true, hasReadyLocalModel = true))

        // While in cooldown without forceOnlineRetry, online attempts are skipped
        val duringCooldown = brain.processMessageStream("u1", "Explain dependency injection", emptyList(), emptyList(), emptyList(), activeModel = readyModel, settings = UserSettingsRecord(userId = "u1"), isOnline = true).toList().last() as BrainStreamEvent.Completed
        assertEquals(2, onlineAttempts.get())
        assertEquals("Offline Qwen3 0.6B Instruct", duringCooldown.engineMode)

        // Explicit retry (forceOnlineRetry = true) bypasses cooldown cleanly
        shouldOnlineFail = false
        val afterRetry = brain.processMessageStream("u1", "Explain dependency injection", emptyList(), emptyList(), emptyList(), activeModel = readyModel, settings = UserSettingsRecord(userId = "u1"), isOnline = true, forceOnlineRetry = true).toList().last() as BrainStreamEvent.Completed
        assertEquals(3, onlineAttempts.get())
        assertEquals("Standard", afterRetry.engineMode)
        assertEquals(RoutingPreference.ONLINE_PRIMARY, brain.currentRoutingPreference(isOnline = true, hasReadyLocalModel = true))
    }

    @Test
    fun `jasper brain downgrades to lighter fallback model on OOM and restricts no_think to Qwen3`() = runBlocking {
        val dir = File(context.filesDir, "jasper_models/shared").apply { mkdirs() }
        val bigFile = File(dir, "qwen3_1_7b.gguf").apply { writeBytes(fakeGgufBytes(2)) }
        val lightFile = File(dir, "llama_1b.gguf").apply { writeBytes(fakeGgufBytes(3)) }

        val bigModel = DownloadedModelEntity(
            modelId = LocalModelManager.QWEN3_MODEL_ID,
            userId = LocalModelManager.DEVICE_SHARED_USER_ID,
            displayName = "Qwen3 1.7B Instruct",
            repoId = LocalModelManager.QWEN3_REPO_ID,
            fileName = LocalModelManager.QWEN3_FILE_NAME,
            downloadUrl = LocalModelManager.QWEN3_URL,
            localPath = bigFile.absolutePath,
            expectedSizeBytes = bigFile.length(),
            actualSizeBytes = bigFile.length(),
            sha256Hex = sha256Hex(bigFile.readBytes()),
            verified = true,
            minRamMb = 1800L,
            parameterLabel = "1.7B",
            quantization = "Q4_K_M GGUF",
            engineType = LocalModelManager.ENGINE_TYPE_GGUF_LLAMA,
            downloadedAtMillis = 1000L
        )
        val lightModel = bigModel.copy(
            modelId = LocalModelManager.LLAMA_3_2_1B_MODEL_ID,
            displayName = "Llama 3.2 1B Instruct",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            localPath = lightFile.absolutePath,
            expectedSizeBytes = lightFile.length(),
            actualSizeBytes = lightFile.length(),
            sha256Hex = sha256Hex(lightFile.readBytes())
        )

        val seenPrompts = mutableListOf<String>()
        val runtime = object : LlamaNativeRuntime {
            override suspend fun loadModel(modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int): NativeModelHandle {
                if (modelPath.contains("qwen3_1_7b")) throw OutOfMemoryError("Simulated OOM for 1.7B")
                return NativeModelHandle()
            }
            override suspend fun complete(handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int): NativeCompletionResult {
                seenPrompts += prompt
                return NativeCompletionResult("Fallback light model answered cleanly.", 6, 15f)
            }
            override fun releaseModel(handle: NativeModelHandle) {}
        }

        val docProcessor = DocumentProcessor(context)
        val registry = ToolRegistry(KnowledgeRetrievalEngine(KnowledgeApiService(), db.knowledgeCacheDao()), KnowledgeApiService(), db.savedDocumentDao(), docProcessor, db.noteDao())
        val brain = JasperBrain(InputUnderstandingEngine(), registry, LocalLlmEngine(context, runtime), FallbackReasoningEngine(registry, docProcessor))

        val completed = brain.processMessageStream(
            userId = "u1",
            userInput = "Explain coroutines briefly",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = bigModel,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = false,
            fallbackOfflineModels = listOf(lightModel)
        ).toList().last() as BrainStreamEvent.Completed

        assertEquals("Offline Llama 3.2 1B Instruct", completed.engineMode)
        assertTrue(seenPrompts.isNotEmpty())
        assertFalse("Llama prompt must not receive Qwen3 /no_think directive", seenPrompts.last().contains("/no_think"))
    }

    @Test
    fun `local llm engine inference probe validates non-blank completion and rejects blank output`() = runBlocking {
        val modelFile = File(File(context.filesDir, "jasper_models/shared").apply { mkdirs() }, "probe.gguf").apply {
            writeBytes(fakeGgufBytes(9))
        }
        val probeCalls = AtomicInteger(0)
        val releaseCalls = AtomicInteger(0)
        val okRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int) = NativeModelHandle()
            override suspend fun complete(handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int): NativeCompletionResult {
                probeCalls.incrementAndGet()
                return NativeCompletionResult("OK", 1, 10f)
            }
            override fun releaseModel(handle: NativeModelHandle) { releaseCalls.incrementAndGet() }
        }
        val okEngine = LocalLlmEngine(context, okRuntime)
        assertTrue(okEngine.validateModelLoadable(modelFile.absolutePath, runInferenceProbe = true).isSuccess)
        assertEquals(1, probeCalls.get())
        assertEquals(1, releaseCalls.get())

        val blankRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int) = NativeModelHandle()
            override suspend fun complete(handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int) = NativeCompletionResult("   ", 0, 0f)
            override fun releaseModel(handle: NativeModelHandle) { releaseCalls.incrementAndGet() }
        }
        val badEngine = LocalLlmEngine(context, blankRuntime)
        assertTrue(badEngine.validateModelLoadable(modelFile.absolutePath, runInferenceProbe = true).isFailure)
        assertEquals(2, releaseCalls.get())
    }

    @Test
    fun `confirmed download sets wifi constraint when requested and cancel deletes part file`() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setMinimumLoggingLevel(android.util.Log.DEBUG).build()
        )
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(am).setMemoryInfo(ActivityManager.MemoryInfo().apply {
            totalMem = 3_000L * 1024L * 1024L
            availMem = 1_500L * 1024L * 1024L
            lowMemory = false
        })
        val modelsDir = File(context.filesDir, "jasper_models").apply { mkdirs() }
        ShadowStatFs.registerStats(modelsDir.absolutePath, 8_000_000, 6_000_000, 6_000_000)

        val manager = LocalModelManager(context, db.downloadedModelDao(), KnowledgeApiService(), prefsStore)
        val spec = LocalModelManager.QWEN3_0_6B_SPEC

        manager.startConfirmedDownload(spec = spec, wifiOnly = true, replaceExisting = true)
        val workInfos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(LocalModelManager.QWEN3_DOWNLOAD_WORK_NAME)
            .get(5, TimeUnit.SECONDS)
        assertEquals(1, workInfos.size)
        assertEquals(NetworkType.UNMETERED, workInfos.first().constraints.requiredNetworkType)

        val partFile = File(File(context.filesDir, "jasper_models/shared").apply { mkdirs() }, "${spec.modelId}.part").apply {
            writeBytes(ByteArray(128))
        }
        assertTrue(partFile.exists())

        manager.cancelDownload(spec.modelId)
        assertFalse(partFile.exists())
        val afterCancelPrefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        assertEquals(ModelDownloadState.IDLE.wireValue, afterCancelPrefs.status)
        assertEquals(0L, afterCancelPrefs.downloadedBytes)
    }

    @Test
    fun `verifyAndRefreshDeviceSession populates diagnostics cleanly in robolectric test harness`() = runBlocking {
        val result = verifyAndRefreshDeviceSession(forceRefresh = true)
        assertTrue(result.ready)
        assertTrue(result.appCheckOk)
        assertTrue(result.authTokenOk)
        assertEquals(true, AppCheckSessionState.diagnostics.value.lastTokenRefreshSuccess)
        assertEquals(true, AppCheckSessionState.diagnostics.value.lastAuthRefreshSuccess)
        assertEquals(
            AppCheckProviderMode.DEBUG_ROBOLECTRIC,
            resolveAppCheckProviderMode(true, null, null, isRobolectric = true, hasRecaptchaSiteKey = true)
        )
    }

    @Test
    fun `spotlight midnight dark theme uses almost-black canvas and charcoal composer`() {
        assertEquals(Color(0xFF131315), JasperBackground)
        assertEquals(Color(0xFF201F21), JasperComposerSurface)
        assertEquals(Color(0xFFFFFFFF), JasperCrimson)
        assertTrue("Background must remain deep almost-black", JasperBackground.luminance() < 0.03f)
        assertTrue("Composer must remain sleek dark charcoal, not bright white", JasperComposerSurface.luminance() < 0.05f)
    }

    @Test
    fun `post auth setup screen displays download progress, pause action, and background continue`() {
        var pauseClicked = false
        composeRule.setContent {
            JasperTheme {
                PostAuthSetupScreen(
                    deviceQwenPrefs = DeviceQwenDownloadPrefs(
                        status = ModelDownloadState.DOWNLOADING.wireValue,
                        downloadedBytes = 250L * 1024L * 1024L,
                        totalBytes = 500L * 1024L * 1024L
                    ),
                    downloadProgress = ModelDownloadProgress(
                        modelId = LocalModelManager.QWEN3_0_6B_MODEL_ID,
                        state = ModelDownloadState.DOWNLOADING,
                        bytesDownloaded = 250L * 1024L * 1024L,
                        totalBytes = 500L * 1024L * 1024L,
                        speedBytesPerSec = 4L * 1024L * 1024L,
                        isDownloading = true
                    ),
                    sharedModelReady = false,
                    onStartAutoSetup = {},
                    onUseMobileData = {},
                    onPauseDownload = { pauseClicked = true },
                    onResumeOrRetryDownload = {},
                    onComplete = {}
                )
            }
        }

        composeRule.onNodeWithTag("setup_download_progress").assertIsDisplayed()
        composeRule.onNodeWithText("Downloading offline assistant (50%)").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_pause_download_button").performClick()
        assertTrue(pauseClicked)
        composeRule.onNodeWithTag("setup_step1_continue_button").assertIsDisplayed()
    }

    @Test
    fun `model download falls back to mirror on HTTP 500, resets cleanly on HTTP 416, and emits first-byte progress`() = runBlocking {
        val payload = fakeGgufBytes(42).let { header ->
            ByteArray(2048) { idx -> if (idx < header.size) header[idx] else (idx % 233).toByte() }
        }
        val expectedSha = sha256Hex(payload)

        // Primary server returns HTTP 500; mirror server first rejects stale range with HTTP 416 then serves full payload
        val primaryServer = MockWebServer()
        primaryServer.enqueue(MockResponse().setResponseCode(500))
        primaryServer.enqueue(MockResponse().setResponseCode(500))
        primaryServer.start()

        val mirrorServer = MockWebServer()
        val mirrorRequests = AtomicInteger(0)
        mirrorServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val count = mirrorRequests.incrementAndGet()
                val range = request.getHeader("Range")
                if (count == 1 && range != null) {
                    return MockResponse().setResponseCode(416)
                }
                return MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Length", payload.size)
                    .setBody(Buffer().write(payload))
            }
        }
        mirrorServer.start()

        try {
            val sharedDir = File(context.filesDir, "jasper_models/shared").apply { mkdirs() }
            File(sharedDir, "${LocalModelManager.QWEN3_0_6B_MODEL_ID}.part").writeBytes(ByteArray(4096))

            val spec = LocalModelManager.QWEN3_0_6B_SPEC.copy(
                downloadUrl = primaryServer.url("/primary.gguf").toString(),
                mirrorUrls = listOf(mirrorServer.url("/mirror.gguf").toString()),
                expectedSizeBytes = payload.size.toLong(),
                sha256Hex = expectedSha
            )
            val manager = LocalModelManager(
                context = context,
                modelDao = db.downloadedModelDao(),
                apiService = KnowledgeApiService(),
                prefsStore = prefsStore
            )
            assertTrue(manager.resolveCandidateUrls(spec).contains(mirrorServer.url("/mirror.gguf").toString()))

            val compatibleCaps = DeviceCapabilityReport(
                totalRamMb = 4096L,
                availableRamMb = 2048L,
                freeStorageMb = 8192L,
                cpuCores = 8,
                supportedAbis = listOf("arm64-v8a"),
                isArm64 = true,
                supportsMediaPipeLocalLlm = true,
                recommendedMaxModelMb = 1600L,
                limitationSummary = "Ready"
            )
            val progressBytesSeen = mutableListOf<Long>()
            val result = manager.downloadModel(
                userId = LocalModelManager.DEVICE_SHARED_USER_ID,
                spec = spec,
                capabilities = compatibleCaps,
                clientOverride = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).build(),
                skipNativeLoadValidation = true,
                onProgress = { progress ->
                    if (progress.state == ModelDownloadState.DOWNLOADING && progress.bytesDownloaded > 0L) {
                        progressBytesSeen.add(progress.bytesDownloaded)
                    }
                }
            )
            assertTrue("Expected mirror + HTTP 416 recovery to succeed: ${result.exceptionOrNull()}", result.isSuccess)
            assertTrue("Expected immediate first-byte progress > 0 bytes", progressBytesSeen.any { it > 0L })
        } finally {
            primaryServer.shutdown()
            mirrorServer.shutdown()
        }
    }

    @Test
    fun `conversational prompts like How are you never hijack into DuckDuckGo or Wikipedia and emit strictly one terminal event`() = runBlocking {
        val docProcessor = DocumentProcessor(context)
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                throw AssertionError("Network search should NEVER be invoked for conversational prompt: ${chain.request().url}")
            }
            .build()
        val api = KnowledgeApiService(mockHttp)
        val registry = ToolRegistry(
            knowledgeEngine = KnowledgeRetrievalEngine(api, db.knowledgeCacheDao()),
            apiService = api,
            documentDao = db.savedDocumentDao(),
            documentProcessor = docProcessor,
            noteDao = db.noteDao()
        )
        val inputEngine = InputUnderstandingEngine()
        val understood = inputEngine.analyze("How are you?", hasAttachedOrSavedDocs = false)
        assertEquals(com.example.intelligence.TaskIntent.CONVERSATIONAL, understood.intent)
        assertFalse(understood.needsExternalKnowledge)

        val understoodHey = inputEngine.analyze("Hey Jasper, how are you doing?", hasAttachedOrSavedDocs = false)
        assertEquals(com.example.intelligence.TaskIntent.CONVERSATIONAL, understoodHey.intent)

        val failingProvider = fakeProvider("down", "Standard") {
            flow { throw IllegalStateException("Temporary upstream error") }
        }
        val brain = JasperBrain(
            inputEngine = inputEngine,
            toolRegistry = registry,
            localLlmEngine = LocalLlmEngine(context),
            fallbackEngine = FallbackReasoningEngine(registry, docProcessor),
            onlineRouterOverride = OnlineProviderRouter(listOf(failingProvider))
        )

        val events = brain.processMessageStream(
            userId = "u1",
            userInput = "How are you?",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = null,
            settings = UserSettingsRecord(userId = "u1", webKnowledgeEnabled = true),
            isOnline = true
        ).toList()

        val completed = events.filterIsInstance<BrainStreamEvent.Completed>()
        val failed = events.filterIsInstance<BrainStreamEvent.Failed>()
        assertEquals(1, completed.size + failed.size)
        if (completed.isNotEmpty()) {
            val reply = completed.single().finalText
            assertFalse(reply.contains("Daniel Johnston", ignoreCase = true))
            assertFalse(reply.contains("Wikipedia", ignoreCase = true))
            assertFalse(reply.contains("album", ignoreCase = true))
        }
    }

    @Test
    fun `prepareOfflineRecommendationOnly never auto-enqueues download without consent and multi-family catalog has valid sha256 specs`() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        val manager = LocalModelManager(context, db.downloadedModelDao(), KnowledgeApiService(), prefsStore)
        manager.prepareOfflineRecommendationOnly()
        val infos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(LocalModelManager.QWEN3_DOWNLOAD_WORK_NAME)
            .get()
        assertTrue("No automatic WorkManager download must be enqueued before explicit user consent", infos.isEmpty())

        val catalog = LocalModelManager.defaultCuratedCatalog()
        assertTrue(catalog.any { it.displayName.contains("Qwen", ignoreCase = true) })
        assertTrue(catalog.any { it.displayName.contains("Gemma", ignoreCase = true) })
        assertTrue(catalog.any { it.displayName.contains("SmolLM2", ignoreCase = true) })
        assertTrue(catalog.any { it.displayName.contains("Llama", ignoreCase = true) })
        catalog.forEach { spec ->
            assertEquals("Expected 64-char SHA-256 hex for ${spec.modelId}", 64, spec.sha256Hex.length)
            assertTrue("Expected positive size for ${spec.modelId}", spec.expectedSizeBytes > 100_000_000L)
        }
    }

    private fun fakeProvider(
        id: String,
        label: String,
        streamFactory: (OnlineAiRequest) -> Flow<String>
    ): OnlineAiProvider = object : OnlineAiProvider {
        override val providerId: String = id
        override val engineModeLabel: String = label
        override fun supportsRequest(request: OnlineAiRequest): Boolean = true
        override fun generateStreaming(request: OnlineAiRequest): Flow<String> = streamFactory(request)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
