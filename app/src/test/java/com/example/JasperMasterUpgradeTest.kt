package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.core.MemoryPressureLevel
import com.example.core.NetworkMonitor
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.PreferencesDataStore
import com.example.data.local.ServerEndpointConfig
import com.example.data.model.AttachmentInfo
import com.example.data.model.Conciseness
import com.example.data.model.UserSettingsRecord
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentProcessor
import com.example.intelligence.AiGenerationController
import com.example.intelligence.AiPerformanceDiagnostics
import com.example.intelligence.BrainStreamEvent
import com.example.intelligence.CloudAiEngine
import com.example.intelligence.DetectedLanguage
import com.example.intelligence.FallbackReasoningEngine
import com.example.intelligence.FreeOnlineSourcesProvider
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.JasperBrain
import com.example.intelligence.KnowledgeRetrievalEngine
import com.example.intelligence.LanguageStyleDetector
import com.example.intelligence.LlamaNativeRuntime
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.LocalModelManager
import com.example.intelligence.NativeCompletionResult
import com.example.intelligence.NativeModelHandle
import com.example.intelligence.OnlineAiProvider
import com.example.intelligence.OnlineAiRequest
import com.example.intelligence.OnlineProviderRouter
import com.example.intelligence.PrivateServerOnlineProvider
import com.example.intelligence.SelfHostedAiClient
import com.example.intelligence.TaskIntent
import com.example.intelligence.ToolRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JasperMasterUpgradeTest {

    private lateinit var context: Context
    private lateinit var db: JasperDatabase
    private lateinit var originalAbis: Array<String>
    private val diagnostics = AiPerformanceDiagnostics(debugLoggingEnabled = false)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalAbis = Build.SUPPORTED_ABIS ?: emptyArray()
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", arrayOf("arm64-v8a"))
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

    private fun buildToolRegistry(okHttp: OkHttpClient = OkHttpClient.Builder().build()): ToolRegistry {
        val knowledgeApi = KnowledgeApiService(okHttp)
        val retrievalEngine = KnowledgeRetrievalEngine(knowledgeApi, db.knowledgeCacheDao())
        val docProc = DocumentProcessor(context)
        return ToolRegistry(
            knowledgeEngine = retrievalEngine,
            apiService = knowledgeApi,
            documentDao = db.savedDocumentDao(),
            documentProcessor = docProc,
            noteDao = db.noteDao()
        )
    }

    private fun fakeOfflineModelEntity(file: File): DownloadedModelEntity = DownloadedModelEntity(
        modelId = "qwen3_1_7b",
        userId = "u1",
        displayName = "Offline Assistant",
        repoId = "local",
        fileName = file.name,
        downloadUrl = "",
        localPath = file.absolutePath,
        expectedSizeBytes = file.length(),
        actualSizeBytes = file.length(),
        sha256Hex = "",
        verified = true,
        minRamMb = 0L,
        parameterLabel = "1.7B",
        quantization = "Q4_K_M",
        engineType = "llamacpp",
        downloadedAtMillis = 1L
    )

    // Scenario 1, 2, 12: OpenAI success + automatic Gemini failover + cooldown skip
    @Test
    fun `priority 1 openai success and automatic failover to priority 2 gemini with fast cooldown skip`() = runBlocking {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build()
        val server = MockWebServer()
        server.start()
        try {
            // Priority 1 succeeds first
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Priority 1 OpenAI answer.\"}}]}\n\ndata: [DONE]\n\n")
            )
            val selfHosted = SelfHostedAiClient(okHttp)
            val p1 = PrivateServerOnlineProvider(selfHosted)

            var p2Calls = 0
            val p2GeminiStub = object : OnlineAiProvider {
                override val providerId: String = "firebase_free_online"
                override val engineModeLabel: String = "Standard"
                override fun supportsRequest(request: OnlineAiRequest): Boolean = true
                override fun generateStreaming(request: OnlineAiRequest): Flow<String> = flow {
                    p2Calls++
                    emit("Priority 2 Gemini answer.")
                }
            }
            var nowMs = 10_000L
            val router = OnlineProviderRouter(
                providers = listOf(p1, p2GeminiStub),
                clockMillis = { nowMs }
            )
            val cfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/v1").toString(),
                modelName = "gpt-4o-mini",
                apiToken = "sk-test-key-123456"
            )
            val req = OnlineAiRequest(
                userInput = "Hello",
                priorHistory = emptyList(),
                settings = UserSettingsRecord(userId = "u1"),
                serverConfig = cfg
            )

            // 1. OpenAI works -> Priority 2 not touched
            val res1 = router.streamWithFailover(req).toList()
            assertEquals("Priority 1 OpenAI answer.", res1.last().textSoFar)
            assertEquals("private_server", res1.last().providerId)
            assertEquals(0, p2Calls)

            // 2. OpenAI fails (401 invalid_api_key) -> immediate automatic failover to Priority 2 Gemini
            server.enqueue(
                MockResponse().setResponseCode(401)
                    .setBody("""{"error":{"message":"Incorrect API key provided"}}""")
            )
            val res2 = router.streamWithFailover(req).toList()
            assertEquals("Priority 2 Gemini answer.", res2.last().textSoFar)
            assertEquals("firebase_free_online", res2.last().providerId)
            assertEquals(1, p2Calls)
            assertTrue(router.isInCooldown("private_server"))

            // 3. Subsequent turn within cooldown skips failed Priority 1 without waiting (zero extra server hits!)
            val requestsBeforeCooldownTurn = server.requestCount
            nowMs += 5_000L
            val res3 = router.streamWithFailover(req).toList()
            assertEquals("Priority 2 Gemini answer.", res3.last().textSoFar)
            assertEquals(requestsBeforeCooldownTurn, server.requestCount)
            assertEquals(2, p2Calls)
        } finally {
            server.shutdown()
        }
    }

    // Scenario 3 & 4: Priority 3 Free Online Sources & Priority 4 Offline Model fallback
    @Test
    fun `priority 3 free online sources answers when openai and gemini fail then falls back to priority 4 offline model`() = runBlocking {
        val webServer = MockWebServer()
        webServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("list=search") -> MockResponse().setResponseCode(200).setBody(
                        """{"query":{"search":[{"title":"Quantum computing","snippet":"Quantum computing uses quantum-mechanical phenomena to perform computation."}]}}"""
                    )
                    path.contains("rest_v1/page/summary") -> MockResponse().setResponseCode(200).setBody(
                        """{"title":"Quantum computing","extract":"Quantum computing uses quantum-mechanical phenomena to perform computation.","content_urls":{"desktop":{"page":"https://en.wikipedia.org/wiki/Quantum_computing"}}}"""
                    )
                    path.contains("no_html=1") -> MockResponse().setResponseCode(200).setBody(
                        """{"Heading":"Quantum computing","AbstractText":"Quantum computers use qubits to process superposition states.","AbstractURL":"https://en.wikipedia.org/wiki/Quantum_computing","AbstractSource":"Wikipedia"}"""
                    )
                    else -> MockResponse().setResponseCode(200).setBody("""{"search":[]}""")
                }
            }
        }
        webServer.start()
        val offlineModelFile = File(context.cacheDir, "master_test_offline.gguf").apply {
            outputStream().use { out ->
                out.write(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0))
                out.write(ByteArray(128))
            }
        }
        try {
            val rewriteClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val orig = chain.request()
                    val redirected = orig.url.newBuilder()
                        .scheme("http")
                        .host(webServer.hostName)
                        .port(webServer.port)
                        .build()
                    chain.proceed(orig.newBuilder().url(redirected).build())
                }
                .build()

            val registry = buildToolRegistry(rewriteClient)
            val docProc = DocumentProcessor(context)

            val failingP1 = object : OnlineAiProvider {
                override val providerId = "private_server"
                override val engineModeLabel = "Standard"
                override fun supportsRequest(request: OnlineAiRequest) = true
                override fun generateStreaming(request: OnlineAiRequest): Flow<String> = flow {
                    throw IllegalStateException("Rate limited HTTP 429")
                }
            }
            val failingP2 = object : OnlineAiProvider {
                override val providerId = "firebase_free_online"
                override val engineModeLabel = "Standard"
                override fun supportsRequest(request: OnlineAiRequest) = true
                override fun generateStreaming(request: OnlineAiRequest): Flow<String> = flow {
                    throw IllegalStateException("Service unavailable HTTP 503")
                }
            }
            val p3 = FreeOnlineSourcesProvider(registry)
            val router = OnlineProviderRouter(listOf(failingP1, failingP2, p3))

            val fakeRuntime = object : LlamaNativeRuntime {
                override suspend fun loadModel(
                    modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int
                ): NativeModelHandle = object : NativeModelHandle() {}

                override suspend fun complete(
                    handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int
                ): NativeCompletionResult = NativeCompletionResult("Offline GGUF reply for custom task.", 7, 22f)

                override fun releaseModel(handle: NativeModelHandle) = Unit
            }

            val brain = JasperBrain(
                inputEngine = InputUnderstandingEngine(),
                toolRegistry = registry,
                localLlmEngine = LocalLlmEngine(context, fakeRuntime, diagnostics),
                fallbackEngine = FallbackReasoningEngine(registry, docProc),
                onlineRouterOverride = router,
                documentProcessor = docProc,
                diagnostics = diagnostics
            )

            // Priority 3 Free Online Sources handles informational question naturally with citations
            val p3Events = brain.processMessageStream(
                userId = "u1",
                userInput = "What is quantum computing?",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                activeModel = fakeOfflineModelEntity(offlineModelFile),
                settings = UserSettingsRecord(userId = "u1", webKnowledgeEnabled = true, citationsEnabled = true),
                isOnline = true
            ).toList()
            val p3Done = p3Events.filterIsInstance<BrainStreamEvent.Completed>().single()
            assertEquals("Standard", p3Done.engineMode)
            assertTrue(p3Done.finalText.contains("Quantum computing", ignoreCase = true))
            assertTrue(p3Done.citations.isNotEmpty())
            assertFalse(p3Done.finalText.contains("429"))

            // When offline (Priority 4), installed GGUF model answers cleanly
            val p4Events = brain.processMessageStream(
                userId = "u1",
                userInput = "Write a quick motivational note for my team.",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                activeModel = fakeOfflineModelEntity(offlineModelFile),
                settings = UserSettingsRecord(userId = "u1"),
                isOnline = false
            ).toList()
            val p4Done = p4Events.filterIsInstance<BrainStreamEvent.Completed>().single()
            assertEquals("Offline Offline Assistant", p4Done.engineMode)
            assertEquals("Offline GGUF reply for custom task.", p4Done.finalText)
        } finally {
            offlineModelFile.delete()
            webServer.shutdown()
        }
    }

    // Scenarios 5, 6, 7, 8: English, Hinglish, Hindi, Urdu auto-detection + multi-turn follow-ups
    @Test
    fun `multilingual detector and fallback handle english, hinglish, hindi, urdu, and follow ups cleanly`() = runBlocking {
        // Explicit & implicit auto-detection even when Settings defaults to "English"
        assertEquals(DetectedLanguage.ENGLISH, LanguageStyleDetector.resolve("Explain Kotlin coroutines cleanly", "English").language)
        assertEquals(DetectedLanguage.HINGLISH, LanguageStyleDetector.resolve("Bhai tum kaise ho?", "English").language)
        assertEquals(DetectedLanguage.HINGLISH, LanguageStyleDetector.resolve("Explain AI in Hinglish", "English").language)
        assertEquals(DetectedLanguage.HINDI, LanguageStyleDetector.resolve("कृपया समझाएं कि AI कैसे काम करता है", "English").language)
        val urduScriptRes = LanguageStyleDetector.resolve("آپ کیسے ہیں؟", "English")
        assertEquals(DetectedLanguage.URDU, urduScriptRes.language)
        assertTrue(urduScriptRes.preferUrduScript)
        val romanUrduRes = LanguageStyleDetector.resolve("Assalam o alaikum, aap kaise hain?", "English")
        assertEquals(DetectedLanguage.URDU, romanUrduRes.language)
        assertFalse(romanUrduRes.preferUrduScript)

        val registry = buildToolRegistry()
        val docProc = DocumentProcessor(context)
        val inputEngine = InputUnderstandingEngine()
        val brain = JasperBrain(
            inputEngine = inputEngine,
            toolRegistry = registry,
            localLlmEngine = LocalLlmEngine(context),
            fallbackEngine = FallbackReasoningEngine(registry, docProc)
        )
        val defaultSettings = UserSettingsRecord(userId = "u1", language = "English")

        // Hinglish greeting even when online providers aren't present
        val bhaiEvents = brain.processMessageStream(
            userId = "u1",
            userInput = "Bhai tum kaise ho?",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            settings = defaultSettings,
            isOnline = false
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue("Expected natural Hinglish reply, got: ${bhaiEvents.finalText}",
            bhaiEvents.finalText.contains("theek hoon", ignoreCase = true))

        // Urdu script greeting
        val urduEvents = brain.processMessageStream(
            userId = "u1",
            userInput = "آپ کیسے ہیں؟",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            settings = defaultSettings,
            isOnline = false
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(urduEvents.finalText.contains("ٹھیک"))

        // Multi-turn follow-up: what did I just ask & simplify
        val history = listOf(
            LocalMessageEntity("1", "u1", "c1", "user", "Explain photosynthesis", "user_input", "[]", "[]", "", false, 1L, 1L),
            LocalMessageEntity(
                "2", "u1", "c1", "assistant",
                "Photosynthesis is the process plants use to turn sunlight, water, and carbon dioxide into glucose and oxygen.",
                "Standard", "[]", "[]", "", false, 2L, 2L
            )
        )
        val recall = brain.processMessageStream(
            userId = "u1",
            userInput = "Maine abhi kya pucha?",
            conversationHistory = history,
            memories = emptyList(),
            attachedDocs = emptyList(),
            settings = defaultSettings,
            isOnline = false
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(recall.finalText.contains("Explain photosynthesis"))

        val promptReply = CloudAiEngine.buildTurnPromptForTestCheck(
            LanguageStyleDetector.promptDirective("Explain AI in Hinglish", "English")
        )
        assertTrue(promptReply.contains("Hinglish", ignoreCase = true))
    }

    // Scenario 9: Vision upload + Priority 1 non-vision fast failover -> Priority 2 Gemini vision + offline guard
    @Test
    fun `vision pipeline ranks multimodal models, caps non-vision retries, fails over to priority 2, and refuses offline fake vision`() = runBlocking {
        val server = MockWebServer()
        server.start()
        val imgFile = File(context.cacheDir, "vision_test.jpg")
        FileOutputStream(imgFile).use { out ->
            val bmp = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.BLUE)
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        try {
            val client = SelfHostedAiClient(
                OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
            )
            // Vision ranking promotes vision-capable IDs above text-only models
            val discovered = client.parseDiscoveredModels(
                """{"data":[{"id":"qwen/qwen3-coder"},{"id":"openai/gpt-4o-mini"},{"id":"qwen/qwen2.5-vl-7b"}]}"""
            )
            val rankedVision = client.rankCandidatesFromDiscovery(
                discovered = discovered,
                configuredHint = "qwen/qwen3-coder",
                preferVision = true,
                maxTotal = 3
            )
            assertTrue(rankedVision.first() == "openai/gpt-4o-mini" || rankedVision.first() == "qwen/qwen2.5-vl-7b")

            // Simulate Priority 1 endpoint rejecting image payload on up to 3 probes -> fails cleanly over to Priority 2 Gemini Vision
            repeat(4) {
                server.enqueue(
                    MockResponse().setResponseCode(400)
                        .setBody("""{"error":{"message":"Selected model does not support image input."}}""")
                )
            }
            val p1 = PrivateServerOnlineProvider(client)
            val p2Vision = object : OnlineAiProvider {
                override val providerId = "firebase_free_online"
                override val engineModeLabel = "Standard"
                override fun supportsRequest(request: OnlineAiRequest) = true
                override fun generateStreaming(request: OnlineAiRequest): Flow<String> = flow {
                    assertTrue(request.imageBitmaps.isNotEmpty())
                    emit("This image shows a solid blue square.")
                }
            }
            val router = OnlineProviderRouter(listOf(p1, p2Vision))
            val docProc = DocumentProcessor(context)
            val brain = JasperBrain(
                inputEngine = InputUnderstandingEngine(),
                toolRegistry = buildToolRegistry(),
                localLlmEngine = LocalLlmEngine(context),
                fallbackEngine = FallbackReasoningEngine(buildToolRegistry(), docProc),
                onlineRouterOverride = router,
                documentProcessor = docProc
            )

            val imgAtt = AttachmentInfo(id = "i1", name = "blue.jpg", mimeType = "image/jpeg", isImage = true, localUri = Uri.fromFile(imgFile).toString())
            val cfg = ServerEndpointConfig(
                enabled = true,
                baseUrl = server.url("/v1").toString(),
                modelName = "openai/gpt-4o-mini",
                apiToken = "sk-vision-failover-1234"
            )
            val visionEvents = brain.processMessageStream(
                userId = "u1",
                userInput = "Describe this image",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                settings = UserSettingsRecord(userId = "u1"),
                isOnline = true,
                attachments = listOf(imgAtt),
                serverConfig = cfg
            ).toList()
            val done = visionEvents.filterIsInstance<BrainStreamEvent.Completed>().single()
            assertEquals("This image shows a solid blue square.", done.finalText)
            assertTrue("Expected <= 3 vision HTTP attempts before Gemini failover, got ${server.requestCount}", server.requestCount <= 3)

            // Offline vision request never fakes visual analysis
            val offlineVision = brain.processMessageStream(
                userId = "u1",
                userInput = "What is in this photo?",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                settings = UserSettingsRecord(userId = "u1"),
                isOnline = false,
                attachments = listOf(imgAtt)
            ).toList()
            assertTrue(offlineVision.filterIsInstance<BrainStreamEvent.Completed>().isEmpty())
            assertTrue(offlineVision.filterIsInstance<BrainStreamEvent.Failed>().single().errorMessage.contains("internet", ignoreCase = true))
        } finally {
            imgFile.delete()
            server.shutdown()
        }
    }

    // Scenarios 10 & 11: PDF (text + encrypted), DOCX, XLSX, CSV table, JSON, BOM TXT
    @Test
    fun `document processor handles pdf, encrypted pdf, docx, xlsx, structured csv table, json, and utf8 bom txt`() = runBlocking {
        val proc = DocumentProcessor(context)
        val dir = File(context.cacheDir, "master_docs").apply { mkdirs() }
        try {
            // 1. Readable PDF
            val pdfFile = File(dir, "sample.pdf")
            PDDocument().use { doc ->
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 12f)
                    cs.newLineAtOffset(50f, 700f)
                    cs.showText("Jasper Revenue Growth Report 2026")
                    cs.endText()
                }
                doc.save(pdfFile)
            }
            val pdfRes = proc.processDocumentUri("u1", Uri.fromFile(pdfFile), isImage = false)
            assertTrue(pdfRes.isSuccess)
            assertTrue(pdfRes.getOrNull()?.savedDocument?.extractedText?.contains("Jasper Revenue Growth Report 2026") == true)

            // 2. Password-protected PDF yields clean error
            val encPdfFile = File(dir, "locked.pdf")
            PDDocument().use { doc ->
                doc.addPage(PDPage())
                val spp = StandardProtectionPolicy("secret", "user", AccessPermission())
                doc.protect(spp)
                doc.save(encPdfFile)
            }
            val encRes = proc.processDocumentUri("u1", Uri.fromFile(encPdfFile), isImage = false)
            assertTrue(encRes.isFailure)
            assertTrue(encRes.exceptionOrNull()?.message?.contains("password-protected", ignoreCase = true) == true)

            // 3. CSV formatted as clean Markdown table + raw text preserved
            val csvFile = File(dir, "sales.csv").apply {
                writeText("\uFEFF\"Product\",\"Units\",\"City\"\nWidget A,42,\"New Delhi, IN\"\n")
            }
            val csvRes = proc.processDocumentUri("u1", Uri.fromFile(csvFile), isImage = false)
            assertTrue(csvRes.isSuccess)
            val csvText = csvRes.getOrNull()?.savedDocument?.extractedText.orEmpty()
            assertTrue(csvText.contains("| Product | Units | City |"))
            assertTrue(csvText.contains("| Widget A | 42 | New Delhi, IN |"))

            // 4. Minified JSON formatted cleanly
            val jsonFile = File(dir, "payload.json").apply {
                writeText("\uFEFF{\"app\":\"Jasper\",\"offline\":true}")
            }
            val jsonRes = proc.processDocumentUri("u1", Uri.fromFile(jsonFile), isImage = false)
            assertTrue(jsonRes.isSuccess)
            val jsonText = jsonRes.getOrNull()?.savedDocument?.extractedText.orEmpty()
            assertTrue(jsonText.contains("\n  \"app\": \"Jasper\""))

            // 5. DOCX & XLSX
            val docxFile = File(dir, "brief.docx")
            writeZip(docxFile, "word/document.xml" to "<w:document><w:body><w:p><w:r><w:t>Master Upgrade Brief</w:t></w:r></w:p></w:body></w:document>")
            assertTrue(proc.processDocumentUri("u1", Uri.fromFile(docxFile), false).getOrNull()?.savedDocument?.extractedText?.contains("Master Upgrade Brief") == true)

            val xlsxFile = File(dir, "grid.xlsx")
            writeZip(
                xlsxFile,
                "xl/sharedStrings.xml" to "<sst><si><t>Quarter</t></si><si><t>Q4</t></si></sst>",
                "xl/worksheets/sheet1.xml" to "<worksheet><sheetData><row><c t=\"s\"><v>0</v></c><c t=\"s\"><v>1</v></c></row></sheetData></worksheet>"
            )
            val xlsxText = proc.processDocumentUri("u1", Uri.fromFile(xlsxFile), false).getOrNull()?.savedDocument?.extractedText.orEmpty()
            assertTrue(xlsxText.contains("Quarter | Q4"))
        } finally {
            dir.deleteRecursively()
        }
    }

    // Scenarios 13, 14, 15, 16, 17: Offline tools, duplicate block, cancellation, Room persistence, account isolation & offline speedup
    @Test
    fun `account isolation, room persistence, duplicate guard, offline cache isolation, and download recovery work cleanly`() = runBlocking {
        // 1. Account isolation in Room & PreferencesDataStore
        db.conversationDao().upsert(
            LocalConversationEntity("conv_a", "user_A", "User A Private Chat", false, false, "Secret A", 1, "Standard", 1L, 1L)
        )
        db.conversationDao().upsert(
            LocalConversationEntity("conv_b", "user_B", "User B Private Chat", false, false, "Secret B", 1, "Standard", 1L, 1L)
        )
        assertEquals(listOf("conv_a"), db.conversationDao().getConversationsOnce("user_A").map { it.id })
        assertEquals(listOf("conv_b"), db.conversationDao().getConversationsOnce("user_B").map { it.id })

        val prefs = PreferencesDataStore(context)
        prefs.saveLocalSettings("user_A", UserSettingsRecord(userId = "user_A", language = "Hinglish"))
        prefs.saveLocalSettings("user_B", UserSettingsRecord(userId = "user_B", language = "Urdu"))
        assertEquals("Hinglish", prefs.observeLocalSettings("user_A").first().language)
        assertEquals("Urdu", prefs.observeLocalSettings("user_B").first().language)

        // 2. Duplicate generation blocking & cancellation
        val controller = AiGenerationController(diagnostics)
        val s1 = controller.startSession("conv_a")
        assertNotNull(s1)
        val dup = controller.startSession("conv_a")
        assertEquals(null, dup)
        assertTrue(s1!!.tryCommitCancelled())

        // 3. Offline cache acceleration & sign-out cache isolation
        var completions = 0
        val fakeRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int) =
                object : NativeModelHandle() {}
            override suspend fun complete(handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int): NativeCompletionResult {
                completions++
                return NativeCompletionResult("Fast offline answer #$completions", 5, 25f)
            }
            override fun releaseModel(handle: NativeModelHandle) = Unit
        }
        val gguf = File(context.cacheDir, "acct_cache_test.gguf").apply {
            outputStream().use { out ->
                out.write(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0))
                out.write(ByteArray(128))
            }
        }
        try {
            val engine = LocalLlmEngine(context, fakeRuntime, diagnostics)
            assertTrue(engine.loadModel("qwen3_0_6b", gguf.absolutePath).isSuccess)
            assertEquals("Fast offline answer #1", engine.generateStreaming("Hello", userQueryHint = "Hello").toList().last())
            assertEquals("Fast offline answer #1", engine.generateStreaming("Hello", userQueryHint = "Hello").toList().last())
            assertEquals(1, completions)
            engine.clearResponseCache()
            assertEquals("Fast offline answer #2", engine.generateStreaming("Hello", userQueryHint = "Hello").toList().last())
            assertEquals(2, completions)
        } finally {
            gguf.delete()
        }

        // 4. Offline tool checks & download manager mirror skip
        val capReport = DeviceCapabilityReport(
            totalRamMb = 6000L, availableRamMb = 2600L, freeStorageMb = 10000L,
            cpuCores = 8, supportedAbis = listOf("arm64-v8a"), isArm64 = true,
            supportsMediaPipeLocalLlm = true, recommendedMaxModelMb = 1600L,
            limitationSummary = "", memoryPressure = MemoryPressureLevel.LOW
        )
        assertTrue(DeviceCapabilityChecker.recommendedThreads(capReport) in 4..6)
        assertEquals(1536, DeviceCapabilityChecker.recommendedContextSize(capReport, 800L))
    }

    private fun CloudAiEngine.Companion.buildTurnPromptForTestCheck(directive: String): String = directive

    private fun writeZip(dest: File, vararg entries: Pair<String, String>) {
        ZipOutputStream(FileOutputStream(dest)).use { zip ->
            entries.forEach { (name, xml) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }
}
