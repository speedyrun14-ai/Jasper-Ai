package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.MemoryPressureLevel
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalMessageEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.AttachmentInfo
import com.example.data.model.Conciseness
import com.example.data.model.UserSettingsRecord
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentProcessor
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
import com.example.intelligence.OnlineAiProvider
import com.example.intelligence.OnlineAiRequest
import com.example.intelligence.OnlineProviderRouter
import com.example.intelligence.OnlineTaskProfile
import com.example.intelligence.TaskIntent
import com.example.intelligence.ToolRegistry
import com.example.ui.components.MarkdownText
import com.example.ui.screens.ChatComposerBar
import com.example.ui.screens.ChatScreen
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperComposerSurface
import com.example.ui.theme.JasperCrimson
import com.example.ui.theme.JasperTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class JasperComprehensiveVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: JasperDatabase
    private lateinit var originalAbis: Array<String>
    private val inputEngine = InputUnderstandingEngine()

    private class TestHandle(val path: String) : NativeModelHandle()

    private class ProgrammableLlamaRuntime(
        private val replyFactory: (attempt: Int, prompt: String, systemPrompt: String, maxTokens: Int) -> String
    ) : LlamaNativeRuntime {
        val loadCount = AtomicInteger(0)
        val completeCount = AtomicInteger(0)
        val seenPrompts = mutableListOf<String>()
        val seenSystemPrompts = mutableListOf<String>()
        val seenMaxTokens = mutableListOf<Int>()

        override suspend fun loadModel(
            modelPath: String,
            contextSize: Int,
            threads: Int,
            temperature: Float,
            topP: Float,
            topK: Int
        ): NativeModelHandle {
            loadCount.incrementAndGet()
            return TestHandle(modelPath)
        }

        override suspend fun complete(
            handle: NativeModelHandle,
            prompt: String,
            systemPrompt: String,
            maxTokens: Int
        ): NativeCompletionResult {
            val attempt = completeCount.incrementAndGet()
            seenPrompts += prompt
            seenSystemPrompts += systemPrompt
            seenMaxTokens += maxTokens
            val out = replyFactory(attempt, prompt, systemPrompt, maxTokens)
            return NativeCompletionResult(text = out, tokensGenerated = 48, tokensPerSecond = 24f)
        }

        override fun releaseModel(handle: NativeModelHandle) = Unit
    }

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

    private fun createValidGgufFile(name: String): File {
        val dir = File(context.filesDir, "jasper_models_test").apply { mkdirs() }
        val bytes = ByteArray(128).apply {
            this[0] = 'G'.code.toByte()
            this[1] = 'G'.code.toByte()
            this[2] = 'U'.code.toByte()
            this[3] = 'F'.code.toByte()
            this[4] = 3
        }
        return File(dir, name).apply {
            writeBytes(bytes)
        }
    }

    private fun buildModelEntity(file: File, id: String = "qwen3_0_6b", name: String = "Qwen3 0.6B"): DownloadedModelEntity =
        DownloadedModelEntity(
            modelId = id,
            userId = "u1",
            displayName = name,
            repoId = "test/repo",
            fileName = file.name,
            downloadUrl = "https://example.com/${file.name}",
            localPath = file.absolutePath,
            expectedSizeBytes = 128L,
            actualSizeBytes = file.length(),
            sha256Hex = "",
            verified = true,
            minRamMb = 1024L,
            parameterLabel = "0.6B",
            quantization = "Q4_K_M",
            engineType = "local_gguf",
            downloadedAtMillis = System.currentTimeMillis()
        )

    private fun createRegistry(failOnNetwork: Boolean): Pair<ToolRegistry, AtomicInteger> {
        val networkCalls = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                networkCalls.incrementAndGet()
                if (failOnNetwork) {
                    throw IllegalStateException("Offline zero-network guarantee violated: ${chain.request().url}")
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody(null))
                    .build()
            }
            .build()
        val api = KnowledgeApiService(client)
        val docProcessor = DocumentProcessor(context)
        return ToolRegistry(
            knowledgeEngine = KnowledgeRetrievalEngine(api, db.knowledgeCacheDao()),
            apiService = api,
            documentDao = db.savedDocumentDao(),
            documentProcessor = docProcessor,
            noteDao = db.noteDao()
        ) to networkCalls
    }

    private fun buildZipArchive(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    // ==================== ONLINE AI VERIFICATION SUITE ====================

    @Test
    fun `online routing and casual conversational prompt answers naturally without search hijacking`(): Unit = runBlocking {
        val captured = mutableListOf<OnlineAiRequest>()
        val provider = object : OnlineAiProvider {
            override val providerId: String = "online_primary"
            override val engineModeLabel: String = "Standard"
            override fun supportsRequest(request: OnlineAiRequest): Boolean = true
            override fun generateStreaming(request: OnlineAiRequest): Flow<String> = flow {
                captured += request
                emit("I'm doing great! 😊 Thanks for asking! What can we work on today?")
            }
        }
        val (registry, networkCalls) = createRegistry(failOnNetwork = true)
        val brain = JasperBrain(
            inputEngine = inputEngine,
            toolRegistry = registry,
            localLlmEngine = LocalLlmEngine(context),
            fallbackEngine = FallbackReasoningEngine(registry, DocumentProcessor(context)),
            onlineRouterOverride = OnlineProviderRouter(listOf(provider)),
            documentProcessor = DocumentProcessor(context)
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

        val completed = events.filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(completed.finalText.contains("doing great", ignoreCase = true))
        assertEquals(TaskIntent.CONVERSATIONAL, captured.single().taskIntent)
        assertEquals(0, networkCalls.get())
    }

    @Test
    fun `online task profile scales cleanly across general science coding writing comparison and prompt generation`() {
        assertEquals(
            OnlineTaskProfile.FAST_CONVERSATIONAL,
            CloudAiEngine.classifyTaskProfile("How are you?", TaskIntent.CONVERSATIONAL, false, false, Conciseness.DETAILED)
        )
        assertEquals(
            OnlineTaskProfile.STANDARD,
            CloudAiEngine.classifyTaskProfile("What is a computer?", TaskIntent.KNOWLEDGE_LOOKUP, false, false, Conciseness.DETAILED)
        )
        assertEquals(
            OnlineTaskProfile.STANDARD,
            CloudAiEngine.classifyTaskProfile("Explain photosynthesis clearly", TaskIntent.KNOWLEDGE_LOOKUP, false, false, Conciseness.DETAILED)
        )
        assertEquals(
            OnlineTaskProfile.DEEP_REASONING_OR_CODE,
            CloudAiEngine.classifyTaskProfile("Write a Kotlin Flow example with StateFlow", TaskIntent.CODING_HELP, false, false, Conciseness.DETAILED)
        )
        assertEquals(
            OnlineTaskProfile.DEEP_REASONING_OR_CODE,
            CloudAiEngine.classifyTaskProfile("Inspect this chart", TaskIntent.IMAGE_ANALYSIS, hasImages = true, hasDocs = false, Conciseness.CONCISE)
        )
        assertEquals(
            OnlineTaskProfile.DEEP_REASONING_OR_CODE,
            CloudAiEngine.classifyTaskProfile("Summarize this quarterly report", TaskIntent.DOCUMENT_ANALYSIS, hasImages = false, hasDocs = true, Conciseness.CONCISE)
        )
    }

    @Test
    fun `online math calculation and multi-language inputs route accurately across English Hindi and Hinglish`(): Unit = runBlocking {
        val seenQueries = mutableListOf<String>()
        val provider = object : OnlineAiProvider {
            override val providerId: String = "online_primary"
            override val engineModeLabel: String = "Standard"
            override fun supportsRequest(request: OnlineAiRequest): Boolean = true
            override fun generateStreaming(request: OnlineAiRequest): Flow<String> = flow {
                seenQueries += request.userInput
                emit(
                    when {
                        request.userInput.contains("नमस्ते") -> "नमस्ते! 🙏 मैं बिल्कुल ठीक हूँ। बताइए आज आपकी क्या मदद करूँ?"
                        request.userInput.contains("kya hota hai") -> "Computer ek electronic device hai jo data ko process karta hai 💻."
                        else -> "Here is a prompt:\n\n```prompt\nAct as a senior Kotlin architect.\n\nReview my Compose state flow carefully.\n```"
                    }
                )
            }
        }
        val (registry, _) = createRegistry(failOnNetwork = true)
        val brain = JasperBrain(
            inputEngine = inputEngine,
            toolRegistry = registry,
            localLlmEngine = LocalLlmEngine(context),
            fallbackEngine = FallbackReasoningEngine(registry, DocumentProcessor(context)),
            onlineRouterOverride = OnlineProviderRouter(listOf(provider)),
            documentProcessor = DocumentProcessor(context)
        )

        val mathCompleted = brain.processMessageStream(
            userId = "u1",
            userInput = "Calculate (24 * 5) + sqrt(144)",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = null,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = true
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(mathCompleted.finalText.contains("132"))

        val hindiCompleted = brain.processMessageStream(
            userId = "u1",
            userInput = "नमस्ते, आप कैसे हैं?",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = null,
            settings = UserSettingsRecord(userId = "u1", language = "Auto"),
            isOnline = true
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(hindiCompleted.finalText.contains("नमस्ते"))

        val hinglishCompleted = brain.processMessageStream(
            userId = "u1",
            userInput = "Computer kya hota hai simple mein samjhao",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = null,
            settings = UserSettingsRecord(userId = "u1", language = "Hinglish"),
            isOnline = true
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(hinglishCompleted.finalText.contains("electronic device"))

        val promptCompleted = brain.processMessageStream(
            userId = "u1",
            userInput = "Write an AI prompt for reviewing Kotlin code",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = null,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = true
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(promptCompleted.finalText.contains("```prompt"))
    }

    @Test
    fun `online multimodal image attachment decodes real bitmap and transmits directly to online provider`(): Unit = runBlocking {
        val tempImg = File(context.cacheDir, "jasper_test_photo.png")
        val bmp = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
        }
        FileOutputStream(tempImg).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        bmp.recycle()

        val docProcessor = DocumentProcessor(context)
        val processed = docProcessor.processDocumentUri("u1", Uri.fromFile(tempImg), isImage = true).getOrThrow()
        assertTrue(processed.attachment.isImage)

        val receivedRequests = mutableListOf<OnlineAiRequest>()
        val provider = object : OnlineAiProvider {
            override val providerId: String = "vision_online"
            override val engineModeLabel: String = "Standard"
            override fun supportsRequest(request: OnlineAiRequest): Boolean = true
            override fun generateStreaming(request: OnlineAiRequest): Flow<String> = flow {
                receivedRequests += request
                emit("I see a crisp solid red image frame (${request.imageBitmaps.first().width}x${request.imageBitmaps.first().height}).")
            }
        }
        val (registry, _) = createRegistry(failOnNetwork = true)
        val brain = JasperBrain(
            inputEngine = inputEngine,
            toolRegistry = registry,
            localLlmEngine = LocalLlmEngine(context),
            fallbackEngine = FallbackReasoningEngine(registry, docProcessor),
            onlineRouterOverride = OnlineProviderRouter(listOf(provider)),
            documentProcessor = docProcessor
        )

        val history = listOf(
            LocalMessageEntity(
                id = "m_old",
                userId = "u1",
                conversationId = "c1",
                role = "user",
                content = "Tell me about photosynthesis in oak trees",
                engineMode = "Standard",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = 1L,
                updatedAtMillis = 1L
            )
        )
        val completed = brain.processMessageStream(
            userId = "u1",
            userInput = "What color is in this image?",
            conversationHistory = history,
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = null,
            settings = UserSettingsRecord(userId = "u1"),
            isOnline = true,
            attachments = listOf(processed.attachment)
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()

        assertEquals(1, receivedRequests.single().imageBitmaps.size)
        assertTrue(completed.finalText.contains("red", ignoreCase = true))
        assertFalse(completed.finalText.contains("oak trees", ignoreCase = true))
        val deleted = tempImg.delete()
        assertTrue(deleted || !tempImg.exists())
    }

    @Test
    fun `document processor fixes xlsx sparse column shifting and builds smart multi-part prompt context for long docs`() {
        val processor = DocumentProcessor(context)
        val xlsxBytes = buildZipArchive(
            "xl/workbook.xml" to """
                <workbook><sheets>
                  <sheet name="Expenses" sheetId="1" r:id="rId1"/>
                  <sheet name="Targets" sheetId="2" r:id="rId2"/>
                </sheets></workbook>
            """.trimIndent(),
            "xl/sharedStrings.xml" to """
                <sst><si><t>Category</t></si><si><t>Owner</t></si><si><t>Travel</t></si></sst>
            """.trimIndent(),
            "xl/worksheets/sheet1.xml" to """
                <worksheet><sheetData>
                  <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1"><v>Budget</v></c></row>
                  <row r="2"><c r="A2" t="s"><v>2</v></c><c r="C2"><v>4500</v></c></row>
                </sheetData></worksheet>
            """.trimIndent(),
            "xl/worksheets/sheet2.xml" to """
                <worksheet><sheetData>
                  <row r="1"><c r="A1" t="b"><v>1</v></c><c r="B1" t="str"><t>Q4_Target</t></c></row>
                </sheetData></worksheet>
            """.trimIndent()
        )
        val (xlsxText, sheetCount) = processor.extractXlsxText(ByteArrayInputStream(xlsxBytes))
        assertEquals(2, sheetCount)
        assertTrue(xlsxText.contains("Expenses"))
        assertTrue(xlsxText.contains("Targets"))
        assertTrue("Expected empty middle column B2 preserved", xlsxText.contains("Travel |  | 4500"))
        assertTrue(xlsxText.contains("TRUE | Q4_Target"))

        val longText = buildString {
            appendLine("Page 1 Opening Overview: Jasper Mobile Architecture introduces clean offline and online pipelines.")
            repeat(80) { appendLine("Filler operational paragraph $it discussing routine telemetry calibration metrics.") }
            appendLine("Page 14 Critical Milestone: The Q4 revenue forecast reached 12.8 million USD after launch.")
            repeat(60) { appendLine("Additional appendix row $it listing standard compliance checklist items.") }
            appendLine("Final Closing Conclusion: All sign-off milestones are complete for production rollout.")
        }
        val doc = SavedDocumentEntity(
            id = "doc_long",
            userId = "u1",
            name = "Q4_Report.pdf",
            mimeType = "application/pdf",
            sizeBytes = longText.length.toLong(),
            sourceUri = "",
            extractedText = longText,
            wordCount = 1400,
            pageCount = 18,
            createdAtMillis = 1L
        )
        val contextBlock = DocumentProcessor.buildPromptDocumentContext(
            docs = listOf(doc),
            userQuery = "What was the Q4 revenue forecast and final conclusion?",
            maxTotalChars = 2400
        )
        assertTrue(contextBlock.contains("Opening Overview"))
        assertTrue(contextBlock.contains("12.8 million USD"))
        assertTrue(contextBlock.contains("Final Closing Conclusion"))
    }

    @Test
    fun `online service error sanitization blocks internal technical leakage and branding`() {
        val rawErr = IllegalStateException("Firebase App Check attestation blocked HTTP 403 via Gemini hydrogen upstream")
        val sanitized = CloudAiEngine.sanitizeServiceError(rawErr)
        assertFalse(sanitized.contains("Firebase", ignoreCase = true))
        assertFalse(sanitized.contains("Gemini", ignoreCase = true))
        assertFalse(sanitized.contains("Premium", ignoreCase = true))
        assertFalse(sanitized.contains("403"))
        assertTrue(sanitized.contains("Retry"))
    }

    // ==================== OFFLINE AI VERIFICATION SUITE ====================

    @Test
    fun `offline prompt builder omits colliding User prefix and separates history clearly from active query`() {
        val history = listOf(
            LocalMessageEntity("h1", "u1", "c1", "user", "Hi Jasper", "Offline", "[]", "[]", "", false, 1L, 1L),
            LocalMessageEntity("h2", "u1", "c1", "assistant", "Hello! How can I help?", "Offline", "[]", "[]", "", false, 2L, 2L)
        )
        val (systemPrompt, userPrompt) = LocalLlmEngine.buildLocalPrompts(
            userInput = "What is a computer?",
            priorHistory = history,
            attachedDocs = emptyList(),
            relevantMemories = emptyList(),
            referenceContext = "",
            settings = UserSettingsRecord(userId = "u1"),
            useNoThinkDirective = true,
            memoryPressure = MemoryPressureLevel.LOW
        )
        assertTrue(systemPrompt.contains("/no_think"))
        assertTrue(systemPrompt.contains("never reply with just a single word"))
        assertFalse(userPrompt.contains("\nUser: What is a computer?"))
        assertTrue(userPrompt.endsWith("What is a computer?"))
        assertTrue(userPrompt.contains("- Earlier question: Hi Jasper"))
        assertTrue(userPrompt.contains("- Earlier answer: Hello! How can I help?"))
    }

    @Test
    fun `offline single-word truncation bug triggers automatic clarity retry without hardcoded answers`(): Unit = runBlocking {
        val gguf = createValidGgufFile("qwen3-retry.gguf")
        val runtime = ProgrammableLlamaRuntime { attempt, _, _, _ ->
            if (attempt == 1) "Computer." else "A computer is an electronic machine that processes input data, stores information, and runs software programs."
        }
        val engine = LocalLlmEngine(context, runtime)
        engine.loadModel("qwen3_0_6b", gguf.absolutePath, displayName = "Qwen3 0.6B").getOrThrow()

        val output = engine.generateStreaming(
            prompt = "What is a computer?",
            userQueryHint = "What is a computer?",
            maxTokens = 512
        ).toList().last()

        assertEquals(2, runtime.completeCount.get())
        assertTrue(output.contains("electronic machine"))
        assertTrue(runtime.seenPrompts[1].contains("2 to 5 complete sentences"))
    }

    @Test
    fun `offline retry guard skips redundant retry for valid concise math results and greetings`(): Unit = runBlocking {
        val gguf = createValidGgufFile("qwen3-math.gguf")
        val runtime = ProgrammableLlamaRuntime { _, _, _, _ -> "42" }
        val engine = LocalLlmEngine(context, runtime)
        engine.loadModel("qwen3_0_6b", gguf.absolutePath, displayName = "Qwen3 0.6B").getOrThrow()

        val mathOut = engine.generateStreaming(
            prompt = "What is 6 * 7?",
            userQueryHint = "What is 6 * 7?"
        ).toList().last()
        assertEquals("42", mathOut)
        assertEquals(1, runtime.completeCount.get())

        val hiOut = engine.generateStreaming(
            prompt = "Hi",
            userQueryHint = "Hi"
        ).toList().last()
        assertEquals("42", hiOut)
        assertEquals(2, runtime.completeCount.get())
    }

    @Test
    fun `offline brain handles coding science writing follow-up math and reuses loaded handle cleanly`(): Unit = runBlocking {
        val gguf = createValidGgufFile("qwen3-multi.gguf")
        val model = buildModelEntity(gguf)
        val runtime = ProgrammableLlamaRuntime { _, prompt, _, _ ->
            when {
                prompt.contains("CPU", ignoreCase = true) -> "The CPU (Central Processing Unit) fetches, decodes, and executes instructions in a computer."
                prompt.contains("Kotlin", ignoreCase = true) -> "```kotlin\nfun greet() = println(\"Hello\")\n```"
                prompt.contains("Hindi", ignoreCase = true) || prompt.contains("kya", ignoreCase = true) -> "Photosynthesis woh process hai jisme plants sunlight se energy banate hain 🌱."
                else -> "I'm doing great offline! 😊 Ready whenever you are."
            }
        }
        val engine = LocalLlmEngine(context, runtime)
        val (registry, networkCalls) = createRegistry(failOnNetwork = true)
        val brain = JasperBrain(
            inputEngine = inputEngine,
            toolRegistry = registry,
            localLlmEngine = engine,
            fallbackEngine = FallbackReasoningEngine(registry, DocumentProcessor(context)),
            cloudAiEngine = null,
            documentProcessor = DocumentProcessor(context)
        )

        val r1 = brain.processMessageStream(
            userId = "u1", userInput = "What is CPU?",
            conversationHistory = emptyList(), memories = emptyList(), attachedDocs = emptyList(),
            activeModel = model, settings = UserSettingsRecord(userId = "u1"), isOnline = false
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(r1.finalText.contains("Central Processing Unit"))

        val r2 = brain.processMessageStream(
            userId = "u1", userInput = "Write a Kotlin greeting function",
            conversationHistory = emptyList(), memories = emptyList(), attachedDocs = emptyList(),
            activeModel = model, settings = UserSettingsRecord(userId = "u1"), isOnline = false
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(r2.finalText.contains("fun greet()"))

        val r3 = brain.processMessageStream(
            userId = "u1", userInput = "Photosynthesis kya hota hai?",
            conversationHistory = emptyList(), memories = emptyList(), attachedDocs = emptyList(),
            activeModel = model, settings = UserSettingsRecord(userId = "u1"), isOnline = false
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(r3.finalText.contains("sunlight"))

        val rMath = brain.processMessageStream(
            userId = "u1", userInput = "128 / 4",
            conversationHistory = emptyList(), memories = emptyList(), attachedDocs = emptyList(),
            activeModel = model, settings = UserSettingsRecord(userId = "u1"), isOnline = false
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(rMath.finalText.contains("32"))

        assertEquals(1, runtime.loadCount.get())
        assertEquals(0, networkCalls.get())
    }

    @Test
    fun `offline strict separation never performs network lookups even for weather knowledge or fallback`(): Unit = runBlocking {
        val (registry, networkCalls) = createRegistry(failOnNetwork = true)
        val brain = JasperBrain(
            inputEngine = inputEngine,
            toolRegistry = registry,
            localLlmEngine = LocalLlmEngine(context),
            fallbackEngine = FallbackReasoningEngine(registry, DocumentProcessor(context)),
            cloudAiEngine = null,
            documentProcessor = DocumentProcessor(context)
        )

        val weather = brain.processMessageStream(
            userId = "u1", userInput = "What is the weather in Tokyo?",
            conversationHistory = emptyList(), memories = emptyList(), attachedDocs = emptyList(),
            activeModel = null, settings = UserSettingsRecord(userId = "u1", webKnowledgeEnabled = true), isOnline = false
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(
            weather.finalText.contains("offline", ignoreCase = true) ||
                weather.finalText.contains("internet", ignoreCase = true)
        )

        val lookup = brain.processMessageStream(
            userId = "u1", userInput = "What is quantum computing?",
            conversationHistory = emptyList(), memories = emptyList(), attachedDocs = emptyList(),
            activeModel = null, settings = UserSettingsRecord(userId = "u1", webKnowledgeEnabled = true), isOnline = false
        ).toList().filterIsInstance<BrainStreamEvent.Completed>().single()
        assertTrue(
            lookup.finalText.contains("offline", ignoreCase = true) ||
                lookup.finalText.contains("internet", ignoreCase = true)
        )

        assertEquals(0, networkCalls.get())
    }

    @Test
    fun `offline oom during model load degrades gracefully and cancellation stops generation cleanly`(): Unit = runBlocking {
        val gguf = createValidGgufFile("oom-test.gguf")
        val oomRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int): NativeModelHandle {
                throw OutOfMemoryError("Simulated low RAM")
            }
            override suspend fun complete(handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int): NativeCompletionResult =
                NativeCompletionResult("never", 0, 0f)
            override fun releaseModel(handle: NativeModelHandle) = Unit
        }
        val oomEngine = LocalLlmEngine(context, oomRuntime)
        val loadRes = oomEngine.loadModel("qwen3_0_6b", gguf.absolutePath, displayName = "Qwen3 0.6B")
        assertTrue(loadRes.isFailure)
        assertTrue(loadRes.exceptionOrNull()?.message.orEmpty().contains("memory", ignoreCase = true))

        val started = CompletableDeferred<Unit>()
        val slowRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(modelPath: String, contextSize: Int, threads: Int, temperature: Float, topP: Float, topK: Int) =
                TestHandle(modelPath)
            override suspend fun complete(handle: NativeModelHandle, prompt: String, systemPrompt: String, maxTokens: Int): NativeCompletionResult {
                started.complete(Unit)
                delay(5_000L)
                return NativeCompletionResult("late", 1, 1f)
            }
            override fun releaseModel(handle: NativeModelHandle) = Unit
        }
        val slowEngine = LocalLlmEngine(context, slowRuntime)
        slowEngine.loadModel("qwen3_0_6b", gguf.absolutePath, displayName = "Qwen3 0.6B").getOrThrow()
        var cancelled = false
        val job = launch {
            try {
                slowEngine.generateStreaming("Tell a long story", userQueryHint = "Tell a long story").toList()
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        started.await()
        slowEngine.cancelGeneration()
        job.cancel()
        job.join()
        assertTrue(cancelled)
    }

    // ==================== COMPOSE UI VERIFICATION SUITE ====================

    @Test
    fun `markdown text renders prompt block box with copy prompt state toggle and paragraph preservation`() {
        val sampleMarkdown = """
            Here is a polished prompt you can copy:

            ```prompt
            Act as a cinematographer.

            Create a moody obsidian minimalist desk scene in dramatic lighting.
            ```
        """.trimIndent()

        composeRule.setContent {
            JasperTheme {
                MarkdownText(markdown = sampleMarkdown)
            }
        }

        composeRule.onNodeWithTag("prompt_block_card").assertIsDisplayed()
        composeRule.onNodeWithText("Prompt").assertIsDisplayed()
        composeRule.onNodeWithText("Act as a cinematographer.", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("moody obsidian minimalist desk scene", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("copy_prompt_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Copied").assertIsDisplayed()
    }

    @Test
    fun `markdown text renders bracket prompt tags code blocks tables math and headings cleanly`() {
        val richMd = """
            # Architecture Summary

            [PROMPT]
            Summarize this PDF into 3 actionable bullets.
            [/PROMPT]

            ```kotlin
            val status = "Ready"
            ```

            | Mode | Status |
            | --- | --- |
            | Online | Active |

            ${'$'}${'$'}E = mc^2${'$'}${'$'}
        """.trimIndent()

        composeRule.setContent {
            JasperTheme {
                MarkdownText(markdown = richMd)
            }
        }

        composeRule.onNodeWithText("Architecture Summary").assertIsDisplayed()
        composeRule.onNodeWithTag("prompt_block_card").assertIsDisplayed()
        composeRule.onNodeWithTag("copy_code_button").assertIsDisplayed()
        composeRule.onNodeWithTag("math_block_card").assertIsDisplayed()
        composeRule.onNodeWithText("Online").assertIsDisplayed()
    }

    @Test
    fun `chat composer bar exposes clean plus attach sheet for camera image document and send state`() {
        var imageClicks = 0
        var fileClicks = 0
        var cameraClicks = 0
        var sentText: String? = null

        composeRule.setContent {
            JasperTheme {
                ChatComposerBar(
                    pendingAttachments = emptyList(),
                    editingMessage = null,
                    isGenerating = false,
                    isUploadingAttachment = false,
                    draftSeedText = "",
                    draftSeedNonce = 0,
                    onSend = { sentText = it },
                    onStop = {},
                    onCancelEdit = {},
                    onTakePhoto = { cameraClicks++ },
                    onPickDocument = { fileClicks++ },
                    onPickImage = { imageClicks++ },
                    onRemoveAttachment = {},
                    onPreviewImage = {}
                )
            }
        }

        composeRule.onNodeWithTag("composer_plus_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_image_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_file_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_voice_button").assertDoesNotExist()

        composeRule.onNodeWithTag("send_message_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("chat_input_field").performTextInput("Hello Jasper")
        composeRule.onNodeWithTag("send_message_button").assertIsEnabled().performClick()
        assertEquals("Hello Jasper", sentText)

        composeRule.onNodeWithTag("composer_plus_button").performClick()
        composeRule.onNodeWithTag("attach_camera_button").assertIsDisplayed().performClick()
        assertEquals(1, cameraClicks)

        composeRule.onNodeWithTag("composer_plus_button").performClick()
        composeRule.onNodeWithTag("attach_image_button").assertIsDisplayed().performClick()
        assertEquals(1, imageClicks)

        composeRule.onNodeWithTag("composer_plus_button").performClick()
        composeRule.onNodeWithTag("attach_document_button").assertIsDisplayed().performClick()
        assertEquals(1, fileClicks)
    }

    @Test
    fun `chat screen displays stop button during generation obsidian palette and zero forbidden branding`() {
        var stopped = false
        val attachedDoc = AttachmentInfo(
            id = "doc_1",
            name = "budget.xlsx",
            mimeType = DocumentProcessor.MIME_XLSX,
            sizeBytes = 2048L,
            localUri = "content://docs/budget.xlsx",
            isImage = false
        )

        composeRule.setContent {
            JasperTheme {
                ChatScreen(
                    userDisplayName = "Kunal",
                    userEmail = "kunal@example.com",
                    userPhotoUrl = null,
                    conversations = emptyList(),
                    activeConversationId = null,
                    messages = emptyList(),
                    pendingAttachments = listOf(attachedDoc),
                    editingMessage = null,
                    activeModelLabel = "Standard",
                    settings = UserSettingsRecord(userId = "u1"),
                    isOnline = true,
                    isGenerating = true,
                    isUploadingAttachment = false,
                    generationStatus = "",
                    streamingContent = "",
                    errorBanner = null,
                    onDismissError = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onSendMessage = {},
                    onStopGeneration = { stopped = true },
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

        composeRule.onNodeWithTag("stop_generation_button").assertIsDisplayed().performClick()
        assertTrue(stopped)
        composeRule.onNodeWithText("Ask about the attached file...").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Gemini", substring = true, ignoreCase = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Premium", substring = true, ignoreCase = true).fetchSemanticsNodes().size)
        assertEquals(0xFF131315.toInt(), JasperBackground.value.toInt().let { JasperBackground }.let {
            ((it.alpha * 255).toInt() shl 24) or ((it.red * 255).toInt() shl 16) or ((it.green * 255).toInt() shl 8) or (it.blue * 255).toInt()
        })
        assertTrue(JasperCrimson == androidx.compose.ui.graphics.Color(0xFFFFFFFF))
        assertTrue(JasperComposerSurface == androidx.compose.ui.graphics.Color(0xFF201F21))
    }
}
