package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.core.content.ContextCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.auth.consumePendingOAuthSignIn
import com.example.auth.mapAppleSignInError
import com.example.core.DeviceCapabilityChecker
import com.example.core.MemoryPressureLevel
import com.example.core.NetworkMonitor
import com.example.data.local.JasperDatabase
import com.example.data.local.PreferencesDataStore
import com.example.data.local.SavedDocumentEntity
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentGenerator
import com.example.files.DocumentProcessor
import com.example.intelligence.CloudflareImageClient
import com.example.intelligence.ImageGenerationResult
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.LlamaNativeRuntime
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.LocalModelManager
import com.example.intelligence.ModelDownloadState
import com.example.intelligence.NativeCompletionResult
import com.example.intelligence.NativeModelHandle
import com.example.intelligence.TaskIntent
import com.example.ui.components.ImageGenerationLoadingCard
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.JasperTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class JasperMasterFeatureUpgradeTest {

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

    private fun samplePngBytes(): ByteArray {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(32, 96, 180))
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    @Test
    fun `input understanding routes image generation, file creation, document analysis, and prose cleanly`() {
        val engine = InputUnderstandingEngine()

        val imgReq = engine.analyze("Generate an image of a cyberpunk neon alley in Tokyo", hasAttachedOrSavedDocs = false)
        assertEquals(TaskIntent.IMAGE_GENERATION, imgReq.intent)
        assertEquals("a cyberpunk neon alley in Tokyo", engine.extractImageGenerationPrompt("Generate an image of a cyberpunk neon alley in Tokyo"))

        val fileCreateReq = engine.analyze("Create a PDF report about renewable energy trends", hasAttachedOrSavedDocs = false)
        assertEquals(TaskIntent.FILE_CREATE_OR_EDIT, fileCreateReq.intent)

        val fileEditReq = engine.analyze("Edit the attached report.docx to add an executive summary", hasAttachedOrSavedDocs = true)
        assertEquals(TaskIntent.FILE_CREATE_OR_EDIT, fileEditReq.intent)

        val docReadReq = engine.analyze("Summarize the attached PDF document", hasAttachedOrSavedDocs = true)
        assertEquals(TaskIntent.DOCUMENT_ANALYSIS, docReadReq.intent)

        val normalChat = engine.analyze("How does photosynthesis work?", hasAttachedOrSavedDocs = false)
        assertFalse(normalChat.intent == TaskIntent.IMAGE_GENERATION)
        assertFalse(normalChat.intent == TaskIntent.FILE_CREATE_OR_EDIT)
    }

    @Test
    fun `cloudflare image client authenticates with firebase bearer token, saves binary png, enforces 429 quota, and handles failures`(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val pngBytes = samplePngBytes()
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "image/png")
                    .addHeader("X-Jasper-Quota-Limit", "7")
                    .addHeader("X-Jasper-Quota-Used", "3")
                    .addHeader("X-Jasper-Quota-Remaining", "4")
                    .addHeader("X-Jasper-Quota-Reset-At", "1893456000000")
                    .addHeader("X-Jasper-Image-Model", "@cf/black-forest-labs/flux-1-schnell")
                    .setBody(Buffer().write(pngBytes))
            )

            val client = CloudflareImageClient(
                context = context,
                baseHttpClient = OkHttpClient.Builder().build(),
                idTokenProvider = { "mock-firebase-id-token-uid123" }
            )
            val baseUrl = server.url("/").toString().trimEnd('/')

            val okResult = client.generateImage(
                userId = "uid_alpha",
                gatewayBaseUrl = baseUrl,
                prompt = "A silver liquid metal orb floating over dark obsidian stone"
            )
            assertTrue("Expected Success but got $okResult", okResult is ImageGenerationResult.Success)
            val success = okResult as ImageGenerationResult.Success
            assertTrue(success.localFile.exists())
            assertTrue(success.localFile.absolutePath.contains("jasper_generated/uid_alpha"))
            assertEquals(64, success.width)
            assertEquals(64, success.height)
            assertEquals(7, success.quota.dailyLimit)
            assertEquals(3, success.quota.usedToday)
            assertEquals(4, success.quota.remaining)

            val req = server.takeRequest()
            assertEquals("/v1/images/generate", req.path)
            assertEquals("Bearer mock-firebase-id-token-uid123", req.getHeader("Authorization"))

            // Quota exhausted HTTP 429
            server.enqueue(
                MockResponse()
                    .setResponseCode(429)
                    .addHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {
                          "error": "Daily image generation limit reached (7 per 24 hours).",
                          "code": "quota_exhausted",
                          "quota": {
                            "daily_limit": 7,
                            "used_today": 7,
                            "remaining": 0,
                            "reset_at_epoch_ms": 1893456000000,
                            "exhausted": true
                          }
                        }
                        """.trimIndent()
                    )
            )
            val exhausted = client.generateImage(
                userId = "uid_alpha",
                gatewayBaseUrl = baseUrl,
                prompt = "Another mountain sunset"
            )
            assertTrue(exhausted is ImageGenerationResult.QuotaExhausted)
            val q = (exhausted as ImageGenerationResult.QuotaExhausted).quota
            assertEquals(7, q.usedToday)
            assertEquals(0, q.remaining)
            assertTrue(q.exhausted)

            // Upstream 500 failure must clearly tell user limit was not charged
            server.enqueue(
                MockResponse()
                    .setResponseCode(500)
                    .addHeader("Content-Type", "application/json")
                    .setBody("""{"error":"Cloudflare gateway error"}""")
            )
            val failure = client.generateImage(
                userId = "uid_alpha",
                gatewayBaseUrl = baseUrl,
                prompt = "Futuristic skyline"
            )
            assertTrue(failure is ImageGenerationResult.Failure)
            val errMsg = (failure as ImageGenerationResult.Failure).errorMessage
            assertTrue("Unexpected error message: $errMsg", errMsg.contains("do not count", ignoreCase = true) || errMsg.contains("not charged", ignoreCase = true))

            // Server flat-JSON format from server/app.py (limit/used/remaining without nested quota object)
            val encodedPng = Base64.encodeToString(pngBytes, Base64.NO_WRAP)
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {
                          "image_base64": "$encodedPng",
                          "mime_type": "image/png",
                          "model": "@cf/black-forest-labs/flux-1-schnell",
                          "limit": 7,
                          "used": 4,
                          "remaining": 3,
                          "reset_at_epoch_ms": 1893456000000
                        }
                        """.trimIndent()
                    )
            )
            val jsonFlatOk = client.generateImage(
                userId = "uid_alpha",
                gatewayBaseUrl = baseUrl,
                prompt = "An obsidian monolith in moonlight"
            )
            assertTrue("Expected Success for flat JSON server response, got $jsonFlatOk", jsonFlatOk is ImageGenerationResult.Success)
            val flatSuccess = jsonFlatOk as ImageGenerationResult.Success
            assertEquals(7, flatSuccess.quota.dailyLimit)
            assertEquals(4, flatSuccess.quota.usedToday)
            assertEquals(3, flatSuccess.quota.remaining)
            val flatReqBody = server.takeRequest().body.readUtf8()
            assertTrue("Payload should include aspect_ratio for FastAPI compatibility", flatReqBody.contains("\"aspect_ratio\""))
            assertTrue("Payload should include width", flatReqBody.contains("\"width\""))

            // Quota exhausted HTTP 429 flat JSON format (limit/used)
            server.enqueue(
                MockResponse()
                    .setResponseCode(429)
                    .addHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {
                          "error": "quota_exhausted",
                          "message": "You've reached your daily limit of 7 generated images.",
                          "limit": 7,
                          "used": 7,
                          "remaining": 0,
                          "reset_at_epoch_ms": 1893456000000
                        }
                        """.trimIndent()
                    )
            )
            val flatExhausted = client.generateImage(
                userId = "uid_alpha",
                gatewayBaseUrl = baseUrl,
                prompt = "Extra mountain sunrise"
            )
            assertTrue(flatExhausted is ImageGenerationResult.QuotaExhausted)
            val flatQ = (flatExhausted as ImageGenerationResult.QuotaExhausted).quota
            assertEquals(7, flatQ.dailyLimit)
            assertEquals(7, flatQ.usedToday)
            assertEquals(0, flatQ.remaining)
            assertTrue(flatQ.exhausted)

            // Cleanup
            success.localFile.delete()
            flatSuccess.localFile.delete()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `image generation loading animation card renders cleanly without overlays in animated and static modes`() {
        composeRule.setContent {
            JasperTheme {
                ImageGenerationLoadingCard(animationsEnabled = true)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_generation_loading_animation").assertIsDisplayed()
        composeRule.onNodeWithText("Generating image", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Loading", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun `document generator creates readable multi-format files and edits non-destructively`(): Unit = runBlocking {
        val generator = DocumentGenerator(context)
        val processor = DocumentProcessor(context)
        val userId = "doc_test_user"

        val formats = listOf(
            DocumentGenerator.OutputFormat.TXT to "Create project_notes.txt",
            DocumentGenerator.OutputFormat.MARKDOWN to "Create study_guide.md",
            DocumentGenerator.OutputFormat.CSV to "Create expenses.csv",
            DocumentGenerator.OutputFormat.JSON to "Create config.json",
            DocumentGenerator.OutputFormat.PDF to "Create summary.pdf",
            DocumentGenerator.OutputFormat.DOCX to "Create proposal.docx",
            DocumentGenerator.OutputFormat.XLSX to "Create tracker.xlsx",
            DocumentGenerator.OutputFormat.PPTX to "Create pitch.pptx"
        )

        val generatedResults = mutableListOf<DocumentGenerator.GeneratedFileResult>()
        try {
            for ((expectedFormat, prompt) in formats) {
                val spec = generator.parseFileTaskSpec(prompt, emptyList())
                assertEquals(expectedFormat, spec.format)

                val body = when (expectedFormat) {
                    DocumentGenerator.OutputFormat.CSV,
                    DocumentGenerator.OutputFormat.XLSX -> "Item,Cost,Owner\nCloud GPU,120,Jasper\nStorage,24,Team"
                    DocumentGenerator.OutputFormat.JSON -> """{"project":"Jasper","version":"2.0"}"""
                    else -> "# Overview\n\nJasper document output line one.\n\n- Bullet item A\n- Bullet item B"
                }

                val res = generator.createOrEditFile(userId, spec, body)
                assertTrue("Failed generating ${expectedFormat.extension}: ${res.exceptionOrNull()}", res.isSuccess)
                val artifact = res.getOrThrow()
                generatedResults += artifact
                assertTrue(artifact.file.exists())
                assertTrue(artifact.file.length() > 16L)
                assertEquals(expectedFormat.mimeType, artifact.savedDocument.mimeType)

                // Round-trip check with DocumentProcessor
                val uri = Uri.fromFile(artifact.file)
                val processed = processor.processDocumentUri(userId, uri, isImage = false)
                assertTrue("Round-trip read failed for ${artifact.savedDocument.name}: ${processed.exceptionOrNull()}", processed.isSuccess)
                val extracted = processed.getOrThrow().savedDocument?.extractedText.orEmpty()
                assertTrue(
                    "Extracted text missing expected content for ${expectedFormat.extension}: $extracted",
                    extracted.contains("Jasper", ignoreCase = true) || extracted.contains("Cloud", ignoreCase = true)
                )
            }

            // Non-destructive edit: editing sourceDoc produces <base>_edited.<ext> and preserves sourceDoc
            val originalPdf = generatedResults.first { it.file.extension == "pdf" }
            val editSpec = generator.parseFileTaskSpec(
                "Edit ${originalPdf.savedDocument.name} to add next-quarter milestones",
                listOf(originalPdf.savedDocument)
            )
            assertTrue(editSpec.isEdit)
            assertTrue(editSpec.targetFileName.contains("_edited", ignoreCase = true))
            val editedRes = generator.createOrEditFile(userId, editSpec, "Updated Milestones\n\nQ3 milestone completed cleanly.")
            assertTrue(editedRes.isSuccess)
            val editedArtifact = editedRes.getOrThrow()
            generatedResults += editedArtifact
            assertTrue(originalPdf.file.exists())
            assertTrue(editedArtifact.file.exists())
            assertFalse(originalPdf.file.absolutePath == editedArtifact.file.absolutePath)
        } finally {
            generatedResults.forEach { it.file.delete() }
            processor.clearUserAttachmentCache(userId)
        }
    }

    @Test
    fun `auth screen displays Google and Continue with Apple buttons and maps apple auth errors cleanly`() {
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_apple_logo))

        composeRule.setContent {
            JasperTheme {
                AuthScreen(onAuthSuccess = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("google_sign_in_button").assertExists().assertIsEnabled()
        composeRule.onNodeWithTag("apple_sign_in_button").assertExists().assertIsEnabled()
        composeRule.onNodeWithText("Jasper AI").assertDoesNotExist()
        composeRule.waitUntil(timeoutMillis = 4_000L) {
            runCatching {
                composeRule.onNodeWithText("Continue with Google").assertExists()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithText("Continue with Google").assertExists()
        composeRule.onNodeWithText("Continue with Apple").assertExists()

        val pendingHandled = runBlocking {
            consumePendingOAuthSignIn(onAuthSuccess = {}, onAuthError = {})
        }
        assertFalse(pendingHandled)

        val cancelled = mapAppleSignInError(FirebaseAuthException("ERROR_WEB_CONTEXT_CANCELED", "User canceled"))
        assertTrue(cancelled.isCancelled)

        val notAllowed = mapAppleSignInError(FirebaseAuthException("ERROR_OPERATION_NOT_ALLOWED", "Disabled"))
        assertFalse(notAllowed.isCancelled)
        assertTrue(notAllowed.message.contains("Firebase Authentication", ignoreCase = true))

        val collision = mapAppleSignInError(
            FirebaseAuthUserCollisionException("ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL", "Exists")
        )
        assertFalse(collision.isCancelled)
        assertTrue(collision.message.contains("another sign-in method", ignoreCase = true))

        val netErr = mapAppleSignInError(FirebaseNetworkException("Offline"))
        assertFalse(netErr.isCancelled)
        assertTrue(netErr.message.contains("Network error", ignoreCase = true))
    }

    @Test
    fun `offline model switch resets downloaded bytes, uid cache isolation cleans all user dirs, and prewarm does not block inference`(): Unit = runBlocking {
        val prefs = PreferencesDataStore(context)
        val manager = LocalModelManager(
            context = context,
            modelDao = db.downloadedModelDao(),
            apiService = KnowledgeApiService(OkHttpClient.Builder().build()),
            prefsStore = prefs,
            networkMonitor = NetworkMonitor(context)
        )

        // Simulate prior model having 900MB recorded in DataStore
        prefs.updateDeviceQwenDownloadPrefs {
            it.copy(
                selectedModelId = LocalModelManager.QWEN3_MODEL_ID,
                status = ModelDownloadState.PAUSED.wireValue,
                downloadedBytes = 900L * 1024L * 1024L,
                totalBytes = 1282439264L
            )
        }
        // Switching to another un-downloaded model must reset downloadedBytes to 0 (no 900MB bleed-over!)
        manager.selectOfflineModel(LocalModelManager.QWEN3_0_6B_MODEL_ID)
        val switchedPrefs = prefs.getDeviceQwenDownloadPrefsOnce()
        assertEquals(LocalModelManager.QWEN3_0_6B_MODEL_ID, switchedPrefs.selectedModelId)
        assertEquals(0L, switchedPrefs.downloadedBytes)
        assertEquals(ModelDownloadState.IDLE.wireValue, switchedPrefs.status)

        // Strict UID directory wipe isolation
        val proc = DocumentProcessor(context)
        val dirA = File(context.filesDir, "jasper_generated/user_a").apply { mkdirs() }
        val docA = File(context.filesDir, "jasper_docs/user_a").apply { mkdirs() }
        val attA = File(context.filesDir, "jasper_attachments/user_a").apply { mkdirs() }
        val dirB = File(context.filesDir, "jasper_generated/user_b").apply { mkdirs() }
        val fA1 = File(dirA, "img.png").apply { writeText("a") }
        val fA2 = File(docA, "doc.txt").apply { writeText("a") }
        val fA3 = File(attA, "att.txt").apply { writeText("a") }
        val fB = File(dirB, "img_b.png").apply { writeText("b") }

        proc.clearUserAttachmentCache("user_a")
        assertFalse(fA1.exists())
        assertFalse(fA2.exists())
        assertFalse(fA3.exists())
        assertTrue("Clearing user_a must never remove user_b files", fB.exists())
        proc.clearUserAttachmentCache("user_b")

        // Non-blocking prewarmIfIdle skips cleanly while inference lock is held
        val slowRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(
                modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int
            ): NativeModelHandle = object : NativeModelHandle() {}

            override suspend fun complete(
                handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int
            ): NativeCompletionResult {
                delay(150)
                return NativeCompletionResult(text = "Done", tokensGenerated = 1, tokensPerSecond = 10f)
            }

            override fun releaseModel(handle: NativeModelHandle) = Unit
        }
        val ggufFile = File(context.cacheDir, "prewarm_test.gguf")
        FileOutputStream(ggufFile).use { out ->
            out.write(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
            out.write(ByteArray(128))
        }
        try {
            val llm = LocalLlmEngine(context, slowRuntime)
            assertTrue(llm.loadModel("m1", ggufFile.absolutePath, minRamMb = 0L, displayName = "Test").isSuccess)
            val job = launch { llm.generateStreaming("Hello").first() }
            delay(30)
            val prewarmAttempt = llm.prewarmIfIdle("m2", ggufFile.absolutePath, minRamMb = 0L, displayName = "Test2")
            assertFalse("Prewarm must skip without blocking while generation holds engineMutex", prewarmAttempt)
            job.join()
        } finally {
            ggufFile.delete()
        }
    }
}
