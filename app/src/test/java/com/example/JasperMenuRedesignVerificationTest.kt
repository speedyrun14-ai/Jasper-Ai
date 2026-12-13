package com.example

import android.content.Context
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.core.MemoryPressureLevel
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.UserSettingsRecord
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentProcessor
import com.example.intelligence.AiPerformanceDiagnostics
import com.example.intelligence.FreeOnlineSourcesProvider
import com.example.intelligence.KnowledgeRetrievalEngine
import com.example.intelligence.LlamaNativeRuntime
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.NativeCompletionResult
import com.example.intelligence.NativeModelHandle
import com.example.intelligence.OnlineAiRequest
import com.example.intelligence.TaskIntent
import com.example.intelligence.ToolRegistry
import com.example.ui.screens.ChatScreen
import com.example.ui.theme.JasperTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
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
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class JasperMenuRedesignVerificationTest {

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
    fun `redesigned menu drawer renders search, tabs, chat options, workspace links, profile footer, and real actions`() {
        var newChatClicked = false
        var selectedConvId: String? = null
        var pinnedConvId: String? = null
        var openedAgent = false
        var openedKnowledge = false
        var openedSettings = false
        var signedOut = false

        val activeConv = LocalConversationEntity(
            id = "conv_active",
            userId = "u1",
            title = "Quantum Roadmap",
            archived = false,
            pinned = false,
            lastMessagePreview = "Hardware milestones summary",
            messageCount = 4L,
            modelUsed = "Standard",
            createdAtMillis = 1_000L,
            updatedAtMillis = 2_000L
        )
        val archivedConv = LocalConversationEntity(
            id = "conv_archived",
            userId = "u1",
            title = "Old Travel Plan",
            archived = true,
            pinned = false,
            lastMessagePreview = "Srinagar spring itinerary",
            messageCount = 2L,
            modelUsed = "Standard",
            createdAtMillis = 500L,
            updatedAtMillis = 900L
        )

        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Jasir",
                    userEmail = "jasir@example.com",
                    userPhotoUrl = null,
                    conversations = listOf(activeConv, archivedConv),
                    activeConversationId = "conv_active",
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
                    onSelectConversation = { selectedConvId = it },
                    onNewChat = { newChatClicked = true },
                    onSendMessage = {},
                    onStopGeneration = {},
                    onRegenerate = {},
                    onRetryFailed = {},
                    onBeginEditMessage = {},
                    onCancelEdit = {},
                    onAttachUri = { _, _ -> },
                    onRemoveAttachment = {},
                    onRenameConversation = { _, _ -> },
                    onTogglePin = { pinnedConvId = it.id },
                    onToggleArchive = {},
                    onDeleteConversation = {},
                    onExportConversation = { "" },
                    onOpenAgent = { openedAgent = true },
                    onOpenKnowledge = { openedKnowledge = true },
                    onOpenSettings = { openedSettings = true },
                    onSignOut = { signedOut = true }
                )
            }
        }

        // Open menu drawer
        composeRule.onNodeWithTag("chat_history_drawer_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("jasper_menu_drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_models_button").assertDoesNotExist()
        composeRule.onNodeWithText("iOS 26", substring = true, ignoreCase = true).assertDoesNotExist()

        // Active tab & conversation row
        composeRule.onNodeWithTag("drawer_tab_active").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_tab_archived").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_conversation_conv_active")
            .assertIsDisplayed()
            .assertTextContains("Quantum Roadmap")

        // Search filter + clear
        composeRule.onNodeWithTag("conversation_search_input").performTextInput("Travel")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_conversation_conv_active").assertDoesNotExist()
        composeRule.onNodeWithTag("drawer_search_clear_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_conversation_conv_active").assertIsDisplayed()

        // Archived tab switch
        composeRule.onNodeWithTag("drawer_tab_archived").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_conversation_conv_archived").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_tab_active").performClick()
        composeRule.waitForIdle()

        // Conversation 3-dots options menu
        composeRule.onNodeWithTag("drawer_chat_options_conv_active").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pin").performClick()
        assertEquals("conv_active", pinnedConvId)

        // Footer workspace links & profile glass card
        composeRule.onNodeWithTag("drawer_profile_card").assertIsDisplayed()
        composeRule.onNodeWithText("J").assertIsDisplayed()
        composeRule.onNodeWithText("jasir@example.com").assertIsDisplayed()

        composeRule.onNodeWithTag("drawer_agent_button").assertIsDisplayed().performClick()
        assertTrue(openedAgent)

        // Re-open drawer for Knowledge, Settings, New chat, Sign out checks
        composeRule.onNodeWithTag("chat_history_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_knowledge_button").performClick()
        assertTrue(openedKnowledge)

        composeRule.onNodeWithTag("chat_history_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_settings_button").performClick()
        assertTrue(openedSettings)

        composeRule.onNodeWithTag("chat_history_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_new_chat_button").performClick()
        assertTrue(newChatClicked)

        composeRule.onNodeWithTag("chat_history_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_conversation_conv_active").performClick()
        assertEquals("conv_active", selectedConvId)

        composeRule.onNodeWithTag("chat_history_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_sign_out_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sign out of your", substring = true).assertIsDisplayed()
        composeRule.onNode(hasText("Sign Out") and hasClickAction()).performClick()
        assertTrue(signedOut)
    }

    @Test
    fun `assistant replies render cleanly unboxed while code, prompt blocks, and errors keep structured cards`() {
        val messages = listOf(
            LocalMessageEntity(
                id = "m_user",
                userId = "u1",
                conversationId = "c1",
                role = "user",
                content = "Write a concise greeting, Kotlin example, and image prompt.",
                engineMode = "user_input",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = 100L,
                updatedAtMillis = 100L
            ),
            LocalMessageEntity(
                id = "m_normal",
                userId = "u1",
                conversationId = "c1",
                role = "assistant",
                content = """
                    Here is your clean response without an outer card box:

                    ```kotlin
                    fun greet() = println("Hello Jasper")
                    ```

                    ```prompt
                    Minimalist obsidian mountain dawn, soft ambient mist
                    ```
                """.trimIndent(),
                engineMode = "Standard",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = 200L,
                updatedAtMillis = 200L
            ),
            LocalMessageEntity(
                id = "m_err",
                userId = "u1",
                conversationId = "c1",
                role = "assistant",
                content = "Connection interrupted. Tap Retry.",
                engineMode = "Error",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = true,
                createdAtMillis = 300L,
                updatedAtMillis = 300L
            )
        )

        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Jasir",
                    userEmail = "jasir@example.com",
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = "c1",
                    messages = messages,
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

        composeRule.onNodeWithTag("assistant_message_content_m_normal").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_error_card_m_normal").assertDoesNotExist()
        composeRule.onNodeWithTag("copy_code_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("prompt_block_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("copy_prompt_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_error_card_m_err").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `composer clears text immediately upon send, blocks rapid duplicate tap, and keeps subsequent drafts intact`() {
        val sentMessages = mutableListOf<String>()

        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Jasir",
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
                    onSendMessage = { sentMessages += it },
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

        composeRule.onNodeWithTag("chat_input_field").performTextInput("Explain gravity simply")
        composeRule.onNodeWithTag("send_message_button").performClick()
        // Rapid duplicate click while already cleared/debounced must not fire a second send
        composeRule.onNodeWithTag("send_message_button").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("Explain gravity simply"), sentMessages)
        composeRule.onNodeWithText("Explain gravity simply").assertDoesNotExist()
        composeRule.onNodeWithText("Ask me anything ...").assertIsDisplayed()

        // Subsequent typing works normally without stale text reappearing
        composeRule.onNodeWithTag("chat_input_field").performTextInput("Follow-up question")
        composeRule.onNodeWithTag("chat_input_field").assertTextContains("Follow-up question")
    }

    @Test
    fun `ai optimizations filter creative wikipedia fallback, cap mobile threads, bound offline prompts, and skip cancelled cache`() = runBlocking {
        val okHttp = OkHttpClient.Builder().build()
        val db = Room.inMemoryDatabaseBuilder(context, JasperDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val knowledgeApi = KnowledgeApiService(okHttp)
            val docProc = DocumentProcessor(context)
            val toolRegistry = ToolRegistry(
                knowledgeEngine = KnowledgeRetrievalEngine(knowledgeApi, db.knowledgeCacheDao()),
                apiService = knowledgeApi,
                documentDao = db.savedDocumentDao(),
                documentProcessor = docProc,
                noteDao = db.noteDao()
            )
            val freeSources = FreeOnlineSourcesProvider(toolRegistry)
            val settings = UserSettingsRecord(userId = "u1", webKnowledgeEnabled = true)

            assertFalse(
                freeSources.supportsRequest(
                    OnlineAiRequest(
                        userInput = "Write a short poem about autumn rain",
                        priorHistory = emptyList(),
                        settings = settings,
                        taskIntent = TaskIntent.CONVERSATIONAL
                    )
                )
            )
            assertFalse(
                freeSources.supportsRequest(
                    OnlineAiRequest(
                        userInput = "Create an image prompt for a neon cityscape",
                        priorHistory = emptyList(),
                        settings = settings,
                        taskIntent = TaskIntent.CONVERSATIONAL
                    )
                )
            )
            assertTrue(
                freeSources.supportsRequest(
                    OnlineAiRequest(
                        userInput = "Who is Ada Lovelace?",
                        priorHistory = emptyList(),
                        settings = settings,
                        taskIntent = TaskIntent.KNOWLEDGE_LOOKUP
                    )
                )
            )
        } finally {
            db.close()
        }

        // Thread allocation uses 6 performance+mid threads when cool, capping at 4 under light thermal/memory pressure
        val eightCoreReport = DeviceCapabilityReport(
            totalRamMb = 8000L,
            availableRamMb = 4000L,
            freeStorageMb = 12000L,
            cpuCores = 8,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            supportsMediaPipeLocalLlm = true,
            recommendedMaxModelMb = 2600L,
            limitationSummary = "",
            memoryPressure = MemoryPressureLevel.LOW
        )
        assertEquals(6, DeviceCapabilityChecker.recommendedThreads(eightCoreReport))
        assertEquals(
            4,
            DeviceCapabilityChecker.recommendedThreads(eightCoreReport.copy(memoryPressure = MemoryPressureLevel.MODERATE))
        )

        // Context budget trimming keeps system + user prompt inside small context limit while preserving question
        val hugeDoc = SavedDocumentEntity(
            id = "doc_big",
            userId = "u1",
            name = "Massive.txt",
            mimeType = "text/plain",
            sizeBytes = 50000L,
            sourceUri = "file:///tmp/Massive.txt",
            extractedText = "Long technical specification details ".repeat(300),
            wordCount = 1200,
            pageCount = 10,
            createdAtMillis = 1L
        )
        val (sysSmall, userSmall) = LocalLlmEngine.buildLocalPrompts(
            userInput = "Final important user question",
            priorHistory = emptyList(),
            attachedDocs = listOf(hugeDoc),
            relevantMemories = emptyList(),
            referenceContext = "Saved extra details ".repeat(150),
            settings = UserSettingsRecord(userId = "u1"),
            memoryPressure = MemoryPressureLevel.LOW,
            contextSize = 1024,
            isTier1Lightweight = false
        )
        assertTrue(userSmall.contains("Final important user question"))
        assertTrue("Prompt (${sysSmall.length + userSmall.length}) must stay bounded inside 1024-token budget", sysSmall.length + userSmall.length <= 3000)

        // Cancelled offline generation must NOT pollute responseCache
        val tempGguf = File(context.cacheDir, "cancel_cache_guard_${UUID.randomUUID()}.gguf")
        tempGguf.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()) + ByteArray(128))
        var nativeCalls = 0
        val diagnostics = AiPerformanceDiagnostics(debugLoggingEnabled = false)
        lateinit var engine: LocalLlmEngine
        val cancellableRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(
                modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int
            ): NativeModelHandle = NativeModelHandle()

            override suspend fun complete(
                handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int
            ): NativeCompletionResult {
                nativeCalls++
                if (nativeCalls == 1) {
                    engine.cancelGeneration()
                }
                delay(5L)
                return NativeCompletionResult(
                    text = if (nativeCalls == 1) "Stale cancelled output" else "Fresh completed output",
                    tokensGenerated = 4,
                    tokensPerSecond = 20f
                )
            }

            override fun releaseModel(handle: NativeModelHandle) = Unit
        }
        engine = LocalLlmEngine(context, cancellableRuntime, diagnostics)
        try {
            assertTrue(engine.loadModel("test_model", tempGguf.absolutePath, minRamMb = 0L, displayName = "Test").isSuccess)
            var sawCancel = false
            val job = launch {
                try {
                    engine.generateStreaming(prompt = "Hello cancel guard", userQueryHint = "Hello cancel guard").toList()
                } catch (_: CancellationException) {
                    sawCancel = true
                }
            }
            job.join()
            assertTrue(sawCancel)

            val fresh = engine.generateStreaming(prompt = "Hello cancel guard", userQueryHint = "Hello cancel guard").toList()
            assertEquals("Fresh completed output", fresh.last())
            assertEquals("Cancelled first run must not be served from cache", 2, nativeCalls)
        } finally {
            tempGguf.delete()
        }
    }
}
