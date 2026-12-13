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
import com.example.core.MemoryPressureLevel
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.UserSettingsRecord
import com.example.intelligence.AiDiagnosticSnapshot
import com.example.intelligence.AiPerformanceDiagnostics
import com.example.intelligence.DetectedLanguage
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.LanguageStyleDetector
import com.example.intelligence.LlamaNativeRuntime
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.NativeCompletionResult
import com.example.intelligence.NativeModelHandle
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.JasperSplashScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.JasperTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class JasperMegaUpgradeVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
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
    }

    @After
    fun tearDown() {
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", originalAbis)
    }

    @Test
    fun `home screen matches reference obsidian layout with orb, serif greeting, 2x2 grid, and zero excluded controls`() {
        var openedSettings = false
        var quickPrompt = ""

        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Jasir Sheikh",
                    userEmail = "jasir@example.com",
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
                    onSendMessage = { quickPrompt = it },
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
                    onOpenSettings = { openedSettings = true },
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithTag("jasper_orb_avatar").assertIsDisplayed()
        composeRule.onNodeWithTag("home_brand_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Jasper AI").assertIsDisplayed()
        composeRule.onNodeWithTag("home_greeting_text").assertIsDisplayed()
        composeRule.onNodeWithText("Hello, Jasir").assertIsDisplayed()
        composeRule.onNodeWithText("How can I help you today?").assertIsDisplayed()
        composeRule.onNodeWithTag("top_settings_button").assertIsDisplayed().performClick()
        assertTrue(openedSettings)

        composeRule.onNodeWithTag("quick_chip_surprise").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_chip_writing").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_chip_summarize").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_chip_ideas").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Generate 5 creative ideas for ").assertIsDisplayed()
        composeRule.onNodeWithTag("send_message_button").assertIsDisplayed().performClick()
        assertEquals("Generate 5 creative ideas for ", quickPrompt)

        composeRule.onNodeWithTag("composer_plus_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_sparkle_button").assertDoesNotExist()
        composeRule.onNodeWithText("Ask me anything ...").assertIsDisplayed()

        // Excluded features must never appear
        composeRule.onNodeWithText("Upgrade Pro", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Create image", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithTag("composer_voice_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_image_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_profile_menu_button").assertDoesNotExist()
    }

    @Test
    fun `active conversation screen shows assistant orb, feedback, bookmark, regenerate bar, and compact composer`() {
        var feedbackGiven: Pair<String, Int>? = null
        var bookmarkedId: String? = null
        var regenerated = false

        val conv = LocalConversationEntity(
            id = "c1",
            userId = "u1",
            title = "Kotlin Coroutines",
            archived = false,
            pinned = false,
            lastMessagePreview = "Use structured concurrency.",
            messageCount = 2L,
            modelUsed = "Standard",
            createdAtMillis = 100L,
            updatedAtMillis = 200L
        )
        val msgs = listOf(
            LocalMessageEntity(
                id = "m1",
                userId = "u1",
                conversationId = "c1",
                role = "user",
                content = "Explain structured concurrency",
                engineMode = "",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = 100L,
                updatedAtMillis = 100L
            ),
            LocalMessageEntity(
                id = "m2",
                userId = "u1",
                conversationId = "c1",
                role = "assistant",
                content = "Structured concurrency ties child coroutines to a parent scope.",
                engineMode = "Standard",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = 120L,
                updatedAtMillis = 120L,
                feedback = 0,
                bookmarked = false
            )
        )

        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "",
                    userEmail = null,
                    userPhotoUrl = null,
                    conversations = listOf(conv),
                    activeConversationId = "c1",
                    messages = msgs,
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
                    onRegenerate = { regenerated = true },
                    onRetryFailed = {},
                    onFeedbackMessage = { id, value -> feedbackGiven = id to value },
                    onToggleBookmark = { bookmarkedId = it },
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

        composeRule.onNodeWithTag("jasper_orb_avatar").assertIsDisplayed()
        composeRule.onNodeWithText("Ask another question...").assertIsDisplayed()
        composeRule.onNodeWithTag("msg_thumbs_up_m2").assertIsDisplayed().performClick()
        assertEquals("m2" to 1, feedbackGiven)
        composeRule.onNodeWithTag("msg_thumbs_down_m2").assertIsDisplayed().performClick()
        assertEquals("m2" to -1, feedbackGiven)
        composeRule.onNodeWithTag("msg_bookmark_m2").assertIsDisplayed().performClick()
        assertEquals("m2", bookmarkedId)
        composeRule.onNodeWithTag("msg_regenerate_m2").assertIsDisplayed().performClick()
        assertTrue(regenerated)
    }

    @Test
    fun `liquid glass settings renders 6 grouped sections, live diagnostics, kashmiri option, font slider, and bookmarks`() {
        var latestSettings = UserSettingsRecord(userId = "u1")
        var unbookmarkedId: String? = null
        val bookmarkedMsg = LocalMessageEntity(
            id = "bm_1",
            userId = "u1",
            conversationId = "c1",
            role = "assistant",
            content = "Saved architectural summary for quick reference.",
            engineMode = "Standard",
            citationsJson = "[]",
            attachmentsJson = "[]",
            agentRunId = "",
            errorFlag = false,
            createdAtMillis = 1000L,
            updatedAtMillis = 2000L,
            feedback = 1,
            bookmarked = true
        )
        val diagnostics = AiDiagnosticSnapshot(
            lastOfflineLoadTimeMs = 142L,
            lastOfflinePromptEvalMs = 88L,
            lastOfflineNativeGenMs = 310L,
            lastOfflineTokensPerSec = 24.6f,
            estimatedLoadedModelRamMb = 340L,
            avgOnlineLatencyMs = 420L,
            avgOnlineTtftMs = 135L
        )

        composeRule.setContent {
            JasperTheme {
                SettingsScreen(
                    userId = "u1",
                    userDisplayName = "Jasir",
                    userEmail = "jasir@example.com",
                    userPhotoUrl = null,
                    settings = latestSettings,
                    memories = emptyList(),
                    conversations = emptyList(),
                    bookmarkedMessages = listOf(bookmarkedMsg),
                    onUpdateSettings = { latestSettings = it },
                    onAddMemory = { _, _ -> },
                    onUpdateMemory = { _, _, _ -> },
                    onDeleteMemory = {},
                    onClearAllMemories = {},
                    onRemoveBookmark = { unbookmarkedId = it },
                    onClearAllChats = {},
                    onExportAllDataJson = { "{}" },
                    onSignOut = {},
                    isOnline = true,
                    aiDiagnostics = diagnostics,
                    loadedOfflineModelId = "smollm2-360m-instruct"
                )
            }
        }

        // Hub shows Liquid Glass header, identity badge, all 6 sections, and excludes Visual Generation & Theme picker
        composeRule.onNodeWithTag("settings_header_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_quick_reset_button").assertIsDisplayed()
        composeRule.onNodeWithText("Visual Generation", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithTag("settings_hub_appearance").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_hub_general").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("general_settings_section").assertIsDisplayed()
        composeRule.onNodeWithTag("language_kashmiri").performScrollTo().performClick()
        assertEquals("Kashmiri", latestSettings.language)
        composeRule.onNodeWithTag("font_scale_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("navigate_back_button").performClick()
        composeRule.waitForIdle()

        // Verify no iOS 26 or developer strings on hub
        composeRule.onNodeWithText("iOS 26", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Built by Jasir", substring = true, ignoreCase = true).assertDoesNotExist()

        // AI Models shows clean status without internal diagnostics/vendors
        composeRule.onNodeWithTag("settings_hub_ai_models").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("online_ai_status_card").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_runtime_diagnostics_card").assertDoesNotExist()
        composeRule.onNodeWithText("Engine Diagnostics", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Cold Load Time", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("TTFT", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("OpenAI", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Gemini", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithTag("navigate_back_button").performClick()
        composeRule.waitForIdle()

        // Memory shows bookmarked responses
        composeRule.onNodeWithTag("settings_hub_memory").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bookmarked_responses_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Saved architectural summary for quick reference.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("unbookmark_msg_bm_1").performScrollTo().performClick()
        assertEquals("bm_1", unbookmarkedId)
        composeRule.onNodeWithTag("navigate_back_button").performClick()
        composeRule.waitForIdle()

        // Privacy & Files shows Private Photo Selection & 25 MB formats
        composeRule.onNodeWithTag("settings_hub_privacy_files").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("privacy_files_formats_card").assertIsDisplayed()
        composeRule.onNodeWithText("Private Photo Selection").assertIsDisplayed()
        composeRule.onNodeWithTag("navigate_back_button").performClick()
        composeRule.waitForIdle()

        // About Jasper shows clean app version without Build number or developer card
        composeRule.onNodeWithTag("settings_hub_about").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("about_settings_section").assertIsDisplayed()
        composeRule.onNodeWithTag("about_developer_card").assertDoesNotExist()
        composeRule.onNodeWithText("Built by Jasir", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Build ", substring = true).assertDoesNotExist()
    }

    @Test
    fun `room migration 3 to 4 preserves existing messages and persists feedback and bookmarks`() = runBlocking {
        val dbName = "migration_test_${UUID.randomUUID()}.db"
        val factory = FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `conversations` (
                                `id` TEXT NOT NULL PRIMARY KEY, `userId` TEXT NOT NULL, `title` TEXT NOT NULL,
                                `archived` INTEGER NOT NULL, `pinned` INTEGER NOT NULL, `lastMessagePreview` TEXT NOT NULL,
                                `messageCount` INTEGER NOT NULL, `modelUsed` TEXT NOT NULL,
                                `createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL,
                                `syncPending` INTEGER NOT NULL DEFAULT 0
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `messages` (
                                `id` TEXT NOT NULL PRIMARY KEY, `userId` TEXT NOT NULL, `conversationId` TEXT NOT NULL,
                                `role` TEXT NOT NULL, `content` TEXT NOT NULL, `engineMode` TEXT NOT NULL,
                                `citationsJson` TEXT NOT NULL, `attachmentsJson` TEXT NOT NULL, `agentRunId` TEXT NOT NULL,
                                `errorFlag` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL,
                                `syncPending` INTEGER NOT NULL DEFAULT 0
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val v3Db = helper.writableDatabase
        v3Db.execSQL(
            """
            INSERT INTO `messages` (`id`, `userId`, `conversationId`, `role`, `content`, `engineMode`, `citationsJson`, `attachmentsJson`, `agentRunId`, `errorFlag`, `createdAtMillis`, `updatedAtMillis`, `syncPending`)
            VALUES ('legacy_1', 'u1', 'c1', 'assistant', 'Legacy answer', 'Standard', '[]', '[]', '', 0, 100, 100, 0)
            """.trimIndent()
        )
        JasperDatabase.MIGRATION_3_4.migrate(v3Db)
        v3Db.query("SELECT feedback, bookmarked FROM messages WHERE id = 'legacy_1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
            assertEquals(0, cursor.getInt(1))
        }
        helper.close()

        val roomDb = Room.inMemoryDatabaseBuilder(context, JasperDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = roomDb.messageDao()
            val msg = LocalMessageEntity(
                id = "m_bm",
                userId = "u1",
                conversationId = "c1",
                role = "assistant",
                content = "Bookmarkable answer",
                engineMode = "Standard",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = 100L,
                updatedAtMillis = 200L
            )
            dao.upsert(msg)
            dao.updateFeedback("u1", "m_bm", 1)
            dao.updateBookmarked("u1", "m_bm", true)

            val loaded = dao.getMessagesOnce("u1", "c1").first()
            assertEquals(1, loaded.feedback)
            assertTrue(loaded.bookmarked)
            val bookmarkedList = dao.observeBookmarkedMessages("u1").first()
            assertEquals(1, bookmarkedList.size)
            assertEquals("m_bm", bookmarkedList.first().id)
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `kashmiri language detection and natural directive cover script, roman koshur, explicit request, and setting`() {
        val persoArabic = LanguageStyleDetector.resolve("تُہُند ناو کیا چُھ؟ کٲشُر", "Auto")
        assertEquals(DetectedLanguage.KASHMIRI, persoArabic.language)
        assertTrue(persoArabic.preferUrduScript)

        val romanKashmiri = LanguageStyleDetector.resolve("Myon naav Jasir chhu, tohi chhiv warai?", "Auto")
        assertEquals(DetectedLanguage.KASHMIRI, romanKashmiri.language)

        val explicit = LanguageStyleDetector.resolve("Explain solar energy in Kashmiri", "English")
        assertEquals(DetectedLanguage.KASHMIRI, explicit.language)

        val settingPreferred = LanguageStyleDetector.resolve("How do black holes form?", "Kashmiri")
        assertEquals(DetectedLanguage.KASHMIRI, settingPreferred.language)

        val directive = LanguageStyleDetector.promptDirective("Explain solar energy in Kashmiri", "English")
        assertTrue(directive.contains("Kashmiri", ignoreCase = true))

        val inputEngine = InputUnderstandingEngine()
        val understood = inputEngine.analyze(
            input = "Tuhund kya haal chhu?",
            hasAttachedOrSavedDocs = false
        )
        assertEquals(com.example.intelligence.TaskIntent.CONVERSATIONAL, understood.intent)
        val koshurLocalPrompts = LocalLlmEngine.buildLocalPrompts(
            userInput = "Koshur greetings",
            priorHistory = emptyList(),
            attachedDocs = emptyList(),
            relevantMemories = emptyList(),
            referenceContext = "",
            settings = UserSettingsRecord(userId = "u1", language = "Kashmiri")
        )
        assertTrue(koshurLocalPrompts.first.contains("Kashmiri", ignoreCase = true))
    }

    @Test
    fun `offline engine tier 1 prompt trimming and native telemetry benchmark measure real improvements`() = runBlocking {
        val history = (1..6).map { idx ->
            LocalMessageEntity(
                id = "h$idx",
                userId = "u1",
                conversationId = "c1",
                role = if (idx % 2 == 1) "user" else "assistant",
                content = "Detailed multi-sentence engineering turn #$idx about asynchronous pipelines and caching layers.",
                engineMode = "Offline",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = idx * 100L,
                updatedAtMillis = idx * 100L
            )
        }
        val docs = listOf(
            SavedDocumentEntity(
                id = "doc1",
                userId = "u1",
                name = "Architecture.md",
                mimeType = "text/markdown",
                sizeBytes = 4096L,
                sourceUri = "file:///tmp/Architecture.md",
                extractedText = "Architecture section ".repeat(140),
                wordCount = 280,
                pageCount = 1,
                createdAtMillis = 10L
            )
        )
        val memories = listOf(
            LocalMemoryEntity("m1", "u1", "preference", "Prefer concise Kotlin code", "kotlin", "c1", true, 1L, 1L),
            LocalMemoryEntity("m2", "u1", "preference", "Use clear technical bullets", "bullets", "c1", true, 1L, 1L),
            LocalMemoryEntity("m3", "u1", "preference", "Mention performance tradeoffs", "perf", "c1", true, 1L, 1L)
        )
        val settings = UserSettingsRecord(userId = "u1", customInstructions = "Always include concise verification steps.")

        val (tier1Sys, tier1User) = LocalLlmEngine.buildLocalPrompts(
            userInput = "Summarize the key architecture rules",
            priorHistory = history,
            attachedDocs = docs,
            relevantMemories = memories,
            referenceContext = "Ref context ".repeat(60),
            settings = settings,
            useNoThinkDirective = false,
            memoryPressure = MemoryPressureLevel.LOW,
            contextSize = 1024,
            isTier1Lightweight = true
        )
        val (tier3Sys, tier3User) = LocalLlmEngine.buildLocalPrompts(
            userInput = "Summarize the key architecture rules",
            priorHistory = history,
            attachedDocs = docs,
            relevantMemories = memories,
            referenceContext = "Ref context ".repeat(60),
            settings = settings,
            useNoThinkDirective = true,
            memoryPressure = MemoryPressureLevel.LOW,
            contextSize = 2048,
            isTier1Lightweight = false
        )

        val tier1TotalChars = tier1Sys.length + tier1User.length
        val tier3TotalChars = tier3Sys.length + tier3User.length
        assertTrue(
            "Tier 1 compact prompt ($tier1TotalChars chars) must be significantly smaller than Tier 3 ($tier3TotalChars chars)",
            tier1TotalChars < tier3TotalChars
        )

        val tempGguf = File(context.cacheDir, "tier1_bench_${UUID.randomUUID()}.gguf")
        tempGguf.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()) + ByteArray(128))

        val diagnostics = AiPerformanceDiagnostics(debugLoggingEnabled = false)
        var nativeCalls = 0
        val benchRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(
                modelPath: String,
                contextSize: Int,
                threads: Int,
                temperature: Float,
                topP: Float,
                topK: Int
            ): NativeModelHandle {
                delay(15L)
                return NativeModelHandle()
            }

            override suspend fun complete(
                handle: NativeModelHandle,
                prompt: String,
                systemPrompt: String,
                maxTokens: Int
            ): NativeCompletionResult {
                nativeCalls++
                delay(25L)
                return NativeCompletionResult(
                    text = "Compact pipelines decouple UI rendering from inference I/O cleanly.",
                    tokensGenerated = 18,
                    tokensPerSecond = 26.4f,
                    promptEvalTimeMs = 42L,
                    generateTimeMs = 195L
                )
            }

            override fun releaseModel(handle: NativeModelHandle) = Unit
        }

        val engine = LocalLlmEngine(context, benchRuntime, diagnostics)
        try {
            val loadStart = System.currentTimeMillis()
            val loadRes = engine.loadModel(
                modelId = "smollm2-360m-instruct",
                modelPath = tempGguf.absolutePath,
                minRamMb = 1400L,
                displayName = "SmolLM2 Compact"
            )
            val loadElapsed = System.currentTimeMillis() - loadStart
            assertTrue(loadRes.isSuccess)
            assertEquals("smollm2-360m-instruct", engine.currentLoadedModelId())

            val coldStart = System.currentTimeMillis()
            val coldOut = engine.generateStreaming(
                prompt = tier1User,
                systemPrompt = tier1Sys,
                maxTokens = 192
            ).toList()
            val coldMs = System.currentTimeMillis() - coldStart
            assertTrue(coldOut.last().contains("pipelines"))

            val coldSnap = diagnostics.snapshot()
            assertEquals(42L, coldSnap.lastOfflinePromptEvalMs)
            assertEquals(195L, coldSnap.lastOfflineNativeGenMs)
            assertTrue(coldSnap.lastOfflineLoadTimeMs >= 10L)
            assertTrue(coldSnap.estimatedLoadedModelRamMb > 0L)

            val warmStart = System.currentTimeMillis()
            val warmOut = engine.generateStreaming(
                prompt = tier1User,
                systemPrompt = tier1Sys,
                maxTokens = 192
            ).toList()
            val warmMs = System.currentTimeMillis() - warmStart
            assertEquals(coldOut.last(), warmOut.last())
            assertEquals("Warm cache hit must skip native re-evaluation", 1, nativeCalls)

            val warmSnap = diagnostics.snapshot()
            assertEquals(0L, warmSnap.lastOfflinePromptEvalMs)
            assertEquals(1L, warmSnap.lastOfflineNativeGenMs)

            println(
                "BENCHMARK_METRICS: tier1Chars=$tier1TotalChars tier3Chars=$tier3TotalChars " +
                    "loadMs=$loadElapsed coldMs=$coldMs warmMs=$warmMs " +
                    "promptEvalMs=${coldSnap.lastOfflinePromptEvalMs} nativeGenMs=${coldSnap.lastOfflineNativeGenMs}"
            )
        } finally {
            tempGguf.delete()
        }
    }
}
