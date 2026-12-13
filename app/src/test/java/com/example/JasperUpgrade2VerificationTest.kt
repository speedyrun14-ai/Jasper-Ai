package com.example

import android.content.Context
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DeviceQwenDownloadPrefs
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalAgentRunEntity
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.LocalNoteEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.local.ServerEndpointConfig
import com.example.data.model.UserSettingsRecord
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.files.DocumentProcessor
import com.example.intelligence.AiGenerationController
import com.example.intelligence.AiPerformanceDiagnostics
import com.example.intelligence.GenerationLifecycleState
import com.example.intelligence.SelfHostedAiClient
import com.example.ui.components.MarkdownText
import com.example.ui.screens.AgentWorkspaceScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.JasperSplashScreen
import com.example.ui.screens.KnowledgeHubScreen
import com.example.ui.screens.PostAuthSetupScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperBurgundy
import com.example.ui.theme.JasperComposerSurface
import com.example.ui.theme.JasperCrimson
import com.example.ui.theme.JasperGlassBorder
import com.example.ui.theme.JasperGlassElevated
import com.example.ui.theme.JasperGlassGradientBottom
import com.example.ui.theme.JasperGlassGradientTop
import com.example.ui.theme.JasperGlassSurface
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSplashBackground
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperTeal
import com.example.ui.theme.JasperTealDeep
import com.example.ui.theme.JasperTheme
import com.example.ui.theme.JasperUserBubble
import com.example.ui.theme.JasperUserBubbleText
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.TimeUnit
import kotlin.system.measureNanoTime
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class JasperUpgrade2VerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: JasperDatabase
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
    }

    @After
    fun tearDown() {
        db.close()
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", originalAbis)
    }

    @Test
    fun `spotlight midnight dark and monochrome charcoal palette invariants hold`() {
        assertEquals(Color(0xFF131315), JasperBackground)
        assertEquals(Color(0xFFFFFFFF), JasperSplashBackground)
        assertEquals(Color(0xFFFFFFFF), JasperPrimary)
        assertEquals(Color(0xFFFFFFFF), JasperUserBubble)
        assertEquals(Color(0xFF131315), JasperUserBubbleText)
        assertEquals(Color(0xFF201F21), JasperComposerSurface)
        assertEquals(Color(0xFF0E0E10), JasperBurgundy)
        assertEquals(Color(0xFFF4F4F5), JasperTeal)
        assertEquals(Color(0xFF1B1B1D), JasperTealDeep)
        assertEquals(Color(0xFFFFFFFF), JasperAccent)
        assertEquals(Color(0x24FFFFFF), JasperGlassBorder)
        assertTrue("Glass top gradient stop must stay translucent (< 1.0 alpha)", JasperGlassGradientTop.alpha < 1f)
        assertTrue("Glass bottom gradient stop must stay translucent (< 1.0 alpha)", JasperGlassGradientBottom.alpha < 1f)
        assertTrue("Background must remain deep almost-black", JasperBackground.luminance() < 0.03f)
        assertTrue("Primary surface must remain dark", JasperSurface.luminance() < 0.05f)

        var capturedBg = Color.Transparent
        var capturedTertiary = Color.Transparent
        composeRule.setContent {
            JasperTheme {
                capturedBg = MaterialTheme.colorScheme.background
                capturedTertiary = MaterialTheme.colorScheme.tertiary
            }
        }
        composeRule.waitForIdle()
        assertEquals(JasperBackground, capturedBg)
        assertEquals(JasperPrimary, capturedTertiary)
    }

    @Test
    fun `splash screen mounts directly into mp4 video surface cleanly`() {
        composeRule.setContent {
            JasperTheme {
                JasperSplashScreen(onFinished = {})
            }
        }
        composeRule.onNodeWithTag("jasper_loading_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_video_surface").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_stage1_logo").assertDoesNotExist()
    }

    @Test
    fun `auth screen renders glass card and google sign in button cleanly`() {
        composeRule.setContent {
            JasperTheme {
                AuthScreen(onAuthSuccess = {})
            }
        }
        composeRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to continue your creative workspace.").assertIsDisplayed()
    }

    @Test
    fun `post auth setup screen renders offline readiness controls`() {
        composeRule.setContent {
            JasperTheme {
                PostAuthSetupScreen(
                    deviceQwenPrefs = DeviceQwenDownloadPrefs(status = "idle"),
                    downloadProgress = null,
                    sharedModelReady = false,
                    onStartAutoSetup = {},
                    onUseMobileData = {},
                    onPauseDownload = {},
                    onResumeOrRetryDownload = {},
                    onComplete = {}
                )
            }
        }
        composeRule.onNodeWithTag("post_auth_setup_screen").assertIsDisplayed()
    }

    @Test
    fun `chat screen renders clean plus button, attach sheet, and glass composer safely`() {
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Jasper Tester",
                    userEmail = null,
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = null,
                    messages = emptyList(),
                    pendingAttachments = emptyList(),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u_ui"),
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

        composeRule.onNodeWithTag("chat_input_field").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_plus_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_voice_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_image_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_file_button").assertDoesNotExist()
        composeRule.onNodeWithTag("send_message_button").assertIsDisplayed()

        // Tapping + toggles attachment sheet safely
        composeRule.onNodeWithTag("composer_plus_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("attach_bottom_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_camera_button").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_image_button").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_document_button").assertIsDisplayed()
    }

    @Test
    fun `markdown blocks render prompt, code, and math cards in glass theme`() {
        val sample = """
            ### Quick Overview

            > Obsidian glassmorphism note block.

            ```prompt
            Summarize the architecture clearly.
            ```

            ```kotlin
            fun greet(name: String) = "Hello, ${'$'}name"
            ```

            $$
            E = mc^2
            $$
        """.trimIndent()

        composeRule.setContent {
            JasperTheme {
                MarkdownText(markdown = sample)
            }
        }

        composeRule.onNodeWithTag("prompt_block_card").assertIsDisplayed()
        composeRule.onNodeWithTag("copy_prompt_button").assertIsDisplayed()
        composeRule.onNodeWithTag("copy_code_button").assertIsDisplayed()
        composeRule.onNodeWithTag("math_block_card").assertIsDisplayed()
    }

    @Test
    fun `settings screen renders hub rows cleanly in obsidian glass theme`() {
        composeRule.setContent {
            JasperTheme {
                SettingsScreen(
                    userId = "u_ui",
                    userDisplayName = "Jasper User",
                    userEmail = "user@example.com",
                    userPhotoUrl = null,
                    settings = UserSettingsRecord(userId = "u_ui"),
                    memories = listOf(
                        LocalMemoryEntity(
                            id = "m1",
                            userId = "u_ui",
                            type = "preference",
                            content = "Prefer concise Kotlin snippets",
                            keywords = "kotlin,concise",
                            sourceConversationId = "c1",
                            approvedByUser = true,
                            createdAtMillis = 1L,
                            updatedAtMillis = 2L
                        )
                    ),
                    conversations = listOf(
                        LocalConversationEntity(
                            id = "c1",
                            userId = "u_ui",
                            title = "Architecture Chat",
                            archived = false,
                            pinned = false,
                            lastMessagePreview = "Hello Jasper",
                            messageCount = 2L,
                            modelUsed = "Standard",
                            createdAtMillis = 1L,
                            updatedAtMillis = 2L
                        )
                    ),
                    onUpdateSettings = {},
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
        composeRule.onNodeWithTag("settings_list").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_hub_general").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_hub_ai_models").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_hub_memory").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_hub_privacy_files").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_hub_notifications").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_hub_about").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `agent workspace renders cleanly in obsidian glass theme`() {
        composeRule.setContent {
            JasperTheme {
                AgentWorkspaceScreen(
                    activeRun = null,
                    pastRuns = listOf(
                        LocalAgentRunEntity(
                            id = "run_1",
                            userId = "u_ui",
                            goal = "Compare solar battery chemistries",
                            status = "completed",
                            stepsJson = "[]",
                            finalSummary = "LFP batteries offer strong thermal stability.",
                            createdAtMillis = 1L,
                            updatedAtMillis = 2L
                        )
                    ),
                    pendingPermission = null,
                    isOnline = true,
                    onStartTask = { _, _ -> },
                    onStopTask = {},
                    onRespondPermission = {}
                )
            }
        }
        composeRule.onNodeWithText("Agent Workspace").assertIsDisplayed()
    }

    @Test
    fun `knowledge hub renders cleanly in obsidian glass theme`() {
        composeRule.setContent {
            JasperTheme {
                KnowledgeHubScreen(
                    documents = listOf(
                        SavedDocumentEntity(
                            id = "doc_1",
                            userId = "u_ui",
                            name = "notes.txt",
                            mimeType = "text/plain",
                            sizeBytes = 256L,
                            sourceUri = "file:///notes.txt",
                            extractedText = "Sample indexed content",
                            wordCount = 3,
                            pageCount = 1,
                            createdAtMillis = 1L
                        )
                    ),
                    notes = listOf(
                        LocalNoteEntity(
                            id = "note_1",
                            userId = "u_ui",
                            title = "Checklist",
                            content = "Verify release APK",
                            tags = "release,qa",
                            createdAtMillis = 1L,
                            updatedAtMillis = 2L
                        )
                    ),
                    knowledgeCache = emptyList(),
                    explorerResults = emptyList(),
                    isSearchingKnowledge = false,
                    animationsEnabled = true,
                    isOnline = true,
                    webKnowledgeEnabled = true,
                    onUploadDocument = {},
                    onDeleteDocument = {},
                    onAskJasper = {},
                    onSearchKnowledge = {},
                    onClearKnowledgeCache = {},
                    onSaveNote = { _, _, _, _ -> },
                    onDeleteNote = {}
                )
            }
        }
        composeRule.onNodeWithText("Knowledge Hub").assertIsDisplayed()
    }

    @Test
    fun `firestore error handler redacts user email and keeps structured metadata`() {
        val json = handleFirestoreError(
            exception = IllegalStateException("PERMISSION_DENIED: missing auth"),
            operationType = OperationType.GET,
            path = "users/u_test/conversations"
        )
        assertFalse("Must never log email field", json.contains("\"email\""))
        assertFalse("Must never log providerEmail field", json.contains("providerEmail"))
        assertTrue(json.contains("\"operationType\":\"get\""))
        assertTrue(json.contains("\"providerIds\""))
    }

    @Test
    fun `generation controller stress run enforces single response and blocks late chunks`() {
        val diagnostics = AiPerformanceDiagnostics(debugLoggingEnabled = false)
        val controller = AiGenerationController(diagnostics)

        repeat(50) { idx ->
            val key = "u2_$idx"
            val session = controller.startSession(conversationId = "conv_u2", dedupeKey = key)
            assertNotNull(session)
            assertNull(controller.startSession(conversationId = "conv_u2", dedupeKey = "dup_$idx"))
            controller.markGenerating(session!!.requestId, "Generating...")
            assertTrue(session.onTokenChunk("Chunk 1", "Standard"))
            assertTrue(session.tryCommitCompleted())
            assertEquals(GenerationLifecycleState.COMPLETED, controller.snapshot.value.lifecycle)
            assertFalse(session.onTokenChunk("Late ghost token", "Standard"))
            assertFalse(session.tryCommitCompleted())
            assertNull(controller.startSession(conversationId = "conv_u2", dedupeKey = key))
        }

        val snap = diagnostics.snapshot()
        assertEquals(150, snap.duplicateGenerationBlockedCount)
        assertEquals(50, snap.postCompletionChunkBlockedCount)
    }

    @Test
    fun `measured local performance benchmarks print real container timings`() = runBlocking {
        // 1. DocumentProcessor passage selection & context budget benchmark (50x over ~30 KB text)
        val sampleText = (1..250).joinToString("\n\n") { line ->
            "Section $line: Jasper handles obsidian glassmorphism UI, Kotlin coroutines, Room storage, and document indexing efficiently."
        }
        val docEntity = SavedDocumentEntity(
            id = "bench_doc",
            userId = "u_bench",
            name = "architecture_notes.md",
            mimeType = "text/markdown",
            sizeBytes = sampleText.length.toLong(),
            sourceUri = "file:///architecture_notes.md",
            extractedText = sampleText,
            wordCount = 3500,
            pageCount = 12,
            createdAtMillis = 1L
        )
        var totalPassages = 0
        val passageMs = measureTimeMillis {
            repeat(50) {
                val passages = DocumentProcessor.selectRelevantPassages(
                    text = sampleText,
                    query = "obsidian glassmorphism document indexing",
                    maxPassages = 4
                )
                totalPassages += passages.size
            }
        }
        val contextBuildUs = measureNanoTime {
            DocumentProcessor.buildPromptDocumentContext(
                docs = listOf(docEntity),
                userQuery = "obsidian glassmorphism document indexing"
            )
        } / 1_000L

        // 2. Room LocalDatabase batch insert & query latency (200 messages)
        val dao = db.messageDao()
        val msgs = (1..200).map { i ->
            LocalMessageEntity(
                id = "bench_msg_$i",
                userId = "u_bench",
                conversationId = "c_bench",
                role = if (i % 2 == 0) "assistant" else "user",
                content = "Benchmark message payload #$i with markdown **bold** and `code`.",
                engineMode = if (i % 2 == 0) "Standard" else "user_input",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = i.toLong(),
                updatedAtMillis = i.toLong()
            )
        }
        val dbInsertMs = measureTimeMillis {
            dao.upsertAll(msgs)
        }
        var fetchedCount = 0
        val dbQueryMs = measureTimeMillis {
            fetchedCount = dao.getMessagesOnce("u_bench", "c_bench").size
        }
        assertEquals(200, fetchedCount)

        // 3. Local MockWebServer SSE streaming TTFT + throughput
        val server = MockWebServer()
        server.start()
        var sseFirstChunkMs = 0L
        var sseTotalMs = 0L
        var sseChunkCount = 0
        try {
            val ssePayload = buildString {
                for (i in 1..40) {
                    append("data: {\"choices\":[{\"delta\":{\"content\":\"token$i \"}}]}\n\n")
                }
                append("data: [DONE]\n\n")
            }
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody(ssePayload)
            )
            val client = SelfHostedAiClient(
                OkHttpClient.Builder()
                    .connectTimeout(2, TimeUnit.SECONDS)
                    .readTimeout(2, TimeUnit.SECONDS)
                    .build()
            )
            val cfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/").toString(),
                modelName = "bench-model"
            )
            val startNs = System.nanoTime()
            val emissions = mutableListOf<String>()
            client.generateStreaming(cfg, "System", emptyList(), "Benchmark prompt").collect { chunk ->
                if (emissions.isEmpty()) {
                    sseFirstChunkMs = (System.nanoTime() - startNs) / 1_000_000L
                }
                emissions += chunk
            }
            sseTotalMs = (System.nanoTime() - startNs) / 1_000_000L
            sseChunkCount = emissions.size
            assertTrue(sseChunkCount > 0)
        } finally {
            server.shutdown()
        }

        // 4. Markdown Compose first-frame render benchmark
        val mdSample = "# Header\n\n- Item A\n- Item B\n\n```kotlin\nval x = 42\n```\n\n| Col1 | Col2 |\n|---|---|\n| A | B |"
        val mdComposeMs = measureTimeMillis {
            composeRule.setContent {
                JasperTheme {
                    MarkdownText(markdown = mdSample)
                }
            }
            composeRule.waitForIdle()
        }

        println(
            "[UPGRADE2_BENCHMARK] doc_passage_50x_ms=$passageMs total_passages=$totalPassages " +
                "doc_context_build_us=$contextBuildUs room_insert_200_ms=$dbInsertMs room_query_200_ms=$dbQueryMs " +
                "mock_sse_ttft_ms=$sseFirstChunkMs mock_sse_total_ms=$sseTotalMs mock_sse_chunks=$sseChunkCount " +
                "markdown_compose_ms=$mdComposeMs"
        )
    }
}
