package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.core.MemoryPressureLevel
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalMessageEntity
import com.example.data.local.ServerEndpointConfig
import com.example.data.model.AttachmentInfo
import com.example.data.model.UserSettingsRecord
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentProcessor
import com.example.intelligence.AiErrorKind
import com.example.intelligence.AiPerformanceDiagnostics
import com.example.intelligence.BrainStreamEvent
import com.example.intelligence.CloudAiEngine
import com.example.intelligence.FallbackReasoningEngine
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.JasperBrain
import com.example.intelligence.KnowledgeRetrievalEngine
import com.example.intelligence.LlamaNativeRuntime
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.NativeCompletionResult
import com.example.intelligence.NativeModelHandle
import com.example.intelligence.OnlineProviderRouter
import com.example.intelligence.SelfHostedAiClient
import com.example.intelligence.ToolRegistry
import com.example.ui.components.JasperTypingDots
import com.example.ui.components.ObsidianTexturedBackground
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.JasperTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class OnlineApiAndSplashUpgradeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: JasperDatabase
    private lateinit var originalAbis: Array<String>
    private val diagnostics = AiPerformanceDiagnostics(debugLoggingEnabled = false)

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
        diagnostics.resetForTesting()
    }

    @After
    fun tearDown() {
        db.close()
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", originalAbis)
    }

    @Test
    fun `version bump matches 2_0 and versionCode 7 with unchanged package name`() {
        assertEquals("com.aistudio.jasper.k7m2px", BuildConfig.APPLICATION_ID)
        assertEquals(7, BuildConfig.VERSION_CODE)
        assertEquals("2.0", BuildConfig.VERSION_NAME)
    }

    @Test
    fun `new jasper logo, adaptive safe-zone foreground, launcher mipmaps, notification icons, and splash video resolve cleanly`() {
        val logo = android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.ic_jasper_logo)
        assertNotNull(logo)
        assertEquals(logo.width, logo.height)
        assertTrue("Logo should be high resolution", logo.width >= 256)
        // Outer corners of notification large logo are pure black (#000000) with balanced padding
        val corner = logo.getPixel(0, 0)
        assertTrue(android.graphics.Color.red(corner) <= 2 && android.graphics.Color.blue(corner) <= 2)

        // Adaptive foreground must have generous transparent padding around all edges (safe zone <= 66dp of 108dp)
        val fg = android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.ic_jasper_icon_fg)
        assertNotNull(fg)
        assertEquals(fg.width, fg.height)
        assertEquals(0, android.graphics.Color.alpha(fg.getPixel(0, 0)))
        assertEquals(0, android.graphics.Color.alpha(fg.getPixel(fg.width / 2, (fg.height * 0.16f).toInt())))
        assertEquals(0, android.graphics.Color.alpha(fg.getPixel((fg.width * 0.16f).toInt(), fg.height / 2)))
        assertEquals(0, android.graphics.Color.alpha(fg.getPixel((fg.width * 0.84f).toInt(), fg.height / 2)))

        val roundLauncher = android.graphics.BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher_round)
        assertNotNull(roundLauncher)
        assertEquals(0, android.graphics.Color.alpha(roundLauncher.getPixel(0, 0)))

        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_stat_jasper))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_launcher_monochrome))

        context.resources.openRawResourceFd(R.raw.jasper_splash_animation).use { afd ->
            assertTrue("Splash MP4 raw resource must be valid", afd.length > 10_000L)
        }
    }

    @Test
    fun `server endpoint config handles placeholders, url normalization, protocol detection, masking, and redaction`() {
        assertTrue(ServerEndpointConfig.isUnsetPlaceholder(""))
        assertTrue(ServerEndpointConfig.isUnsetPlaceholder("AI_API_KEY_DEFAULT_VALUE"))
        assertTrue(ServerEndpointConfig.isUnsetPlaceholder("AI_API_BASE_URL_DEFAULT_VALUE"))
        assertTrue(ServerEndpointConfig.isUnsetPlaceholder("AI_MODEL_NAME_DEFAULT_VALUE"))
        assertEquals("", ServerEndpointConfig.normalizeBaseUrl("AI_API_BASE_URL_DEFAULT_VALUE"))
        assertEquals("", ServerEndpointConfig.sanitizeApiToken("AI_API_KEY_DEFAULT_VALUE"))
        assertEquals("sk-test1234", ServerEndpointConfig.sanitizeApiToken("Bearer sk-test1234"))

        val unsetMerged = ServerEndpointConfig.mergeWithDefaults(
            stored = ServerEndpointConfig(),
            userHasCustomOverride = false,
            defaultBaseUrl = "AI_API_BASE_URL_DEFAULT_VALUE",
            defaultModelName = "AI_MODEL_NAME_DEFAULT_VALUE",
            defaultApiToken = "AI_API_KEY_DEFAULT_VALUE"
        )
        assertFalse(unsetMerged.isConfiguredAndEnabled)
        assertEquals("", unsetMerged.baseUrl)
        assertEquals("", unsetMerged.apiToken)

        val geminiInferred = ServerEndpointConfig.mergeWithDefaults(
            stored = ServerEndpointConfig(),
            userHasCustomOverride = false,
            defaultBaseUrl = "",
            defaultModelName = "",
            defaultApiToken = "AIzaSyExampleKey1234567890"
        )
        assertTrue(geminiInferred.isConfiguredAndEnabled)
        assertEquals("https://generativelanguage.googleapis.com/v1beta", geminiInferred.baseUrl)
        assertEquals(
            ServerEndpointConfig.EndpointProtocol.GEMINI_NATIVE,
            ServerEndpointConfig.detectProtocol(geminiInferred.baseUrl)
        )
        assertEquals("gemini-2.5-flash", ServerEndpointConfig.resolveEffectiveModel(geminiInferred))

        val userDisabledOverride = ServerEndpointConfig.mergeWithDefaults(
            stored = ServerEndpointConfig(enabled = false, baseUrl = "https://api.openai.com/v1"),
            userHasCustomOverride = true,
            defaultBaseUrl = "https://api.openai.com/v1",
            defaultModelName = "gpt-4o-mini",
            defaultApiToken = "sk-proj-secret12345678"
        )
        assertFalse(userDisabledOverride.enabled)
        assertEquals("gpt-4o-mini", userDisabledOverride.modelName)

        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ServerEndpointConfig.resolveOpenAiChatCompletionsUrl("https://api.openai.com")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ServerEndpointConfig.resolveOpenAiChatCompletionsUrl("https://api.openai.com/v1/")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            ServerEndpointConfig.resolveOpenAiChatCompletionsUrl("https://generativelanguage.googleapis.com/v1beta/openai")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            ServerEndpointConfig.resolveGeminiStreamUrl(
                "https://generativelanguage.googleapis.com",
                "models/gemini-2.5-flash"
            )
        )

        assertEquals("Not configured", ServerEndpointConfig.maskedKeyDisplay(""))
        assertEquals("Configured ••••", ServerEndpointConfig.maskedKeyDisplay("123456"))
        assertEquals("Configured ••••7890", ServerEndpointConfig.maskedKeyDisplay("sk-secret-key-7890"))

        val leaked = "Authorization Bearer sk-test-secret-1234567890 failed with key=AIzaSyAbCdEfGhIjKlMnOpQr and td_live_1234567890abcdef"
        val redacted = ServerEndpointConfig.redactSecrets(leaked, listOf("sk-test-secret-1234567890"))
        assertFalse(redacted.contains("sk-test-secret-1234567890"))
        assertFalse(redacted.contains("AIzaSyAbCdEfGhIjKlMnOpQr"))
        assertFalse(redacted.contains("td_live_1234567890abcdef"))
        assertTrue(redacted.contains("[REDACTED]"))
    }

    @Test
    fun `self hosted client supports openai compatible streaming, vision payloads, and auth failure redaction`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val sseBody = listOf(
                """data: {"choices":[{"delta":{"content":"Hello "}}]}""",
                """data: {"choices":[{"delta":{"content":"Jasper!"}}]}""",
                """data: [DONE]"""
            ).joinToString("\n\n") + "\n\n"
            server.enqueue(MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(sseBody))

            val client = SelfHostedAiClient(
                OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build()
            )
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            val secretToken = "sk-live-secret-token-9988"
            val cfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/").toString(),
                modelName = "gpt-4o-mini",
                apiToken = secretToken
            )

            val chunks = client.generateStreaming(
                config = cfg,
                systemInstructions = "Be helpful.",
                priorHistory = emptyList(),
                promptBlock = "Describe the photo.",
                imageBitmaps = listOf(bitmap)
            ).toList()

            assertTrue(chunks.isNotEmpty())
            assertEquals("Hello Jasper!", chunks.last())

            val recorded = server.takeRequest()
            assertEquals("/v1/chat/completions", recorded.path)
            assertEquals("Bearer $secretToken", recorded.getHeader("Authorization"))
            val bodyStr = recorded.body.readUtf8()
            val bodyJson = org.json.JSONObject(bodyStr)
            assertEquals("gpt-4o-mini", bodyJson.getString("model"))
            val msgs = bodyJson.getJSONArray("messages")
            val userParts = msgs.getJSONObject(msgs.length() - 1).getJSONArray("content")
            val imageUrl = userParts.getJSONObject(1).getJSONObject("image_url").getString("url")
            assertTrue(imageUrl.startsWith("data:image/jpeg;base64,"))

            // Auth failure must never echo back the raw secret token
            server.enqueue(
                MockResponse()
                    .setResponseCode(401)
                    .setBody("""{"error":{"message":"Incorrect API key provided: $secretToken"}}""")
            )
            var caught: Throwable? = null
            try {
                client.generateStreaming(
                    config = cfg,
                    systemInstructions = "Be concise.",
                    priorHistory = emptyList(),
                    promptBlock = "Hi"
                ).collect {}
            } catch (t: Throwable) {
                caught = t
            }
            assertNotNull(caught)
            val thrown = requireNotNull(caught)
            val errMsg = thrown.message.orEmpty()
            assertFalse("Error must redact secret token", errMsg.contains(secretToken))
            assertEquals(AiErrorKind.PRIVATE_SERVER, CloudAiEngine.classifyServiceError(thrown))
            val sanitized = CloudAiEngine.sanitizeServiceError(thrown)
            assertFalse(sanitized.contains("sign-in session expired", ignoreCase = true))
            assertFalse(sanitized.contains("HTTP 401", ignoreCase = true))
            assertFalse(sanitized.contains("Select a model", ignoreCase = true))
            assertFalse(sanitized.contains(secretToken))
            assertFalse(sanitized.contains("gemini", ignoreCase = true))
            assertFalse(sanitized.contains("firebase", ignoreCase = true))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `self hosted client supports gemini native streaming endpoint, x-goog-api-key header, and health check`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val modelsJson = """{"models":[{"name":"models/gemini-2.5-flash"},{"name":"models/gemini-2.5-pro"}]}"""
            server.enqueue(MockResponse().setResponseCode(200).setBody(modelsJson))

            val geminiSse = listOf(
                """data: {"candidates":[{"content":{"parts":[{"text":"I am doing "}]}}]}""",
                """data: {"candidates":[{"content":{"parts":[{"text":"great, thanks!"}]}}]}"""
            ).joinToString("\n\n") + "\n\n"
            server.enqueue(MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(geminiSse))

            val client = SelfHostedAiClient(
                OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build()
            )
            val secretKey = "AIzaSyMockSecretGeminiKey9911"
            // Trigger GEMINI_NATIVE protocol detection via :streamGenerateContent URL or path
            val geminiCfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/v1beta/models/gemini-2.5-flash:streamGenerateContent").toString(),
                modelName = "gemini-2.5-flash",
                apiToken = secretKey
            )

            val health = client.checkHealth(geminiCfg)
            assertTrue(health.reachable)
            assertFalse(health.statusMessage.contains(secretKey))
            assertTrue(health.availableModels.contains("gemini-2.5-flash"))

            val healthReq = server.takeRequest()
            assertEquals("/v1beta/models", healthReq.path)
            assertEquals(secretKey, healthReq.getHeader("x-goog-api-key"))

            val streamed = client.generateStreaming(
                config = geminiCfg,
                systemInstructions = "Reply conversationally.",
                priorHistory = emptyList(),
                promptBlock = "How are you?"
            ).toList()
            assertEquals("I am doing great, thanks!", streamed.last())

            val genReq = server.takeRequest()
            assertEquals("/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse", genReq.path)
            assertEquals(secretKey, genReq.getHeader("x-goog-api-key"))
            val reqJson = genReq.body.readUtf8()
            assertTrue(reqJson.contains("system_instruction"))
            assertTrue(reqJson.contains("How are you?"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `jasper brain forwards serverConfig into online router for text and image turns`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val textSse = listOf(
                """data: {"choices":[{"delta":{"content":"Custom online answer!"}}]}""",
                """data: [DONE]"""
            ).joinToString("\n\n") + "\n\n"
            server.enqueue(MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(textSse))

            val imgSse = listOf(
                """data: {"choices":[{"delta":{"content":"That is a small red square."}}]}""",
                """data: [DONE]"""
            ).joinToString("\n\n") + "\n\n"
            server.enqueue(MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(imgSse))

            val okHttp = OkHttpClient.Builder().build()
            val knowledgeApi = KnowledgeApiService(okHttp)
            val retrievalEngine = KnowledgeRetrievalEngine(knowledgeApi, db.knowledgeCacheDao())
            val docProc = DocumentProcessor(context)
            val toolRegistry = ToolRegistry(
                knowledgeEngine = retrievalEngine,
                apiService = knowledgeApi,
                documentDao = db.savedDocumentDao(),
                documentProcessor = docProc,
                noteDao = db.noteDao()
            )
            val inputEngine = InputUnderstandingEngine()
            val localLlm = LocalLlmEngine(context, diagnostics = diagnostics)
            val fallbackEngine = FallbackReasoningEngine(toolRegistry, docProc)
            val selfHosted = SelfHostedAiClient(okHttp)
            val cloudAi = CloudAiEngine(selfHosted, diagnostics = diagnostics)
            val router = OnlineProviderRouter.createDefault(cloudAi, selfHosted)

            val brain = JasperBrain(
                inputEngine = inputEngine,
                toolRegistry = toolRegistry,
                localLlmEngine = localLlm,
                fallbackEngine = fallbackEngine,
                cloudAiEngine = cloudAi,
                documentProcessor = docProc,
                onlineRouterOverride = router,
                diagnostics = diagnostics,
                selfHostedAiClient = selfHosted
            )

            val cfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/").toString(),
                modelName = "custom-model-v1",
                apiToken = "sk-custom-router-test-4321"
            )

            // 1. Text turn
            val textEvents = brain.processMessageStream(
                userId = "u1",
                userInput = "Hello Jasper, explain quantum tunneling briefly.",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                settings = UserSettingsRecord(userId = "u1"),
                isOnline = true,
                serverConfig = cfg
            ).toList()

            val completedText = textEvents.filterIsInstance<BrainStreamEvent.Completed>()
            assertEquals(1, completedText.size)
            assertEquals("Custom online answer!", completedText.single().finalText)
            assertEquals("Standard", completedText.single().engineMode)

            // 2. Image attachment turn
            val imgFile = File(context.cacheDir, "test_red_square.jpg")
            FileOutputStream(imgFile).use { out ->
                val bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.RED)
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            val imgUri = Uri.fromFile(imgFile).toString()
            val imageEvents = brain.processMessageStream(
                userId = "u1",
                userInput = "What is in this photo?",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                settings = UserSettingsRecord(userId = "u1"),
                isOnline = true,
                attachments = listOf(AttachmentInfo(name = "photo.jpg", localUri = imgUri, isImage = true)),
                serverConfig = cfg
            ).toList()
            imgFile.delete()

            val completedImg = imageEvents.filterIsInstance<BrainStreamEvent.Completed>()
            assertEquals(1, completedImg.size)
            assertEquals("That is a small red square.", completedImg.single().finalText)
            assertEquals("Standard", completedImg.single().engineMode)

            // 3. Deterministic math check works cleanly offline or online
            val mathEvents = brain.processMessageStream(
                userId = "u1",
                userInput = "25 * 25",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                settings = UserSettingsRecord(userId = "u1"),
                isOnline = true,
                serverConfig = cfg
            ).toList()
            val mathDone = mathEvents.filterIsInstance<BrainStreamEvent.Completed>().single()
            assertTrue(mathDone.finalText.contains("625"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `settings screen hides all online api configuration and provider identity`() {
        val rawSecret = "sk-super-secret-value-9876"

        composeRule.setContent {
            JasperTheme {
                SettingsScreen(
                    userId = "user_1",
                    userDisplayName = "Ada",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    settings = UserSettingsRecord(userId = "user_1"),
                    memories = emptyList(),
                    onUpdateSettings = {},
                    onAddMemory = { _, _ -> },
                    onUpdateMemory = { _, _, _ -> },
                    onDeleteMemory = {},
                    onClearAllMemories = {},
                    onClearAllChats = {},
                    onExportAllDataJson = { "{}" },
                    onSignOut = {},
                    serverConfig = ServerEndpointConfig(
                        enabled = true,
                        baseUrl = "https://api.openai.com/v1",
                        modelName = "gpt-4o-mini",
                        apiToken = rawSecret
                    )
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_hub_online_api").assertDoesNotExist()
        composeRule.onNodeWithText("Online AI API", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Custom API", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("API Key Status", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("OpenAI", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Gemini", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("gpt-4o-mini", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("https://api.openai.com", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText(rawSecret, substring = true).assertDoesNotExist()
    }

    @Test
    fun `openai streaming handles null deltas, omits temperature on reasoning models, and preserves history`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val sseBody = listOf(
                """data: {"choices":[{"delta":{"role":"assistant","content":null}}]}""",
                """data: {"choices":[{"delta":{"content":"Reasoning "}}]}""",
                """data: {"choices":[{"delta":{"content":null}}]}""",
                """data: {"choices":[{"delta":{"content":"worked cleanly."}}]}""",
                """data: [DONE]"""
            ).joinToString("\n\n") + "\n\n"
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .setBody(sseBody)
            )

            val client = SelfHostedAiClient(
                OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build()
            )
            val cfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/v1").toString(),
                modelName = "o3-mini",
                apiToken = "sk-reasoning-secret-5566"
            )
            val history = listOf(
                LocalMessageEntity(
                    id = "m1",
                    userId = "u1",
                    conversationId = "c1",
                    role = "user",
                    content = "My name is Ada.",
                    engineMode = "Standard",
                    citationsJson = "[]",
                    attachmentsJson = "[]",
                    agentRunId = "",
                    errorFlag = false,
                    createdAtMillis = 1000L,
                    updatedAtMillis = 1000L
                ),
                LocalMessageEntity(
                    id = "m2",
                    userId = "u1",
                    conversationId = "c1",
                    role = "assistant",
                    content = "Nice to meet you, Ada!",
                    engineMode = "Standard",
                    citationsJson = "[]",
                    attachmentsJson = "[]",
                    agentRunId = "",
                    errorFlag = false,
                    createdAtMillis = 2000L,
                    updatedAtMillis = 2000L
                )
            )

            val streamed = client.generateStreaming(
                config = cfg,
                systemInstructions = "Be helpful.",
                priorHistory = history,
                promptBlock = "What is my name?"
            ).toList()

            assertEquals("Reasoning worked cleanly.", streamed.last())
            assertFalse(streamed.last().contains("null"))

            val req = server.takeRequest()
            val json = org.json.JSONObject(req.body.readUtf8())
            assertEquals("o3-mini", json.getString("model"))
            assertFalse("Reasoning models must omit temperature", json.has("temperature"))
            val msgs = json.getJSONArray("messages")
            assertEquals(4, msgs.length())
            assertEquals("system", msgs.getJSONObject(0).getString("role"))
            assertEquals("user", msgs.getJSONObject(1).getString("role"))
            assertEquals("My name is Ada.", msgs.getJSONObject(1).getString("content"))
            assertEquals("assistant", msgs.getJSONObject(2).getString("role"))
            assertEquals("Nice to meet you, Ada!", msgs.getJSONObject(2).getString("content"))
            assertEquals("user", msgs.getJSONObject(3).getString("role"))
            assertEquals("What is my name?", msgs.getJSONObject(3).getString("content"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `eight prompt verification pipeline handles conversational, math, coding, date, and detailed queries cleanly`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            fun enqueueSse(reply: String) {
                val escaped = org.json.JSONObject.quote(reply)
                val body = "data: {\"choices\":[{\"delta\":{\"content\":$escaped}}]}\n\ndata: [DONE]\n\n"
                server.enqueue(
                    MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "text/event-stream")
                        .setBody(body)
                )
            }

            // Enqueue responses ONLY for the 6 prompts that use online AI (math and date are local deterministic!)
            enqueueSse("I'm doing great, thanks for asking! How can I help you today?")
            enqueueSse("I'm Jasper, your personal AI assistant for questions, writing, coding, and everyday tasks.")
            enqueueSse("Artificial intelligence is software designed to recognize patterns, learn from examples, and help solve problems like understanding language or summarizing information.")
            enqueueSse(
                """
                Here is a simple Python calculator program:

                ```python
                def calculate(a, b, op):
                    if op == "+": return a + b
                    if op == "-": return a - b
                    if op == "*": return a * b
                    if op == "/": return a / b
                print(calculate(125, 48, "*"))
                ```
                """.trimIndent()
            )
            enqueueSse("RAM is fast temporary working memory cleared when powered off, while storage (like an SSD) keeps your files and apps permanently.")
            enqueueSse("## Quantum Entanglement\n\nQuantum entanglement links two particles so measuring one immediately correlates with the state of the other, regardless of distance.\n\n### Why it matters\n1. Quantum computing uses entangled qubits.\n2. Quantum cryptography secures communication.")

            val okHttp = OkHttpClient.Builder().build()
            val knowledgeApi = KnowledgeApiService(okHttp)
            val retrievalEngine = KnowledgeRetrievalEngine(knowledgeApi, db.knowledgeCacheDao())
            val docProc = DocumentProcessor(context)
            val toolRegistry = ToolRegistry(
                knowledgeEngine = retrievalEngine,
                apiService = knowledgeApi,
                documentDao = db.savedDocumentDao(),
                documentProcessor = docProc,
                noteDao = db.noteDao()
            )
            val brain = JasperBrain(
                inputEngine = InputUnderstandingEngine(),
                toolRegistry = toolRegistry,
                localLlmEngine = LocalLlmEngine(context, diagnostics = diagnostics),
                fallbackEngine = FallbackReasoningEngine(toolRegistry, docProc),
                cloudAiEngine = CloudAiEngine(SelfHostedAiClient(okHttp), diagnostics = diagnostics),
                onlineRouterOverride = OnlineProviderRouter.createDefault(
                    CloudAiEngine(SelfHostedAiClient(okHttp), diagnostics = diagnostics),
                    SelfHostedAiClient(okHttp)
                ),
                documentProcessor = docProc,
                diagnostics = diagnostics,
                selfHostedAiClient = SelfHostedAiClient(okHttp)
            )
            val cfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/v1").toString(),
                modelName = "gpt-4o-mini",
                apiToken = "sk-test-8-prompts-1234"
            )
            val settings = UserSettingsRecord(userId = "u1")

            suspend fun runPrompt(prompt: String): BrainStreamEvent.Completed {
                val events = brain.processMessageStream(
                    userId = "u1",
                    userInput = prompt,
                    conversationHistory = emptyList(),
                    memories = emptyList(),
                    attachedDocs = emptyList(),
                    settings = settings,
                    isOnline = true,
                    serverConfig = cfg
                ).toList()
                assertTrue(events.filterIsInstance<BrainStreamEvent.Failed>().isEmpty())
                val completed = events.filterIsInstance<BrainStreamEvent.Completed>()
                assertEquals("Prompt '$prompt' must complete exactly once", 1, completed.size)
                return completed.single()
            }

            // 1. Hello, how are you?
            val p1 = runPrompt("Hello, how are you?")
            assertEquals("Standard", p1.engineMode)
            assertFalse(p1.finalText.contains("Daniel Johnston", ignoreCase = true))

            // 2. Who are you?
            val p2 = runPrompt("Who are you?")
            assertTrue(p2.finalText.contains("Jasper", ignoreCase = true))

            // 3. Explain artificial intelligence in simple language.
            val p3 = runPrompt("Explain artificial intelligence in simple language.")
            assertTrue(p3.finalText.contains("intelligence", ignoreCase = true))

            // 4. Calculate 125 × 48. (deterministic MathEvaluator, zero server calls!)
            val requestsBeforeMath = server.requestCount
            val p4 = runPrompt("Calculate 125 × 48.")
            assertEquals(requestsBeforeMath, server.requestCount)
            assertTrue("Expected 6000 in '${p4.finalText}'", p4.finalText.contains("6000"))

            // 5. Write a Python calculator program.
            val p5 = runPrompt("Write a Python calculator program.")
            assertTrue(p5.finalText.contains("```python"))
            assertTrue(p5.finalText.contains("def calculate"))

            // 6. Explain the difference between RAM and storage.
            val p6 = runPrompt("Explain the difference between RAM and storage.")
            assertTrue(p6.finalText.contains("RAM") && p6.finalText.contains("storage", ignoreCase = true))

            // 7. Give me today's date. (deterministic DateCalculator, zero server calls!)
            val requestsBeforeDate = server.requestCount
            val p7 = runPrompt("Give me today's date.")
            assertEquals(requestsBeforeDate, server.requestCount)
            assertTrue(p7.finalText.contains("Today's date", ignoreCase = true))

            // 8. Explain a difficult topic in detail.
            val p8 = runPrompt("Explain a difficult topic in detail.")
            assertTrue(p8.finalText.contains("## Quantum Entanglement"))

            assertEquals(6, server.requestCount)
            assertEquals(0, diagnostics.snapshot().duplicateGenerationBlockedCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `offline optimization accelerates repeated queries with cache and tunes ram-aware context windows`() = runBlocking {
        val lowMidReport = DeviceCapabilityReport(
            totalRamMb = 4000L,
            availableRamMb = 1400L,
            freeStorageMb = 8000L,
            cpuCores = 8,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            supportsMediaPipeLocalLlm = true,
            recommendedMaxModelMb = 900L,
            limitationSummary = "",
            memoryPressure = MemoryPressureLevel.MODERATE
        )
        assertEquals(1024, DeviceCapabilityChecker.recommendedContextSize(lowMidReport, modelSizeMb = 700L))

        val midPlusReport = DeviceCapabilityReport(
            totalRamMb = 6000L,
            availableRamMb = 2600L,
            freeStorageMb = 12000L,
            cpuCores = 8,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            supportsMediaPipeLocalLlm = true,
            recommendedMaxModelMb = 1600L,
            limitationSummary = "",
            memoryPressure = MemoryPressureLevel.LOW
        )
        assertEquals(1536, DeviceCapabilityChecker.recommendedContextSize(midPlusReport, modelSizeMb = 700L))

        var loadCount = 0
        var completeCount = 0
        val fakeRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(
                modelPath: String,
                contextSize: Int,
                threads: Int,
                temperature: Float,
                topP: Float,
                topK: Int
            ): NativeModelHandle {
                loadCount++
                return object : NativeModelHandle() {}
            }

            override suspend fun complete(
                handle: NativeModelHandle,
                prompt: String,
                systemPrompt: String,
                maxTokens: Int
            ): NativeCompletionResult {
                completeCount++
                return NativeCompletionResult(
                    text = "Offline answer #$completeCount",
                    tokensGenerated = 6,
                    tokensPerSecond = 24f
                )
            }

            override fun releaseModel(handle: NativeModelHandle) = Unit
        }

        val modelFile = File(context.cacheDir, "fake_offline_cache_model.gguf")
        FileOutputStream(modelFile).use { out ->
            out.write(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0))
            out.write(ByteArray(128))
        }
        try {
            val engine = LocalLlmEngine(context, fakeRuntime, diagnostics)
            val loadFirst = engine.loadModel(
                modelId = "qwen3_0_6b",
                modelPath = modelFile.absolutePath,
                minRamMb = 0L,
                displayName = "Offline Assistant"
            )
            assertTrue(loadFirst.isSuccess)

            val firstRun = engine.generateStreaming(
                prompt = "What is RAM?",
                userQueryHint = "What is RAM?"
            ).toList()
            assertEquals("Offline answer #1", firstRun.last())
            assertEquals(1, loadCount)
            assertEquals(1, completeCount)

            // Identical offline query while resident hits LRU cache without re-running native inference
            val secondRun = engine.generateStreaming(
                prompt = "What is RAM?",
                userQueryHint = "What is RAM?"
            ).toList()
            assertEquals("Offline answer #1", secondRun.last())
            assertEquals(1, completeCount)

            // Unload clears resident handle & cache cleanly
            engine.unloadModel()
            val loadSecond = engine.loadModel(
                modelId = "qwen3_0_6b",
                modelPath = modelFile.absolutePath,
                minRamMb = 0L,
                displayName = "Offline Assistant"
            )
            assertTrue(loadSecond.isSuccess)

            val thirdRun = engine.generateStreaming(
                prompt = "What is RAM?",
                userQueryHint = "What is RAM?"
            ).toList()
            assertEquals("Offline answer #2", thirdRun.last())
            assertEquals(2, loadCount)
            assertEquals(2, completeCount)
        } finally {
            modelFile.delete()
        }
    }

    @Test
    fun `model discovery handles multiple server formats, recovers from upstream vendor 401 and 402 errors, and caches working model`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val client = SelfHostedAiClient(
                OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build()
            )

            // Verify diverse model-list JSON formats
            val arrayModels = client.parseDiscoveredModels("""["gpt-4o-mini", "text-embedding-3-small", "whisper-1"]""")
            assertEquals(3, arrayModels.size)
            assertTrue(arrayModels[0].chatCapable)
            assertFalse(arrayModels[1].chatCapable)
            assertFalse(arrayModels[2].chatCapable)

            val ollamaModels = client.parseDiscoveredModels("""{"models":[{"name":"llama3.2:latest","model":"llama3.2:latest"}]}""")
            assertEquals(listOf("llama3.2:latest"), ollamaModels.map { it.id })

            // Simulate TokenDance-style multi-vendor gateway when Secrets specify modelName = "OpenAI":
            // 1. GET /v1/models returns multiple vendors + non-chat embedding model
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "object": "list",
                      "data": [
                        {"id": "openai/text-embedding-3-small", "owned_by": "openai"},
                        {"id": "openai/gpt-6-luna", "owned_by": "openai"},
                        {"id": "openai/gpt-5.6-luna", "owned_by": "openai"},
                        {"id": "deepseek/deepseek-v4.1-flash", "owned_by": "deepseek"},
                        {"id": "qwen/qwen3.8-flash", "owned_by": "qwen"}
                      ]
                    }
                    """.trimIndent()
                )
            )
            // 2. First OpenAI model rejects with upstream 401 User not found
            server.enqueue(
                MockResponse().setResponseCode(401)
                    .setBody("""{"error":{"message":"User not found.","type":"authentication_error","code":"upstream_error"}}""")
            )
            // 3. Second OpenAI model hits spending limit HTTP 402
            server.enqueue(
                MockResponse().setResponseCode(402)
                    .setBody("""{"error":{"message":"A user or API Key spending limit has been reached.","code":"api_key_daily_limit"}}""")
            )
            // 4. DeepSeek representative fails HTTP 401
            server.enqueue(
                MockResponse().setResponseCode(401)
                    .setBody("""{"error":{"message":"User not found.","type":"authentication_error","code":"upstream_error"}}""")
            )
            // 5. Qwen representative succeeds with real streamed SSE response (including reasoning_content preamble!)
            val turn1Sse = listOf(
                """data: {"choices":[{"delta":{"content":"","reasoning_content":"Thinking..."}}]}""",
                """data: {"choices":[{"delta":{"content":"Hello! I'm doing great — how can I help?"}}]}""",
                """data: [DONE]"""
            ).joinToString("\n\n") + "\n\n"
            server.enqueue(MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(turn1Sse))

            // 6. Second consecutive turn uses cached working model immediately (0 extra /models or failed probes!)
            val turn2Sse = """data: {"choices":[{"delta":{"content":"Follow-up answer with history intact."}}]}""" + "\n\ndata: [DONE]\n\n"
            server.enqueue(MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(turn2Sse))

            val cfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/v1").toString(),
                modelName = "OpenAI",
                apiToken = "td_live_mock_gateway_key_9999"
            )

            val turn1 = client.generateStreaming(
                config = cfg,
                systemInstructions = "You are Jasper.",
                priorHistory = emptyList(),
                promptBlock = "Hello"
            ).toList()
            assertEquals("Hello! I'm doing great — how can I help?", turn1.last())
            assertFalse(turn1.last().contains("Thinking"))

            val turn2 = client.generateStreaming(
                config = cfg,
                systemInstructions = "You are Jasper.",
                priorHistory = listOf(
                    LocalMessageEntity(
                        id = "u1", userId = "u1", conversationId = "c1", role = "user", content = "Hello",
                        engineMode = "Standard", citationsJson = "[]", attachmentsJson = "[]", agentRunId = "",
                        errorFlag = false, createdAtMillis = 1L, updatedAtMillis = 1L
                    ),
                    LocalMessageEntity(
                        id = "a1", userId = "u1", conversationId = "c1", role = "assistant", content = turn1.last(),
                        engineMode = "Standard", citationsJson = "[]", attachmentsJson = "[]", agentRunId = "",
                        errorFlag = false, createdAtMillis = 2L, updatedAtMillis = 2L
                    )
                ),
                promptBlock = "Can you elaborate?"
            ).toList()
            assertEquals("Follow-up answer with history intact.", turn2.last())

            // Verify exact request trace: 1 GET /v1/models + 3 failed vendor probes + 1 working turn1 + 1 direct turn2 = 6
            assertEquals(6, server.requestCount)
            assertEquals("/v1/models", server.takeRequest().path)
            assertEquals("openai/gpt-6-luna", org.json.JSONObject(server.takeRequest().body.readUtf8()).getString("model"))
            assertEquals("openai/gpt-5.6-luna", org.json.JSONObject(server.takeRequest().body.readUtf8()).getString("model"))
            assertEquals("deepseek/deepseek-v4.1-flash", org.json.JSONObject(server.takeRequest().body.readUtf8()).getString("model"))
            assertEquals("qwen/qwen3.8-flash", org.json.JSONObject(server.takeRequest().body.readUtf8()).getString("model"))
            val turn2Body = org.json.JSONObject(server.takeRequest().body.readUtf8())
            assertEquals("qwen/qwen3.8-flash", turn2Body.getString("model"))
            assertEquals(4, turn2Body.getJSONArray("messages").length())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `jasper brain falls back to local offline model cleanly when all online providers fail`() = runBlocking {
        val server = MockWebServer()
        server.start()
        val modelFile = File(context.cacheDir, "fake_fallback_model.gguf")
        FileOutputStream(modelFile).use { out ->
            out.write(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0))
            out.write(ByteArray(128))
        }
        try {
            // Enqueue 400 invalid_model + empty /models so private server fails before streaming
            server.enqueue(
                MockResponse().setResponseCode(400)
                    .setBody("""{"error":{"message":"Select a model returned by GET /v1/models.","code":"invalid_model"}}""")
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))

            val fakeRuntime = object : LlamaNativeRuntime {
                override suspend fun loadModel(
                    modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int
                ): NativeModelHandle = object : NativeModelHandle() {}

                override suspend fun complete(
                    handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int
                ): NativeCompletionResult = NativeCompletionResult(
                    text = "Offline assistant reply without internet.",
                    tokensGenerated = 6,
                    tokensPerSecond = 20f
                )

                override fun releaseModel(handle: NativeModelHandle) = Unit
            }

            val okHttp = OkHttpClient.Builder().build()
            val knowledgeApi = KnowledgeApiService(okHttp)
            val retrievalEngine = KnowledgeRetrievalEngine(knowledgeApi, db.knowledgeCacheDao())
            val docProc = DocumentProcessor(context)
            val toolRegistry = ToolRegistry(
                knowledgeEngine = retrievalEngine,
                apiService = knowledgeApi,
                documentDao = db.savedDocumentDao(),
                documentProcessor = docProc,
                noteDao = db.noteDao()
            )
            val selfHosted = SelfHostedAiClient(okHttp)
            val cloudAi = CloudAiEngine(selfHosted, diagnostics = diagnostics)
            // Router with only the failing configured server so all online providers fail in Robolectric
            val router = OnlineProviderRouter(
                providers = listOf(com.example.intelligence.PrivateServerOnlineProvider(selfHosted))
            )
            val brain = JasperBrain(
                inputEngine = InputUnderstandingEngine(),
                toolRegistry = toolRegistry,
                localLlmEngine = LocalLlmEngine(context, fakeRuntime, diagnostics),
                fallbackEngine = FallbackReasoningEngine(toolRegistry, docProc),
                cloudAiEngine = cloudAi,
                onlineRouterOverride = router,
                documentProcessor = docProc,
                diagnostics = diagnostics,
                selfHostedAiClient = selfHosted
            )
            val entity = DownloadedModelEntity(
                modelId = "qwen3_0_6b",
                userId = "u1",
                displayName = "Offline Assistant",
                repoId = "local",
                fileName = modelFile.name,
                downloadUrl = "",
                localPath = modelFile.absolutePath,
                expectedSizeBytes = modelFile.length(),
                actualSizeBytes = modelFile.length(),
                sha256Hex = "",
                verified = true,
                minRamMb = 0L,
                parameterLabel = "0.6B",
                quantization = "Q4_K_M",
                engineType = "llamacpp",
                downloadedAtMillis = 1L
            )
            val cfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/v1").toString(),
                modelName = "bad-model-id",
                apiToken = "sk-test-offline-fallback-1234"
            )

            val events = brain.processMessageStream(
                userId = "u1",
                userInput = "Explain quantum physics simply.",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                activeModel = entity,
                settings = UserSettingsRecord(userId = "u1"),
                isOnline = true,
                serverConfig = cfg
            ).toList()

            val failed = events.filterIsInstance<BrainStreamEvent.Failed>()
            assertTrue("Expected offline fallback rather than error", failed.isEmpty())
            val completed = events.filterIsInstance<BrainStreamEvent.Completed>().single()
            assertEquals("Offline Offline Assistant", completed.engineMode)
            assertEquals("Offline assistant reply without internet.", completed.finalText)
        } finally {
            modelFile.delete()
            server.shutdown()
        }
    }

    @Test
    fun `obsidian backdrop and uniform typing dots mount cleanly`() {
        composeRule.setContent {
            JasperTheme {
                ObsidianTexturedBackground {
                    JasperTypingDots(
                        animationsEnabled = true,
                        modifier = Modifier.testTag("jasper_typing_dots")
                    )
                }
            }
        }
        composeRule.onNodeWithTag("jasper_typing_dots").assertIsDisplayed()
    }
}
