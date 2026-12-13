package com.example

import android.content.Context
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.core.MemoryPressureLevel
import com.example.core.ThermalState
import com.example.data.model.AttachmentInfo
import com.example.data.model.Conciseness
import com.example.data.model.UserSettingsRecord
import com.example.intelligence.AiErrorKind
import com.example.intelligence.AiPerformanceDiagnostics
import com.example.intelligence.CloudAiEngine
import com.example.intelligence.LlamaNativeRuntime
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.NativeCompletionResult
import com.example.intelligence.NativeModelHandle
import com.example.intelligence.TaskIntent
import com.example.core.configureAppCheck
import com.example.ui.screens.JasperSplashScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperComposerBorder
import com.example.ui.theme.JasperComposerBorderFocused
import com.example.ui.theme.JasperComposerSurface
import com.example.ui.theme.JasperMidnightNavy
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperRayTint
import com.example.ui.theme.JasperSpotlightGlow
import com.example.ui.theme.JasperTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class JasperSpotlightAndEngineUpgradeTest {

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
    fun `spotlight theme tokens use deep obsidian black, midnight navy undertone, and monochrome accents`() {
        assertEquals(Color(0xFF131315), JasperBackground)
        assertEquals(Color(0xFF0E0E10), JasperMidnightNavy)
        assertEquals(Color(0xFF201F21), JasperComposerSurface)
        assertEquals(Color(0x24FFFFFF), JasperComposerBorder)
        assertEquals(Color(0x47FFFFFF), JasperComposerBorderFocused)
        assertEquals(Color(0xFFFFFFFF), JasperPrimary)
        assertEquals(Color(0xFFFFFFFF), JasperSpotlightGlow)
        assertEquals(Color(0xFFF4F4F5), JasperRayTint)
        assertTrue(JasperBackground.luminance() < 0.01f)
        assertTrue(JasperMidnightNavy.luminance() < 0.02f)
        assertTrue(JasperComposerSurface.luminance() < 0.03f)
    }

    @Test
    fun `redesigned composer bar preserves all Jasper actions and keeps brand identity free of LiLi`() {
        var sentText = ""
        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Jasper User",
                    userEmail = null,
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = null,
                    messages = emptyList(),
                    pendingAttachments = emptyList(),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u_theme"),
                    isOnline = true,
                    isGenerating = false,
                    generationStatus = "",
                    streamingContent = "",
                    errorBanner = null,
                    onDismissError = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onSendMessage = { sentText = it },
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

        // Verify reference competitor branding is NOT copied
        assertEquals(0, composeRule.onAllNodesWithText("LiLi", substring = true, ignoreCase = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Upgrade", substring = true, ignoreCase = true).fetchSemanticsNodes().size)

        // Verify composer controls are clean: only + menu, text input, and Send/Stop
        composeRule.onNodeWithTag("composer_plus_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_image_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_file_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_voice_button").assertDoesNotExist()
        composeRule.onNodeWithTag("send_message_button").assertIsDisplayed().assertIsNotEnabled()

        // Tapping + reveals Camera, Gallery Image, and Document options
        composeRule.onNodeWithTag("composer_plus_button").performClick()
        composeRule.onNodeWithTag("attach_bottom_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_camera_button").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_image_button").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_document_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_plus_button").performClick()

        // Typing enables send and dispatches message
        composeRule.onNodeWithTag("chat_input_field").performTextInput("Hello Jasper spotlight theme")
        composeRule.onNodeWithTag("send_message_button").assertIsEnabled().performClick()
        assertEquals("Hello Jasper spotlight theme", sentText)
    }

    @Test
    fun `online AI error classifier accurately covers all 9+ failure scenarios and sanitization safety`() {
        val scenarios = listOf(
            IllegalStateException("API_KEY_INVALID: Permission denied") to AiErrorKind.INVALID_CONFIG,
            RuntimeException("429 RESOURCE_EXHAUSTED quota exceeded") to AiErrorKind.QUOTA_EXCEEDED,
            RuntimeException("HTTP 404 NOT_FOUND: model not found") to AiErrorKind.UNSUPPORTED_MODEL,
            UnknownHostException("Unable to resolve host generativelanguage.googleapis.com") to AiErrorKind.NETWORK_OFFLINE,
            RuntimeException("HTTP 504 deadline exceeded timeout") to AiErrorKind.TIMEOUT,
            SocketTimeoutException("Read timed out") to AiErrorKind.TIMEOUT,
            RuntimeException("500 Internal server error") to AiErrorKind.SERVER_ERROR,
            RuntimeException("503 Service unavailable overloaded") to AiErrorKind.OVERLOADED,
            SerializationException("Unexpected JSON token malformed response") to AiErrorKind.MALFORMED_RESPONSE,
            IllegalArgumentException("Attached image 'huge.jpg' exceeds the 25 MB limit.") to AiErrorKind.INVALID_ATTACHMENT,
            IllegalStateException("Your session has expired (401 Unauthenticated)") to AiErrorKind.AUTH_EXPIRED,
            IllegalStateException("App Check attestation rejected 403") to AiErrorKind.APP_CHECK_FAILED,
            IllegalStateException("Local model returned an empty response") to AiErrorKind.EMPTY_RESPONSE
        )

        scenarios.forEach { (err, expectedKind) ->
            assertEquals("Misclassified error: ${err.message}", expectedKind, CloudAiEngine.classifyServiceError(err))
            val sanitized = CloudAiEngine.sanitizeServiceError(err)
            assertTrue("Sanitized message must be non-blank", sanitized.isNotBlank())
            assertFalse("Must never leak API key strings", sanitized.contains("API_KEY_INVALID"))
            assertFalse("Must never leak Gemini internal branding", sanitized.contains("gemini", ignoreCase = true))
        }

        // Verify failover eligibility: model 404 / 500 / 429 fail over cleanly; invalid config & oversized attachments fail fast
        assertTrue(CloudAiEngine.isTransientAiFailure(RuntimeException("404 model not found")))
        assertTrue(CloudAiEngine.isTransientAiFailure(RuntimeException("500 internal server error")))
        assertTrue(CloudAiEngine.isTransientAiFailure(RuntimeException("429 quota exceeded")))
        assertFalse(CloudAiEngine.isTransientAiFailure(IllegalStateException("API_KEY_INVALID")))
        assertFalse(CloudAiEngine.isTransientAiFailure(IllegalArgumentException("Attachment exceeds 25 MB limit")))
    }

    @Test
    fun `offline speed optimizations tune threads, lean KV cache, reuse handles, and avoid needless double passes`() = runBlocking {
        // 1. Thread & KV tuning
        val healthyOctaCore = DeviceCapabilityReport(
            totalRamMb = 8192L,
            availableRamMb = 4200L,
            freeStorageMb = 12000L,
            cpuCores = 8,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            supportsMediaPipeLocalLlm = true,
            recommendedMaxModelMb = 2600L,
            limitationSummary = "Healthy",
            memoryPressure = MemoryPressureLevel.LOW,
            thermalState = ThermalState.NOMINAL
        )
        assertEquals(6, DeviceCapabilityChecker.recommendedThreads(healthyOctaCore))
        assertEquals(2048, DeviceCapabilityChecker.recommendedContextSize(healthyOctaCore, 1223L))

        val hotPhone = healthyOctaCore.copy(thermalState = ThermalState.SEVERE)
        assertEquals(2, DeviceCapabilityChecker.recommendedThreads(hotPhone))

        // 2. Single-pass efficiency & handle reuse
        val tempGguf = File(context.cacheDir, "speed_test_model.gguf").apply {
            outputStream().use { out ->
                out.write(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
                out.write(ByteArray(128))
            }
        }
        try {
            var loadCount = 0
            var completeCount = 0
            val fakeHandle = object : NativeModelHandle() {}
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
                    return fakeHandle
                }

                override suspend fun complete(
                    handle: NativeModelHandle,
                    prompt: String,
                    systemPrompt: String,
                    maxTokens: Int
                ): NativeCompletionResult {
                    completeCount++
                    return NativeCompletionResult(
                        text = "Kotlin coroutines let you write clean asynchronous code effortlessly.",
                        tokensGenerated = 11,
                        tokensPerSecond = 28f
                    )
                }

                override fun releaseModel(handle: NativeModelHandle) {}
            }

            val engine = LocalLlmEngine(
                context = context,
                nativeRuntime = fakeRuntime,
                diagnostics = AiPerformanceDiagnostics()
            )
            assertTrue(engine.loadModel("qwen3-1.7b", tempGguf.absolutePath).isSuccess)
            // Calling loadModel or prewarmIfIdle again reuses resident weights with zero extra load
            assertTrue(engine.loadModel("qwen3-1.7b", tempGguf.absolutePath).isSuccess)
            engine.prewarmIfIdle("qwen3-1.7b", tempGguf.absolutePath)
            assertEquals(1, loadCount)

            val streamed = engine.generateStreaming(
                prompt = "Explain Kotlin coroutines simply",
                maxTokens = LocalLlmEngine.recommendedMaxTokens(
                    userInput = "Explain Kotlin coroutines simply",
                    intent = TaskIntent.CONVERSATIONAL,
                    conciseness = Conciseness.DETAILED
                ),
                userQueryHint = "Explain Kotlin coroutines simply"
            ).toList()

            assertTrue(streamed.isNotEmpty())
            assertEquals(1, completeCount)
            assertTrue(streamed.last().contains("coroutines"))

            // Brief valid 2-word answers no longer trigger double-inference slowdown
            assertFalse(LocalLlmEngine.isSuspiciouslyTruncatedOfflineReply("How are you today?", "Doing great!"))
            // Literally empty or broken 1-word fragments still trigger safe clarity retry
            assertTrue(LocalLlmEngine.isSuspiciouslyTruncatedOfflineReply("Explain gravity clearly", ""))
            assertTrue(LocalLlmEngine.isSuspiciouslyTruncatedOfflineReply("Explain gravity clearly", "Gravity"))
        } finally {
            tempGguf.delete()
        }
    }

    @Test
    fun `splash screen launches directly into video animation and completes without stalling`() {
        var finished = false
        composeRule.setContent {
            JasperTheme {
                JasperSplashScreen(onFinished = { finished = true })
            }
        }
        composeRule.onNodeWithTag("jasper_loading_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_video_surface").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_stage1_logo").assertDoesNotExist()
        assertFalse(finished)

        composeRule.mainClock.advanceTimeBy(4000L)
        composeRule.waitForIdle()
        assertTrue("Splash watchdog must invoke onFinished cleanly", finished)
    }

    @Test
    fun `main activity launches edge-to-edge without main-thread app check or surface stalls`() {
        configureAppCheck(context, null)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertFalse(activity.isFinishing)
        controller.pause().stop().destroy()
    }
}
